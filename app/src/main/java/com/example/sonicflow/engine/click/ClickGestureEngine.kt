package com.example.sonicflow.engine.click

import android.os.SystemClock
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.ActionExecutionResult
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
            "ClickEngine",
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
                    ClickMode.AUTO_SWIPE -> listOf(
                        activePoints.first().copy(kind = ClickActionKind.SWIPE)
                    )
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
                                    lastError = null
                                )
                            }
                            telemetryStore.update {
                                it.copy(
                                    clickCount = it.clickCount + 1,
                                    actualClickIntervalMs = measuredIntervalMs,
                                    lastClickCoordinate = coordText,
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
                                    lastError = result.reason
                                )
                            }
                            telemetryStore.update {
                                it.copy(
                                    failedClickCount = it.failedClickCount + 1,
                                    actualClickIntervalMs = measuredIntervalMs,
                                    lastClickCoordinate = coordText,
                                    errorMessage = result.reason,
                                    executionResult = "Failed: ${result.reason}"
                                )
                            }
                            telemetryStore.log("ERROR", "ClickEngine", result.reason)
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
            telemetryStore.log("INFO", "ClickEngine", "Click engine finished ($cycleCount cycles)")
        }
    }

    suspend fun executeSingleAction(
        kind: ClickActionKind,
        x: Float,
        y: Float,
        endX: Float = x,
        endY: Float = y,
        durationMs: Long = 40L,
        testMode: Boolean = false
    ): ActionExecutionResult {
        if (emergencyStopped.get()) {
            return ActionExecutionResult.Failure("Emergency stop active", recoverable = false)
        }
        val pt = ClickPoint("one_shot", kind.displayName, kind, x, y, endX, endY, durationMs, 0L)
        val cfg = ClickEngineConfig(testMode = testMode, clickDurationMs = durationMs, swipeDurationMs = durationMs)
        return executePoint(pt, cfg)
    }

    private suspend fun executePoint(
        point: ClickPoint,
        config: ClickEngineConfig
    ): ActionExecutionResult {
        if (config.testMode) {
            return ActionExecutionResult.Success(
                "[TEST MODE] Simulated ${point.kind.displayName} at (${point.x.toInt()}, ${point.y.toInt()})"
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
                point.pressDurationMs.coerceAtLeast(config.clickDurationMs).coerceIn(10L, 1500L)
            )
            ClickActionKind.DOUBLE_TAP -> accessibilityGateway.doubleClickCoordinate(point.x, point.y)
            ClickActionKind.LONG_PRESS -> accessibilityGateway.longPressCoordinate(
                point.x,
                point.y,
                point.pressDurationMs.coerceAtLeast(500L)
            )
            ClickActionKind.SWIPE -> accessibilityGateway.swipe(
                point.x,
                point.y,
                point.endX,
                point.endY,
                config.swipeDurationMs.coerceIn(50L, 3000L)
            )
        }
    }

    fun pause() {
        paused.set(true)
        _metrics.update { it.copy(isPaused = true) }
        telemetryStore.log("INFO", "ClickEngine", "Paused")
    }

    fun resume() {
        paused.set(false)
        _metrics.update { it.copy(isPaused = false) }
        telemetryStore.log("INFO", "ClickEngine", "Resumed")
    }

    fun stop() = stopInternal(isEmergency = false)

    fun emergencyStop() = stopInternal(isEmergency = true)

    fun clearEmergencyFlag() {
        emergencyStopped.set(false)
    }

    private fun stopInternal(isEmergency: Boolean) {
        if (isEmergency) {
            emergencyStopped.set(true)
            telemetryStore.log("WARN", "ClickEngine", "EMERGENCY STOP triggered")
        }
        paused.set(false)
        activeJob?.cancel()
        activeJob = null
        _metrics.update { it.copy(isRunning = false, isPaused = false) }
    }
}
