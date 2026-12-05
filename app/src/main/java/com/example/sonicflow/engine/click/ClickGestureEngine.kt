package com.example.sonicflow.engine.click

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.ActionExecutionResult
import com.example.sonicflow.engine.accessibility.ClickExecutionMethod
import com.example.sonicflow.engine.accessibility.TouchStrokeSpec
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

interface MonotonicClock {
    fun elapsedNanos(): Long
}

class AndroidMonotonicClock : MonotonicClock {
    override fun elapsedNanos(): Long = SystemClock.elapsedRealtimeNanos()
}

object HardwareTouchCapabilityInspector {
    fun inspect(): HardwarePressureCapability {
        return try {
            var touchFound = false
            var maxPressure = 0f
            var resolution = 0f
            for (id in InputDevice.getDeviceIds()) {
                val dev = InputDevice.getDevice(id) ?: continue
                val isTouchOrStylus = (dev.sources and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN ||
                    (dev.sources and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
                if (isTouchOrStylus) {
                    touchFound = true
                    val range = dev.getMotionRange(MotionEvent.AXIS_PRESSURE)
                    if (range != null && range.range > 0f) {
                        maxPressure = maxOf(maxPressure, range.max)
                        resolution = maxOf(resolution, range.resolution)
                    }
                }
            }
            val pressureExposed = touchFound && maxPressure > 0f && resolution > 0f
            HardwarePressureCapability(
                touchscreenDetected = touchFound,
                pressureAxisExposed = pressureExposed,
                pressureRangeSummary = if (pressureExposed) {
                    "Touch input reports AXIS_PRESSURE (max=${maxPressure}, res=${resolution}), but Android Accessibility GestureDescription injects path strokes without custom force pressure."
                } else {
                    "Hardware Force Touch / true pressure injection is not exposed on this device/API. Using duration-based touch & Long Press."
                },
                recommendedAlternative = "Use Long Press (450–2500ms) or Configurable Touch Duration instead of synthetic Force Touch."
            )
        } catch (_: Throwable) {
            HardwarePressureCapability()
        }
    }
}

class ClickGestureEngine(
    private val accessibilityGateway: AccessibilityGateway,
    private val telemetryStore: DebugTelemetryStore,
    private val clock: MonotonicClock = AndroidMonotonicClock(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var activeJob: Job? = null
    private val emergencyStopped = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    private val _metrics = MutableStateFlow(ClickEngineMetrics())
    val metrics: StateFlow<ClickEngineMetrics> = _metrics.asStateFlow()

    fun start(config: ClickEngineConfig) {
        stopInternal(isEmergency = false)
        emergencyStopped.set(false)
        paused.set(false)

        val clampedInterval = config.targetIntervalMs.coerceIn(10L, 2000L)
        val activePoints = config.points.ifEmpty {
            listOf(ClickPoint("pt_default", "Center", ClickActionKind.TAP, 540f, 1200f))
        }

        _metrics.value = ClickEngineMetrics(
            isRunning = true,
            isPaused = false,
            requestedIntervalMs = clampedInterval
        )
        telemetryStore.update {
            it.copy(
                requestedClickIntervalMs = clampedInterval,
                errorMessage = null
            )
        }
        telemetryStore.log(
            if (config.testMode) "TEST" else "INFO",
            "GestureEngine",
            "Started ${config.mode.displayName} (target ${clampedInterval}ms, count=${if (config.unlimited) "∞" else config.maxExecutionCount})"
        )

        activeJob = scope.launch {
            if (config.initialDelayMs > 0L) {
                delay(config.initialDelayMs)
            }

            var cycleCount = 0
            var lastActionStartNs = 0L

            while (isActive && !emergencyStopped.get()) {
                if (!config.unlimited && cycleCount >= config.maxExecutionCount) {
                    break
                }

                while (paused.get() && isActive && !emergencyStopped.get()) {
                    delay(40L)
                }
                if (!isActive || emergencyStopped.get()) break

                val pointsToRun = when (config.mode) {
                    ClickMode.SINGLE_POINT -> listOf(activePoints.first())
                    ClickMode.AUTO_SWIPE -> listOf(activePoints.first().copy(kind = ClickActionKind.SWIPE))
                    ClickMode.DRAG_DROP -> listOf(activePoints.first().copy(kind = ClickActionKind.DRAG_AND_DROP))
                    ClickMode.MULTI_TOUCH -> listOf(activePoints.first().copy(kind = ClickActionKind.MULTI_TOUCH_PINCH))
                    ClickMode.MULTI_POINT, ClickMode.REPEAT_SEQUENCE -> activePoints
                }

                for (pt in pointsToRun) {
                    if (!isActive || emergencyStopped.get()) break
                    while (paused.get() && isActive && !emergencyStopped.get()) {
                        delay(40L)
                    }
                    if (!isActive || emergencyStopped.get()) break

                    val nowNs = clock.elapsedNanos()
                    val measuredIntervalMs = if (lastActionStartNs > 0L) {
                        ((nowNs - lastActionStartNs) / 1_000_000L).coerceAtLeast(1L)
                    } else {
                        clampedInterval
                    }
                    lastActionStartNs = nowNs

                    val result = executePoint(pt, config)
                    val coordText = "(${pt.x.toInt()}, ${pt.y.toInt()})"
                    when (result) {
                        is ActionExecutionResult.Success -> {
                            _metrics.update {
                                it.copy(
                                    actualMeasuredIntervalMs = measuredIntervalMs,
                                    totalAttempted = it.totalAttempted + 1,
                                    totalSucceeded = it.totalSucceeded + 1,
                                    lastCoordinate = coordText,
                                    lastGestureMethod = pt.kind.displayName,
                                    lastError = null
                                )
                            }
                            telemetryStore.update {
                                it.copy(
                                    clickCount = it.clickCount + 1,
                                    actualClickIntervalMs = measuredIntervalMs,
                                    lastClickCoordinate = coordText,
                                    lastActionTargetElement = pt.label,
                                    lastActionMethod = pt.kind.displayName,
                                    lastActionSuccess = true,
                                    lastActionLatencyMs = result.latencyMs,
                                    lastSuccessfulAction = result.detail,
                                    executionResult = result.detail
                                )
                            }
                        }
                        is ActionExecutionResult.Failure -> {
                            _metrics.update {
                                it.copy(
                                    actualMeasuredIntervalMs = measuredIntervalMs,
                                    totalAttempted = it.totalAttempted + 1,
                                    totalFailed = it.totalFailed + 1,
                                    lastCoordinate = coordText,
                                    lastGestureMethod = pt.kind.displayName,
                                    lastError = result.reason
                                )
                            }
                            telemetryStore.update {
                                it.copy(
                                    failedClickCount = it.failedClickCount + 1,
                                    actualClickIntervalMs = measuredIntervalMs,
                                    lastClickCoordinate = coordText,
                                    lastActionTargetElement = pt.label,
                                    lastActionMethod = pt.kind.displayName,
                                    lastActionSuccess = false,
                                    errorMessage = result.reason,
                                    executionResult = "Failed: ${result.reason}"
                                )
                            }
                            telemetryStore.log("ERROR", "GestureEngine", result.reason)
                            if (!result.recoverable) {
                                emergencyStopped.set(true)
                                break
                            }
                        }
                    }

                    val stepDelay = if (pointsToRun.size > 1) {
                        pt.delayAfterMs.coerceIn(10L, 10_000L)
                    } else {
                        clampedInterval
                    }
                    val elapsedNs = clock.elapsedNanos() - nowNs
                    val remainingMs = (stepDelay - (elapsedNs / 1_000_000L)).coerceAtLeast(1L)
                    delay(remainingMs)
                }

                cycleCount++
                if (pointsToRun.size > 1 && config.repeatDelayMs > 0L && !emergencyStopped.get()) {
                    delay(config.repeatDelayMs.coerceAtLeast(10L))
                }
            }

            _metrics.update { it.copy(isRunning = false, isPaused = false) }
            telemetryStore.log("INFO", "GestureEngine", "Gesture engine finished ($cycleCount cycles)")
        }
    }

    suspend fun executeSingleAction(
        kind: ClickActionKind,
        x: Float,
        y: Float,
        endX: Float = x,
        endY: Float = y,
        durationMs: Long = 45L,
        testMode: Boolean = false
    ): ActionExecutionResult {
        if (emergencyStopped.get()) {
            return ActionExecutionResult.Failure("Emergency stop active", recoverable = false)
        }
        val pt = ClickPoint("one_shot", kind.displayName, kind, x, y, endX, endY, pressDurationMs = durationMs, delayAfterMs = 0L)
        val cfg = ClickEngineConfig(
            testMode = testMode,
            clickDurationMs = durationMs,
            longPressDurationMs = durationMs.coerceAtLeast(500L),
            swipeDurationMs = durationMs.coerceAtLeast(150L)
        )
        return executePoint(pt, cfg)
    }

    private suspend fun executePoint(
        point: ClickPoint,
        config: ClickEngineConfig
    ): ActionExecutionResult {
        if (config.testMode) {
            return ActionExecutionResult.Success(
                detail = "[TEST MODE] Simulated ${point.kind.displayName} at (${point.x.toInt()}, ${point.y.toInt()})",
                method = ClickExecutionMethod.TEST_MODE_SIMULATION,
                targetElement = point.label
            )
        }
        if (!accessibilityGateway.isConnected()) {
            return ActionExecutionResult.Failure(
                "Accessibility service not connected; gesture not executed",
                recoverable = false
            )
        }
        return when (point.kind) {
            ClickActionKind.TAP -> accessibilityGateway.clickCoordinate(
                point.x,
                point.y,
                point.pressDurationMs.coerceAtLeast(config.clickDurationMs).coerceIn(10L, 4000L)
            )
            ClickActionKind.DOUBLE_TAP -> accessibilityGateway.doubleClickCoordinate(point.x, point.y)
            ClickActionKind.LONG_PRESS -> accessibilityGateway.longPressCoordinate(
                point.x,
                point.y,
                maxOf(point.pressDurationMs, config.longPressDurationMs).coerceIn(450L, 4500L)
            )
            ClickActionKind.SWIPE -> accessibilityGateway.swipe(
                point.x,
                point.y,
                point.endX,
                point.endY,
                config.swipeDurationMs.coerceIn(50L, 3000L)
            )
            ClickActionKind.SCROLL_FORWARD -> accessibilityGateway.scrollContainer(forward = true)
            ClickActionKind.SCROLL_BACKWARD -> accessibilityGateway.scrollContainer(forward = false)
            ClickActionKind.DRAG_AND_DROP -> accessibilityGateway.dragAndDrop(
                x1 = point.x,
                y1 = point.y,
                x2 = point.endX,
                y2 = point.endY,
                holdDurationMs = config.dragHoldMs.coerceIn(100L, 2000L),
                dragDurationMs = config.swipeDurationMs.coerceIn(150L, 3000L)
            )
            ClickActionKind.MULTI_TOUCH_PINCH -> accessibilityGateway.dispatchMultiTouch(
                listOf(
                    TouchStrokeSpec(
                        startX = point.x,
                        startY = point.y,
                        endX = point.endX,
                        endY = point.endY,
                        startTimeMs = 0L,
                        durationMs = config.swipeDurationMs.coerceIn(120L, 2500L)
                    ),
                    TouchStrokeSpec(
                        startX = point.secondFingerStartX,
                        startY = point.secondFingerStartY,
                        endX = point.secondFingerEndX,
                        endY = point.secondFingerEndY,
                        startTimeMs = 0L,
                        durationMs = config.swipeDurationMs.coerceIn(120L, 2500L)
                    )
                )
            )
        }
    }

    fun pause() {
        paused.set(true)
        _metrics.update { it.copy(isPaused = true) }
        telemetryStore.log("INFO", "GestureEngine", "Paused")
    }

    fun resume() {
        paused.set(false)
        _metrics.update { it.copy(isPaused = false) }
        telemetryStore.log("INFO", "GestureEngine", "Resumed")
    }

    fun stop() = stopInternal(isEmergency = false)

    fun emergencyStop() = stopInternal(isEmergency = true)

    fun clearEmergencyFlag() {
        emergencyStopped.set(false)
    }

    private fun stopInternal(isEmergency: Boolean) {
        if (isEmergency) {
            emergencyStopped.set(true)
            telemetryStore.log("WARN", "GestureEngine", "EMERGENCY STOP triggered")
        }
        paused.set(false)
        activeJob?.cancel()
        activeJob = null
        _metrics.update { it.copy(isRunning = false, isPaused = false) }
    }
}
