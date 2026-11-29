package com.diniyo.diniminutes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the app alive while a transcription or minutes job runs, so the screen can be locked.
 * The work itself runs in [Processor]; this service shows a progress notification,
 * a Cancel button, and a "ready" notification at the end.
 */
class ProcessingService : Service() {

    companion object {
        const val ACTION_CANCEL = "com.diniyo.diniminutes.CANCEL_JOB"
        private const val CH_WORK = "processing"
        private const val CH_DONE = "results"
        private const val NOTIF_WORK = 2
        private const val NOTIF_DONE = 3

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ProcessingService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var collector: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            Processor.cancel()
        }
        createChannels()
        try {
            ServiceCompat.startForeground(
                this, NOTIF_WORK, workNotification(Processor.progress.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (wakeLock == null) {
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "diniminutes:processing")
                    .apply { acquire(3 * 60 * 60 * 1000L) }
            } catch (e: Exception) {
                // Works without it, only less reliably with the screen off.
            }
        }

        if (collector?.isActive != true) {
            collector = scope.launch {
                Processor.progress.collect { p ->
                    if (p == null || !p.running) {
                        finish(p)
                    } else {
                        val nm = getSystemService(NotificationManager::class.java)
                        nm.notify(NOTIF_WORK, workNotification(p))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(p: Processor.Progress?) {
        if (p != null && p.message != "Cancelled") {
            val title = Store.load(p.meetingId)?.title ?: "DiniMinutes"
            val err = p.error
            val text = if (err != null) "Stopped: $err" else "${p.message}: $title"
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_DONE, doneNotification(p.meetingId, text))
        }
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_WORK, "Working", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Results", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openIntent(meetingId: String?, requestCode: Int): PendingIntent {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (meetingId != null) i.putExtra("route", "detail:$meetingId")
        return PendingIntent.getActivity(
            this, requestCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun workNotification(p: Processor.Progress?): Notification {
        val cancel = PendingIntent.getService(
            this, 4,
            Intent(this, ProcessingService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(this, CH_WORK)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("DiniMinutes is working")
            .setContentIntent(openIntent(p?.meetingId, 5))
            .addAction(0, "Cancel", cancel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (p != null) {
            b.setContentText(if (p.total > 0) "${p.message} ${p.done} of ${p.total}" else p.message)
            if (p.total > 0) b.setProgress(p.total, p.done, false) else b.setProgress(0, 0, true)
        }
        return b.build()
    }

    private fun doneNotification(meetingId: String, text: String): Notification =
        NotificationCompat.Builder(this, CH_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("DiniMinutes")
            .setContentText(text)
            .setContentIntent(openIntent(meetingId, 6))
            .setAutoCancel(true)
            .build()
}
