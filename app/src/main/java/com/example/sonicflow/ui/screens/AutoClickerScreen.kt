package com.example.sonicflow.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.sonicflow.engine.click.ClickActionKind
import com.example.sonicflow.engine.click.ClickEngineConfig
import com.example.sonicflow.engine.click.ClickEngineMetrics
import com.example.sonicflow.engine.click.ClickMode
import com.example.sonicflow.engine.click.ClickPoint
import kotlin.math.roundToInt

private val SPEED_PRESETS = listOf(10L, 20L, 30L, 50L, 100L, 250L, 500L, 1000L)

@Composable
fun AutoClickerScreen(
    config: ClickEngineConfig,
    metrics: ClickEngineMetrics,
    testMode: Boolean,
    onUpdateConfig: ((ClickEngineConfig) -> ClickEngineConfig) -> Unit,
    onAddPoint: () -> Unit,
    onUpdatePoint: (String, (ClickPoint) -> ClickPoint) -> Unit,
    onRemovePoint: (String) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onEmergencyStop: () -> Unit,
    onOneShotTap: (Float, Float) -> Unit
) {
    var intervalInput by remember(config.targetIntervalMs) { mutableStateOf(config.targetIntervalMs.toString()) }
    var padOrigin by remember { mutableStateOf(Offset.Zero) }
    var localPadTap by remember { mutableStateOf(Offset(180f, 120f)) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Dual Interval & Execution Telemetry Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("HIGH-SPEED CLICK ENGINE", style = MaterialTheme.typography.titleMedium)
                        StatusBadge(
                            text = when {
                                metrics.isPaused -> "Paused"
                                metrics.isRunning -> "Running"
                                else -> "Ready"
                            },
                            color = when {
                                metrics.isPaused -> Color(0xFFFFB300)
                                metrics.isRunning -> Color(0xFF00E676)
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Requested Target", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${metrics.requestedIntervalMs} ms", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Actual Measured", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (metrics.actualMeasuredIntervalMs > 0) "${metrics.actualMeasuredIntervalMs} ms" else "—",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Verified / Failed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${metrics.totalSucceeded} / ${metrics.totalFailed}", style = MaterialTheme.typography.titleLarge)
                        }
                    }

                    Text(
                        text = "Note: 10ms is a monotonic scheduler target. Actual Android touch completion depends on OS accessibility gesture dispatch & hardware refresh rate.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!metrics.lastError.isNullOrBlank()) {
                        Text(
                            text = "Last Error: ${metrics.lastError}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Mode Selection
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Click Mode", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ClickMode.entries.forEach { mode ->
                        FilterChip(
                            selected = config.mode == mode,
                            onClick = { onUpdateConfig { it.copy(mode = mode) } },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
            }
        }

        // Speed Interval Input + Slider + Presets (10ms - 2000ms)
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
                        Text("Interval Target (10ms – 2000ms)", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = intervalInput,
                            onValueChange = { raw ->
                                intervalInput = raw.filter { it.isDigit() }
                                val parsed = intervalInput.toLongOrNull()
                                if (parsed != null) {
                                    onUpdateConfig { it.copy(targetIntervalMs = parsed.coerceIn(10L, 2000L)) }
                                }
                            },
                            modifier = Modifier
                                .width(110.dp)
                                .testTag("click_interval_input"),
                            suffix = { Text("ms") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                    }

                    Slider(
                        value = config.targetIntervalMs.toFloat(),
                        onValueChange = { v ->
                            val rounded = v.roundToInt().toLong().coerceIn(10L, 2000L)
                            intervalInput = rounded.toString()
                            onUpdateConfig { it.copy(targetIntervalMs = rounded) }
                        },
                        valueRange = 10f..2000f
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SPEED_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = config.targetIntervalMs == preset,
                                onClick = {
                                    intervalInput = preset.toString()
                                    onUpdateConfig { it.copy(targetIntervalMs = preset) }
                                },
                                label = { Text("${preset}ms") }
                            )
                        }
                    }
                }
            }
        }

        // Delays & Execution Count
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Delays & Repeat Limits", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = config.clickDurationMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(clickDurationMs = v.coerceIn(10L, 2000L)) } }
                            },
                            label = { Text("Click Hold (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = config.swipeDurationMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(swipeDurationMs = v.coerceIn(50L, 3000L)) } }
                            },
                            label = { Text("Swipe Dur (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = config.initialDelayMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(initialDelayMs = v.coerceIn(0L, 60_000L)) } }
                            },
                            label = { Text("Initial Delay (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = config.repeatDelayMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(repeatDelayMs = v.coerceIn(10L, 60_000L)) } }
                            },
                            label = { Text("Cycle Delay (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedTextField(
                            value = config.maxExecutionCount.toString(),
                            onValueChange = { s ->
                                s.toIntOrNull()?.let { v -> onUpdateConfig { it.copy(maxExecutionCount = v.coerceIn(1, 100_000)) } }
                            },
                            enabled = !config.unlimited,
                            label = { Text("Max Executions") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Unlimited", style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(
                                checked = config.unlimited,
                                onCheckedChange = { u -> onUpdateConfig { it.copy(unlimited = u) } }
                            )
                        }
                    }
                }
            }
        }

        // Interactive Coordinate Touch Pad
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Interactive Coordinate Pad", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tap to capture real screen coordinate for Target 1",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val first = config.points.firstOrNull()
                                if (first != null) onOneShotTap(first.x, first.y)
                            }
                        ) {
                            Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (testMode) "Dry Tap" else "Test Tap")
                        }
                    }

                    val primaryColor = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                MaterialTheme.shapes.small
                            )
                            .onGloballyPositioned { coords ->
                                padOrigin = coords.positionInRoot()
                            }
                            .pointerInput(config.points.firstOrNull()?.id) {
                                detectTapGestures { offset ->
                                    localPadTap = offset
                                    val screenX = padOrigin.x + offset.x
                                    val screenY = padOrigin.y + offset.y
                                    val firstId = config.points.firstOrNull()?.id ?: return@detectTapGestures
                                    onUpdatePoint(firstId) { pt -> pt.copy(x = screenX, y = screenY) }
                                }
                            }
                            .pointerInput(config.points.firstOrNull()?.id) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        localPadTap = start
                                        val firstId = config.points.firstOrNull()?.id ?: return@detectDragGestures
                                        onUpdatePoint(firstId) {
                                            it.copy(x = padOrigin.x + start.x, y = padOrigin.y + start.y)
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val firstId = config.points.firstOrNull()?.id ?: return@detectDragGestures
                                        onUpdatePoint(firstId) {
                                            it.copy(
                                                endX = padOrigin.x + change.position.x,
                                                endY = padOrigin.y + change.position.y
                                            )
                                        }
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(color = primaryColor.copy(alpha = 0.25f), radius = 26f, center = localPadTap)
                            drawCircle(color = primaryColor, radius = 8f, center = localPadTap)
                        }
                        val first = config.points.firstOrNull()
                        Text(
                            text = if (first != null) "Target 1: (${first.x.toInt()}, ${first.y.toInt()})" else "Tap anywhere here",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                        )
                    }
                }
            }
        }

        // Multi-Point Sequence List
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Action Points (${config.points.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = onAddPoint) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Point")
                    }
                }

                config.points.forEachIndexed { idx, pt ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${idx + 1}. ${pt.label} (${pt.kind.displayName})", style = MaterialTheme.typography.titleMedium)
                                if (config.points.size > 1) {
                                    IconButton(onClick = { onRemovePoint(pt.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Remove point", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ClickActionKind.entries.forEach { kind ->
                                    FilterChip(
                                        selected = pt.kind == kind,
                                        onClick = { onUpdatePoint(pt.id) { it.copy(kind = kind) } },
                                        label = { Text(kind.displayName) }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = pt.x.toInt().toString(),
                                    onValueChange = { s ->
                                        s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(x = v) } }
                                    },
                                    label = { Text("X") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = pt.y.toInt().toString(),
                                    onValueChange = { s ->
                                        s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(y = v) } }
                                    },
                                    label = { Text("Y") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = pt.delayAfterMs.toString(),
                                    onValueChange = { s ->
                                        s.toLongOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(delayAfterMs = v.coerceIn(10L, 10_000L)) } }
                                    },
                                    label = { Text("Delay ms") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1.1f),
                                    singleLine = true
                                )
                            }
                            if (pt.kind == ClickActionKind.SWIPE) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = pt.endX.toInt().toString(),
                                        onValueChange = { s ->
                                            s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(endX = v) } }
                                        },
                                        label = { Text("End X") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = pt.endY.toInt().toString(),
                                        onValueChange = { s ->
                                            s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(endY = v) } }
                                        },
                                        label = { Text("End Y") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Start / Pause / Stop / E-Stop Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        when {
                            metrics.isRunning && !metrics.isPaused -> onPause()
                            metrics.isRunning && metrics.isPaused -> onResume()
                            else -> onStart()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("clicker_start_button")
                ) {
                    Icon(
                        imageVector = if (metrics.isRunning && !metrics.isPaused) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        when {
                            metrics.isRunning && !metrics.isPaused -> "Pause Clicker"
                            metrics.isRunning && metrics.isPaused -> "Resume Clicker"
                            else -> if (testMode) "Start (Test Mode)" else "Start Clicker"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier
                        .weight(0.75f)
                        .height(48.dp)
                        .testTag("clicker_stop_button")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Stop")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            EmergencyStopBannerButton(onEmergencyStop = onEmergencyStop)
        }
    }
}
