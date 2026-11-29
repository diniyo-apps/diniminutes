package com.diniyo.diniminutes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * Records the meeting in short parts (2 minutes each) as .m4a files.
 * Each part is saved as soon as it is finished, so a crash loses at most the last part.
 */
class RecorderService : Service() {

    data class RecState(
        val meetingId: String? = null,
        val startedAt: Long = 0L,
        val elapsedMs: Long = 0L,
        val chunks: Int = 0,
        val level: Float = 0f,   // 0..1, how loud the microphone hears right now
    )

    companion object {
        const val ACTION_START = "com.diniyo.diniminutes.START"
        const val ACTION_STOP = "com.diniyo.diniminutes.STOP"
        const val EXTRA_ID = "meeting_id"
        const val CHUNK_MS = 2 * 60 * 1000L
        private const val CHANNEL = "recording"
        private const val NOTIF_ID = 1

        val state = MutableStateFlow(RecState())

        fun start(ctx: Context, id: String) {
            state.value = RecState(meetingId = id, startedAt = System.currentTimeMillis())
            val i = Intent(ctx, RecorderService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ID, id)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RecorderService::class.java).setAction(ACTION_STOP))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var meeting: Meeting? = null
    private var chunkFile: File? = null
    private var chunkStartedAt = 0L
    private var chunkIndex = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var active = false
    private var failures = 0

    private val rotateRunnable = Runnable { rotate() }
    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!active) return
            val s = state.value
            state.value = s.copy(elapsedMs = System.currentTimeMillis() - s.startedAt)
            handler.postDelayed(this, 1000)
        }
    }

    private val levelRunnable = object : Runnable {
        override fun run() {
            if (!active) return
            val r = recorder
            if (r != null) {
                val amp = try { r.maxAmplitude } catch (e: Exception) { 0 }
                val lvl = Math.sqrt(amp / 32767.0).toFloat().coerceIn(0f, 1f)
                state.value = state.value.copy(level = lvl)
            }
            handler.postDelayed(this, 120)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val id = intent.getStringExtra(EXTRA_ID)
                if (id != null && !active) begin(id)
            }
            ACTION_STOP -> finishAndStop()
            else -> if (!active) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(id: String) {
        createChannel()
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } catch (e: Exception) {
            return fail("Could not start recording: ${e.message}")
        }
        val m = Store.load(id) ?: return fail("Meeting not found.")
        meeting = m
        m.recording = true
        Store.save(m)
        chunkIndex = m.chunks.size

        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "diniminutes:recording")
                .apply { acquire(4 * 60 * 60 * 1000L) }
        } catch (e: Exception) {
            // Recording still works without the wake lock.
        }

        active = true
        try {
            startChunk()
        } catch (e: Exception) {
            return fail("Could not start the microphone: ${e.message}")
        }
        handler.postDelayed(tickRunnable, 1000)
        handler.postDelayed(levelRunnable, 120)
    }

    private fun startChunk() {
        val m = meeting ?: return
        val f = File(Store.dir(m.id), String.format("chunk_%03d.m4a", chunkIndex))
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this)
        else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(48000)
            r.setOutputFile(f.absolutePath)
            r.setOnErrorListener { _, what, extra ->
                handler.post { onRecorderError("recorder error $what/$extra") }
            }
            r.prepare()
            r.start()
        } catch (e: Exception) {
            try { r.release() } catch (_: Exception) {}
            throw e
        }
        recorder = r
        chunkFile = f
        chunkStartedAt = System.currentTimeMillis()
        handler.removeCallbacks(rotateRunnable)
        handler.postDelayed(rotateRunnable, CHUNK_MS)
    }

    private fun finishChunk() {
        handler.removeCallbacks(rotateRunnable)
        val r = recorder ?: return
        val f = chunkFile
        val started = chunkStartedAt
        recorder = null
        chunkFile = null
        var ok = true
        try { r.stop() } catch (e: RuntimeException) { ok = false }
        try { r.release() } catch (_: Exception) {}
        val m = meeting
        if (f != null && m != null) {
            if (ok && f.exists() && f.length() > 2000) {
                m.chunks.add(Chunk(f.name, System.currentTimeMillis() - started))
                chunkIndex++
                Store.save(m)
                state.value = state.value.copy(chunks = m.chunks.size)
            } else {
                f.delete()
            }
        }
    }

    private fun rotate() {
        if (!active) return
        finishChunk()
        try {
            startChunk()
            failures = 0
        } catch (e: Exception) {
            onRecorderError(e.message ?: "unknown")
        }
    }

    // The microphone can be taken by a phone call or another app. Try again a few times.
    private fun onRecorderError(why: String) {
        if (!active) return
        finishChunk()
        failures++
        if (failures > 5) {
            fail("Recording stopped: $why")
            return
        }
        handler.postDelayed({
            if (!active) return@postDelayed
            try {
                startChunk()
            } catch (e: Exception) {
                onRecorderError(e.message ?: why)
            }
        }, 3000)
    }

    private fun fail(msg: String) {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
        finishAndStop()
    }

    private fun finishAndStop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        finishChunk()
        val m = meeting
        if (m != null) {
            if (m.chunks.isEmpty()) {
                Store.delete(m.id)
            } else {
                m.recording = false
                Store.save(m)
            }
        }
        meeting = null
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        state.value = RecState()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (active) finishAndStop()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("DiniMinutes is recording")
            .setContentText("Tap to open. Recording continues with the screen off.")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}
