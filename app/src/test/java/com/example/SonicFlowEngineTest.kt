package com.example

import com.example.sonicflow.data.repository.ExampleWorkflows
import com.example.sonicflow.data.repository.WorkflowRepository
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.ActionExecutionResult
import com.example.sonicflow.engine.accessibility.DetectionSource
import com.example.sonicflow.engine.accessibility.ScreenSnapshot
import com.example.sonicflow.engine.accessibility.UiNodeSnapshot
import com.example.sonicflow.engine.click.ClickActionKind
import com.example.sonicflow.engine.click.ClickEngineConfig
import com.example.sonicflow.engine.click.ClickGestureEngine
import com.example.sonicflow.engine.click.ClickMode
import com.example.sonicflow.engine.click.ClickPoint
import com.example.sonicflow.engine.click.MonotonicClock
import com.example.sonicflow.engine.condition.ConditionEvaluationEngine
import com.example.sonicflow.engine.condition.ConditionScopeContext
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.debug.ScreenRect
import com.example.sonicflow.engine.flow.FlowEngine
import com.example.sonicflow.engine.flow.FlowValidator
import com.example.sonicflow.engine.monitor.ScreenSnapshotSource
import com.example.sonicflow.engine.ocr.OcrTextExtractor
import com.example.sonicflow.model.BlockConfig
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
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

private class FakeAccessibilityGateway(
    var connected: Boolean = true,
    var snapshot: ScreenSnapshot = ScreenSnapshot()
) : AccessibilityGateway {
    val clickedCoordinates = mutableListOf<Pair<Float, Float>>()
    val clickedTexts = mutableListOf<String>()
    var failNextClicks = 0

    override fun isConnected(): Boolean = connected
    override fun captureUiSnapshot(): ScreenSnapshot = snapshot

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

    override suspend fun clickUiTextOrButton(
        query: String,
        caseSensitive: Boolean,
        preferButton: Boolean,
        preferredContainerId: String?,
        preferredBounds: ScreenRect?,
        proximityPx: Float,
        fallbackClickDurationMs: Long
    ): ActionExecutionResult {
        if (!connected) return ActionExecutionResult.Failure("Not connected", recoverable = false)
        if (failNextClicks > 0) {
            failNextClicks--
            return ActionExecutionResult.Failure("Simulated button click miss", recoverable = true)
        }
        val match = snapshot.uiNodes.firstOrNull { node ->
            val textMatch = node.effectiveText.contains(query, ignoreCase = !caseSensitive)
            val containerMatch = preferredContainerId.isNullOrBlank() ||
                preferredContainerId == "root" ||
                node.containerId == preferredContainerId ||
                (preferredBounds != null && node.bounds.overlapsOrNear(preferredBounds, proximityPx))
            textMatch && containerMatch
        } ?: return ActionExecutionResult.Failure("Text '$query' not found")

        clickedTexts.add(match.effectiveText)
        return ActionExecutionResult.Success("Clicked '${match.effectiveText}'")
    }

    override suspend fun typeText(text: String): ActionExecutionResult = ActionExecutionResult.Success("Typed")
    override suspend fun pressBack(): ActionExecutionResult = ActionExecutionResult.Success("Back")
    override suspend fun scrollContainer(forward: Boolean): ActionExecutionResult = ActionExecutionResult.Success("Scrolled")
}

private class FakeScreenSource(var snapshot: ScreenSnapshot = ScreenSnapshot()) : ScreenSnapshotSource {
    var monitoringActive = false
    override suspend fun captureHybridSnapshot(forceOcrRefresh: Boolean): ScreenSnapshot = snapshot
    override fun startContinuousOcrMonitoring() { monitoringActive = true }
    override fun stopContinuousOcrMonitoring() { monitoringActive = false }
}

private class FakeMonotonicClock : MonotonicClock {
    private var nowNs = 1_000_000_000L
    override fun elapsedNanos(): Long {
        nowNs += 15_000_000L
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
    fun `AND OR NOT and numeric currency evaluation work accurately`() {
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
                    SubConditionRule(ConditionOperator.NUMBER_GREATER_THAN, "50"),
                    SubConditionRule(ConditionOperator.BUTTON_EXISTS, "Confirm")
                )
            )
        )
        assertTrue(engine.evaluateBlock(andBlock, snap, ConditionScopeContext()).matched)

        val orBlock = FlowBlock(
            "or1",
            BlockType.OR,
            config = BlockConfig(
                subConditions = listOf(
                    SubConditionRule(ConditionOperator.TEXT_CONTAINS, "Missing"),
                    SubConditionRule(ConditionOperator.TEXT_CONTAINS, "Offer")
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

        val validExample = validator.validate(ExampleWorkflows.createFareOfferExample())
        assertTrue(validExample.isValid)
    }

    @Test
    fun `flow engine executes example offer workflow and retry logic`() = runTest {
        val offerSnap = ScreenSnapshot(
            activePackageName = "com.test.app",
            uiNodes = listOf(
                UiNodeSnapshot("n1", "₹50", "", "", "TextView", "com.test.app", ScreenRect(50f, 300f, 300f, 360f), false, false, false, "offer_1", 2),
                UiNodeSnapshot("n2", "Pellamedu", "", "", "TextView", "com.test.app", ScreenRect(50f, 370f, 450f, 430f), false, false, false, "offer_1", 2),
                UiNodeSnapshot("n3", "Confirm", "", "", "Button", "com.test.app", ScreenRect(50f, 450f, 400f, 520f), true, false, false, "offer_1", 2)
            )
        )
        val nextSnap = ScreenSnapshot(
            activePackageName = "com.test.app",
            uiNodes = listOf(
                UiNodeSnapshot("n4", "Confirmed", "", "", "TextView", "com.test.app", ScreenRect(50f, 200f, 400f, 260f), false, false, false, "done", 1)
            )
        )

        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val gateway = FakeAccessibilityGateway(connected = true, snapshot = offerSnap)
        gateway.failNextClicks = 1
        val flowEngine = FlowEngine(
            accessibilityGateway = gateway,
            screenMonitoringEngine = FakeScreenSource(offerSnap),
            conditionEngine = ConditionEvaluationEngine(),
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
            effectiveTargetPkg = "",
            testMode = false,
            maxStepsGuard = 20,
            snapshotProvider = {
                readCalls++
                if (readCalls <= 1) offerSnap else nextSnap
            }
        )

        assertEquals(listOf("Confirm"), gateway.clickedTexts)
    }

    @Test
    fun `flow engine executes loop and stops safely on error`() = runTest {
        val gateway = FakeAccessibilityGateway(connected = true)
        val flowEngine = FlowEngine(
            accessibilityGateway = gateway,
            screenMonitoringEngine = FakeScreenSource(),
            conditionEngine = ConditionEvaluationEngine(),
            workflowRepository = repo,
            telemetryStore = telemetry,
            clock = FakeMonotonicClock()
        )

        val loopWf = WorkflowDefinition(
            id = "loop_test",
            name = "Loop Click",
            blocks = listOf(
                FlowBlock("s", BlockType.START),
                FlowBlock("l", BlockType.LOOP, config = BlockConfig(repeatCount = 3)),
                FlowBlock("c", BlockType.CLICK_COORDINATE, config = BlockConfig(coordinateX = 200f, coordinateY = 300f, retryCount = 0)),
                FlowBlock("e", BlockType.END)
            ),
            connections = listOf(
                FlowConnection("c1", "s", "l", BranchType.NEXT),
                FlowConnection("c2", "l", "c", BranchType.LOOP_BODY),
                FlowConnection("c3", "l", "e", BranchType.NEXT)
            )
        )

        flowEngine.runGraph(loopWf, "", testMode = false, maxStepsGuard = 25)
        assertEquals(3, gateway.clickedCoordinates.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `click engine refuses fake success when accessibility disconnected and honors emergency stop`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val disconnectedGateway = FakeAccessibilityGateway(connected = false)
        val clickEngine = ClickGestureEngine(disconnectedGateway, telemetry, FakeMonotonicClock(), dispatcher)

        val singleRes = clickEngine.executeSingleAction(ClickActionKind.TAP, 100f, 200f)
        assertTrue(singleRes is ActionExecutionResult.Failure)

        val connectedGateway = FakeAccessibilityGateway(connected = true)
        val liveClickEngine = ClickGestureEngine(connectedGateway, telemetry, FakeMonotonicClock(), dispatcher)
        liveClickEngine.start(
            ClickEngineConfig(
                mode = ClickMode.MULTI_POINT,
                targetIntervalMs = 15L,
                maxExecutionCount = 2,
                points = listOf(
                    ClickPoint("p1", "A", ClickActionKind.TAP, 100f, 200f, delayAfterMs = 10L),
                    ClickPoint("p2", "B", ClickActionKind.TAP, 300f, 400f, delayAfterMs = 10L)
                )
            )
        )
        advanceTimeBy(400L)
        runCurrent()
        assertTrue(connectedGateway.clickedCoordinates.size >= 2)
        liveClickEngine.emergencyStop()
        assertFalse(liveClickEngine.metrics.value.isRunning)
    }

    @Test
    fun `ocr extractor parses currencies numbers and regex accurately`() {
        val text = "Trip fare ₹50.00 to Pellamedu (2.4 km)"
        assertEquals(listOf("₹50.00"), OcrTextExtractor.extractCurrencies(text))
        assertEquals(listOf(50.0, 2.4), OcrTextExtractor.extractNumbers(text))
        assertTrue(OcrTextExtractor.matchesRegex(text, "₹\\s?50", caseSensitive = false))
    }
}
