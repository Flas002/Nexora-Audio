package com.example.core.dsp

import com.example.core.model.SegmentMatchResult
import com.example.core.model.SyncConfidence
import com.example.core.model.SyncPatternType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class OffsetEstimationSummary(
    val recommendedDelayMs: Long,
    val confidence: SyncConfidence,
    val patternType: SyncPatternType,
    val driftMsPerMinute: Double,
    val driftPpm: Double,
    val hasSignificantDrift: Boolean,
    val matchQualityLabel: String,
    val explanation: String,
    val segments: List<SegmentMatchResult>,
    val inlierCount: Int,
    val usableCount: Int,
)

/**
 * Combines FFT GCC-PHAT, waveform NCC, onset-envelope NCC, and Audalign-style
 * constellation fingerprinting across multiple segments. Applies MAD outlier rejection
 * and Theil-Sen robust linear regression to detect progressive drift, cuts, or low confidence.
 */
object OffsetEstimator {

    const val ENVELOPE_HOP_SAMPLES = 80 // 10 ms per envelope frame at 8 kHz

    /**
     * Analyzes a single aligned segment window pair around [centerTimeMs].
     */
    fun analyzeSegment(
        index: Int,
        positionLabel: String,
        centerTimeMs: Long,
        refWindowRaw: FloatArray,
        tgtWindowRaw: FloatArray,
        sampleRateHz: Int,
        maxLagMs: Long,
    ): SegmentMatchResult {
        val ref = AudioResampler.highPassFilter(refWindowRaw, sampleRateHz)
        val tgt = AudioResampler.highPassFilter(tgtWindowRaw, sampleRateHz)

        val refRms = AudioResampler.computeRms(ref)
        val tgtRms = AudioResampler.computeRms(tgt)
        val refWave = AudioResampler.computeWaveformPreview(ref, 72)
        val tgtWave = AudioResampler.computeWaveformPreview(tgt, 72)

        if (refRms < 0.004 || tgtRms < 0.004) {
            return SegmentMatchResult(
                index = index,
                positionLabel = positionLabel,
                centerTimeMs = centerTimeMs,
                offsetMs = 0L,
                rawOffsetSubMs = 0.0,
                normalizedCorrelation = 0.0,
                envelopeCorrelation = 0.0,
                fingerprintVotes = 0,
                peakToSidelobeRatio = 0.0,
                qualityScore = 0.0,
                methodUsed = "Skipped (Silent)",
                isInlier = false,
                isUsable = false,
                refWaveformPreview = refWave,
                targetWaveformPreview = tgtWave,
                note = "Low audio energy / silence detected in this window.",
            )
        }

        val maxLagSamples = ((maxLagMs * sampleRateHz) / 1000L).toInt().coerceAtLeast(1)

        // 1. Direct waveform Normalized Cross-Correlation (exact for same stems / identical audio)
        val nccRes = CrossCorrelator.correlate(
            reference = ref,
            target = tgt,
            maxLagSamples = maxLagSamples,
            useGccPhat = false,
        )

        // 2. GCC-PHAT whitened cross-correlation (sharp peaks for reverberant/compressed codecs)
        val phatRes = CrossCorrelator.correlate(
            reference = ref,
            target = tgt,
            maxLagSamples = maxLagSamples,
            useGccPhat = true,
        )

        // 3. Onset-energy envelope NCC (resilient when dialogue language differs completely!)
        val refEnv = AudioResampler.computeOnsetEnvelope(ref, ENVELOPE_HOP_SAMPLES)
        val tgtEnv = AudioResampler.computeOnsetEnvelope(tgt, ENVELOPE_HOP_SAMPLES)
        val envMaxLag = max(1, maxLagSamples / ENVELOPE_HOP_SAMPLES)
        val envRes = CrossCorrelator.correlate(
            reference = refEnv,
            target = tgtEnv,
            maxLagSamples = envMaxLag,
            useGccPhat = false,
        )

        // 4. Audalign-inspired spectral constellation fingerprinting
        val fpRes = AudioFingerprinter.match(
            reference = ref,
            target = tgt,
            sampleRateHz = sampleRateHz,
            maxLagMs = maxLagMs,
        )

        val msPerSample = 1000.0 / sampleRateHz
        val msPerEnvFrame = 1000.0 * ENVELOPE_HOP_SAMPLES / sampleRateHz

        val nccOffsetMs = nccRes.lagSamples * msPerSample
        val phatOffsetMs = phatRes.lagSamples * msPerSample
        val envOffsetMs = envRes.lagSamples * msPerEnvFrame
        val fpOffsetMs = fpRes.offsetMs.toDouble()

        // Normalize heuristic strength of each method (NOT displayed as fake accuracy %)
        val nccScore = if (nccRes.valid) {
            (nccRes.peakValue * 0.6 + ((nccRes.zScore - 3.0).coerceIn(0.0, 10.0) / 10.0) * 0.4)
        } else 0.0

        val phatScore = if (phatRes.valid && phatRes.zScore > 4.2) {
            (((phatRes.peakToSidelobeRatio - 1.15).coerceIn(0.0, 2.5)) / 2.5) * 0.65 +
                (((phatRes.zScore - 4.0).coerceIn(0.0, 16.0)) / 16.0) * 0.35
        } else 0.0

        val envScore = if (envRes.valid) {
            (envRes.peakValue * 0.55 + ((envRes.zScore - 2.5).coerceIn(0.0, 9.0) / 9.0) * 0.45)
        } else 0.0

        val fpScore = if (fpRes.valid) {
            (min(fpRes.voteCount, 40) / 40.0) * 0.55 +
                (min(fpRes.voteRatio - 1.0, 4.0).coerceAtLeast(0.0) / 4.0) * 0.45
        } else 0.0

        // Check cross-method consensus within 120 ms for high trust boost
        val candidates = buildList {
            if (nccRes.valid && nccRes.zScore >= 3.5) add(Triple("Waveform NCC", nccOffsetMs, nccScore))
            if (phatRes.valid && phatRes.zScore >= 5.0) add(Triple("GCC-PHAT", phatOffsetMs, phatScore))
            if (envRes.valid && envRes.zScore >= 3.0 && envRes.peakValue >= 0.16) {
                add(Triple("Onset Envelope", envOffsetMs, envScore))
            }
            if (fpRes.valid && fpRes.voteCount >= 8 && fpRes.voteRatio >= 1.35) {
                add(Triple("Fingerprint", fpOffsetMs, fpScore))
            }
        }

        val chosen: Triple<String, Double, Double>
        var consensusNote = ""
        if (candidates.isEmpty()) {
            // Fall back to strongest raw estimate marked low quality
            chosen = Triple(
                "Weak Correlation",
                if (envRes.valid) envOffsetMs else nccOffsetMs,
                max(nccScore, envScore) * 0.5,
            )
            consensusNote = "No method produced a peak clearly above the noise floor."
        } else {
            // Prefer GCC-PHAT or Waveform NCC when they agree cleanly, else highest scoring cluster
            var bestClusterScore = -1.0
            var bestCandidate = candidates.first()
            for (c in candidates) {
                val supporters = candidates.count { abs(it.second - c.second) <= 120.0 }
                val combined = c.third + (supporters - 1) * 0.28
                if (combined > bestClusterScore) {
                    bestClusterScore = combined
                    bestCandidate = c
                }
            }
            // If fingerprint or envelope won the cluster, refine to sub-ms using NCC/PHAT if within 80 ms
            val fineRefiner = candidates
                .filter { (it.first == "GCC-PHAT" || it.first == "Waveform NCC") && abs(it.second - bestCandidate.second) <= 80.0 }
                .maxByOrNull { it.third }

            val finalOffset = fineRefiner?.second ?: bestCandidate.second
            val finalMethod = if (fineRefiner != null && fineRefiner.first != bestCandidate.first) {
                "${bestCandidate.first} + ${fineRefiner.first}"
            } else {
                bestCandidate.first
            }

            val agreeingMethods = candidates.count { abs(it.second - finalOffset) <= 120.0 }
            val quality = (bestCandidate.third * 0.8 + (agreeingMethods - 1) * 0.16).coerceIn(0.0, 1.0)
            chosen = Triple(finalMethod, finalOffset, quality)
            consensusNote = if (agreeingMethods >= 2) {
                "$agreeingMethods independent methods agreed within ±120 ms."
            } else {
                "Single-method peak (${bestCandidate.first})."
            }
        }

        val isUsable = chosen.third >= 0.30 && (
            (nccRes.valid && nccRes.zScore >= 3.5 && nccRes.peakValue >= 0.14) ||
                (phatRes.valid && phatRes.zScore >= 5.5 && phatRes.peakToSidelobeRatio >= 1.25) ||
                (envRes.valid && envRes.zScore >= 3.5 && envRes.peakValue >= 0.20) ||
                (fpRes.valid && fpRes.voteCount >= 10 && fpRes.voteRatio >= 1.5)
            )

        return SegmentMatchResult(
            index = index,
            positionLabel = positionLabel,
            centerTimeMs = centerTimeMs,
            offsetMs = chosen.second.roundToLong(),
            rawOffsetSubMs = chosen.second,
            normalizedCorrelation = if (nccRes.valid) nccRes.peakValue else 0.0,
            envelopeCorrelation = if (envRes.valid) envRes.peakValue else 0.0,
            fingerprintVotes = fpRes.voteCount,
            peakToSidelobeRatio = max(nccRes.peakToSidelobeRatio, phatRes.peakToSidelobeRatio),
            qualityScore = chosen.third,
            methodUsed = chosen.first,
            isInlier = isUsable,
            isUsable = isUsable,
            refWaveformPreview = refWave,
            targetWaveformPreview = tgtWave,
            note = consensusNote,
        )
    }

    /**
     * Aggregates multi-segment match results into a robust recommendation with
     * MAD outlier rejection, progressive drift detection, and honest confidence classification.
     */
    fun aggregate(segments: List<SegmentMatchResult>): OffsetEstimationSummary {
        if (segments.isEmpty()) {
            return OffsetEstimationSummary(
                recommendedDelayMs = 0L,
                confidence = SyncConfidence.MANUAL_VERIFICATION_REQUIRED,
                patternType = SyncPatternType.INSUFFICIENT_MATERIAL,
                driftMsPerMinute = 0.0,
                driftPpm = 0.0,
                hasSignificantDrift = false,
                matchQualityLabel = "No Audio Data",
                explanation = "No audio segments could be decoded from the selected media.",
                segments = emptyList(),
                inlierCount = 0,
                usableCount = 0,
            )
        }

        val usable = segments.filter { it.isUsable }
        if (usable.isEmpty()) {
            val bestAttempt = segments.maxByOrNull { it.qualityScore }
            return OffsetEstimationSummary(
                recommendedDelayMs = bestAttempt?.offsetMs ?: 0L,
                confidence = SyncConfidence.MANUAL_VERIFICATION_REQUIRED,
                patternType = SyncPatternType.INSUFFICIENT_MATERIAL,
                driftMsPerMinute = 0.0,
                driftPpm = 0.0,
                hasSignificantDrift = false,
                matchQualityLabel = "Insufficient Match",
                explanation = "None of the analyzed segments showed a correlation peak clearly above the noise floor. Tracks may be completely different edits, heavily altered, or outside the current search window.",
                segments = segments.map { it.copy(isInlier = false) },
                inlierCount = 0,
                usableCount = 0,
            )
        }

        // First test progressive drift via Theil-Sen median slope over usable segments
        val driftInfo = if (usable.size >= 3) estimateRobustLinearDrift(usable) else null
        val significantDrift = driftInfo != null &&
            abs(driftInfo.slopeMsPerMin) >= 18.0 &&
            driftInfo.residualSpreadMs <= 85.0 &&
            driftInfo.timeSpanMinutes >= 0.08

        val offsetsSorted = usable.map { it.rawOffsetSubMs }.sorted()
        val medianOffset = median(offsetsSorted)
        val mad = median(offsetsSorted.map { abs(it - medianOffset) }.sorted())
        // Robust inlier threshold: max(60 ms, 3.0 * scaled MAD)
        val constantToleranceMs = max(60.0, 3.0 * mad * 1.4826)

        val updatedSegments = segments.map { seg ->
            if (!seg.isUsable) {
                seg.copy(isInlier = false)
            } else if (significantDrift && driftInfo != null) {
                val expected = driftInfo.interceptMs + driftInfo.slopeMsPerMin * (seg.centerTimeMs / 60000.0)
                seg.copy(isInlier = abs(seg.rawOffsetSubMs - expected) <= 110.0)
            } else {
                seg.copy(isInlier = abs(seg.rawOffsetSubMs - medianOffset) <= constantToleranceMs)
            }
        }

        val inliers = updatedSegments.filter { it.isInlier }
        val outliers = usable.size - inliers.size

        // Compute weighted mean of inliers for final delay recommendation
        val recommendedMs = if (significantDrift && driftInfo != null) {
            // Recommend start-anchored offset (t=0) OR midpoint if user checks drift details
            val midTimeMin = usable.map { it.centerTimeMs / 60000.0 }.average()
            (driftInfo.interceptMs + driftInfo.slopeMsPerMin * midTimeMin).roundToLong()
        } else if (inliers.isNotEmpty()) {
            var wSum = 0.0
            var totalW = 0.0
            for (s in inliers) {
                val w = max(0.1, s.qualityScore * s.qualityScore)
                wSum += s.rawOffsetSubMs * w
                totalW += w
            }
            (wSum / totalW).roundToLong()
        } else {
            medianOffset.roundToLong()
        }

        val avgQuality = if (inliers.isNotEmpty()) inliers.map { it.qualityScore }.average() else 0.0
        val spreadMs = if (inliers.size >= 2) {
            val vals = inliers.map { it.rawOffsetSubMs }
            vals.max() - vals.min()
        } else {
            0.0
        }

        val pattern = when {
            significantDrift -> SyncPatternType.PROGRESSIVE_DRIFT
            usable.size >= 3 && outliers >= 1 && inliers.size >= 2 -> SyncPatternType.EDITED_OR_MISSING_SCENES
            usable.size >= 3 && spreadMs > 160.0 -> SyncPatternType.VARIABLE_SYNC
            inliers.size >= 2 && spreadMs <= 120.0 -> SyncPatternType.CONSTANT_DELAY
            usable.size == 1 && avgQuality >= 0.45 -> SyncPatternType.CONSTANT_DELAY
            else -> SyncPatternType.LOW_CONFIDENCE
        }

        val confidence = when {
            pattern == SyncPatternType.PROGRESSIVE_DRIFT && inliers.size >= 3 -> SyncConfidence.MEDIUM
            pattern == SyncPatternType.VARIABLE_SYNC -> SyncConfidence.LOW
            inliers.size >= 3 && avgQuality >= 0.62 && spreadMs <= 35.0 && outliers == 0 -> SyncConfidence.HIGH
            inliers.size >= 2 && avgQuality >= 0.46 && spreadMs <= 80.0 -> SyncConfidence.MEDIUM
            inliers.size == 1 && avgQuality >= 0.55 -> SyncConfidence.LOW
            else -> SyncConfidence.MANUAL_VERIFICATION_REQUIRED
        }

        val qualityLabel = when (confidence) {
            SyncConfidence.HIGH -> "Strong Consensus"
            SyncConfidence.MEDIUM -> if (significantDrift) "Drift Detected" else "Good Consensus"
            SyncConfidence.LOW -> "Partial / Variable"
            SyncConfidence.MANUAL_VERIFICATION_REQUIRED -> "Unverified"
        }

        val explanation = buildExplanation(
            pattern = pattern,
            confidence = confidence,
            inlierCount = inliers.size,
            usableCount = usable.size,
            totalCount = segments.size,
            spreadMs = spreadMs,
            outliers = outliers,
            driftMsPerMin = driftInfo?.slopeMsPerMin ?: 0.0,
            driftPpm = driftInfo?.ppm ?: 0.0,
        )

        return OffsetEstimationSummary(
            recommendedDelayMs = recommendedMs,
            confidence = confidence,
            patternType = pattern,
            driftMsPerMinute = driftInfo?.slopeMsPerMin ?: 0.0,
            driftPpm = driftInfo?.ppm ?: 0.0,
            hasSignificantDrift = significantDrift,
            matchQualityLabel = qualityLabel,
            explanation = explanation,
            segments = updatedSegments,
            inlierCount = inliers.size,
            usableCount = usable.size,
        )
    }

    private data class LinearDriftFit(
        val slopeMsPerMin: Double,
        val interceptMs: Double,
        val ppm: Double,
        val residualSpreadMs: Double,
        val timeSpanMinutes: Double,
    )

    private fun estimateRobustLinearDrift(points: List<SegmentMatchResult>): LinearDriftFit? {
        val sorted = points.sortedBy { it.centerTimeMs }
        val spanMin = (sorted.last().centerTimeMs - sorted.first().centerTimeMs) / 60000.0
        if (spanMin < 0.05) return null

        val slopes = ArrayList<Double>()
        for (i in sorted.indices) {
            for (j in i + 1 until sorted.size) {
                val dtMin = (sorted[j].centerTimeMs - sorted[i].centerTimeMs) / 60000.0
                if (dtMin < 0.03) continue
                val dOff = sorted[j].rawOffsetSubMs - sorted[i].rawOffsetSubMs
                slopes.add(dOff / dtMin)
            }
        }
        if (slopes.isEmpty()) return null
        val slope = median(slopes.sorted())
        val intercepts = sorted.map { it.rawOffsetSubMs - slope * (it.centerTimeMs / 60000.0) }
        val intercept = median(intercepts.sorted())
        val residuals = sorted.map {
            abs(it.rawOffsetSubMs - (intercept + slope * (it.centerTimeMs / 60000.0)))
        }
        val madResid = median(residuals.sorted()) * 1.4826
        // 1 minute = 60,000 ms => ppm = (ms/min / 60000) * 1,000,000 = ms/min * 16.6667
        val ppm = slope * (1_000_000.0 / 60_000.0)

        return LinearDriftFit(
            slopeMsPerMin = slope,
            interceptMs = intercept,
            ppm = ppm,
            residualSpreadMs = madResid,
            timeSpanMinutes = spanMin,
        )
    }

    private fun median(sorted: List<Double>): Double {
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5
    }

    private fun buildExplanation(
        pattern: SyncPatternType,
        confidence: SyncConfidence,
        inlierCount: Int,
        usableCount: Int,
        totalCount: Int,
        spreadMs: Double,
        outliers: Int,
        driftMsPerMin: Double,
        driftPpm: Double,
    ): String {
        val driftTxt = String.format(java.util.Locale.US, "%.1f ms/min (%.0f ppm)", driftMsPerMin, driftPpm)
        return when (pattern) {
            SyncPatternType.PROGRESSIVE_DRIFT ->
                "Linear drift of $driftTxt detected across $inlierCount/$totalCount segments. A constant delay alone will gradually drift; verify start and end playback in Fine Tune."
            SyncPatternType.EDITED_OR_MISSING_SCENES ->
                "$outliers outlier segment(s) rejected; $inlierCount matching segments agreed within ±${spreadMs.roundToLong()} ms. Verify around scene transitions in case the dub uses a different cut."
            SyncPatternType.VARIABLE_SYNC ->
                "Usable peaks were found in $usableCount/$totalCount segments, but offsets vary across the timeline (spread ${spreadMs.roundToLong()} ms). Check multiple sections before exporting."
            SyncPatternType.CONSTANT_DELAY -> when (confidence) {
                SyncConfidence.HIGH ->
                    "$inlierCount of $totalCount segments converged tightly (spread ${spreadMs.roundToLong()} ms) with strong multi-method consensus and no measurable drift."
                SyncConfidence.MEDIUM ->
                    "$inlierCount of $totalCount segments agreed (spread ${spreadMs.roundToLong()} ms). Preview in Fine Tune to confirm exact lip-sync."
                else ->
                    "Only $inlierCount usable segment(s) confirmed this offset. Listen carefully in Fine Tune before muxing or exporting."
            }
            SyncPatternType.INSUFFICIENT_MATERIAL ->
                "Not enough shared acoustic landmarks were detected across the sampled windows."
            SyncPatternType.LOW_CONFIDENCE ->
                "Segment peaks showed weak consistency or low correlation above noise. Manual verification is recommended."
        }
    }
}
