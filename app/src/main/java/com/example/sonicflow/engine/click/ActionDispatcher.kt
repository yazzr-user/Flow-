package com.example.sonicflow.engine.click

import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.ActionExecutionResult
import com.example.sonicflow.engine.accessibility.ClickExecutionMethod
import com.example.sonicflow.engine.condition.ConditionScopeContext
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.monitor.ScreenSnapshotSource
import com.example.sonicflow.model.BlockConfig

/**
 * Common Cross-App Action Dispatcher implementing exact 4-tier click priority:
 * 1. Accessibility UI node click (performAction(ACTION_CLICK))
 * 2. Accessibility gesture at detected screen coordinates (node bounds center)
 * 3. OCR bounding-box gesture (ML Kit OCR bounds center)
 * 4. Manually configured coordinate gesture (cfg.coordinateX, cfg.coordinateY)
 *
 * Includes duplicate-click prevention and full telemetry reporting.
 */
class CrossAppActionDispatcher(
    private val accessibilityGateway: AccessibilityGateway,
    private val screenSource: ScreenSnapshotSource,
    private val telemetryStore: DebugTelemetryStore,
    private val clock: MonotonicClock = AndroidMonotonicClock()
) {
    @Volatile
    private var lastClickFingerprint: String = ""

    @Volatile
    private var lastClickTimeNs: Long = 0L

    var duplicateClickGuardMs: Long = 350L

    suspend fun dispatchTargetClick(
        cfg: BlockConfig,
        scope: ConditionScopeContext,
        targetPackageHint: String,
        preferButton: Boolean,
        allowManualCoordinateFallback: Boolean,
        testMode: Boolean
    ): ActionExecutionResult {
        val startNs = clock.elapsedNanos()
        val elementLabel = cfg.textQuery.ifBlank {
            cfg.resourceIdQuery.ifBlank { "(${cfg.coordinateX.toInt()}, ${cfg.coordinateY.toInt()})" }
        }
        val appLabel = targetPackageHint.ifBlank {
            telemetryStore.state.value.activeForegroundPackage.ifBlank { "Active App" }
        }

        if (testMode) {
            val res = ActionExecutionResult.Success(
                detail = "[TEST MODE] Would click '$elementLabel' on '$appLabel'",
                method = ClickExecutionMethod.TEST_MODE_SIMULATION,
                targetApp = appLabel,
                targetElement = elementLabel,
                latencyMs = 1L
            )
            recordTelemetry(res)
            return res
        }

        if (!accessibilityGateway.isConnected()) {
            val fail = ActionExecutionResult.Failure(
                reason = "AccessibilityService is not enabled; cannot perform cross-app click",
                recoverable = false,
                method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
                targetApp = appLabel,
                targetElement = elementLabel,
                latencyMs = elapsedMsSince(startNs)
            )
            recordTelemetry(fail)
            return fail
        }

        // Duplicate-click prevention check
        val fingerprint = "$appLabel|$elementLabel|${cfg.coordinateX.toInt()}|${cfg.coordinateY.toInt()}"
        val sinceLastMs = (clock.elapsedNanos() - lastClickTimeNs) / 1_000_000L
        if (duplicateClickGuardMs > 0L && fingerprint == lastClickFingerprint && sinceLastMs in 0L until duplicateClickGuardMs) {
            val prevented = ActionExecutionResult.Failure(
                reason = "Duplicate-click guard skipped rapid repeat on '$elementLabel' (${sinceLastMs}ms < ${duplicateClickGuardMs}ms)",
                recoverable = true,
                method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
                targetApp = appLabel,
                targetElement = elementLabel,
                latencyMs = elapsedMsSince(startNs)
            )
            telemetryStore.log("WARN", "Dispatcher", prevented.reason)
            return prevented
        }

        // Tier 1: Accessibility UI node click (by text, contentDesc, or resourceId)
        if (cfg.textQuery.isNotBlank() || cfg.resourceIdQuery.isNotBlank()) {
            val outcome = accessibilityGateway.tryClickNodeByMatch(
                query = cfg.textQuery,
                resourceIdQuery = cfg.resourceIdQuery,
                caseSensitive = cfg.caseSensitive,
                preferButton = preferButton,
                preferredContainerId = scope.anchoredContainerId,
                preferredBounds = scope.anchoredBounds,
                proximityPx = cfg.containerProximityPx,
                targetPackageHint = targetPackageHint
            )

            if (outcome.clickedViaPerformAction) {
                val res = ActionExecutionResult.Success(
                    detail = "Clicked UI node '${outcome.matchedLabel.ifBlank { elementLabel }}'",
                    method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
                    targetApp = outcome.targetPackage.ifBlank { appLabel },
                    targetElement = outcome.matchedLabel.ifBlank { elementLabel },
                    latencyMs = elapsedMsSince(startNs)
                )
                markClicked(fingerprint)
                recordTelemetry(res)
                return res
            }

            // Tier 2: Accessibility gesture at detected UI node coordinates
            val nodeBounds = outcome.matchedBounds
            if (nodeBounds != null && nodeBounds.width > 0f && nodeBounds.height > 0f) {
                val gestureRes = accessibilityGateway.clickCoordinate(
                    nodeBounds.centerX,
                    nodeBounds.centerY,
                    cfg.durationMs.coerceIn(15L, 1500L)
                )
                val finalRes = when (gestureRes) {
                    is ActionExecutionResult.Success -> gestureRes.copy(
                        detail = "Tapped detected node '${outcome.matchedLabel.ifBlank { elementLabel }}' at (${nodeBounds.centerX.toInt()}, ${nodeBounds.centerY.toInt()})",
                        method = ClickExecutionMethod.ACCESSIBILITY_NODE_COORDINATE_GESTURE,
                        targetApp = outcome.targetPackage.ifBlank { appLabel },
                        targetElement = outcome.matchedLabel.ifBlank { elementLabel },
                        latencyMs = elapsedMsSince(startNs)
                    )
                    is ActionExecutionResult.Failure -> gestureRes.copy(
                        method = ClickExecutionMethod.ACCESSIBILITY_NODE_COORDINATE_GESTURE,
                        targetApp = outcome.targetPackage.ifBlank { appLabel },
                        targetElement = outcome.matchedLabel.ifBlank { elementLabel },
                        latencyMs = elapsedMsSince(startNs)
                    )
                }
                if (finalRes is ActionExecutionResult.Success) markClicked(fingerprint)
                recordTelemetry(finalRes)
                return finalRes
            }

            // Tier 3: OCR bounding-box gesture
            val snapshot = screenSource.captureHybridSnapshot(forceOcrRefresh = true)
            val ocrMatch = snapshot.ocrItems.firstOrNull { item ->
                val textOk = cfg.textQuery.isNotBlank() &&
                    item.text.contains(cfg.textQuery, ignoreCase = !cfg.caseSensitive)
                val scopeOk = !cfg.requireSameContainer ||
                    scope.anchoredBounds == null ||
                    item.bounds.overlapsOrNear(scope.anchoredBounds, cfg.containerProximityPx)
                textOk && scopeOk
            }
            if (ocrMatch != null) {
                val ocrRes = accessibilityGateway.clickCoordinate(
                    ocrMatch.bounds.centerX,
                    ocrMatch.bounds.centerY,
                    cfg.durationMs.coerceIn(15L, 1500L)
                )
                val finalRes = when (ocrRes) {
                    is ActionExecutionResult.Success -> ocrRes.copy(
                        detail = "Tapped OCR box '${ocrMatch.text}' at (${ocrMatch.bounds.centerX.toInt()}, ${ocrMatch.bounds.centerY.toInt()})",
                        method = ClickExecutionMethod.OCR_BOUNDING_BOX_GESTURE,
                        targetApp = snapshot.activePackageName.ifBlank { appLabel },
                        targetElement = ocrMatch.text,
                        latencyMs = elapsedMsSince(startNs)
                    )
                    is ActionExecutionResult.Failure -> ocrRes.copy(
                        method = ClickExecutionMethod.OCR_BOUNDING_BOX_GESTURE,
                        targetApp = snapshot.activePackageName.ifBlank { appLabel },
                        targetElement = ocrMatch.text,
                        latencyMs = elapsedMsSince(startNs)
                    )
                }
                if (finalRes is ActionExecutionResult.Success) markClicked(fingerprint)
                recordTelemetry(finalRes)
                return finalRes
            }
        }

        // Tier 4: Manually configured coordinate gesture
        if (allowManualCoordinateFallback && cfg.coordinateX > 0f && cfg.coordinateY > 0f) {
            val manualRes = accessibilityGateway.clickCoordinate(
                cfg.coordinateX,
                cfg.coordinateY,
                cfg.durationMs.coerceIn(15L, 1500L)
            )
            val finalRes = when (manualRes) {
                is ActionExecutionResult.Success -> manualRes.copy(
                    detail = "Tapped manual coordinate (${cfg.coordinateX.toInt()}, ${cfg.coordinateY.toInt()})",
                    method = ClickExecutionMethod.MANUAL_COORDINATE_GESTURE,
                    targetApp = appLabel,
                    targetElement = "(${cfg.coordinateX.toInt()}, ${cfg.coordinateY.toInt()})",
                    latencyMs = elapsedMsSince(startNs)
                )
                is ActionExecutionResult.Failure -> manualRes.copy(
                    method = ClickExecutionMethod.MANUAL_COORDINATE_GESTURE,
                    targetApp = appLabel,
                    targetElement = "(${cfg.coordinateX.toInt()}, ${cfg.coordinateY.toInt()})",
                    latencyMs = elapsedMsSince(startNs)
                )
            }
            if (finalRes is ActionExecutionResult.Success) markClicked(fingerprint)
            recordTelemetry(finalRes)
            return finalRes
        }

        val notFound = ActionExecutionResult.Failure(
            reason = "Target '$elementLabel' not found via Accessibility node, node bounds, or OCR bounding boxes",
            recoverable = true,
            method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
            targetApp = appLabel,
            targetElement = elementLabel,
            latencyMs = elapsedMsSince(startNs)
        )
        recordTelemetry(notFound)
        return notFound
    }

    private fun markClicked(fingerprint: String) {
        lastClickFingerprint = fingerprint
        lastClickTimeNs = clock.elapsedNanos()
    }

    private fun elapsedMsSince(startNs: Long): Long =
        ((clock.elapsedNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)

    private fun recordTelemetry(result: ActionExecutionResult) {
        when (result) {
            is ActionExecutionResult.Success -> {
                telemetryStore.update {
                    it.copy(
                        lastActionTargetApp = result.targetApp.ifBlank { it.selectedTargetApp },
                        lastActionTargetElement = result.targetElement,
                        lastActionMethod = result.method.displayName,
                        lastActionSuccess = true,
                        lastActionLatencyMs = result.latencyMs,
                        lastSuccessfulAction = result.detail,
                        executionResult = result.detail,
                        errorMessage = null
                    )
                }
                telemetryStore.log("INFO", "Dispatcher", "[${result.method.displayName}] ${result.detail} (${result.latencyMs}ms)")
            }
            is ActionExecutionResult.Failure -> {
                telemetryStore.update {
                    it.copy(
                        lastActionTargetApp = result.targetApp.ifBlank { it.selectedTargetApp },
                        lastActionTargetElement = result.targetElement,
                        lastActionMethod = result.method.displayName,
                        lastActionSuccess = false,
                        lastActionLatencyMs = result.latencyMs,
                        errorMessage = result.reason,
                        executionResult = "Failed: ${result.reason}"
                    )
                }
                telemetryStore.log("ERROR", "Dispatcher", "[${result.method.displayName}] ${result.reason}")
            }
        }
    }
}
