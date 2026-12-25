package com.example.core.sync

import android.net.Uri
import com.example.core.audio.AndroidMediaEngine
import com.example.core.dsp.AudioResampler
import com.example.core.dsp.OffsetEstimator
import com.example.core.ffmpeg.FfmpegNativeBridge
import com.example.core.model.AnalysisPreset
import com.example.core.model.AnalysisProgress
import com.example.core.model.AnalysisStage
import com.example.core.model.AudioTrackInfo
import com.example.core.model.MediaFileInfo
import com.example.core.model.ReferenceMode
import com.example.core.model.SegmentMatchResult
import com.example.core.model.SyncAnalysisResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Orchestrates multi-segment streaming audio extraction, DSP cross-correlation,
 * Audalign-style constellation fingerprinting, outlier rejection, and drift detection.
 *
 * Returns real preview buffers for the Fine Tune AudioTrack player as well.
 */
class AudioSyncEngine(private val mediaEngine: AndroidMediaEngine) {

    data class RunOutput(
        val result: SyncAnalysisResult,
        val previewRefSamples: FloatArray,
        val previewTargetSamples: FloatArray,
        val previewSampleRateHz: Int,
    )

    suspend fun analyze(
        referenceMode: ReferenceMode,
        referenceInfo: MediaFileInfo,
        referenceTrack: AudioTrackInfo,
        targetInfo: MediaFileInfo,
        targetTrack: AudioTrackInfo,
        preset: AnalysisPreset,
        maxSearchWindowSec: Int,
        onProgress: (AnalysisProgress) -> Unit,
    ): RunOutput = withContext(Dispatchers.Default) {
        val startWall = System.currentTimeMillis()
        fun elapsed() = System.currentTimeMillis() - startWall

        onProgress(
            AnalysisProgress(
                stage = AnalysisStage.VALIDATING,
                fraction = 0.04f,
                detailMessage = "Validating media streams and free storage…",
                totalSegments = preset.segmentCount,
                elapsedMs = elapsed(),
            ),
        )

        if (!referenceTrack.isSupportedByDevice) {
            throw IllegalStateException(
                "Reference track codec (${referenceTrack.codecName}) is not supported by this device's decoders.",
            )
        }
        if (!targetTrack.isSupportedByDevice) {
            throw IllegalStateException(
                "Target audio codec (${targetTrack.codecName}) is not supported by this device's decoders.",
            )
        }
        if (!mediaEngine.hasEnoughStorage(20L * 1024L * 1024L)) {
            throw IllegalStateException("Insufficient storage space for temporary analysis buffers (need ≥ 84 MB free).")
        }

        val refDuration = max(referenceTrack.durationMs, referenceInfo.durationMs)
        val tgtDuration = max(targetTrack.durationMs, targetInfo.durationMs)
        val commonDuration = min(refDuration, tgtDuration)

        if (commonDuration < 3_000L) {
            throw IllegalStateException("Selected media is too short (${commonDuration} ms) for reliable multi-segment analysis.")
        }

        val effectiveSearchSec = maxSearchWindowSec.coerceIn(5, 90)
        val maxLagMs = effectiveSearchSec * 1000L
        val segDurationMs = min(preset.segmentDurationSec * 1000L, max(4_000L, commonDuration / 2L))
        // Target window adds extra margin equal to search window (capped safely so RAM stays tiny)
        val padMs = min(maxLagMs, 15_000L)

        val positions = buildSegmentPositions(commonDuration, segDurationMs, preset.segmentCount)
        val refUri = Uri.parse(referenceInfo.uriString)
        val tgtUri = Uri.parse(targetInfo.uriString)

        val segmentResults = ArrayList<SegmentMatchResult>(positions.size)
        var bestPreviewRef = FloatArray(0)
        var bestPreviewTgt = FloatArray(0)
        var bestPreviewQuality = -1.0

        for ((idx, spec) in positions.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (label, centerMs) = spec
            val baseProgress = 0.08f + (idx.toFloat() / positions.size) * 0.80f

            onProgress(
                AnalysisProgress(
                    stage = AnalysisStage.DECODING_SEGMENTS,
                    fraction = baseProgress,
                    detailMessage = "Decoding $label segment (${formatTime(centerMs)})…",
                    completedSegments = idx,
                    totalSegments = positions.size,
                    elapsedMs = elapsed(),
                    liveSegmentResults = segmentResults.toList(),
                ),
            )

            val refStartMs = (centerMs - segDurationMs / 2L).coerceIn(0L, max(0L, refDuration - 2_000L))
            val tgtStartMs = (centerMs - segDurationMs / 2L - padMs).coerceIn(0L, max(0L, tgtDuration - 2_000L))
            val tgtReadMs = min(segDurationMs + padMs * 2L, max(2_000L, tgtDuration - tgtStartMs))

            val refDecoded = mediaEngine.decodeWindowMono(
                uri = refUri,
                displayName = referenceInfo.displayName,
                trackIndex = referenceTrack.trackIndex,
                startMs = refStartMs,
                durationMs = segDurationMs,
                targetSampleRateHz = AudioResampler.ANALYSIS_SAMPLE_RATE,
                audioStreamOrdinal = referenceTrack.audioStreamOrdinal,
            )

            val tgtDecoded = mediaEngine.decodeWindowMono(
                uri = tgtUri,
                displayName = targetInfo.displayName,
                trackIndex = targetTrack.trackIndex,
                startMs = tgtStartMs,
                durationMs = tgtReadMs,
                targetSampleRateHz = AudioResampler.ANALYSIS_SAMPLE_RATE,
                audioStreamOrdinal = targetTrack.audioStreamOrdinal,
            )

            currentCoroutineContext().ensureActive()

            onProgress(
                AnalysisProgress(
                    stage = AnalysisStage.CROSS_CORRELATING,
                    fraction = baseProgress + (0.4f / positions.size) * 0.80f,
                    detailMessage = "Analyzing $label with FFT NCC, GCC-PHAT & Fingerprinting…",
                    completedSegments = idx,
                    totalSegments = positions.size,
                    elapsedMs = elapsed(),
                    liveSegmentResults = segmentResults.toList(),
                ),
            )

            // Account for the exact window start difference so returned offsetMs is global (ref - target)
            val rawSeg = OffsetEstimator.analyzeSegment(
                index = idx,
                positionLabel = label,
                centerTimeMs = centerMs,
                refWindowRaw = refDecoded.monoSamples,
                tgtWindowRaw = tgtDecoded.monoSamples,
                sampleRateHz = AudioResampler.ANALYSIS_SAMPLE_RATE,
                maxLagMs = maxLagMs,
            )
            // Global offset correction:
            // rawLag = refLocal - tgtLocal. Since refGlobal = refStartMs + refLocal, tgtGlobal = tgtStartMs + tgtLocal:
            // globalLag = refGlobal - tgtGlobal = rawLag + (refStartMs - tgtStartMs)
            val windowDeltaMs = refStartMs - tgtStartMs
            val correctedSeg = rawSeg.copy(
                offsetMs = if (rawSeg.isUsable) rawSeg.offsetMs + windowDeltaMs else rawSeg.offsetMs,
                rawOffsetSubMs = if (rawSeg.isUsable) rawSeg.rawOffsetSubMs + windowDeltaMs else rawSeg.rawOffsetSubMs,
            )
            segmentResults.add(correctedSeg)

            if (correctedSeg.qualityScore > bestPreviewQuality && refDecoded.monoSamples.isNotEmpty()) {
                bestPreviewQuality = correctedSeg.qualityScore
                val clipSamples = min(AudioResampler.ANALYSIS_SAMPLE_RATE * 10, refDecoded.monoSamples.size)
                bestPreviewRef = refDecoded.monoSamples.copyOf(clipSamples)
                // Slice target centered around refStartMs so preview delayMs shifts align cleanly
                val tgtShiftSamples = (((refStartMs - tgtStartMs) * AudioResampler.ANALYSIS_SAMPLE_RATE) / 1000L).toInt()
                    .coerceIn(0, max(0, tgtDecoded.monoSamples.size - 1))
                val tgtEnd = min(tgtDecoded.monoSamples.size, tgtShiftSamples + clipSamples)
                bestPreviewTgt = if (tgtEnd > tgtShiftSamples) {
                    tgtDecoded.monoSamples.copyOfRange(tgtShiftSamples, tgtEnd)
                } else {
                    tgtDecoded.monoSamples.copyOf(min(clipSamples, tgtDecoded.monoSamples.size))
                }
            }

            onProgress(
                AnalysisProgress(
                    stage = AnalysisStage.FINGERPRINTING,
                    fraction = baseProgress + (0.9f / positions.size) * 0.80f,
                    detailMessage = "Matched $label: ${correctedSeg.offsetMs} ms (${correctedSeg.methodUsed})",
                    completedSegments = idx + 1,
                    totalSegments = positions.size,
                    elapsedMs = elapsed(),
                    liveSegmentResults = segmentResults.toList(),
                ),
            )
        }

        currentCoroutineContext().ensureActive()

        onProgress(
            AnalysisProgress(
                stage = AnalysisStage.ESTIMATING_OFFSET,
                fraction = 0.92f,
                detailMessage = "Applying MAD outlier rejection & drift regression…",
                completedSegments = positions.size,
                totalSegments = positions.size,
                elapsedMs = elapsed(),
                liveSegmentResults = segmentResults.toList(),
            ),
        )

        val summary = OffsetEstimator.aggregate(segmentResults)

        val result = SyncAnalysisResult(
            referenceMode = referenceMode,
            referenceName = referenceInfo.displayName,
            referenceUri = referenceInfo.uriString,
            referenceTrackIndex = referenceTrack.trackIndex,
            referenceCodec = "${referenceTrack.codecName} ${referenceTrack.channelLayoutLabel}",
            referenceDurationMs = refDuration,
            referenceSampleRate = referenceTrack.sampleRateHz,
            referenceChannels = referenceTrack.channelCount,
            targetName = targetInfo.displayName,
            targetUri = targetInfo.uriString,
            targetCodec = "${targetTrack.codecName} ${targetTrack.channelLayoutLabel}",
            targetDurationMs = tgtDuration,
            targetSampleRate = targetTrack.sampleRateHz,
            targetChannels = targetTrack.channelCount,
            recommendedDelayMs = summary.recommendedDelayMs,
            confidence = summary.confidence,
            patternType = summary.patternType,
            driftMsPerMinute = summary.driftMsPerMinute,
            driftPpm = summary.driftPpm,
            hasSignificantDrift = summary.hasSignificantDrift,
            matchQualityLabel = summary.matchQualityLabel,
            explanation = summary.explanation,
            analysisEngineLabel = FfmpegNativeBridge.engineSummary,
            presetUsed = preset,
            elapsedMs = elapsed(),
            segments = summary.segments,
            inlierCount = summary.inlierCount,
            usableCount = summary.usableCount,
            userFineTuneDelayMs = summary.recommendedDelayMs,
        )

        RunOutput(
            result = result,
            previewRefSamples = bestPreviewRef,
            previewTargetSamples = bestPreviewTgt,
            previewSampleRateHz = AudioResampler.ANALYSIS_SAMPLE_RATE,
        )
    }

    private fun buildSegmentPositions(
        commonDurationMs: Long,
        segDurationMs: Long,
        count: Int,
    ): List<Pair<String, Long>> {
        if (commonDurationMs < 20_000L || count <= 1) {
            return listOf("Full Clip" to (commonDurationMs / 2L))
        }
        // Avoid black opening logos and end credits by sampling between 8% and 88%
        val startFrac = 0.08
        val endFrac = 0.88
        val labelsForCount = when (count) {
            3 -> listOf("Beginning", "Middle", "End")
            5 -> listOf("Beginning", "Early Mid", "Middle", "Late Mid", "End")
            7 -> listOf("Intro", "Early", "Pre-Mid", "Middle", "Post-Mid", "Late", "Outro")
            else -> List(count) { "Segment ${it + 1}" }
        }
        return List(count) { i ->
            val frac = startFrac + (endFrac - startFrac) * (i.toDouble() / (count - 1).toDouble())
            val center = (commonDurationMs * frac).toLong()
                .coerceIn(segDurationMs / 2L, max(segDurationMs / 2L, commonDurationMs - segDurationMs / 2L))
            labelsForCount[i] to center
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = ms / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}
