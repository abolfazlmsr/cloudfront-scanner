package io.github.abolfazlmsr.cloudfrontscanner.service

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
import io.github.abolfazlmsr.cloudfrontscanner.MainActivity
import io.github.abolfazlmsr.cloudfrontscanner.R

/**
 * Keeps a scan alive in the background with a visible notification.
 * The engine itself lives in the ViewModel/process; this service only
 * provides the foreground lifecycle and pause/resume/stop actions.
 */
class ScanService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> ScanControl.listener?.onPause()
            ACTION_RESUME -> ScanControl.listener?.onResume()
            ACTION_STOP -> {
                ScanControl.listener?.onStop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: ""
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, buildNotification(text))
            }
            else -> {
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Scanning…"
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(
                        NOTIFICATION_ID, buildNotification(text),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, buildNotification(text))
                }
            }
        }
        return START_STICKY
    }

    private fun buildNotification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Scan", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun action(actionName: String, code: Int): PendingIntent =
            PendingIntent.getService(
                this, code,
                Intent(this, ScanService::class.java).setAction(actionName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("CloudFront Scanner")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Pause", action(ACTION_PAUSE, 1))
            .addAction(0, "Resume", action(ACTION_RESUME, 2))
            .addAction(0, "Stop", action(ACTION_STOP, 3))
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "scan"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_PAUSE = "io.github.abolfazlmsr.cloudfrontscanner.PAUSE"
        const val ACTION_RESUME = "io.github.abolfazlmsr.cloudfrontscanner.RESUME"
        const val ACTION_STOP = "io.github.abolfazlmsr.cloudfrontscanner.STOP"
        const val ACTION_UPDATE = "io.github.abolfazlmsr.cloudfrontscanner.UPDATE"
        const val EXTRA_TEXT = "text"

        fun start(context: Context, text: String) {
            val intent = Intent(context, ScanService::class.java)
                .putExtra(EXTRA_TEXT, text)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun update(context: Context, text: String) {
            // Notify directly: startService from the background is blocked
            // on modern Android even when the foreground service is running.
            val manager = context.getSystemService(NotificationManager::class.java)
            val openIntent = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("CloudFront Scanner")
                .setContentText(text)
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            runCatching { manager.notify(NOTIFICATION_ID, notification) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScanService::class.java))
        }
    }
}

object ScanControl {
    interface Listener {
        fun onPause()
        fun onResume()
        fun onStop()
    }
    @Volatile var listener: Listener? = null
}
