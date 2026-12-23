package com.brautopilot.app.service.network

import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.ApiErrorResponse
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RelayEnvelope
import com.brautopilot.app.core.rules.GameRule
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.security.TokenManager
import com.brautopilot.app.service.loop.AutonomousLoopController
import com.brautopilot.app.util.TimeProvider
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

/**
 * Embedded HTTP + WebSocket API server bound strictly to loopback (127.0.0.1) by default.
 * Every protected route validates the Keystore-backed Bearer token in constant time.
 * For internet access from ChatGPT / external AI, use [RelayWebSocketClient] over WSS.
 */
class LocalControlServer(
    private val loopController: AutonomousLoopController,
    private val tokenManager: TokenManager,
    private val logger: ActionLogger,
    private val ruleRepository: GameRuleRepository,
    private val timeProvider: TimeProvider,
    val bindAddress: String = DEFAULT_BIND_ADDRESS,
    val port: Int = DEFAULT_PORT
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    @Synchronized
    fun start(): Result<Unit> {
        if (isRunning) return Result.success(Unit)
        return runCatching {
            val engine = embeddedServer(CIO, host = bindAddress, port = port) {
                install(WebSockets) {
                    pingPeriod = 15.seconds
                    timeout = 30.seconds
                    maxFrameSize = 8 * 1024 * 1024L
                }

                routing {
                    get("/health") {
                        call.respondText(
                            text = """{"ok":true,"service":"br-autopilot","bind":"$bindAddress"}""",
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK
                        )
                    }

                    get("/v1/status") {
                        if (!ensureAuthorized(call)) return@get
                        val snapshot = loopController.buildStatusSnapshot()
                        call.respondText(
                            text = json.encodeToString(
                                com.brautopilot.app.core.model.SystemStatusSnapshot.serializer(),
                                snapshot
                            ),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK
                        )
                    }

                    get("/v1/screen") {
                        if (!ensureAuthorized(call)) return@get
                        val result = loopController.executeCommand(AgentCommand(type = CommandType.GET_SCREEN))
                        val statusCode = if (result.status == CommandStatus.OK) {
                            HttpStatusCode.OK
                        } else {
                            HttpStatusCode.ServiceUnavailable
                        }
                        call.respondText(
                            text = json.encodeToString(
                                com.brautopilot.app.core.model.CommandResult.serializer(),
                                result
                            ),
                            contentType = ContentType.Application.Json,
                            status = statusCode
                        )
                    }

                    get("/v1/screen.jpg") {
                        if (!ensureAuthorized(call)) return@get
                        val result = loopController.executeCommand(AgentCommand(type = CommandType.GET_SCREEN))
                        val screen = result.screen
                        if (result.status != CommandStatus.OK || screen == null) {
                            call.respondText(
                                text = json.encodeToString(
                                    ApiErrorResponse.serializer(),
                                    ApiErrorResponse(
                                        error = result.message,
                                        code = "SCREEN_UNAVAILABLE"
                                    )
                                ),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.ServiceUnavailable
                            )
                            return@get
                        }
                        val bytes = java.util.Base64.getDecoder().decode(screen.imageBase64)
                        call.response.header("X-Frame-Id", screen.frameId.toString())
                        call.response.header("X-Screen-Width", screen.width.toString())
                        call.response.header("X-Screen-Height", screen.height.toString())
                        call.response.header("X-Frame-Sha256", screen.sha256)
                        call.respondBytes(bytes, ContentType.Image.JPEG, HttpStatusCode.OK)
                    }

                    post("/v1/command") {
                        if (!ensureAuthorized(call)) return@post
                        val body = call.receiveText()
                        if (body.length > MAX_COMMAND_BODY_CHARS) {
                            call.respondText(
                                text = json.encodeToString(
                                    ApiErrorResponse.serializer(),
                                    ApiErrorResponse("Слишком большой размер запроса", "PAYLOAD_TOO_LARGE")
                                ),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.PayloadTooLarge
                            )
                            return@post
                        }

                        val command = runCatching {
                            json.decodeFromString(AgentCommand.serializer(), body)
                        }.getOrNull()
                        if (command == null) {
                            call.respondText(
                                text = json.encodeToString(
                                    ApiErrorResponse.serializer(),
                                    ApiErrorResponse("Некорректный JSON команды", "BAD_REQUEST")
                                ),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.BadRequest
                            )
                            return@post
                        }

                        val result = loopController.executeCommand(command)
                        val httpStatus = when (result.status) {
                            CommandStatus.OK -> HttpStatusCode.OK
                            CommandStatus.NEEDS_CONFIRMATION -> HttpStatusCode.Accepted
                            CommandStatus.REJECTED -> HttpStatusCode.BadRequest
                            CommandStatus.EMERGENCY_STOPPED -> HttpStatusCode.Locked
                            CommandStatus.TIMEOUT -> HttpStatusCode.GatewayTimeout
                            CommandStatus.ERROR -> HttpStatusCode.InternalServerError
                        }
                        call.respondText(
                            text = json.encodeToString(
                                com.brautopilot.app.core.model.CommandResult.serializer(),
                                result
                            ),
                            contentType = ContentType.Application.Json,
                            status = httpStatus
                        )
                    }

                    post("/v1/emergency-stop") {
                        if (!ensureAuthorized(call)) return@post
                        val result = loopController.executeCommand(
                            AgentCommand(type = CommandType.EMERGENCY_STOP, note = "HTTP /v1/emergency-stop")
                        )
                        call.respondText(
                            text = json.encodeToString(
                                com.brautopilot.app.core.model.CommandResult.serializer(),
                                result
                            ),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK
                        )
                    }

                    get("/v1/logs") {
                        if (!ensureAuthorized(call)) return@get
                        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 100
                        val entries = logger.entries.value.take(limit)
                        call.respondText(
                            text = json.encodeToString(
                                ListSerializer(com.brautopilot.app.core.model.ActionLogEntry.serializer()),
                                entries
                            ),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK
                        )
                    }

                    get("/v1/rules") {
                        if (!ensureAuthorized(call)) return@get
                        call.respondText(
                            text = ruleRepository.exportJson(),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK
                        )
                    }

                    post("/v1/rules") {
                        if (!ensureAuthorized(call)) return@post
                        val body = call.receiveText()
                        val parsed = runCatching {
                            json.decodeFromString(GameRule.serializer(), body)
                        }.getOrNull()
                        if (parsed == null) {
                            call.respondText(
                                text = json.encodeToString(
                                    ApiErrorResponse.serializer(),
                                    ApiErrorResponse("Некорректный JSON правила", "BAD_REQUEST")
                                ),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.BadRequest
                            )
                            return@post
                        }
                        val saveResult = runCatching { ruleRepository.upsertRule(parsed) }
                        if (saveResult.isFailure) {
                            call.respondText(
                                text = json.encodeToString(
                                    ApiErrorResponse.serializer(),
                                    ApiErrorResponse(saveResult.exceptionOrNull()?.message ?: "Ошибка сохранения", "INVALID_RULE")
                                ),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.BadRequest
                            )
                            return@post
                        }
                        call.respondText(
                            text = json.encodeToString(GameRule.serializer(), parsed),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.Created
                        )
                    }

                    webSocket("/v1/ws") {
                        val authHeader = call.request.header(HttpHeaders.Authorization)
                        if (!tokenManager.verifyAuthorizationHeader(authHeader)) {
                            logger.warn("LocalAPI", "Отклонён неавторизованный WebSocket клиент.")
                            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized"))
                            return@webSocket
                        }

                        logger.info("LocalAPI", "Подключён локальный WebSocket клиент.")
                        val hello = RelayEnvelope(
                            event = "status",
                            status = loopController.buildStatusSnapshot(),
                            timestampMs = timeProvider.nowMs()
                        )
                        send(Frame.Text(json.encodeToString(RelayEnvelope.serializer(), hello)))

                        for (frame in incoming) {
                            if (frame !is Frame.Text) continue
                            val text = frame.readText()
                            val command = runCatching {
                                json.decodeFromString(AgentCommand.serializer(), text)
                            }.getOrNull()

                            if (command == null) {
                                val err = json.encodeToString(
                                    ApiErrorResponse.serializer(),
                                    ApiErrorResponse("Некорректный JSON команды", "BAD_REQUEST")
                                )
                                send(Frame.Text(err))
                                continue
                            }

                            val result = loopController.executeCommand(command)
                            val response = RelayEnvelope(
                                event = "result",
                                result = result,
                                status = result.statusSnapshot,
                                timestampMs = timeProvider.nowMs()
                            )
                            send(Frame.Text(json.encodeToString(RelayEnvelope.serializer(), response)))
                        }
                    }
                }
            }
            engine.start(wait = false)
            server = engine
            isRunning = true
            logger.info("LocalAPI", "Локальный защищённый API запущен на http://$bindAddress:$port")
        }.onFailure { ex ->
            isRunning = false
            logger.error("LocalAPI", "Не удалось запустить локальный сервер: ${ex.message}")
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.stop(gracePeriodMillis = 500L, timeoutMillis = 1500L) }
        server = null
        if (isRunning) {
            isRunning = false
            logger.info("LocalAPI", "Локальный API остановлен.")
        }
    }

    private suspend fun ensureAuthorized(call: ApplicationCall): Boolean {
        val header = call.request.header(HttpHeaders.Authorization)
        if (!tokenManager.verifyAuthorizationHeader(header)) {
            call.respondText(
                text = json.encodeToString(
                    ApiErrorResponse.serializer(),
                    ApiErrorResponse(
                        error = "Требуется корректный Bearer-токен",
                        code = "UNAUTHORIZED"
                    )
                ),
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.Unauthorized
            )
            return false
        }
        return true
    }

    companion object {
        const val DEFAULT_BIND_ADDRESS = "127.0.0.1"
        const val DEFAULT_PORT = 8765
        private const val MAX_COMMAND_BODY_CHARS = 65_536
    }
}
