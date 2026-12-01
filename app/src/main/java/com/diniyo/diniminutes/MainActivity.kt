@file:OptIn(ExperimentalMaterial3Api::class)

package com.diniyo.diniminutes

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ContextWrapper
import android.view.WindowManager
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        Catalog.init(applicationContext)
        Catalog.refresh(applicationContext)
        ThemeState.mode.value = Prefs(applicationContext).theme
        Nav.request.value = intent?.getStringExtra("route")
        setContent {
            DiniTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Nav.request.value = intent.getStringExtra("route")
    }
}

@Composable
fun App() {
    var route by rememberSaveable { mutableStateOf("home") }
    val go: (String) -> Unit = { route = it }

    // A tapped notification asks to open a meeting.
    val request by Nav.request.collectAsState()
    LaunchedEffect(request) {
        val r = request
        if (r != null) {
            route = r
            Nav.request.value = null
        }
    }

    BackHandler(enabled = route != "home" && !route.startsWith("rec:")) { route = "home" }

    AnimatedContent(
        targetState = route,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "route",
    ) { r ->
        when {
            r == "new" -> NewScreen(go)
            r == "settings" -> SettingsScreen(go)
            r.startsWith("rec:") -> RecordingScreen(r.removePrefix("rec:"), go)
            r.startsWith("detail:") -> DetailScreen(r.removePrefix("detail:"), go)
            else -> HomeScreen(go)
        }
    }
}

// ---------------------------------------------------------------- Shared pieces

@Composable
fun AppTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
            actionIconContentColor = MaterialTheme.colorScheme.onBackground,
        ),
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun StepHeader(n: Int, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                n.toString(),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun LangPicker(label: String, value: String, allowAuto: Boolean = false, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppChip("English", value == "en") { onChange("en") }
            AppChip("Sinhala (සිංහල)", value == "si") { onChange("si") }
            if (allowAuto) AppChip("Auto (mixed)", value == "auto") { onChange("auto") }
        }
    }
}

@Composable
fun AppChip(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(text) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

/** Shows the minutes with titles and bullets styled. Copy and Share use the raw text. */
@Composable
fun MinutesView(text: String) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (raw in text.lines()) {
            val line = raw.trim().replace("**", "")
            if (line.isEmpty()) {
                Spacer(Modifier.height(4.dp))
                continue
            }
            val isHeading = line.startsWith("#") ||
                (line.length in 3..45 && line == line.uppercase() && line.any { it.isLetter() } &&
                    !line.startsWith("-"))
            val isBullet = line.startsWith("- ") || line.startsWith("• ") || line.startsWith("* ")
            when {
                isHeading -> Text(
                    line.trimStart('#', ' ').trimEnd(':'),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = cs.primary,
                    modifier = Modifier.padding(top = 12.dp),
                )
                isBullet -> Row {
                    Text("•  ", color = cs.primary)
                    Text(line.drop(2), modifier = Modifier.weight(1f))
                }
                else -> Text(line)
            }
        }
    }
}

// ---------------------------------------------------------------- Home

@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun HomeScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val ver by Store.version.collectAsState()
    val meetings = remember(ver) { Store.list() }
    val rec by RecorderService.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val hits = remember(ver, query) {
        if (query.isBlank()) emptyMap<String, String>() else meetings.mapNotNull { m -> m.searchHit(query)?.let { m.id to it } }.toMap()
    }
    val shown = if (query.isBlank()) meetings else meetings.filter { it.id in hits }
    val hasKey = remember { Prefs(ctx).apiKey.isNotBlank() }
    val verified = remember { Prefs(ctx).keyVerified }
    var hideStart by remember { mutableStateOf(Prefs(ctx).hideGettingStarted) }
    val cs = MaterialTheme.colorScheme

    Scaffold(
        containerColor = cs.background,
        floatingActionButton = {
            if (rec.meetingId == null) {
                ExtendedFloatingActionButton(
                    onClick = { go("new") },
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary,
                    shape = RoundedCornerShape(50),
                ) {
                    MicGlyph(Modifier.size(22.dp), cs.onPrimary)
                    Spacer(Modifier.width(10.dp))
                    Text("New meeting", fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 110.dp),
        ) {
            item {
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(cs.primaryContainer.copy(alpha = 0.6f), cs.background)))
                        .padding(start = 20.dp, end = 8.dp, top = 28.dp, bottom = 20.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("DiniMinutes", style = MaterialTheme.typography.headlineLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Record. Transcribe. Get the minutes.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            if (!hasKey) Pill("Not connected", cs.tertiary)
                            else if (verified) Pill("Connected", OkGreen)
                            else Pill("Key not tested", cs.tertiary)
                        }
                        IconButton(onClick = { go("settings") }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(meetings.size.toString(), "Meetings", Modifier.weight(1f))
                    StatTile(fmtHours(meetings.sumOf { it.totalMs }), "Recorded", Modifier.weight(1f))
                    StatTile(fmtCost(meetings.sumOf { it.totalCost() }), "Spent", Modifier.weight(1f))
                }
            }

            val recId = rec.meetingId
            if (recId != null) {
                item {
                    AppCard(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        onClick = { go("rec:$recId") },
                        container = cs.errorContainer,
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(cs.error))
                            Spacer(Modifier.width(12.dp))
                            Text("Recording in progress. Tap to open.", color = cs.onErrorContainer)
                        }
                    }
                }
            }
            if (!hideStart && !(hasKey && verified && meetings.any { it.minutes.isNotBlank() })) {
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Getting started", style = MaterialTheme.typography.titleMedium)
                            val steps = listOf(
                                Triple("Add your OpenRouter key", hasKey, "settings"),
                                Triple("Test the connection", verified, "settings"),
                                Triple("Record a short test meeting", meetings.isNotEmpty(), "new"),
                                Triple("Transcribe it and make minutes", meetings.any { it.minutes.isNotBlank() }, ""),
                            )
                            for ((label, done, target) in steps) {
                                Row(
                                    Modifier.fillMaxWidth().clickable(enabled = target.isNotEmpty() && !done) { go(target) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    StatusDot(if (done) 1 else null, 22.dp)
                                    Text(label, color = if (done) cs.onSurfaceVariant else cs.onSurface)
                                }
                            }
                            TextButton(onClick = { Prefs(ctx).hideGettingStarted = true; hideStart = true }) { Text("Hide this") }
                        }
                    }
                }
            }
            if (meetings.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search all meetings") },
                        singleLine = true,
                        trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("Clear") } },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (meetings.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 48.dp, start = 32.dp, end = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(96.dp).clip(CircleShape).background(cs.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { MicGlyph(Modifier.size(44.dp), cs.onPrimaryContainer) }
                        Spacer(Modifier.height(16.dp))
                        Text("No meetings yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Tap New meeting, place the phone on the table and start recording.",
                            textAlign = TextAlign.Center,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item {
                    Text(
                        if (query.isBlank()) "Your meetings" else "${shown.size} found",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
            }
            items(shown, key = { it.id }) { m ->
                val (status, color) = when {
                    m.recording -> "Recording" to cs.error
                    m.minutes.isNotBlank() -> "Minutes ready" to cs.primary
                    m.isComplete(m.selectedModel) -> "Transcript ready" to cs.secondary
                    else -> "New" to cs.onSurfaceVariant
                }
                AppCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    onClick = { go("detail:${m.id}") },
                ) {
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(5.dp).fillMaxHeight().background(color))
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${fmtDate(m.createdAt)}  ·  ${fmtTime(m.totalMs)}  ·  ${langName(m.language)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Pill(status, color)
                            val hit = hits[m.id]
                            if (hit != null) {
                                Text(hit, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- New meeting

@Composable
fun NewScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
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

    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            val name = title.trim().ifEmpty { "Imported recording" }
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    Importer.import(ctx.applicationContext, uri, name, lang, minLang)
                }
                importing = false
                val id = r.id
                if (id != null) go("detail:$id")
                else Toast.makeText(ctx, r.error ?: "Import failed.", Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        containerColor = cs.background,
        topBar = { AppTopBar("New meeting", onBack = { go("home") }) },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LangPicker("Language spoken in this meeting", lang, allowAuto = true) { lang = it }
                    LangPicker("Language for the minutes", minLang) { minLang = it }
                }
            }
            Text(
                "Tip: if one language clearly dominates, pick it. It is more accurate. " +
                    "Technical talk that truly mixes Sinhala and English works better with Auto. " +
                    "Put the phone in the middle of the table, close to the speakers.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Button(
                onClick = {
                    LocalHapticHolder.perform(ctx)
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
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                MicGlyph(Modifier.size(22.dp), cs.onPrimary)
                Spacer(Modifier.width(10.dp))
                Text("Start recording", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = { picker.launch(arrayOf("audio/*")) },
                enabled = !importing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (importing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Importing")
                } else {
                    Text("Import an audio file (.m4a)")
                }
            }
            Text(
                "For a recording you already have, like a Samsung call recording. It uses the title and languages above.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- Recording

@Composable
fun RecordingScreen(id: String, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val st by RecorderService.state.collectAsState()

    // The service clears the state when it has finished saving.
    LaunchedEffect(st.meetingId) {
        if (st.meetingId == null) go(if (Store.load(id) != null) "detail:$id" else "home")
    }

    val level by animateFloatAsState(st.level, label = "level")
    val pulse = rememberInfiniteTransition(label = "pulse")
    val phase by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    val ring = cs.primary

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(cs.primaryContainer.copy(alpha = 0.55f), cs.background))
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Pill("● Recording", cs.error)
            Spacer(Modifier.height(28.dp))

            Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val max = size.minDimension / 2f
                    val base = max * 0.42f
                    for (k in 0..2) {
                        val ph = (phase + k / 3f) % 1f
                        drawCircle(
                            color = ring.copy(alpha = (1f - ph) * 0.30f),
                            radius = base + (max - base) * ph,
                        )
                    }
                    drawCircle(color = ring.copy(alpha = 0.20f + 0.45f * level), radius = base * (1f + 0.30f * level))
                }
                MicGlyph(Modifier.size(72.dp), cs.onPrimaryContainer)
            }

            Spacer(Modifier.height(20.dp))
            Text(fmtTime(st.elapsedMs), style = MaterialTheme.typography.displayLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "${st.chunks} parts saved safely",
                color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "The circle moves when the phone hears sound. You can lock the screen. " +
                    "Keep the phone near the speakers and plugged in. Do Not Disturb stops calls from interrupting.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            val marks by RecorderService.bookmarks.collectAsState()
            OutlinedButton(
                onClick = { LocalHapticHolder.perform(ctx); RecorderService.addBookmark() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(if (marks.isEmpty()) "\u2605  Bookmark this moment" else "\u2605  Bookmark this moment (${marks.size})")
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { LocalHapticHolder.perform(ctx); RecorderService.stop(ctx) },
                colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Stop and save", fontWeight = FontWeight.SemiBold) }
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
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { AppTopBar("Meeting", onBack = { go("home") }) },
        ) { pad -> Text("Meeting not found.", Modifier.padding(pad).padding(16.dp)) }
    } else {
        DetailContent(m, go)
    }
}

@Composable
fun DetailContent(m: Meeting, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val prefs = remember { Prefs(ctx) }
    val prog by Processor.progress.collectAsState()
    val myProg = prog?.takeIf { it.meetingId == m.id }
    val anyRunning = prog?.running == true
    val busy = myProg?.running == true

    var sttModel by rememberSaveable { mutableStateOf(m.selectedModel.ifEmpty { prefs.sttModel }) }
    var minModel by rememberSaveable { mutableStateOf(m.minutesModel.ifEmpty { prefs.minutesModel }) }
    var tpl by rememberSaveable { mutableStateOf(if (m.minutes.isBlank()) prefs.lastTemplate else m.template) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf(-1) }
    var editText by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(-1) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { player.value?.release() } }

    // Ask once for permission to show the "ready" notification (Android 13 and above).
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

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
        containerColor = cs.background,
        topBar = {
            AppTopBar(
                m.title,
                onBack = { go("home") },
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill(fmtTime(m.totalMs), cs.primary)
                Pill("${langName(m.language)} → ${langName(m.minutesLanguage)}", cs.secondary)
                if (m.totalCost() > 0) Pill("Spent ${fmtCost(m.totalCost())}", cs.tertiary)
            }
            Text(
                "${fmtDate(m.createdAt)}  ·  ${m.chunks.size} parts",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            if (m.recording) {
                Text("This meeting is still recording.", color = cs.error)
            }

            // ---- 1. Transcribe
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StepHeader(1, "Transcribe")
                    ModelPickerField("Transcription model", ModelKind.STT, sttModel, enabled = !busy) { sttModel = it }
                    Text(
                        "No free speech-to-text model exists, but whisper-large-v3 costs only about \$0.03 per hour of audio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )

                    val model = sttModel.trim()
                    val done = m.doneCount(model)
                    val label = when {
                        m.isComplete(model) -> "Run again with this model"
                        done > 0 -> "Resume ($done of ${m.chunks.size} done)"
                        else -> "Transcribe"
                    }
                    Button(
                        onClick = {
                            askNotifications()
                            Processor.transcribe(ctx, m.id, model, restart = m.isComplete(model))
                        },
                        enabled = !anyRunning && !m.recording && m.chunks.isNotEmpty() && model.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(label) }

                    if (busy && myProg != null) {
                        val f = if (myProg.total > 0) myProg.done.toFloat() / myProg.total else 0f
                        LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${myProg.message} ${myProg.done}/${myProg.total}. You can lock the screen or leave the app.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { Processor.cancel() }) { Text("Cancel") }
                    }
                    val errText = myProg?.error
                    if (errText != null) {
                        Text(errText, color = cs.error)
                        Text(
                            "Finished parts are kept. Tap the button again to continue.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }

                    val tried = m.transcripts.keys.filter { m.doneCount(it) > 0 }
                    if (tried.isNotEmpty()) {
                        Text(
                            "Transcripts to compare (tap to use one):",
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.onSurfaceVariant,
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (t in tried) {
                                val cost = m.costs[t]?.let { "  ${fmtCost(it)}" } ?: ""
                                val partial = if (m.isComplete(t)) "" else " (partial)"
                                AppChip(shortModel(t) + partial + cost, m.selectedModel == t, !busy) {
                                    m.selectedModel = t
                                    Store.save(m)
                                }
                            }
                        }
                    }
                }
            }

            // ---- 2. Minutes
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StepHeader(2, "Minutes")
                    ModelPickerField("Minutes model", ModelKind.CHAT, minModel, enabled = !busy) { minModel = it }
                    Text("Minutes style", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (t in TEMPLATES) AppChip(t.name, tpl == t.id, !busy) { tpl = t.id }
                    }
                    Text(templateById(tpl).hint, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Button(
                        onClick = {
                            prefs.minutesModel = minModel.trim()
                            prefs.lastTemplate = tpl
                            m.template = tpl
                            Store.save(m)
                            askNotifications()
                            Processor.makeMinutes(ctx, m.id, minModel.trim())
                        },
                        enabled = !anyRunning && m.isComplete(m.selectedModel) && minModel.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (m.minutes.isBlank()) "Write minutes" else "Write minutes again") }
                    if (!m.isComplete(m.selectedModel)) {
                        Text(
                            "Finish a full transcript first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            // ---- Results
            TabRow(
                selectedTabIndex = tab,
                containerColor = cs.background,
                contentColor = cs.primary,
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Minutes") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Transcript") })
            }

            if (tab == 0) {
                if (m.minutes.isBlank()) {
                    Text("No minutes yet.", color = cs.onSurfaceVariant)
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
                        }) { Text("Text") }
                        OutlinedButton(onClick = { Export.sharePdf(ctx, m) }) { Text("PDF") }
                        OutlinedButton(onClick = { Export.shareWord(ctx, m) }) { Text("Word") }
                    }
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            SelectionContainer { MinutesView(m.minutes) }
                        }
                    }
                }
            } else {
                val tr = m.transcripts[m.selectedModel]
                if (tr == null) {
                    Text("No transcript yet.", color = cs.onSurfaceVariant)
                } else {
                    Text(
                        "Tap a part's text to correct it. Tap Play to hear that part.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    var start = 0L
                    for (i in m.chunks.indices) {
                        val partStart = start
                        start += m.chunks[i].durationMs
                        val text = tr.getOrElse(i) { "" }
                        AppCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AssistChip(
                                        onClick = { togglePlay(i) },
                                        label = { Text((if (playing == i) "Stop  " else "Play  ") + fmtTime(partStart)) },
                                        shape = RoundedCornerShape(50),
                                    )
                                    for (b in m.bookmarks) {
                                        if (b >= partStart && b < partStart + m.chunks[i].durationMs) {
                                            Pill("\u2605 " + fmtTime(b), cs.tertiary)
                                        }
                                    }
                                }
                                Text(
                                    text.ifEmpty { "(not transcribed yet)" },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !busy && text.isNotEmpty()) {
                                            editIndex = i
                                            editText = text
                                        },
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
    val cs = MaterialTheme.colorScheme
    val prefs = remember { Prefs(ctx) }
    var key by remember { mutableStateOf(prefs.apiKey) }
    var stt by remember { mutableStateOf(prefs.sttModel) }
    var minutesModel by remember { mutableStateOf(prefs.minutesModel) }
    var vocab by remember { mutableStateOf(prefs.vocabulary) }
    var maxHours by remember { mutableStateOf(prefs.maxRecordingHours) }
    val theme by ThemeState.mode.collectAsState()
    var verified by remember { mutableStateOf(prefs.keyVerified) }
    var testing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(prefs.apiKey.isBlank()) }
    var draft by remember { mutableStateOf("") }
    var diag by remember { mutableStateOf<List<DiagLine>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    // Block screenshots and screen recording while Settings is open (the key may be visible here).
    DisposableEffect(Unit) {
        val w = ctx.findActivity()?.window
        w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    val versionText = remember {
        try {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            @Suppress("DEPRECATION")
            val code = info.versionCode
            "Version ${info.versionName} (build $code)"
        } catch (e: Exception) {
            "Version unknown"
        }
    }

    Scaffold(
        containerColor = cs.background,
        topBar = { AppTopBar("Settings", onBack = { go("home") }) },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Appearance")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((code, name) in listOf("dark" to "Dark", "light" to "Light", "system" to "Phone setting")) {
                            AppChip(name, theme == code) {
                                ThemeState.mode.value = code
                                prefs.theme = code
                            }
                        }
                    }
                }
            }

            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionTitle("Connection") }
                        if (key.isBlank()) Pill("No key", cs.onSurfaceVariant)
                        else if (verified) Pill("Connected", OkGreen)
                        else Pill("Not tested", cs.tertiary)
                    }
                    if (!editing) {
                        AppCard(Modifier.fillMaxWidth(), container = cs.surfaceVariant.copy(alpha = 0.5f)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("API key saved", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                                Text(maskKey(key), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "The full key is never shown again. Find it at openrouter.ai/keys.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                askBiometric(ctx, "Replace your API key") { editing = true; draft = "" }
                            }) { Text("Replace key") }
                            TextButton(onClick = {
                                askBiometric(ctx, "Remove your API key") {
                                    key = ""
                                    prefs.apiKey = ""
                                    prefs.keyVerified = false
                                    verified = false
                                    diag = emptyList()
                                    editing = true
                                    draft = ""
                                }
                            }) { Text("Remove") }
                        }
                    } else {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = {
                                draft = it
                                key = it.trim()
                                prefs.apiKey = key
                                prefs.keyVerified = false
                                verified = false
                                diag = emptyList()
                            },
                            label = { Text("Paste your OpenRouter API key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (draft.isNotBlank()) {
                            Button(onClick = { editing = false; draft = "" }, shape = RoundedCornerShape(14.dp)) {
                                Text("Save key")
                            }
                        }
                    }
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            testing = true
                            scope.launch {
                                diag = try { Diagnostics.run(ctx.applicationContext) } catch (e: Exception) {
                                    listOf(DiagLine(-1, "Test failed", e.message ?: e.toString()))
                                }
                                verified = prefs.keyVerified
                                testing = false
                            }
                        },
                        enabled = !testing && key.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                            Spacer(Modifier.width(10.dp))
                            Text("Testing")
                        } else {
                            Text("Test connection")
                        }
                    }
                    for (d in diag) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatusDot(d.status, 22.dp)
                            Column {
                                Text(d.title, style = MaterialTheme.typography.titleSmall)
                                if (d.detail.isNotBlank()) {
                                    Text(d.detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text(
                        "Create a key at openrouter.ai/keys. Add a small credit (about \$5) and set a " +
                            "spending limit on the key. The key is stored only on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SectionTitle("Default models")
                    ModelPickerField("Transcription model", ModelKind.STT, stt) { stt = it; prefs.sttModel = it.trim() }
                    ModelPickerField("Minutes model", ModelKind.CHAT, minutesModel) {
                        minutesModel = it
                        prefs.minutesModel = it.trim()
                    }
                    Text(
                        "Tap a model to choose from the live OpenRouter list, grouped by provider. Free models end with :free.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Recording safety")
                    Text("Stop recording by itself after:", style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((h, name) in listOf(1 to "1 hour", 2 to "2 hours", 3 to "3 hours", 4 to "4 hours", 0 to "Never")) {
                            AppChip(name, maxHours == h) {
                                maxHours = h
                                prefs.maxRecordingHours = h
                            }
                        }
                    }
                    Text(
                        "You get a warning 10 minutes before, with a Keep recording button, and a reminder every hour. " +
                            "A recording you forget to stop fills the storage and drains the battery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Custom words")
                    OutlinedTextField(
                        value = vocab,
                        onValueChange = { vocab = it; prefs.vocabulary = it },
                        label = { Text("System names, acronyms, people's names") },
                        minLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "For technical meetings, add system and product names, acronyms and people's names, separated by commas. " +
                            "They help both the transcription and the minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            Text(
                "Privacy: meeting audio is sent to OpenRouter and its model providers for transcription. " +
                    "Do not use this app for confidential meetings unless your organisation allows it.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )

            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("About")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(cs.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { MicGlyph(Modifier.size(22.dp), cs.onPrimaryContainer) }
                        Column {
                            Text("DiniMinutes", style = MaterialTheme.typography.titleMedium)
                            Text(versionText, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                    Text(
                        "\u00A9 2026 Sajan Rajaratne, trading as Diniyo Apps. All rights reserved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A short vibration for important taps. */
object LocalHapticHolder {
    @Suppress("DEPRECATION")
    fun perform(ctx: Context) {
        try {
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            v?.vibrate(android.os.VibrationEffect.createOneShot(25, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
        }
    }
}

/** Finds the Activity behind a Compose context. */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Asks for fingerprint, face or screen lock, then calls onOk. If the phone has none, calls onOk straight away. */
fun askBiometric(ctx: Context, title: String, onOk: () -> Unit) {
    val act = ctx.findActivity() as? FragmentActivity
    if (act == null) { onOk(); return }
    val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val can = BiometricManager.from(act).canAuthenticate(auth)
    if (can != BiometricManager.BIOMETRIC_SUCCESS) { onOk(); return }
    val prompt = BiometricPrompt(
        act,
        ContextCompat.getMainExecutor(act),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onOk()
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setAllowedAuthenticators(auth)
        .build()
    prompt.authenticate(info)
}

/** Shows only the start and end of a key, like sk-or-…a3f9. */
fun maskKey(k: String): String =
    if (k.length <= 12) "••••••••" else k.take(6) + "…" + k.takeLast(4)
