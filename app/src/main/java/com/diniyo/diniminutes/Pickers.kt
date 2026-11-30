@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.diniyo.diniminutes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val OkGreen = Color(0xFF22C55E)

private val AvatarColors = listOf(
    Color(0xFF5EEAD4), Color(0xFF8B93FF), Color(0xFFFBBF24), Color(0xFFF472B6),
    Color(0xFF60A5FA), Color(0xFFA3E635), Color(0xFFFB923C), Color(0xFFC084FC),
)

/** A rounded square with the provider's first letter, in a colour that stays the same for that provider. */
@Composable
fun VendorAvatar(vendor: String, avatarSize: Dp = 40.dp) {
    val c = AvatarColors[(vendor.hashCode() and 0x7fffffff) % AvatarColors.size]
    Box(
        Modifier.size(avatarSize).clip(RoundedCornerShape(avatarSize * 0.3f)).background(c.copy(alpha = 0.20f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(vendor.take(1).uppercase(), color = c, fontWeight = FontWeight.Bold)
    }
}

/** A round status mark: 1 = ok (tick), 0 = warning (!), -1 = problem (cross), null = unknown. */
@Composable
fun StatusDot(status: Int?, dotSize: Dp = 22.dp) {
    val color = when (status) {
        1 -> OkGreen
        0 -> MaterialTheme.colorScheme.tertiary
        -1 -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    Canvas(Modifier.size(dotSize)) {
        val w = this.size.width
        val h = this.size.height
        val line = w * 0.1f
        drawCircle(color.copy(alpha = 0.18f))
        when (status) {
            1 -> {
                drawLine(color, Offset(w * 0.28f, h * 0.52f), Offset(w * 0.44f, h * 0.68f), line, StrokeCap.Round)
                drawLine(color, Offset(w * 0.44f, h * 0.68f), Offset(w * 0.74f, h * 0.34f), line, StrokeCap.Round)
            }
            -1 -> {
                drawLine(color, Offset(w * 0.33f, h * 0.33f), Offset(w * 0.67f, h * 0.67f), line, StrokeCap.Round)
                drawLine(color, Offset(w * 0.67f, h * 0.33f), Offset(w * 0.33f, h * 0.67f), line, StrokeCap.Round)
            }
            0 -> {
                drawLine(color, Offset(w * 0.5f, h * 0.26f), Offset(w * 0.5f, h * 0.56f), line, StrokeCap.Round)
                drawCircle(color, radius = line * 0.7f, center = Offset(w * 0.5f, h * 0.72f))
            }
            else -> drawCircle(color, radius = w * 0.1f)
        }
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outline
    Canvas(Modifier.size(22.dp)) {
        drawCircle(color = if (selected) on else off, style = Stroke(width = 2.dp.toPx()))
        if (selected) drawCircle(color = on, radius = this.size.minDimension * 0.24f)
    }
}

// ---------------------------------------------------------------- The field you tap

/**
 * Shows the chosen model as a card. Tapping it opens the full picker.
 * Under the card: a green tick when OpenRouter really has this model.
 */
@Composable
fun ModelPickerField(
    label: String,
    kind: ModelKind,
    value: String,
    enabled: Boolean = true,
    onChange: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val flow = if (kind == ModelKind.STT) Catalog.stt else Catalog.chat
    val list by flow.collectAsState()
    val st by Catalog.state.collectAsState()
    var open by remember { mutableStateOf(false) }

    val id = value.trim()
    val info = list.firstOrNull { it.id == id }
    val vendor = info?.vendor ?: vendorOf(id.ifEmpty { "?" })
    val exists = remember(list, id) { Catalog.exists(kind, id) }
    val click: (() -> Unit)? = if (enabled) ({ open = true }) else null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        AppCard(Modifier.fillMaxWidth(), onClick = click, container = cs.surfaceVariant.copy(alpha = 0.5f)) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VendorAvatar(vendor)
                Column(Modifier.weight(1f)) {
                    Text(
                        info?.name ?: id.ifEmpty { "Choose a model" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (id.isEmpty()) "Tap to choose" else "$vendor  ·  $id",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (info != null) {
                        if (info.free) Pill("FREE", OkGreen)
                        else Text(info.price, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 110.dp))
                    }
                    if (enabled) Text("Change", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                }
            }
        }
        val statusDot: Int?
        val statusText: String
        when (exists) {
            true -> { statusDot = 1; statusText = "Found on OpenRouter" }
            false -> { statusDot = 0; statusText = "Not in OpenRouter's list. It may fail." }
            null -> { statusDot = null; statusText = if (st.loading) "Checking the model list" else "Not checked yet" }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusDot(statusDot, 18.dp)
            Text(statusText, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (isFree(id)) {
            Text(
                "Free model: no cost, but strict daily limits, and the provider may keep your text. " +
                    "It may be weaker in Sinhala. Do not use it for confidential meetings.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.tertiary,
            )
        }
    }
    if (open) {
        ModelSheet(kind, id, onPick = { onChange(it); open = false }, onDismiss = { open = false })
    }
}

// ---------------------------------------------------------------- The picker

@Composable
fun ModelSheet(kind: ModelKind, current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val flow = if (kind == ModelKind.STT) Catalog.stt else Catalog.chat
    val all by flow.collectAsState()
    val st by Catalog.state.collectAsState()

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) }          // 0 all, 1 free, 2 recommended
    var vendor by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { Catalog.refresh(ctx) }

    val vendors = remember(all) {
        all.groupingBy { it.vendor }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    val shown = remember(all, query, filter, vendor) {
        all.filter { m ->
            (filter == 0 || (filter == 1 && m.free) || (filter == 2 && m.recommended)) &&
                (vendor == null || m.vendor == vendor) &&
                (query.isBlank() || m.name.contains(query, true) || m.id.contains(query, true) ||
                    m.vendor.contains(query, true))
        }
    }
    val groups = remember(shown) {
        shown.groupBy { it.vendor }.entries
            .sortedWith(
                compareBy<Map.Entry<String, List<ModelInfo>>>(
                    { e -> !e.value.any { it.recommended } },
                    { e -> e.key },
                )
            )
            .map { e ->
                e.key to e.value.sortedWith(
                    compareBy<ModelInfo>({ !it.recommended }, { !it.free }, { it.name.lowercase() })
                )
            }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = cs.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (kind == ModelKind.STT) "Transcription model" else "Minutes model",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        if (kind == ModelKind.STT) "Turns speech into text. Prices are per hour of audio."
                        else "Writes the minutes from the transcript. Prices are per 1M tokens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { Catalog.refresh(ctx, force = true) }) {
                    Text(if (st.loading) "Loading" else "Refresh")
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search models or providers") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppChip("All", filter == 0) { filter = 0 }
                AppChip("Free", filter == 1) { filter = 1 }
                AppChip("Recommended", filter == 2) { filter = 2 }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppChip("All providers", vendor == null) { vendor = null }
                for (v in vendors) {
                    AppChip(v, vendor == v) { vendor = if (vendor == v) null else v }
                }
            }
            if (st.loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp))
            } else {
                Spacer(Modifier.height(8.dp))
            }
            val err = st.error
            if (err != null) {
                Text(
                    "Showing the built-in list. $err",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.tertiary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
                if (groups.isEmpty()) {
                    item {
                        Text(
                            "No models match. Try another word, or use a custom name below.",
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
                for ((v, models) in groups) {
                    stickyHeader {
                        Row(
                            Modifier.fillMaxWidth().background(cs.surface).padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            VendorAvatar(v, 26.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(v, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("${models.size}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                    items(models, key = { it.id }) { m ->
                        ModelRow(m, m.id == current.trim()) { onPick(m.id) }
                    }
                }
                item {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Use a model that is not listed", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Type the exact name from openrouter.ai/models, for example provider/model-name.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = custom,
                                onValueChange = { custom = it },
                                placeholder = { Text("provider/model-name") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { if (custom.isNotBlank()) onPick(custom.trim()) }) { Text("Use") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(m: ModelInfo, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) cs.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioDot(selected)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    m.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (m.recommended) Pill("Recommended", cs.primary)
            }
            Text(
                m.id,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (m.note.isNotBlank()) {
                Text(m.note, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(10.dp))
        if (m.free) {
            Pill("FREE", OkGreen)
        } else {
            Text(
                m.price,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = 110.dp),
            )
        }
    }
}
