package com.brautopilot.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.rules.RuleCategory
import com.brautopilot.app.ui.components.ConnectionTab
import com.brautopilot.app.ui.components.LogsTab
import com.brautopilot.app.ui.components.OverviewTab
import com.brautopilot.app.ui.components.RulesTab
import com.brautopilot.app.ui.theme.BgPrimary
import com.brautopilot.app.ui.theme.BgSurface

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutopilotScreen(
    state: AutopilotUiState,
    maskedToken: String,
    onRequestCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenNotifications: () -> Unit,
    onToggleLocalServer: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onTestBackGesture: () -> Unit,
    onDismissBanner: () -> Unit,
    onEmergencyStop: () -> Unit,
    onResetEmergencyStop: () -> Unit,
    onApprovePending: () -> Unit,
    onRejectPending: () -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onRotateToken: () -> Unit,
    onConnectRelay: (String, String) -> Unit,
    onDisconnectRelay: () -> Unit,
    onAddRule: (RuleCategory, String, String, String, String, String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onClearLogs: () -> Unit,
    onClearMessage: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Пульт", "Связь", "Правила", "Журнал")
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.uiMessage) {
        val msg = state.uiMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onClearMessage()
    }

    Scaffold(
        containerColor = BgPrimary,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("BR Autopilot", fontWeight = FontWeight.Bold) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = BgSurface)
                )
                TabRow(selectedTabIndex = selectedTab, containerColor = BgSurface) {
                    tabs.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(title) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            when (selectedTab) {
                0 -> OverviewTab(
                    state = state,
                    onRequestCapture = onRequestCapture,
                    onStopCapture = onStopCapture,
                    onOpenAccessibility = onOpenAccessibility,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onOpenNotifications = onOpenNotifications,
                    onToggleLocalServer = onToggleLocalServer,
                    onRunDiagnostics = onRunDiagnostics,
                    onTestBackGesture = onTestBackGesture,
                    onDismissBanner = onDismissBanner,
                    onEmergencyStop = onEmergencyStop,
                    onResetEmergencyStop = onResetEmergencyStop,
                    onApprovePending = onApprovePending,
                    onRejectPending = onRejectPending
                )

                1 -> ConnectionTab(
                    state = state,
                    maskedToken = maskedToken,
                    onToggleTokenVisibility = onToggleTokenVisibility,
                    onRotateToken = onRotateToken,
                    onConnectRelay = onConnectRelay,
                    onDisconnectRelay = onDisconnectRelay
                )

                2 -> RulesTab(
                    rules = state.rules,
                    onAddRule = onAddRule,
                    onDeleteRule = onDeleteRule
                )

                3 -> LogsTab(
                    logs = state.logs,
                    onClearLogs = onClearLogs
                )
            }
        }
    }
}
