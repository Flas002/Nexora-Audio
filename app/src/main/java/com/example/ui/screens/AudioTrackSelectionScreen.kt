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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.AudioTrackInfo
import com.example.core.model.SupportStatus
import com.example.ui.MainUiState
import com.example.ui.components.NexoraTopBar
import com.example.ui.components.StudioCard
import com.example.ui.components.SupportBadge
import com.example.ui.components.formatDurationHuman
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors

@Composable
fun AudioTrackSelectionScreen(
    uiState: MainUiState,
    onSelectTrack: (AudioTrackInfo) -> Unit,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
) {
    val media = uiState.referenceMedia
    val ext = LocalNexoraColors.current

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("audio_track_selection_screen"),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                NexoraTopBar(
                    title = "Audio Track Selection",
                    onBack = onBack,
                )
            }

            if (media != null) {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "SOURCE CONTAINER • ${media.containerLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = media.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Select the original reference audio stream to align against.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(media.audioTracks, key = { it.trackIndex }) { track ->
                    val selected = uiState.selectedReferenceTrack?.trackIndex == track.trackIndex
                    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

                    Surface(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .border(if (selected) 1.5.dp else 1.dp, border, MaterialTheme.shapes.large)
                            .clickable { onSelectTrack(track) }
                            .testTag("audio_track_card_${track.trackIndex}"),
                        shape = MaterialTheme.shapes.large,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectTrack(track) },
                            )
                            Spacer(Modifier.width(4.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${track.codecName} • ${track.displayLanguage}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    SupportBadge(
                                        status = if (track.isSupportedByDevice) SupportStatus.SUPPORTED
                                        else SupportStatus.REQUIRES_FFMPEG,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = buildString {
                                        append(track.channelLayoutLabel)
                                        append(" • ${track.sampleRateHz} Hz")
                                        if (track.bitrateBps > 0) {
                                            append(" • ${track.bitrateBps / 1000} kbps")
                                        }
                                        append(" • ${formatDurationHuman(track.durationMs)}")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = track.decoderName ?: "No platform decoder (${track.mimeType})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (track.isSupportedByDevice) MaterialTheme.colorScheme.onSurfaceVariant else ext.syncWarn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (uiState.selectedReferenceTrack != null && !uiState.selectedReferenceTrack.isSupportedByDevice) {
                    item {
                        Surface(
                            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = ext.syncWarnContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.syncWarn)
                                Text(
                                    text = "This codec has no hardware/software decoder on this device. Build with the custom ARM64 FFmpeg module or choose another track.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.syncWarn,
                                )
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = onConfirm,
                        enabled = uiState.selectedReferenceTrack?.isSupportedByDevice == true,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("confirm_reference_track_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = "Use Selected Track",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
            } else {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(
                            modifier = Modifier.padding(28.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(8.dp))
                            Text("No reference media loaded yet.", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
