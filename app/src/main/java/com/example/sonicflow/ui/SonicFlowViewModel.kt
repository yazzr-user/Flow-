package com.example.sonicflow.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.sonicflow.SonicFlowApp
import com.example.sonicflow.data.db.ExecutionLogEntity
import com.example.sonicflow.data.preferences.AccentTheme
import com.example.sonicflow.data.preferences.AppPreferences
import com.example.sonicflow.data.preferences.ButtonCornerStyle
import com.example.sonicflow.data.preferences.FloatingPanelConfig
import com.example.sonicflow.data.preferences.PerformanceMode
import com.example.sonicflow.data.preferences.ThemeMode
import com.example.sonicflow.data.repository.ExampleWorkflows
import com.example.sonicflow.data.repository.WorkflowSummary
import com.example.sonicflow.engine.click.ClickActionKind
import com.example.sonicflow.engine.click.ClickEngineConfig
import com.example.sonicflow.engine.click.ClickEngineMetrics
import com.example.sonicflow.engine.click.ClickMode
import com.example.sonicflow.engine.click.ClickPoint
import com.example.sonicflow.engine.click.HardwarePressureCapability
import com.example.sonicflow.engine.debug.DebugTelemetryState
import com.example.sonicflow.engine.ocr.OcrMonitorConfig
import com.example.sonicflow.engine.ocr.OcrSnapshotResult
import com.example.sonicflow.engine.performance.DevicePerformanceSnapshot
import com.example.sonicflow.model.BlockConfig
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.FlowConnection
import com.example.sonicflow.model.WorkflowDefinition
import com.example.sonicflow.model.WorkflowValidationResult
import com.example.sonicflow.permissions.InstalledAppInfo
import com.example.sonicflow.permissions.PermissionSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class FlowEditorState(
    val workflow: WorkflowDefinition = ExampleWorkflows.createFareOfferExample(),
    val selectedBlockId: String? = null,
    val connectingFromBlockId: String? = null,
    val connectingBranch: BranchType = BranchType.NEXT,
    val copiedBlock: FlowBlock? = null,
    val zoom: Float = 1.0f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val validation: WorkflowValidationResult? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val statusBanner: String? = null
)

class SonicFlowViewModel(application: Application) : AndroidViewModel(application) {
    private val container = SonicFlowApp.container(application)

    val preferences: StateFlow<AppPreferences> = container.preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    val telemetry: StateFlow<DebugTelemetryState> = container.telemetryStore.state

    val workflows: StateFlow<List<WorkflowSummary>> = container.workflowRepository.workflows
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val persistedLogs: StateFlow<List<ExecutionLogEntity>> = container.workflowRepository.recentLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clickMetrics: StateFlow<ClickEngineMetrics> = container.clickEngine.metrics

    val ocrConfig: StateFlow<OcrMonitorConfig> = container.ocrEngine.config
    val ocrLatest: StateFlow<OcrSnapshotResult?> = container.ocrEngine.latestResult
    val ocrHistory: StateFlow<List<OcrSnapshotResult>> = container.ocrEngine.history
    val hasMediaProjection: StateFlow<Boolean> = container.screenMonitoringEngine.hasProjection
    val isOcrMonitoring: StateFlow<Boolean> = container.screenMonitoringEngine.isMonitoring

    val performanceSnapshot: StateFlow<DevicePerformanceSnapshot> = container.performanceManager.snapshot

    val hardwarePressureCapability: HardwarePressureCapability = container.hardwarePressureCapability

    private val _permissions = MutableStateFlow(container.permissionManager.getStatus())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _clickConfig = MutableStateFlow(ClickEngineConfig())
    val clickConfig: StateFlow<ClickEngineConfig> = _clickConfig.asStateFlow()

    private val _editorState = MutableStateFlow(FlowEditorState())
    val editorState: StateFlow<FlowEditorState> = _editorState.asStateFlow()

    private val undoStack = ArrayDeque<WorkflowDefinition>()
    private val redoStack = ArrayDeque<WorkflowDefinition>()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            container.workflowRepository.ensureSeeded()
            val firstWf = container.workflowRepository.getWorkflow(preferences.value.activeWorkflowId)
                ?: container.workflowRepository.getAllWorkflowsOnce().firstOrNull()
            if (firstWf != null) {
                _editorState.update {
                    it.copy(
                        workflow = firstWf,
                        validation = container.flowValidator.validate(firstWf)
                    )
                }
            }
            _installedApps.value = container.permissionManager.queryLaunchableApps()
        }

        viewModelScope.launch {
            while (isActive) {
                refreshSystemStatus()
                delay(1500L)
            }
        }
    }

    fun refreshSystemStatus() {
        _permissions.value = container.permissionManager.getStatus()
        container.performanceManager.refresh(
            ocrActive = isOcrMonitoring.value,
            clickActive = clickMetrics.value.isRunning
        )
        container.telemetryStore.update {
            it.copy(accessibilityConnected = _permissions.value.accessibilityEnabled)
        }
    }

    fun refreshInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = container.permissionManager.queryLaunchableApps()
        }
    }

    // Master & Automation controls
    fun setMasterToggle(enabled: Boolean) = container.setMasterToggle(enabled)
    fun startActiveWorkflow() = container.startActiveWorkflow()
    fun pauseAutomation() = container.pauseAll()
    fun resumeAutomation() = container.resumeAll()
    fun stopAutomation() = container.stopAllAutomation(isEmergency = false)
    fun emergencyStop() = container.stopAllAutomation(isEmergency = true)

    fun setActiveWorkflow(id: String) {
        viewModelScope.launch {
            container.preferencesRepository.updateActiveWorkflow(id)
            container.workflowRepository.getWorkflow(id)?.let { wf ->
                loadWorkflowIntoEditor(wf)
            }
        }
    }

    fun setTargetApp(packageName: String, appName: String) {
        viewModelScope.launch {
            container.preferencesRepository.updateTargetApp(packageName, appName)
        }
    }

    fun launchTargetApp(): Boolean = container.launchTargetApp(preferences.value.selectedTargetPackage)

    fun runCrossAppDiagnosticScan() = container.runLiveCrossAppDiagnosticScan()

    fun toggleFloatingPanel(show: Boolean) = container.toggleFloatingPanel(show)

    // Click Engine Controls
    fun updateClickConfig(transform: (ClickEngineConfig) -> ClickEngineConfig) {
        _clickConfig.update(transform)
    }

    fun startClickEngine() {
        container.clickEngine.clearEmergencyFlag()
        container.clickEngine.start(_clickConfig.value.copy(testMode = preferences.value.testModeEnabled))
    }

    fun pauseClickEngine() = container.clickEngine.pause()
    fun resumeClickEngine() = container.clickEngine.resume()
    fun stopClickEngine() = container.clickEngine.stop()

    fun addClickPoint() {
        _clickConfig.update { cfg ->
            val idx = cfg.points.size + 1
            cfg.copy(
                points = cfg.points + ClickPoint(
                    id = "pt_${UUID.randomUUID().toString().take(6)}",
                    label = "Point $idx",
                    kind = ClickActionKind.TAP,
                    x = 300f + (idx * 60f) % 500f,
                    y = 900f + (idx * 80f) % 600f,
                    delayAfterMs = cfg.targetIntervalMs
                )
            )
        }
    }

    fun updateClickPoint(id: String, transform: (ClickPoint) -> ClickPoint) {
        _clickConfig.update { cfg ->
            cfg.copy(points = cfg.points.map { if (it.id == id) transform(it) else it })
        }
    }

    fun removeClickPoint(id: String) {
        _clickConfig.update { cfg ->
            if (cfg.points.size <= 1) cfg
            else cfg.copy(points = cfg.points.filterNot { it.id == id })
        }
    }

    fun runOneShotTestTap(x: Float, y: Float) {
        viewModelScope.launch {
            container.clickEngine.clearEmergencyFlag()
            val res = container.clickEngine.executeSingleAction(
                kind = ClickActionKind.TAP,
                x = x,
                y = y,
                durationMs = _clickConfig.value.clickDurationMs,
                testMode = preferences.value.testModeEnabled
            )
            container.telemetryStore.log("INFO", "TestPad", res.toString())
        }
    }

    fun runOneShotTestGesture(point: ClickPoint) {
        viewModelScope.launch {
            container.clickEngine.clearEmergencyFlag()
            val cfg = _clickConfig.value
            val dur = when (point.kind) {
                ClickActionKind.LONG_PRESS -> maxOf(point.pressDurationMs, cfg.longPressDurationMs)
                ClickActionKind.SWIPE, ClickActionKind.DRAG_AND_DROP, ClickActionKind.MULTI_TOUCH_PINCH -> cfg.swipeDurationMs
                else -> cfg.clickDurationMs
            }
            val res = if (point.kind == ClickActionKind.MULTI_TOUCH_PINCH && !preferences.value.testModeEnabled) {
                container.accessibilityGateway.dispatchMultiTouch(
                    listOf(
                        com.example.sonicflow.engine.accessibility.TouchStrokeSpec(
                            startX = point.x,
                            startY = point.y,
                            endX = point.endX,
                            endY = point.endY,
                            startTimeMs = 0L,
                            durationMs = dur.coerceIn(120L, 2500L)
                        ),
                        com.example.sonicflow.engine.accessibility.TouchStrokeSpec(
                            startX = point.secondFingerStartX,
                            startY = point.secondFingerStartY,
                            endX = point.secondFingerEndX,
                            endY = point.secondFingerEndY,
                            startTimeMs = 0L,
                            durationMs = dur.coerceIn(120L, 2500L)
                        )
                    )
                )
            } else {
                container.clickEngine.executeSingleAction(
                    kind = point.kind,
                    x = point.x,
                    y = point.y,
                    endX = point.endX,
                    endY = point.endY,
                    durationMs = dur,
                    testMode = preferences.value.testModeEnabled
                )
            }
            container.telemetryStore.log("INFO", "GestureTest", res.toString())
        }
    }

    // OCR Monitor Controls
    fun updateOcrConfig(transform: (OcrMonitorConfig) -> OcrMonitorConfig) {
        container.ocrEngine.updateConfig(transform)
    }

    fun startOcrMonitoring() {
        container.screenMonitoringEngine.startContinuousOcrMonitoring()
    }

    fun stopOcrMonitoring() {
        container.screenMonitoringEngine.stopContinuousOcrMonitoring()
    }

    fun clearOcrHistory() = container.ocrEngine.clearHistory()

    fun runSampleOfferOcrTest() {
        viewModelScope.launch(Dispatchers.Default) {
            val bmp = Bitmap.createBitmap(900, 420, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.parseColor("#0F172A"))
            val cardPaint = Paint().apply { color = Color.parseColor("#1E293B") }
            canvas.drawRoundRect(30f, 30f, 870f, 390f, 24f, 24f, cardPaint)
            val titlePaint = Paint().apply {
                color = Color.WHITE
                textSize = 44f
                typeface = Typeface.DEFAULT_BOLD
                isAntiAlias = true
            }
            val subPaint = Paint().apply {
                color = Color.parseColor("#CBD5E1")
                textSize = 36f
                isAntiAlias = true
            }
            val pricePaint = Paint().apply {
                color = Color.parseColor("#00E676")
                textSize = 52f
                typeface = Typeface.DEFAULT_BOLD
                isAntiAlias = true
            }
            canvas.drawText("Pickup: Pellamedu, Coimbatore", 64f, 115f, titlePaint)
            canvas.drawText("Fare Offer: Rs 50.00  |  2.4 km", 64f, 190f, pricePaint)
            canvas.drawText("Confirm", 360f, 315f, titlePaint)
            canvas.drawText("Tap Confirm to accept request", 64f, 365f, subPaint)

            container.ocrEngine.recognizeSingleBitmap(bmp, captureLatencyMs = 4L)
            bmp.recycle()
            container.telemetryStore.log("INFO", "OcrTest", "Executed on-device ML Kit OCR on sample offer card")
        }
    }

    // Flow Builder Operations
    fun loadWorkflowIntoEditor(workflow: WorkflowDefinition) {
        undoStack.clear()
        redoStack.clear()
        _editorState.value = FlowEditorState(
            workflow = workflow,
            selectedBlockId = workflow.blocks.firstOrNull()?.id,
            validation = container.flowValidator.validate(workflow)
        )
    }

    fun createNewBlankWorkflow(name: String = "New Automation Flow") {
        val now = System.currentTimeMillis()
        val start = FlowBlock("b_start_${UUID.randomUUID().toString().take(4)}", BlockType.START, "Start", 180f, 60f)
        val end = FlowBlock("b_end_${UUID.randomUUID().toString().take(4)}", BlockType.END, "End", 180f, 340f)
        val wf = WorkflowDefinition(
            id = "wf_${UUID.randomUUID().toString().take(8)}",
            name = name,
            description = "Custom visual automation workflow",
            blocks = listOf(start, end),
            connections = listOf(FlowConnection("c_${UUID.randomUUID().toString().take(6)}", start.id, end.id, BranchType.NEXT)),
            createdAt = now,
            updatedAt = now
        )
        loadWorkflowIntoEditor(wf)
        saveEditorWorkflow()
    }

    private fun mutateWorkflow(pushUndo: Boolean = true, transform: (WorkflowDefinition) -> WorkflowDefinition) {
        val current = _editorState.value.workflow
        if (pushUndo) {
            undoStack.addLast(current)
            if (undoStack.size > 40) undoStack.removeFirst()
            redoStack.clear()
        }
        val next = transform(current).copy(updatedAt = System.currentTimeMillis())
        _editorState.update {
            it.copy(
                workflow = next,
                validation = container.flowValidator.validate(next),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun undoEditor() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_editorState.value.workflow)
        _editorState.update {
            it.copy(
                workflow = prev,
                validation = container.flowValidator.validate(prev),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun redoEditor() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_editorState.value.workflow)
        _editorState.update {
            it.copy(
                workflow = next,
                validation = container.flowValidator.validate(next),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun selectBlock(blockId: String?) {
        val current = _editorState.value
        val sourceId = current.connectingFromBlockId
        if (sourceId != null && blockId != null && sourceId != blockId) {
            connectBlocks(sourceId, blockId, current.connectingBranch)
            return
        }
        _editorState.update { it.copy(selectedBlockId = blockId, connectingFromBlockId = null) }
    }

    fun beginConnection(fromBlockId: String, branch: BranchType) {
        _editorState.update {
            it.copy(
                connectingFromBlockId = fromBlockId,
                connectingBranch = branch,
                statusBanner = "Tap target block to connect (${branch.label} branch)"
            )
        }
    }

    fun cancelConnection() {
        _editorState.update { it.copy(connectingFromBlockId = null, statusBanner = null) }
    }

    private fun connectBlocks(fromId: String, toId: String, branch: BranchType) {
        mutateWorkflow { wf ->
            val filtered = wf.connections.filterNot { it.fromBlockId == fromId && it.branch == branch }
            val newConn = FlowConnection("c_${UUID.randomUUID().toString().take(6)}", fromId, toId, branch)
            wf.copy(connections = filtered + newConn)
        }
        _editorState.update {
            it.copy(connectingFromBlockId = null, selectedBlockId = toId, statusBanner = "Connected ${branch.label} branch")
        }
    }

    fun removeConnection(connectionId: String) {
        mutateWorkflow { wf ->
            wf.copy(connections = wf.connections.filterNot { it.id == connectionId })
        }
    }

    fun addBlockToCanvas(type: BlockType) {
        val existingCount = _editorState.value.workflow.blocks.size
        val newBlock = FlowBlock(
            id = "b_${UUID.randomUUID().toString().take(6)}",
            type = type,
            label = type.displayName,
            x = 140f + ((existingCount % 3) * 70f),
            y = 120f + ((existingCount % 6) * 140f),
            config = defaultConfigFor(type)
        )
        mutateWorkflow { wf -> wf.copy(blocks = wf.blocks + newBlock) }
        _editorState.update { it.copy(selectedBlockId = newBlock.id, statusBanner = "Added ${type.displayName}") }
    }

    private fun defaultConfigFor(type: BlockType): BlockConfig {
        return when (type) {
            BlockType.WAIT -> BlockConfig(delayMs = 500L)
            BlockType.LOOP -> BlockConfig(repeatCount = 3)
            BlockType.RETRY -> BlockConfig(retryCount = 2)
            else -> BlockConfig()
        }
    }

    fun moveBlock(blockId: String, deltaX: Float, deltaY: Float) {
        val zoom = _editorState.value.zoom.coerceAtLeast(0.4f)
        val scaledDx = deltaX / zoom
        val scaledDy = deltaY / zoom
        _editorState.update { state ->
            val updatedBlocks = state.workflow.blocks.map { b ->
                if (b.id == blockId) {
                    b.copy(
                        x = (b.x + scaledDx).coerceIn(-400f, 2400f),
                        y = (b.y + scaledDy).coerceIn(-200f, 4000f)
                    )
                } else b
            }
            state.copy(workflow = state.workflow.copy(blocks = updatedBlocks))
        }
    }

    fun updateBlock(updatedBlock: FlowBlock) {
        mutateWorkflow { wf ->
            wf.copy(blocks = wf.blocks.map { if (it.id == updatedBlock.id) updatedBlock else it })
        }
    }

    fun copySelectedBlock() {
        val id = _editorState.value.selectedBlockId ?: return
        val block = _editorState.value.workflow.blocks.firstOrNull { it.id == id } ?: return
        _editorState.update { it.copy(copiedBlock = block, statusBanner = "Copied '${block.label}'") }
    }

    fun pasteCopiedBlock() {
        val clip = _editorState.value.copiedBlock ?: return
        val clone = clip.copy(
            id = "b_${UUID.randomUUID().toString().take(6)}",
            label = "${clip.label} (Copy)",
            x = clip.x + 80f,
            y = clip.y + 80f
        )
        mutateWorkflow { wf -> wf.copy(blocks = wf.blocks + clone) }
        _editorState.update { it.copy(selectedBlockId = clone.id, statusBanner = "Pasted '${clone.label}'") }
    }

    fun duplicateSelectedBlock() {
        val id = _editorState.value.selectedBlockId ?: return
        val src = _editorState.value.workflow.blocks.firstOrNull { it.id == id } ?: return
        val clone = src.copy(
            id = "b_${UUID.randomUUID().toString().take(6)}",
            label = "${src.label} (Copy)",
            x = src.x + 60f,
            y = src.y + 120f
        )
        mutateWorkflow { wf -> wf.copy(blocks = wf.blocks + clone) }
        _editorState.update { it.copy(selectedBlockId = clone.id, statusBanner = "Duplicated '${src.label}'") }
    }

    fun reorderSelectedBlock(moveEarlier: Boolean) {
        val id = _editorState.value.selectedBlockId ?: return
        mutateWorkflow { wf ->
            val list = wf.blocks.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@mutateWorkflow wf
            val targetIdx = if (moveEarlier) (idx - 1).coerceAtLeast(0) else (idx + 1).coerceAtMost(list.lastIndex)
            if (idx == targetIdx) return@mutateWorkflow wf
            val a = list[idx]
            val b = list[targetIdx]
            list[idx] = b.copy(y = a.y)
            list[targetIdx] = a.copy(y = b.y)
            wf.copy(blocks = list)
        }
        _editorState.update {
            it.copy(statusBanner = if (moveEarlier) "Moved block earlier" else "Moved block later")
        }
    }

    fun deleteSelectedBlock() {
        val id = _editorState.value.selectedBlockId ?: return
        mutateWorkflow { wf ->
            wf.copy(
                blocks = wf.blocks.filterNot { it.id == id },
                connections = wf.connections.filterNot { it.fromBlockId == id || it.toBlockId == id }
            )
        }
        _editorState.update { it.copy(selectedBlockId = null, statusBanner = "Deleted block") }
    }

    fun zoomBy(factor: Float) {
        _editorState.update { it.copy(zoom = (it.zoom * factor).coerceIn(0.45f, 1.8f)) }
    }

    fun panBy(dx: Float, dy: Float) {
        _editorState.update { it.copy(panX = it.panX + dx, panY = it.panY + dy) }
    }

    fun resetViewport() {
        _editorState.update { it.copy(zoom = 1.0f, panX = 0f, panY = 0f) }
    }

    fun updateEditorMetadata(name: String, description: String, targetPackage: String, targetAppName: String) {
        mutateWorkflow { wf ->
            wf.copy(
                name = name,
                description = description,
                targetPackageName = targetPackage,
                targetAppName = targetAppName
            )
        }
    }

    fun saveEditorWorkflow() {
        val wf = _editorState.value.workflow
        viewModelScope.launch {
            container.workflowRepository.saveWorkflow(wf)
            container.preferencesRepository.updateActiveWorkflow(wf.id)
            _editorState.update { it.copy(statusBanner = "Saved '${wf.name}'") }
        }
    }

    fun runEditorWorkflow(testMode: Boolean) {
        val wf = _editorState.value.workflow
        val validation = container.flowValidator.validate(wf)
        _editorState.update { it.copy(validation = validation) }
        if (!validation.isValid) {
            _editorState.update { it.copy(statusBanner = "Fix validation errors before running") }
            return
        }
        viewModelScope.launch {
            container.workflowRepository.saveWorkflow(wf)
            container.preferencesRepository.updateActiveWorkflow(wf.id)
            container.preferencesRepository.updateTestMode(testMode)
            container.flowEngine.startWorkflow(
                workflow = wf,
                overrideTargetPackage = preferences.value.selectedTargetPackage,
                testMode = testMode
            )
        }
    }

    // Workflow CRUD & Import/Export
    fun toggleWorkflowEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { container.workflowRepository.setEnabled(id, enabled) }
    }

    fun duplicateWorkflow(id: String) {
        viewModelScope.launch { container.workflowRepository.duplicateWorkflow(id) }
    }

    fun deleteWorkflow(id: String) {
        viewModelScope.launch { container.workflowRepository.deleteWorkflow(id) }
    }

    fun restoreExampleWorkflows() {
        viewModelScope.launch {
            ExampleWorkflows.allSeeded().forEach { container.workflowRepository.saveWorkflow(it) }
        }
    }

    suspend fun exportWorkflowJson(id: String): String? = container.workflowRepository.exportWorkflowJson(id)

    fun importWorkflowJson(rawJson: String, onDone: (Result<WorkflowDefinition>) -> Unit) {
        viewModelScope.launch {
            val res = container.workflowRepository.importWorkflowJson(rawJson)
            res.getOrNull()?.let { loadWorkflowIntoEditor(it) }
            onDone(res)
        }
    }

    // Settings, Appearance, Performance, Permissions & Logs
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { container.preferencesRepository.updateThemeMode(mode) }
    fun setAccentTheme(theme: AccentTheme) = viewModelScope.launch { container.preferencesRepository.updateAccentTheme(theme) }
    fun setFontScale(scale: Float) = viewModelScope.launch { container.preferencesRepository.updateFontScale(scale) }
    fun setButtonStyle(style: ButtonCornerStyle) = viewModelScope.launch { container.preferencesRepository.updateButtonStyle(style) }
    fun setPerformanceMode(mode: PerformanceMode) = viewModelScope.launch { container.preferencesRepository.updatePerformanceMode(mode) }
    fun setTestMode(enabled: Boolean) = viewModelScope.launch { container.preferencesRepository.updateTestMode(enabled) }
    fun updateFloatingConfig(transform: (FloatingPanelConfig) -> FloatingPanelConfig) = viewModelScope.launch {
        container.preferencesRepository.updateFloatingConfig(transform)
    }

    fun clearAllLogs() {
        container.telemetryStore.clearLogs()
        viewModelScope.launch { container.workflowRepository.clearLogs() }
    }

    fun openAccessibilitySettings() = container.permissionManager.openAccessibilitySettings()
    fun openOverlaySettings() = container.permissionManager.openOverlaySettings()
    fun openNotificationSettings() = container.permissionManager.openNotificationSettings()
    fun openBatterySettings() = container.permissionManager.openBatteryOptimizationSettings()
}
