package com.example.sonicflow.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sonicflow.data.preferences.AppPreferences
import com.example.sonicflow.data.repository.WorkflowSummary
import com.example.sonicflow.engine.debug.AutomationRunStatus
import com.example.sonicflow.engine.debug.DebugTelemetryState
import com.example.sonicflow.engine.debug.OcrMonitorStatus
import com.example.sonicflow.engine.performance.DevicePerformanceSnapshot
import com.example.sonicflow.permissions.InstalledAppInfo
import com.example.sonicflow.permissions.PermissionSnapshot

@Composable
fun HomeScreen(
    preferences: AppPreferences,
    telemetry: DebugTelemetryState,
    workflows: List<WorkflowSummary>,
    permissions: PermissionSnapshot,
    performance: DevicePerformanceSnapshot,
    installedApps: List<InstalledAppInfo>,
    onMasterToggle: (Boolean) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onEmergencyStop: () -> Unit,
    onSelectWorkflow: (String) -> Unit,
    onSelectTargetApp: (String, String) -> Unit,
    onToggleFloatingPanel: (Boolean) -> Unit,
    onToggleTestMode: (Boolean) -> Unit,
    onLaunchTargetApp: () -> Unit,
    onNavigateToPermissions: () -> Unit,
    onNavigateToDiagnostics: () -> Unit,
    onNavigateToDebug: () -> Unit,
    onNavigateToFlowBuilder: () -> Unit
) {
    var showAppPicker by remember { mutableStateOf(false) }
    var showWorkflowMenu by remember { mutableStateOf(false) }

    val activeWorkflow = workflows.firstOrNull { it.definition.id == preferences.activeWorkflowId }
        ?: workflows.firstOrNull()

    val statusColor = when (telemetry.automationStatus) {
        AutomationRunStatus.RUNNING -> Color(0xFF00E676)
        AutomationRunStatus.PAUSED -> Color(0xFFFFB300)
        AutomationRunStatus.ERROR, AutomationRunStatus.EMERGENCY_STOPPED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Master Automation Switch Card
        item {
            val heroBrush = Brush.linearGradient(
                colors = if (preferences.masterAutomationEnabled) {
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                    )
                } else {
                    listOf(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    )
                }
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (preferences.masterAutomationEnabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .background(heroBrush)
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MASTER AUTOMATION",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (preferences.masterAutomationEnabled) "Engine Armed & Active"
                                else "Engine Disarmed (Zero Background Load)",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Switch(
                            checked = preferences.masterAutomationEnabled,
                            onCheckedChange = onMasterToggle,
                            modifier = Modifier.testTag("master_automation_toggle")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBadge(text = telemetry.automationStatus.label, color = statusColor)
                        if (preferences.testModeEnabled) {
                            StatusBadge(text = "TEST MODE", color = MaterialTheme.colorScheme.tertiary)
                        }
                        StatusBadge(
                            text = if (permissions.accessibilityEnabled) "Accessibility Ready" else "Accessibility Off",
                            color = if (permissions.accessibilityEnabled) Color(0xFF00E676) else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Permission Setup Warning if core Accessibility permission is off
        if (!permissions.accessibilityEnabled || !permissions.overlayEnabled) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onNavigateToPermissions),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Security,
                            contentDescription = "Setup permissions",
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Permissions Needed for Live Gestures",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Accessibility: ${if (permissions.accessibilityEnabled) "ON" else "OFF"} • Overlay: ${if (permissions.overlayEnabled) "ON" else "OFF"} • Tap to configure",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Target Application & Current Workflow Selectors
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("select_target_app_card")
                        .clickable { showAppPicker = true },
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Target App", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = preferences.selectedTargetAppName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = preferences.selectedTargetPackage.ifBlank { "Universal foreground" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("select_active_workflow_card")
                            .clickable { showWorkflowMenu = true },
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Active Flow", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = activeWorkflow?.definition?.name ?: "None",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${activeWorkflow?.definition?.blocks?.size ?: 0} blocks",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showWorkflowMenu,
                        onDismissRequest = { showWorkflowMenu = false }
                    ) {
                        workflows.forEach { summary ->
                            DropdownMenuItem(
                                text = { Text(summary.definition.name) },
                                onClick = {
                                    onSelectWorkflow(summary.definition.id)
                                    showWorkflowMenu = false
                                }
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onLaunchTargetApp,
                    enabled = preferences.selectedTargetPackage.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("launch_target_app_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (preferences.selectedTargetPackage.isNotBlank()) "Launch ${preferences.selectedTargetAppName}"
                        else "Pick Target App Above",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onNavigateToDiagnostics,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_diagnostics_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.HealthAndSafety, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cross-App Diagnostics", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Start / Pause / Resume / Stop Controls + Emergency Stop
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isRunning = telemetry.automationStatus == AutomationRunStatus.RUNNING
                val isPaused = telemetry.automationStatus == AutomationRunStatus.PAUSED
                Button(
                    onClick = {
                        when {
                            isRunning -> onPause()
                            isPaused -> onResume()
                            else -> onStart()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("home_start_pause_button")
                ) {
                    Icon(
                        imageVector = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        when {
                            isRunning -> "Pause"
                            isPaused -> "Resume"
                            else -> "Start Flow"
                        }
                    )
                }

                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier
                        .weight(0.75f)
                        .height(48.dp)
                        .testTag("home_stop_button")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Stop")
                }

                OutlinedButton(
                    onClick = onNavigateToFlowBuilder,
                    modifier = Modifier.height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Filled.AccountTree, contentDescription = "Open Flow Builder")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            EmergencyStopBannerButton(onEmergencyStop = onEmergencyStop)
        }

        // Live Telemetry Grid (OCR, Clicks, Speed, Performance)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val ocrColor = when (telemetry.ocrStatus) {
                        OcrMonitorStatus.ACTIVE -> Color(0xFF00E676)
                        OcrMonitorStatus.THROTTLED -> Color(0xFFFFB300)
                        OcrMonitorStatus.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                    MetricCard(
                        title = "OCR Status",
                        value = telemetry.ocrStatus.label,
                        subtitle = "Recog ${telemetry.ocrRecognitionLatencyMs}ms • Target ${telemetry.requestedOcrIntervalMs}ms",
                        icon = Icons.Filled.Visibility,
                        accentColor = ocrColor,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        title = "Click Counter",
                        value = "${telemetry.clickCount}",
                        subtitle = "Failed: ${telemetry.failedClickCount} • Last: ${telemetry.lastClickCoordinate}",
                        icon = Icons.Filled.TouchApp,
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricCard(
                        title = "Click Interval",
                        value = if (telemetry.actualClickIntervalMs > 0) "${telemetry.actualClickIntervalMs}ms" else "—",
                        subtitle = "Requested: ${telemetry.requestedClickIntervalMs}ms",
                        icon = Icons.Filled.Speed,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        title = "Performance",
                        value = performance.mode.displayName,
                        subtitle = "${performance.availableRamMb}MB free / ${performance.totalRamMb}MB • ${performance.thermalStatusLabel}",
                        icon = Icons.Filled.Memory,
                        accentColor = if (performance.isOverloaded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Floating Control Panel & Test Mode Quick Switches
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Floating Control Panel", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (permissions.overlayEnabled) "Movable overlay with Start/Pause/E-Stop"
                                    else "Requires Display Over Other Apps permission",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = preferences.floatingConfig.enabled,
                            onCheckedChange = { want ->
                                if (want && !permissions.overlayEnabled) {
                                    onNavigateToPermissions()
                                } else {
                                    onToggleFloatingPanel(want)
                                }
                            },
                            modifier = Modifier.testTag("floating_panel_toggle")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Safe Test Mode (Dry Run)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Logs intended actions without sending real clicks",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = preferences.testModeEnabled,
                            onCheckedChange = onToggleTestMode,
                            modifier = Modifier.testTag("test_mode_toggle")
                        )
                    }
                }
            }
        }

        // Live Cross-App Dispatcher & Execution Status Strip
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNavigateToDiagnostics),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("CROSS-APP ACTION DISPATCHER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        StatusBadge(
                            text = when (telemetry.lastActionSuccess) {
                                true -> "Success • ${telemetry.lastActionLatencyMs}ms"
                                false -> "Failed • ${telemetry.lastActionLatencyMs}ms"
                                null -> "Idle"
                            },
                            color = when (telemetry.lastActionSuccess) {
                                true -> Color(0xFF00E676)
                                false -> MaterialTheme.colorScheme.error
                                null -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Text("Target App: ${telemetry.lastActionTargetApp} (fg: ${telemetry.activeForegroundPackage.ifBlank { "none" }})", style = MaterialTheme.typography.bodyMedium)
                    Text("Target Element: ${telemetry.lastActionTargetElement}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Method Used: ${telemetry.lastActionMethod}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Live Execution Status Strip
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNavigateToDebug),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("LIVE EXECUTION TRACE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("View Full Debugger →", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text("Block: ${telemetry.currentBlockLabel}", style = MaterialTheme.typography.bodyMedium)
                    Text("Condition: ${telemetry.currentCondition}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Result: ${telemetry.executionResult}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    if (!telemetry.errorMessage.isNullOrBlank()) {
                        Text("Error: ${telemetry.errorMessage}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (showAppPicker) {
        TargetAppPickerSheet(
            apps = installedApps,
            selectedPackage = preferences.selectedTargetPackage,
            onSelect = onSelectTargetApp,
            onDismiss = { showAppPicker = false }
        )
    }
}
