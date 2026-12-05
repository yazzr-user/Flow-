package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.sonicflow.service.ScreenCaptureService
import com.example.sonicflow.ui.SonicFlowViewModel
import com.example.sonicflow.ui.screens.AutoClickerScreen
import com.example.sonicflow.ui.screens.FlowBuilderScreen
import com.example.sonicflow.ui.screens.HomeScreen
import com.example.sonicflow.ui.screens.OcrMonitorScreen
import com.example.sonicflow.ui.screens.SettingsScreen
import com.example.sonicflow.ui.screens.SettingsTab
import com.example.sonicflow.ui.screens.WorkflowsScreen
import com.example.ui.theme.SonicFlowTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object FlowBuilderRoute
@Serializable object AutoClickerRoute
@Serializable object OcrMonitorRoute
@Serializable object WorkflowsRoute
@Serializable data class SettingsRoute(val tabName: String = SettingsTab.PERMISSIONS.name)

private data class NavDestItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val route: Any,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    private val viewModel: SonicFlowViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            SonicFlowTheme(
                themeMode = prefs.themeMode,
                accentTheme = prefs.accentTheme,
                fontScale = prefs.fontScale,
                buttonCornerStyle = prefs.buttonCornerStyle
            ) {
                SonicFlowRootScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatus()
        viewModel.refreshInstalledApps()
    }
}

@Composable
private fun SonicFlowRootScreen(viewModel: SonicFlowViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val workflows by viewModel.workflows.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val performance by viewModel.performanceSnapshot.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val clickConfig by viewModel.clickConfig.collectAsStateWithLifecycle()
    val clickMetrics by viewModel.clickMetrics.collectAsStateWithLifecycle()
    val ocrConfig by viewModel.ocrConfig.collectAsStateWithLifecycle()
    val ocrLatest by viewModel.ocrLatest.collectAsStateWithLifecycle()
    val ocrHistory by viewModel.ocrHistory.collectAsStateWithLifecycle()
    val hasProjection by viewModel.hasMediaProjection.collectAsStateWithLifecycle()
    val isOcrMonitoring by viewModel.isOcrMonitoring.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val persistedLogs by viewModel.persistedLogs.collectAsStateWithLifecycle()

    // Official MediaProjection consent launcher
    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenCaptureService.startWithConsent(context, result.resultCode, data)
            Toast.makeText(context, "Screen capture authorized for OCR", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Screen capture consent declined", Toast.LENGTH_SHORT).show()
        }
        viewModel.refreshSystemStatus()
    }

    val requestMediaProjection: () -> Unit = {
        val mpm = context.getSystemService(MediaProjectionManager::class.java)
        if (mpm != null) {
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    // Android 13+ Runtime Notification Permission
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus()
        if (!granted) {
            viewModel.openNotificationSettings()
        }
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.openNotificationSettings()
        }
    }

    // SAF JSON Import
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (raw.isNullOrBlank()) {
            Toast.makeText(context, "Could not read selected file", Toast.LENGTH_SHORT).show()
        } else {
            viewModel.importWorkflowJson(raw) { res ->
                val msg = if (res.isSuccess) "Imported '${res.getOrNull()?.name}'"
                else "Import failed: ${res.exceptionOrNull()?.message}"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // SAF JSON Export
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
            }.onSuccess {
                Toast.makeText(context, "Workflow exported to JSON", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val navItems = remember {
        listOf(
            NavDestItem("Home", Icons.Filled.Home, Icons.Outlined.Home, HomeRoute, "nav_home"),
            NavDestItem("Builder", Icons.Filled.AccountTree, Icons.Outlined.AccountTree, FlowBuilderRoute, "nav_builder"),
            NavDestItem("Gestures", Icons.Filled.TouchApp, Icons.Outlined.TouchApp, AutoClickerRoute, "nav_clicker"),
            NavDestItem("OCR", Icons.Filled.Visibility, Icons.Outlined.Visibility, OcrMonitorRoute, "nav_ocr"),
            NavDestItem("Flows", Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen, WorkflowsRoute, "nav_workflows"),
            NavDestItem("Settings", Icons.Filled.Settings, Icons.Outlined.Settings, SettingsRoute(), "nav_settings")
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    fun navigateSingleTop(route: Any) {
        navController.navigate(route) {
            popUpTo(HomeRoute) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        navItems.forEach { item ->
                            val selected = when (item.route) {
                                is HomeRoute -> currentDestination?.hasRoute<HomeRoute>() == true
                                is FlowBuilderRoute -> currentDestination?.hasRoute<FlowBuilderRoute>() == true
                                is AutoClickerRoute -> currentDestination?.hasRoute<AutoClickerRoute>() == true
                                is OcrMonitorRoute -> currentDestination?.hasRoute<OcrMonitorRoute>() == true
                                is WorkflowsRoute -> currentDestination?.hasRoute<WorkflowsRoute>() == true
                                else -> currentDestination?.hasRoute<SettingsRoute>() == true
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateSingleTop(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        item.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { item ->
                            val selected = when (item.route) {
                                is HomeRoute -> currentDestination?.hasRoute<HomeRoute>() == true
                                is FlowBuilderRoute -> currentDestination?.hasRoute<FlowBuilderRoute>() == true
                                is AutoClickerRoute -> currentDestination?.hasRoute<AutoClickerRoute>() == true
                                is OcrMonitorRoute -> currentDestination?.hasRoute<OcrMonitorRoute>() == true
                                is WorkflowsRoute -> currentDestination?.hasRoute<WorkflowsRoute>() == true
                                else -> currentDestination?.hasRoute<SettingsRoute>() == true
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateSingleTop(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            preferences = prefs,
                            telemetry = telemetry,
                            workflows = workflows,
                            permissions = permissions,
                            performance = performance,
                            installedApps = installedApps,
                            onMasterToggle = viewModel::setMasterToggle,
                            onStart = viewModel::startActiveWorkflow,
                            onPause = viewModel::pauseAutomation,
                            onResume = viewModel::resumeAutomation,
                            onStop = viewModel::stopAutomation,
                            onEmergencyStop = viewModel::emergencyStop,
                            onSelectWorkflow = viewModel::setActiveWorkflow,
                            onSelectTargetApp = viewModel::setTargetApp,
                            onToggleFloatingPanel = viewModel::toggleFloatingPanel,
                            onToggleTestMode = viewModel::setTestMode,
                            onLaunchTargetApp = {
                                val ok = viewModel.launchTargetApp()
                                if (!ok) {
                                    Toast.makeText(context, "Unable to launch selected app", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onNavigateToPermissions = {
                                navController.navigate(SettingsRoute(SettingsTab.PERMISSIONS.name))
                            },
                            onNavigateToDiagnostics = {
                                viewModel.runCrossAppDiagnosticScan()
                                navController.navigate(SettingsRoute(SettingsTab.DIAGNOSTICS.name))
                            },
                            onNavigateToDebug = {
                                navController.navigate(SettingsRoute(SettingsTab.LIVE_DEBUG.name))
                            },
                            onNavigateToFlowBuilder = {
                                navigateSingleTop(FlowBuilderRoute)
                            }
                        )
                    }

                    composable<FlowBuilderRoute> {
                        FlowBuilderScreen(
                            editorState = editorState,
                            onSelectBlock = viewModel::selectBlock,
                            onMoveBlock = viewModel::moveBlock,
                            onAddBlock = viewModel::addBlockToCanvas,
                            onUpdateBlock = viewModel::updateBlock,
                            onBeginConnection = viewModel::beginConnection,
                            onCancelConnection = viewModel::cancelConnection,
                            onRemoveConnection = viewModel::removeConnection,
                            onCopyBlock = viewModel::copySelectedBlock,
                            onPasteBlock = viewModel::pasteCopiedBlock,
                            onDuplicateBlock = viewModel::duplicateSelectedBlock,
                            onReorderBlock = viewModel::reorderSelectedBlock,
                            onDeleteBlock = viewModel::deleteSelectedBlock,
                            onUndo = viewModel::undoEditor,
                            onRedo = viewModel::redoEditor,
                            onZoomBy = viewModel::zoomBy,
                            onPanBy = viewModel::panBy,
                            onResetViewport = viewModel::resetViewport,
                            onSaveWorkflow = viewModel::saveEditorWorkflow,
                            onRunWorkflow = viewModel::runEditorWorkflow,
                            onUpdateMetadata = viewModel::updateEditorMetadata
                        )
                    }

                    composable<AutoClickerRoute> {
                        AutoClickerScreen(
                            config = clickConfig,
                            metrics = clickMetrics,
                            hardwarePressureCapability = viewModel.hardwarePressureCapability,
                            testMode = prefs.testModeEnabled,
                            onUpdateConfig = viewModel::updateClickConfig,
                            onAddPoint = viewModel::addClickPoint,
                            onUpdatePoint = viewModel::updateClickPoint,
                            onRemovePoint = viewModel::removeClickPoint,
                            onStart = viewModel::startClickEngine,
                            onPause = viewModel::pauseClickEngine,
                            onResume = viewModel::resumeClickEngine,
                            onStop = viewModel::stopClickEngine,
                            onEmergencyStop = viewModel::emergencyStop,
                            onOneShotTap = viewModel::runOneShotTestTap,
                            onOneShotGesture = viewModel::runOneShotTestGesture
                        )
                    }

                    composable<OcrMonitorRoute> {
                        OcrMonitorScreen(
                            config = ocrConfig,
                            latestResult = ocrLatest,
                            history = ocrHistory,
                            telemetry = telemetry,
                            hasProjection = hasProjection,
                            isMonitoring = isOcrMonitoring,
                            onRequestScreenCapture = requestMediaProjection,
                            onStopScreenCapture = { ScreenCaptureService.stop(context) },
                            onStartMonitoring = viewModel::startOcrMonitoring,
                            onStopMonitoring = viewModel::stopOcrMonitoring,
                            onUpdateConfig = viewModel::updateOcrConfig,
                            onRunSampleOcrTest = viewModel::runSampleOfferOcrTest,
                            onClearHistory = viewModel::clearOcrHistory
                        )
                    }

                    composable<WorkflowsRoute> {
                        WorkflowsScreen(
                            workflows = workflows,
                            activeWorkflowId = prefs.activeWorkflowId,
                            onCreateNew = {
                                viewModel.createNewBlankWorkflow()
                                navigateSingleTop(FlowBuilderRoute)
                            },
                            onEditWorkflow = { wf ->
                                viewModel.loadWorkflowIntoEditor(wf)
                                navigateSingleTop(FlowBuilderRoute)
                            },
                            onSelectAsActive = viewModel::setActiveWorkflow,
                            onToggleEnabled = viewModel::toggleWorkflowEnabled,
                            onDuplicate = viewModel::duplicateWorkflow,
                            onDelete = viewModel::deleteWorkflow,
                            onExportJson = { wf ->
                                scope.launch {
                                    val json = viewModel.exportWorkflowJson(wf.id)
                                    if (json != null) {
                                        pendingExportJson = json
                                        val safeName = wf.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                        exportLauncher.launch("$safeName.json")
                                    }
                                }
                            },
                            onImportJson = {
                                importLauncher.launch(arrayOf("application/json", "text/plain"))
                            },
                            onRestoreExamples = viewModel::restoreExampleWorkflows
                        )
                    }

                    composable<SettingsRoute> { backEntry ->
                        val route = backEntry.toRoute<SettingsRoute>()
                        val initialTab = runCatching { SettingsTab.valueOf(route.tabName) }
                            .getOrDefault(SettingsTab.PERMISSIONS)
                        SettingsScreen(
                            initialTab = initialTab,
                            preferences = prefs,
                            permissions = permissions,
                            telemetry = telemetry,
                            performance = performance,
                            persistedLogs = persistedLogs,
                            onOpenAccessibility = viewModel::openAccessibilitySettings,
                            onOpenOverlay = viewModel::openOverlaySettings,
                            onRequestMediaProjection = requestMediaProjection,
                            onRequestNotifications = requestNotifications,
                            onOpenBatterySettings = viewModel::openBatterySettings,
                            onRefreshPermissions = viewModel::refreshSystemStatus,
                            onScanCrossApp = viewModel::runCrossAppDiagnosticScan,
                            onLaunchTargetApp = {
                                val ok = viewModel.launchTargetApp()
                                if (!ok) {
                                    Toast.makeText(context, "Select an installed target app first", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onSetPerformanceMode = viewModel::setPerformanceMode,
                            onSetTestMode = viewModel::setTestMode,
                            onClearLogs = viewModel::clearAllLogs,
                            onSetThemeMode = viewModel::setThemeMode,
                            onSetAccentTheme = viewModel::setAccentTheme,
                            onSetFontScale = viewModel::setFontScale,
                            onSetButtonStyle = viewModel::setButtonStyle,
                            onToggleFloatingPanel = viewModel::toggleFloatingPanel,
                            onUpdateFloatingConfig = viewModel::updateFloatingConfig
                        )
                    }
                }
            }
        }
    }
}
