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
import androidx.compose.ui.graphics.StrokeCap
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
import com.example.sonicflow.engine.click.HardwarePressureCapability
import kotlin.math.roundToInt

private val SPEED_PRESETS = listOf(10L, 20L, 30L, 50L, 100L, 250L, 500L, 1000L)

@Composable
fun AutoClickerScreen(
    config: ClickEngineConfig,
    metrics: ClickEngineMetrics,
    hardwarePressureCapability: HardwarePressureCapability,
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
    onOneShotTap: (Float, Float) -> Unit,
    onOneShotGesture: (ClickPoint) -> Unit
) {
    var intervalInput by remember(config.targetIntervalMs) { mutableStateOf(config.targetIntervalMs.toString()) }
    var padOrigin by remember { mutableStateOf(Offset.Zero) }
    var localPadTap by remember { mutableStateOf(Offset(140f, 110f)) }
    var localPadEnd by remember { mutableStateOf(Offset(340f, 110f)) }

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
                        text = "Method: ${metrics.lastGestureMethod} • Target ${metrics.requestedIntervalMs}ms",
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

        // Honest Hardware Pressure / Touch Capability Notice
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(
                    1.dp,
                    if (hardwarePressureCapability.pressureAxisExposed) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else Color(0xFFFFB300).copy(alpha = 0.5f)
                ),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Touch & Pressure Capability", style = MaterialTheme.typography.titleMedium)
                        StatusBadge(
                            text = if (hardwarePressureCapability.pressureAxisExposed) "AXIS_PRESSURE Hardware" else "Duration / Long Press",
                            color = if (hardwarePressureCapability.pressureAxisExposed) MaterialTheme.colorScheme.primary else Color(0xFFFFB300)
                        )
                    }
                    Text(
                        text = hardwarePressureCapability.pressureRangeSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = hardwarePressureCapability.recommendedAlternative,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Mode Selection
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Gesture Mode", style = MaterialTheme.typography.titleMedium)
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
                    Text("Touch Durations & Repeat Limits", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = config.clickDurationMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(clickDurationMs = v.coerceIn(10L, 4000L)) } }
                            },
                            label = { Text("Touch Dur (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = config.longPressDurationMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(longPressDurationMs = v.coerceIn(450L, 4500L)) } }
                            },
                            label = { Text("Long Press (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = config.swipeDurationMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(swipeDurationMs = v.coerceIn(50L, 3000L)) } }
                            },
                            label = { Text("Swipe/Drag (ms)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = config.dragHoldMs.toString(),
                            onValueChange = { s ->
                                s.toLongOrNull()?.let { v -> onUpdateConfig { it.copy(dragHoldMs = v.coerceIn(100L, 2000L)) } }
                            },
                            label = { Text("Drag Hold (ms)") },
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Gesture Preview & Coordinate Pad", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tap or drag inside pad to capture screen coordinates & preview path",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val first = config.points.firstOrNull()
                                if (first != null) {
                                    val effectiveKind = when (config.mode) {
                                        ClickMode.AUTO_SWIPE -> ClickActionKind.SWIPE
                                        ClickMode.DRAG_DROP -> ClickActionKind.DRAG_AND_DROP
                                        ClickMode.MULTI_TOUCH -> ClickActionKind.MULTI_TOUCH_PINCH
                                        else -> first.kind
                                    }
                                    onOneShotGesture(first.copy(kind = effectiveKind))
                                }
                            }
                        ) {
                            Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (testMode) "Dry Run" else "Test Gesture")
                        }
                    }

                    val primaryColor = MaterialTheme.colorScheme.primary
                    val secondaryColor = MaterialTheme.colorScheme.secondary
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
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
                                    localPadEnd = offset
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
                                        localPadEnd = start
                                        val firstId = config.points.firstOrNull()?.id ?: return@detectDragGestures
                                        onUpdatePoint(firstId) {
                                            it.copy(x = padOrigin.x + start.x, y = padOrigin.y + start.y)
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        localPadEnd = change.position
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
                            val showVector = config.mode in setOf(ClickMode.AUTO_SWIPE, ClickMode.DRAG_DROP, ClickMode.MULTI_TOUCH) ||
                                config.points.firstOrNull()?.kind in setOf(
                                    ClickActionKind.SWIPE,
                                    ClickActionKind.DRAG_AND_DROP,
                                    ClickActionKind.MULTI_TOUCH_PINCH
                                )
                            drawCircle(color = primaryColor.copy(alpha = 0.22f), radius = 28f, center = localPadTap)
                            drawCircle(color = primaryColor, radius = 9f, center = localPadTap)
                            if (showVector) {
                                drawLine(
                                    color = primaryColor,
                                    start = localPadTap,
                                    end = localPadEnd,
                                    strokeWidth = 6f,
                                    cap = StrokeCap.Round
                                )
                                drawCircle(color = secondaryColor, radius = 9f, center = localPadEnd)
                            }
                            if (config.mode == ClickMode.MULTI_TOUCH ||
                                config.points.firstOrNull()?.kind == ClickActionKind.MULTI_TOUCH_PINCH
                            ) {
                                val f2Start = Offset((size.width - localPadTap.x).coerceIn(20f, size.width - 20f), localPadTap.y)
                                val f2End = Offset((size.width - localPadEnd.x).coerceIn(20f, size.width - 20f), localPadEnd.y)
                                drawLine(
                                    color = secondaryColor,
                                    start = f2Start,
                                    end = f2End,
                                    strokeWidth = 6f,
                                    cap = StrokeCap.Round
                                )
                                drawCircle(color = secondaryColor, radius = 8f, center = f2Start)
                            }
                        }
                        val first = config.points.firstOrNull()
                        Text(
                            text = if (first != null) {
                                "Start (${first.x.toInt()}, ${first.y.toInt()}) → End (${first.endX.toInt()}, ${first.endY.toInt()})"
                            } else {
                                "Tap or drag inside pad"
                            },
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
                                    value = pt.pressDurationMs.toString(),
                                    onValueChange = { s ->
                                        s.toLongOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(pressDurationMs = v.coerceIn(10L, 4500L)) } }
                                    },
                                    label = { Text("Touch Hold (ms)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = pt.delayAfterMs.toString(),
                                    onValueChange = { s ->
                                        s.toLongOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(delayAfterMs = v.coerceIn(10L, 10_000L)) } }
                                    },
                                    label = { Text("Delay After (ms)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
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
                            }
                            if (pt.kind in setOf(ClickActionKind.SWIPE, ClickActionKind.DRAG_AND_DROP, ClickActionKind.MULTI_TOUCH_PINCH)) {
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
                            if (pt.kind == ClickActionKind.MULTI_TOUCH_PINCH) {
                                Text("Second Finger Path", style = MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = pt.secondFingerStartX.toInt().toString(),
                                        onValueChange = { s ->
                                            s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(secondFingerStartX = v) } }
                                        },
                                        label = { Text("F2 Start X") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = pt.secondFingerStartY.toInt().toString(),
                                        onValueChange = { s ->
                                            s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(secondFingerStartY = v) } }
                                        },
                                        label = { Text("F2 Start Y") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = pt.secondFingerEndX.toInt().toString(),
                                        onValueChange = { s ->
                                            s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(secondFingerEndX = v) } }
                                        },
                                        label = { Text("F2 End X") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = pt.secondFingerEndY.toInt().toString(),
                                        onValueChange = { s ->
                                            s.toFloatOrNull()?.let { v -> onUpdatePoint(pt.id) { it.copy(secondFingerEndY = v) } }
                                        },
                                        label = { Text("F2 End Y") },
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
