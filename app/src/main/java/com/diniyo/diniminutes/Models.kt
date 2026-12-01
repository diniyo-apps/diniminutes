package com.diniyo.diniminutes

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val NO_SPEECH = "[no speech]"

/** A screen to open, set when the user taps a notification. */
object Nav {
    val request = MutableStateFlow<String?>(null)
}

data class Chunk(val file: String, val durationMs: Long)

class Meeting(
    val id: String,
    var title: String,
    val createdAt: Long,
    var language: String,         // spoken language: "en" or "si"
    var minutesLanguage: String,  // minutes language: "en" or "si"
) {
    val chunks = mutableListOf<Chunk>()

    // model slug -> transcript text per chunk ("" = not done yet)
    val transcripts = linkedMapOf<String, MutableList<String>>()

    // model slug (or "minutes") -> cost in USD as reported by OpenRouter
    val costs = linkedMapOf<String, Double>()

    var selectedModel = ""
    var minutes = ""
    var minutesModel = ""
    var recording = false
    var template = "technical"
    val bookmarks = mutableListOf<Long>()   // ms from the start, marked while recording

    val totalMs: Long get() = chunks.sumOf { it.durationMs }

    fun doneCount(model: String): Int {
        val t = transcripts[model] ?: return 0
        var n = 0
        for (i in chunks.indices) if (i < t.size && t[i].isNotEmpty()) n++
        return n
    }

    fun isComplete(model: String): Boolean =
        chunks.isNotEmpty() && doneCount(model) == chunks.size

    fun totalCost(): Double = costs.values.sum()
}

private fun Meeting.toJson(): JSONObject {
    val o = JSONObject()
    o.put("id", id)
    o.put("title", title)
    o.put("createdAt", createdAt)
    o.put("language", language)
    o.put("minutesLanguage", minutesLanguage)
    val ca = JSONArray()
    for (c in chunks) {
        val co = JSONObject()
        co.put("file", c.file)
        co.put("durationMs", c.durationMs)
        ca.put(co)
    }
    o.put("chunks", ca)
    val to = JSONObject()
    for ((k, v) in transcripts) {
        val arr = JSONArray()
        for (s in v) arr.put(s)
        to.put(k, arr)
    }
    o.put("transcripts", to)
    val co2 = JSONObject()
    for ((k, v) in costs) co2.put(k, v)
    o.put("costs", co2)
    o.put("selectedModel", selectedModel)
    o.put("minutes", minutes)
    o.put("minutesModel", minutesModel)
    o.put("recording", recording)
    o.put("template", template)
    val ba = JSONArray()
    for (b in bookmarks) ba.put(b)
    o.put("bookmarks", ba)
    return o
}

private fun meetingFromJson(o: JSONObject): Meeting {
    val m = Meeting(
        o.getString("id"),
        o.optString("title"),
        o.optLong("createdAt"),
        o.optString("language", "en"),
        o.optString("minutesLanguage", "en"),
    )
    val ca = o.optJSONArray("chunks")
    if (ca != null) {
        for (i in 0 until ca.length()) {
            val c = ca.getJSONObject(i)
            m.chunks.add(Chunk(c.getString("file"), c.optLong("durationMs")))
        }
    }
    val to = o.optJSONObject("transcripts")
    if (to != null) {
        val keys = to.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = to.getJSONArray(k)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) list.add(arr.optString(i))
            m.transcripts[k] = list
        }
    }
    val co = o.optJSONObject("costs")
    if (co != null) {
        val keys = co.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            m.costs[k] = co.optDouble(k, 0.0)
        }
    }
    m.selectedModel = o.optString("selectedModel")
    m.minutes = o.optString("minutes")
    m.minutesModel = o.optString("minutesModel")
    m.recording = o.optBoolean("recording")
    m.template = o.optString("template", "technical")
    val ba = o.optJSONArray("bookmarks")
    if (ba != null) for (i in 0 until ba.length()) m.bookmarks.add(ba.optLong(i))
    return m
}

object Store {
    private lateinit var root: File

    // Bumped on every save/delete so the screens reload.
    val version = MutableStateFlow(0)

    fun init(ctx: Context) {
        if (this::root.isInitialized) return
        root = File(ctx.applicationContext.filesDir, "meetings").apply { mkdirs() }
        // A fresh process can't be recording, so clear stale flags left by a crash.
        for (m in list()) {
            if (m.recording) {
                m.recording = false
                save(m)
            }
        }
    }

    fun dir(id: String): File = File(root, id).apply { mkdirs() }

    fun create(title: String, language: String, minutesLanguage: String): Meeting {
        val now = System.currentTimeMillis()
        val m = Meeting(now.toString(), title, now, language, minutesLanguage)
        save(m)
        return m
    }

    @Synchronized
    fun save(m: Meeting) {
        val d = dir(m.id)
        val f = File(d, "meeting.json")
        val tmp = File(d, "meeting.json.tmp")
        tmp.writeText(m.toJson().toString())
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
        version.value = version.value + 1
    }

    @Synchronized
    fun load(id: String): Meeting? {
        val f = File(File(root, id), "meeting.json")
        if (!f.exists()) return null
        return try {
            meetingFromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            null
        }
    }

    fun list(): List<Meeting> {
        val dirs = root.listFiles() ?: return emptyList()
        return dirs.mapNotNull { load(it.name) }.sortedByDescending { it.createdAt }
    }

    fun delete(id: String) {
        File(root, id).deleteRecursively()
        version.value = version.value + 1
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("diniminutes", Context.MODE_PRIVATE)

    private fun get(k: String, d: String): String = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()

    // The key is stored encrypted. An old plain key from earlier versions is moved on first read.
    var apiKey: String
        get() {
            val enc = get("apiKeyEnc", "")
            if (enc.isNotEmpty()) return Secure.decrypt(enc) ?: ""
            val plain = get("apiKey", "")
            if (plain.isNotEmpty()) {
                val e = Secure.encrypt(plain)
                if (e != null) {
                    sp.edit().putString("apiKeyEnc", e).remove("apiKey").apply()
                }
            }
            return plain
        }
        set(v) {
            if (v.isEmpty()) {
                sp.edit().remove("apiKeyEnc").remove("apiKey").apply()
                return
            }
            val e = Secure.encrypt(v)
            if (e != null) sp.edit().putString("apiKeyEnc", e).remove("apiKey").apply()
            else sp.edit().putString("apiKey", v).remove("apiKeyEnc").apply()
        }

    var sttModel: String
        get() = get("sttModel", "openai/whisper-large-v3")
        set(v) = put("sttModel", v)

    var minutesModel: String
        get() = get("minutesModel", "anthropic/claude-sonnet-5.5")
        set(v) = put("minutesModel", v)

    var lastTemplate: String
        get() = get("lastTemplate", "technical")
        set(v) = put("lastTemplate", v)

    var vocabulary: String
        get() = get("vocabulary", "")
        set(v) = put("vocabulary", v)

    // True after "Test connection" confirmed the key works
    var keyVerified: Boolean
        get() = sp.getBoolean("keyVerified", false)
        set(v) = sp.edit().putBoolean("keyVerified", v).apply()

    var hideGettingStarted: Boolean
        get() = sp.getBoolean("hideGettingStarted", false)
        set(v) = sp.edit().putBoolean("hideGettingStarted", v).apply()

    // Recording stops by itself after this many hours (0 = never)
    var maxRecordingHours: Int
        get() = sp.getInt("maxRecordingHours", 3)
        set(v) = sp.edit().putInt("maxRecordingHours", v).apply()

    // "dark" (default), "light" or "system"
    var theme: String
        get() = get("theme", "dark")
        set(v) = put("theme", v)
}

// There is no free speech-to-text model on OpenRouter, but Whisper is very cheap
// (about $0.03 per hour of audio for large-v3).
val STT_PRESETS = listOf(
    "openai/whisper-large-v3",
    "openai/whisper-large-v3-turbo",
    "elevenlabs/scribe-v2",
    "google/chirp-3",
    "openai/gpt-4o-transcribe",
    "openai/gpt-4o-mini-transcribe",
)

// The first three are free models (slug ends with ":free").
val MINUTES_PRESETS = listOf(
    "google/gemma-4-31b-it:free",
    "google/gemma-4-26b-a4b-it:free",
    "nvidia/nemotron-3-ultra-550b-a55b:free",
    "anthropic/claude-sonnet-5.5",
    "anthropic/claude-fable-5.2",
)

fun isFree(slug: String): Boolean = slug.trim().endsWith(":free")

fun fmtTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%02d:%02d", m, sec)
}

fun fmtDate(ms: Long): String =
    SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(ms))

fun langName(code: String): String = when (code) {
    "si" -> "Sinhala"
    "auto" -> "Auto (mixed)"
    else -> "English"
}

fun shortModel(slug: String): String = slug.substringAfter("/")

fun fmtHours(ms: Long): String = String.format(Locale.US, "%.1f h", ms / 3600000.0)

fun fmtCost(usd: Double): String = String.format(Locale.US, "\$%.3f", usd)

/** Text around the first match, or null when the meeting does not contain the words. */
fun Meeting.searchHit(q: String): String? {
    val query = q.trim()
    if (query.isEmpty()) return null
    fun snippet(text: String): String? {
        val i = text.indexOf(query, ignoreCase = true)
        if (i < 0) return null
        val a = maxOf(0, i - 40)
        val b = minOf(text.length, i + query.length + 70)
        return (if (a > 0) "…" else "") + text.substring(a, b).replace('\n', ' ') + (if (b < text.length) "…" else "")
    }
    snippet(title)?.let { return it }
    snippet(minutes)?.let { return "Minutes: $it" }
    for (list in transcripts.values) {
        for (t in list) snippet(t)?.let { return "Transcript: $it" }
    }
    return null
}
