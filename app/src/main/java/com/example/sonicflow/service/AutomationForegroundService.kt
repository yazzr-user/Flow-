package com.example.sonicflow.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.sonicflow.SonicFlowApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AutomationForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "sonic_flow_automation"
        const val ALERT_CHANNEL_ID = "sonic_flow_alerts"
        const val NOTIFICATION_ID = 4001

        const val ACTION_START_WORKFLOW = "com.example.sonicflow.ACTION_START_WORKFLOW"
        const val ACTION_PAUSE = "com.example.sonicflow.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.sonicflow.ACTION_RESUME"
        const val ACTION_STOP = "com.example.sonicflow.ACTION_STOP"
        const val ACTION_EMERGENCY_STOP = "com.example.sonicflow.ACTION_EMERGENCY_STOP"
        const val EXTRA_WORKFLOW_ID = "extra_workflow_id"
        const val EXTRA_TEST_MODE = "extra_test_mode"

        fun startWorkflow(context: Context, workflowId: String, testMode: Boolean) {
            val intent = Intent(context, AutomationForegroundService::class.java).apply {
                action = ACTION_START_WORKFLOW
                putExtra(EXTRA_WORKFLOW_ID, workflowId)
                putExtra(EXTRA_TEST_MODE, testMode)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendControlAction(context: Context, action: String) {
            val intent = Intent(context, AutomationForegroundService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusObserverJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        startForegroundSafe("Sonic Flow Ready", "Standing by for automation")
        observeTelemetry()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = SonicFlowApp.container(this)
        when (intent?.action) {
            ACTION_START_WORKFLOW -> {
                val wfId = intent.getStringExtra(EXTRA_WORKFLOW_ID).orEmpty()
                val testMode = intent.getBooleanExtra(EXTRA_TEST_MODE, false)
                scope.launch {
                    val workflow = container.workflowRepository.getWorkflow(wfId)
                    if (workflow != null) {
                        container.flowEngine.startWorkflow(
                            workflow = workflow,
                            overrideTargetPackage = container.currentTargetPackage,
                            testMode = testMode
                        )
                    } else {
                        container.telemetryStore.log("ERROR", "Service", "Workflow '$wfId' not found")
                    }
                }
            }
            ACTION_PAUSE -> {
                container.flowEngine.pause()
                container.clickEngine.pause()
            }
            ACTION_RESUME -> {
                container.flowEngine.resume()
                container.clickEngine.resume()
            }
            ACTION_STOP -> {
                container.stopAllAutomation(isEmergency = false)
                stopForegroundCompat()
                stopSelf()
            }
            ACTION_EMERGENCY_STOP -> {
                container.stopAllAutomation(isEmergency = true)
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun observeTelemetry() {
        val container = SonicFlowApp.container(this)
        statusObserverJob?.cancel()
        statusObserverJob = scope.launch {
            container.telemetryStore.state.collect { st ->
                val title = "Sonic Flow • ${st.automationStatus.label}"
                val body = "${st.currentWorkflowName} | ${st.currentBlockLabel} | Clicks: ${st.clickCount}"
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(title, body))
            }
        }
    }

    private fun startForegroundSafe(title: String, body: String) {
        val notif = buildNotification(title, body)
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

    private fun buildNotification(title: String, body: String): Notification {
        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AutomationForegroundService::class.java).apply { action = ACTION_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AutomationForegroundService::class.java).apply { action = ACTION_EMERGENCY_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent)
            .addAction(0, "Pause", pauseIntent)
            .addAction(0, "Emergency Stop", stopIntent)
            .build()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Automation Engine",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows active Sonic Flow automation status and quick stop controls"
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Workflow Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications triggered by workflow Show Notification blocks"
                }
            )
        }
    }

    override fun onDestroy() {
        statusObserverJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
