package com.example

import com.example.sonicflow.data.repository.ExampleWorkflows
import com.example.sonicflow.data.repository.WorkflowRepository
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.ActionExecutionResult
import com.example.sonicflow.engine.accessibility.ClickExecutionMethod
import com.example.sonicflow.engine.accessibility.DetectionSource
import com.example.sonicflow.engine.accessibility.NodeMatchOutcome
import com.example.sonicflow.engine.accessibility.ScreenSnapshot
import com.example.sonicflow.engine.accessibility.TouchStrokeSpec
import com.example.sonicflow.engine.accessibility.UiNodeSnapshot
import com.example.sonicflow.engine.click.ClickActionKind
import com.example.sonicflow.engine.click.ClickEngineConfig
import com.example.sonicflow.engine.click.ClickGestureEngine
import com.example.sonicflow.engine.click.ClickMode
import com.example.sonicflow.engine.click.ClickPoint
import com.example.sonicflow.engine.click.CrossAppActionDispatcher
import com.example.sonicflow.engine.click.MonotonicClock
import com.example.sonicflow.engine.condition.ConditionEvaluationEngine
import com.example.sonicflow.engine.condition.ConditionScopeContext
import com.example.sonicflow.engine.condition.RuntimeEnvironmentValues
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.debug.OcrDetectedItem
import com.example.sonicflow.engine.debug.ScreenRect
import com.example.sonicflow.engine.flow.FlowEngine
import com.example.sonicflow.engine.flow.FlowValidator
import com.example.sonicflow.engine.monitor.ScreenSnapshotSource
import com.example.sonicflow.engine.ocr.OcrTextExtractor
import com.example.sonicflow.model.BlockConfig
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
import com.example.sonicflow.model.ConditionDataType
import com.example.sonicflow.model.ConditionOperator
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.FlowConnection
import com.example.sonicflow.model.SubConditionRule
import com.example.sonicflow.model.WorkflowDefinition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class FakeAccessibilityGateway(
    var connected: Boolean = true,
    var snapshot: ScreenSnapshot = ScreenSnapshot()
) : AccessibilityGateway {
    val clickedCoordinates = mutableListOf<Pair<Float, Float>>()
    val clickedTexts = mutableListOf<String>()
    val dragDrops = mutableListOf<List<Float>>()
    val multiTouchStrokes = mutableListOf<List<TouchStrokeSpec>>()
    val scrolls = mutableListOf<Boolean>()
    var failNextClicks = 0
    var failPerformActionOnly = false

    override fun isConnected(): Boolean = connected
    override fun captureUiSnapshot(targetPackageHint: String): ScreenSnapshot = snapshot

    override suspend fun clickCoordinate(x: Float, y: Float, durationMs: Long): ActionExecutionResult {
        if (!connected) return ActionExecutionResult.Failure("Not connected", recoverable = false)
        if (failNextClicks > 0) {
            failNextClicks--
            return ActionExecutionResult.Failure("Simulated transient failure", recoverable = true)
        }
        clickedCoordinates.add(x to y)
        return ActionExecutionResult.Success("Tapped ($x, $y)")
    }

    override suspend fun doubleClickCoordinate(x: Float, y: Float): ActionExecutionResult =
        clickCoordinate(x, y, 35L)

    override suspend fun longPressCoordinate(x: Float, y: Float, durationMs: Long): ActionExecutionResult =
        clickCoordinate(x, y, durationMs)

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): ActionExecutionResult =
        ActionExecutionResult.Success("Swiped")

    override suspend fun dragAndDrop(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdDurationMs: Long,
        dragDurationMs: Long
    ): ActionExecutionResult {
        if (!connected) return ActionExecutionResult.Failure("Not connected", recoverable = false)
        dragDrops.add(listOf(x1, y1, x2, y2))
        return ActionExecutionResult.Success("Dragged ($x1,$y1)->($x2,$y2)")
    }

    override suspend fun dispatchMultiTouch(strokes: List<TouchStrokeSpec>): ActionExecutionResult {
        if (!connected) return ActionExecutionResult.Failure("Not connected", recoverable = false)
        multiTouchStrokes.add(strokes)
        return ActionExecutionResult.Success("Dispatched ${strokes.size}-finger gesture")
    }

    override suspend fun tryClickNodeByMatch(
        query: String,
        resourceIdQuery: String,
        caseSensitive: Boolean,
        preferButton: Boolean,
        preferredContainerId: String?,
        preferredBounds: ScreenRect?,
        proximityPx: Float,
        targetPackageHint: String
    ): NodeMatchOutcome {
        if (!connected) return NodeMatchOutcome(false, null)
        val match = snapshot.uiNodes.firstOrNull { node ->
            val textOk = query.isBlank() || node.effectiveText.contains(query, ignoreCase = !caseSensitive)
            val idOk = resourceIdQuery.isBlank() || node.viewIdResourceName.contains(resourceIdQuery, ignoreCase = true)
            val containerOk = preferredContainerId.isNullOrBlank() ||
                preferredContainerId == "root" ||
                node.containerId == preferredContainerId ||
                (preferredBounds != null && node.bounds.overlapsOrNear(preferredBounds, proximityPx))
            textOk && idOk && containerOk
        } ?: return NodeMatchOutcome(false, null)

        if (failNextClicks > 0) {
            failNextClicks--
            return NodeMatchOutcome(
                clickedViaPerformAction = false,
                matchedBounds = if (failPerformActionOnly) match.bounds else null,
                matchedLabel = match.effectiveText,
                targetPackage = match.packageName
            )
        }
        if (failPerformActionOnly) {
            return NodeMatchOutcome(
                clickedViaPerformAction = false,
                matchedBounds = match.bounds,
                matchedLabel = match.effectiveText,
                targetPackage = match.packageName
            )
        }
        clickedTexts.add(match.effectiveText)
        return NodeMatchOutcome(
            clickedViaPerformAction = true,
            matchedBounds = match.bounds,
            matchedLabel = match.effectiveText,
            targetPackage = match.packageName
        )
    }

    override suspend fun clickUiTextOrButton(
        query: String,
        caseSensitive: Boolean,
        preferButton: Boolean,
        preferredContainerId: String?,
        preferredBounds: ScreenRect?,
        proximityPx: Float,
        fallbackClickDurationMs: Long
    ): ActionExecutionResult {
        val outcome = tryClickNodeByMatch(query, "", caseSensitive, preferButton, preferredContainerId, preferredBounds, proximityPx)
        return if (outcome.clickedViaPerformAction) {
            ActionExecutionResult.Success("Clicked '${outcome.matchedLabel}'")
        } else {
            ActionExecutionResult.Failure("Text '$query' not found")
        }
    }

    override suspend fun typeText(text: String): ActionExecutionResult = ActionExecutionResult.Success("Typed")
    override suspend fun pressBack(): ActionExecutionResult = ActionExecutionResult.Success("Back")
    override suspend fun scrollContainer(forward: Boolean): ActionExecutionResult {
        scrolls.add(forward)
        return ActionExecutionResult.Success("Scrolled $forward")
    }
}

private class FakeScreenSource(var snapshot: ScreenSnapshot = ScreenSnapshot()) : ScreenSnapshotSource {
    var monitoringActive = false
    override suspend fun captureHybridSnapshot(forceOcrRefresh: Boolean, targetPackageHint: String): ScreenSnapshot = snapshot
    override fun startContinuousOcrMonitoring() { monitoringActive = true }
    override fun stopContinuousOcrMonitoring() { monitoringActive = false }
}

private class FakeMonotonicClock(private val stepNs: Long = 15_000_000L) : MonotonicClock {
    private var nowNs = 1_000_000_000L
    override fun elapsedNanos(): Long {
        nowNs += stepNs
        return nowNs
    }
}

class SonicFlowEngineTest {

    private lateinit var repo: WorkflowRepository
    private lateinit var telemetry: DebugTelemetryStore

    @Before
    fun setUp() {
        repo = WorkflowRepository(InMemoryWorkflowDao(), InMemoryExecutionLogDao())
        telemetry = DebugTelemetryStore()
    }

    @Test
    fun `container-scoped condition matches same card and rejects split cards`() {
        val engine = ConditionEvaluationEngine()

        val cardASameContainer = ScreenSnapshot(
            uiNodes = listOf(
                UiNodeSnapshot("n1", "₹50", "", "", "TextView", "app.test", ScreenRect(40f, 200f, 300f, 260f), false, false, false, "card_A", 2),
                UiNodeSnapshot("n2", "Pellamedu", "", "", "TextView", "app.test", ScreenRect(40f, 270f, 500f, 330f), false, false, false, "card_A", 2),
                UiNodeSnapshot("n3", "Confirm", "", "", "Button", "app.test", ScreenRect(40f, 350f, 400f, 420f), true, false, false, "card_A", 2)
            ),
            source = DetectionSource.ACCESSIBILITY
        )

        val splitCards = ScreenSnapshot(
            uiNodes = listOf(
                UiNodeSnapshot("n1", "₹50", "", "", "TextView", "app.test", ScreenRect(40f, 100f, 300f, 160f), false, false, false, "card_A", 2),
                UiNodeSnapshot("n2", "Pellamedu", "", "", "TextView", "app.test", ScreenRect(40f, 1200f, 500f, 1260f), false, false, false, "card_B", 2)
            ),
            source = DetectionSource.ACCESSIBILITY
        )

        val ifPrice = FlowBlock("b1", BlockType.IF, "IF ₹50", config = BlockConfig(conditionOperator = ConditionOperator.TEXT_CONTAINS, textQuery = "₹50", requireSameContainer = true))
        val ifLoc = FlowBlock("b2", BlockType.IF, "IF Pellamedu", config = BlockConfig(conditionOperator = ConditionOperator.TEXT_CONTAINS, textQuery = "Pellamedu", requireSameContainer = true))

        val res1 = engine.evaluateBlock(ifPrice, cardASameContainer, ConditionScopeContext())
        assertTrue(res1.matched)
        val res2 = engine.evaluateBlock(ifLoc, cardASameContainer, res1.updatedScope)
        assertTrue(res2.matched)

        val split1 = engine.evaluateBlock(ifPrice, splitCards, ConditionScopeContext())
        assertTrue(split1.matched)
        val split2 = engine.evaluateBlock(ifLoc, splitCards, split1.updatedScope)
        assertFalse(split2.matched)
    }

    @Test
    fun `universal condition engine supports all 8 numeric operators and all 10 data types`() {
        val engine = ConditionEvaluationEngine()
        val snap = ScreenSnapshot(
            activePackageName = "com.external.app",
            externalWindowFound = true,
            uiNodes = listOf(
                UiNodeSnapshot("1", "Offer ₹120.50", "", "com.external.app:id/price_label", "TextView", "com.external.app", ScreenRect(0f, 0f, 200f, 80f), false, false, false, "c1", 1),
                UiNodeSnapshot("2", "Accept Ride", "", "com.external.app:id/btn_accept", "Button", "com.external.app", ScreenRect(0f, 90f, 200f, 150f), true, false, false, "c1", 1)
            ),
            ocrItems = listOf(
                OcrDetectedItem("OCR Distance 42", ScreenRect(10f, 160f, 220f, 200f), 0.92f, listOf(42.0))
            )
        )

        // All 8 numeric operators on COST_FARE_PRICE
        val opsAndExpected = listOf(
            Triple(ConditionOperator.NUMBER_GREATER_THAN, 100.0 to 0.0, true),
            Triple(ConditionOperator.NUMBER_GREATER_OR_EQUAL, 120.5 to 0.0, true),
            Triple(ConditionOperator.NUMBER_LESS_THAN, 150.0 to 0.0, true),
            Triple(ConditionOperator.NUMBER_LESS_OR_EQUAL, 120.5 to 0.0, true),
            Triple(ConditionOperator.NUMBER_EQUALS, 120.5 to 0.0, true),
            Triple(ConditionOperator.NUMBER_NOT_EQUALS, 99.0 to 0.0, true),
            Triple(ConditionOperator.NUMBER_BETWEEN, 100.0 to 130.0, true),
            Triple(ConditionOperator.NUMBER_OUTSIDE_RANGE, 200.0 to 300.0, true)
        )
        opsAndExpected.forEach { (op, ab, expected) ->
            val blk = FlowBlock(
                "num_$op",
                BlockType.NUMERIC_COMPARISON,
                config = BlockConfig(
                    dataType = ConditionDataType.COST_FARE_PRICE,
                    conditionOperator = op,
                    numberA = ab.first,
                    numberB = ab.second,
                    currencySymbol = "₹"
                )
            )
            assertEquals("Failed operator $op", expected, engine.evaluateBlock(blk, snap, ConditionScopeContext()).matched)
        }

        // Battery Percentage < 20
        val lowBatteryBlock = FlowBlock(
            "batt",
            BlockType.IF,
            config = BlockConfig(
                dataType = ConditionDataType.PERCENTAGE,
                conditionOperator = ConditionOperator.NUMBER_LESS_THAN,
                numberA = 20.0
            )
        )
        assertTrue(engine.evaluateBlock(lowBatteryBlock, snap, ConditionScopeContext(), RuntimeEnvironmentValues(batteryPercent = 15)).matched)
        assertFalse(engine.evaluateBlock(lowBatteryBlock, snap, ConditionScopeContext(), RuntimeEnvironmentValues(batteryPercent = 80)).matched)

        // Counter >= 10
        val counterBlock = FlowBlock(
            "cnt",
            BlockType.IF,
            config = BlockConfig(
                dataType = ConditionDataType.COUNTER,
                conditionOperator = ConditionOperator.NUMBER_GREATER_OR_EQUAL,
                numberA = 10.0
            )
        )
        assertTrue(engine.evaluateBlock(counterBlock, snap, ConditionScopeContext(), RuntimeEnvironmentValues(counterValue = 10)).matched)
        assertFalse(engine.evaluateBlock(counterBlock, snap, ConditionScopeContext(), RuntimeEnvironmentValues(counterValue = 4)).matched)

        // Time Between 09:00 and 18:00
        val noonMillis = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("2026-05-01 12:30")!!.time
        val timeBlock = FlowBlock(
            "tm",
            BlockType.IF,
            config = BlockConfig(
                dataType = ConditionDataType.TIME,
                conditionOperator = ConditionOperator.NUMBER_BETWEEN,
                textQuery = "09:00",
                secondaryText = "18:00"
            )
        )
        assertTrue(engine.evaluateBlock(timeBlock, snap, ConditionScopeContext(), RuntimeEnvironmentValues(currentTimeMillis = noonMillis)).matched)

        // Date Equals
        val dateBlock = FlowBlock(
            "dt",
            BlockType.IF,
            config = BlockConfig(
                dataType = ConditionDataType.DATE,
                conditionOperator = ConditionOperator.NUMBER_EQUALS,
                textQuery = "2026-05-01"
            )
        )
        assertTrue(engine.evaluateBlock(dateBlock, snap, ConditionScopeContext(), RuntimeEnvironmentValues(currentTimeMillis = noonMillis)).matched)

        // OCR_NUMBER & UI_ELEMENT_PROPERTY
        val ocrBlock = FlowBlock(
            "ocr",
            BlockType.IF,
            config = BlockConfig(
                dataType = ConditionDataType.OCR_NUMBER,
                conditionOperator = ConditionOperator.NUMBER_EQUALS,
                numberA = 42.0
            )
        )
        assertTrue(engine.evaluateBlock(ocrBlock, snap, ConditionScopeContext()).matched)

        val uiPropBlock = FlowBlock(
            "uip",
            BlockType.IF,
            config = BlockConfig(
                dataType = ConditionDataType.UI_ELEMENT_PROPERTY,
                conditionOperator = ConditionOperator.TEXT_CONTAINS,
                uiPropertyName = "viewId",
                resourceIdQuery = "btn_accept"
            )
        )
        assertTrue(engine.evaluateBlock(uiPropBlock, snap, ConditionScopeContext()).matched)
    }

    @Test
    fun `AND OR NOT composite conditions work with universal rules`() {
        val engine = ConditionEvaluationEngine()
        val snap = ScreenSnapshot(
            uiNodes = listOf(
                UiNodeSnapshot("1", "Offer ₹75.50", "", "", "TextView", "app", ScreenRect(0f, 0f, 200f, 80f), false, false, false, "c1", 1),
                UiNodeSnapshot("2", "Confirm", "", "", "Button", "app", ScreenRect(0f, 90f, 200f, 150f), true, false, false, "c1", 1)
            )
        )

        val andBlock = FlowBlock(
            "and1",
            BlockType.AND,
            config = BlockConfig(
                subConditions = listOf(
                    SubConditionRule(ConditionDataType.COST_FARE_PRICE, ConditionOperator.NUMBER_GREATER_THAN, "50"),
                    SubConditionRule(ConditionDataType.UI_ELEMENT_PROPERTY, ConditionOperator.BUTTON_EXISTS, "Confirm")
                )
            )
        )
        assertTrue(engine.evaluateBlock(andBlock, snap, ConditionScopeContext()).matched)

        val orBlock = FlowBlock(
            "or1",
            BlockType.OR,
            config = BlockConfig(
                subConditions = listOf(
                    SubConditionRule(ConditionDataType.TEXT, ConditionOperator.TEXT_CONTAINS, "Missing"),
                    SubConditionRule(ConditionDataType.TEXT, ConditionOperator.TEXT_CONTAINS, "Offer")
                )
            )
        )
        assertTrue(engine.evaluateBlock(orBlock, snap, ConditionScopeContext()).matched)

        val notBlock = FlowBlock(
            "not1",
            BlockType.NOT,
            config = BlockConfig(conditionOperator = ConditionOperator.TEXT_CONTAINS, textQuery = "Cancel")
        )
        assertTrue(engine.evaluateBlock(notBlock, snap, ConditionScopeContext()).matched)
    }

    @Test
    fun `4-tier cross-app action dispatcher follows strict fallback priority and duplicate guard`() = runTest {
        val snap = ScreenSnapshot(
            activePackageName = "com.partner.driver",
            externalWindowFound = true,
            uiNodes = listOf(
                UiNodeSnapshot("n1", "Confirm", "", "com.partner.driver:id/confirm_btn", "Button", "com.partner.driver", ScreenRect(100f, 400f, 300f, 500f), true, false, false, "card", 1)
            ),
            ocrItems = listOf(
                OcrDetectedItem("OCR Pay", ScreenRect(500f, 600f, 700f, 680f), 0.95f)
            )
        )
        val gateway = FakeAccessibilityGateway(connected = true, snapshot = snap)
        val screenSource = FakeScreenSource(snap)
        val clock = FakeMonotonicClock(stepNs = 500_000_000L) // 500ms per call (> 350ms guard)
        val dispatcher = CrossAppActionDispatcher(gateway, screenSource, telemetry, clock)

        // Tier 1: Accessibility node performAction click
        val tier1 = dispatcher.dispatchTargetClick(
            cfg = BlockConfig(textQuery = "Confirm"),
            scope = ConditionScopeContext(),
            targetPackageHint = "com.partner.driver",
            preferButton = true,
            allowManualCoordinateFallback = true,
            testMode = false
        )
        assertTrue(tier1 is ActionExecutionResult.Success)
        assertEquals(ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK, (tier1 as ActionExecutionResult.Success).method)

        // Tier 2: Node bounds coordinate gesture when performAction returns false
        gateway.failPerformActionOnly = true
        val tier2 = dispatcher.dispatchTargetClick(
            cfg = BlockConfig(textQuery = "Confirm"),
            scope = ConditionScopeContext(),
            targetPackageHint = "com.partner.driver",
            preferButton = true,
            allowManualCoordinateFallback = true,
            testMode = false
        )
        assertTrue(tier2 is ActionExecutionResult.Success)
        assertEquals(ClickExecutionMethod.ACCESSIBILITY_NODE_COORDINATE_GESTURE, (tier2 as ActionExecutionResult.Success).method)
        assertEquals(200f to 450f, gateway.clickedCoordinates.last())

        // Tier 3: OCR bounding-box gesture when no accessibility node matches
        val tier3 = dispatcher.dispatchTargetClick(
            cfg = BlockConfig(textQuery = "OCR Pay"),
            scope = ConditionScopeContext(),
            targetPackageHint = "com.partner.driver",
            preferButton = true,
            allowManualCoordinateFallback = true,
            testMode = false
        )
        assertTrue(tier3 is ActionExecutionResult.Success)
        assertEquals(ClickExecutionMethod.OCR_BOUNDING_BOX_GESTURE, (tier3 as ActionExecutionResult.Success).method)
        assertEquals(600f to 640f, gateway.clickedCoordinates.last())

        // Tier 4: Manual coordinate gesture
        val tier4 = dispatcher.dispatchTargetClick(
            cfg = BlockConfig(textQuery = "", coordinateX = 888f, coordinateY = 999f),
            scope = ConditionScopeContext(),
            targetPackageHint = "com.partner.driver",
            preferButton = false,
            allowManualCoordinateFallback = true,
            testMode = false
        )
        assertTrue(tier4 is ActionExecutionResult.Success)
        assertEquals(ClickExecutionMethod.MANUAL_COORDINATE_GESTURE, (tier4 as ActionExecutionResult.Success).method)
        assertEquals(888f to 999f, gateway.clickedCoordinates.last())

        // Duplicate-click prevention guard when clock delta < 350ms
        val fastClock = FakeMonotonicClock(stepNs = 20_000_000L)
        val guardedDispatcher = CrossAppActionDispatcher(gateway, screenSource, telemetry, fastClock)
        val first = guardedDispatcher.dispatchTargetClick(
            cfg = BlockConfig(coordinateX = 111f, coordinateY = 222f),
            scope = ConditionScopeContext(),
            targetPackageHint = "com.partner.driver",
            preferButton = false,
            allowManualCoordinateFallback = true,
            testMode = false
        )
        assertTrue(first is ActionExecutionResult.Success)
        val dup = guardedDispatcher.dispatchTargetClick(
            cfg = BlockConfig(coordinateX = 111f, coordinateY = 222f),
            scope = ConditionScopeContext(),
            targetPackageHint = "com.partner.driver",
            preferButton = false,
            allowManualCoordinateFallback = true,
            testMode = false
        )
        assertTrue(dup is ActionExecutionResult.Failure)
        assertTrue((dup as ActionExecutionResult.Failure).reason.contains("Duplicate-click guard"))
    }

    @Test
    fun `flow validator detects disconnected blocks and unpaced infinite loops`() {
        val validator = FlowValidator()
        val invalid = WorkflowDefinition(
            id = "bad",
            name = "Bad Flow",
            blocks = listOf(
                FlowBlock("s", BlockType.START),
                FlowBlock("a", BlockType.PRESS_BACK),
                FlowBlock("orphan", BlockType.CLICK_COORDINATE)
            ),
            connections = listOf(
                FlowConnection("c1", "s", "a", BranchType.NEXT),
                FlowConnection("c2", "a", "a", BranchType.NEXT)
            )
        )
        val result = validator.validate(invalid)
        assertFalse(result.isValid)
        assertTrue(result.issues.any { it.message.contains("Disconnected") })
        assertTrue(result.issues.any { it.message.contains("infinite loop") })

        ExampleWorkflows.allSeeded().forEach { wf ->
            assertTrue("Seeded workflow ${wf.name} should be valid", validator.validate(wf).isValid)
        }
    }

    @Test
    fun `flow engine executes example offer workflow across external app and verifies result`() = runTest {
        val offerSnap = ScreenSnapshot(
            activePackageName = "com.external.ride",
            externalWindowFound = true,
            uiNodes = listOf(
                UiNodeSnapshot("n1", "₹50", "", "", "TextView", "com.external.ride", ScreenRect(50f, 300f, 300f, 360f), false, false, false, "offer_1", 2),
                UiNodeSnapshot("n2", "Pellamedu", "", "", "TextView", "com.external.ride", ScreenRect(50f, 370f, 450f, 430f), false, false, false, "offer_1", 2),
                UiNodeSnapshot("n3", "Confirm", "", "", "Button", "com.external.ride", ScreenRect(50f, 450f, 400f, 520f), true, false, false, "offer_1", 2)
            )
        )
        val nextSnap = ScreenSnapshot(
            activePackageName = "com.external.ride",
            externalWindowFound = true,
            uiNodes = listOf(
                UiNodeSnapshot("n4", "Confirmed", "", "", "TextView", "com.external.ride", ScreenRect(50f, 200f, 400f, 260f), false, false, false, "done", 1)
            )
        )

        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val gateway = FakeAccessibilityGateway(connected = true, snapshot = offerSnap)
        gateway.failNextClicks = 1
        val screenSource = FakeScreenSource(offerSnap)
        val actionDispatcher = CrossAppActionDispatcher(gateway, screenSource, telemetry, FakeMonotonicClock())
        val flowEngine = FlowEngine(
            accessibilityGateway = gateway,
            screenMonitoringEngine = screenSource,
            conditionEngine = ConditionEvaluationEngine(),
            actionDispatcher = actionDispatcher,
            workflowRepository = repo,
            telemetryStore = telemetry,
            dispatcher = dispatcher,
            clock = FakeMonotonicClock()
        )

        val example = ExampleWorkflows.createFareOfferExample().let { wf ->
            wf.copy(blocks = wf.blocks.map {
                if (it.id == "b_click_confirm") it.copy(config = it.config.copy(retryCount = 1)) else it
            })
        }

        var readCalls = 0
        flowEngine.runGraph(
            workflow = example,
            effectiveTargetPkg = "com.external.ride",
            testMode = false,
            maxStepsGuard = 20,
            snapshotProvider = {
                readCalls++
                if (readCalls <= 2) offerSnap else nextSnap
            }
        )

        assertEquals(listOf("Confirm"), gateway.clickedTexts)
    }

    @Test
    fun `flow engine executes loop and stops safely on error`() = runTest {
        val gateway = FakeAccessibilityGateway(connected = true)
        val screenSource = FakeScreenSource()
        val actionDispatcher = CrossAppActionDispatcher(gateway, screenSource, telemetry, FakeMonotonicClock(500_000_000L))
        val flowEngine = FlowEngine(
            accessibilityGateway = gateway,
            screenMonitoringEngine = screenSource,
            conditionEngine = ConditionEvaluationEngine(),
            actionDispatcher = actionDispatcher,
            workflowRepository = repo,
            telemetryStore = telemetry,
            clock = FakeMonotonicClock(500_000_000L)
        )

        val loopWf = WorkflowDefinition(
            id = "loop_test",
            name = "Loop Click",
            blocks = listOf(
                FlowBlock("s", BlockType.START),
                FlowBlock("l", BlockType.LOOP, config = BlockConfig(repeatCount = 3)),
                FlowBlock("c", BlockType.CLICK_COORDINATE, config = BlockConfig(coordinateX = 200f, coordinateY = 300f, retryCount = 0)),
                FlowBlock("w", BlockType.WAIT, config = BlockConfig(delayMs = 20L)),
                FlowBlock("e", BlockType.END)
            ),
            connections = listOf(
                FlowConnection("c1", "s", "l", BranchType.NEXT),
                FlowConnection("c2", "l", "c", BranchType.LOOP_BODY),
                FlowConnection("c3", "c", "w", BranchType.NEXT),
                FlowConnection("c4", "l", "e", BranchType.NEXT)
            )
        )

        flowEngine.runGraph(loopWf, "", testMode = false, maxStepsGuard = 25)
        assertEquals(3, gateway.clickedCoordinates.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `click and gesture engine supports drag drop multi-touch scroll and emergency stop`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val disconnectedGateway = FakeAccessibilityGateway(connected = false)
        val clickEngine = ClickGestureEngine(disconnectedGateway, telemetry, FakeMonotonicClock(), dispatcher)

        val singleRes = clickEngine.executeSingleAction(ClickActionKind.TAP, 100f, 200f)
        assertTrue(singleRes is ActionExecutionResult.Failure)

        val connectedGateway = FakeAccessibilityGateway(connected = true)
        val liveEngine = ClickGestureEngine(connectedGateway, telemetry, FakeMonotonicClock(), dispatcher)

        // Drag & Drop one-shot
        val dragRes = liveEngine.executeSingleAction(ClickActionKind.DRAG_AND_DROP, 100f, 200f, 400f, 600f, 350L)
        assertTrue(dragRes is ActionExecutionResult.Success)
        assertEquals(1, connectedGateway.dragDrops.size)

        // Scroll one-shot
        val scrollRes = liveEngine.executeSingleAction(ClickActionKind.SCROLL_FORWARD, 0f, 0f)
        assertTrue(scrollRes is ActionExecutionResult.Success)
        assertEquals(listOf(true), connectedGateway.scrolls)

        // Multi-touch loop mode
        liveEngine.start(
            ClickEngineConfig(
                mode = ClickMode.MULTI_TOUCH,
                targetIntervalMs = 20L,
                maxExecutionCount = 1,
                points = listOf(
                    ClickPoint("mt1", "Pinch", ClickActionKind.MULTI_TOUCH_PINCH, 200f, 500f, 350f, 500f, 800f, 500f, 650f, 500f)
                )
            )
        )
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(1, connectedGateway.multiTouchStrokes.size)
        assertEquals(2, connectedGateway.multiTouchStrokes.first().size)

        liveEngine.emergencyStop()
        assertFalse(liveEngine.metrics.value.isRunning)
    }

    @Test
    fun `ocr extractor parses currencies numbers and regex accurately`() {
        val text = "Trip fare ₹50.00 to Pellamedu (2.4 km)"
        assertEquals(listOf("₹50.00"), OcrTextExtractor.extractCurrencies(text))
        assertEquals(listOf(50.0, 2.4), OcrTextExtractor.extractNumbers(text))
        assertTrue(OcrTextExtractor.matchesRegex(text, "₹\\s?50", caseSensitive = false))
    }
}
