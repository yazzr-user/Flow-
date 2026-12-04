package com.example.sonicflow.engine.flow

import com.example.sonicflow.data.repository.WorkflowRepository
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.ActionExecutionResult
import com.example.sonicflow.engine.accessibility.ScreenSnapshot
import com.example.sonicflow.engine.accessibility.SonicAccessibilityService
import com.example.sonicflow.engine.click.AndroidMonotonicClock
import com.example.sonicflow.engine.click.MonotonicClock
import com.example.sonicflow.engine.condition.ConditionEvalResult
import com.example.sonicflow.engine.condition.ConditionEvaluationEngine
import com.example.sonicflow.engine.condition.ConditionScopeContext
import com.example.sonicflow.engine.debug.AutomationRunStatus
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.monitor.ScreenSnapshotSource
import com.example.sonicflow.model.BlockCategory
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.FlowConnection
import com.example.sonicflow.model.WorkflowDefinition
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class FlowEngine(
    private val accessibilityGateway: AccessibilityGateway,
    private val screenMonitoringEngine: ScreenSnapshotSource,
    private val conditionEngine: ConditionEvaluationEngine,
    private val workflowRepository: WorkflowRepository,
    private val telemetryStore: DebugTelemetryStore,
    private val onShowNotification: (String, String) -> Unit = { _, _ -> },
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: MonotonicClock = AndroidMonotonicClock()
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var executionJob: Job? = null
    private val emergencyStopped = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    private val loopCounters = mutableMapOf<String, Int>()
    private val retryCounters = mutableMapOf<String, Int>()

    fun startWorkflow(
        workflow: WorkflowDefinition,
        overrideTargetPackage: String = "",
        testMode: Boolean = false
    ) {
        stop(isEmergency = false)
        emergencyStopped.set(false)
        paused.set(false)
        loopCounters.clear()
        retryCounters.clear()

        val effectiveTargetPkg = overrideTargetPackage.ifBlank { workflow.targetPackageName }
        telemetryStore.update {
            it.copy(
                automationStatus = AutomationRunStatus.RUNNING,
                currentWorkflowId = workflow.id,
                currentWorkflowName = workflow.name,
                currentBlockId = "",
                currentBlockLabel = "Starting...",
                currentCondition = "None",
                lastConditionMatched = null,
                errorMessage = null,
                testModeEnabled = testMode,
                executionResult = if (testMode) "Running (Test Mode)" else "Running"
            )
        }
        telemetryStore.log(
            if (testMode) "TEST" else "INFO",
            "FlowEngine",
            "Started '${workflow.name}' (blocks=${workflow.blocks.size}, testMode=$testMode)"
        )

        executionJob = scope.launch {
            workflowRepository.recordRun(workflow.id)
            runGraph(workflow, effectiveTargetPkg, testMode)
        }
    }

    /**
     * Deterministic graph execution exposed as suspend for direct unit testing as well as service execution.
     */
    suspend fun runGraph(
        workflow: WorkflowDefinition,
        effectiveTargetPkg: String,
        testMode: Boolean,
        maxStepsGuard: Int = 5000,
        snapshotProvider: (suspend () -> ScreenSnapshot)? = null
    ) {
        val blocksById = workflow.blocks.associateBy { it.id }
        val startBlock = workflow.blocks.firstOrNull {
            it.type == BlockType.START || it.type == BlockType.MANUAL_START
        } ?: workflow.blocks.firstOrNull { it.type.category == BlockCategory.TRIGGER }
            ?: workflow.blocks.firstOrNull()

        if (startBlock == null) {
            failSafely(workflow, null, "Workflow contains no executable blocks")
            return
        }

        var currentBlock: FlowBlock? = startBlock
        var conditionScope = ConditionScopeContext()
        var currentSnapshot = ScreenSnapshot()
        var lastScreenChangeSnapshotTime = SonicAccessibilityService.lastScreenChangeAtMs
        var stepCount = 0
        val loopStack = ArrayDeque<String>()

        while (currentBlock != null && !emergencyStopped.get() && stepCount < maxStepsGuard) {
            while (paused.get() && !emergencyStopped.get()) {
                delay(50L)
            }
            if (emergencyStopped.get()) break

            val block = currentBlock
            stepCount++
            val blockStartNs = clock.elapsedNanos()

            telemetryStore.update {
                it.copy(
                    currentBlockId = block.id,
                    currentBlockLabel = block.label,
                    testModeEnabled = testMode
                )
            }

            var nextBlockId: String? = null
            var stepStatus = if (testMode) "TEST_SIMULATED" else "SUCCESS"
            var stepMsg = block.label

            when (block.type) {
                BlockType.START, BlockType.MANUAL_START -> {
                    conditionScope = ConditionScopeContext()
                    nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                }

                BlockType.APP_OPENED -> {
                    val requiredPkg = block.config.packageName.ifBlank { effectiveTargetPkg }
                    if (requiredPkg.isBlank() || testMode) {
                        stepMsg = if (testMode) "[TEST] App check passed" else "No app restriction set; active screen allowed"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        currentSnapshot = snapshotProvider?.invoke()
                            ?: screenMonitoringEngine.captureHybridSnapshot(forceOcrRefresh = false)
                        val activePkg = currentSnapshot.activePackageName
                        if (activePkg == requiredPkg) {
                            stepMsg = "Target app active: $requiredPkg"
                            nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                        } else {
                            // Poll briefly instead of falsely succeeding
                            stepMsg = "Waiting for target app '$requiredPkg' (active='$activePkg')"
                            delay(250L)
                            nextBlockId = block.id
                        }
                    }
                }

                BlockType.READ_SCREEN_TEXT, BlockType.TAKE_SCREENSHOT -> {
                    conditionScope = ConditionScopeContext()
                    currentSnapshot = snapshotProvider?.invoke()
                        ?: screenMonitoringEngine.captureHybridSnapshot(forceOcrRefresh = true)
                    stepMsg = "Captured ${currentSnapshot.uiNodes.size} UI nodes & ${currentSnapshot.ocrItems.size} OCR lines"
                    nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                }

                BlockType.TEXT_APPEARED -> {
                    currentSnapshot = snapshotProvider?.invoke()
                        ?: screenMonitoringEngine.captureHybridSnapshot(forceOcrRefresh = true)
                    val found = currentSnapshot.allTextCombined()
                        .contains(block.config.textQuery, ignoreCase = !block.config.caseSensitive)
                    if (found || testMode) {
                        stepMsg = "Text appeared: '${block.config.textQuery}'"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        delay(150L)
                        nextBlockId = block.id
                    }
                }

                BlockType.SCREEN_CHANGED -> {
                    if (testMode) {
                        stepMsg = "[TEST] Verified next screen state"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        val beforeText = currentSnapshot.allTextCombined()
                        currentSnapshot = snapshotProvider?.invoke()
                            ?: screenMonitoringEngine.captureHybridSnapshot(forceOcrRefresh = true)
                        val afterText = currentSnapshot.allTextCombined()
                        val changed = SonicAccessibilityService.lastScreenChangeAtMs > lastScreenChangeSnapshotTime ||
                            (beforeText != afterText) ||
                            (block.config.textQuery.isNotBlank() && afterText.contains(block.config.textQuery, ignoreCase = true))
                        lastScreenChangeSnapshotTime = SonicAccessibilityService.lastScreenChangeAtMs
                        if (changed) {
                            stepMsg = "Next screen verified"
                            nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                        } else {
                            stepMsg = "Screen did not change as expected"
                            val noBranch = nextConnectionTarget(workflow.connections, block.id, BranchType.NO)
                            if (noBranch != null) {
                                nextBlockId = noBranch
                            } else {
                                stepStatus = "FAILED"
                                failSafely(workflow, block, stepMsg)
                                return
                            }
                        }
                    }
                }

                BlockType.TIMER_TRIGGER, BlockType.WAIT -> {
                    val waitMs = block.config.delayMs.coerceIn(10L, 60_000L)
                    stepMsg = "Waited ${waitMs}ms"
                    delay(waitMs)
                    nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                }

                BlockType.REPEAT_TRIGGER -> {
                    delay(block.config.delayMs.coerceIn(25L, 10_000L))
                    nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                }

                BlockType.IF, BlockType.ELSE_IF, BlockType.ELSE,
                BlockType.AND, BlockType.OR, BlockType.NOT,
                BlockType.TEXT_CONTAINS, BlockType.TEXT_EQUALS, BlockType.TEXT_NOT_CONTAINS,
                BlockType.NUMBER_GREATER_THAN, BlockType.NUMBER_LESS_THAN,
                BlockType.NUMBER_EQUALS, BlockType.NUMBER_BETWEEN,
                BlockType.REGEX_MATCH, BlockType.BUTTON_EXISTS,
                BlockType.IMAGE_EXISTS, BlockType.SCREEN_REGION_MATCHES -> {
                    val eval: ConditionEvalResult = conditionEngine.evaluateBlock(
                        block = block,
                        snapshot = currentSnapshot,
                        scope = conditionScope
                    )
                    conditionScope = eval.updatedScope
                    stepMsg = eval.summary
                    telemetryStore.update {
                        it.copy(
                            currentCondition = "${block.label}: ${eval.summary}",
                            lastConditionMatched = eval.matched
                        )
                    }
                    nextBlockId = if (block.type == BlockType.ELSE) {
                        nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                            ?: nextConnectionTarget(workflow.connections, block.id, BranchType.YES)
                    } else if (eval.matched) {
                        nextConnectionTarget(workflow.connections, block.id, BranchType.YES)
                            ?: nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        nextConnectionTarget(workflow.connections, block.id, BranchType.NO)
                    }
                }

                BlockType.CLICK_COORDINATE, BlockType.CLICK_TEXT, BlockType.CLICK_UI_BUTTON,
                BlockType.LONG_PRESS, BlockType.DOUBLE_CLICK, BlockType.SWIPE,
                BlockType.SCROLL, BlockType.TYPE_TEXT, BlockType.PRESS_BACK -> {
                    val actionResult = executeActionWithRetry(block, conditionScope, testMode)
                    when (actionResult) {
                        is ActionExecutionResult.Success -> {
                            stepMsg = actionResult.detail
                            telemetryStore.update {
                                it.copy(
                                    lastSuccessfulAction = actionResult.detail,
                                    executionResult = actionResult.detail,
                                    errorMessage = null
                                )
                            }
                            nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                        }
                        is ActionExecutionResult.Failure -> {
                            stepStatus = "FAILED"
                            stepMsg = actionResult.reason
                            val retryFailTarget = nextConnectionTarget(workflow.connections, block.id, BranchType.RETRY_FAIL)
                            if (retryFailTarget != null) {
                                nextBlockId = retryFailTarget
                            } else {
                                failSafely(workflow, block, actionResult.reason)
                                return
                            }
                        }
                    }
                }

                BlockType.TOGGLE_MONITORING -> {
                    if (block.config.monitoringEnabled) {
                        screenMonitoringEngine.startContinuousOcrMonitoring()
                        stepMsg = "Continuous OCR monitoring enabled"
                    } else {
                        screenMonitoringEngine.stopContinuousOcrMonitoring()
                        stepMsg = "Continuous OCR monitoring paused"
                    }
                    nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                }

                BlockType.SHOW_NOTIFICATION -> {
                    onShowNotification(workflow.name, block.config.notificationMessage)
                    stepMsg = "Notification posted: ${block.config.notificationMessage}"
                    nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                }

                BlockType.LOOP -> {
                    val count = loopCounters.getOrDefault(block.id, 0)
                    val shouldLoop = block.config.unlimited || count < block.config.repeatCount.coerceAtLeast(1)
                    if (shouldLoop) {
                        loopCounters[block.id] = count + 1
                        if (loopStack.lastOrNull() != block.id) loopStack.addLast(block.id)
                        stepMsg = "Loop iteration ${count + 1}"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.LOOP_BODY)
                            ?: nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        loopCounters.remove(block.id)
                        if (loopStack.lastOrNull() == block.id) loopStack.removeLast()
                        stepMsg = "Loop completed"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    }
                }

                BlockType.FOR_EACH -> {
                    val items = currentSnapshot.uiNodes.filter { it.isClickable && it.effectiveText.isNotBlank() }
                    val idx = loopCounters.getOrDefault(block.id, 0)
                    if (idx < items.size) {
                        val item = items[idx]
                        conditionScope = ConditionScopeContext(item.containerId, item.bounds)
                        loopCounters[block.id] = idx + 1
                        if (loopStack.lastOrNull() != block.id) loopStack.addLast(block.id)
                        stepMsg = "For-Each item ${idx + 1}/${items.size}: ${item.effectiveText.take(24)}"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.LOOP_BODY)
                            ?: nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        loopCounters.remove(block.id)
                        if (loopStack.lastOrNull() == block.id) loopStack.removeLast()
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    }
                }

                BlockType.WHILE -> {
                    val eval = conditionEngine.evaluateBlock(
                        block.copy(type = BlockType.IF),
                        currentSnapshot,
                        conditionScope
                    )
                    if (eval.matched) {
                        if (loopStack.lastOrNull() != block.id) loopStack.addLast(block.id)
                        stepMsg = "WHILE true: ${eval.summary}"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.LOOP_BODY)
                            ?: nextConnectionTarget(workflow.connections, block.id, BranchType.YES)
                    } else {
                        if (loopStack.lastOrNull() == block.id) loopStack.removeLast()
                        stepMsg = "WHILE false; exiting"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NO)
                            ?: nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    }
                }

                BlockType.WAIT_UNTIL -> {
                    val deadlineNs = clock.elapsedNanos() + block.config.timeoutMs.coerceIn(200L, 60_000L) * 1_000_000L
                    var matched = false
                    while (!matched && clock.elapsedNanos() < deadlineNs && !emergencyStopped.get()) {
                        currentSnapshot = snapshotProvider?.invoke()
                            ?: screenMonitoringEngine.captureHybridSnapshot(forceOcrRefresh = true)
                        val eval = conditionEngine.evaluateBlock(
                            block.copy(type = BlockType.IF),
                            currentSnapshot,
                            conditionScope
                        )
                        if (eval.matched) {
                            conditionScope = eval.updatedScope
                            matched = true
                        } else if (testMode) {
                            matched = true
                        } else {
                            delay(150L)
                        }
                    }
                    if (matched) {
                        stepMsg = "WAIT UNTIL condition satisfied"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        stepStatus = "FAILED"
                        failSafely(workflow, block, "WAIT UNTIL timed out after ${block.config.timeoutMs}ms")
                        return
                    }
                }

                BlockType.RETRY -> {
                    val attempts = retryCounters.getOrDefault(block.id, 0)
                    if (attempts < block.config.retryCount.coerceAtLeast(1)) {
                        retryCounters[block.id] = attempts + 1
                        stepMsg = "Retry attempt ${attempts + 1}"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    } else {
                        retryCounters.remove(block.id)
                        stepMsg = "Retry budget exhausted"
                        nextBlockId = nextConnectionTarget(workflow.connections, block.id, BranchType.RETRY_FAIL)
                    }
                }

                BlockType.BREAK -> {
                    val enclosingLoopId = loopStack.removeLastOrNull()
                    if (enclosingLoopId != null) {
                        loopCounters.remove(enclosingLoopId)
                        nextBlockId = nextConnectionTarget(workflow.connections, enclosingLoopId, BranchType.NEXT)
                    }
                    stepMsg = "Break from loop"
                }

                BlockType.CONTINUE -> {
                    delay(block.config.delayMs.coerceIn(50L, 10_000L))
                    val target = block.config.targetBlockId.takeIf { it.isNotBlank() }
                        ?: loopStack.lastOrNull()
                        ?: nextConnectionTarget(workflow.connections, block.id, BranchType.NEXT)
                    stepMsg = "Continue monitoring / loop"
                    nextBlockId = target
                }

                BlockType.GOTO -> {
                    nextBlockId = block.config.targetBlockId.takeIf { it in blocksById }
                    stepMsg = "Jump to ${blocksById[nextBlockId]?.label ?: nextBlockId}"
                }

                BlockType.STOP_WORKFLOW, BlockType.END -> {
                    stepMsg = "Workflow ended cleanly"
                    nextBlockId = null
                }
            }

            val durationMs = ((clock.elapsedNanos() - blockStartNs) / 1_000_000L).coerceAtLeast(1L)
            telemetryStore.update { it.copy(workflowCycleDurationMs = durationMs) }
            workflowRepository.logStep(
                workflowId = workflow.id,
                workflowName = workflow.name,
                blockId = block.id,
                blockLabel = block.label,
                status = stepStatus,
                message = stepMsg,
                durationMs = durationMs
            )

            // If we completed a step inside an active LOOP and reached a dead end, automatically return to enclosing LOOP
            currentBlock = if (nextBlockId != null) {
                blocksById[nextBlockId]
            } else if (block.type != BlockType.END && block.type != BlockType.STOP_WORKFLOW && loopStack.isNotEmpty()) {
                blocksById[loopStack.last()]
            } else {
                null
            }
        }

        val finalStatus = when {
            emergencyStopped.get() -> AutomationRunStatus.EMERGENCY_STOPPED
            stepCount >= maxStepsGuard -> AutomationRunStatus.STOPPED
            else -> AutomationRunStatus.STOPPED
        }
        telemetryStore.update {
            it.copy(
                automationStatus = finalStatus,
                executionResult = if (emergencyStopped.get()) "Emergency Stopped" else "Completed ($stepCount steps)"
            )
        }
        telemetryStore.log("INFO", "FlowEngine", "Finished '${workflow.name}' ($stepCount steps)")
    }

    private suspend fun executeActionWithRetry(
        block: FlowBlock,
        scope: ConditionScopeContext,
        testMode: Boolean
    ): ActionExecutionResult {
        val maxRetries = block.config.retryCount.coerceIn(0, 5)
        var attempt = 0
        var lastFailure: ActionExecutionResult.Failure? = null

        while (attempt <= maxRetries && !emergencyStopped.get()) {
            val result = executeActionOnce(block, scope, testMode)
            if (result is ActionExecutionResult.Success) {
                if (block.type in setOf(
                        BlockType.CLICK_COORDINATE,
                        BlockType.CLICK_TEXT,
                        BlockType.CLICK_UI_BUTTON,
                        BlockType.LONG_PRESS,
                        BlockType.DOUBLE_CLICK
                    )
                ) {
                    telemetryStore.update {
                        it.copy(
                            clickCount = it.clickCount + 1,
                            lastClickCoordinate = if (block.type == BlockType.CLICK_COORDINATE) {
                                "(${block.config.coordinateX.toInt()}, ${block.config.coordinateY.toInt()})"
                            } else {
                                block.config.textQuery
                            }
                        )
                    }
                }
                return result
            }
            lastFailure = result as ActionExecutionResult.Failure
            telemetryStore.log("WARN", "FlowEngine", "Action '${block.label}' attempt ${attempt + 1} failed: ${lastFailure.reason}")
            if (!lastFailure.recoverable || attempt == maxRetries) break
            attempt++
            delay(120L)
        }

        return lastFailure ?: ActionExecutionResult.Failure("Unknown action failure")
    }

    private suspend fun executeActionOnce(
        block: FlowBlock,
        scope: ConditionScopeContext,
        testMode: Boolean
    ): ActionExecutionResult {
        val cfg = block.config
        if (testMode) {
            return ActionExecutionResult.Success("[TEST MODE] Intended: ${block.type.displayName} (${cfg.textQuery.ifBlank { "${cfg.coordinateX.toInt()},${cfg.coordinateY.toInt()}" }})")
        }
        if (!accessibilityGateway.isConnected()) {
            return ActionExecutionResult.Failure("Accessibility service is not connected", recoverable = false)
        }

        return when (block.type) {
            BlockType.CLICK_COORDINATE -> accessibilityGateway.clickCoordinate(cfg.coordinateX, cfg.coordinateY, cfg.durationMs)
            BlockType.DOUBLE_CLICK -> accessibilityGateway.doubleClickCoordinate(cfg.coordinateX, cfg.coordinateY)
            BlockType.LONG_PRESS -> accessibilityGateway.longPressCoordinate(cfg.coordinateX, cfg.coordinateY, cfg.durationMs.coerceAtLeast(500L))
            BlockType.SWIPE -> accessibilityGateway.swipe(cfg.coordinateX, cfg.coordinateY, cfg.endX, cfg.endY, cfg.durationMs.coerceAtLeast(120L))
            BlockType.SCROLL -> accessibilityGateway.scrollContainer(cfg.scrollForward)
            BlockType.TYPE_TEXT -> accessibilityGateway.typeText(cfg.textQuery)
            BlockType.PRESS_BACK -> accessibilityGateway.pressBack()
            BlockType.CLICK_TEXT, BlockType.CLICK_UI_BUTTON -> {
                // First try Accessibility node in the scoped container/bounds, then fall back to OCR bounds tap!
                val accResult = accessibilityGateway.clickUiTextOrButton(
                    query = cfg.textQuery,
                    caseSensitive = cfg.caseSensitive,
                    preferButton = block.type == BlockType.CLICK_UI_BUTTON,
                    preferredContainerId = scope.anchoredContainerId,
                    preferredBounds = scope.anchoredBounds,
                    proximityPx = cfg.containerProximityPx,
                    fallbackClickDurationMs = cfg.durationMs
                )
                if (accResult is ActionExecutionResult.Success) {
                    accResult
                } else {
                    val snapshot = screenMonitoringEngine.captureHybridSnapshot(forceOcrRefresh = true)
                    val ocrHit = snapshot.ocrItems.firstOrNull { item ->
                        val textMatch = item.text.contains(cfg.textQuery, ignoreCase = !cfg.caseSensitive)
                        val scopeMatch = !cfg.requireSameContainer || scope.anchoredBounds == null ||
                            item.bounds.overlapsOrNear(scope.anchoredBounds, cfg.containerProximityPx)
                        textMatch && scopeMatch
                    }
                    if (ocrHit != null) {
                        accessibilityGateway.clickCoordinate(ocrHit.bounds.centerX, ocrHit.bounds.centerY, cfg.durationMs)
                    } else {
                        accResult
                    }
                }
            }
            else -> ActionExecutionResult.Success("No-op")
        }
    }

    private suspend fun failSafely(workflow: WorkflowDefinition, block: FlowBlock?, reason: String) {
        telemetryStore.update {
            it.copy(
                automationStatus = AutomationRunStatus.ERROR,
                errorMessage = reason,
                executionResult = "Stopped on error: $reason"
            )
        }
        telemetryStore.log("ERROR", "FlowEngine", reason)
        workflowRepository.logStep(
            workflowId = workflow.id,
            workflowName = workflow.name,
            blockId = block?.id ?: "engine",
            blockLabel = block?.label ?: "FlowEngine",
            status = "FAILED",
            message = reason,
            durationMs = 0L
        )
    }

    private fun nextConnectionTarget(
        connections: List<FlowConnection>,
        fromId: String,
        branch: BranchType
    ): String? = connections.firstOrNull { it.fromBlockId == fromId && it.branch == branch }?.toBlockId

    fun pause() {
        paused.set(true)
        telemetryStore.update { it.copy(automationStatus = AutomationRunStatus.PAUSED) }
        telemetryStore.log("INFO", "FlowEngine", "Workflow paused")
    }

    fun resume() {
        paused.set(false)
        if (executionJob?.isActive == true) {
            telemetryStore.update { it.copy(automationStatus = AutomationRunStatus.RUNNING) }
            telemetryStore.log("INFO", "FlowEngine", "Workflow resumed")
        }
    }

    fun stop(isEmergency: Boolean = false) {
        if (isEmergency) {
            emergencyStopped.set(true)
            telemetryStore.log("WARN", "FlowEngine", "EMERGENCY STOP triggered")
        }
        paused.set(false)
        executionJob?.cancel()
        executionJob = null
        telemetryStore.update {
            it.copy(
                automationStatus = if (isEmergency) AutomationRunStatus.EMERGENCY_STOPPED else AutomationRunStatus.STOPPED
            )
        }
    }
}
