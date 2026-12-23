package com.abd.cinematicengine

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
import androidx.core.content.ContextCompat

/**
 * Foreground keep-alive for long work (render, batch export, model download)
 * so leaving the app or locking the phone does not kill it. Standing rule:
 * every app works in the background. Android may still stop it under extreme
 * battery saving — the app shows Arabic battery guidance for that.
 */
class RenderKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(EXTRA_TEXT) ?: "عم نشتغل بالخلفية..."
        val progress = intent?.getFloatExtra(EXTRA_PROGRESS, -1f) ?: -1f
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "إخراج الفيديو",
                    NotificationManager.IMPORTANCE_LOW))
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("محرك الوثائقي العربي — شغل بالخلفية")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true).setOnlyAlertOnce(true)
            .apply {
                if (progress >= 0f) setProgress(100, (progress * 100).toInt(), progress <= 0f)
                else setProgress(0, 0, true)
            }
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            // If the system refuses FGS (rare), work continues in-process and
            // the in-app progress still shows; never crash the render for this.
            try { nm?.notify(NOTIF_ID, notif) } catch (e2: Exception) {}
        }
        return START_STICKY
    }

    companion object {
        private const val CHANNEL_ID = "render"
        private const val NOTIF_ID = 42
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PROGRESS = "progress"

        fun start(context: Context, text: String, progress: Float = -1f) {
            val intent = Intent(context, RenderKeepAliveService::class.java)
                .putExtra(EXTRA_TEXT, text).putExtra(EXTRA_PROGRESS, progress)
            try { ContextCompat.startForegroundService(context, intent) }
            catch (e: Exception) {}
        }

        fun stop(context: Context) {
            try { context.stopService(Intent(context, RenderKeepAliveService::class.java)) }
            catch (e: Exception) {}
            try {
                context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
            } catch (e: Exception) {}
        }
    }
}
