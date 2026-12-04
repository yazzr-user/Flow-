package com.example.sonicflow.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.sonicflow.engine.debug.DebugTelemetryState
import com.example.sonicflow.engine.debug.OcrMonitorStatus
import com.example.sonicflow.engine.ocr.OcrMonitorConfig
import com.example.sonicflow.engine.ocr.OcrSnapshotResult
import com.example.sonicflow.model.NormalizedRegion
import kotlin.math.roundToInt

private val OCR_PRESETS = listOf(10L, 50L, 100L, 250L, 500L, 1000L, 2000L)

@Composable
fun OcrMonitorScreen(
    config: OcrMonitorConfig,
    latestResult: OcrSnapshotResult?,
    history: List<OcrSnapshotResult>,
    telemetry: DebugTelemetryState,
    hasProjection: Boolean,
    isMonitoring: Boolean,
    onRequestScreenCapture: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onUpdateConfig: ((OcrMonitorConfig) -> OcrMonitorConfig) -> Unit,
    onRunSampleOcrTest: () -> Unit,
    onClearHistory: () -> Unit
) {
    var keywordInput by remember(config.keywords) { mutableStateOf(config.keywords.joinToString(", ")) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Screen Capture Authorization & Control Card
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
                        Column {
                            Text("ON-DEVICE ML KIT OCR", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (hasProjection) "MediaProjection authorized (latest-frame mode)"
                                else "Screen capture requires Android MediaProjection consent",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusBadge(
                            text = telemetry.ocrStatus.label,
                            color = when (telemetry.ocrStatus) {
                                OcrMonitorStatus.ACTIVE -> Color(0xFF00E676)
                                OcrMonitorStatus.THROTTLED -> Color(0xFFFFB300)
                                OcrMonitorStatus.AWAITING_CONSENT -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { if (hasProjection) onStopScreenCapture() else onRequestScreenCapture() },
                            modifier = Modifier.weight(1f).testTag("ocr_projection_button")
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (hasProjection) "Revoke Capture" else "Authorize Screen")
                        }
                        OutlinedButton(
                            onClick = { if (isMonitoring) onStopMonitoring() else onStartMonitoring() },
                            modifier = Modifier.weight(1f).testTag("ocr_monitor_toggle_button")
                        ) {
                            Icon(if (isMonitoring) Icons.Filled.Stop else Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isMonitoring) "Stop Monitor" else "Start Monitor")
                        }
                    }

                    OutlinedButton(
                        onClick = onRunSampleOcrTest,
                        modifier = Modifier.fillMaxWidth().testTag("ocr_sample_test_button")
                    ) {
                        Icon(Icons.Filled.Science, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Live ML Kit Test on Sample Offer Card")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Target Interval", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${config.targetIntervalMs} ms", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Capture Latency", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${telemetry.ocrCaptureLatencyMs} ms", style = MaterialTheme.typography.titleMedium)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("ML Kit Recog", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${telemetry.ocrRecognitionLatencyMs} ms", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                    Text(
                        text = "Latest-frame pipeline discards stale screenshots and never overlaps OCR tasks. Requested 10ms intervals automatically adapt to actual recognition latency.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // OCR Frequency, Confidence & Matching Options
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OCR Interval & Filtering", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = config.targetIntervalMs.toFloat(),
                        onValueChange = { v -> onUpdateConfig { it.copy(targetIntervalMs = v.roundToInt().toLong()) } },
                        valueRange = 10f..2000f
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OCR_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = config.targetIntervalMs == preset,
                                onClick = { onUpdateConfig { it.copy(targetIntervalMs = preset) } },
                                label = { Text("${preset}ms") }
                            )
                        }
                    }

                    Text("Confidence Threshold: ${(config.confidenceThreshold * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = config.confidenceThreshold,
                        onValueChange = { c -> onUpdateConfig { it.copy(confidenceThreshold = c) } },
                        valueRange = 0.1f..0.95f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Case-Sensitive Matching", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = config.caseSensitive,
                            onCheckedChange = { cs -> onUpdateConfig { it.copy(caseSensitive = cs) } }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Duplicate Frame Filtering", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = config.filterDuplicates,
                            onCheckedChange = { fd -> onUpdateConfig { it.copy(filterDuplicates = fd) } }
                        )
                    }

                    OutlinedTextField(
                        value = keywordInput,
                        onValueChange = { raw ->
                            keywordInput = raw
                            val kws = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                            onUpdateConfig { it.copy(keywords = kws) }
                        },
                        label = { Text("Keywords (comma-separated, e.g. ₹50, Pellamedu, Confirm)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = config.regexPattern,
                        onValueChange = { rx -> onUpdateConfig { it.copy(regexPattern = rx) } },
                        label = { Text("Regex Pattern (e.g. (₹|Rs\\.?)\\s?\\d+)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }
        }

        // Custom Screen Region Selector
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
                        Text("Scan Region (${if (config.region.isFullScreen) "Full Screen" else "Custom Crop"})", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { onUpdateConfig { it.copy(region = NormalizedRegion()) } }) {
                            Text("Full Screen")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Top ${(config.region.top * 100).toInt()}% – Bottom ${(config.region.bottom * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = config.region.top,
                                onValueChange = { t ->
                                    onUpdateConfig { it.copy(region = it.region.copy(top = t.coerceAtMost(it.region.bottom - 0.1f))) }
                                },
                                valueRange = 0f..0.85f
                            )
                            Slider(
                                value = config.region.bottom,
                                onValueChange = { b ->
                                    onUpdateConfig { it.copy(region = it.region.copy(bottom = b.coerceAtLeast(it.region.top + 0.1f))) }
                                },
                                valueRange = 0.15f..1f
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(72.dp)
                                .height(110.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                        ) {
                            val topPad = (110f * config.region.top).dp
                            val h = (110f * (config.region.bottom - config.region.top)).dp
                            Box(
                                modifier = Modifier
                                    .padding(top = topPad, start = 4.dp, end = 4.dp)
                                    .fillMaxWidth()
                                    .height(h.coerceAtLeast(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                                    .border(1.5.dp, MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }
        }

        // Latest Recognized Output + Extracted Currencies/Numbers
        if (latestResult != null) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Latest OCR Output (${latestResult.items.size} lines)", style = MaterialTheme.typography.titleMedium)
                        if (latestResult.extractedCurrencies.isNotEmpty() || latestResult.extractedNumbers.isNotEmpty()) {
                            Text(
                                text = "Currencies: ${latestResult.extractedCurrencies.joinToString()} | Numbers: ${latestResult.extractedNumbers.take(8).joinToString()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        if (latestResult.matchedKeywords.isNotEmpty()) {
                            Text(
                                text = "Matched Keywords: ${latestResult.matchedKeywords.joinToString()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF00E676),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (config.regexPattern.isNotBlank()) {
                            Text(
                                text = "Regex Matched: ${latestResult.regexMatched}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (latestResult.regexMatched) Color(0xFF00E676) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        latestResult.items.forEach { item ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(item.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "[${item.bounds.left.toInt()},${item.bounds.top.toInt()}] ${(item.confidence * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // OCR History
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("OCR Capture History (${history.size})", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onClearHistory) {
                    Icon(Icons.Filled.ClearAll, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }
        items(history.take(10)) { snap ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.small
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        "${snap.items.size} lines • ${snap.recognitionLatencyMs}ms recog",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        snap.fullText.replace("\n", " | ").take(140).ifBlank { "(No text detected)" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
