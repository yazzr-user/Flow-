package com.example.sonicflow.service

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.sonicflow.SonicFlowApp

class ScreenCaptureService : Service() {

    companion object {
        const val CHANNEL_ID = "sonic_flow_capture"
        const val NOTIFICATION_ID = 4002
        const val ACTION_START_CAPTURE = "com.example.sonicflow.ACTION_START_CAPTURE"
        const val ACTION_STOP_CAPTURE = "com.example.sonicflow.ACTION_STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun startWithConsent(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START_CAPTURE
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = SonicFlowApp.container(this)
        when (intent?.action) {
            ACTION_START_CAPTURE -> {
                startForegroundMediaProjection()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && data != null) {
                    val mpm = getSystemService(MediaProjectionManager::class.java)
                    val projection = mpm?.getMediaProjection(resultCode, data)
                    if (projection != null) {
                        container.screenMonitoringEngine.attachMediaProjection(projection)
                        container.screenMonitoringEngine.startContinuousOcrMonitoring()
                    } else {
                        container.telemetryStore.log("ERROR", "CaptureService", "Failed to obtain MediaProjection token")
                        stopSelf()
                    }
                } else {
                    container.telemetryStore.log("WARN", "CaptureService", "Screen capture consent not granted")
                    stopSelf()
                }
            }
            ACTION_STOP_CAPTURE -> {
                container.screenMonitoringEngine.releaseMediaProjection()
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundMediaProjection() {
        val launchIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP_CAPTURE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Sonic Flow OCR Capture")
            .setContentText("Screen capture active for on-device ML Kit OCR")
            .setOngoing(true)
            .setContentIntent(launchIntent)
            .addAction(0, "Stop Capture", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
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
                    "OCR Screen Capture",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Active while Sonic Flow OCR reads user-authorized screen frames"
                }
            )
        }
    }

    override fun onDestroy() {
        SonicFlowApp.containerOrNull(this)?.screenMonitoringEngine?.releaseMediaProjection()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
