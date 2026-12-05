package com.example.sonicflow

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.sonicflow.data.db.SonicDatabase
import com.example.sonicflow.data.preferences.PreferencesRepository
import com.example.sonicflow.data.repository.WorkflowRepository
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.LiveAccessibilityGateway
import com.example.sonicflow.engine.click.ClickGestureEngine
import com.example.sonicflow.engine.click.CrossAppActionDispatcher
import com.example.sonicflow.engine.click.HardwareTouchCapabilityInspector
import com.example.sonicflow.engine.condition.ConditionEvaluationEngine
import com.example.sonicflow.engine.debug.AutomationRunStatus
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.flow.FlowEngine
import com.example.sonicflow.engine.flow.FlowValidator
import com.example.sonicflow.engine.monitor.ScreenMonitoringEngine
import com.example.sonicflow.engine.ocr.OcrEngine
import com.example.sonicflow.engine.performance.PerformanceManager
import com.example.sonicflow.permissions.PermissionManager
import com.example.sonicflow.service.AutomationForegroundService
import com.example.sonicflow.service.FloatingControlService
import com.example.sonicflow.service.ScreenCaptureService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SonicFlowContainer(private val appContext: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: SonicDatabase = SonicDatabase.getInstance(appContext)
    val workflowRepository: WorkflowRepository = WorkflowRepository(
        workflowDao = database.workflowDao(),
        executionLogDao = database.executionLogDao()
    )
    val preferencesRepository: PreferencesRepository = PreferencesRepository(appContext)
    val telemetryStore: DebugTelemetryStore = DebugTelemetryStore()
    val performanceManager: PerformanceManager = PerformanceManager(appContext)
    val accessibilityGateway: AccessibilityGateway = LiveAccessibilityGateway()
    val ocrEngine: OcrEngine = OcrEngine(telemetryStore)
    val screenMonitoringEngine: ScreenMonitoringEngine = ScreenMonitoringEngine(
        context = appContext,
        accessibilityGateway = accessibilityGateway,
        ocrEngine = ocrEngine,
        performanceManager = performanceManager,
        telemetryStore = telemetryStore
    )
    val clickEngine: ClickGestureEngine = ClickGestureEngine(
        accessibilityGateway = accessibilityGateway,
        telemetryStore = telemetryStore
    )
    val actionDispatcher: CrossAppActionDispatcher = CrossAppActionDispatcher(
        accessibilityGateway = accessibilityGateway,
        screenSource = screenMonitoringEngine,
        telemetryStore = telemetryStore
    )
    val conditionEngine: ConditionEvaluationEngine = ConditionEvaluationEngine()
    val flowValidator: FlowValidator = FlowValidator()
    val permissionManager: PermissionManager = PermissionManager(
        context = appContext,
        screenMonitoringEngine = screenMonitoringEngine
    )
    val hardwarePressureCapability = HardwareTouchCapabilityInspector.inspect()

    val flowEngine: FlowEngine = FlowEngine(
        accessibilityGateway = accessibilityGateway,
        screenMonitoringEngine = screenMonitoringEngine,
        conditionEngine = conditionEngine,
        actionDispatcher = actionDispatcher,
        workflowRepository = workflowRepository,
        telemetryStore = telemetryStore,
        batteryPercentProvider = { readBatteryPercent() },
        onShowNotification = { title, message -> postAlertNotification(title, message) }
    )

    @Volatile
    var currentTargetPackage: String = ""
        private set

    init {
        telemetryStore.update {
            it.copy(
                crossAppDiagnostics = it.crossAppDiagnostics.copy(
                    hardwarePressureSupported = hardwarePressureCapability.pressureAxisExposed,
                    pressureAxisSummary = hardwarePressureCapability.pressureRangeSummary
                )
            )
        }
        appScope.launch {
            workflowRepository.ensureSeeded()
            preferencesRepository.preferences.collect { prefs ->
                currentTargetPackage = prefs.selectedTargetPackage
                performanceManager.setMode(prefs.performanceMode)
                telemetryStore.update {
                    it.copy(
                        masterEnabled = prefs.masterAutomationEnabled,
                        selectedTargetApp = prefs.selectedTargetAppName,
                        testModeEnabled = prefs.testModeEnabled,
                        accessibilityConnected = permissionManager.isAccessibilityEnabled()
                    )
                }
            }
        }
    }

    fun setMasterToggle(enabled: Boolean) {
        appScope.launch {
            preferencesRepository.updateMasterEnabled(enabled)
            if (!enabled) {
                stopAllAutomation(isEmergency = false)
            } else {
                startActiveWorkflow()
            }
        }
    }

    fun startActiveWorkflow() {
        appScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val wf = workflowRepository.getWorkflow(prefs.activeWorkflowId)
                ?: workflowRepository.getAllWorkflowsOnce().firstOrNull { it.enabled }
                ?: workflowRepository.getAllWorkflowsOnce().firstOrNull()

            if (wf == null) {
                telemetryStore.log("WARN", "Master", "No workflow available to run")
                return@launch
            }
            if (!wf.enabled && !prefs.testModeEnabled) {
                telemetryStore.log("WARN", "Master", "Selected workflow '${wf.name}' is disabled")
            }
            AutomationForegroundService.startWorkflow(
                context = appContext,
                workflowId = wf.id,
                testMode = prefs.testModeEnabled
            )
        }
    }

    fun launchTargetApp(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(launchIntent)
            telemetryStore.log("INFO", "CrossApp", "Launched target app '$packageName'")
            true
        }.getOrDefault(false)
    }

    fun runLiveCrossAppDiagnosticScan() {
        appScope.launch(Dispatchers.Default) {
            val snapshot = screenMonitoringEngine.captureHybridSnapshot(
                forceOcrRefresh = screenMonitoringEngine.hasProjection.value,
                targetPackageHint = currentTargetPackage
            )
            telemetryStore.log(
                "INFO",
                "Diagnostics",
                "Cross-app scan: pkg='${snapshot.activePackageName}', external=${snapshot.externalWindowFound}, nodes=${snapshot.uiNodes.size}, ocr=${snapshot.ocrItems.size}"
            )
        }
    }

    fun pauseAll() {
        flowEngine.pause()
        clickEngine.pause()
    }

    fun resumeAll() {
        flowEngine.resume()
        clickEngine.resume()
    }

    fun stopAllAutomation(isEmergency: Boolean) {
        flowEngine.stop(isEmergency = isEmergency)
        clickEngine.stop()
        if (isEmergency) {
            clickEngine.emergencyStop()
        }
        screenMonitoringEngine.stopContinuousOcrMonitoring()
        if (isEmergency) {
            ScreenCaptureService.stop(appContext)
        }
        appScope.launch {
            preferencesRepository.updateMasterEnabled(false)
        }
        telemetryStore.update {
            it.copy(
                masterEnabled = false,
                automationStatus = if (isEmergency) AutomationRunStatus.EMERGENCY_STOPPED else AutomationRunStatus.STOPPED
            )
        }
    }

    fun toggleFloatingPanel(show: Boolean) {
        appScope.launch {
            preferencesRepository.updateFloatingConfig { it.copy(enabled = show) }
        }
        if (show) {
            FloatingControlService.show(appContext)
        } else {
            FloatingControlService.hide(appContext)
        }
    }

    private fun readBatteryPercent(): Int? {
        return try {
            val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            pct.takeIf { it in 0..100 }
        } catch (_: Throwable) {
            null
        }
    }

    private fun postAlertNotification(title: String, message: String) {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(appContext, AutomationForegroundService.ALERT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % 10000).toInt() + 5000, notif)
    }
}

class SonicFlowApp : Application() {
    lateinit var container: SonicFlowContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = SonicFlowContainer(this)
    }

    companion object {
        fun container(context: Context): SonicFlowContainer {
            return (context.applicationContext as SonicFlowApp).container
        }

        fun containerOrNull(context: Context): SonicFlowContainer? {
            return (context.applicationContext as? SonicFlowApp)?.container
        }
    }
}
