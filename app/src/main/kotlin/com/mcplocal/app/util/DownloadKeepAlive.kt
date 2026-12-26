package com.mcplocal.app.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the process alive while a multi-GB model download runs and the user has switched to
 * another app. Without it Android may freeze or kill the cached process mid-download (the
 * partial file is resumable, but the user comes back to a stalled download).
 *
 * Usage (reference-counted, safe to nest): call [acquire] when a download starts — from the
 * foreground, i.e. from the user's tap — and [release] in a `finally` when it ends. Best effort:
 * if the system refuses to start the service the download simply continues unprotected.
 *
 * Type `dataSync`: since Android 15 the system gives it 6 h per 24 h and then calls
 * [DownloadKeepAliveService.onTimeout], which stops the service (the download itself keeps
 * going until the OS reclaims the process). Opening the app resets that budget.
 */
object DownloadKeepAlive {

    private val holders = AtomicInteger(0)

    fun acquire(context: Context, text: String = "Downloading model…") {
        if (holders.getAndIncrement() > 0) return
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DownloadKeepAliveService::class.java)
                    .putExtra(DownloadKeepAliveService.EXTRA_TEXT, text),
            )
        } catch (t: Exception) {
            // ForegroundServiceStartNotAllowedException when called from the background, etc.
            Log.w("DownloadKeepAlive", "Could not start keep-alive service", t)
        }
    }

    fun release(context: Context) {
        if (holders.updateAndGet { if (it > 0) it - 1 else 0 } == 0) {
            context.stopService(Intent(context, DownloadKeepAliveService::class.java))
        }
    }
}

class DownloadKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Downloading model…"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW),
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Bivvy")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (t: Exception) {
            Log.w("DownloadKeepAlive", "startForeground refused", t)
            stopSelf()
        }
        // Not sticky: if the process dies the download is gone too; a restarted empty service would be pointless.
        return START_NOT_STICKY
    }

    /** Android 15+: the dataSync budget ran out. Must stop promptly or the system throws. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w("DownloadKeepAlive", "Foreground service time limit reached; stopping")
        stopSelf()
    }

    companion object {
        const val EXTRA_TEXT = "text"
        private const val CHANNEL_ID = "model_downloads"
        private const val NOTIFICATION_ID = 4101
    }
}
