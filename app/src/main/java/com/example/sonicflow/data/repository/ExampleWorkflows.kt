package com.example.sonicflow.data.repository

import com.example.sonicflow.model.BlockConfig
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
import com.example.sonicflow.model.ConditionOperator
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.FlowConnection
import com.example.sonicflow.model.WorkflowDefinition

object ExampleWorkflows {

    fun createFareOfferExample(): WorkflowDefinition {
        val now = System.currentTimeMillis()
        val bStart = FlowBlock(
            id = "b_start",
            type = BlockType.START,
            label = "Start Flow",
            x = 180f,
            y = 40f
        )
        val bAppCheck = FlowBlock(
            id = "b_app_check",
            type = BlockType.APP_OPENED,
            label = "Check Selected App",
            x = 180f,
            y = 210f,
            config = BlockConfig(packageName = ""),
            note = "Passes when target app is active (or any app if unset)"
        )
        val bReadText = FlowBlock(
            id = "b_read_text",
            type = BlockType.READ_SCREEN_TEXT,
            label = "Read Screen Text",
            x = 180f,
            y = 380f
        )
        val bIfPrice = FlowBlock(
            id = "b_if_price",
            type = BlockType.IF,
            label = "IF contains \"₹50\"",
            x = 180f,
            y = 550f,
            config = BlockConfig(
                conditionOperator = ConditionOperator.TEXT_CONTAINS,
                textQuery = "₹50",
                caseSensitive = false,
                requireSameContainer = true
            )
        )
        val bIfLocation = FlowBlock(
            id = "b_if_location",
            type = BlockType.IF,
            label = "IF contains \"Pellamedu\"",
            x = 80f,
            y = 740f,
            config = BlockConfig(
                conditionOperator = ConditionOperator.TEXT_CONTAINS,
                textQuery = "Pellamedu",
                caseSensitive = false,
                requireSameContainer = true,
                containerProximityPx = 280f
            ),
            note = "Evaluated inside the same UI container/region as ₹50"
        )
        val bClickConfirm = FlowBlock(
            id = "b_click_confirm",
            type = BlockType.CLICK_UI_BUTTON,
            label = "Find & Click \"Confirm\"",
            x = 80f,
            y = 940f,
            config = BlockConfig(
                textQuery = "Confirm",
                caseSensitive = false,
                requireSameContainer = true,
                durationMs = 40L
            )
        )
        val bWait500 = FlowBlock(
            id = "b_wait_500",
            type = BlockType.WAIT,
            label = "Wait 500ms",
            x = 80f,
            y = 1130f,
            config = BlockConfig(delayMs = 500L)
        )
        val bVerifyNext = FlowBlock(
            id = "b_verify_next",
            type = BlockType.SCREEN_CHANGED,
            label = "Verify Next Screen",
            x = 80f,
            y = 1310f,
            config = BlockConfig(textQuery = "Confirmed"),
            note = "Confirms screen updated after clicking Confirm"
        )
        val bEnd = FlowBlock(
            id = "b_end",
            type = BlockType.END,
            label = "Flow Complete",
            x = 80f,
            y = 1490f
        )
        val bElsePrice = FlowBlock(
            id = "b_else_price",
            type = BlockType.ELSE,
            label = "ELSE: Continue Monitoring",
            x = 460f,
            y = 740f,
            note = "Price ₹50 not matched; re-arm monitoring"
        )
        val bElseLocation = FlowBlock(
            id = "b_else_loc",
            type = BlockType.ELSE,
            label = "ELSE: Continue Monitoring",
            x = 460f,
            y = 940f,
            note = "Location Pellamedu not in same container; continue monitoring"
        )
        val bContinueLoop = FlowBlock(
            id = "b_continue",
            type = BlockType.CONTINUE,
            label = "Continue Monitoring",
            x = 460f,
            y = 1130f,
            config = BlockConfig(delayMs = 150L, targetBlockId = "b_read_text")
        )

        val connections = listOf(
            FlowConnection("c1", bStart.id, bAppCheck.id, BranchType.NEXT),
            FlowConnection("c2", bAppCheck.id, bReadText.id, BranchType.NEXT),
            FlowConnection("c3", bReadText.id, bIfPrice.id, BranchType.NEXT),
            FlowConnection("c4", bIfPrice.id, bIfLocation.id, BranchType.YES),
            FlowConnection("c5", bIfPrice.id, bElsePrice.id, BranchType.NO),
            FlowConnection("c6", bIfLocation.id, bClickConfirm.id, BranchType.YES),
            FlowConnection("c7", bIfLocation.id, bElseLocation.id, BranchType.NO),
            FlowConnection("c8", bClickConfirm.id, bWait500.id, BranchType.NEXT),
            FlowConnection("c9", bWait500.id, bVerifyNext.id, BranchType.NEXT),
            FlowConnection("c10", bVerifyNext.id, bEnd.id, BranchType.NEXT),
            FlowConnection("c11", bElsePrice.id, bContinueLoop.id, BranchType.NEXT),
            FlowConnection("c12", bElseLocation.id, bContinueLoop.id, BranchType.NEXT),
            FlowConnection("c13", bContinueLoop.id, bReadText.id, BranchType.NEXT)
        )

        return WorkflowDefinition(
            id = "example_offer_50_pellamedu",
            name = "Offer Match: ₹50 + Pellamedu",
            description = "Checks target app, reads screen, verifies ₹50 & Pellamedu in the same container, clicks Confirm, waits 500ms, and verifies next screen.",
            targetPackageName = "",
            targetAppName = "Any Active App",
            enabled = true,
            blocks = listOf(
                bStart, bAppCheck, bReadText, bIfPrice, bIfLocation,
                bClickConfirm, bWait500, bVerifyNext, bEnd,
                bElsePrice, bElseLocation, bContinueLoop
            ),
            connections = connections,
            createdAt = now,
            updatedAt = now
        )
    }

    fun createGeneralScrollAndDismissExample(): WorkflowDefinition {
        val now = System.currentTimeMillis()
        val bStart = FlowBlock("g_start", BlockType.START, "Start", 180f, 40f)
        val bLoop = FlowBlock(
            id = "g_loop",
            type = BlockType.LOOP,
            label = "Loop 5 Cycles",
            x = 180f,
            y = 210f,
            config = BlockConfig(repeatCount = 5, unlimited = false)
        )
        val bRead = FlowBlock("g_read", BlockType.READ_SCREEN_TEXT, "Scan Screen", 180f, 380f)
        val bIfSkip = FlowBlock(
            id = "g_if_skip",
            type = BlockType.IF,
            label = "IF contains \"Skip\"",
            x = 180f,
            y = 550f,
            config = BlockConfig(
                conditionOperator = ConditionOperator.TEXT_CONTAINS,
                textQuery = "Skip"
            )
        )
        val bClickSkip = FlowBlock(
            id = "g_click_skip",
            type = BlockType.CLICK_TEXT,
            label = "Click \"Skip\"",
            x = 70f,
            y = 740f,
            config = BlockConfig(textQuery = "Skip")
        )
        val bScroll = FlowBlock(
            id = "g_scroll",
            type = BlockType.SCROLL,
            label = "Scroll Feed Forward",
            x = 340f,
            y = 740f,
            config = BlockConfig(scrollForward = true)
        )
        val bWait = FlowBlock(
            id = "g_wait",
            type = BlockType.WAIT,
            label = "Wait 800ms",
            x = 180f,
            y = 930f,
            config = BlockConfig(delayMs = 800L)
        )
        val bEnd = FlowBlock("g_end", BlockType.END, "Done", 440f, 380f)

        return WorkflowDefinition(
            id = "example_scroll_dismiss",
            name = "Smart Feed Scroll & Dismiss",
            description = "Loops 5 times: clicks 'Skip' if visible, otherwise scrolls forward and pauses 800ms.",
            targetPackageName = "",
            targetAppName = "Any Active App",
            enabled = false,
            blocks = listOf(bStart, bLoop, bRead, bIfSkip, bClickSkip, bScroll, bWait, bEnd),
            connections = listOf(
                FlowConnection("gc1", bStart.id, bLoop.id, BranchType.NEXT),
                FlowConnection("gc2", bLoop.id, bRead.id, BranchType.LOOP_BODY),
                FlowConnection("gc3", bLoop.id, bEnd.id, BranchType.NEXT),
                FlowConnection("gc4", bRead.id, bIfSkip.id, BranchType.NEXT),
                FlowConnection("gc5", bIfSkip.id, bClickSkip.id, BranchType.YES),
                FlowConnection("gc6", bIfSkip.id, bScroll.id, BranchType.NO),
                FlowConnection("gc7", bClickSkip.id, bWait.id, BranchType.NEXT),
                FlowConnection("gc8", bScroll.id, bWait.id, BranchType.NEXT)
            ),
            createdAt = now,
            updatedAt = now
        )
    }

    fun allSeeded(): List<WorkflowDefinition> = listOf(
        createFareOfferExample(),
        createGeneralScrollAndDismissExample()
    )
}
