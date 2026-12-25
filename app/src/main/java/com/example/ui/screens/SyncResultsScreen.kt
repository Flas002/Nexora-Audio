package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.SyncAnalysisResult
import com.example.ui.components.ConfidenceBadge
import com.example.ui.components.NexoraTopBar
import com.example.ui.components.SegmentOffsetChart
import com.example.ui.components.StudioCard
import com.example.ui.components.formatDurationHuman
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors
import java.util.Locale

@Composable
fun SyncResultsScreen(
    result: SyncAnalysisResult?,
    fineTuneDelayMs: Long,
    onOpenFineTune: () -> Unit,
    onOpenExport: () -> Unit,
    onReAnalyze: () -> Unit,
    onBack: () -> Unit,
) {
    val ext = LocalNexoraColors.current

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("sync_results_screen"),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NexoraTopBar(
                    title = "Sync Results",
                    onBack = onBack,
                )
            }

            if (result == null) {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = "No analysis result available. Run an analysis from Home first.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                return@LazyColumn
            }

            // Hero Delay Recommendation Card
            item {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            ),
                        )
                        .padding(24.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "RECOMMENDED TARGET DELAY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = result.formattedDelayMs,
                            style = MaterialTheme.typography.displayLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("recommended_delay_text"),
                        )
                        Text(
                            text = "${result.formattedDelaySeconds}  •  ${result.directionLabel}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                        ConfidenceBadge(confidence = result.confidence)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = result.explanation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (fineTuneDelayMs != result.recommendedDelayMs) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Fine-tuned override active: ${SyncAnalysisResult.formatSignedMs(fineTuneDelayMs)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = ext.accentTeal,
                            )
                        }
                    }
                }
            }

            // Primary Actions: Fine Tune & Export
            item {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenFineTune,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("open_fine_tune_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Fine Tune")
                    }
                    Button(
                        onClick = onOpenExport,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("open_export_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Pattern & Drift Diagnostic Card
            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Timeline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Sync Pattern & Drift Telemetry", style = MaterialTheme.typography.titleMedium)
                        }
                        ResultKeyValueRow("Pattern", result.patternType.displayLabel)
                        ResultKeyValueRow("Match Quality", result.matchQualityLabel)
                        ResultKeyValueRow("Inlier Segments", "${result.inlierCount} of ${result.segments.size} (${result.usableCount} usable)")
                        ResultKeyValueRow(
                            "Drift Slope",
                            String.format(Locale.US, "%+.1f ms/min (%+.0f ppm)", result.driftMsPerMinute, result.driftPpm),
                        )
                        ResultKeyValueRow("Analysis Time", String.format(Locale.US, "%.2f s", result.elapsedMs / 1000.0))
                        ResultKeyValueRow("Engine", result.analysisEngineLabel)

                        if (result.hasSignificantDrift) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = ext.syncWarnContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.syncWarn)
                                    Text(
                                        text = "Progressive drift detected. Common when comparing 23.976 fps, 24 fps, or 25 fps PAL masters.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ext.syncWarn,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Segment Scatter Chart
            if (result.segments.any { it.isUsable }) {
                item {
                    StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "OFFSET CONSENSUS ACROSS TIMELINE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(10.dp))
                            SegmentOffsetChart(
                                segments = result.segments,
                                recommendedDelayMs = result.recommendedDelayMs,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Green dots: accepted inliers  •  Red dots: rejected outliers",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Individual Segment Breakdown
            item {
                Text(
                    text = "INDIVIDUAL SEGMENT RESULTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            items(result.segments, key = { it.index }) { seg ->
                val statusColor = when {
                    seg.isInlier -> ext.syncGood
                    seg.isUsable -> ext.syncWarn
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${seg.positionLabel} (${formatDurationHuman(seg.centerTimeMs)})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (seg.isUsable) SyncAnalysisResult.formatSignedMs(seg.offsetMs) else "Unmatched",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = statusColor,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                append(seg.methodUsed)
                                append(String.format(Locale.US, " • NCC %.2f • Env %.2f • FP %d votes", seg.normalizedCorrelation, seg.envelopeCorrelation, seg.fingerprintVotes))
                                if (!seg.isInlier && seg.isUsable) append(" • OUTLIER")
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (seg.note.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = seg.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onReAnalyze,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reanalyze_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Run New Analysis")
                }
            }
        }
    }
}

@Composable
private fun ResultKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
