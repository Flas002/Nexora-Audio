package com.example.core.dsp

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class FingerprintPeak(
    val frameIndex: Int,
    val binIndex: Int,
    val magnitude: Float,
)

data class FingerprintMatchResult(
    val offsetMs: Long,
    val voteCount: Int,
    val secondBestVotes: Int,
    val voteRatio: Double,
    val totalCommonHashes: Int,
    val valid: Boolean,
)

/**
 * Audalign-inspired spectral constellation audio fingerprinter.
 * Extracts robust time-frequency peaks across logarithmic sub-bands and builds
 * combinatorial anchor-target hashes `(f1, f2, dt)`. Matching produces a delta-time
 * histogram where the true offset creates a sharp spike even when dialogue language
 * differs completely (shared background music, foley, impacts, room tone).
 */
object AudioFingerprinter {

    private const val FFT_SIZE = 512
    private const val HOP_SIZE = 128 // 16 ms at 8000 Hz
    private const val MIN_FREQ_BIN = 6 // ~94 Hz
    private const val MAX_FREQ_BIN = 220 // ~3437 Hz
    private const val FAN_OUT = 5
    private const val MIN_DT_FRAMES = 2
    private const val MAX_DT_FRAMES = 45 // ~720 ms

    // Logarithmic sub-bands spanning voice fundamentals, formants, percussion & music harmonics
    private val BAND_EDGES = intArrayOf(6, 14, 28, 52, 92, 148, 220)

    fun extractHashes(samples: FloatArray): HashMap<Long, IntArray> {
        val peakList = extractConstellationPeaks(samples)
        val rawMap = HashMap<Long, MutableList<Int>>(peakList.size * 2)

        for (i in peakList.indices) {
            val anchor = peakList[i]
            var paired = 0
            for (j in i + 1 until peakList.size) {
                val target = peakList[j]
                val dt = target.frameIndex - anchor.frameIndex
                if (dt < MIN_DT_FRAMES) continue
                if (dt > MAX_DT_FRAMES) break
                val hash = packHash(anchor.binIndex, target.binIndex, dt)
                val list = rawMap.getOrPut(hash) { ArrayList(2) }
                if (list.size < 12) {
                    list.add(anchor.frameIndex)
                }
                paired++
                if (paired >= FAN_OUT) break
            }
        }

        val compact = HashMap<Long, IntArray>(rawMap.size)
        for ((k, v) in rawMap) {
            compact[k] = v.toIntArray()
        }
        return compact
    }

    /**
     * Matches target against reference fingerprints and returns the highest-voted lag in ms.
     * Sign convention matches CrossCorrelator:
     * lag = refFrame - tgtFrame > 0 => DELAY target (+ms).
     */
    fun match(
        reference: FloatArray,
        target: FloatArray,
        sampleRateHz: Int,
        maxLagMs: Long,
    ): FingerprintMatchResult {
        if (reference.size < FFT_SIZE * 4 || target.size < FFT_SIZE * 4) {
            return FingerprintMatchResult(0L, 0, 0, 0.0, 0, valid = false)
        }

        val refHashes = extractHashes(reference)
        val tgtHashes = extractHashes(target)
        if (refHashes.isEmpty() || tgtHashes.isEmpty()) {
            return FingerprintMatchResult(0L, 0, 0, 0.0, 0, valid = false)
        }

        val frameMs = (HOP_SIZE * 1000.0) / sampleRateHz
        val maxFrameLag = ((maxLagMs / frameMs) + 1).toInt()
        val histogram = HashMap<Int, Int>(4096)
        var commonHashes = 0

        // Iterate over smaller map for speed
        val iterateRef = refHashes.size <= tgtHashes.size
        val outer = if (iterateRef) refHashes else tgtHashes
        val inner = if (iterateRef) tgtHashes else refHashes

        for ((hash, outerFrames) in outer) {
            val innerFrames = inner[hash] ?: continue
            commonHashes++
            val refFrames = if (iterateRef) outerFrames else innerFrames
            val tgtFrames = if (iterateRef) innerFrames else outerFrames

            for (rF in refFrames) {
                for (tF in tgtFrames) {
                    val delta = rF - tF
                    if (delta in -maxFrameLag..maxFrameLag) {
                        histogram[delta] = (histogram[delta] ?: 0) + 1
                    }
                }
            }
        }

        if (histogram.isEmpty()) {
            return FingerprintMatchResult(0L, 0, 0, 0.0, commonHashes, valid = false)
        }

        // Smooth histogram with ±1 frame bin tolerance to collect slightly jittered hits
        var bestDelta = 0
        var bestVotes = 0
        for ((delta, _) in histogram) {
            val smoothed =
                (histogram[delta - 1] ?: 0) +
                    (histogram[delta] ?: 0) +
                    (histogram[delta + 1] ?: 0)
            if (smoothed > bestVotes) {
                bestVotes = smoothed
                bestDelta = delta
            }
        }

        // Find strongest runner-up outside ±4 frames of winner
        var secondBest = 0
        for ((delta, _) in histogram) {
            if (kotlin.math.abs(delta - bestDelta) <= 4) continue
            val smoothed =
                (histogram[delta - 1] ?: 0) +
                    (histogram[delta] ?: 0) +
                    (histogram[delta + 1] ?: 0)
            if (smoothed > secondBest) {
                secondBest = smoothed
            }
        }

        // Weighted centroid within ±1 frame for sharper offset estimate
        var weightedSum = 0.0
        var totalWeight = 0.0
        for (d in (bestDelta - 1)..(bestDelta + 1)) {
            val w = (histogram[d] ?: 0).toDouble()
            weightedSum += d * w
            totalWeight += w
        }
        val refinedFrameLag = if (totalWeight > 0) weightedSum / totalWeight else bestDelta.toDouble()
        val offsetMs = kotlin.math.round(refinedFrameLag * frameMs).toLong()
        val ratio = if (secondBest > 0) bestVotes.toDouble() / secondBest.toDouble() else bestVotes.toDouble()

        return FingerprintMatchResult(
            offsetMs = offsetMs,
            voteCount = bestVotes,
            secondBestVotes = secondBest,
            voteRatio = ratio,
            totalCommonHashes = commonHashes,
            valid = bestVotes >= 6,
        )
    }

    private fun extractConstellationPeaks(samples: FloatArray): List<FingerprintPeak> {
        val frameCount = ((samples.size - FFT_SIZE) / HOP_SIZE) + 1
        if (frameCount <= 2) return emptyList()

        val window = FftProcessor.hannWindow(FFT_SIZE)
        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)

        val numBins = MAX_FREQ_BIN - MIN_FREQ_BIN + 1
        // Compute log-magnitude spectrogram across active speech/music range
        val spec = Array(frameCount) { FloatArray(numBins) }
        var globalMax = 1e-6f

        for (f in 0 until frameCount) {
            val start = f * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                real[i] = samples[start + i] * window[i]
                imag[i] = 0f
            }
            FftProcessor.fftFloat(real, imag, inverse = false)
            val row = spec[f]
            for (b in MIN_FREQ_BIN..MAX_FREQ_BIN) {
                val mag = sqrt(real[b] * real[b] + imag[b] * imag[b])
                val logMag = ln(1f + mag * 100f)
                row[b - MIN_FREQ_BIN] = logMag
                if (logMag > globalMax) globalMax = logMag
            }
        }

        // Dynamic per-frame threshold + per-band local maximum picking
        val peaks = ArrayList<FingerprintPeak>(frameCount * 2)
        val minThreshold = max(0.35f, globalMax * 0.22f)

        for (f in 1 until frameCount - 1) {
            val prevRow = spec[f - 1]
            val currRow = spec[f]
            val nextRow = spec[f + 1]

            for (band in 0 until BAND_EDGES.size - 1) {
                val startBin = BAND_EDGES[band] - MIN_FREQ_BIN
                val endBin = min(BAND_EDGES[band + 1] - MIN_FREQ_BIN, numBins - 1)
                var bestBin = -1
                var bestVal = minThreshold

                for (b in startBin until endBin) {
                    val v = currRow[b]
                    if (v > bestVal &&
                        v >= prevRow[b] &&
                        v >= nextRow[b] &&
                        (b == 0 || v >= currRow[b - 1]) &&
                        (b == numBins - 1 || v >= currRow[b + 1])
                    ) {
                        bestVal = v
                        bestBin = b
                    }
                }
                if (bestBin >= 0) {
                    peaks.add(
                        FingerprintPeak(
                            frameIndex = f,
                            binIndex = bestBin + MIN_FREQ_BIN,
                            magnitude = bestVal,
                        ),
                    )
                }
            }
        }
        return peaks
    }

    private fun packHash(f1: Int, f2: Int, dt: Int): Long {
        return ((f1 and 0x3FF).toLong() shl 20) or
            ((f2 and 0x3FF).toLong() shl 10) or
            (dt and 0x3FF).toLong()
    }
}
