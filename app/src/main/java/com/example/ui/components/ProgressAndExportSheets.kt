package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ProjectWithDetails
import com.example.domain.AspectRatioOption
import com.example.domain.FpsOption
import com.example.domain.RenderEngineType
import com.example.domain.ResolutionOption
import com.example.domain.TimecodeFormatter
import com.example.ui.ExportUiState
import com.example.ui.GenerationUiState
import com.example.ui.theme.StudioEmerald

@Composable
fun GenerationProgressDialog(
    state: GenerationUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit
) {
    if (state is GenerationUiState.Idle || state is GenerationUiState.Success) return

    Dialog(
        onDismissRequest = { if (state is GenerationUiState.Error) onDismissError() },
        properties = DialogProperties(dismissOnBackPress = state is GenerationUiState.Error, dismissOnClickOutside = false)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (state) {
                    is GenerationUiState.InProgress -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = state.progress.coerceIn(0f, 1f),
                            label = "ai_gen_progress"
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.stageTitle,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "STEP ${state.stepIndex} OF ${state.totalSteps} • ${(animatedProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            strokeCap = StrokeCap.Round
                        )

                        // Stage Stepper Pills
                        val stages = listOf("Inputs", "AI Direct", "Timeline", "Cache")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            stages.forEachIndexed { idx, label ->
                                val active = idx + 1 <= state.stepIndex
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = state.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("cancel_generation_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Cancel Generation")
                        }
                    }

                    is GenerationUiState.Error -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(28.dp)
                            )
                            Text("AI Generation Failed", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDismissError,
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Close") }
                            Button(
                                onClick = onRetry,
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Retry") }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportStudioBottomSheet(
    details: ProjectWithDetails,
    exportState: ExportUiState,
    remoteBaseUrl: String,
    onDismiss: () -> Unit,
    onStartExport: (ResolutionOption, AspectRatioOption, Int, RenderEngineType) -> Unit,
    onCancelExport: () -> Unit,
    onSaveToGallery: (String, String) -> Unit,
    onShareMp4: (String, String) -> Unit,
    onOpenExportsHistory: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedResolution by remember(details.project.id) {
        mutableStateOf(ResolutionOption.fromName(details.project.resolution))
    }
    var selectedAspect by remember(details.project.id) {
        mutableStateOf(AspectRatioOption.fromName(details.project.aspectRatio))
    }
    var selectedFps by remember(details.project.id) {
        mutableStateOf(FpsOption.fromInt(details.project.fps))
    }
    var selectedEngine by remember { mutableStateOf(RenderEngineType.LOCAL_MEDIACODEC) }

    val (outW, outH) = selectedAspect.computeDimensions(selectedResolution)
    val estFrames = ((details.totalDurationMs / 1000.0) * selectedFps.fps).toInt().coerceAtLeast(selectedFps.fps)

    ModalBottomSheet(
        onDismissRequest = { if (exportState !is ExportUiState.Running) onDismiss() },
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
            when (exportState) {
                is ExportUiState.Idle -> {
                    Text("Export Video MP4", style = MaterialTheme.typography.headlineSmall)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${outW} × ${outH} • ${selectedFps.fps}fps H.264",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${TimecodeFormatter.formatDurationShort(details.totalDurationMs)} • ~$estFrames frames",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = selectedAspect.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Text("Resolution", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ResolutionOption.entries) { res ->
                            FilterChip(
                                selected = selectedResolution == res,
                                onClick = { selectedResolution = res },
                                label = { Text("${res.label} (${res.badge})") },
                                modifier = Modifier.testTag("export_res_${res.name}")
                            )
                        }
                    }

                    Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AspectRatioOption.entries) { ratio ->
                            FilterChip(
                                selected = selectedAspect == ratio,
                                onClick = { selectedAspect = ratio },
                                label = { Text(ratio.label) },
                                modifier = Modifier.testTag("export_ratio_${ratio.name}")
                            )
                        }
                    }

                    Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FpsOption.entries.forEach { fps ->
                            FilterChip(
                                selected = selectedFps == fps,
                                onClick = { selectedFps = fps },
                                label = { Text(fps.label) }
                            )
                        }
                    }

                    Text("Render Engine", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RenderEngineOptionCard(
                            title = "On-Device MP4",
                            subtitle = "Local MediaCodec H.264",
                            icon = Icons.Default.Memory,
                            selected = selectedEngine == RenderEngineType.LOCAL_MEDIACODEC,
                            onClick = { selectedEngine = RenderEngineType.LOCAL_MEDIACODEC },
                            modifier = Modifier.weight(1f)
                        )
                        RenderEngineOptionCard(
                            title = "Retrofit API",
                            subtitle = remoteBaseUrl.removePrefix("http://").removePrefix("https://").trimEnd('/'),
                            icon = Icons.Default.CloudQueue,
                            selected = selectedEngine == RenderEngineType.REMOTE_RETROFIT,
                            onClick = { selectedEngine = RenderEngineType.REMOTE_RETROFIT },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = {
                            onStartExport(selectedResolution, selectedAspect, selectedFps.fps, selectedEngine)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("start_export_render_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = "Render ${selectedResolution.label.substringBefore(' ')} (${selectedAspect.label}) MP4",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                is ExportUiState.Running -> {
                    val progressFraction by animateFloatAsState(
                        targetValue = (exportState.progressPercent / 100f).coerceIn(0f, 1f),
                        label = "export_progress"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Real-Time Render Tracker", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = exportState.stage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "${exportState.progressPercent}%",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        strokeCap = StrokeCap.Round
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryTile("FRAMES", "${exportState.currentFrame}/${exportState.totalFrames}", Modifier.weight(1f))
                        TelemetryTile("ELAPSED", TimecodeFormatter.formatDurationShort(exportState.elapsedMs), Modifier.weight(1f))
                        TelemetryTile(
                            "SPEED",
                            if (exportState.throughputFps > 0f) "${"%.1f".format(exportState.throughputFps)} fps" else "Polling",
                            Modifier.weight(1f)
                        )
                    }

                    Text(
                        text = exportState.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedButton(
                        onClick = onCancelExport,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cancel_export_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Cancel Render")
                    }
                }

                is ExportUiState.Completed -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = StudioEmerald,
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Text("MP4 Export Complete", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${exportState.dimensionsLabel} • ${exportState.aspectRatioLabel} • ${TimecodeFormatter.formatFileSize(exportState.fileSizeBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioEmerald
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onSaveToGallery(exportState.outputFilePath, exportState.projectTitle) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_to_gallery_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Gallery")
                        }
                        OutlinedButton(
                            onClick = { onShareMp4(exportState.outputFilePath, exportState.projectTitle) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_mp4_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share MP4")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenExportsHistory()
                        },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("View All Exports")
                    }
                }

                is ExportUiState.Error -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(28.dp))
                        Text("Render Failed (${exportState.engine.label})", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = exportState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) { Text("Close") }
                        Button(
                            onClick = {
                                onStartExport(selectedResolution, selectedAspect, selectedFps.fps, RenderEngineType.LOCAL_MEDIACODEC)
                            },
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) { Text("Render On-Device") }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun RenderEngineOptionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TelemetryTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
