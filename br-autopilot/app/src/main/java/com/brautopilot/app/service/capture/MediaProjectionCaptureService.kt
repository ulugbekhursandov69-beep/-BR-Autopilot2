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
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.brautopilot.app.BRAutopilotApp
import com.brautopilot.app.MainActivity
import com.brautopilot.app.R
import com.brautopilot.app.core.model.ScreenFrame
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Foreground service managing MediaProjection screen capture on Android 10–15.
 * Registers MediaProjection.Callback before createVirtualDisplay() (required on API 34/35)
 * and reacts dynamically to orientation/resolution changes (portrait <-> Black Russia landscape).
 */
class MediaProjectionCaptureService : Service() {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val frameCounter = AtomicLong(1L)
    private var lastEncodedAtMs = 0L
    private var currentCaptureWidth = 0
    private var currentCaptureHeight = 0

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
                reconfigureVirtualDisplay(width, height)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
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
                startInForeground()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    app.logger.error("MediaProjection", "Разрешение на захват экрана не получено.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startProjection(resultCode, resultData)
            }

            else -> {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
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
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        val app = application as BRAutopilotApp
        stopCaptureInternal()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            app.logger.error("MediaProjection", "Не удалось получить экземпляр MediaProjection.")
            stopSelf()
            return
        }

        val thread = HandlerThread("br-capture-thread").apply { start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler
        mediaProjection = projection

        // Android 14/15 requirement: callback MUST be registered before createVirtualDisplay()
        projection.registerCallback(projectionCallback, handler)

        val (realW, realH) = getCurrentDisplaySize()
        app.frameBuffer.updateMetrics(realW, realH, getDisplayRotationDegrees())
        reconfigureVirtualDisplay(realW, realH)
        app.frameBuffer.setCaptureActive(true)
        app.logger.info("MediaProjection", "Захват экрана запущен (${currentCaptureWidth}x$currentCaptureHeight, исходный ${realW}x$realH).")
    }

    private fun reconfigureVirtualDisplay(rawWidth: Int, rawHeight: Int) {
        val projection = mediaProjection ?: return
        val handler = captureHandler ?: return

        val (targetW, targetH) = computeScaledSize(rawWidth, rawHeight, MAX_LONG_EDGE_PX)
        val densityDpi = resources.displayMetrics.densityDpi

        val oldReader = imageReader
        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ ir -> processImage(ir, rawWidth, rawHeight) }, handler)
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
    }

    private fun processImage(reader: ImageReader, rawWidth: Int, rawHeight: Int) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastEncodedAtMs < MIN_CAPTURE_INTERVAL_MS) return

            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride <= 0 || image.width <= 0 || image.height <= 0) return

            buffer.rewind()
            val rowPadding = (rowStride - pixelStride * image.width).coerceAtLeast(0)

            val bitmapWidth = image.width + rowPadding / pixelStride
            val rawBitmap = Bitmap.createBitmap(bitmapWidth, image.height, Bitmap.Config.ARGB_8888)
            rawBitmap.copyPixelsFromBuffer(buffer)

            val finalBitmap = if (bitmapWidth != image.width) {
                Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height).also {
                    rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }

            val jpegBytes = ByteArrayOutputStream().use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
            finalBitmap.recycle()

            val hash = sha256Hex(jpegBytes)
            val app = application as BRAutopilotApp
            val rotation = getDisplayRotationDegrees()
            app.frameBuffer.updateMetrics(rawWidth, rawHeight, rotation)
            app.frameBuffer.publishFrame(
                ScreenFrame(
                    frameId = frameCounter.getAndIncrement(),
                    width = image.width,
                    height = image.height,
                    rotationDegrees = rotation,
                    capturedAtMs = now,
                    jpegBytes = jpegBytes,
                    sha256 = hash
                )
            )
            lastEncodedAtMs = now
        } catch (ex: Throwable) {
            val app = application as BRAutopilotApp
            app.logger.error("MediaProjection", "Ошибка обработки кадра: ${ex.message}")
        } finally {
            image.close()
        }
    }

    private fun stopCaptureInternal() {
        val app = application as BRAutopilotApp
        app.frameBuffer.setCaptureActive(false)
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
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_0
        } else {
            wm.defaultDisplay.rotation
        }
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
            val manager = getSystemService(NotificationManager::class.java)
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
            Intent(this, MainActivity::class.java),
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

        private const val MAX_LONG_EDGE_PX = 1280
        private const val JPEG_QUALITY = 75
        private const val MIN_CAPTURE_INTERVAL_MS = 250L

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
