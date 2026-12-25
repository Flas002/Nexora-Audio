package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.AudioExportFormat
import com.example.core.model.ExportMode
import com.example.core.model.ReferenceMode
import com.example.core.model.SyncAnalysisResult
import com.example.ui.MainUiState
import com.example.ui.components.NexoraTopBar
import com.example.ui.components.StudioCard
import com.example.ui.components.formatBytesHuman
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors

private val LANGUAGE_PRESETS = listOf(
    "hin" to "Hindi",
    "eng" to "English",
    "tam" to "Tamil",
    "tel" to "Telugu",
    "ben" to "Bengali",
    "spa" to "Spanish",
    "fra" to "French",
    "jpn" to "Japanese",
)

@Composable
fun ExportScreen(
    uiState: MainUiState,
    suggestedFileName: String,
    onSetExportMode: (ExportMode) -> Unit,
    onSetAudioFormat: (AudioExportFormat) -> Unit,
    onSetIncludeOriginalAudio: (Boolean) -> Unit,
    onSetLanguageCode: (String) -> Unit,
    onLaunchSavePicker: () -> Unit,
    onCancelExport: () -> Unit,
    onBack: () -> Unit,
) {
    val result = uiState.currentResult
    val progress = uiState.exportProgress
    val ext = LocalNexoraColors.current
    val canMuxVideo = result?.referenceMode == ReferenceMode.VIDEO

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("export_screen"),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NexoraTopBar(
                    title = "Export & Mux",
                    onBack = onBack,
                )
            }

            if (result == null) {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = "Run an analysis first to export corrected audio or mux into video.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                return@LazyColumn
            }

            // Active Delay Banner
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "APPLIED DELAY OFFSET",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = result.targetName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = SyncAnalysisResult.formatSignedMs(uiState.fineTuneDelayMs),
                            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Export Option A / B
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "EXPORT MODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ExportModeCard(
                        title = ExportMode.CORRECTED_AUDIO.title,
                        subtitle = ExportMode.CORRECTED_AUDIO.subtitle,
                        icon = Icons.Rounded.AudioFile,
                        selected = uiState.exportMode == ExportMode.CORRECTED_AUDIO,
                        enabled = true,
                        onClick = { onSetExportMode(ExportMode.CORRECTED_AUDIO) },
                        modifier = Modifier.testTag("export_mode_audio"),
                    )
                    ExportModeCard(
                        title = ExportMode.MUX_INTO_VIDEO.title,
                        subtitle = if (canMuxVideo) {
                            ExportMode.MUX_INTO_VIDEO.subtitle
                        } else {
                            "Unavailable — current analysis used Reference Audio mode (no video)"
                        },
                        icon = Icons.Rounded.Movie,
                        selected = uiState.exportMode == ExportMode.MUX_INTO_VIDEO,
                        enabled = canMuxVideo,
                        onClick = { if (canMuxVideo) onSetExportMode(ExportMode.MUX_INTO_VIDEO) },
                        modifier = Modifier.testTag("export_mode_video"),
                    )
                }
            }

            // Options Card
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (uiState.exportMode == ExportMode.CORRECTED_AUDIO) {
                            Text(
                                text = "AUDIO FORMAT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            AudioExportFormat.entries.forEach { fmt ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSetAudioFormat(fmt) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = uiState.audioExportFormat == fmt,
                                        onClick = { onSetAudioFormat(fmt) },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(fmt.label, style = MaterialTheme.typography.titleSmall)
                                        Text(fmt.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "MUXING OPTIONS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Preserve Original Audio", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Stream-copies original track when MP4-compatible",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = uiState.includeOriginalAudioInMux,
                                    onCheckedChange = onSetIncludeOriginalAudio,
                                )
                            }
                            Text(
                                text = "DUBBED TRACK LANGUAGE TAG",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LANGUAGE_PRESETS.chunked(4).forEach { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        row.forEach { (code, name) ->
                                            FilterChip(
                                                selected = uiState.outputLanguageCode.equals(code, ignoreCase = true),
                                                onClick = { onSetLanguageCode(code) },
                                                label = { Text(name, maxLines = 1) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Original file is never overwritten. Video is stream-copied lossless without re-encoding. Full MKV subtitle/chapter remuxing requires the custom NDK FFmpeg module.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        Text(
                            text = "Suggested filename: $suggestedFileName",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (uiState.availableStorageBytes > 0L) {
                            Text(
                                text = "Free device storage: ${formatBytesHuman(uiState.availableStorageBytes)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Progress / Result Card
            if (progress.isRunning || progress.isComplete || progress.errorMessage != null) {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when {
                                progress.isRunning -> {
                                    Text(
                                        text = "${(progress.fraction * 100).toInt()}% • ${progress.stageMessage}",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    LinearProgressIndicator(
                                        progress = { progress.fraction.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                    )
                                }
                                progress.isComplete -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ext.syncGood)
                                        Text(
                                            text = "Export Complete",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = ext.syncGood,
                                        )
                                    }
                                    Text(
                                        text = "${progress.outputFileName.orEmpty()} (${formatBytesHuman(progress.outputSizeBytes)})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (progress.warningMessage != null) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.syncWarn)
                                            Text(
                                                text = progress.warningMessage,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ext.syncWarn,
                                            )
                                        }
                                    }
                                }
                                progress.errorMessage != null -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ext.syncError)
                                        Text(
                                            text = progress.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ext.syncError,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Primary Export CTA
            item {
                if (progress.isRunning) {
                    OutlinedButton(
                        onClick = onCancelExport,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("cancel_export_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = ext.syncError)
                        Spacer(Modifier.width(8.dp))
                        Text("Cancel Export", color = ext.syncError)
                    }
                } else {
                    Button(
                        onClick = onLaunchSavePicker,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("choose_save_location_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (uiState.exportMode == ExportMode.MUX_INTO_VIDEO) {
                                "Choose Destination & Mux MP4"
                            } else {
                                "Choose Destination & Export Audio"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportModeCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(if (selected) 1.5.dp else 1.dp, border, MaterialTheme.shapes.large)
            .clickable(enabled = enabled, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick, enabled = enabled)
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
