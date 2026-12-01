package com.diniyo.diniminutes

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Brings an existing audio file (for example a Samsung call recording) into the app.
 * The file is cut into 2-minute parts without re-encoding. Only AAC audio (.m4a, .aac in MP4) is supported.
 */
object Importer {
    private const val CHUNK_US = 2 * 60 * 1000L * 1000L

    class Result(val id: String?, val error: String?)

    fun import(ctx: Context, uri: Uri, title: String, language: String, minutesLanguage: String): Result {
        val ex = MediaExtractor()
        var created: Meeting? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) { track = i; break }
            }
            if (track < 0) return Result(null, "No audio found in this file.")
            val format = ex.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime != "audio/mp4a-latm") {
                return Result(null, "This file type is not supported yet. Use an .m4a (AAC) recording.")
            }
            ex.selectTrack(track)

            val m = Store.create(title, language, minutesLanguage)
            created = m
            val dir = Store.dir(m.id)
            val buf = ByteBuffer.allocate(1 shl 20)
            val info = MediaCodec.BufferInfo()

            var muxer: MediaMuxer? = null
            var muxTrack = 0
            var file: File? = null
            var chunkStart = 0L
            var lastT = 0L
            var index = 0

            fun closeChunk() {
                val mx = muxer ?: return
                val f = file ?: return
                try { mx.stop() } catch (_: Exception) {}
                try { mx.release() } catch (_: Exception) {}
                muxer = null
                val ms = maxOf(1000L, (lastT - chunkStart) / 1000L + 25L)
                if (f.exists() && f.length() > 500) m.chunks.add(Chunk(f.name, ms)) else f.delete()
            }

            while (true) {
                buf.clear()
                val size = ex.readSampleData(buf, 0)
                if (size < 0) break
                val t = ex.sampleTime
                if (muxer != null && t - chunkStart >= CHUNK_US) closeChunk()
                if (muxer == null) {
                    val f = File(dir, String.format("chunk_%03d.m4a", index++))
                    file = f
                    val mx = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    muxTrack = mx.addTrack(format)
                    mx.start()
                    muxer = mx
                    chunkStart = t
                }
                info.set(0, size, t - chunkStart, ex.sampleFlags)
                muxer!!.writeSampleData(muxTrack, buf, info)
                lastT = t
                ex.advance()
            }
            closeChunk()

            if (m.chunks.isEmpty()) {
                Store.delete(m.id)
                return Result(null, "Could not read any audio from this file.")
            }
            Store.save(m)
            return Result(m.id, null)
        } catch (e: Exception) {
            created?.let { Store.delete(it.id) }
            return Result(null, "Could not import this file: " + (e.message ?: e.toString()))
        } finally {
            try { ex.release() } catch (_: Exception) {}
        }
    }
}
