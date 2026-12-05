package com.example.sonicflow.engine.click

enum class ClickMode(val displayName: String) {
    SINGLE_POINT("Normal / Repeated Tap"),
    MULTI_POINT("Multi-Point Tap"),
    AUTO_SWIPE("Auto Swipe"),
    DRAG_DROP("Drag & Drop"),
    MULTI_TOUCH("Multi-Touch"),
    REPEAT_SEQUENCE("Gesture Sequence")
}

enum class ClickActionKind(val displayName: String) {
    TAP("Normal Tap"),
    DOUBLE_TAP("Double Tap"),
    LONG_PRESS("Long Press"),
    SWIPE("Swipe"),
    SCROLL_FORWARD("Scroll Forward"),
    SCROLL_BACKWARD("Scroll Backward"),
    DRAG_AND_DROP("Drag & Drop"),
    MULTI_TOUCH_PINCH("Multi-Touch (2-Finger)")
}

data class HardwarePressureCapability(
    val touchscreenDetected: Boolean = false,
    val pressureAxisExposed: Boolean = false,
    val pressureRangeSummary: String = "Standard capacitive touch (no force-touch synthesis via Accessibility API)",
    val recommendedAlternative: String = "Use Long Press or Configurable Touch Duration (ms) for hold-sensitive UI targets."
)

data class ClickPoint(
    val id: String,
    val label: String,
    val kind: ClickActionKind = ClickActionKind.TAP,
    val x: Float = 540f,
    val y: Float = 1200f,
    val endX: Float = 540f,
    val endY: Float = 600f,
    val secondFingerStartX: Float = 740f,
    val secondFingerStartY: Float = 1200f,
    val secondFingerEndX: Float = 860f,
    val secondFingerEndY: Float = 1000f,
    val pressDurationMs: Long = 45L,
    val delayAfterMs: Long = 100L
)

data class ClickEngineConfig(
    val mode: ClickMode = ClickMode.SINGLE_POINT,
    val targetIntervalMs: Long = 100L, // 10ms .. 2000ms
    val clickDurationMs: Long = 45L,   // Configurable touch duration
    val longPressDurationMs: Long = 650L,
    val swipeDurationMs: Long = 280L,
    val dragHoldMs: Long = 260L,
    val initialDelayMs: Long = 0L,
    val repeatDelayMs: Long = 100L,
    val maxExecutionCount: Int = 50,
    val unlimited: Boolean = false,
    val testMode: Boolean = false,
    val points: List<ClickPoint> = listOf(
        ClickPoint(id = "pt_1", label = "Target 1", kind = ClickActionKind.TAP, x = 540f, y = 1200f)
    )
)

data class ClickEngineMetrics(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val requestedIntervalMs: Long = 100L,
    val actualMeasuredIntervalMs: Long = 0L,
    val totalAttempted: Long = 0L,
    val totalSucceeded: Long = 0L,
    val totalFailed: Long = 0L,
    val lastCoordinate: String = "—",
    val lastGestureMethod: String = "—",
    val lastError: String? = null
)
