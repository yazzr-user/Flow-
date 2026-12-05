package com.example.sonicflow.engine.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.sonicflow.SonicFlowApp
import com.example.sonicflow.engine.debug.CrossAppDiagnosticReport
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
        var lastExternalPackage: String = ""
            private set

        @Volatile
        var lastEventPackage: String = ""
            private set

        @Volatile
        var lastScreenChangeAtMs: Long = 0L
            private set

        @Volatile
        var lastExternalSnapshot: ScreenSnapshot? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        SonicFlowApp.containerOrNull(this)?.let { container ->
            container.telemetryStore.update {
                it.copy(
                    accessibilityConnected = true,
                    crossAppDiagnostics = it.crossAppDiagnostics.copy(
                        accessibilityConnected = true,
                        diagnosticSummary = "AccessibilityService connected. Switch to any external app to inspect & automate."
                    )
                )
            }
            container.telemetryStore.log("INFO", "Accessibility", "SonicAccessibilityService connected (multi-window cross-app mode)")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotBlank()) {
            lastEventPackage = pkg
            if (pkg != packageName && !isSystemUiPackage(pkg)) {
                lastExternalPackage = pkg
            }
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            lastScreenChangeAtMs = System.currentTimeMillis()
            val container = SonicFlowApp.containerOrNull(this) ?: return
            val activePkg = pkg.ifBlank { lastEventPackage }
            container.telemetryStore.update {
                it.copy(activeForegroundPackage = activePkg)
            }
            // Refresh cached external snapshot when an external app updates its screen
            if (activePkg.isNotBlank() && activePkg != packageName && !isSystemUiPackage(activePkg)) {
                captureCurrentUiTree(targetPackageHint = container.currentTargetPackage)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        SonicFlowApp.containerOrNull(this)?.let { container ->
            container.telemetryStore.log("INFO", "Accessibility", "Screen configuration changed (orientation=${newConfig.orientation})")
            container.screenMonitoringEngine.onDisplayConfigurationChanged()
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
            container.telemetryStore.update {
                it.copy(
                    accessibilityConnected = false,
                    crossAppDiagnostics = it.crossAppDiagnostics.copy(
                        accessibilityConnected = false,
                        blockingReason = "AccessibilityService disconnected",
                        diagnosticSummary = "Enable Sonic Flow AccessibilityService in Android Settings."
                    )
                )
            }
            container.telemetryStore.log("WARN", "Accessibility", "SonicAccessibilityService disconnected")
        }
        return super.onUnbind(intent)
    }

    private fun isSystemUiPackage(pkg: String): Boolean {
        return pkg == "com.android.systemui" || pkg == "android"
    }

    /**
     * Selects the best external application root window (never restricting automation to Sonic itself).
     */
    private fun resolveTargetRootNode(targetPackageHint: String): Pair<AccessibilityNodeInfo?, Boolean> {
        val activeRoot = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        }

        // Gather visible application windows via AccessibilityService.getWindows()
        val windowRoots = try {
            windows.orEmpty()
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION || it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
                .mapNotNull { w ->
                    val r = w.root
                    if (r != null) w to r else null
                }
        } catch (_: Throwable) {
            emptyList()
        }

        // 1. Exact target app window if requested
        if (targetPackageHint.isNotBlank()) {
            val matchedWindowRoot = windowRoots.firstOrNull { (_, r) ->
                r.packageName?.toString() == targetPackageHint
            }?.second
            if (matchedWindowRoot != null) {
                return matchedWindowRoot to true
            }
            if (activeRoot?.packageName?.toString() == targetPackageHint) {
                return activeRoot to true
            }
        }

        // 2. Active window if it is an external app (not Sonic itself)
        val activePkg = activeRoot?.packageName?.toString().orEmpty()
        if (activeRoot != null && activePkg.isNotBlank() && activePkg != packageName && !isSystemUiPackage(activePkg)) {
            return activeRoot to true
        }

        // 3. Any other visible external application window (e.g. split-screen or underneath overlay)
        val externalWindowRoot = windowRoots.firstOrNull { (_, r) ->
            val p = r.packageName?.toString().orEmpty()
            p.isNotBlank() && p != packageName && !isSystemUiPackage(p)
        }?.second
        if (externalWindowRoot != null) {
            return externalWindowRoot to true
        }

        // 4. Fallback to activeRoot (for example if user hasn't left Sonic yet or system dialog is open)
        return activeRoot to false
    }

    fun captureCurrentUiTree(targetPackageHint: String = ""): ScreenSnapshot {
        val (root, isExternal) = resolveTargetRootNode(targetPackageHint)
        val (w, h) = readDisplayDimensions()
        val container = SonicFlowApp.containerOrNull(this)

        if (root == null) {
            val report = CrossAppDiagnosticReport(
                accessibilityConnected = true,
                activeWindowPackage = lastEventPackage,
                externalWindowFound = false,
                isSelfInForeground = lastEventPackage == packageName,
                exposedNodeCount = 0,
                clickableNodeCount = 0,
                ocrNodeCount = container?.ocrEngine?.latestResult?.value?.items?.size ?: 0,
                diagnosticSummary = "No accessible window root returned by Android.",
                blockingReason = "Active window returned null root (lock screen, secure window, or transitioning activity)."
            )
            container?.telemetryStore?.update { it.copy(crossAppDiagnostics = report) }
            return lastExternalSnapshot ?: ScreenSnapshot(
                timestampMs = System.currentTimeMillis(),
                activePackageName = lastExternalPackage.ifBlank { lastEventPackage },
                uiNodes = emptyList(),
                source = DetectionSource.ACCESSIBILITY,
                screenWidthPx = w,
                screenHeightPx = h,
                externalWindowFound = false
            )
        }

        val collected = ArrayList<UiNodeSnapshot>(72)
        val activePkg = root.packageName?.toString().orEmpty().ifBlank { lastEventPackage }
        val maxNodes = 280

        fun traverse(
            node: AccessibilityNodeInfo,
            depth: Int,
            currentContainerId: String,
            indexPath: String
        ) {
            if (collected.size >= maxNodes || depth > 26) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val className = node.className?.toString().orEmpty()
            val isContainer = node.isScrollable ||
                className.contains("Layout", ignoreCase = true) ||
                className.contains("Card", ignoreCase = true) ||
                className.contains("ViewGroup", ignoreCase = true) ||
                className.contains("RecyclerView", ignoreCase = true)

            val nextContainerId = if (isContainer && rect.width() in 100..w && rect.height() in 50..(h * 0.8f).toInt()) {
                "cnt_${rect.left}_${rect.top}_${rect.right}_${rect.bottom}"
            } else {
                currentContainerId
            }

            val text = node.text?.toString().orEmpty().trim()
            val desc = node.contentDescription?.toString().orEmpty().trim()
            val viewId = node.viewIdResourceName.orEmpty()

            if (text.isNotBlank() || desc.isNotBlank() || viewId.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable) {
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
                val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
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

        val clickableCount = collected.count { it.isClickable }
        val isSelf = activePkg == packageName
        val ocrCount = container?.ocrEngine?.latestResult?.value?.items?.size ?: 0
        val blockingReason = when {
            isSelf && !isExternal -> "Sonic Flow is currently in the foreground. Switch to your target app or use the Floating Control Panel."
            collected.isEmpty() -> "External app '$activePkg' exposed 0 UI nodes (custom-rendered Canvas/Game/WebView or FLAG_SECURE screen). Authorize MediaProjection OCR fallback."
            clickableCount == 0 -> "External app '$activePkg' exposed text (${collected.size} nodes) but 0 clickable nodes. Action Dispatcher will fall back to detected coordinate gestures."
            else -> null
        }
        val summary = when {
            blockingReason == null -> "External app '$activePkg' ready: ${collected.size} nodes ($clickableCount clickable)."
            else -> blockingReason
        }

        val snapshot = ScreenSnapshot(
            timestampMs = System.currentTimeMillis(),
            activePackageName = activePkg,
            uiNodes = collected,
            source = DetectionSource.ACCESSIBILITY,
            screenWidthPx = w,
            screenHeightPx = h,
            externalWindowFound = isExternal
        )
        if (isExternal) {
            lastExternalSnapshot = snapshot
            lastExternalPackage = activePkg
        }

        container?.telemetryStore?.update { state ->
            state.copy(
                activeForegroundPackage = activePkg,
                detectedUiElements = collected.take(45).map {
                    UiElementSummary(
                        text = it.effectiveText.ifBlank { it.className.substringAfterLast('.') },
                        contentDescription = it.contentDescription,
                        viewId = it.viewIdResourceName.substringAfterLast('/'),
                        className = it.className.substringAfterLast('.'),
                        bounds = it.bounds,
                        isClickable = it.isClickable,
                        containerId = it.containerId
                    )
                },
                crossAppDiagnostics = state.crossAppDiagnostics.copy(
                    accessibilityConnected = true,
                    activeWindowPackage = activePkg,
                    externalWindowFound = isExternal,
                    isSelfInForeground = isSelf,
                    exposedNodeCount = collected.size,
                    clickableNodeCount = clickableCount,
                    ocrNodeCount = ocrCount,
                    diagnosticSummary = summary,
                    blockingReason = blockingReason,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        return snapshot
    }

    suspend fun dispatchTapGesture(x: Float, y: Float, durationMs: Long = 45L): ActionExecutionResult {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(10L, 2000L))
        return dispatchStrokes(listOf(stroke), "Tap (${safeX.toInt()}, ${safeY.toInt()})")
    }

    suspend fun dispatchDoubleTapGesture(x: Float, y: Float): ActionExecutionResult {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val p1 = Path().apply { moveTo(safeX, safeY) }
        val p2 = Path().apply { moveTo(safeX, safeY) }
        val s1 = GestureDescription.StrokeDescription(p1, 0L, 35L)
        val s2 = GestureDescription.StrokeDescription(p2, 95L, 35L)
        return dispatchStrokes(listOf(s1, s2), "Double Tap (${safeX.toInt()}, ${safeY.toInt()})")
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
        return dispatchStrokes(
            listOf(stroke),
            "Swipe (${x1.toInt()},${y1.toInt()})->(${x2.toInt()},${y2.toInt()})"
        )
    }

    suspend fun dispatchDragAndDropGesture(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdDurationMs: Long,
        dragDurationMs: Long
    ): ActionExecutionResult {
        val sx = x1.coerceAtLeast(1f)
        val sy = y1.coerceAtLeast(1f)
        val ex = x2.coerceAtLeast(1f)
        val ey = y2.coerceAtLeast(1f)
        val total = (holdDurationMs + dragDurationMs).coerceIn(200L, 5000L)

        // Android N+ supports multi-point path or continued stroke on API 26+
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val holdPath = Path().apply { moveTo(sx, sy) }
            val holdStroke = GestureDescription.StrokeDescription(
                holdPath,
                0L,
                holdDurationMs.coerceIn(100L, 2000L),
                true
            )
            val holdRes = dispatchStrokes(listOf(holdStroke), "Drag Hold (${sx.toInt()},${sy.toInt()})")
            if (holdRes is ActionExecutionResult.Failure) return holdRes

            val movePath = Path().apply {
                moveTo(sx, sy)
                lineTo(ex, ey)
            }
            val moveStroke = holdStroke.continueStroke(
                movePath,
                0L,
                dragDurationMs.coerceIn(150L, 3000L),
                false
            )
            dispatchStrokes(listOf(moveStroke), "Drag & Drop (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})")
        } else {
            val path = Path().apply {
                moveTo(sx, sy)
                lineTo(ex, ey)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, total)
            dispatchStrokes(listOf(stroke), "Drag & Drop (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})")
        }
    }

    suspend fun dispatchMultiTouchStrokes(specs: List<TouchStrokeSpec>): ActionExecutionResult {
        if (specs.isEmpty()) return ActionExecutionResult.Failure("No strokes provided")
        val strokes = specs.take(GestureDescription.getMaxStrokeCount().coerceAtMost(10)).map { spec ->
            val path = Path().apply {
                moveTo(spec.startX.coerceAtLeast(1f), spec.startY.coerceAtLeast(1f))
                if (spec.endX != spec.startX || spec.endY != spec.startY) {
                    lineTo(spec.endX.coerceAtLeast(1f), spec.endY.coerceAtLeast(1f))
                }
            }
            GestureDescription.StrokeDescription(
                path,
                spec.startTimeMs.coerceAtLeast(0L),
                spec.durationMs.coerceIn(20L, 3000L)
            )
        }
        return dispatchStrokes(strokes, "Multi-Touch (${strokes.size} fingers)")
    }

    private suspend fun dispatchStrokes(
        strokes: List<GestureDescription.StrokeDescription>,
        label: String
    ): ActionExecutionResult {
        val builder = GestureDescription.Builder()
        strokes.forEach { builder.addStroke(it) }
        return awaitGesture(builder.build(), label)
    }

    private suspend fun awaitGesture(
        gesture: GestureDescription,
        label: String
    ): ActionExecutionResult {
        val startNs = SystemClock.elapsedRealtimeNanos()
        val deferred = CompletableDeferred<ActionExecutionResult>()
        val dispatched = try {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        val ms = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        deferred.complete(
                            ActionExecutionResult.Success(
                                detail = label,
                                method = ClickExecutionMethod.SYSTEM_GESTURE,
                                targetApp = lastExternalPackage.ifBlank { lastEventPackage },
                                targetElement = label,
                                latencyMs = ms
                            )
                        )
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        val ms = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        deferred.complete(
                            ActionExecutionResult.Failure(
                                reason = "$label cancelled by Android system",
                                recoverable = true,
                                latencyMs = ms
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

        return withTimeoutOrNull(4000L) { deferred.await() }
            ?: ActionExecutionResult.Failure("$label timed out waiting for OS callback", recoverable = true)
    }

    fun clickNodeMatching(
        query: String,
        resourceIdQuery: String,
        caseSensitive: Boolean,
        preferButton: Boolean,
        preferredContainerId: String?,
        preferredBounds: ScreenRect?,
        proximityPx: Float,
        targetPackageHint: String
    ): NodeMatchOutcome {
        val (root, _) = resolveTargetRootNode(targetPackageHint)
        if (root == null) return NodeMatchOutcome(false, null)
        val pkg = root.packageName?.toString().orEmpty()

        var matchedNode: AccessibilityNodeInfo? = null
        var matchedBounds: ScreenRect? = null
        var matchedLabel = ""
        var bestScore = Int.MIN_VALUE

        fun scoreAndInspect(node: AccessibilityNodeInfo, containerId: String) {
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val viewId = node.viewIdResourceName.orEmpty()
            val combined = "$text $desc".trim()

            val textMatches = query.isNotBlank() && combined.contains(query, ignoreCase = !caseSensitive)
            val idMatches = resourceIdQuery.isNotBlank() && viewId.contains(resourceIdQuery, ignoreCase = true)
            if (textMatches || idMatches) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val sRect = ScreenRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
                var score = 10
                if (idMatches) score += 25
                if (node.isClickable) score += 20
                if (preferButton && (node.className?.toString()?.contains("Button", true) == true)) score += 15
                if (!preferredContainerId.isNullOrBlank() && containerId == preferredContainerId) score += 50
                if (preferredBounds != null && sRect.overlapsOrNear(preferredBounds, proximityPx)) score += 35

                if (score > bestScore) {
                    bestScore = score
                    matchedNode = node
                    matchedBounds = sRect
                    matchedLabel = combined.ifBlank { viewId.substringAfterLast('/') }
                }
            }
        }

        fun walk(node: AccessibilityNodeInfo, depth: Int, containerId: String) {
            if (depth > 24) return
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
        return NodeMatchOutcome(
            clickedViaPerformAction = clicked,
            matchedBounds = matchedBounds,
            matchedLabel = matchedLabel,
            targetPackage = pkg
        )
    }

    fun performTypeText(text: String, targetPackageHint: String = ""): ActionExecutionResult {
        val (root, _) = resolveTargetRootNode(targetPackageHint)
        if (root == null) return ActionExecutionResult.Failure("No active external window to type text")

        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root)
            ?: return ActionExecutionResult.Failure("No editable input field found")

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            ActionExecutionResult.Success(
                detail = "Typed '${text.take(24)}'",
                method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
                targetApp = root.packageName?.toString().orEmpty(),
                targetElement = "Editable Input"
            )
        } else {
            ActionExecutionResult.Failure("Target field rejected ACTION_SET_TEXT")
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 20) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
            val found = findFirstEditable(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun performScrollAction(forward: Boolean, targetPackageHint: String = ""): ActionExecutionResult {
        val (root, _) = resolveTargetRootNode(targetPackageHint)
        if (root == null) return ActionExecutionResult.Failure("No active window to scroll")
        val scrollable = findFirstScrollable(root)
            ?: return ActionExecutionResult.Failure("No scrollable container found")
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val ok = scrollable.performAction(action)
        return if (ok) {
            ActionExecutionResult.Success(
                detail = if (forward) "Scrolled forward" else "Scrolled backward",
                method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
                targetApp = root.packageName?.toString().orEmpty(),
                targetElement = "Scrollable Container"
            )
        } else {
            ActionExecutionResult.Failure("Scroll action rejected by container")
        }
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 20) return null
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

    override fun captureUiSnapshot(targetPackageHint: String): ScreenSnapshot {
        val service = SonicAccessibilityService.instance
        return service?.captureCurrentUiTree(targetPackageHint) ?: ScreenSnapshot(
            activePackageName = SonicAccessibilityService.lastExternalPackage.ifBlank { SonicAccessibilityService.lastEventPackage }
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

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchSwipeGesture(x1, y1, x2, y2, durationMs)
    }

    override suspend fun dragAndDrop(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdDurationMs: Long,
        dragDurationMs: Long
    ): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchDragAndDropGesture(x1, y1, x2, y2, holdDurationMs, dragDurationMs)
    }

    override suspend fun dispatchMultiTouch(strokes: List<TouchStrokeSpec>): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.dispatchMultiTouchStrokes(strokes)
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
        val service = SonicAccessibilityService.instance ?: return NodeMatchOutcome(false, null)
        return service.clickNodeMatching(
            query = query,
            resourceIdQuery = resourceIdQuery,
            caseSensitive = caseSensitive,
            preferButton = preferButton,
            preferredContainerId = preferredContainerId,
            preferredBounds = preferredBounds,
            proximityPx = proximityPx,
            targetPackageHint = targetPackageHint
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
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)

        val outcome = service.clickNodeMatching(
            query = query,
            resourceIdQuery = "",
            caseSensitive = caseSensitive,
            preferButton = preferButton,
            preferredContainerId = preferredContainerId,
            preferredBounds = preferredBounds,
            proximityPx = proximityPx,
            targetPackageHint = ""
        )
        if (outcome.clickedViaPerformAction) {
            return ActionExecutionResult.Success(
                detail = "Clicked UI node '$query'",
                method = ClickExecutionMethod.ACCESSIBILITY_NODE_CLICK,
                targetApp = outcome.targetPackage,
                targetElement = outcome.matchedLabel.ifBlank { query }
            )
        }
        val bounds = outcome.matchedBounds
        if (bounds != null) {
            return service.dispatchTapGesture(
                bounds.centerX,
                bounds.centerY,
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
        return if (ok) ActionExecutionResult.Success("Pressed Back", ClickExecutionMethod.SYSTEM_GESTURE)
        else ActionExecutionResult.Failure("System Back action failed")
    }

    override suspend fun scrollContainer(forward: Boolean): ActionExecutionResult {
        val service = SonicAccessibilityService.instance
            ?: return ActionExecutionResult.Failure("AccessibilityService is not enabled", recoverable = false)
        return service.performScrollAction(forward)
    }
}
