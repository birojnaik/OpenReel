package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TextOverlayEntity
import com.example.data.local.TimelineClipEntity
import com.example.domain.ClipTrackType
import com.example.domain.MotionPreset
import com.example.domain.OverlayPosition
import com.example.domain.TransitionType
import com.example.ui.theme.MonoFontFamily

private val AccentPaletteSwatches = listOf(
    "#F59E0B",
    "#38BDF8",
    "#A78BFA",
    "#10B981",
    "#F43F5E",
    "#E2E8F0"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipInspectorBottomSheet(
    clip: TimelineClipEntity,
    totalDurationMs: Long,
    playheadMs: Long,
    isRemixing: Boolean,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onDismiss: () -> Unit,
    onSave: (TimelineClipEntity) -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onAiRemix: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isVisual = clip.trackType == ClipTrackType.VISUAL.name

    var title by remember(clip.id, clip.title) { mutableStateOf(clip.title) }
    var narration by remember(clip.id, clip.narrationLine) { mutableStateOf(clip.narrationLine) }
    var codeSnippet by remember(clip.id, clip.codeSnippet) { mutableStateOf(clip.codeSnippet) }
    var durationSec by remember(clip.id, clip.durationMs) { mutableFloatStateOf(clip.durationMs / 1000f) }
    var startSec by remember(clip.id, clip.startMs) { mutableFloatStateOf(clip.startMs / 1000f) }
    var transition by remember(clip.id, clip.transitionType) {
        mutableStateOf(TransitionType.fromName(clip.transitionType))
    }
    var motion by remember(clip.id, clip.motionPreset) {
        mutableStateOf(MotionPreset.fromName(clip.motionPreset))
    }
    var accentHex by remember(clip.id, clip.accentColorHex) { mutableStateOf(clip.accentColorHex) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (isVisual) "Visual Scene Inspector" else "Code Track Inspector",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (isVisual) "V1 Track • Scene #${clip.orderIndex + 1}" else "C1 Track • ${clip.codeLanguage}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedButton(
                    onClick = onAiRemix,
                    enabled = !isRemixing,
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("ai_remix_clip_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isRemixing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Remixing...")
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Remix")
                    }
                }
            }

            // Quick Clip Actions Row (Reorder / Split / Duplicate / Delete)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isVisual) {
                    item {
                        OutlinedButton(
                            onClick = onMoveLeft,
                            enabled = canMoveLeft,
                            modifier = Modifier.height(44.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move earlier", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Earlier")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onMoveRight,
                            enabled = canMoveRight,
                            modifier = Modifier.height(44.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Later")
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move later", modifier = Modifier.size(16.dp))
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onSplitAtPlayhead,
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("split_clip_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Split @ ${"%.1f".format(playheadMs / 1000f)}s")
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = onDuplicate,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Duplicate")
                    }
                }
                item {
                    OutlinedButton(
                        onClick = {
                            onDelete()
                            onDismiss()
                        },
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Clip Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (isVisual) {
                OutlinedTextField(
                    value = narration,
                    onValueChange = { narration = it },
                    label = { Text("Visual Caption / Narration Beat") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = codeSnippet,
                    onValueChange = { codeSnippet = it },
                    label = { Text("Animated Code Snippet (${clip.codeLanguage})") },
                    minLines = 4,
                    maxLines = 8,
                    textStyle = TextStyle(fontFamily = MonoFontFamily, fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Duration Trim Slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Clip Duration", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "%.1fs".format(durationSec),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = durationSec.coerceIn(1f, 60f),
                    onValueChange = { durationSec = (it * 2f).toInt() / 2f },
                    valueRange = 1f..60f
                )
            }

            if (!isVisual) {
                val maxStart = ((totalDurationMs / 1000f) - 1f).coerceAtLeast(1f)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Start Time Offset", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "%.1fs".format(startSec),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Slider(
                        value = startSec.coerceIn(0f, maxStart),
                        onValueChange = { startSec = (it * 2f).toInt() / 2f },
                        valueRange = 0f..maxStart
                    )
                }
            }

            if (isVisual) {
                Text("Entering Transition", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TransitionType.entries) { tr ->
                        FilterChip(
                            selected = transition == tr,
                            onClick = { transition = tr },
                            label = { Text(tr.label) }
                        )
                    }
                }

                Text("Camera Motion Preset", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(MotionPreset.entries) { mp ->
                        FilterChip(
                            selected = motion == mp,
                            onClick = { motion = mp },
                            label = { Text(mp.label) }
                        )
                    }
                }
            }

            Text("Accent Color", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccentPaletteSwatches.forEach { hex ->
                    val color = Color(android.graphics.Color.parseColor(hex))
                    val selected = accentHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { accentHex = hex }
                    )
                }
            }

            Button(
                onClick = {
                    onSave(
                        clip.copy(
                            title = title.trim().ifEmpty { clip.title },
                            narrationLine = narration.trim(),
                            codeSnippet = codeSnippet,
                            durationMs = (durationSec * 1000L).toLong().coerceAtLeast(1_000L),
                            startMs = if (isVisual) clip.startMs else (startSec * 1000L).toLong().coerceAtLeast(0L),
                            transitionType = transition.name,
                            motionPreset = motion.name,
                            accentColorHex = accentHex
                        )
                    )
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_clip_changes_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Apply Clip Changes")
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverlayInspectorBottomSheet(
    overlay: TextOverlayEntity,
    totalDurationMs: Long,
    onDismiss: () -> Unit,
    onSave: (TextOverlayEntity) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by remember(overlay.id) { mutableStateOf(overlay.text) }
    var subtitle by remember(overlay.id) { mutableStateOf(overlay.subtitle) }
    var startSec by remember(overlay.id) { mutableFloatStateOf(overlay.startMs / 1000f) }
    var durationSec by remember(overlay.id) { mutableFloatStateOf(overlay.durationMs / 1000f) }
    var position by remember(overlay.id) { mutableStateOf(OverlayPosition.fromName(overlay.position)) }
    var accentHex by remember(overlay.id) { mutableStateOf(overlay.accentHex) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Title Overlay Inspector", style = MaterialTheme.typography.titleLarge)
                    Text("T1 Caption & Lower-Third Track", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                }
                OutlinedButton(
                    onClick = {
                        onDelete()
                        onDismiss()
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete")
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Headline Text") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = subtitle,
                onValueChange = { subtitle = it },
                label = { Text("Subtitle (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Screen Position", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayPosition.entries.forEach { pos ->
                    FilterChip(
                        selected = position == pos,
                        onClick = { position = pos },
                        label = { Text(pos.label) }
                    )
                }
            }

            val maxStart = ((totalDurationMs / 1000f) - 1f).coerceAtLeast(1f)
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Start Time", style = MaterialTheme.typography.labelLarge)
                    Text("%.1fs".format(startSec), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                }
                Slider(
                    value = startSec.coerceIn(0f, maxStart),
                    onValueChange = { startSec = (it * 2f).toInt() / 2f },
                    valueRange = 0f..maxStart
                )
            }

            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Display Duration", style = MaterialTheme.typography.labelLarge)
                    Text("%.1fs".format(durationSec), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = durationSec.coerceIn(1f, 30f),
                    onValueChange = { durationSec = (it * 2f).toInt() / 2f },
                    valueRange = 1f..30f
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccentPaletteSwatches.forEach { hex ->
                    val color = Color(android.graphics.Color.parseColor(hex))
                    val selected = accentHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { accentHex = hex }
                    )
                }
            }

            Button(
                onClick = {
                    onSave(
                        overlay.copy(
                            text = text.trim().ifEmpty { overlay.text },
                            subtitle = subtitle.trim(),
                            startMs = (startSec * 1000L).toLong().coerceAtLeast(0L),
                            durationMs = (durationSec * 1000L).toLong().coerceAtLeast(1_000L),
                            position = position.name,
                            accentHex = accentHex
                        )
                    )
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_overlay_changes_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Save Overlay")
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
