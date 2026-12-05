package com.example.sonicflow.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sonicflow.data.db.ExecutionLogEntity
import com.example.sonicflow.data.preferences.AccentTheme
import com.example.sonicflow.data.preferences.AppPreferences
import com.example.sonicflow.data.preferences.ButtonCornerStyle
import com.example.sonicflow.data.preferences.FloatingPanelConfig
import com.example.sonicflow.data.preferences.FloatingShape
import com.example.sonicflow.data.preferences.PerformanceMode
import com.example.sonicflow.data.preferences.ThemeMode
import com.example.sonicflow.engine.debug.DebugTelemetryState
import com.example.sonicflow.engine.performance.DevicePerformanceSnapshot
import com.example.sonicflow.permissions.PermissionSnapshot

enum class SettingsTab(val title: String) {
    PERMISSIONS("Permissions"),
    DIAGNOSTICS("Diagnostics"),
    LIVE_DEBUG("Live Debug"),
    PERFORMANCE("Performance"),
    CUSTOMIZE("Customize")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    initialTab: SettingsTab = SettingsTab.PERMISSIONS,
    preferences: AppPreferences,
    permissions: PermissionSnapshot,
    telemetry: DebugTelemetryState,
    performance: DevicePerformanceSnapshot,
    persistedLogs: List<ExecutionLogEntity>,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onScanCrossApp: () -> Unit,
    onLaunchTargetApp: () -> Unit,
    onSetPerformanceMode: (PerformanceMode) -> Unit,
    onSetTestMode: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentTheme: (AccentTheme) -> Unit,
    onSetFontScale: (Float) -> Unit,
    onSetButtonStyle: (ButtonCornerStyle) -> Unit,
    onToggleFloatingPanel: (Boolean) -> Unit,
    onUpdateFloatingConfig: ((FloatingPanelConfig) -> FloatingPanelConfig) -> Unit
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = activeTab.ordinal, edgePadding = 8.dp) {
            SettingsTab.entries.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    text = { Text(tab.title, maxLines = 1) },
                    modifier = Modifier.testTag("settings_tab_${tab.name.lowercase()}")
                )
            }
        }

        when (activeTab) {
            SettingsTab.PERMISSIONS -> PermissionsTabContent(
                permissions = permissions,
                onOpenAccessibility = onOpenAccessibility,
                onOpenOverlay = onOpenOverlay,
                onRequestMediaProjection = onRequestMediaProjection,
                onRequestNotifications = onRequestNotifications,
                onOpenBatterySettings = onOpenBatterySettings,
                onRefreshPermissions = onRefreshPermissions
            )
            SettingsTab.DIAGNOSTICS -> CrossAppDiagnosticsTabContent(
                preferences = preferences,
                permissions = permissions,
                telemetry = telemetry,
                onScanCrossApp = onScanCrossApp,
                onLaunchTargetApp = onLaunchTargetApp,
                onOpenAccessibility = onOpenAccessibility,
                onRequestMediaProjection = onRequestMediaProjection
            )
            SettingsTab.LIVE_DEBUG -> LiveDebugTabContent(
                telemetry = telemetry,
                persistedLogs = persistedLogs,
                testModeEnabled = preferences.testModeEnabled,
                onSetTestMode = onSetTestMode,
                onClearLogs = onClearLogs
            )
            SettingsTab.PERFORMANCE -> PerformanceTabContent(
                performance = performance,
                telemetry = telemetry,
                onSetPerformanceMode = onSetPerformanceMode
            )
            SettingsTab.CUSTOMIZE -> CustomizeTabContent(
                preferences = preferences,
                overlayEnabled = permissions.overlayEnabled,
                onSetThemeMode = onSetThemeMode,
                onSetAccentTheme = onSetAccentTheme,
                onSetFontScale = onSetFontScale,
                onSetButtonStyle = onSetButtonStyle,
                onToggleFloatingPanel = onToggleFloatingPanel,
                onUpdateFloatingConfig = onUpdateFloatingConfig,
                onOpenOverlay = onOpenOverlay
            )
        }
    }
}

@Composable
private fun CrossAppDiagnosticsTabContent(
    preferences: AppPreferences,
    permissions: PermissionSnapshot,
    telemetry: DebugTelemetryState,
    onScanCrossApp: () -> Unit,
    onLaunchTargetApp: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestMediaProjection: () -> Unit
) {
    val diag = telemetry.crossAppDiagnostics
    val hasBlocker = !diag.blockingReason.isNullOrBlank() || !permissions.accessibilityEnabled

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (hasBlocker) MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                else Color(0xFF00E676).copy(alpha = 0.12f),
                border = BorderStroke(
                    1.dp,
                    if (hasBlocker) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    else Color(0xFF00E676).copy(alpha = 0.5f)
                ),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.HealthAndSafety,
                                contentDescription = null,
                                tint = if (hasBlocker) MaterialTheme.colorScheme.error else Color(0xFF00E676)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cross-App Diagnostic Report", style = MaterialTheme.typography.titleMedium)
                        }
                        StatusBadge(
                            text = if (diag.externalWindowFound) "External OK" else if (permissions.accessibilityEnabled) "Self / Idle" else "Blocked",
                            color = if (diag.externalWindowFound) Color(0xFF00E676) else Color(0xFFFFB300)
                        )
                    }
                    Text(diag.diagnosticSummary, style = MaterialTheme.typography.bodyMedium)
                    if (!diag.blockingReason.isNullOrBlank()) {
                        Text(
                            text = "Why external UI may be blocked: ${diag.blockingReason}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onScanCrossApp,
                            modifier = Modifier.weight(1f).testTag("scan_cross_app_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Screen Now")
                        }
                        OutlinedButton(
                            onClick = onLaunchTargetApp,
                            enabled = preferences.selectedTargetPackage.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Target App")
                        }
                    }
                    if (!permissions.accessibilityEnabled || !permissions.mediaProjectionActive) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!permissions.accessibilityEnabled) {
                                OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.weight(1f)) {
                                    Text("Enable Accessibility")
                                }
                            }
                            if (!permissions.mediaProjectionActive) {
                                OutlinedButton(onClick = onRequestMediaProjection, modifier = Modifier.weight(1f)) {
                                    Text("Authorize OCR")
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Window & Capability Signals", style = MaterialTheme.typography.titleMedium)
                    DebugRow("Accessibility Service", if (diag.accessibilityConnected) "Connected" else "Disabled", isError = !diag.accessibilityConnected)
                    DebugRow("Selected Target App", preferences.selectedTargetPackage.ifBlank { "Any External App" })
                    DebugRow("Active Window Package", diag.activeWindowPackage.ifBlank { "Unknown" })
                    DebugRow("External Window Found", if (diag.externalWindowFound) "Yes" else "No (Sonic or System UI)")
                    DebugRow("Exposed Accessibility Nodes", "${diag.exposedNodeCount} (${diag.clickableNodeCount} clickable)")
                    DebugRow("OCR Fallback Nodes", "${diag.ocrNodeCount} lines")
                    DebugRow("Hardware Pressure Axis", if (diag.hardwarePressureSupported) "Exposed (read-only)" else "Not exposed")
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Last 4-Tier Action Dispatch", style = MaterialTheme.typography.titleMedium)
                    DebugRow("Target App", telemetry.lastActionTargetApp)
                    DebugRow("Target Element", telemetry.lastActionTargetElement)
                    DebugRow("Selected Tier", telemetry.lastActionMethod)
                    DebugRow(
                        "Outcome",
                        when (telemetry.lastActionSuccess) {
                            true -> "Success (${telemetry.lastActionLatencyMs}ms)"
                            false -> "Failed (${telemetry.lastActionLatencyMs}ms)"
                            null -> "No cross-app action dispatched yet"
                        },
                        isError = telemetry.lastActionSuccess == false
                    )
                }
            }
        }

        item {
            Text("Inspected UI Nodes (${telemetry.detectedUiElements.size})", style = MaterialTheme.typography.titleMedium)
        }
        items(telemetry.detectedUiElements.take(15)) { el ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.small
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = el.text.ifBlank { el.contentDescription.ifBlank { "(No label)" } },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "id='${el.viewId.ifBlank { "none" }}' • ${if (el.isClickable) "Clickable" else "Non-clickable"} • (${el.bounds.left.toInt()},${el.bounds.top.toInt()})→(${el.bounds.right.toInt()},${el.bounds.bottom.toInt()})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionsTabContent(
    permissions: PermissionSnapshot,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRefreshPermissions: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Permission Setup Manager", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Device OS: ${permissions.androidVersionLabel} • Least-privilege only (no GPS, mic, camera, or contacts).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onRefreshPermissions) { Text("Refresh") }
            }
        }

        item {
            PermissionItemCard(
                title = "1. Accessibility Service",
                granted = permissions.accessibilityEnabled,
                description = "Required for reading exposed UI trees, detecting buttons, and executing verified click/swipe gestures.",
                actionLabel = if (permissions.accessibilityEnabled) "Manage" else "Enable Service",
                onAction = onOpenAccessibility
            )
        }
        item {
            PermissionItemCard(
                title = "2. MediaProjection Screen Capture",
                granted = permissions.mediaProjectionActive,
                description = "Optional unless OCR monitoring is used. Android requires re-authorizing screen capture after app restart or system stop.",
                actionLabel = if (permissions.mediaProjectionActive) "Authorized" else "Authorize Capture",
                onAction = onRequestMediaProjection
            )
        }
        item {
            PermissionItemCard(
                title = "3. Display Over Other Apps",
                granted = permissions.overlayEnabled,
                description = "Required only for the movable Floating Control Panel overlay.",
                actionLabel = if (permissions.overlayEnabled) "Allowed" else "Allow Overlay",
                onAction = onOpenOverlay
            )
        }
        item {
            PermissionItemCard(
                title = "4. Foreground Service & Notifications",
                granted = permissions.notificationsGranted,
                description = "Displays ongoing automation controls and error alerts (required at runtime on Android 13+).",
                actionLabel = if (permissions.notificationsGranted) "Granted" else "Grant Notifications",
                onAction = onRequestNotifications
            )
        }
        item {
            PermissionItemCard(
                title = "5. Battery Optimization Exemption",
                granted = permissions.batteryOptimizationIgnored,
                description = "Recommended on OPPO ColorOS & Realme UI so background workflows aren't paused prematurely.",
                actionLabel = if (permissions.batteryOptimizationIgnored) "Unrestricted" else "Battery Settings",
                onAction = onOpenBatterySettings
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("6. Storage Access Framework (SAF)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Workflow JSON import/export uses Android's zero-permission document picker when you click Import or Export.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionItemCard(
    title: String,
    granted: Boolean,
    description: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (granted) Color(0xFF00E676).copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusBadge(
                    text = if (granted) "Granted" else "Not Active",
                    color = if (granted) Color(0xFF00E676) else MaterialTheme.colorScheme.error
                )
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun LiveDebugTabContent(
    telemetry: DebugTelemetryState,
    persistedLogs: List<ExecutionLogEntity>,
    testModeEnabled: Boolean,
    onSetTestMode: (Boolean) -> Unit,
    onClearLogs: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Live Automation State", style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Test Mode", style = MaterialTheme.typography.labelLarge)
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(checked = testModeEnabled, onCheckedChange = onSetTestMode)
                        }
                    }
                    DebugRow("Workflow", telemetry.currentWorkflowName)
                    DebugRow("Current Block", telemetry.currentBlockLabel)
                    DebugRow("Condition", telemetry.currentCondition)
                    DebugRow("Target App", "${telemetry.selectedTargetApp} (fg: ${telemetry.activeForegroundPackage.ifBlank { "—" }})")
                    DebugRow("Last Coordinate", telemetry.lastClickCoordinate)
                    DebugRow("Actual Interval", "Click: ${telemetry.actualClickIntervalMs}ms | OCR: ${telemetry.actualOcrIntervalMs}ms")
                    DebugRow("Last Success", telemetry.lastSuccessfulAction)
                    DebugRow("Execution Result", telemetry.executionResult)
                    if (!telemetry.errorMessage.isNullOrBlank()) {
                        DebugRow("Error", telemetry.errorMessage, isError = true)
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Detected UI Elements (${telemetry.detectedUiElements.size}) & OCR Text", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = telemetry.ocrDetectedText.ifBlank { "No OCR text captured yet." },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    telemetry.detectedUiElements.take(8).forEach { el ->
                        Text(
                            text = "• [${el.containerId}] ${el.text} (${if (el.isClickable) "clickable" else "view"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Execution Logs (${telemetry.liveLogs.size} live / ${persistedLogs.size} saved)", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onClearLogs) {
                    Icon(Icons.Filled.ClearAll, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }

        items(telemetry.liveLogs.take(50)) { entry ->
            val color = when (entry.level) {
                "ERROR" -> MaterialTheme.colorScheme.error
                "WARN" -> Color(0xFFFFB300)
                "TEST" -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.small
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("[${entry.level}] ${entry.source}", style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
                    Text(entry.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun DebugRow(label: String, value: String, isError: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PerformanceTabContent(
    performance: DevicePerformanceSnapshot,
    telemetry: DebugTelemetryState,
    onSetPerformanceMode: (PerformanceMode) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Performance Mode", style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            PerformanceMode.entries.forEach { mode ->
                val selected = performance.mode == mode
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    onClick = { onSetPerformanceMode(mode) },
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(mode.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(mode.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Live Hardware Telemetry", style = MaterialTheme.typography.titleMedium)
                    DebugRow("System RAM", "${performance.availableRamMb} MB free / ${performance.totalRamMb} MB total")
                    DebugRow("App JVM Heap", "${performance.usedAppHeapMb} MB")
                    DebugRow("CPU Cores", "${performance.cpuCores} cores (${performance.thermalStatusLabel})")
                    DebugRow("Low-RAM Profile", if (performance.isLowMemoryDevice) "Active (<=4GB optimization)" else "Standard")
                    DebugRow("Capture Scale", "${(performance.recommendedCaptureScale * 100).toInt()}%")
                    DebugRow("OCR Processing", "${telemetry.ocrRecognitionLatencyMs}ms (Capture: ${telemetry.ocrCaptureLatencyMs}ms)")
                    DebugRow("Click Latency", "${telemetry.actualClickIntervalMs}ms measured")
                    DebugRow("Workflow Step", "${telemetry.workflowCycleDurationMs}ms")
                    DebugRow("Battery Estimate", performance.batteryImpactEstimate)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomizeTabContent(
    preferences: AppPreferences,
    overlayEnabled: Boolean,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentTheme: (AccentTheme) -> Unit,
    onSetFontScale: (Float) -> Unit,
    onSetButtonStyle: (ButtonCornerStyle) -> Unit,
    onToggleFloatingPanel: (Boolean) -> Unit,
    onUpdateFloatingConfig: ((FloatingPanelConfig) -> FloatingPanelConfig) -> Unit,
    onOpenOverlay: () -> Unit
) {
    val floatCfg = preferences.floatingConfig
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Theme & Typography", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = preferences.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.name) }
                            )
                        }
                    }
                    Text("Accent Palette", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AccentTheme.entries.forEach { accent ->
                            FilterChip(
                                selected = preferences.accentTheme == accent,
                                onClick = { onSetAccentTheme(accent) },
                                label = { Text(accent.displayName) }
                            )
                        }
                    }
                    Text("Button Shape", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ButtonCornerStyle.entries.forEach { style ->
                            FilterChip(
                                selected = preferences.buttonCornerStyle == style,
                                onClick = { onSetButtonStyle(style) },
                                label = { Text(style.displayName) }
                            )
                        }
                    }
                    Text("Typography Scale: ${(preferences.fontScale * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = preferences.fontScale,
                        onValueChange = onSetFontScale,
                        valueRange = 0.85f..1.3f
                    )
                }
            }
        }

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
                        Text("Floating Control Panel", style = MaterialTheme.typography.titleMedium)
                        Switch(
                            checked = floatCfg.enabled,
                            onCheckedChange = { en ->
                                if (en && !overlayEnabled) onOpenOverlay() else onToggleFloatingPanel(en)
                            }
                        )
                    }
                    if (!overlayEnabled) {
                        Button(onClick = onOpenOverlay) { Text("Grant Overlay Permission") }
                    }
                    Text("Shape", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FloatingShape.entries.forEach { shape ->
                            FilterChip(
                                selected = floatCfg.shape == shape,
                                onClick = { onUpdateFloatingConfig { it.copy(shape = shape) } },
                                label = { Text(shape.displayName) }
                            )
                        }
                    }
                    Text("Size Scale: ${(floatCfg.scale * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = floatCfg.scale,
                        onValueChange = { s -> onUpdateFloatingConfig { it.copy(scale = s) } },
                        valueRange = 0.75f..1.35f
                    )
                    Text("Opacity: ${(floatCfg.opacity * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = floatCfg.opacity,
                        onValueChange = { o -> onUpdateFloatingConfig { it.copy(opacity = o) } },
                        valueRange = 0.35f..1.0f
                    )
                    Text("Overlay Color Accent", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Cyan", "Emerald", "Amber", "Crimson").forEachIndexed { idx, name ->
                            FilterChip(
                                selected = floatCfg.accentColorIndex == idx,
                                onClick = { onUpdateFloatingConfig { it.copy(accentColorIndex = idx) } },
                                label = { Text(name) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Compact Mode", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = floatCfg.compactMode,
                            onCheckedChange = { c -> onUpdateFloatingConfig { it.copy(compactMode = c) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Start / Pause Button", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = floatCfg.showStartPause,
                            onCheckedChange = { v -> onUpdateFloatingConfig { it.copy(showStartPause = v) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Stop Button", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = floatCfg.showStop,
                            onCheckedChange = { v -> onUpdateFloatingConfig { it.copy(showStop = v) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Emergency Stop Button", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = floatCfg.showEmergencyStop,
                            onCheckedChange = { v -> onUpdateFloatingConfig { it.copy(showEmergencyStop = v) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Speed & OCR Telemetry", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = floatCfg.showTelemetry,
                            onCheckedChange = { v -> onUpdateFloatingConfig { it.copy(showTelemetry = v) } }
                        )
                    }
                }
            }
        }
    }
}
