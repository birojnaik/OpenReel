package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ProjectWithDetails
import com.example.data.local.TextOverlayEntity
import com.example.data.local.TimelineClipEntity
import com.example.domain.AspectRatioOption
import com.example.domain.ResolutionOption
import com.example.domain.TimecodeFormatter
import com.example.domain.TransitionType
import com.example.domain.VisualStylePreset
import com.example.engine.FrameCompositor
import com.example.ui.components.ClipInspectorBottomSheet
import com.example.ui.components.OverlayInspectorBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun TimelineEditorScreen(
    details: ProjectWithDetails?,
    remixingClipId: Long?,
    onBack: () -> Unit,
    onOpenExportSheet: () -> Unit,
    onUpdateProjectFormat: (AspectRatioOption, ResolutionOption, Int) -> Unit,
    onAddVisualScene: (Long, String, String) -> Unit,
    onAddCodeClip: (Long, Long, String) -> Unit,
    onAddTextOverlay: (Long, Long) -> Unit,
    onUpdateClip: (TimelineClipEntity) -> Unit,
    onDeleteClip: (TimelineClipEntity) -> Unit,
    onDuplicateClip: (TimelineClipEntity) -> Unit,
    onSplitVisualClip: (TimelineClipEntity, Long) -> Unit,
    onMoveVisualClip: (Long, Long, Int) -> Unit,
    onAiRemixClip: (TimelineClipEntity) -> Unit,
    onUpdateOverlay: (TextOverlayEntity) -> Unit,
    onDeleteOverlay: (Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    if (details == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Loading studio timeline...", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }

    val context = LocalContext.current
    val totalDurationMs = details.totalDurationMs.coerceAtLeast(1_000L)
    val aspectRatio = AspectRatioOption.fromName(details.project.aspectRatio)
    val resolution = ResolutionOption.fromName(details.project.resolution)
    val style = VisualStylePreset.fromName(details.project.visualStyle)

    var playheadMs by remember(details.project.id) { mutableLongStateOf(0L) }
    var isPlaying by remember(details.project.id) { mutableStateOf(false) }
    var isLooping by remember { mutableStateOf(true) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var selectedClipId by remember { mutableStateOf<Long?>(null) }
    var selectedOverlayId by remember { mutableStateOf<Long?>(null) }

    // Keep playhead within bounds if clips are shortened
    LaunchedEffect(totalDurationMs) {
        if (playheadMs > totalDurationMs) playheadMs = totalDurationMs
    }

    // Real-time 30fps preview playback clock
    LaunchedEffect(isPlaying, totalDurationMs, isLooping) {
        if (!isPlaying) return@LaunchedEffect
        var lastTick = System.currentTimeMillis()
        while (isPlaying) {
            delay(33L)
            val now = System.currentTimeMillis()
            val dt = (now - lastTick).coerceAtMost(120L)
            lastTick = now
            val next = playheadMs + dt
            if (next >= totalDurationMs) {
                if (isLooping) {
                    playheadMs = 0L
                } else {
                    playheadMs = totalDurationMs
                    isPlaying = false
                }
            } else {
                playheadMs = next
            }
        }
    }

    // Load reference bitmaps once per URI set for silky preview monitor rendering
    val assetUrisKey = remember(details.visualClips) {
        details.visualClips.mapNotNull { it.assetUri }.distinct()
    }
    var loadedBitmaps by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(assetUrisKey) {
        val decoded = withContext(Dispatchers.IO) {
            buildMap {
                assetUrisKey.forEach { uriStr ->
                    runCatching {
                        val uri = Uri.parse(uriStr)
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, opts)
                        }?.let { put(uriStr, it) }
                    }
                }
            }
        }
        loadedBitmaps = decoded
    }
    DisposableEffect(Unit) {
        onDispose {
            loadedBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    val selectedClip = details.clips.firstOrNull { it.id == selectedClipId }
    val selectedOverlay = details.overlays.firstOrNull { it.id == selectedOverlayId }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. NLE Top Studio Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("editor_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = details.project.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Quick aspect ratio cycle pill
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clickable {
                                val nextIdx = (AspectRatioOption.entries.indexOf(aspectRatio) + 1) % AspectRatioOption.entries.size
                                onUpdateProjectFormat(AspectRatioOption.entries[nextIdx], resolution, details.project.fps)
                            }
                            .testTag("editor_ratio_pill")
                    ) {
                        Text(
                            text = "${aspectRatio.label} • ${resolution.label.substringBefore(' ')}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${details.visualClips.size} scenes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = {
                    isPlaying = false
                    onOpenExportSheet()
                },
                modifier = Modifier
                    .height(44.dp)
                    .testTag("editor_export_button"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export", fontWeight = FontWeight.Bold)
            }
        }

        // 2. Cinema Preview Monitor
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.42f)
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF06070A))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            val containerRatio = maxWidth / maxHeight
            val targetRatio = aspectRatio.floatRatio
            val monitorModifier = if (targetRatio > containerRatio) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(targetRatio)
            } else {
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(targetRatio)
            }

            Canvas(
                modifier = monitorModifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { isPlaying = !isPlaying }
                    .testTag("cinema_preview_canvas")
            ) {
                FrameCompositor.drawFrame(
                    canvas = drawContext.canvas.nativeCanvas,
                    width = size.width,
                    height = size.height,
                    timeMs = playheadMs,
                    details = details,
                    loadedAssets = loadedBitmaps,
                    showTimecodeHud = true
                )
            }
        }

        // 3. Transport Bar & Timecode Readout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${TimecodeFormatter.formatTimecode(playheadMs)} / ${TimecodeFormatter.formatTimecode(totalDurationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("editor_timecode_text")
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = { playheadMs = 0L }) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Jump to start")
                }
                IconButton(onClick = { playheadMs = (playheadMs - 1_000L).coerceAtLeast(0L) }) {
                    Icon(Icons.Default.FastRewind, contentDescription = "Back 1 second")
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { isPlaying = !isPlaying }
                        .testTag("editor_play_pause_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                IconButton(onClick = { playheadMs = (playheadMs + 1_000L).coerceAtMost(totalDurationMs) }) {
                    Icon(Icons.Default.FastForward, contentDescription = "Forward 1 second")
                }
                IconButton(onClick = { isLooping = !isLooping }) {
                    Icon(
                        imageVector = Icons.Default.Repeat,
                        contentDescription = "Toggle loop",
                        tint = if (isLooping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 4. Track Toolbar (+ Scene / + Code / + Overlay + Zoom)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TrackAddPill(
                    icon = Icons.Default.Theaters,
                    label = "+ Scene",
                    tint = MaterialTheme.colorScheme.primary,
                    tag = "add_visual_scene_button",
                    onClick = { onAddVisualScene(details.project.id, style.defaultBgHex, style.defaultAccentHex) }
                )
                TrackAddPill(
                    icon = Icons.Default.Code,
                    label = "+ Code",
                    tint = MaterialTheme.colorScheme.secondary,
                    tag = "add_code_clip_button",
                    onClick = { onAddCodeClip(details.project.id, playheadMs, details.project.codeLanguage) }
                )
                TrackAddPill(
                    icon = Icons.Default.TextFields,
                    label = "+ Text",
                    tint = MaterialTheme.colorScheme.tertiary,
                    tag = "add_overlay_button",
                    onClick = { onAddTextOverlay(details.project.id, playheadMs) }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(0.5f) },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out timeline", modifier = Modifier.size(18.dp))
                }
                Text(
                    text = "${"%.1f".format(zoomScale)}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(
                    onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(3.0f) },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in timeline", modifier = Modifier.size(18.dp))
                }
            }
        }

        // 5. Customizable Multi-Track NLE Timeline (Ruler + V1 + C1 + T1 + Playhead Needle)
        MultiTrackTimelineViewport(
            details = details,
            totalDurationMs = totalDurationMs,
            playheadMs = playheadMs,
            zoomScale = zoomScale,
            selectedClipId = selectedClipId,
            selectedOverlayId = selectedOverlayId,
            onSeek = { newMs ->
                isPlaying = false
                playheadMs = newMs.coerceIn(0L, totalDurationMs)
            },
            onSelectClip = { clip ->
                selectedOverlayId = null
                selectedClipId = clip.id
            },
            onCycleTransition = { clip ->
                val entries = TransitionType.entries
                val current = TransitionType.fromName(clip.transitionType)
                val next = entries[(entries.indexOf(current) + 1) % entries.size]
                onUpdateClip(clip.copy(transitionType = next.name))
            },
            onSelectOverlay = { ov ->
                selectedClipId = null
                selectedOverlayId = ov.id
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.58f)
        )
    }

    // Contextual Clip Inspector Sheet
    if (selectedClip != null) {
        val visuals = details.visualClips
        val visualIdx = visuals.indexOfFirst { it.id == selectedClip.id }
        ClipInspectorBottomSheet(
            clip = selectedClip,
            totalDurationMs = totalDurationMs,
            playheadMs = playheadMs,
            isRemixing = remixingClipId == selectedClip.id,
            canMoveLeft = visualIdx > 0,
            canMoveRight = visualIdx in 0 until visuals.lastIndex,
            onDismiss = { selectedClipId = null },
            onSave = onUpdateClip,
            onDelete = { onDeleteClip(selectedClip) },
            onDuplicate = { onDuplicateClip(selectedClip) },
            onSplitAtPlayhead = {
                onSplitVisualClip(selectedClip, playheadMs)
                selectedClipId = null
            },
            onMoveLeft = { onMoveVisualClip(details.project.id, selectedClip.id, -1) },
            onMoveRight = { onMoveVisualClip(details.project.id, selectedClip.id, +1) },
            onAiRemix = { onAiRemixClip(selectedClip) }
        )
    }

    // Contextual Text Overlay Inspector Sheet
    if (selectedOverlay != null) {
        OverlayInspectorBottomSheet(
            overlay = selectedOverlay,
            totalDurationMs = totalDurationMs,
            onDismiss = { selectedOverlayId = null },
            onSave = onUpdateOverlay,
            onDelete = { onDeleteOverlay(details.project.id, selectedOverlay.id) }
        )
    }
}

@Composable
private fun TrackAddPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = Modifier
            .height(36.dp)
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun MultiTrackTimelineViewport(
    details: ProjectWithDetails,
    totalDurationMs: Long,
    playheadMs: Long,
    zoomScale: Float,
    selectedClipId: Long?,
    selectedOverlayId: Long?,
    onSeek: (Long) -> Unit,
    onSelectClip: (TimelineClipEntity) -> Unit,
    onCycleTransition: (TimelineClipEntity) -> Unit,
    onSelectOverlay: (TextOverlayEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val dpPerSecond = 44f * zoomScale
    val totalSeconds = (totalDurationMs / 1000f).coerceAtLeast(1f)
    val timelineWidthDp = ((totalSeconds * dpPerSecond) + 80f).dp
    val density = LocalDensity.current
    val pxPerSecond = with(density) { dpPerSecond.dp.toPx() }
    val scrollState = rememberScrollState()

    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineColor = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        // Fixed Track Headers Gutter
        Column(
            modifier = Modifier
                .width(52.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("TIME", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TrackHeaderBadge(code = "V1", sub = "Scene", accent = MaterialTheme.colorScheme.primary, heightDp = 76)
            TrackHeaderBadge(code = "C1", sub = "Code", accent = MaterialTheme.colorScheme.secondary, heightDp = 62)
            TrackHeaderBadge(code = "T1", sub = "Text", accent = MaterialTheme.colorScheme.tertiary, heightDp = 56)
        }

        // Scrollable Multi-Track Canvas + Playhead Overlay
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState)
        ) {
            Box(
                modifier = Modifier
                    .width(timelineWidthDp)
                    .fillMaxHeight()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Scrubbable Time Ruler
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .background(MaterialTheme.colorScheme.surface)
                            .pointerInput(pxPerSecond, totalDurationMs) {
                                detectTapGestures { offset ->
                                    val ms = ((offset.x / pxPerSecond) * 1000f).toLong()
                                    onSeek(ms)
                                }
                            }
                            .pointerInput(pxPerSecond, totalDurationMs) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    val ms = ((change.position.x / pxPerSecond) * 1000f).toLong()
                                    onSeek(ms)
                                }
                            }
                            .testTag("timeline_time_ruler")
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val secCount = totalSeconds.toInt() + 1
                            val stepSec = when {
                                zoomScale < 0.75f -> 5
                                zoomScale < 1.5f -> 2
                                else -> 1
                            }
                            for (s in 0..secCount) {
                                val x = s * pxPerSecond
                                val major = s % stepSec == 0
                                drawLine(
                                    color = if (major) outlineColor else outlineColor.copy(alpha = 0.45f),
                                    start = Offset(x, if (major) size.height * 0.45f else size.height * 0.7f),
                                    end = Offset(x, size.height),
                                    strokeWidth = if (major) 2f else 1f
                                )
                            }
                        }
                        // Second labels on ruler
                        val stepSec = when {
                            zoomScale < 0.75f -> 5
                            zoomScale < 1.5f -> 2
                            else -> 1
                        }
                        for (s in 0..totalSeconds.toInt() step stepSec) {
                            Text(
                                text = "${s}s",
                                style = MaterialTheme.typography.labelSmall,
                                color = labelColor,
                                modifier = Modifier
                                    .offset(x = (s * dpPerSecond + 4f).dp, y = 4.dp)
                            )
                        }
                    }

                    // V1 Visual Scenes Track
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(76.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        details.visualClips.forEachIndexed { index, clip ->
                            val startDp = (clip.startMs / 1000f * dpPerSecond).dp
                            val widthDp = ((clip.durationMs / 1000f * dpPerSecond) - 3f).coerceAtLeast(36f).dp
                            val accent = runCatching { Color(android.graphics.Color.parseColor(clip.accentColorHex)) }
                                .getOrDefault(primaryColor)
                            val isSelected = selectedClipId == clip.id

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) primaryColor else accent.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier
                                    .offset(x = startDp, y = 8.dp)
                                    .width(widthDp)
                                    .height(60.dp)
                                    .clickable { onSelectClip(clip) }
                                    .testTag("visual_clip_${clip.id}")
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .background(accent)
                                    )
                                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                        Text(
                                            text = "${index + 1}. ${clip.title}",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "%.1fs".format(clip.durationMs / 1000f),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Clickable Transition Pill between adjacent visual clips
                            if (index > 0) {
                                val tr = TransitionType.fromName(clip.transitionType)
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.background,
                                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .offset(x = (startDp - 18.dp).coerceAtLeast(0.dp), y = 24.dp)
                                        .clickable { onCycleTransition(clip) }
                                        .testTag("transition_pill_${clip.id}")
                                ) {
                                    Text(
                                        text = tr.shortCode,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = primaryColor,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    // C1 Code & Graphics Track
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp)
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f))
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        if (details.codeClips.isEmpty()) {
                            Text(
                                text = "Tap + Code to place animated syntax blocks here",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 16.dp)
                            )
                        } else {
                            details.codeClips.forEach { clip ->
                                val startDp = (clip.startMs / 1000f * dpPerSecond).dp
                                val widthDp = (clip.durationMs / 1000f * dpPerSecond).coerceAtLeast(44f).dp
                                val isSelected = selectedClipId == clip.id

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    border = BorderStroke(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = MaterialTheme.colorScheme.secondary
                                    ),
                                    modifier = Modifier
                                        .offset(x = startDp, y = 8.dp)
                                        .width(widthDp)
                                        .height(46.dp)
                                        .clickable { onSelectClip(clip) }
                                        .testTag("code_clip_${clip.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Code,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = clip.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // T1 Text Overlays & Captions Track
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        if (details.sortedOverlays.isEmpty()) {
                            Text(
                                text = "Tap + Text to place kinetic titles & lower-thirds",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 16.dp)
                            )
                        } else {
                            details.sortedOverlays.forEach { ov ->
                                val startDp = (ov.startMs / 1000f * dpPerSecond).dp
                                val widthDp = (ov.durationMs / 1000f * dpPerSecond).coerceAtLeast(44f).dp
                                val isSelected = selectedOverlayId == ov.id

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    border = BorderStroke(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = MaterialTheme.colorScheme.tertiary
                                    ),
                                    modifier = Modifier
                                        .offset(x = startDp, y = 8.dp)
                                        .width(widthDp)
                                        .height(40.dp)
                                        .clickable { onSelectOverlay(ov) }
                                        .testTag("overlay_clip_${ov.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.TextFields,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = ov.text,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Glowing Amber Playhead Needle spanning all tracks
                val playheadX = ((playheadMs / 1000f) * pxPerSecond).roundToInt()
                Box(
                    modifier = Modifier
                        .offset { IntOffset(playheadX - 6, 0) }
                        .width(12.dp)
                        .fillMaxHeight()
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(primaryColor)
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(primaryColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackHeaderBadge(
    code: String,
    sub: String,
    accent: Color,
    heightDp: Int
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = code, style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
        Text(text = sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
