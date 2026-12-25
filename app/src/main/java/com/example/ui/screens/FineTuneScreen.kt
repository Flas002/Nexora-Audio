package com.example.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.model.PreviewMixMode
import com.example.core.model.SyncAnalysisResult
import com.example.ui.MainUiState
import com.example.ui.components.NexoraTopBar
import com.example.ui.components.StudioCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors

@Composable
fun FineTuneScreen(
    uiState: MainUiState,
    onSetDelayMs: (Long) -> Unit,
    onNudgeDelayMs: (Long) -> Unit,
    onResetDelay: () -> Unit,
    onSetMixMode: (PreviewMixMode) -> Unit,
    onSetAfterMode: (Boolean) -> Unit,
    onTogglePreview: () -> Unit,
    onOpenExport: () -> Unit,
    onBack: () -> Unit,
) {
    val result = uiState.currentResult
    val recommended = result?.recommendedDelayMs ?: 0L
    val current = uiState.fineTuneDelayMs
    val deltaFromRec = current - recommended
    val ext = LocalNexoraColors.current

    var inputText by remember { mutableStateOf(current.toString()) }
    LaunchedEffect(current) {
        if (inputText.toLongOrNull() != current) {
            inputText = current.toString()
        }
    }

    val sliderMin = (recommended - 2500L).coerceAtLeast(-60_000L).toFloat()
    val sliderMax = (recommended + 2500L).coerceAtMost(60_000L).toFloat()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("fine_tune_screen"),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NexoraTopBar(
                    title = "Fine Tune Delay",
                    onBack = onBack,
                )
            }

            // Readout Card
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "ACTIVE OFFSET",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = SyncAnalysisResult.formatSignedMs(current),
                            style = MaterialTheme.typography.displayLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("fine_tune_delay_readout"),
                        )
                        Text(
                            text = "${SyncAnalysisResult.formatSignedSeconds(current)} • " +
                                if (current >= 0) "Delay target" else "Advance target",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Detected: ${SyncAnalysisResult.formatSignedMs(recommended)}  •  Trim: ${SyncAnalysisResult.formatSignedMs(deltaFromRec)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = if (deltaFromRec == 0L) ext.syncGood else ext.accentTeal,
                        )
                    }
                }
            }

            // Slider + Numeric ms Input
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "PRECISION ADJUSTMENT (±2.5s window)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = current.toFloat().coerceIn(sliderMin, sliderMax),
                            onValueChange = { onSetDelayMs(it.toLong()) },
                            valueRange = sliderMin..sliderMax,
                            modifier = Modifier.fillMaxWidth().testTag("fine_tune_slider"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = { text ->
                                    inputText = text
                                    text.toLongOrNull()?.let { onSetDelayMs(it) }
                                },
                                label = { Text("Delay (ms)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                                modifier = Modifier.weight(1f).testTag("fine_tune_ms_input"),
                            )
                            OutlinedButton(
                                onClick = onResetDelay,
                                modifier = Modifier.height(54.dp).testTag("fine_tune_reset_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Reset")
                            }
                        }
                    }
                }
            }

            // Step buttons: -100/-50/-10/-5/-1 and +1/+5/+10/+50/+100
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "STEP NUDGE CONTROLS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StepButtonRow(
                            label = "Advance Target (Negative)",
                            values = listOf(-100L, -50L, -10L, -5L, -1L),
                            onStep = onNudgeDelayMs,
                        )
                        StepButtonRow(
                            label = "Delay Target (Positive)",
                            values = listOf(1L, 5L, 10L, 50L, 100L),
                            onStep = onNudgeDelayMs,
                        )
                    }
                }
            }

            // Before / After Audio Preview Player
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "BEFORE / AFTER AUDIO PREVIEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = !uiState.previewAfterMode,
                                onClick = { onSetAfterMode(false) },
                                label = { Text("Before (0 ms)") },
                                modifier = Modifier.weight(1f).testTag("preview_before_chip"),
                            )
                            FilterChip(
                                selected = uiState.previewAfterMode,
                                onClick = { onSetAfterMode(true) },
                                label = { Text("After (${SyncAnalysisResult.formatSignedMs(current)})") },
                                modifier = Modifier.weight(1f).testTag("preview_after_chip"),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PreviewMixMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = uiState.previewMixMode == mode,
                                    onClick = { onSetMixMode(mode) },
                                    label = { Text(mode.label, maxLines = 1) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Button(
                            onClick = onTogglePreview,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("preview_play_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                imageVector = if (uiState.isPreviewPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (uiState.isPreviewPlaying) "Stop Preview" else "Preview Corrected Sync",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (uiState.statusBannerMessage != null) {
                            Text(
                                text = uiState.statusBannerMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onOpenExport,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("fine_tune_export_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Proceed to Export", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun StepButtonRow(
    label: String,
    values: List<Long>,
    onStep: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            values.forEach { delta ->
                val text = if (delta > 0) "+$delta" else "$delta"
                OutlinedButton(
                    onClick = { onStep(delta) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("step_ms_$text"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
