package com.brautopilot.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brautopilot.app.core.localai.LocalModelProfile
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.rules.RuleCategory
import com.brautopilot.app.core.settings.AppSettings
import com.brautopilot.app.ui.components.BrandLogoCanvas
import com.brautopilot.app.ui.components.DiagnosticsTab
import com.brautopilot.app.ui.components.LogsTab
import com.brautopilot.app.ui.components.LocalAiTab
import com.brautopilot.app.ui.components.OverviewTab
import com.brautopilot.app.ui.components.RulesTab
import com.brautopilot.app.ui.components.SettingsTab
import com.brautopilot.app.ui.components.TestLabTab
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgPrimary
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.TextMuted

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
    onStartAutonomous: (String) -> Unit,
    onPrepareLocalModel: () -> Unit,
    onSelectLocalModel: (LocalModelProfile) -> Unit,
    onStartLocalAgent: (String) -> Unit,
    onStopLocalAgent: () -> Unit,
    onStopAutonomous: () -> Unit,
    onRunFullDiagnostics: () -> Unit,
    onRunGestureTest: (CommandType) -> Unit,
    onTestBackGesture: () -> Unit,
    onSaveSettings: (AppSettings, String) -> Unit,
    onResetBudget: () -> Unit,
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
    val tabs = listOf("Пульт", "Тесты", "Диагн.", "Знания", "Журнал", "Настр.", "Локальный ИИ")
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
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BrandLogoCanvas(modifier = Modifier.size(30.dp), glowAlpha = 0.8f)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "BR AUTOPILOT ULTIMATE",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AccentEmerald
                                )
                                Text(
                                    text = "SALAM_BRAT GAMES  •  v3.0.0",
                                    fontSize = 10.sp,
                                    color = AccentCyan,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = BgSurface)
                )
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = BgSurface,
                    edgePadding = 8.dp
                ) {
                    tabs.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(title, fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Text(
                text = "Created by Улугбек Хурсандов  •  © 2026 SALAM_BRAT GAMES",
                fontSize = 11.sp,
                color = TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgSurface)
                    .padding(vertical = 8.dp)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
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
                    onStartAutonomous = onStartAutonomous,
                    onStopAutonomous = onStopAutonomous,
                    onOpenDiagnosticsTab = { selectedTab = 2 },
                    onOpenSettingsTab = { selectedTab = 5 },
                    onOpenLogsTab = { selectedTab = 4 },
                    onTestBackGesture = onTestBackGesture,
                    onDismissBanner = onDismissBanner,
                    onEmergencyStop = onEmergencyStop,
                    onResetEmergencyStop = onResetEmergencyStop,
                    onApprovePending = onApprovePending,
                    onRejectPending = onRejectPending
                )

                1 -> TestLabTab(
                    lab = state.gestureLab,
                    accessibilityConnected = state.accessibilityConnected,
                    onRunTest = onRunGestureTest,
                    onOpenAccessibility = onOpenAccessibility
                )

                2 -> DiagnosticsTab(
                    items = state.diagnostics,
                    running = state.diagnosticsRunning,
                    onRunFullDiagnostics = onRunFullDiagnostics
                )

                3 -> RulesTab(
                    rules = state.rules,
                    onAddRule = onAddRule,
                    onDeleteRule = onDeleteRule
                )

                4 -> LogsTab(
                    logs = state.logs,
                    onClearLogs = onClearLogs
                )

                5 -> SettingsTab(
                    state = state,
                    maskedToken = maskedToken,
                    onSaveSettings = onSaveSettings,
                    onResetBudget = onResetBudget,
                    onToggleTokenVisibility = onToggleTokenVisibility,
                    onRotateToken = onRotateToken,
                    onConnectRelay = onConnectRelay,
                    onDisconnectRelay = onDisconnectRelay
                )

                6 -> LocalAiTab(
                    state = state,
                    onPrepareModel = onPrepareLocalModel,
                    onSelectModel = onSelectLocalModel,
                    onStart = onStartLocalAgent,
                    onStop = onStopLocalAgent
                )
            }
        }
    }
}
