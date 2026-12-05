package com.example.sonicflow.engine.debug

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

enum class AutomationRunStatus(val label: String) {
    IDLE("Idle"),
    RUNNING("Running"),
    PAUSED("Paused"),
    STOPPED("Stopped"),
    EMERGENCY_STOPPED("Emergency Stopped"),
    ERROR("Error")
}

enum class OcrMonitorStatus(val label: String) {
    IDLE("Idle"),
    ACTIVE("Monitoring"),
    THROTTLED("Throttled"),
    AWAITING_CONSENT("Needs Consent"),
    ERROR("Error")
}

data class ScreenRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun containsPoint(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun overlapsOrNear(other: ScreenRect, marginPx: Float): Boolean {
        return !(right + marginPx < other.left ||
            other.right + marginPx < left ||
            bottom + marginPx < other.top ||
            other.bottom + marginPx < top)
    }
}

data class OcrDetectedItem(
    val text: String,
    val bounds: ScreenRect,
    val confidence: Float,
    val extractedNumbers: List<Double> = emptyList(),
    val extractedCurrencies: List<String> = emptyList()
)

data class UiElementSummary(
    val text: String,
    val contentDescription: String,
    val viewId: String,
    val className: String,
    val bounds: ScreenRect,
    val isClickable: Boolean,
    val containerId: String
)

data class CrossAppDiagnosticReport(
    val accessibilityConnected: Boolean = false,
    val activeWindowPackage: String = "",
    val externalWindowFound: Boolean = false,
    val isSelfInForeground: Boolean = false,
    val exposedNodeCount: Int = 0,
    val clickableNodeCount: Int = 0,
    val ocrNodeCount: Int = 0,
    val hardwarePressureSupported: Boolean = false,
    val pressureAxisSummary: String = "Not checked",
    val diagnosticSummary: String = "Enable Accessibility Service and switch to a target app to inspect external UI.",
    val blockingReason: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class DebugLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: String, // INFO, WARN, ERROR, TEST
    val source: String,
    val message: String
)

data class DebugTelemetryState(
    val masterEnabled: Boolean = false,
    val automationStatus: AutomationRunStatus = AutomationRunStatus.IDLE,
    val currentWorkflowId: String = "",
    val currentWorkflowName: String = "None",
    val currentBlockId: String = "",
    val currentBlockLabel: String = "Idle",
    val currentCondition: String = "None",
    val lastConditionMatched: Boolean? = null,
    val ocrStatus: OcrMonitorStatus = OcrMonitorStatus.IDLE,
    val ocrDetectedText: String = "",
    val ocrItems: List<OcrDetectedItem> = emptyList(),
    val detectedUiElements: List<UiElementSummary> = emptyList(),
    val selectedTargetApp: String = "Any External App",
    val activeForegroundPackage: String = "",
    val lastClickCoordinate: String = "—",
    val clickCount: Long = 0L,
    val failedClickCount: Long = 0L,
    val requestedClickIntervalMs: Long = 100L,
    val actualClickIntervalMs: Long = 0L,
    val requestedOcrIntervalMs: Long = 250L,
    val actualOcrIntervalMs: Long = 0L,
    val ocrCaptureLatencyMs: Long = 0L,
    val ocrRecognitionLatencyMs: Long = 0L,
    val workflowCycleDurationMs: Long = 0L,
    val executionResult: String = "Ready",
    val errorMessage: String? = null,
    val lastSuccessfulAction: String = "None",
    // Cross-App Action Dispatcher Telemetry
    val lastActionTargetApp: String = "—",
    val lastActionTargetElement: String = "—",
    val lastActionMethod: String = "—",
    val lastActionSuccess: Boolean? = null,
    val lastActionLatencyMs: Long = 0L,
    val crossAppDiagnostics: CrossAppDiagnosticReport = CrossAppDiagnosticReport(),
    val testModeEnabled: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val mediaProjectionActive: Boolean = false,
    val floatingOverlayActive: Boolean = false,
    val liveLogs: List<DebugLogEntry> = emptyList()
)

class DebugTelemetryStore {
    private val _state = MutableStateFlow(DebugTelemetryState())
    val state: StateFlow<DebugTelemetryState> = _state.asStateFlow()

    private val logBuffer = CopyOnWriteArrayList<DebugLogEntry>()

    fun update(transform: (DebugTelemetryState) -> DebugTelemetryState) {
        _state.update(transform)
    }

    fun log(level: String, source: String, message: String) {
        val entry = DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            source = source,
            message = message
        )
        logBuffer.add(0, entry)
        while (logBuffer.size > 180) {
            logBuffer.removeAt(logBuffer.lastIndex)
        }
        val snapshot = logBuffer.toList()
        _state.update { it.copy(liveLogs = snapshot) }
    }

    fun clearLogs() {
        logBuffer.clear()
        _state.update { it.copy(liveLogs = emptyList(), errorMessage = null) }
    }

    fun resetCounters() {
        _state.update {
            it.copy(
                clickCount = 0L,
                failedClickCount = 0L,
                actualClickIntervalMs = 0L,
                lastClickCoordinate = "—",
                errorMessage = null
            )
        }
    }
}
