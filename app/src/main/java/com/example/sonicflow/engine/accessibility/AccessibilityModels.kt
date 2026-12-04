package com.example.sonicflow.engine.accessibility

import com.example.sonicflow.engine.debug.OcrDetectedItem
import com.example.sonicflow.engine.debug.ScreenRect

enum class DetectionSource {
    ACCESSIBILITY,
    OCR,
    HYBRID
}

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
    val screenHeightPx: Int = 2400
) {
    fun allTextCombined(): String {
        val acc = uiNodes.mapNotNull { it.effectiveText.takeIf(String::isNotBlank) }
        val ocr = ocrItems.mapNotNull { it.text.takeIf(String::isNotBlank) }
        return (acc + ocr).distinct().joinToString("\n")
    }
}

sealed class ActionExecutionResult {
    data class Success(val detail: String) : ActionExecutionResult()
    data class Failure(val reason: String, val recoverable: Boolean = true) : ActionExecutionResult()
}

interface AccessibilityGateway {
    fun isConnected(): Boolean
    fun captureUiSnapshot(): ScreenSnapshot
    suspend fun clickCoordinate(x: Float, y: Float, durationMs: Long = 45L): ActionExecutionResult
    suspend fun doubleClickCoordinate(x: Float, y: Float): ActionExecutionResult
    suspend fun longPressCoordinate(x: Float, y: Float, durationMs: Long = 600L): ActionExecutionResult
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 280L): ActionExecutionResult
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
