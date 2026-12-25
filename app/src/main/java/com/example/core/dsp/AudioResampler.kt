package com.example.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Multi-channel downmix, anti-aliased resampling, DC/high-pass filtering,
 * and onset-weighted energy envelope extraction for robust cross-language audio matching.
 */
object AudioResampler {

    const val ANALYSIS_SAMPLE_RATE = 8000

    /**
     * Converts interleaved PCM-16 samples from [channelCount] channels to mono FloatArray in [-1, 1].
     * Uses ITU-style coefficients for 5.1/7.1 surround so center/ambient tracks fold cleanly.
     */
    fun downmixToMono(interleavedPcm16: ShortArray, sampleCount: Int, channelCount: Int): FloatArray {
        if (channelCount <= 0 || sampleCount <= 0) return FloatArray(0)
        val frames = sampleCount / channelCount
        val out = FloatArray(frames)
        val scale = 1f / 32768f

        when (channelCount) {
            1 -> {
                for (i in 0 until frames) {
                    out[i] = interleavedPcm16[i] * scale
                }
            }
            2 -> {
                for (i in 0 until frames) {
                    val idx = i * 2
                    out[i] = (interleavedPcm16[idx] + interleavedPcm16[idx + 1]) * 0.5f * scale
                }
            }
            6 -> {
                // ITU-R BS.775 5.1 downmix (L, R, C, LFE, Ls, Rs) — gently attenuates LFE & emphasizes shared ambience
                for (i in 0 until frames) {
                    val idx = i * 6
                    val l = interleavedPcm16[idx] * 0.707f
                    val r = interleavedPcm16[idx + 1] * 0.707f
                    val c = interleavedPcm16[idx + 2] * 0.55f
                    val ls = interleavedPcm16[idx + 4] * 0.5f
                    val rs = interleavedPcm16[idx + 5] * 0.5f
                    out[i] = ((l + r + c + ls + rs) / 2.964f) * scale
                }
            }
            else -> {
                val invCh = (1f / channelCount) * scale
                for (i in 0 until frames) {
                    val base = i * channelCount
                    var sum = 0f
                    for (c in 0 until channelCount) {
                        sum += interleavedPcm16[base + c]
                    }
                    out[i] = sum * invCh
                }
            }
        }
        return out
    }

    /**
     * Resamples mono float audio from [sourceRate] to [targetRate] using a simple
     * anti-aliasing low-pass box/sinc filter before linear interpolation.
     */
    fun resample(input: FloatArray, sourceRate: Int, targetRate: Int): FloatArray {
        if (input.isEmpty() || sourceRate <= 0 || targetRate <= 0) return FloatArray(0)
        if (sourceRate == targetRate) return input.copyOf()

        val filtered = if (targetRate < sourceRate) {
            lowPassButterworth1stOrder(input, sourceRate, targetRate * 0.43)
        } else {
            input
        }

        val ratio = sourceRate.toDouble() / targetRate.toDouble()
        val outLen = max(1, (filtered.size / ratio).toInt())
        val out = FloatArray(outLen)
        val maxIdx = filtered.size - 1

        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = min(maxIdx, srcPos.toInt())
            val idx1 = min(maxIdx, idx0 + 1)
            val frac = (srcPos - idx0).toFloat()
            out[i] = filtered[idx0] + (filtered[idx1] - filtered[idx0]) * frac
        }
        return out
    }

    /**
     * First-order high-pass filter (~80 Hz) removing DC offset, wind rumble, and AC hum.
     */
    fun highPassFilter(input: FloatArray, sampleRate: Int, cutoffHz: Double = 80.0): FloatArray {
        if (input.size < 4) return input.copyOf()
        val dt = 1.0 / sampleRate
        val rc = 1.0 / (2.0 * PI * cutoffHz)
        val alpha = (rc / (rc + dt)).toFloat()

        val out = FloatArray(input.size)
        var prevIn = input[0]
        var prevOut = 0f
        for (i in input.indices) {
            val x = input[i]
            val y = alpha * (prevOut + x - prevIn)
            out[i] = y
            prevIn = x
            prevOut = y
        }
        return out
    }

    private fun lowPassButterworth1stOrder(
        input: FloatArray,
        sampleRate: Int,
        cutoffHz: Double,
    ): FloatArray {
        val omega = 2.0 * PI * cutoffHz / sampleRate
        val k = sin(omega) / (1.0 + cos(omega))
        val a0 = (k / (1.0 + k)).toFloat()
        val b1 = ((1.0 - k) / (1.0 + k)).toFloat()
        val out = FloatArray(input.size)
        var prevIn = input[0]
        var prevOut = input[0]
        for (i in input.indices) {
            val x = input[i]
            val y = a0 * (x + prevIn) + b1 * prevOut
            out[i] = y
            prevIn = x
            prevOut = y
        }
        return out
    }

    /**
     * Computes RMS energy envelope downsampled by [hopSamples] followed by positive
     * onset flux (first-order difference). Strongly aligns cross-language dubs where
     * dramatic hits, music beats, explosions, and scene pauses occur at identical times.
     */
    fun computeOnsetEnvelope(samples: FloatArray, hopSamples: Int = 80): FloatArray {
        if (samples.size < hopSamples * 4) return FloatArray(0)
        val frameCount = samples.size / hopSamples
        val rms = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            val start = f * hopSamples
            var sumSq = 0.0
            for (i in 0 until hopSamples) {
                val s = samples[start + i].toDouble()
                sumSq += s * s
            }
            rms[f] = sqrt(sumSq / hopSamples).toFloat()
        }
        // Log-compressed onset derivative
        val env = FloatArray(frameCount)
        var prev = kotlin.math.ln(1f + rms[0] * 12f)
        for (i in 1 until frameCount) {
            val curr = kotlin.math.ln(1f + rms[i] * 12f)
            val diff = curr - prev
            // Retain subtle sustained energy + emphasized onset attacks
            env[i] = diff * 0.75f + curr * 0.25f
            prev = curr
        }
        return env
    }

    /**
     * Downsamples waveform peaks into [bars] buckets for crisp Compose Canvas visualization.
     */
    fun computeWaveformPreview(samples: FloatArray, bars: Int = 96): FloatArray {
        if (samples.isEmpty() || bars <= 0) return FloatArray(0)
        val out = FloatArray(bars)
        val bucketSize = max(1, samples.size / bars)
        var maxPeak = 1e-6f
        for (b in 0 until bars) {
            val start = b * bucketSize
            val end = min(samples.size, start + bucketSize)
            var peak = 0f
            for (i in start until end) {
                val a = abs(samples[i])
                if (a > peak) peak = a
            }
            out[b] = peak
            if (peak > maxPeak) maxPeak = peak
        }
        for (b in 0 until bars) out[b] = (out[b] / maxPeak).coerceIn(0f, 1f)
        return out
    }

    fun computeRms(samples: FloatArray): Double {
        if (samples.isEmpty()) return 0.0
        var sumSq = 0.0
        for (s in samples) sumSq += s.toDouble() * s.toDouble()
        return sqrt(sumSq / samples.size)
    }
}
