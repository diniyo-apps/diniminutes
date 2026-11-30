package com.diniyo.diniminutes

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File

/**
 * Runs transcription and minutes in the background of the app.
 * Every finished part is saved, so "Resume" continues where it stopped.
 */
object Processor {
    data class Progress(
        val meetingId: String,
        val message: String,
        val done: Int = 0,
        val total: Int = 0,
        val error: String? = null,
        val running: Boolean = true,
    )

    val progress = MutableStateFlow<Progress?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var job: Job? = null

    /** Stops the running job. Finished parts stay saved, so it can be resumed. */
    fun cancel() {
        val j = job
        if (j?.isActive == true) {
            val id = progress.value?.meetingId ?: ""
            j.cancel()
            progress.value = Progress(id, "Cancelled", running = false)
        }
    }

    private fun startJob(ctx: Context, id: String, block: suspend () -> Unit) {
        if (job?.isActive == true) return
        progress.value = Progress(id, "Starting")
        try {
            ProcessingService.start(ctx)
        } catch (e: Exception) {
            // Without the service the job still runs, but only while the app is open.
        }
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                progress.value = Progress(id, "Stopped", error = e.message ?: e.toString(), running = false)
            }
        }
    }

    private fun fail(id: String, msg: String) {
        progress.value = Progress(id, "", error = msg, running = false)
    }

    // ---------- Transcription ----------

    fun transcribe(ctx: Context, id: String, model: String, restart: Boolean) {
        val app = ctx.applicationContext
        startJob(app, id) { runTranscribe(app, id, model, restart) }
    }

    private suspend fun runTranscribe(ctx: Context, id: String, model: String, restart: Boolean) {
        val prefs = Prefs(ctx)
        val key = prefs.apiKey
        if (key.isBlank()) return fail(id, "Add your OpenRouter key in Settings first.")
        if (model.isBlank()) return fail(id, "Type a transcription model name first.")
        val m = Store.load(id) ?: return fail(id, "Meeting not found.")
        if (m.chunks.isEmpty()) return fail(id, "This meeting has no audio.")

        val list: MutableList<String>
        if (restart) {
            list = mutableListOf()
            m.transcripts[model] = list
            m.costs.remove(model)
        } else {
            list = m.transcripts.getOrPut(model) { mutableListOf() }
        }
        while (list.size < m.chunks.size) list.add("")

        val vocab = prefs.vocabulary.trim()
        val prompt = if (vocab.isBlank()) "" else "Expected vocabulary: $vocab"
        val dir = Store.dir(id)
        val total = m.chunks.size
        val todo = m.chunks.indices.filter { list[it].isEmpty() }
        var done = total - todo.size

        progress.value = Progress(id, "Transcribing", done, total)

        val sem = Semaphore(3)
        val lock = Mutex()
        coroutineScope {
            todo.map { i ->
                async {
                    sem.withPermit {
                        val r = withRetry {
                            OpenRouter.transcribe(key, model, File(dir, m.chunks[i].file), m.language, prompt)
                        }
                        lock.withLock {
                            list[i] = r.text.trim().ifEmpty { NO_SPEECH }
                            m.costs[model] = (m.costs[model] ?: 0.0) + r.cost
                            m.selectedModel = model
                            Store.save(m)
                            done++
                            progress.value = Progress(id, "Transcribing", done, total)
                        }
                    }
                }
            }.awaitAll()
        }

        m.selectedModel = model
        Store.save(m)
        progress.value = Progress(id, "Transcript ready", total, total, running = false)
    }

    // ---------- Minutes ----------

    fun makeMinutes(ctx: Context, id: String, model: String) {
        val app = ctx.applicationContext
        startJob(app, id) { runMinutes(app, id, model) }
    }

    private fun transcriptLines(m: Meeting, tr: List<String>): List<String> {
        var t = 0L
        val out = mutableListOf<String>()
        for ((i, c) in m.chunks.withIndex()) {
            out.add("[${fmtTime(t)}] ${tr.getOrElse(i) { "" }}")
            t += c.durationMs
        }
        return out
    }

    private fun minutesSystem(lang: String, vocab: String, t: Template, marks: String): String = """
You write meeting minutes from an automatic speech-to-text transcript.
The transcript has errors, especially for Sinhala, names and technical terms.
${t.about}

Rules:
- Use only what is in the transcript. Never invent people, decisions, numbers, dates or owners.
- If a part is unclear or garbled, write [unclear] instead of guessing. Correct a word only when the context makes it obvious.
- Speakers are not labelled. Do not attribute statements to a person unless the transcript names them.
- Keep the [mm:ss] time marks next to key points so the reader can replay the audio.
- Write the minutes in $lang. Keep technical terms, system and product names, acronyms, versions and numbers exactly as spoken, in English letters, even when writing in Sinhala.
- Plain text only. No Markdown symbols except "-" for bullet points. Put each section title in CAPITAL LETTERS on its own line.

Sections, in this order:
${t.sections}
If a section has nothing, write "None noted."
${if (vocab.isNotBlank()) "\nExpected names and terms: $vocab" else ""}
${if (marks.isNotBlank()) "\nThe user bookmarked these moments as important: $marks. Add a final section BOOKMARKED MOMENTS that says what was discussed around each one." else ""}
""".trim()

    private fun partSystem(lang: String, vocab: String): String = """
You receive one part of an automatic meeting transcript. It has recognition errors.
Write detailed notes in $lang: key points, technical details, decisions, action items and risks, each with the [mm:ss] time mark.
Keep technical terms, system names, acronyms and numbers in English letters.
Use only what is in the text. Write [unclear] for garbled parts. Do not invent anything. Plain text, "-" for bullets.
${if (vocab.isNotBlank()) "Expected names and terms: $vocab" else ""}
""".trim()

    private suspend fun runMinutes(ctx: Context, id: String, modelName: String) {
        val prefs = Prefs(ctx)
        val key = prefs.apiKey
        if (key.isBlank()) return fail(id, "Add your OpenRouter key in Settings first.")
        val m = Store.load(id) ?: return fail(id, "Meeting not found.")
        val tm = m.selectedModel
        val tr = m.transcripts[tm]
        if (tr == null || !m.isComplete(tm)) return fail(id, "Finish the transcript first.")

        val model = modelName.trim()
        if (model.isBlank()) return fail(id, "Choose a minutes model first.")
        val lang = if (m.minutesLanguage == "si") "Sinhala (සිංහල)" else "English"
        val vocab = prefs.vocabulary.trim()
        val lines = transcriptLines(m, tr)
        val tpl = templateById(m.template)
        val marks = m.bookmarks.sorted().joinToString(", ") { "[" + fmtTime(it) + "]" }
        val header = "Meeting: ${m.title}\nDate: ${fmtDate(m.createdAt)}\n\n"

        progress.value = Progress(id, "Writing minutes", 0, 1)

        val result: ApiResult
        val totalChars = lines.sumOf { it.length }
        if (totalChars <= 60_000) {
            val user = header + "TRANSCRIPT:\n" + lines.joinToString("\n\n")
            result = withRetry { OpenRouter.chat(key, model, minutesSystem(lang, vocab, tpl, marks), user) }
        } else {
            // Long meeting: take notes part by part, then merge the notes.
            val groups = mutableListOf<String>()
            var cur = StringBuilder()
            for (l in lines) {
                if (cur.isNotEmpty() && cur.length + l.length > 40_000) {
                    groups.add(cur.toString())
                    cur = StringBuilder()
                }
                cur.append(l).append("\n\n")
            }
            if (cur.isNotEmpty()) groups.add(cur.toString())

            val notes = mutableListOf<String>()
            var cost = 0.0
            for ((gi, g) in groups.withIndex()) {
                progress.value = Progress(id, "Writing minutes", gi, groups.size + 1)
                val r = withRetry { OpenRouter.chat(key, model, partSystem(lang, vocab), g) }
                notes.add(r.text)
                cost += r.cost
            }
            progress.value = Progress(id, "Writing minutes", groups.size, groups.size + 1)
            val user = header + "NOTES FROM EACH PART OF THE MEETING, IN ORDER:\n" +
                notes.joinToString("\n\n---\n\n")
            val fin = withRetry { OpenRouter.chat(key, model, minutesSystem(lang, vocab, tpl, marks), user) }
            result = ApiResult(fin.text, cost + fin.cost)
        }

        m.minutes = result.text.trim()
        m.minutesModel = model
        m.costs["minutes"] = (m.costs["minutes"] ?: 0.0) + result.cost
        Store.save(m)
        progress.value = Progress(id, "Minutes ready", 1, 1, running = false)
    }

    // ---------- Helpers ----------

    private suspend fun <T> withRetry(block: suspend () -> T): T {
        for (attempt in 1..4) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val clientError = e is OpenRouter.ApiException &&
                    e.code in 400..499 && e.code != 429 && e.code != 408
                if (clientError || attempt == 4) throw e
                // Free models answer 429 often: wait longer before trying again.
                val tooBusy = e is OpenRouter.ApiException && e.code == 429
                delay((if (tooBusy) 6000L else 2000L) * attempt)
            }
        }
        throw IllegalStateException("unreachable")
    }
}
