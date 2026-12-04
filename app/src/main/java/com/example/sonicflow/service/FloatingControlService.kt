package com.example.sonicflow.service

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.sonicflow.SonicFlowApp
import com.example.sonicflow.data.preferences.FloatingPanelConfig
import com.example.sonicflow.data.preferences.FloatingShape
import com.example.sonicflow.engine.debug.AutomationRunStatus
import com.example.sonicflow.engine.debug.DebugTelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingControlService : Service() {

    companion object {
        const val CHANNEL_ID = "sonic_flow_floating"
        const val NOTIFICATION_ID = 4003
        const val ACTION_SHOW = "com.example.sonicflow.FLOAT_SHOW"
        const val ACTION_HIDE = "com.example.sonicflow.FLOAT_HIDE"

        fun show(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingControlService::class.java).apply { action = ACTION_SHOW }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun hide(context: Context) {
            val intent = Intent(context, FloatingControlService::class.java).apply { action = ACTION_HIDE }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var overlayView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private lateinit var titleText: TextView
    private lateinit var telemetryText: TextView
    private lateinit var btnStartPause: TextView
    private lateinit var btnStop: TextView
    private lateinit var btnEmergencyStop: TextView
    private lateinit var buttonRow: LinearLayout

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForegroundSafe()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE || !Settings.canDrawOverlays(this)) {
            removeOverlay()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        if (overlayView == null) {
            createOverlay()
            observeState()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlay() {
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        val container = SonicFlowApp.container(this)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 280
        }
        layoutParams = params

        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        }

        titleText = TextView(this).apply {
            text = "SONIC FLOW"
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
        }

        telemetryText = TextView(this).apply {
            text = "Idle • 0 clicks • OCR: Idle"
            setTextColor(Color.parseColor("#B8C7E0"))
            textSize = 10f
            setPadding(0, (2 * dp).toInt(), 0, (6 * dp).toInt())
        }

        buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        btnStartPause = makeActionPill("Start", Color.parseColor("#00C896"), dp) {
            val st = container.telemetryStore.state.value
            when (st.automationStatus) {
                AutomationRunStatus.RUNNING -> container.pauseAll()
                AutomationRunStatus.PAUSED -> container.resumeAll()
                else -> container.startActiveWorkflow()
            }
        }

        btnStop = makeActionPill("Stop", Color.parseColor("#475569"), dp) {
            container.stopAllAutomation(isEmergency = false)
        }

        btnEmergencyStop = makeActionPill("E-STOP", Color.parseColor("#EF4444"), dp) {
            container.stopAllAutomation(isEmergency = true)
        }

        buttonRow.addView(btnStartPause)
        buttonRow.addView(btnStop)
        buttonRow.addView(btnEmergencyStop)

        root.addView(titleText)
        root.addView(telemetryText)
        root.addView(buttonRow)

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var isDragging = false

        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) isDragging = true
                    params.x = (startX + dx).coerceAtLeast(0)
                    params.y = (startY + dy).coerceAtLeast(40)
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        scope.launch {
                            container.preferencesRepository.updateFloatingConfig {
                                it.copy(posX = params.x, posY = params.y)
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }

        overlayView = root
        runCatching {
            wm.addView(root, params)
            container.telemetryStore.update { it.copy(floatingOverlayActive = true) }
        }
    }

    private fun makeActionPill(
        label: String,
        bgColor: Int,
        dp: Float,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 16 * dp
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (6 * dp).toInt()
            }
            layoutParams = lp
            setOnClickListener { onClick() }
        }
    }

    private fun observeState() {
        val container = SonicFlowApp.container(this)
        scope.launch {
            combine(
                container.telemetryStore.state,
                container.preferencesRepository.preferences
            ) { telemetry, prefs -> telemetry to prefs.floatingConfig }
                .collect { (telemetry, cfg) ->
                    applyOverlayUpdate(telemetry, cfg)
                }
        }
    }

    private fun applyOverlayUpdate(telemetry: DebugTelemetryState, cfg: FloatingPanelConfig) {
        val root = overlayView ?: return
        val dp = resources.displayMetrics.density
        val accentColors = listOf(
            Color.parseColor("#00E5FF"),
            Color.parseColor("#00E676"),
            Color.parseColor("#FFB300"),
            Color.parseColor("#FF5252")
        )
        val borderColor = accentColors[cfg.accentColorIndex.coerceIn(0, accentColors.lastIndex)]
        val radius = when (cfg.shape) {
            FloatingShape.PILL -> 36f * dp
            FloatingShape.ROUNDED_CARD -> 16f * dp
            FloatingShape.COMPACT_ORB -> 48f * dp
        }

        root.background = GradientDrawable().apply {
            setColor(Color.parseColor("#0F172A"))
            setStroke((1.5f * dp).toInt(), borderColor)
            cornerRadius = radius
        }
        root.alpha = cfg.opacity.coerceIn(0.35f, 1.0f)
        root.scaleX = cfg.scale.coerceIn(0.75f, 1.35f)
        root.scaleY = cfg.scale.coerceIn(0.75f, 1.35f)

        titleText.text = if (cfg.compactMode) {
            telemetry.automationStatus.label
        } else {
            "${telemetry.currentWorkflowName.take(18)} • ${telemetry.automationStatus.label}"
        }

        val speedText = if (telemetry.actualClickIntervalMs > 0) {
            "${telemetry.actualClickIntervalMs}ms"
        } else {
            "${telemetry.requestedClickIntervalMs}ms"
        }
        telemetryText.visibility = if (cfg.showTelemetry && !cfg.compactMode) View.VISIBLE else View.GONE
        telemetryText.text = "Speed: $speedText • OCR: ${telemetry.ocrStatus.label} • Clicks: ${telemetry.clickCount}"

        btnStartPause.visibility = if (cfg.showStartPause) View.VISIBLE else View.GONE
        btnStartPause.text = when (telemetry.automationStatus) {
            AutomationRunStatus.RUNNING -> "Pause"
            AutomationRunStatus.PAUSED -> "Resume"
            else -> "Start"
        }
        btnStop.visibility = if (cfg.showStop && !cfg.compactMode) View.VISIBLE else View.GONE
        btnEmergencyStop.visibility = if (cfg.showEmergencyStop) View.VISIBLE else View.GONE
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        overlayView = null
        SonicFlowApp.containerOrNull(this)?.telemetryStore?.update {
            it.copy(floatingOverlayActive = false)
        }
    }

    private fun startForegroundSafe() {
        val launchIntent = PendingIntent.getActivity(
            this,
            20,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Sonic Flow Floating Panel")
            .setContentText("Floating controls ready")
            .setOngoing(true)
            .setContentIntent(launchIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Floating Control Overlay",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    override fun onDestroy() {
        removeOverlay()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
