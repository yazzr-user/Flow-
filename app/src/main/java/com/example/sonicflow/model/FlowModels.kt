package com.example.sonicflow.model

import kotlinx.serialization.Serializable

@Serializable
enum class BlockCategory {
    TRIGGER,
    CONDITION,
    ACTION,
    FLOW_CONTROL
}

@Serializable
enum class BlockType(
    val displayName: String,
    val category: BlockCategory,
    val summary: String
) {
    // Trigger blocks
    START("Start", BlockCategory.TRIGGER, "Entry point for workflow execution"),
    MANUAL_START("Manual Start", BlockCategory.TRIGGER, "Starts when triggered by user or floating button"),
    APP_OPENED("App Opened", BlockCategory.TRIGGER, "Checks or waits until target external app is active"),
    TEXT_APPEARED("Text Appeared", BlockCategory.TRIGGER, "Triggers when target text is detected on screen"),
    SCREEN_CHANGED("Screen Changed", BlockCategory.TRIGGER, "Triggers when foreground screen content changes"),
    TIMER_TRIGGER("Timer Trigger", BlockCategory.TRIGGER, "Waits for a scheduled interval before running"),
    REPEAT_TRIGGER("Repeat Trigger", BlockCategory.TRIGGER, "Continuously re-arms workflow cycle"),

    // Condition blocks
    IF("IF", BlockCategory.CONDITION, "Branches YES/NO based on universal condition rule"),
    ELSE_IF("ELSE IF", BlockCategory.CONDITION, "Secondary conditional branch after IF"),
    ELSE("ELSE", BlockCategory.CONDITION, "Fallback branch when condition fails"),
    AND("AND", BlockCategory.CONDITION, "True only when all sub-rules match in scope"),
    OR("OR", BlockCategory.CONDITION, "True when any sub-rule matches"),
    NOT("NOT", BlockCategory.CONDITION, "Inverts evaluation result"),
    TEXT_CONTAINS("Text Contains", BlockCategory.CONDITION, "Checks if detected text contains phrase"),
    TEXT_EQUALS("Text Equals", BlockCategory.CONDITION, "Checks exact text match"),
    TEXT_NOT_CONTAINS("Text Does Not Contain", BlockCategory.CONDITION, "True when phrase is absent"),
    NUMERIC_COMPARISON("Numeric Compare", BlockCategory.CONDITION, "Universal numeric/cost/percent/time comparison"),
    NUMBER_GREATER_THAN("Greater Than (>)", BlockCategory.CONDITION, "Evaluates value > threshold"),
    NUMBER_LESS_THAN("Less Than (<)", BlockCategory.CONDITION, "Evaluates value < threshold"),
    NUMBER_EQUALS("Equals (=)", BlockCategory.CONDITION, "Evaluates value == target"),
    NUMBER_BETWEEN("Between", BlockCategory.CONDITION, "Checks value inside [min, max]"),
    REGEX_MATCH("Regex Match", BlockCategory.CONDITION, "Evaluates regular expression against text"),
    BUTTON_EXISTS("Button Exists", BlockCategory.CONDITION, "Checks if clickable button/label exists"),
    IMAGE_EXISTS("Image Exists", BlockCategory.CONDITION, "Checks visual region signature match"),
    SCREEN_REGION_MATCHES("Region Matches", BlockCategory.CONDITION, "Checks text/pattern inside bounded region"),

    // Action blocks
    CLICK_COORDINATE("Coordinate Click", BlockCategory.ACTION, "Taps exact (X, Y) screen coordinates"),
    CLICK_TEXT("Click Text", BlockCategory.ACTION, "Finds text via 4-tier dispatcher and clicks it"),
    CLICK_UI_BUTTON("Click Node", BlockCategory.ACTION, "Clicks UI node by text/desc/resourceId or fallback"),
    LONG_PRESS("Long Press", BlockCategory.ACTION, "Holds press at target coordinate"),
    DOUBLE_CLICK("Double Tap", BlockCategory.ACTION, "Performs rapid double-tap gesture"),
    SWIPE("Swipe", BlockCategory.ACTION, "Swipes from start (X1,Y1) to end (X2,Y2)"),
    DRAG_AND_DROP("Drag & Drop", BlockCategory.ACTION, "Holds, drags smoothly, and releases target"),
    SCROLL("Scroll", BlockCategory.ACTION, "Scrolls container forward or backward"),
    TYPE_TEXT("Type Text", BlockCategory.ACTION, "Inputs text into focused accessible node"),
    PRESS_BACK("Press Back", BlockCategory.ACTION, "Triggers system Back navigation action"),
    WAIT("Wait", BlockCategory.ACTION, "Pauses execution for configured milliseconds"),
    TAKE_SCREENSHOT("Take Screenshot", BlockCategory.ACTION, "Captures latest authorized frame if available"),
    READ_SCREEN_TEXT("Read Screen", BlockCategory.ACTION, "Refreshes external Accessibility + OCR snapshot"),
    RUN_OCR("Run OCR", BlockCategory.ACTION, "Runs ML Kit text & number extraction on screen"),
    VERIFY_RESULT("Verify Result", BlockCategory.ACTION, "Verifies expected text/screen state after action"),
    TOGGLE_MONITORING("Toggle Monitoring", BlockCategory.ACTION, "Enables or pauses continuous OCR monitoring"),
    SHOW_NOTIFICATION("Notification", BlockCategory.ACTION, "Posts status alert notification"),
    STOP_WORKFLOW("Stop", BlockCategory.ACTION, "Halts current workflow cleanly"),

    // Flow control blocks
    LOOP("LOOP", BlockCategory.FLOW_CONTROL, "Repeats connected body N times or indefinitely"),
    FOR_EACH("FOR EACH", BlockCategory.FLOW_CONTROL, "Iterates over matched UI containers/items"),
    WHILE("WHILE", BlockCategory.FLOW_CONTROL, "Loops while condition remains true"),
    WAIT_UNTIL("WAIT UNTIL", BlockCategory.FLOW_CONTROL, "Polls until condition matches or timeout"),
    RETRY("RETRY", BlockCategory.FLOW_CONTROL, "Retries failed step up to N times"),
    BREAK("BREAK", BlockCategory.FLOW_CONTROL, "Exits enclosing loop block"),
    CONTINUE("CONTINUE", BlockCategory.FLOW_CONTROL, "Jumps back to loop/monitoring start"),
    GOTO("GOTO", BlockCategory.FLOW_CONTROL, "Transfers flow to target block ID"),
    END("END", BlockCategory.FLOW_CONTROL, "Terminates current execution branch")
}

@Serializable
enum class BranchType(val label: String) {
    NEXT("NEXT"),
    YES("YES"),
    NO("NO"),
    LOOP_BODY("LOOP"),
    RETRY_FAIL("FAIL")
}

@Serializable
enum class ConditionDataType(val displayName: String) {
    COST_FARE_PRICE("Cost / Fare / Price"),
    NUMBER("Number"),
    TEXT("Text"),
    TIME("Time (HH:mm)"),
    DATE("Date (yyyy-MM-dd)"),
    PERCENTAGE("Percentage (%)"),
    COUNTER("Counter"),
    OCR_NUMBER("OCR Number"),
    SCREEN_TEXT("Screen Text"),
    UI_ELEMENT_PROPERTY("UI Element Property")
}

@Serializable
enum class ConditionOperator(val displayName: String, val symbol: String) {
    TEXT_CONTAINS("Text Contains", "contains"),
    TEXT_EQUALS("Text Equals", "equals"),
    TEXT_NOT_CONTAINS("Text Not Contains", "!contains"),
    NUMBER_GREATER_THAN("Greater Than", ">"),
    NUMBER_GREATER_OR_EQUAL("Greater or Equal", ">="),
    NUMBER_LESS_THAN("Less Than", "<"),
    NUMBER_LESS_OR_EQUAL("Less or Equal", "<="),
    NUMBER_EQUALS("Equal To", "="),
    NUMBER_NOT_EQUALS("Not Equal To", "!="),
    NUMBER_BETWEEN("Between", "between"),
    NUMBER_OUTSIDE_RANGE("Outside Range", "outside"),
    REGEX_MATCH("Regex Match", "regex"),
    BUTTON_EXISTS("Button Exists", "exists"),
    SCREEN_REGION_MATCHES("Region Matches", "region")
}

@Serializable
data class SubConditionRule(
    val dataType: ConditionDataType = ConditionDataType.TEXT,
    val operator: ConditionOperator = ConditionOperator.TEXT_CONTAINS,
    val value: String = "",
    val secondaryValue: String = "",
    val currencyFilter: String = "",
    val caseSensitive: Boolean = false
)

@Serializable
data class NormalizedRegion(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val isFullScreen: Boolean
        get() = left <= 0.01f && top <= 0.01f && right >= 0.99f && bottom >= 0.99f
}

@Serializable
data class BlockConfig(
    val dataType: ConditionDataType = ConditionDataType.SCREEN_TEXT,
    val conditionOperator: ConditionOperator = ConditionOperator.TEXT_CONTAINS,
    val textQuery: String = "",
    val secondaryText: String = "",
    val resourceIdQuery: String = "",
    val currencySymbol: String = "",
    val regexPattern: String = "",
    val numberA: Double = 0.0,
    val numberB: Double = 0.0,
    val coordinateX: Float = 540f,
    val coordinateY: Float = 1200f,
    val endX: Float = 540f,
    val endY: Float = 600f,
    val durationMs: Long = 60L,
    val delayMs: Long = 500L,
    val repeatCount: Int = 3,
    val retryCount: Int = 2,
    val unlimited: Boolean = false,
    val packageName: String = "",
    val caseSensitive: Boolean = false,
    val requireSameContainer: Boolean = true,
    val containerProximityPx: Float = 260f,
    val subConditions: List<SubConditionRule> = emptyList(),
    val region: NormalizedRegion = NormalizedRegion(),
    val targetBlockId: String = "",
    val monitoringEnabled: Boolean = true,
    val scrollForward: Boolean = true,
    val notificationMessage: String = "Workflow milestone reached",
    val timeoutMs: Long = 5000L,
    val uiPropertyName: String = "clickable" // clickable, editable, scrollable, enabled, viewId
)

@Serializable
data class FlowBlock(
    val id: String,
    val type: BlockType,
    val label: String = type.displayName,
    val x: Float = 120f,
    val y: Float = 120f,
    val config: BlockConfig = BlockConfig(),
    val note: String = ""
)

@Serializable
data class FlowConnection(
    val id: String,
    val fromBlockId: String,
    val toBlockId: String,
    val branch: BranchType = BranchType.NEXT
)

@Serializable
data class WorkflowDefinition(
    val id: String,
    val name: String,
    val description: String = "",
    val targetPackageName: String = "",
    val targetAppName: String = "Any External App",
    val enabled: Boolean = true,
    val blocks: List<FlowBlock> = emptyList(),
    val connections: List<FlowConnection> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

enum class ValidationSeverity {
    ERROR,
    WARNING
}

data class ValidationIssue(
    val blockId: String?,
    val severity: ValidationSeverity,
    val message: String
)

data class WorkflowValidationResult(
    val isValid: Boolean,
    val issues: List<ValidationIssue>
)
