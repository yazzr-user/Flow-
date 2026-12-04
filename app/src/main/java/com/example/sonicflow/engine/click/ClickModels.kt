package com.example.sonicflow.engine.click

enum class ClickMode(val displayName: String) {
    SINGLE_POINT("Single Point"),
    MULTI_POINT("Multi Point"),
    AUTO_SWIPE("Auto Swipe"),
    REPEAT_SEQUENCE("Sequence")
}

enum class ClickActionKind(val displayName: String) {
    TAP("Tap"),
    DOUBLE_TAP("Double Tap"),
    LONG_PRESS("Long Press"),
    SWIPE("Swipe")
}

data class ClickPoint(
    val id: String,
    val label: String,
    val kind: ClickActionKind = ClickActionKind.TAP,
    val x: Float = 540f,
    val y: Float = 1200f,
    val endX: Float = 540f,
    val endY: Float = 600f,
    val pressDurationMs: Long = 35L,
    val delayAfterMs: Long = 100L
)

data class ClickEngineConfig(
    val mode: ClickMode = ClickMode.SINGLE_POINT,
    val targetIntervalMs: Long = 100L, // 10ms .. 2000ms
    val clickDurationMs: Long = 35L,
    val swipeDurationMs: Long = 260L,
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
    val lastError: String? = null
)
