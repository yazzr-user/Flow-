package com.example.sonicflow.engine.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.sonicflow.SonicFlowApp
import com.example.sonicflow.engine.debug.ScreenRect
import com.example.sonicflow.engine.debug.UiElementSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

class SonicAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: SonicAccessibilityService? = null
            private set

        @Volatile
        var lastEventPackage: String = ""
            private set

        @Volatile
        var lastScreenChangeAtMs: Long = 0L
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        SonicFlowApp.containerOrNull(this)?.let { container ->
            container.telemetryStore.update { it.copy(accessibilityConnected = true) }
            container.telemetryStore.log("INFO", "Accessibility", "SonicAccessibilityService connected")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            lastEventPackage = pkg
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            lastScreenChangeAtMs = System.currentTimeMillis()
            SonicFlowApp.containerOrNull(this)?.telemetryStore?.update {
                it.copy(
                    activeForegroundPackage = lastEventPackage.ifBlank { it.activeForegroundPackage }
                )
            }
        }
    }

    override fun onInterrupt() {
        SonicFlowApp.containerOrNull(this)?.telemetryStore?.log(
            "WARN",
            "Accessibility",
            "Accessibility service interrupted by system"
        )
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        SonicFlowApp.containerOrNull(this)?.let { container ->
            container.telemetryStore.update { it.copy(accessibilityConnected = false) }
            container.telemetryStore.log("WARN", "Accessibility", "SonicAccessibilityService disconnected")
        }
        return super.onUnbind(intent)
    }

    fun captureCurrentUiTree(): ScreenSnapshot {
        val root = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        }
        val (w, h) = readDisplayDimensions()
        if (root == null) {
            return ScreenSnapshot(
                timestampMs = System.currentTimeMillis(),
                activePackageName = lastEventPackage,
                uiNodes = emptyList(),
                source = DetectionSource.ACCESSIBILITY,
                screenWidthPx = w,
                screenHeightPx = h
            )
        }

        val collected = ArrayList<UiNodeSnapshot>(64)
        val activePkg = root.packageName?.toString().orEmpty().ifBlank { lastEventPackage }
        val maxNodes = 260 // Guard memory & CPU on 4GB RAM devices

        fun traverse(
            node: AccessibilityNodeInfo,
            depth: Int,
            currentContainerId: String,
            indexPath: String
        ) {
            if (collected.size >= maxNodes || depth > 24) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val className = node.className?.toString().orEmpty()
            val isContainer = node.isScrollable ||
                className.contains("Layout", ignoreCase = true) ||
                className.contains("Card", ignoreCase = true) ||
                className.contains("ViewGroup", ignoreCase = true) ||
                className.contains("RecyclerView", ignoreCase = true)

            val nextContainerId = if (isContainer && rect.width() in 120..w && rect.height() in 60..(h * 0.75f).toInt()) {
                "cnt_${rect.left}_${rect.top}_${rect.right}_${rect.bottom}"
            } else {
                currentContainerId
            }

            val text = node.text?.toString().orEmpty().trim()
            val desc = node.contentDescription?.toString().orEmpty().trim()
            val viewId = node.viewIdResourceName.orEmpty()

            if (text.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable) {
                collected.add(
                    UiNodeSnapshot(
                        nodeId = indexPath,
                        text = text,
                        contentDescription = desc,
                        viewIdResourceName = viewId,
                        className = className,
                        packageName = node.packageName?.toString().orEmpty(),
                        bounds = ScreenRect(
                            left = rect.left.toFloat(),
                            top = rect.top.toFloat(),
                            right = rect.right.toFloat(),
                            bottom = rect.bottom.toFloat()
                        ),
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable,
                        containerId = nextContainerId,
                        depth = depth
                    )
                )
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (collected.size >= maxNodes) break
                val child = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                traverse(child, depth + 1, nextContainerId, "$indexPath.$i")
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    runCatching { child.recycle() }
                }
            }
        }

        traverse(root, 0, "root", "0")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            runCatching { root.recycle() }
        }

        SonicFlowApp.containerOrNull(this)?.telemetryStore?.update { state ->
            state.copy(
                activeForegroundPackage = activePkg,
                detectedUiElements = collected.take(40).map {
                    UiElementSummary(
                        text = it.effectiveText.ifBlank { it.className.substringAfterLast('.') },
                        viewId = it.viewIdResourceName.substringAfterLast('/'),
                        className = it.className.substringAfterLast('.'),
                        bounds = it.bounds,
                        isClickable = it.isClickable,
                        containerId = it.containerId
                    )
                }
            )
        }

        return ScreenSnapshot(
            timestampMs = System.currentTimeMillis(),
            activePackageName = activePkg,
            uiNodes = collected,
            source = DetectionSource.ACCESSIBILITY,
            screenWidthPx = w,
            screenHeightPx = h
        )
    }

    suspend fun dispatchTapGesture(x: Float, y: Float, durationMs: Long = 40L): ActionExecutionResult {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(10L, 2000L))
        return dispatchSingleStroke(stroke, "Tap (${safeX.toInt()}, ${safeY.toInt()})")
    }

    suspend fun dispatchDoubleTapGesture(x: Float, y: Float): ActionExecutionResult {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val p1 = Path().apply { moveTo(safeX, safeY) }
        val p2 = Path().apply { moveTo(safeX, safeY) }
        val s1 = GestureDescription.StrokeDescription(p1, 0L, 35L)
        val s2 = GestureDescription.StrokeDescription(p2, 95L, 35L)
        val gesture = GestureDescription.Builder().addStroke(s1).addStroke(s2).build()
        return awaitGesture(gesture, "Double Tap (${safeX.toInt()}, ${safeY.toInt()})")
    }

    suspend fun dispatchSwipeGesture(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): ActionExecutionResult {
        val path = Path().apply {
            moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
            lineTo(x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(50L, 3000L))
        return dispatchSingleStroke(
            stroke,
            "Swipe (${x1.toInt()},${y1.toInt()})->(${x2.toInt()},${y2.toInt()})"
        )
    }

    private suspend fun dispatchSingleStroke(
        stroke: GestureDescription.StrokeDescription,
        label: String
    ): ActionExecutionResult {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return awaitGesture(gesture, label)
    }

    private suspend fun awaitGesture(
        gesture: GestureDescription,
        label: String
    ): ActionExecutionResult {
        val deferred = CompletableDeferred<ActionExecutionResult>()
        val dispatched = try {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        deferred.complete(ActionExecutionResult.Success(label))
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        deferred.complete(
                            ActionExecutionResult.Failure(
                                "$label cancelled by Android system",
                                recoverable = true
                            )
                        )
                    }
                },
                null
            )
        } catch (t: Throwable) {
            return ActionExecutionResult.Failure(t.message ?: "Gesture dispatch failed", recoverable = true)
        }

        if (!dispatched) {
            return ActionExecutionResult.Failure("$label rejected by AccessibilityService", recoverable = true)
        }

        return withTimeoutOrNull(3500L) { deferred.await() }
            ?: ActionExecutionResult.Failure("$label timed out waiting for OS callback", recoverable = true)
    }

    fun clickNodeMatching(
        query: String,
        caseSensitive: Boolean,
        preferButton: Boolean,
        preferredContainerId: String?,
        preferredBounds: ScreenRect?,
        proximityPx: Float
    ): Pair<Boolean, ScreenRect?> {
        val root = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        } ?: return false to null

        var matchedNode: AccessibilityNodeInfo? = null
        var matchedBounds: ScreenRect? = null
        var bestScore = Int.MIN_VALUE

        fun scoreAndInspect(node: AccessibilityNodeInfo, containerId: String) {
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val combined = "$text $desc".trim()
            val matches = combined.contains(query, ignoreCase = !caseSensitive)
            if (matches) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val sRect = ScreenRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
                var score = 10
                if (node.isClickable) score += 20
                if (preferButton && (node.className?.toString()?.contains("Button", true) == true)) score += 15
                if (!preferredContainerId.isNullOrBlank() && containerId == preferredContainerId) score += 50
                if (preferredBounds != null && sRect.overlapsOrNear(preferredBounds, proximityPx)) score += 35

                if (score > bestScore) {
                    bestScore = score
                    matchedNode = node
                    matchedBounds = sRect
                }
            }
        }

        fun walk(node: AccessibilityNodeInfo, depth: Int, containerId: String) {
            if (depth > 22) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val cls = node.className?.toString().orEmpty()
            val nextCnt = if (node.isScrollable || cls.contains("Layout", true) || cls.contains("Card", true)) {
                "cnt_${rect.left}_${rect.top}_${rect.right}_${rect.bottom}"
            } else {
                containerId
            }
            scoreAndInspect(node, nextCnt)
            for (i in 0 until node.childCount) {
                val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
                walk(child, depth + 1, nextCnt)
            }
        }

        walk(root, 0, "root")

        val target = matchedNode
        var clicked = false
        if (target != null) {
            var cursor: AccessibilityNodeInfo? = target
            var hops = 0
            while (cursor != null && hops < 5) {
                if (cursor.isClickable) {
                    clicked = cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (clicked) break
                }
                cursor = cursor.parent
                hops++
            }
        }
        return clicked to matchedBounds
    }

    fun performTypeText(text: String): ActionExecutionResult {
        val root = try { rootInActiveWindow } catch (_: Throwable) { null }
            ?: return ActionExecutionResult.Failure("No active window to type text")

        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root)
            ?: return ActionExecutionResult.Failure("No editable input field found")

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            ActionExecutionResult.Success("Typed '${text.take(24)}'")
        } else {
            ActionExecutionResult.Failure("Target field rejected ACTION_SET_TEXT")
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 18) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
            val found = findFirstEditable(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun performScrollAction(forward: Boolean): ActionExecutionResult {
        val root = try { rootInActiveWindow } catch (_: Throwable) { null }
            ?: return ActionExecutionResult.Failure("No active window to scroll")
        val scrollable = findFirstScrollable(root)
            ?: return ActionExecutionResult.Failure("No scrollable container found")
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val ok = scrollable.performAction(action)
        return if (ok) {
            ActionExecutionResult.Success(if (forward) "Scrolled forward" else "Scrolled backward")
        } else {
            ActionExecutionResult.Failure("Scroll action rejected by container")
        }
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 18) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
            val found = findFirstScrollable(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun readDisplayDimensions(): Pair<Int, Int> {
        return try {
            val wm = getSystemService(WindowManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.currentWindowMetrics.bounds
                bounds.width() to bounds.height()
            } else {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(metrics)
                metrics.widthPixels to metrics.heightPixels
            }
        } catch (_: Throwable) {
            1080 to 2400
        }
    }
}

class LiveAccessibilityGateway : AccessibilityGateway {
    override fun isConnected(): Boolean = SonicAccessibilityService.instance != null

    override fun captureUiSnapshot(): ScreenSnapshot {
        val service = SonicAccessibilityService.instance
        return service?.captureCurrentUiTree() ?: ScreenSnapshot(
            activePackageName = SonicAccessibilityService.lastEventPackage
        )
    }

    override suspend fun clickCoordinate(x: Float, y: Float, durationMs: Long): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchTapGesture(x, y, durationMs)
    }

    override suspend fun doubleClickCoordinate(x: Float, y: Float): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchDoubleTapGesture(x, y)
    }

    override suspend fun longPressCoordinate(x: Float, y: Float, durationMs: Long): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchTapGesture(x, y, durationMs.coerceIn(450L, 4000L))
    }

    override suspend fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchSwipeGesture(x1, y1, x2, y2, durationMs)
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
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)

        val (nodeClicked, matchedBounds) = service.clickNodeMatching(
            query = query,
            caseSensitive = caseSensitive,
            preferButton = preferButton,
            preferredContainerId = preferredContainerId,
            preferredBounds = preferredBounds,
            proximityPx = proximityPx
        )
        if (nodeClicked) {
            return ActionExecutionResult.Success("Clicked UI node '$query'")
        }
        if (matchedBounds != null) {
            return service.dispatchTapGesture(
                matchedBounds.centerX,
                matchedBounds.centerY,
                fallbackClickDurationMs
            )
        }
        return ActionExecutionResult.Failure("UI text/button '$query' not found in Accessibility tree")
    }

    override suspend fun typeText(text: String): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.performTypeText(text)
    }

    override suspend fun pressBack(): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return if (ok) ActionExecutionResult.Success("Pressed Back")
        else ActionExecutionResult.Failure("System Back action failed")
    }

    override suspend fun scrollContainer(forward: Boolean): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.performScrollAction(forward)
    }
}
