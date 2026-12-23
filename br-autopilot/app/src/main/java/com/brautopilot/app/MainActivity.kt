package com.brautopilot.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brautopilot.app.ui.AutopilotScreen
import com.brautopilot.app.ui.MainViewModel
import com.brautopilot.app.ui.components.SplashScreen
import com.brautopilot.app.ui.theme.BRAutopilotTheme
import com.brautopilot.app.util.DeviceCompatibility

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.logCaptureInfo(
            if (granted) "Разрешение на уведомления предоставлено."
            else "Уведомления отклонены — на Android 15 включите их для стабильного отображения foreground service."
        )
        viewModel.refreshDeviceCompat()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        when {
            result.resultCode == Activity.RESULT_OK && data != null -> {
                viewModel.onMediaProjectionGranted(result.resultCode, data)
            }

            result.resultCode == Activity.RESULT_CANCELED -> {
                viewModel.reportCaptureError(
                    "Запрос захвата экрана отменён (resultCode=RESULT_CANCELED). Подтвердите системный диалог и нажмите «Захват экрана» снова."
                )
            }

            else -> {
                viewModel.reportCaptureError(
                    "Система не вернула разрешение MediaProjection (resultCode=${result.resultCode}, data=${data != null})."
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        setContent {
            BRAutopilotTheme {
                var showSplash by rememberSaveable { mutableStateOf(true) }
                if (showSplash) {
                    SplashScreen(onFinished = { showSplash = false })
                } else {
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    AutopilotScreen(
                        state = state,
                        maskedToken = viewModel.maskedToken(),
                        onRequestCapture = { launchMediaProjectionPrompt() },
                        onStopCapture = { viewModel.stopCapture() },
                        onOpenAccessibility = {
                            viewModel.logCaptureInfo("Открытие системных настроек Спец. возможностей.")
                            DeviceCompatibility.openAccessibilitySettings(this)
                        },
                        onOpenBatterySettings = { DeviceCompatibility.openBatteryOptimizationSettings(this) },
                        onOpenNotifications = { DeviceCompatibility.openNotificationSettings(this) },
                        onToggleLocalServer = { viewModel.toggleLocalServer() },
                        onStartAutonomous = { goal -> viewModel.startAutonomousMode(goal) },
                        onPrepareLocalModel = { viewModel.downloadAndInitializeLocalModel() },
                        onSelectLocalModel = { profile -> viewModel.selectLocalModel(profile) },
                        onStartLocalAgent = { goal -> viewModel.startLocalAgent(goal) },
                        onStopLocalAgent = { viewModel.stopLocalAgent() },
                        onStopAutonomous = { viewModel.stopAutonomousMode() },
                        onRunFullDiagnostics = { viewModel.runFullDiagnostics() },
                        onRunGestureTest = { kind -> viewModel.runGestureTest(kind) },
                        onTestBackGesture = { viewModel.testBackGesture() },
                        onSaveSettings = { cfg, token -> viewModel.saveSettings(cfg, token) },
                        onResetBudget = { viewModel.resetBudgetToday() },
                        onDismissBanner = { viewModel.dismissBanner() },
                        onEmergencyStop = { viewModel.triggerEmergencyStop() },
                        onResetEmergencyStop = { viewModel.resetEmergencyStop() },
                        onApprovePending = { viewModel.approvePendingCommand() },
                        onRejectPending = { viewModel.rejectPendingCommand() },
                        onToggleTokenVisibility = { viewModel.toggleTokenVisibility() },
                        onRotateToken = { viewModel.rotateApiToken() },
                        onConnectRelay = { url, token -> viewModel.connectRelay(url, token) },
                        onDisconnectRelay = { viewModel.disconnectRelay() },
                        onAddRule = viewModel::addVerifiedRule,
                        onDeleteRule = viewModel::deleteRule,
                        onClearLogs = viewModel::clearLogs,
                        onClearMessage = viewModel::clearMessage
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDeviceCompat()
    }

    private fun launchMediaProjectionPrompt() {
        viewModel.logCaptureInfo("Запрос системного разрешения MediaProjection...")
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (manager == null) {
            viewModel.reportCaptureError("Системный сервис MediaProjectionManager недоступен.")
            return
        }

        val primaryIntent: Intent = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            }
        } catch (ex: Throwable) {
            viewModel.logCaptureInfo("Fallback к стандартному Intent MediaProjection: ${ex.message}")
            manager.createScreenCaptureIntent()
        }

        try {
            mediaProjectionLauncher.launch(primaryIntent)
        } catch (ex: Throwable) {
            // Fallback for customized OEM ROMs (e.g., HiOS) if default-display config intent fails to launch.
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    viewModel.logCaptureInfo("Повторный запуск без MediaProjectionConfig...")
                    mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
                } else {
                    throw ex
                }
            } catch (fallbackEx: Throwable) {
                viewModel.reportCaptureError(
                    "Не удалось открыть системное окно захвата экрана: ${fallbackEx.javaClass.simpleName}: ${fallbackEx.message}"
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
