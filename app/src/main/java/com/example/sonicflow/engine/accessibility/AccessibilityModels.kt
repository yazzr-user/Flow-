package com.example.sonicflow.engine.accessibility

import com.example.sonicflow.engine.debug.OcrDetectedItem
import com.example.sonicflow.engine.debug.ScreenRect

enum class DetectionSource {
    ACCESSIBILITY,
    OCR,
    HYBRID
}

enum class ClickExecutionMethod(val displayName: String) {
    ACCESSIBILITY_NODE_CLICK("1. Accessibility UI Node Click"),
    ACCESSIBILITY_NODE_COORDINATE_GESTURE("2. Detected Node Coordinate Gesture"),
    OCR_BOUNDING_BOX_GESTURE("3. OCR Bounding-Box Gesture"),
    MANUAL_COORDINATE_GESTURE("4. Manual Coordinate Gesture"),
    SYSTEM_GESTURE("System Gesture / Action"),
    TEST_MODE_SIMULATION("Test Mode (Simulated)")
}

data class TouchStrokeSpec(
    val startX: Float,
    val startY: Float,
    val endX: Float = startX,
    val endY: Float = startY,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 50L
)

data class UiNodeSnapshot(
    val nodeId: String,
    val text: String,
    val contentDescription: String,
    val viewIdResourceName: String,
    val className: String,
    val packageName: String,
    val bounds: ScreenRect,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val containerId: String,
    val depth: Int
) {
    val effectiveText: String
        get() = listOf(text, contentDescription).filter { it.isNotBlank() }.joinToString(" ").trim()
}

data class ScreenSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val activePackageName: String = "",
    val uiNodes: List<UiNodeSnapshot> = emptyList(),
    val ocrItems: List<OcrDetectedItem> = emptyList(),
    val source: DetectionSource = DetectionSource.ACCESSIBILITY,
    val screenWidthPx: Int = 1080,
    val screenHeightPx: Int = 2400,
    val externalWindowFound: Boolean = false
) {
    fun allTextCombined(): String {
        val acc = uiNodes.mapNotNull { it.effectiveText.takeIf(String::isNotBlank) }
        val ocr = ocrItems.mapNotNull { it.text.takeIf(String::isNotBlank) }
        return (acc + ocr).distinct().joinToString("\n")
    }
}

sealed class ActionExecutionResult {
    data class Success(
        val detail: String,
        val method: ClickExecutionMethod = ClickExecutionMethod.SYSTEM_GESTURE,
        val targetApp: String = "",
        val targetElement: String = "",
        val latencyMs: Long = 0L
    ) : ActionExecutionResult()

    data class Failure(
        val reason: String,
        val recoverable: Boolean = true,
        val method: ClickExecutionMethod = ClickExecutionMethod.SYSTEM_GESTURE,
        val targetApp: String = "",
        val targetElement: String = "",
        val latencyMs: Long = 0L
    ) : ActionExecutionResult()
}

data class NodeMatchOutcome(
    val clickedViaPerformAction: Boolean,
    val matchedBounds: ScreenRect?,
    val matchedLabel: String = "",
    val targetPackage: String = ""
)

interface AccessibilityGateway {
    fun isConnected(): Boolean
    fun captureUiSnapshot(targetPackageHint: String = ""): ScreenSnapshot
    suspend fun clickCoordinate(x: Float, y: Float, durationMs: Long = 45L): ActionExecutionResult
    suspend fun doubleClickCoordinate(x: Float, y: Float): ActionExecutionResult
    suspend fun longPressCoordinate(x: Float, y: Float, durationMs: Long = 600L): ActionExecutionResult
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 280L): ActionExecutionResult
    suspend fun dragAndDrop(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdDurationMs: Long = 260L,
        dragDurationMs: Long = 420L
    ): ActionExecutionResult

    suspend fun dispatchMultiTouch(strokes: List<TouchStrokeSpec>): ActionExecutionResult

    /**
     * Tier 1 node lookup & click attempt. Returns matched node bounds if found even if performAction failed,
     * allowing Tier 2 coordinate gesture fallback.
     */
    suspend fun tryClickNodeByMatch(
        query: String,
        resourceIdQuery: String = "",
        caseSensitive: Boolean = false,
        preferButton: Boolean = true,
        preferredContainerId: String? = null,
        preferredBounds: ScreenRect? = null,
        proximityPx: Float = 260f,
        targetPackageHint: String = ""
    ): NodeMatchOutcome

    suspend fun clickUiTextOrButton(
        query: String,
        caseSensitive: Boolean,
        preferButton: Boolean,
        preferredContainerId: String? = null,
        preferredBounds: ScreenRect? = null,
        proximityPx: Float = 260f,
        fallbackClickDurationMs: Long = 45L
    ): ActionExecutionResult

    suspend fun typeText(text: String): ActionExecutionResult
    suspend fun pressBack(): ActionExecutionResult
    suspend fun scrollContainer(forward: Boolean): ActionExecutionResult
}
