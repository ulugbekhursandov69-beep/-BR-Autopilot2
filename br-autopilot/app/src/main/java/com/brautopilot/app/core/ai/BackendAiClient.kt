package com.brautopilot.app.core.ai

import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.ScreenPayload
import com.brautopilot.app.core.rules.GameRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

@Serializable
data class BackendHealthResult(
    val reachable: Boolean,
    val status: String = "unknown",
    val openaiConfigured: Boolean = false,
    val defaultModel: String = "",
    val latencyMs: Long = 0L,
    val error: String? = null
)

@Serializable
data class AnalyzeScreenRequest(
    val goal: String,
    val model: String,
    val frame: ScreenPayload,
    val knownRules: List<RuleSummaryForAi> = emptyList(),
    val previousFeedback: String? = null,
    val stepIndex: Int = 0
)

@Serializable
data class RuleSummaryForAi(
    val id: String,
    val category: String,
    val name: String,
    val description: String,
    val confidence: Double,
    val verified: Boolean
)

@Serializable
data class AiDecisionResponse(
    val goalComplete: Boolean = false,
    val summary: String = "",
    val command: AgentCommand? = null,
    val modelUsed: String = "",
    val estimatedCostUsd: Double = 0.0,
    val matchedRuleId: String? = null,
    val latencyMs: Long = 0L
)

@Serializable
data class VerificationReportRequest(
    val frameId: Long,
    val commandId: String,
    val commandType: String,
    val status: String,
    val screenChanged: Boolean?,
    val message: String,
    val matchedRuleId: String? = null
)

/**
 * HTTPS client connecting Android to the user's secure Backend/Relay proxy.
 * The OpenAI API key NEVER resides inside the APK — only the backend server reads OPENAI_API_KEY.
 */
class BackendAiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun validateBackendUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("URL backend не настроен."))
        }
        val uri = runCatching { URI(trimmed) }.getOrElse {
            return Result.failure(IllegalArgumentException("Некорректный формат URL backend."))
        }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase().orEmpty()
        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "10.0.2.2"
        if (scheme == "https") {
            return Result.success(trimmed)
        }
        if (scheme == "http" && isLoopback) {
            return Result.success(trimmed)
        }
        return Result.failure(
            IllegalArgumentException("Разрешён только HTTPS (http допустим лишь для localhost/127.0.0.1).")
        )
    }

    suspend fun checkHealth(rawUrl: String, authToken: String): BackendHealthResult = withContext(Dispatchers.IO) {
        val validUrl = validateBackendUrl(rawUrl).getOrElse { ex ->
            return@withContext BackendHealthResult(reachable = false, error = ex.message)
        }
        val started = System.currentTimeMillis()
        val reqBuilder = Request.Builder()
            .url("$validUrl/health")
            .get()
        if (authToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${authToken.trim()}")
        }
        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val latency = System.currentTimeMillis() - started
                val bodyText = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext BackendHealthResult(
                        reachable = false,
                        status = "http_${resp.code}",
                        latencyMs = latency,
                        error = "HTTP ${resp.code}: ${bodyText.take(180)}"
                    )
                }
                val parsed = runCatching {
                    json.decodeFromString(BackendHealthPayload.serializer(), bodyText)
                }.getOrNull()
                BackendHealthResult(
                    reachable = true,
                    status = parsed?.status ?: "ok",
                    openaiConfigured = parsed?.openaiConfigured ?: false,
                    defaultModel = parsed?.defaultModel.orEmpty(),
                    latencyMs = latency
                )
            }
        }.getOrElse { ex ->
            BackendHealthResult(
                reachable = false,
                latencyMs = System.currentTimeMillis() - started,
                error = "${ex.javaClass.simpleName}: ${ex.message}"
            )
        }
    }

    suspend fun analyzeScreen(
        rawUrl: String,
        authToken: String,
        goal: String,
        model: String,
        frame: ScreenPayload,
        rules: List<GameRule>,
        previousFeedback: String?,
        stepIndex: Int,
        maxRetries: Int = 2
    ): Result<AiDecisionResponse> = withContext(Dispatchers.IO) {
        val validUrl = validateBackendUrl(rawUrl).getOrElse { return@withContext Result.failure(it) }
        val payload = AnalyzeScreenRequest(
            goal = goal,
            model = model,
            frame = frame,
            knownRules = rules.take(30).map { r ->
                RuleSummaryForAi(
                    id = r.id,
                    category = r.category.name.lowercase(),
                    name = r.name,
                    description = r.description,
                    confidence = r.confidence,
                    verified = r.verified
                )
            },
            previousFeedback = previousFeedback,
            stepIndex = stepIndex
        )
        val bodyStr = json.encodeToString(AnalyzeScreenRequest.serializer(), payload)

        var lastError: Throwable? = null
        for (attempt in 0..maxRetries) {
            val reqBuilder = Request.Builder()
                .url("$validUrl/api/analyze")
                .post(bodyStr.toRequestBody(jsonMedia))
            if (authToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${authToken.trim()}")
            }
            val started = System.currentTimeMillis()
            val outcome = runCatching {
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val retryable = resp.code == 429 || resp.code >= 500
                        val ex = BackendHttpException(resp.code, text.take(260), retryable)
                        throw ex
                    }
                    val parsed = json.decodeFromString(AiDecisionResponse.serializer(), text)
                    parsed.copy(latencyMs = System.currentTimeMillis() - started)
                }
            }
            if (outcome.isSuccess) return@withContext outcome
            val ex = outcome.exceptionOrNull()
            lastError = ex
            val shouldRetry = attempt < maxRetries && (ex !is BackendHttpException || ex.retryable)
            if (shouldRetry) {
                delay(500L * (attempt + 1))
            } else {
                break
            }
        }
        Result.failure(lastError ?: IllegalStateException("Ошибка запроса к AI backend"))
    }

    suspend fun reportVerification(
        rawUrl: String,
        authToken: String,
        report: VerificationReportRequest
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val validUrl = validateBackendUrl(rawUrl).getOrElse { return@withContext Result.failure(it) }
        val bodyStr = json.encodeToString(VerificationReportRequest.serializer(), report)
        val reqBuilder = Request.Builder()
            .url("$validUrl/api/verify")
            .post(bodyStr.toRequestBody(jsonMedia))
        if (authToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${authToken.trim()}")
        }
        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
            }
            Unit
        }
    }

    @Serializable
    private data class BackendHealthPayload(
        val status: String = "ok",
        val openaiConfigured: Boolean = false,
        val defaultModel: String = ""
    )

    private class BackendHttpException(
        val code: Int,
        val body: String,
        val retryable: Boolean
    ) : RuntimeException("Backend HTTP $code: $body")
}
