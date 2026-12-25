package com.example.core.dsp

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Delay convention across NEXORA AUDIO SYNC:
 * - Positive lag (+delayMs): target audio is AHEAD of reference, so DELAY target by +delayMs.
 *   i.e. ref[t] matches target[t + lagSamples]. Wait — let's double check!
 *   Suppose event happens at t = 5.000s in reference (video), and at t = 3.750s in target (Hindi).
 *   Target is 1.250s AHEAD of video!
 *   So to align target with reference, we must DELAY target by +1250 ms:
 *       target_aligned(t) = target(t - 1.250) -> event moves from 3.750 to 5.000!
 *   Therefore: ref[t] ≈ target[t - lagSamples], where lagSamples = +1.250 * sr > 0!
 *   Let's verify cross-correlation formula:
 *       C[lag] = sum_t ref[t] * target[t - lag]
 *   When ref(t) = x(t - tRef) and target(t) = x(t - tTgt):
 *       target(t - lag) = x(t - lag - tTgt) matches ref(t) when lag + tTgt = tRef => lag = tRef - tTgt.
 *   Example: tRef = 5.000s, tTgt = 3.750s => lag = +1.250s => recommend "+1250 ms" (delay target!).
 *   Example: tRef = 5.000s, tTgt = 6.000s => lag = -1.000s => recommend "-1000 ms" (advance target!).
 *   In frequency domain:
 *       FFT(ref) * conj(FFT(target)) -> IFFT -> peak at index k corresponds to lag = k (or k - N for negative lag)!
 */
data class CorrelationPeakResult(
    val lagSamples: Double,
    val peakValue: Double,
    val peakToSidelobeRatio: Double,
    val zScore: Double,
    val valid: Boolean,
)

object CrossCorrelator {

    /**
     * Computes FFT-based Normalized Cross-Correlation (NCC) and optional GCC-PHAT
     * whitening between [reference] and [target] signals.
     *
     * Peak at lag > 0 means reference occurs later than target -> DELAY target (+ms).
     * Peak at lag < 0 means target occurs later than reference -> ADVANCE target (-ms).
     */
    fun correlate(
        reference: FloatArray,
        target: FloatArray,
        maxLagSamples: Int,
        useGccPhat: Boolean,
        minOverlapRatio: Double = 0.25,
    ): CorrelationPeakResult {
        if (reference.size < 64 || target.size < 64) {
            return CorrelationPeakResult(0.0, 0.0, 0.0, 0.0, valid = false)
        }

        // Remove DC offset and normalize overall RMS
        val refNorm = normalizeZeroMean(reference)
        val tgtNorm = normalizeZeroMean(target)
        val refEnergy = computeEnergy(refNorm)
        val tgtEnergy = computeEnergy(tgtNorm)
        if (refEnergy < 1e-8 || tgtEnergy < 1e-8) {
            return CorrelationPeakResult(0.0, 0.0, 0.0, 0.0, valid = false)
        }

        val linearLen = refNorm.size + tgtNorm.size - 1
        val fftSize = FftProcessor.nextPowerOfTwo(linearLen)

        val rReal = DoubleArray(fftSize)
        val rImag = DoubleArray(fftSize)
        val tReal = DoubleArray(fftSize)
        val tImag = DoubleArray(fftSize)

        for (i in refNorm.indices) rReal[i] = refNorm[i].toDouble()
        for (i in tgtNorm.indices) tReal[i] = tgtNorm[i].toDouble()

        FftProcessor.fft(rReal, rImag, inverse = false)
        FftProcessor.fft(tReal, tImag, inverse = false)

        // Cross-power spectrum: R(f) * conj(T(f))
        val epsilon = 1e-9
        for (i in 0 until fftSize) {
            val ar = rReal[i]
            val ai = rImag[i]
            val br = tReal[i]
            val bi = tImag[i]
            var pr = ar * br + ai * bi
            var pi = ai * br - ar * bi
            if (useGccPhat) {
                val mag = sqrt(pr * pr + pi * pi)
                // Soft PHAT weighting preserves strong spectral cues while sharpening peaks
                val denom = if (mag > epsilon) (mag + epsilon) else 1.0
                val weight = if (mag > epsilon) 1.0 / sqrt(denom * denom + 1e-6) * mag else 0.0
                // Full PHAT normalized (pr/mag, pi/mag) with soft floor for noisy dubs
                val softMag = max(mag, 1e-4)
                pr /= softMag
                pi /= softMag
                if (weight == 0.0) {
                    pr = 0.0
                    pi = 0.0
                }
            }
            rReal[i] = pr
            rImag[i] = pi
        }

        FftProcessor.fft(rReal, rImag, inverse = true)

        // Prefix-sum energy arrays for true Normalized Cross-Correlation denominator at every lag
        val refPrefix = DoubleArray(refNorm.size + 1)
        val tgtPrefix = DoubleArray(tgtNorm.size + 1)
        for (i in refNorm.indices) {
            val v = refNorm[i].toDouble()
            refPrefix[i + 1] = refPrefix[i] + v * v
        }
        for (i in tgtNorm.indices) {
            val v = tgtNorm[i].toDouble()
            tgtPrefix[i + 1] = tgtPrefix[i] + v * v
        }

        val minOverlap = (min(refNorm.size, tgtNorm.size) * minOverlapRatio).toInt().coerceAtLeast(32)
        val boundedMaxLag = min(maxLagSamples, min(refNorm.size, tgtNorm.size) - minOverlap).coerceAtLeast(1)

        val scores = DoubleArray(boundedMaxLag * 2 + 1)
        var bestIdx = boundedMaxLag
        var bestScore = Double.NEGATIVE_INFINITY
        var sum = 0.0
        var sumSq = 0.0
        var count = 0

        for (lag in -boundedMaxLag..boundedMaxLag) {
            val fftIdx = if (lag >= 0) lag else fftSize + lag
            val raw = rReal[fftIdx]

            val score = if (useGccPhat) {
                // GCC-PHAT peak is already spectrally whitened
                abs(raw)
            } else {
                // Exact overlap bounds: ref[rStart..rEnd) aligns with target[rStart-lag..rEnd-lag)
                val rStart = max(0, lag)
                val rEnd = min(refNorm.size, tgtNorm.size + lag)
                val tStart = rStart - lag
                val tEnd = rEnd - lag
                val overlap = rEnd - rStart
                if (overlap < minOverlap) {
                    0.0
                } else {
                    val eR = refPrefix[rEnd] - refPrefix[rStart]
                    val eT = tgtPrefix[tEnd] - tgtPrefix[tStart]
                    val denom = sqrt(eR * eT)
                    if (denom > 1e-8) (raw / denom).coerceIn(-1.0, 1.0) else 0.0
                }
            }

            val sIdx = lag + boundedMaxLag
            scores[sIdx] = score
            // For NCC, keep signed peak preference (positive correlation)
            val evalScore = if (useGccPhat) score else max(score, 0.0)
            if (evalScore > bestScore) {
                bestScore = evalScore
                bestIdx = sIdx
            }
            sum += evalScore
            sumSq += evalScore * evalScore
            count++
        }

        if (count < 5 || bestScore <= 0.0) {
            return CorrelationPeakResult(0.0, 0.0, 0.0, 0.0, valid = false)
        }

        // Compute Peak-to-Sidelobe Ratio (PSR) and Z-score excluding ±guard window around main peak
        val guardSamples = (boundedMaxLag * 0.02).toInt().coerceIn(8, 160)
        var sideSum = 0.0
        var sideSumSq = 0.0
        var sideCount = 0
        var maxSidelobe = 0.0
        for (i in scores.indices) {
            if (abs(i - bestIdx) > guardSamples) {
                val v = if (useGccPhat) scores[i] else max(scores[i], 0.0)
                sideSum += v
                sideSumSq += v * v
                if (v > maxSidelobe) maxSidelobe = v
                sideCount++
            }
        }

        val meanSide = if (sideCount > 0) sideSum / sideCount else 0.0
        val varSide = if (sideCount > 1) max(0.0, sideSumSq / sideCount - meanSide * meanSide) else 0.0
        val stdSide = sqrt(varSide)
        val zScore = if (stdSide > 1e-9) (bestScore - meanSide) / stdSide else 0.0
        val psr = if (maxSidelobe > 1e-9) bestScore / maxSidelobe else 1.0

        // Parabolic sub-sample peak interpolation for sub-millisecond delay precision
        var refinedLag = (bestIdx - boundedMaxLag).toDouble()
        if (bestIdx > 0 && bestIdx < scores.lastIndex) {
            val y1 = if (useGccPhat) scores[bestIdx - 1] else max(scores[bestIdx - 1], 0.0)
            val y2 = bestScore
            val y3 = if (useGccPhat) scores[bestIdx + 1] else max(scores[bestIdx + 1], 0.0)
            val denom = (y1 - 2.0 * y2 + y3)
            if (abs(denom) > 1e-12) {
                val delta = (0.5 * (y1 - y3) / denom).coerceIn(-0.5, 0.5)
                refinedLag += delta
            }
        }

        return CorrelationPeakResult(
            lagSamples = refinedLag,
            peakValue = bestScore,
            peakToSidelobeRatio = psr,
            zScore = zScore,
            valid = true,
        )
    }

    private fun normalizeZeroMean(input: FloatArray): FloatArray {
        var mean = 0.0
        for (v in input) mean += v
        mean /= input.size
        val out = FloatArray(input.size)
        for (i in input.indices) out[i] = (input[i] - mean).toFloat()
        return out
    }

    private fun computeEnergy(input: FloatArray): Double {
        var e = 0.0
        for (v in input) e += v.toDouble() * v.toDouble()
        return e
    }
}
