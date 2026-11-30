package com.diniyo.diniminutes

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class ModelKind { STT, CHAT }

data class ModelInfo(
    val id: String,
    val name: String,
    val vendor: String,
    val kind: ModelKind,
    val free: Boolean,
    val price: String,
    val note: String,
    val recommended: Boolean,
    val live: Boolean,   // true = confirmed in OpenRouter's live list
)

private class Curated(
    val id: String,
    val name: String,
    val perHour: Double?,      // speech-to-text price in USD per hour of audio, if known
    val note: String,
    val rec: Boolean = false,
    val priceText: String? = null,
) {
    fun price(): String = priceText ?: when {
        perHour == null -> "Paid"
        perHour < 0.1 -> String.format(Locale.US, "≈ \$%.3f / hour", perHour)
        else -> String.format(Locale.US, "≈ \$%.2f / hour", perHour)
    }
}

// Speech-to-text prices are the per-second prices OpenRouter listed, converted to per hour.
private val STT_CURATED = listOf(
    Curated("openai/whisper-large-v3", "Whisper Large V3", 0.0288, "99+ languages", rec = true),
    Curated("openai/whisper-large-v3-turbo", "Whisper Large V3 Turbo", 0.0108, "99+ languages, fastest", rec = true),
    Curated("elevenlabs/scribe-v2", "Scribe v2", 0.2196, "90+ languages, price from", rec = true),
    Curated("google/chirp-3", "Chirp 3", 0.9612, "24 main + 77 preview languages"),
    Curated("openai/gpt-transcribe", "GPT Transcribe", 0.27, "Language hints supported"),
    Curated("openai/gpt-4o-transcribe", "GPT-4o Transcribe", null, "Billed per token", priceText = "≈ \$0.36 / hour"),
    Curated("openai/gpt-4o-mini-transcribe", "GPT-4o Mini Transcribe", null, "Billed per token", priceText = "≈ \$0.18 / hour"),
    Curated("openai/whisper-1", "Whisper 1", 0.36, "50+ languages"),
    Curated("microsoft/mai-transcribe-2", "MAI-Transcribe 2", 0.10, "60 languages"),
    Curated("nvidia/nemotron-3.5-transcribe", "Nemotron 3.5 Transcribe", 0.0612, "40 languages"),
    Curated("qwen/qwen3-asr-1.7b", "Qwen3 ASR 1.7B", 0.0288, "30 languages"),
    Curated("deepgram/nova-3", "Nova-3", 0.2592, "Price from"),
    Curated("assemblyai/universal-3-5-pro", "Universal 3.5 Pro", 0.2988, "Price from"),
    Curated("mistralai/voxtral-small-transcribe-3-0", "Voxtral Small Transcribe 3", 0.2412, ""),
    Curated("x-ai/grok-stt-2.0", "Grok STT 2.0", 0.1008, ""),
    Curated("google/gemini-3.5-transcribe", "Gemini 3.5 Transcribe", null, "Billed per token", priceText = "\$2 in · \$12 out /1M"),
)

private val CHAT_CURATED = listOf(
    Curated("google/gemma-4-31b-it:free", "Gemma 4 31B", null, "262K context", rec = true, priceText = "Free"),
    Curated("google/gemma-4-26b-a4b-it:free", "Gemma 4 26B", null, "262K context", priceText = "Free"),
    Curated("nvidia/nemotron-3-ultra-550b-a55b:free", "Nemotron 3 Ultra", null, "1M context", priceText = "Free"),
    Curated("anthropic/claude-sonnet-5.5", "Claude Sonnet 5.5", null, "Strong writing and reasoning", rec = true),
    Curated("anthropic/claude-fable-5.2", "Claude Fable 5.2", null, "Most capable, costly", priceText = "\$8 in · \$40 out /1M"),
    Curated("openai/gpt-6.2-sol", "GPT-6.2 Sol", null, "", priceText = "\$2 in · \$10 out /1M"),
    Curated("google/gemini-4-carbon", "Gemini 4 Carbon", null, "", priceText = "\$2 in · \$10 out /1M"),
    Curated("deepseek/deepseek-v4.1-flash-1017", "DeepSeek V4.1 Flash", null, "Very cheap", priceText = "\$0.15 in · \$0.60 out /1M"),
)

private val VENDOR_NAMES = mapOf(
    "openai" to "OpenAI", "anthropic" to "Anthropic", "google" to "Google", "meta" to "Meta",
    "meta-llama" to "Meta", "mistralai" to "Mistral", "nvidia" to "NVIDIA", "elevenlabs" to "ElevenLabs",
    "deepgram" to "Deepgram", "assemblyai" to "AssemblyAI", "microsoft" to "Microsoft", "qwen" to "Qwen",
    "x-ai" to "xAI", "deepseek" to "DeepSeek", "fish-audio" to "Fish Audio", "moonshotai" to "Moonshot",
    "z-ai" to "Z.ai", "minimax" to "MiniMax", "baidu" to "Baidu", "tencent" to "Tencent", "liquid" to "Liquid",
    "cohere" to "Cohere", "perplexity" to "Perplexity", "amazon" to "Amazon", "groq" to "Groq",
)

fun vendorOf(id: String): String {
    val p = id.substringBefore("/", "other")
    return VENDOR_NAMES[p] ?: p.replaceFirstChar { it.uppercase() }
}

/**
 * The list of models you can pick from. It comes live from OpenRouter, so the names are always real,
 * and falls back to a built-in list when the phone is offline.
 */
object Catalog {
    data class State(
        val loading: Boolean = false,
        val live: Boolean = false,
        val error: String? = null,
        val fetchedAt: Long = 0L,
    )

    val stt = MutableStateFlow(STT_CURATED.map { toInfo(it, ModelKind.STT, false) })
    val chat = MutableStateFlow(CHAT_CURATED.map { toInfo(it, ModelKind.CHAT, false) })
    val state = MutableStateFlow(State())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var job: Job? = null
    private lateinit var cacheFile: File

    private const val STALE_MS = 12 * 60 * 60 * 1000L

    fun init(ctx: Context) {
        if (this::cacheFile.isInitialized) return
        cacheFile = File(ctx.applicationContext.filesDir, "catalog.json")
        try {
            if (cacheFile.exists()) {
                val o = JSONObject(cacheFile.readText())
                val s = readList(o.optJSONArray("stt"))
                val c = readList(o.optJSONArray("chat"))
                if (s.isNotEmpty()) stt.value = s
                if (c.isNotEmpty()) chat.value = c
                state.value = State(live = true, fetchedAt = o.optLong("fetchedAt"))
            }
        } catch (e: Exception) {
            // A broken cache is ignored; the built-in list is used.
        }
    }

    /** Refreshes in the background when the list is missing or old. */
    fun refresh(ctx: Context, force: Boolean = false) {
        if (job?.isActive == true) return
        val s = state.value
        val fresh = s.live && System.currentTimeMillis() - s.fetchedAt < STALE_MS
        if (!force && fresh) return
        val key = Prefs(ctx).apiKey.trim()
        job = scope.launch { fetch(key) }
    }

    /** Downloads both lists. Returns an error message, or null on success. */
    suspend fun fetch(key: String): String? = withContext(Dispatchers.IO) {
        state.value = state.value.copy(loading = true, error = null)
        var sttOk = false
        var chatOk = false
        var error: String? = null
        try {
            val j = OpenRouter.getJson("/models?output_modalities=transcription", key)
            val live = parse(j, ModelKind.STT)
            if (live.isNotEmpty()) {
                stt.value = mergeStt(live)
                sttOk = true
            }
        } catch (e: Exception) {
            error = e.message
        }
        try {
            val j = OpenRouter.getJson("/models", key)
            val live = parse(j, ModelKind.CHAT)
            if (live.isNotEmpty()) {
                chat.value = mergeChat(live)
                chatOk = true
            }
        } catch (e: Exception) {
            error = e.message
        }
        val ok = sttOk || chatOk
        if (ok) saveCache()
        state.value = State(
            loading = false,
            live = ok || state.value.live,
            error = if (ok) null else (error ?: "No models were returned."),
            fetchedAt = if (ok) System.currentTimeMillis() else state.value.fetchedAt,
        )
        if (ok) null else state.value.error
    }

    /** true = found in the live list, false = missing from it, null = could not be checked. */
    fun exists(kind: ModelKind, id: String): Boolean? {
        val live = (if (kind == ModelKind.STT) stt.value else chat.value).filter { it.live }
        if (live.isEmpty()) return null
        return live.any { it.id == id.trim() }
    }

    fun liveCount(): Int = stt.value.count { it.live } + chat.value.count { it.live }

    fun find(kind: ModelKind, id: String): ModelInfo? =
        (if (kind == ModelKind.STT) stt.value else chat.value).firstOrNull { it.id == id.trim() }

    // ---------------- parsing

    private fun strings(a: JSONArray?): List<String>? {
        if (a == null) return null
        val out = ArrayList<String>()
        for (i in 0 until a.length()) out.add(a.optString(i))
        return out
    }

    private fun looksLikeStt(id: String): Boolean {
        val s = id.lowercase()
        return listOf("whisper", "transcribe", "asr", "scribe", "parakeet", "stt").any { s.contains(it) }
    }

    private fun perMillion(v: Double): String = when {
        v >= 10 -> String.format(Locale.US, "\$%.0f", v)
        v >= 1 -> String.format(Locale.US, "\$%.2f", v)
        else -> String.format(Locale.US, "\$%.3f", v)
    }

    private fun parse(json: JSONObject, kind: ModelKind): List<ModelInfo> {
        val arr = json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<ModelInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty()) continue
            val arch = o.optJSONObject("architecture")
            val outs = strings(arch?.optJSONArray("output_modalities"))
            val ins = strings(arch?.optJSONArray("input_modalities"))
            val isStt = (outs != null && outs.contains("transcription")) || looksLikeStt(id)
            if (kind == ModelKind.STT) {
                if (!isStt) continue
            } else {
                if (isStt) continue
                if (outs != null && !outs.contains("text")) continue
                if (ins != null && !ins.contains("text")) continue
            }
            val rawName = o.optString("name").ifEmpty { id }
            val name = rawName.substringAfter(": ", rawName)
            val pr = o.optJSONObject("pricing")
            val pIn = pr?.optString("prompt")?.toDoubleOrNull()
            val pOut = pr?.optString("completion")?.toDoubleOrNull()
            var free = id.endsWith(":free")
            var price = ""
            var note = ""
            if (kind == ModelKind.CHAT) {
                if (pIn != null && pOut != null && pIn == 0.0 && pOut == 0.0) free = true
                price = when {
                    free -> "Free"
                    pIn != null && pOut != null && pIn >= 0 && pOut >= 0 ->
                        "${perMillion(pIn * 1_000_000)} in · ${perMillion(pOut * 1_000_000)} out /1M"
                    else -> "Varies"
                }
                val c = o.optLong("context_length")
                if (c >= 1_000_000) note = String.format(Locale.US, "%.1fM context", c / 1_000_000.0)
                else if (c > 0) note = "${c / 1000}K context"
            } else {
                price = if (free) "Free" else "See OpenRouter"
            }
            out.add(ModelInfo(id, name, vendorOf(id), kind, free, price, note, false, true))
        }
        return out
    }

    private fun toInfo(c: Curated, kind: ModelKind, live: Boolean): ModelInfo {
        val free = c.id.endsWith(":free")
        return ModelInfo(c.id, c.name, vendorOf(c.id), kind, free, if (free) "Free" else c.price(), c.note, c.rec, live)
    }

    private fun mergeStt(live: List<ModelInfo>): List<ModelInfo> {
        val map = LinkedHashMap<String, ModelInfo>()
        for (m in live) {
            val c = STT_CURATED.firstOrNull { it.id == m.id }
            map[m.id] = if (c != null) toInfo(c, ModelKind.STT, true) else m
        }
        for (c in STT_CURATED) if (!map.containsKey(c.id)) map[c.id] = toInfo(c, ModelKind.STT, false)
        return map.values.toList()
    }

    private fun mergeChat(live: List<ModelInfo>): List<ModelInfo> {
        val map = LinkedHashMap<String, ModelInfo>()
        for (m in live) {
            val c = CHAT_CURATED.firstOrNull { it.id == m.id }
            map[m.id] = if (c != null) m.copy(recommended = c.rec, note = c.note.ifEmpty { m.note }) else m
        }
        for (c in CHAT_CURATED) if (!map.containsKey(c.id)) map[c.id] = toInfo(c, ModelKind.CHAT, false)
        return map.values.toList()
    }

    // ---------------- cache

    private fun writeList(list: List<ModelInfo>): JSONArray {
        val a = JSONArray()
        for (m in list) {
            a.put(
                JSONObject()
                    .put("id", m.id).put("name", m.name).put("vendor", m.vendor)
                    .put("free", m.free).put("price", m.price).put("note", m.note)
                    .put("rec", m.recommended).put("live", m.live)
            )
        }
        return a
    }

    private fun readList(a: JSONArray?): List<ModelInfo> {
        if (a == null) return emptyList()
        val out = ArrayList<ModelInfo>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            out.add(
                ModelInfo(
                    o.getString("id"), o.optString("name"), o.optString("vendor"), ModelKind.CHAT,
                    o.optBoolean("free"), o.optString("price"), o.optString("note"),
                    o.optBoolean("rec"), o.optBoolean("live"),
                )
            )
        }
        return out
    }

    private fun saveCache() {
        try {
            val o = JSONObject()
                .put("fetchedAt", System.currentTimeMillis())
                .put("stt", writeList(stt.value))
                .put("chat", writeList(chat.value))
            cacheFile.writeText(o.toString())
        } catch (e: Exception) {
            // Not important.
        }
    }
}

// ---------------------------------------------------------------- Test connection

data class DiagLine(val status: Int, val title: String, val detail: String) // 1 ok, 0 warning, -1 problem

object Diagnostics {
    suspend fun run(ctx: Context): List<DiagLine> {
        val prefs = Prefs(ctx)
        val out = ArrayList<DiagLine>()
        val key = prefs.apiKey.trim()
        if (key.isEmpty()) {
            prefs.keyVerified = false
            out.add(DiagLine(-1, "No API key", "Paste your OpenRouter key above, then test again."))
            return out
        }

        var freeRemaining: Int? = null
        try {
            val k = OpenRouter.keyInfo(key)
            val parts = ArrayList<String>()
            parts.add("Used ${fmtCost(k.usage)}")
            if (k.limitRemaining != null) parts.add("${fmtCost(k.limitRemaining)} left of this key's limit")
            else parts.add("No spending limit on this key")
            val fu = k.freeUsed
            val fl = k.freeLimit
            if (fu != null && fl != null) parts.add("Free models: $fu of $fl requests used today")
            freeRemaining = k.freeRemaining
            out.add(DiagLine(1, "API key works", parts.joinToString("\n")))
            prefs.keyVerified = true
        } catch (e: OpenRouter.ApiException) {
            prefs.keyVerified = false
            out.add(DiagLine(-1, "API key problem", e.message ?: "OpenRouter did not accept the key."))
        } catch (e: Exception) {
            prefs.keyVerified = false
            out.add(DiagLine(-1, "Cannot reach OpenRouter", "Check your internet connection and try again."))
            return out
        }

        val bal = OpenRouter.balance(key)
        if (bal != null) {
            val st = if (bal < 0.5) 0 else 1
            val msg = if (bal < 0.5) "Low. Add credit for transcription." else "Enough for many meetings."
            out.add(DiagLine(st, "Credit balance: ${fmtCost(bal)}", msg))
        }

        val err = Catalog.fetch(key)
        if (err == null) {
            out.add(DiagLine(1, "Model list loaded", "${Catalog.liveCount()} models found on OpenRouter."))
        } else {
            out.add(DiagLine(0, "Could not load the model list", err))
        }

        val checks = listOf(
            Triple("Transcription model", ModelKind.STT, prefs.sttModel),
            Triple("Minutes model", ModelKind.CHAT, prefs.minutesModel),
        )
        for ((label, kind, id) in checks) {
            val name = Catalog.find(kind, id)?.name ?: id
            when (Catalog.exists(kind, id)) {
                true -> out.add(DiagLine(1, "$label found", "$name ($id)"))
                false -> out.add(DiagLine(-1, "$label not found", "\"$id\" is not in OpenRouter's list. Pick another one."))
                null -> out.add(DiagLine(0, "$label not checked", "The model list is not available yet."))
            }
        }

        val fr = freeRemaining
        if (fr != null && fr <= 5 && (isFree(prefs.minutesModel))) {
            out.add(DiagLine(0, "Few free requests left today", "Only $fr left. They reset daily."))
        }
        return out
    }
}
