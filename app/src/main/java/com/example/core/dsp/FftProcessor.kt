package com.example.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * In-place iterative Radix-2 Cooley-Tukey FFT processor.
 * Designed for zero object allocations inside the butterfly loops so it runs fast
 * on ARM64 Android CPUs and cleanly under JVM unit tests.
 */
object FftProcessor {

    fun nextPowerOfTwo(n: Int): Int {
        var value = 1
        while (value < n) {
            value = value shl 1
        }
        return value
    }

    /**
     * In-place complex FFT. [real] and [imag] must have equal power-of-two length.
     */
    fun fft(real: DoubleArray, imag: DoubleArray, inverse: Boolean = false) {
        val n = real.size
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2, got $n" }
        require(imag.size == n) { "Real and imag arrays must have identical length" }

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = sign * (2.0 * PI / len)
            val wLenReal = cos(angle)
            val wLenImag = sin(angle)

            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0
                for (k in 0 until half) {
                    val idx1 = i + k
                    val idx2 = idx1 + half
                    val uReal = real[idx1]
                    val uImag = imag[idx1]
                    val vReal = real[idx2] * wReal - imag[idx2] * wImag
                    val vImag = real[idx2] * wImag + imag[idx2] * wReal

                    real[idx1] = uReal + vReal
                    imag[idx1] = uImag + vImag
                    real[idx2] = uReal - vReal
                    imag[idx2] = uImag - vImag

                    val nextWReal = wReal * wLenReal - wImag * wLenImag
                    val nextWImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWReal
                    wImag = nextWImag
                }
                i += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1.0 / n
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }

    /**
     * Float-precision in-place FFT optimized for STFT fingerprinting on large segments.
     */
    fun fftFloat(real: FloatArray, imag: FloatArray, inverse: Boolean = false) {
        val n = real.size
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2, got $n" }

        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = sign * (2.0 * PI / len)
            val wLenReal = cos(angle)
            val wLenImag = sin(angle)

            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0
                for (k in 0 until half) {
                    val idx1 = i + k
                    val idx2 = idx1 + half
                    val uReal = real[idx1]
                    val uImag = imag[idx1]
                    val r2 = real[idx2].toDouble()
                    val i2 = imag[idx2].toDouble()
                    val vReal = (r2 * wReal - i2 * wImag).toFloat()
                    val vImag = (r2 * wImag + i2 * wReal).toFloat()

                    real[idx1] = uReal + vReal
                    imag[idx1] = uImag + vImag
                    real[idx2] = uReal - vReal
                    imag[idx2] = uImag - vImag

                    val nextWReal = wReal * wLenReal - wImag * wLenImag
                    val nextWImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWReal
                    wImag = nextWImag
                }
                i += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }

    fun hannWindow(size: Int): FloatArray {
        val window = FloatArray(size)
        if (size <= 1) {
            window.fill(1f)
            return window
        }
        val denom = (size - 1).toDouble()
        for (i in 0 until size) {
            window[i] = (0.5 * (1.0 - cos(2.0 * PI * i / denom))).toFloat()
        }
        return window
    }
}
