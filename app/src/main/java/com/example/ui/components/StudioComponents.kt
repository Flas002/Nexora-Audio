package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.SegmentMatchResult
import com.example.core.model.SupportStatus
import com.example.core.model.SyncConfidence
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors
import java.util.Locale

@Composable
fun NexoraTopBar(
    title: String,
    subtitle: String = "NEXORA AUDIO SYNC",
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("top_bar_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Navigate back",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                LocalNexoraColors.current.brandGradientStart,
                                LocalNexoraColors.current.brandGradientEnd,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
    ) {
        content()
    }
}

@Composable
fun ConfidenceBadge(confidence: SyncConfidence, modifier: Modifier = Modifier) {
    val ext = LocalNexoraColors.current
    val (bg, fg, icon) = when (confidence) {
        SyncConfidence.HIGH -> Triple(ext.syncGoodContainer, ext.syncGood, Icons.Rounded.CheckCircle)
        SyncConfidence.MEDIUM -> Triple(ext.accentTealContainer, ext.accentTeal, Icons.Rounded.CheckCircle)
        SyncConfidence.LOW -> Triple(ext.syncWarnContainer, ext.syncWarn, Icons.Rounded.WarningAmber)
        SyncConfidence.MANUAL_VERIFICATION_REQUIRED -> Triple(ext.syncErrorContainer, ext.syncError, Icons.Rounded.ErrorOutline)
    }

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = confidence.displayLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
        )
    }
}

@Composable
fun SupportBadge(status: SupportStatus, modifier: Modifier = Modifier) {
    val ext = LocalNexoraColors.current
    val (bg, fg) = when (status) {
        SupportStatus.SUPPORTED -> ext.syncGoodContainer to ext.syncGood
        SupportStatus.DEVICE_DEPENDENT -> ext.syncWarnContainer to ext.syncWarn
        SupportStatus.REQUIRES_FFMPEG -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
        SupportStatus.UNSUPPORTED -> ext.syncErrorContainer to ext.syncError
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
        )
    }
}

@Composable
fun WaveformDualPreview(
    refBars: FloatArray,
    targetBars: FloatArray,
    modifier: Modifier = Modifier,
) {
    val refColor = MaterialTheme.colorScheme.primary
    val tgtColor = LocalNexoraColors.current.accentTeal
    val centerLine = MaterialTheme.colorScheme.outlineVariant

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
    ) {
        val midY = size.height / 2f
        drawLine(
            color = centerLine,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.dp.toPx(),
        )
        val count = maxOf(refBars.size, targetBars.size, 1)
        val step = size.width / count.toFloat()
        val barW = (step * 0.58f).coerceAtLeast(1.5.dp.toPx())

        for (i in 0 until count) {
            val x = i * step + (step - barW) / 2f
            val rAmp = refBars.getOrElse(i) { 0.08f }.coerceIn(0.05f, 1f)
            val tAmp = targetBars.getOrElse(i) { 0.08f }.coerceIn(0.05f, 1f)
            val rH = rAmp * (midY - 4.dp.toPx())
            val tH = tAmp * (midY - 4.dp.toPx())

            // Top: Reference track waveform
            drawRoundRect(
                color = refColor.copy(alpha = 0.85f),
                topLeft = Offset(x, midY - rH - 1.dp.toPx()),
                size = Size(barW, rH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            // Bottom: Target track waveform
            drawRoundRect(
                color = tgtColor.copy(alpha = 0.85f),
                topLeft = Offset(x, midY + 1.dp.toPx()),
                size = Size(barW, tH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
        }
    }
}

@Composable
fun SegmentOffsetChart(
    segments: List<SegmentMatchResult>,
    recommendedDelayMs: Long,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val inlierColor = LocalNexoraColors.current.syncGood
    val outlierColor = LocalNexoraColors.current.syncError
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    val usable = segments.filter { it.isUsable }
    if (usable.isEmpty()) return

    val minOff = minOf(usable.minOf { it.offsetMs }, recommendedDelayMs) - 40L
    val maxOff = maxOf(usable.maxOf { it.offsetMs }, recommendedDelayMs) + 40L
    val span = (maxOff - minOff).coerceAtLeast(80L).toFloat()

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp),
        ) {
            val padH = 14.dp.toPx()
            val padV = 12.dp.toPx()
            val usableW = size.width - padH * 2f
            val usableH = size.height - padV * 2f

            fun yFor(ms: Long): Float {
                val frac = (ms - minOff).toFloat() / span
                return size.height - padV - frac * usableH
            }

            // Recommended baseline
            val recY = yFor(recommendedDelayMs)
            drawLine(
                color = lineColor.copy(alpha = 0.65f),
                start = Offset(padH, recY),
                end = Offset(size.width - padH, recY),
                strokeWidth = 1.5.dp.toPx(),
            )
            // Outer grid bounds
            drawLine(gridColor, Offset(padH, padV), Offset(size.width - padH, padV), 1.dp.toPx())
            drawLine(gridColor, Offset(padH, size.height - padV), Offset(size.width - padH, size.height - padV), 1.dp.toPx())

            if (usable.size >= 2) {
                val path = Path()
                usable.forEachIndexed { idx, seg ->
                    val x = padH + (idx.toFloat() / (usable.size - 1)) * usableW
                    val y = yFor(seg.offsetMs)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = lineColor.copy(alpha = 0.4f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            usable.forEachIndexed { idx, seg ->
                val x = if (usable.size == 1) size.width / 2f else padH + (idx.toFloat() / (usable.size - 1)) * usableW
                val y = yFor(seg.offsetMs)
                val dotColor = if (seg.isInlier) inlierColor else outlierColor
                drawCircle(dotColor.copy(alpha = 0.28f), radius = 9.dp.toPx(), center = Offset(x, y))
                drawCircle(dotColor, radius = 4.5.dp.toPx(), center = Offset(x, y))
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Min: ${minOff + 40} ms",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Rec: ${if (recommendedDelayMs > 0) "+$recommendedDelayMs" else "$recommendedDelayMs"} ms",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Max: ${maxOff - 40} ms",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatDurationHuman(ms: Long): String {
    if (ms <= 0L) return "—"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

fun formatBytesHuman(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
