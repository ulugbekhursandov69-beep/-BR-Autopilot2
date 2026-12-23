package com.brautopilot.app.service.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.brautopilot.app.BRAutopilotApp
import com.brautopilot.app.MainActivity
import com.brautopilot.app.R
import com.brautopilot.app.core.model.ScreenFrame
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Foreground service managing MediaProjection screen capture on Android 10–15 (including TECNO HiOS).
 *
 * Key Android 14/15 safeguards:
 * - Calls startForeground(FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) strictly BEFORE getMediaProjection().
 * - Registers MediaProjection.Callback BEFORE createVirtualDisplay().
 * - Reads display rotation via DisplayManager (never Service.display, which throws
 *   UnsupportedOperationException on Android 11–15!).
 * - Reuses the single VirtualDisplay via resize() + surface swap on orientation changes.
 * - Reports every failure back to ActionLogger and ScreenFrameBuffer.lastError.
 */
class MediaProjectionCaptureService : Service() {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var displayManager: DisplayManager? = null

    private val frameCounter = AtomicLong(1L)
    private var lastEncodedAtMs = 0L
    private var currentCaptureWidth = 0
    private var currentCaptureHeight = 0
    private var lastRawWidth = 0
    private var lastRawHeight = 0

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY || mediaProjection == null) return
            val (newW, newH) = getCurrentDisplaySize()
            if (newW > 0 && newH > 0 && (newW != lastRawWidth || newH != lastRawHeight)) {
                val app = application as BRAutopilotApp
                app.logger.info("MediaProjection", "Поворот/размер дисплея изменился: ${newW}x$newH")
                runCatching { reconfigureVirtualDisplay(newW, newH) }
                    .onFailure { ex ->
                        reportCaptureFailure("Ошибка перенастройки VirtualDisplay: ${ex.message}", stopService = false)
                    }
            }
        }
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            val app = application as BRAutopilotApp
            app.logger.warn("MediaProjection", "Сессия захвата экрана остановлена системой или пользователем.")
            stopCaptureInternal()
            stopSelf()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 0 && height > 0) {
                val app = application as BRAutopilotApp
                app.logger.info("MediaProjection", "Изменение размера захваченного экрана: ${width}x$height")
                runCatching { reconfigureVirtualDisplay(width, height) }
                    .onFailure { ex ->
                        reportCaptureFailure("Ошибка resize VirtualDisplay: ${ex.message}", stopService = false)
                    }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as BRAutopilotApp
        when (intent?.action) {
            ACTION_STOP -> {
                app.logger.info("MediaProjection", "Запрошена остановка захвата экрана.")
                stopCaptureInternal()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_EMERGENCY_STOP -> {
                app.triggerEmergencyStop("Кнопка аварийной остановки в уведомлении")
                stopCaptureInternal()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                if (!startInForegroundSafe()) {
                    return START_NOT_STICKY
                }

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    reportCaptureFailure("Разрешение на захват экрана не передано в сервис (code=$resultCode).")
                    return START_NOT_STICKY
                }
                startProjection(resultCode, resultData)
            }

            else -> {
                app.logger.warn("MediaProjection", "Сервис запущен без действия — завершение.")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForegroundSafe(): Boolean {
        return try {
            ensureNotificationChannel()
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (ex: Throwable) {
            reportCaptureFailure("Не удалось запустить foreground service (MediaProjection): ${ex.javaClass.simpleName}: ${ex.message}")
            false
        }
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        val app = application as BRAutopilotApp
        stopCaptureInternal()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (manager == null) {
            reportCaptureFailure("Системный MediaProjectionManager недоступен на устройстве.")
            return
        }

        val projection = try {
            manager.getMediaProjection(resultCode, data)
        } catch (ex: Throwable) {
            reportCaptureFailure("Ошибка getMediaProjection(): ${ex.javaClass.simpleName}: ${ex.message}")
            return
        }

        if (projection == null) {
            reportCaptureFailure("Система вернула null вместо MediaProjection.")
            return
        }

        val thread = HandlerThread("br-capture-thread").apply { start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler
        mediaProjection = projection

        try {
            // Android 14/15 requirement: callback MUST be registered BEFORE createVirtualDisplay()
            projection.registerCallback(projectionCallback, handler)

            val (realW, realH) = getCurrentDisplaySize()
            val rotation = getDisplayRotationDegrees()
            app.frameBuffer.updateMetrics(realW, realH, rotation)

            reconfigureVirtualDisplay(realW, realH)
            displayManager?.registerDisplayListener(displayListener, handler)

            app.frameBuffer.setCaptureActive(true)
            app.logger.info(
                "MediaProjection",
                "Захват экрана запущен: буфер ${currentCaptureWidth}x$currentCaptureHeight, экран ${realW}x$realH, поворот ${rotation}°."
            )
        } catch (ex: Throwable) {
            reportCaptureFailure("Ошибка запуска VirtualDisplay: ${ex.javaClass.simpleName}: ${ex.message}")
        }
    }

    private fun reconfigureVirtualDisplay(rawWidth: Int, rawHeight: Int) {
        val projection = mediaProjection ?: return
        val handler = captureHandler ?: return

        val safeRawW = rawWidth.coerceAtLeast(1)
        val safeRawH = rawHeight.coerceAtLeast(1)
        lastRawWidth = safeRawW
        lastRawHeight = safeRawH

        val app = application as BRAutopilotApp
        val maxEdge = app.settingsRepository.current().captureMaxEdgePx.coerceIn(480, 1920)
        val (targetW, targetH) = computeScaledSize(safeRawW, safeRawH, maxEdge)
        val densityDpi = resources.displayMetrics.densityDpi.coerceAtLeast(1)

        val oldReader = imageReader
        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ ir -> processImage(ir, safeRawW, safeRawH) }, handler)
        imageReader = reader
        currentCaptureWidth = targetW
        currentCaptureHeight = targetH

        val existingDisplay = virtualDisplay
        if (existingDisplay != null) {
            // Android 14/15 forbids creating a second VirtualDisplay on the same MediaProjection token.
            existingDisplay.resize(targetW, targetH, densityDpi)
            existingDisplay.surface = reader.surface
        } else {
            virtualDisplay = projection.createVirtualDisplay(
                "BRAutopilotCapture",
                targetW,
                targetH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        }
        oldReader?.close()

        app.frameBuffer.updateMetrics(safeRawW, safeRawH, getDisplayRotationDegrees())
    }

    private fun processImage(reader: ImageReader, rawWidth: Int, rawHeight: Int) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        var rawBitmap: Bitmap? = null
        var finalBitmap: Bitmap? = null
        try {
            val app = application as BRAutopilotApp
            val captureCfg = app.settingsRepository.current()
            val minIntervalMs = captureCfg.captureIntervalMs.coerceIn(150L, 5_000L)
            val jpegQuality = captureCfg.captureJpegQuality.coerceIn(35, 95)

            val now = System.currentTimeMillis()
            if (lastEncodedAtMs > 0L && now - lastEncodedAtMs < minIntervalMs) return

            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val width = image.width
            val height = image.height
            if (pixelStride <= 0 || width <= 0 || height <= 0) return

            buffer.rewind()
            val rowPadding = (rowStride - pixelStride * width).coerceAtLeast(0)
            val bitmapWidth = width + rowPadding / pixelStride
            val requiredBytes = bitmapWidth * height * pixelStride

            rawBitmap = if (buffer.remaining() >= requiredBytes && rowPadding % pixelStride == 0) {
                Bitmap.createBitmap(bitmapWidth, height, Bitmap.Config.ARGB_8888).also {
                    it.copyPixelsFromBuffer(buffer)
                }
            } else {
                // Safe row-by-row copy for OEM/MediaTek buffers with unusual stride alignment.
                val packed = ByteArray(width * height * pixelStride)
                val rowBytes = width * pixelStride
                for (row in 0 until height) {
                    val srcPos = row * rowStride
                    if (srcPos + rowBytes <= buffer.limit()) {
                        buffer.position(srcPos)
                        buffer.get(packed, row * rowBytes, rowBytes)
                    }
                }
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                    it.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(packed))
                }
            }

            finalBitmap = if (rawBitmap.width != width || rawBitmap.height != height) {
                Bitmap.createBitmap(rawBitmap, 0, 0, width, height)
            } else {
                rawBitmap
            }

            val jpegBytes = ByteArrayOutputStream().use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                out.toByteArray()
            }

            val hash = sha256Hex(jpegBytes)
            val rotation = getDisplayRotationDegrees()
            app.frameBuffer.updateMetrics(rawWidth, rawHeight, rotation)
            app.frameBuffer.publishFrame(
                ScreenFrame(
                    frameId = frameCounter.getAndIncrement(),
                    width = width,
                    height = height,
                    rotationDegrees = rotation,
                    capturedAtMs = now,
                    jpegBytes = jpegBytes,
                    sha256 = hash
                )
            )
            lastEncodedAtMs = now
        } catch (ex: Throwable) {
            val app = application as BRAutopilotApp
            val msg = "Ошибка обработки кадра: ${ex.javaClass.simpleName}: ${ex.message}"
            app.frameBuffer.setError(msg)
            app.logger.error("MediaProjection", msg)
        } finally {
            if (finalBitmap != null && finalBitmap !== rawBitmap) {
                runCatching { finalBitmap.recycle() }
            }
            runCatching { rawBitmap?.recycle() }
            runCatching { image.close() }
        }
    }

    private fun reportCaptureFailure(message: String, stopService: Boolean = true) {
        val app = application as BRAutopilotApp
        app.frameBuffer.setError(message)
        app.frameBuffer.setCaptureActive(false)
        app.logger.error("MediaProjection", message)
        if (stopService) {
            stopCaptureInternal()
            stopSelf()
        }
    }

    private fun stopCaptureInternal() {
        val app = application as BRAutopilotApp
        app.frameBuffer.setCaptureActive(false)
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        lastEncodedAtMs = 0L
    }

    override fun onDestroy() {
        stopCaptureInternal()
        super.onDestroy()
    }

    private fun getCurrentDisplaySize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
    }

    private fun getDisplayRotationDegrees(): Int {
        // IMPORTANT: Inside a non-visual Service on Android 11–15, calling Service.display throws
        // UnsupportedOperationException! Always query DisplayManager for DEFAULT_DISPLAY instead.
        val rotation = runCatching {
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
        }.getOrNull() ?: Surface.ROTATION_0

        return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    private fun computeScaledSize(width: Int, height: Int, maxLongEdge: Int): Pair<Int, Int> {
        val longEdge = maxOf(width, height)
        if (longEdge <= maxLongEdge) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val scale = maxLongEdge.toDouble() / longEdge.toDouble()
        val scaledW = (width * scale).toInt().coerceAtLeast(1)
        val scaledH = (height * scale).toInt().coerceAtLeast(1)
        return scaledW to scaledH
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val emergencyIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MediaProjectionCaptureService::class.java).apply {
                action = ACTION_EMERGENCY_STOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.action_emergency_stop), emergencyIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "br_autopilot_capture_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START = "com.brautopilot.app.action.START_CAPTURE"
        const val ACTION_STOP = "com.brautopilot.app.action.STOP_CAPTURE"
        const val ACTION_EMERGENCY_STOP = "com.brautopilot.app.action.EMERGENCY_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun createStartIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, MediaProjectionCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun createStopIntent(context: Context): Intent =
            Intent(context, MediaProjectionCaptureService::class.java).apply {
                action = ACTION_STOP
            }
    }
}
