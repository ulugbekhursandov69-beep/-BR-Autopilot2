package com.brautopilot.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

data class DeviceCompatInfo(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val isAndroid15OrHigher: Boolean,
    val isTecnoOrTranssion: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val recommendations: List<String>
)

object DeviceCompatibility {
    fun inspect(context: Context): DeviceCompatInfo {
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val sdkInt = Build.VERSION.SDK_INT
        val isAndroid15 = sdkInt >= 35
        val normalizedMfg = manufacturer.lowercase()
        val isTecno = normalizedMfg.contains("tecno") ||
            normalizedMfg.contains("transsion") ||
            normalizedMfg.contains("infinix") ||
            model.lowercase().contains("spark")

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        val tips = mutableListOf<String>()
        if (!ignoringBattery) {
            tips += "Отключите оптимизацию батареи для BR Autopilot, чтобы система не завершала фоновый сервис."
        }
        if (isAndroid15) {
            tips += "Android 15 требует явного подтверждения MediaProjection для каждой новой сессии захвата экрана."
            tips += "Включите разрешение на уведомления, чтобы всегда видеть статус сервиса и кнопку аварийной остановки."
        }
        if (isTecno) {
            tips += "TECNO / HiOS: в настройках батареи включите режим без ограничений, отключите заморозку приложений и закрепите BR Autopilot в меню недавних."
            tips += "TECNO Spark 40 Pro: при запуске игры в альбомной ориентации захват экрана автоматически пересоздаёт VirtualDisplay под новое разрешение."
        }

        return DeviceCompatInfo(
            manufacturer = manufacturer,
            model = model,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = sdkInt,
            isAndroid15OrHigher = isAndroid15,
            isTecnoOrTranssion = isTecno,
            isIgnoringBatteryOptimizations = ignoringBattery,
            recommendations = tips
        )
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure {
                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
