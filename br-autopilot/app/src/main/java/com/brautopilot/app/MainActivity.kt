package com.brautopilot.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brautopilot.app.ui.AutopilotScreen
import com.brautopilot.app.ui.MainViewModel
import com.brautopilot.app.ui.theme.BRAutopilotTheme
import com.brautopilot.app.util.DeviceCompatibility

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshDeviceCompat()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.onMediaProjectionGranted(result.resultCode, data)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        setContent {
            BRAutopilotTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                AutopilotScreen(
                    state = state,
                    maskedToken = viewModel.maskedToken(),
                    onRequestCapture = { launchMediaProjectionPrompt() },
                    onStopCapture = { viewModel.stopCapture() },
                    onOpenAccessibility = { DeviceCompatibility.openAccessibilitySettings(this) },
                    onOpenBatterySettings = { DeviceCompatibility.openBatteryOptimizationSettings(this) },
                    onOpenNotifications = { DeviceCompatibility.openNotificationSettings(this) },
                    onToggleLocalServer = { viewModel.toggleLocalServer() },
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

    override fun onResume() {
        super.onResume()
        viewModel.refreshDeviceCompat()
    }

    private fun launchMediaProjectionPrompt() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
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
