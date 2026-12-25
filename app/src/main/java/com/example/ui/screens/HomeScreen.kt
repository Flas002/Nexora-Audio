package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.ReferenceMode
import com.example.core.model.SupportStatus
import com.example.core.model.SyncAnalysisResult
import com.example.ui.MainUiState
import com.example.ui.components.ConfidenceBadge
import com.example.ui.components.NexoraTopBar
import com.example.ui.components.StudioCard
import com.example.ui.components.SupportBadge
import com.example.ui.components.formatBytesHuman
import com.example.ui.components.formatDurationHuman
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors

@Composable
fun HomeScreen(
    uiState: MainUiState,
    recentHistory: List<SyncAnalysisResult>,
    onSelectModeAndOpen: (ReferenceMode) -> Unit,
    onPickTargetAudio: () -> Unit,
    onOpenTrackSelection: () -> Unit,
    onAnalyzeClicked: () -> Unit,
    onOpenHistoryResult: (SyncAnalysisResult) -> Unit,
    onOpenAllHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val ext = LocalNexoraColors.current
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_studio_banner_1798226165318)
    } else null

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("home_screen"),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NexoraTopBar(
                    title = "NEXORA AUDIO SYNC",
                    subtitle = "BY NEXORA • OFFLINE DSP ENGINE",
                    actions = {
                        IconButton(
                            onClick = onOpenAbout,
                            modifier = Modifier.testTag("home_about_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = "About Nexora Audio Sync",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            }

            // Hero Studio Banner
            item {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraLarge),
                ) {
                    AsyncImage(
                        model = R.drawable.img_studio_banner_1798226165318,
                        contentDescription = "Synchronized dual waveform banner",
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 7.5f),
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xE80C0B12),
                                        Color(0x990C0B12),
                                        Color(0x330C0B12),
                                    ),
                                ),
                            ),
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(20.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x33A78BFA))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OfflineBolt,
                                contentDescription = null,
                                tint = Color(0xFFDDD6FE),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "100% OFFLINE • FFT + FINGERPRINT",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFFEDE9FE),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Align dubbed audio\nto the millisecond.",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Multi-segment cross-correlation & drift check",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFC4B5FD),
                        )
                    }
                }
            }

            // Mode Selection Row (Mode A: Reference Video | Mode B: Reference Audio)
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = "1. CHOOSE REFERENCE SOURCE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ModeTile(
                            modifier = Modifier.weight(1f).testTag("mode_video_card"),
                            title = "Reference Video",
                            subtitle = "MKV, MP4, MOV, WebM",
                            icon = Icons.Rounded.Movie,
                            selected = uiState.referenceMode == ReferenceMode.VIDEO,
                            hasFile = uiState.referenceMode == ReferenceMode.VIDEO && uiState.referenceMedia != null,
                            onClick = { onSelectModeAndOpen(ReferenceMode.VIDEO) },
                        )
                        ModeTile(
                            modifier = Modifier.weight(1f).testTag("mode_audio_card"),
                            title = "Reference Audio",
                            subtitle = "WAV, AAC, FLAC, MP3",
                            icon = Icons.Rounded.LibraryMusic,
                            selected = uiState.referenceMode == ReferenceMode.AUDIO,
                            hasFile = uiState.referenceMode == ReferenceMode.AUDIO && uiState.referenceMedia != null,
                            onClick = { onSelectModeAndOpen(ReferenceMode.AUDIO) },
                        )
                    }
                }
            }

            // Active Reference Track Summary
            if (uiState.referenceMedia != null) {
                item {
                    val ref = uiState.referenceMedia
                    val track = uiState.selectedReferenceTrack
                    StudioCard(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .clickable(onClick = onOpenTrackSelection)
                            .testTag("selected_reference_card"),
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (uiState.referenceMode == ReferenceMode.VIDEO) Icons.Rounded.Movie else Icons.Rounded.LibraryMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "REFERENCE • ${ref.containerLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (track != null) {
                                        SupportBadge(
                                            status = if (track.isSupportedByDevice) SupportStatus.SUPPORTED
                                            else SupportStatus.REQUIRES_FFMPEG,
                                        )
                                    }
                                }
                                Text(
                                    text = ref.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(formatDurationHuman(ref.durationMs))
                                        append(" • ")
                                        append(formatBytesHuman(ref.sizeBytes))
                                        if (track != null) {
                                            append(" • ${track.codecName} ${track.displayLanguage}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Change audio track",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Target Dubbed Audio Card
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = "2. SELECT TARGET DUBBED AUDIO",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                    )
                    StudioCard(
                        modifier = Modifier
                            .clickable(onClick = onPickTargetAudio)
                            .testTag("select_target_audio_card"),
                        borderColor = if (uiState.targetMedia != null) {
                            ext.accentTeal.copy(alpha = 0.55f)
                        } else MaterialTheme.colorScheme.outlineVariant,
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (uiState.targetMedia != null) ext.accentTealContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (uiState.isInspectingTarget) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AudioFile,
                                        contentDescription = null,
                                        tint = if (uiState.targetMedia != null) ext.accentTeal
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                if (uiState.targetMedia == null) {
                                    Text(
                                        text = "Select Target Audio",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Choose separate dubbed EAC3, AC3, AAC, FLAC, WAV or MP3",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    val tgt = uiState.targetMedia
                                    val tTrack = uiState.selectedTargetTrack
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "TARGET DUB • ${tgt.containerLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (tTrack?.isSupportedByDevice == false) ext.syncWarn else ext.accentTeal,
                                        )
                                        if (tTrack != null) {
                                            SupportBadge(
                                                status = if (tTrack.isSupportedByDevice) SupportStatus.SUPPORTED
                                                else SupportStatus.REQUIRES_FFMPEG,
                                            )
                                        }
                                    }
                                    Text(
                                        text = tgt.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append(formatDurationHuman(tgt.durationMs))
                                            if (tTrack != null) {
                                                append(" • ${tTrack.codecName} • ${tTrack.sampleRateHz / 1000} kHz ${tTrack.channelLayoutLabel}")
                                                if (tTrack.decoderName?.startsWith("FFmpegKit") == true) {
                                                    append(" • FFmpeg")
                                                }
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Pick target audio",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Inspection error if any
            if (uiState.inspectionError != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = ext.syncErrorContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = ext.syncError,
                            )
                            Text(
                                text = uiState.inspectionError,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.syncError,
                            )
                        }
                    }
                }
            }

            // Primary CTA: Analyze Audio Sync
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Button(
                        onClick = onAnalyzeClicked,
                        enabled = uiState.canStartAnalysis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("analyze_audio_sync_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Analyze Audio Sync",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    val disabledReason = uiState.analyzeDisabledReason
                    if (disabledReason != null) {
                        Spacer(Modifier.height(6.dp))
                        if (uiState.hasUnsupportedSelection) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = ext.syncWarnContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = ext.syncWarn,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = disabledReason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ext.syncWarn,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    TextButton(
                                        onClick = onOpenSettings,
                                        modifier = Modifier.testTag("home_codec_diagnostics_button"),
                                    ) {
                                        Text("Check Live Codec Diagnostics")
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = disabledReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .testTag("analyze_disabled_reason_text"),
                            )
                        }
                    }
                }
            }

            // Recent Analysis History Section
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "RECENT ANALYSES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (recentHistory.isNotEmpty()) {
                        TextButton(
                            onClick = onOpenAllHistory,
                            modifier = Modifier.testTag("see_all_history_button"),
                        ) {
                            Text("View All")
                        }
                    }
                }
            }

            if (recentHistory.isEmpty()) {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 26.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                modifier = Modifier.size(34.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "No analyses yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Your offline delay checks, confidence ratings, and drift reports are saved locally here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(recentHistory.take(4), key = { it.id }) { item ->
                    HistorySummaryRow(
                        result = item,
                        onClick = { onOpenHistoryResult(item) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    hasFile: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
    else MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .border(if (selected) 1.5.dp else 1.dp, border, MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
        color = bg,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (hasFile) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(LocalNexoraColors.current.syncGood),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun HistorySummaryRow(
    result: SyncAnalysisResult,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StudioCard(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("history_item_${result.id}"),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = result.formattedDelayMs,
                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
                ConfidenceBadge(confidence = result.confidence)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = result.targetName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Ref: ${result.referenceName} • ${result.patternType.displayLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
