package com.brautopilot.app.core.localai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

data class DeviceLoadSnapshot(
    val availableRamBytes: Long,
    val lowMemory: Boolean,
    val thermalStatus: Int,
    val recommendedDelayMs: Long,
    val shouldPauseInference: Boolean
)

class DeviceLoadMonitor(context: Context) {
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    fun snapshot(): DeviceLoadSnapshot {
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) powerManager.currentThermalStatus else 0
        val severe = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            thermal >= PowerManager.THERMAL_STATUS_SEVERE
        val moderate = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            thermal >= PowerManager.THERMAL_STATUS_MODERATE
        return DeviceLoadSnapshot(
            availableRamBytes = memory.availMem,
            lowMemory = memory.lowMemory,
            thermalStatus = thermal,
            recommendedDelayMs = when {
                severe -> 15_000L
                moderate -> 8_000L
                memory.lowMemory || memory.availMem < 500L * 1024L * 1024L -> 10_000L
                else -> 2_500L
            },
            shouldPauseInference = severe || memory.lowMemory || memory.availMem < 350L * 1024L * 1024L
        )
    }
}
