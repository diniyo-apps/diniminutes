@file:OptIn(ExperimentalMaterial3Api::class)

package com.diniyo.diniminutes

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        setContent { DiniTheme { App() } }
    }
}

@Composable
fun DiniTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(ctx) else lightColorScheme()
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun App() {
    var route by rememberSaveable { mutableStateOf("home") }
    val go: (String) -> Unit = { route = it }

    BackHandler(enabled = route != "home" && !route.startsWith("rec:")) { route = "home" }

    when {
        route == "new" -> NewScreen(go)
        route == "settings" -> SettingsScreen(go)
        route.startsWith("rec:") -> RecordingScreen(route.removePrefix("rec:"), go)
        route.startsWith("detail:") -> DetailScreen(route.removePrefix("detail:"), go)
        else -> HomeScreen(go)
    }
}

// ---------------------------------------------------------------- Home

@Composable
fun HomeScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val ver by Store.version.collectAsState()
    val meetings = remember(ver) { Store.list() }
    val rec by RecorderService.state.collectAsState()
    val hasKey = remember { Prefs(ctx).apiKey.isNotBlank() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DiniMinutes") },
                actions = {
                    IconButton(onClick = { go("settings") }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            if (rec.meetingId == null) {
                ExtendedFloatingActionButton(onClick = { go("new") }) { Text("New meeting") }
            }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val recId = rec.meetingId
            if (recId != null) {
                item {
                    Card(
                        onClick = { go("rec:$recId") },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Recording in progress. Tap to open.", Modifier.padding(16.dp))
                    }
                }
            }
            if (!hasKey) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Add your OpenRouter key in Settings to transcribe meetings.")
                            TextButton(onClick = { go("settings") }) { Text("Open Settings") }
                        }
                    }
                }
            }
            if (meetings.isEmpty()) {
                item { Text("No meetings yet. Tap New meeting to start.", Modifier.padding(8.dp)) }
            }
            items(meetings, key = { it.id }) { m ->
                val status = when {
                    m.recording -> "Recording"
                    m.minutes.isNotBlank() -> "Minutes ready"
                    m.isComplete(m.selectedModel) -> "Transcript ready"
                    else -> "Not transcribed yet"
                }
                Card(onClick = { go("detail:${m.id}") }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(m.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${fmtDate(m.createdAt)}  ·  ${fmtTime(m.totalMs)}  ·  ${langName(m.language)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(status, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- New meeting

@Composable
fun LangPicker(label: String, value: String, onChange: (String) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = value == "en", onClick = { onChange("en") }, label = { Text("English") })
            FilterChip(selected = value == "si", onClick = { onChange("si") }, label = { Text("Sinhala (සිංහල)") })
        }
    }
}

@Composable
fun NewScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    var title by rememberSaveable { mutableStateOf("Meeting " + fmtDate(System.currentTimeMillis())) }
    var lang by rememberSaveable { mutableStateOf("en") }
    var minLang by rememberSaveable { mutableStateOf("en") }

    fun begin() {
        val m = Store.create(title.trim().ifEmpty { "Meeting" }, lang, minLang)
        RecorderService.start(ctx, m.id)
        go("rec:${m.id}")
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true) begin()
        else Toast.makeText(ctx, "The microphone permission is needed to record.", Toast.LENGTH_LONG).show()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New meeting") },
                navigationIcon = {
                    IconButton(onClick = { go("home") }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            LangPicker("Language spoken in this meeting", lang) { lang = it }
            LangPicker("Language for the minutes", minLang) { minLang = it }
            Text(
                "Tip: pick ONE spoken language per meeting. It is more accurate than auto-detect. " +
                    "Put the phone in the middle of the table, close to the speakers.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        begin()
                    } else {
                        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
                        launcher.launch(perms.toTypedArray())
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start recording") }
        }
    }
}

// ---------------------------------------------------------------- Recording

@Composable
fun RecordingScreen(id: String, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val st by RecorderService.state.collectAsState()

    // The service clears the state when it has finished saving.
    LaunchedEffect(st.meetingId) {
        if (st.meetingId == null) go(if (Store.load(id) != null) "detail:$id" else "home")
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Recording") }) }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(fmtTime(st.elapsedMs), style = MaterialTheme.typography.displayLarge)
            Spacer(Modifier.height(12.dp))
            Text("${st.chunks} parts saved safely (a new part every 2 minutes)")
            Spacer(Modifier.height(8.dp))
            Text(
                "You can lock the screen. Keep the phone near the speakers and plugged in. " +
                    "Do Not Disturb stops calls from interrupting.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = { RecorderService.stop(ctx) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text("Stop and save") }
        }
    }
}

// ---------------------------------------------------------------- Meeting detail

@Composable
fun DetailScreen(id: String, go: (String) -> Unit) {
    val ver by Store.version.collectAsState()
    val m = remember(ver) { Store.load(id) }
    if (m == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Meeting") },
                    navigationIcon = {
                        IconButton(onClick = { go("home") }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { pad -> Text("Meeting not found.", Modifier.padding(pad).padding(16.dp)) }
    } else {
        DetailContent(m, go)
    }
}

@Composable
fun ModelChips(current: String, onPick: (String) -> Unit, enabled: Boolean = true) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (p in STT_PRESETS) {
            FilterChip(
                selected = current == p,
                onClick = { onPick(p) },
                enabled = enabled,
                label = { Text(shortModel(p)) },
            )
        }
    }
}

@Composable
fun DetailContent(m: Meeting, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val prog by Processor.progress.collectAsState()
    val myProg = prog?.takeIf { it.meetingId == m.id }
    val anyRunning = prog?.running == true
    val busy = myProg?.running == true

    var sttModel by rememberSaveable { mutableStateOf(m.selectedModel.ifEmpty { prefs.sttModel }) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf(-1) }
    var editText by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(-1) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { player.value?.release() } }

    fun togglePlay(i: Int) {
        val wasPlaying = playing == i
        player.value?.release()
        player.value = null
        playing = -1
        if (wasPlaying) return
        try {
            val mp = MediaPlayer()
            mp.setDataSource(File(Store.dir(m.id), m.chunks[i].file).absolutePath)
            mp.prepare()
            mp.setOnCompletionListener {
                it.release()
                player.value = null
                playing = -1
            }
            mp.start()
            player.value = mp
            playing = i
        } catch (e: Exception) {
            Toast.makeText(ctx, "Could not play this part.", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(m.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { go("home") }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete meeting")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "${fmtDate(m.createdAt)}  ·  ${fmtTime(m.totalMs)}  ·  ${m.chunks.size} parts\n" +
                    "Spoken: ${langName(m.language)}  ·  Minutes: ${langName(m.minutesLanguage)}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (m.totalCost() > 0) {
                Text(
                    "Spent on this meeting: ${fmtCost(m.totalCost())} (as reported by OpenRouter)",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (m.recording) {
                Text("This meeting is still recording.", color = MaterialTheme.colorScheme.error)
            }

            // ---- 1. Transcribe
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Transcribe", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = sttModel,
                        onValueChange = { sttModel = it },
                        label = { Text("Transcription model") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ModelChips(sttModel, { sttModel = it }, enabled = !busy)

                    val model = sttModel.trim()
                    val done = m.doneCount(model)
                    val label = when {
                        m.isComplete(model) -> "Run again with this model"
                        done > 0 -> "Resume ($done of ${m.chunks.size} done)"
                        else -> "Transcribe"
                    }
                    Button(
                        onClick = { Processor.transcribe(ctx, m.id, model, restart = m.isComplete(model)) },
                        enabled = !anyRunning && !m.recording && m.chunks.isNotEmpty() && model.isNotEmpty(),
                    ) { Text(label) }

                    if (busy && myProg != null) {
                        val f = if (myProg.total > 0) myProg.done.toFloat() / myProg.total else 0f
                        LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${myProg.message} ${myProg.done}/${myProg.total}. Keep the app open.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val errText = myProg?.error
                    if (errText != null) {
                        Text(errText, color = MaterialTheme.colorScheme.error)
                        Text(
                            "Finished parts are kept. Tap Resume to continue.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    val tried = m.transcripts.keys.filter { m.doneCount(it) > 0 }
                    if (tried.isNotEmpty()) {
                        Text("Transcripts to compare (tap to use one):", style = MaterialTheme.typography.labelLarge)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (t in tried) {
                                val cost = m.costs[t]?.let { "  ${fmtCost(it)}" } ?: ""
                                val partial = if (m.isComplete(t)) "" else " (partial)"
                                FilterChip(
                                    selected = m.selectedModel == t,
                                    onClick = {
                                        m.selectedModel = t
                                        Store.save(m)
                                    },
                                    enabled = !busy,
                                    label = { Text(shortModel(t) + partial + cost) },
                                )
                            }
                        }
                    }
                }
            }

            // ---- 2. Minutes
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Minutes", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Written from the selected transcript with ${prefs.minutesModel}.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = { Processor.makeMinutes(ctx, m.id) },
                        enabled = !anyRunning && m.isComplete(m.selectedModel),
                    ) { Text(if (m.minutes.isBlank()) "Write minutes" else "Write minutes again") }
                    if (!m.isComplete(m.selectedModel)) {
                        Text("Finish a full transcript first.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // ---- Results
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Minutes") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Transcript") })
            }

            if (tab == 0) {
                if (m.minutes.isBlank()) {
                    Text("No minutes yet.")
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("minutes", m.minutes))
                            Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                        }) { Text("Copy") }
                        OutlinedButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, m.title)
                                putExtra(Intent.EXTRA_TEXT, m.minutes)
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share minutes"))
                        }) { Text("Share") }
                    }
                    SelectionContainer { Text(m.minutes) }
                }
            } else {
                val tr = m.transcripts[m.selectedModel]
                if (tr == null) {
                    Text("No transcript yet.")
                } else {
                    Text(
                        "Tap a part's text to correct it. Tap the time to hear that part.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    var start = 0L
                    for (i in m.chunks.indices) {
                        val partStart = start
                        start += m.chunks[i].durationMs
                        val text = tr.getOrElse(i) { "" }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                AssistChip(
                                    onClick = { togglePlay(i) },
                                    label = { Text((if (playing == i) "Stop  " else "Play  ") + fmtTime(partStart)) },
                                )
                                Text(
                                    text.ifEmpty { "(not transcribed yet)" },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !busy && text.isNotEmpty()) {
                                            editIndex = i
                                            editText = text
                                        }
                                        .padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (editIndex >= 0) {
        AlertDialog(
            onDismissRequest = { editIndex = -1 },
            title = { Text("Correct this part") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val list = m.transcripts[m.selectedModel]
                    if (list != null && editIndex in list.indices) {
                        list[editIndex] = editText.trim().ifEmpty { NO_SPEECH }
                        Store.save(m)
                    }
                    editIndex = -1
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editIndex = -1 }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this meeting?") },
            text = { Text("The recording, transcript and minutes will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    player.value?.release()
                    player.value = null
                    Store.delete(m.id)
                    go("home")
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var key by remember { mutableStateOf(prefs.apiKey) }
    var stt by remember { mutableStateOf(prefs.sttModel) }
    var minutesModel by remember { mutableStateOf(prefs.minutesModel) }
    var vocab by remember { mutableStateOf(prefs.vocabulary) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { go("home") }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = key,
                onValueChange = { key = it; prefs.apiKey = it.trim() },
                label = { Text("OpenRouter API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Create a key at openrouter.ai/keys. Add a small credit (about \$5) and set a " +
                    "spending limit on the key. The key is stored only on this phone.",
                style = MaterialTheme.typography.bodySmall,
            )

            OutlinedTextField(
                value = stt,
                onValueChange = { stt = it; prefs.sttModel = it.trim() },
                label = { Text("Default transcription model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            ModelChips(stt, { stt = it; prefs.sttModel = it })

            OutlinedTextField(
                value = minutesModel,
                onValueChange = { minutesModel = it; prefs.minutesModel = it.trim() },
                label = { Text("Minutes model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Use the exact model name from openrouter.ai/models.",
                style = MaterialTheme.typography.bodySmall,
            )

            OutlinedTextField(
                value = vocab,
                onValueChange = { vocab = it; prefs.vocabulary = it },
                label = { Text("Custom words (names, bank terms, product names)") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Separate with commas. These words help both the transcription and the minutes.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Privacy: meeting audio is sent to OpenRouter and its model providers for transcription. " +
                    "Do not use this app for confidential meetings unless your organisation allows it.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
