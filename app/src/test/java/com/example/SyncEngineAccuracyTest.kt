package com.example

import com.example.core.audio.PcmWaveStore
import com.example.core.dsp.AudioFingerprinter
import com.example.core.dsp.AudioResampler
import com.example.core.dsp.CrossCorrelator
import com.example.core.dsp.FftProcessor
import com.example.core.dsp.OffsetEstimator
import com.example.core.model.SegmentMatchResult
import com.example.core.model.SyncConfidence
import com.example.core.model.SyncPatternType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SyncEngineAccuracyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sr = 8000

    /**
     * Generates a deterministic speech-and-sfx-like broadband test signal containing
     * modulated harmonic bursts and percussive transients so cross-correlation peaks are unambiguous.
     */
    private fun generateMovieLikeSignal(durationSec: Int, seed: Long = 42L): FloatArray {
        val len = durationSec * sr
        val out = FloatArray(len)
        val rng = Random(seed)
        var pos = 0
        while (pos < len) {
            val burstLen = 400 + rng.nextInt(1800)
            val gapLen = 150 + rng.nextInt(1200)
            val f1 = 180.0 + rng.nextDouble() * 520.0
            val f2 = f1 * (1.5 + rng.nextDouble() * 1.3)
            val amp = 0.25f + rng.nextFloat() * 0.5f
            for (i in 0 until burstLen) {
                if (pos + i >= len) break
                val t = i.toDouble() / sr
                val env = sin(PI * i / burstLen).toFloat()
                val noise = (rng.nextFloat() * 2f - 1f) * 0.18f
                out[pos + i] = env * (amp * (0.6f * sin(2 * PI * f1 * t).toFloat() + 0.4f * sin(2 * PI * f2 * t).toFloat()) + noise)
            }
            pos += burstLen + gapLen
        }
        return out
    }

    private fun shiftSignal(src: FloatArray, delayTargetMs: Long, sampleRate: Int = sr): Pair<FloatArray, FloatArray> {
        // Delay convention: +delayMs means target is AHEAD of reference, so ref starts later by delayMs.
        val shiftSamples = ((delayTargetMs * sampleRate) / 1000L).toInt()
        val ref: FloatArray
        val tgt: FloatArray
        if (shiftSamples >= 0) {
            ref = FloatArray(src.size)
            System.arraycopy(src, 0, ref, shiftSamples, (src.size - shiftSamples).coerceAtLeast(0))
            tgt = src.copyOf()
        } else {
            val adv = -shiftSamples
            ref = src.copyOf()
            tgt = FloatArray(src.size)
            System.arraycopy(src, 0, tgt, adv, (src.size - adv).coerceAtLeast(0))
        }
        return ref to tgt
    }

    private fun addWhiteNoise(signal: FloatArray, level: Float, seed: Long = 99L): FloatArray {
        val rng = Random(seed)
        return FloatArray(signal.size) { i ->
            (signal[i] + (rng.nextFloat() * 2f - 1f) * level).coerceIn(-1f, 1f)
        }
    }

    @Test
    fun `fft forward inverse roundtrip is exact`() {
        val n = 256
        val real = DoubleArray(n) { sin(2.0 * PI * 7.0 * it / n) }
        val orig = real.copyOf()
        val imag = DoubleArray(n)
        FftProcessor.fft(real, imag, inverse = false)
        FftProcessor.fft(real, imag, inverse = true)
        for (i in 0 until n) {
            assertEquals("FFT round-trip error at $i", orig[i], real[i], 1e-9)
            assertEquals("FFT imag residual at $i", 0.0, imag[i], 1e-9)
        }
    }

    @Test
    fun `positive delay +1250ms measured accurately`() {
        val base = generateMovieLikeSignal(durationSec = 10, seed = 101L)
        val (ref, tgtRaw) = shiftSignal(base, delayTargetMs = 1250L)
        val tgt = addWhiteNoise(tgtRaw, 0.04f)

        val seg = OffsetEstimator.analyzeSegment(0, "Middle", 30_000L, ref, tgt, sr, maxLagMs = 3000L)
        val err = abs(seg.offsetMs - 1250L)
        println("Test +1250ms -> measured=${seg.offsetMs}ms error=${err}ms method=${seg.methodUsed}")
        assertTrue("Expected usable match", seg.isUsable)
        assertTrue("Error ${err}ms exceeded tolerance 15ms (measured ${seg.offsetMs}ms)", err <= 15L)
    }

    @Test
    fun `negative delay -840ms measured accurately`() {
        val base = generateMovieLikeSignal(durationSec = 10, seed = 202L)
        val (ref, tgtRaw) = shiftSignal(base, delayTargetMs = -840L)
        val tgt = addWhiteNoise(tgtRaw, 0.03f)

        val seg = OffsetEstimator.analyzeSegment(0, "Middle", 30_000L, ref, tgt, sr, maxLagMs = 3000L)
        val err = abs(seg.offsetMs - (-840L))
        println("Test -840ms -> measured=${seg.offsetMs}ms error=${err}ms method=${seg.methodUsed}")
        assertTrue("Expected usable match", seg.isUsable)
        assertTrue("Error ${err}ms exceeded tolerance 15ms (measured ${seg.offsetMs}ms)", err <= 15L)
    }

    @Test
    fun `zero delay measured accurately`() {
        val base = generateMovieLikeSignal(durationSec = 8, seed = 303L)
        val seg = OffsetEstimator.analyzeSegment(0, "Middle", 10_000L, base, base.copyOf(), sr, maxLagMs = 2000L)
        val err = abs(seg.offsetMs)
        println("Test 0ms -> measured=${seg.offsetMs}ms error=${err}ms")
        assertTrue(seg.isUsable)
        assertTrue("Error ${err}ms exceeded 5ms", err <= 5L)
    }

    @Test
    fun `mixed sample rates 44100 vs 48000 match cleanly`() {
        val base48 = generateMovieLikeSignal(durationSec = 8, seed = 404L)
        val resampled48 = AudioResampler.resample(base48, 48000, sr)
        // Simulate a 44.1 kHz signal representing the same audio duration shifted by +420ms
        val scaleFactor = 44100.0 / 48000.0
        val base44 = FloatArray((base48.size * scaleFactor).toInt()) { i ->
            base48[(i / scaleFactor).toInt().coerceIn(0, base48.lastIndex)]
        }
        val resampled44 = AudioResampler.resample(base44, 44100, sr)
        val shiftSamples = (0.420 * sr).toInt()
        val ref = FloatArray(resampled48.size)
        System.arraycopy(resampled48, 0, ref, shiftSamples, resampled48.size - shiftSamples)

        val ncc = CrossCorrelator.correlate(ref, resampled44, maxLagSamples = sr * 2, useGccPhat = false)
        val measuredMs = (ncc.lagSamples * 1000.0) / sr
        val err = abs(measuredMs - 420.0)
        println("Test 44.1k vs 48k (+420ms) -> measured=${measuredMs}ms error=${err}ms")
        assertTrue(ncc.valid)
        assertTrue("Expected error <= 20ms, got ${err}ms", err <= 20.0)
    }

    @Test
    fun `surround 5_1 downmix preserves sync peak`() {
        val mono = generateMovieLikeSignal(durationSec = 6, seed = 505L)
        val interleaved51 = ShortArray(mono.size * 6)
        for (i in mono.indices) {
            val s = (mono[i] * 24000f).toInt().coerceIn(-32768, 32767).toShort()
            val base = i * 6
            interleaved51[base] = s // L
            interleaved51[base + 1] = s // R
            interleaved51[base + 2] = s // C
            interleaved51[base + 3] = 0 // LFE
            interleaved51[base + 4] = (s / 2).toShort() // Ls
            interleaved51[base + 5] = (s / 2).toShort() // Rs
        }
        val downmixed = AudioResampler.downmixToMono(interleaved51, interleaved51.size, 6)
        val (ref, tgt) = shiftSignal(mono, 300L)
        val ncc = CrossCorrelator.correlate(ref, downmixed, maxLagSamples = sr, useGccPhat = false)
        val measuredMs = (ncc.lagSamples * 1000.0) / sr
        println("Test 5.1 downmix (+300ms) -> measured=${measuredMs}ms")
        assertTrue(ncc.valid)
        assertTrue(abs(measuredMs - 300.0) <= 10.0)
    }

    @Test
    fun `constellation fingerprinter recovers positive offset`() {
        val base = generateMovieLikeSignal(durationSec = 10, seed = 606L)
        val (ref, tgtRaw) = shiftSignal(base, 950L)
        val tgt = addWhiteNoise(tgtRaw, 0.05f, seed = 777L)
        val fp = AudioFingerprinter.match(ref, tgt, sr, maxLagMs = 3000L)
        println("Test Fingerprint (+950ms) -> measured=${fp.offsetMs}ms votes=${fp.voteCount} ratio=${fp.voteRatio}")
        assertTrue("Fingerprint should find valid match, votes=${fp.voteCount}", fp.valid)
        assertTrue("Error too large: ${fp.offsetMs}ms", abs(fp.offsetMs - 950L) <= 60L)
    }

    @Test
    fun `outlier segment rejected when edited scene exists`() {
        val segments = listOf(
            SegmentMatchResult(0, "Beginning", 60_000L, 1250L, 1250.2, 0.88, 0.82, 42, 4.1, 0.90, "GCC-PHAT", true, true),
            SegmentMatchResult(1, "Early Mid", 300_000L, 1251L, 1251.0, 0.86, 0.80, 38, 3.9, 0.88, "GCC-PHAT", true, true),
            SegmentMatchResult(2, "Middle", 600_000L, 4800L, 4800.0, 0.55, 0.51, 18, 2.2, 0.60, "Fingerprint", true, true), // Cut/edit outlier!
            SegmentMatchResult(3, "Late Mid", 900_000L, 1249L, 1249.4, 0.89, 0.84, 44, 4.2, 0.91, "GCC-PHAT", true, true),
            SegmentMatchResult(4, "End", 1_200_000L, 1250L, 1250.1, 0.85, 0.79, 36, 3.7, 0.86, "GCC-PHAT", true, true),
        )
        val summary = OffsetEstimator.aggregate(segments)
        println("Test Outlier Rejection -> rec=${summary.recommendedDelayMs}ms pattern=${summary.patternType} inliers=${summary.inlierCount}")
        assertEquals(SyncPatternType.EDITED_OR_MISSING_SCENES, summary.patternType)
        assertTrue("Expected ~1250ms, got ${summary.recommendedDelayMs}", abs(summary.recommendedDelayMs - 1250L) <= 2L)
        assertEquals(4, summary.inlierCount)
    }

    @Test
    fun `progressive audio drift detected accurately`() {
        // +120 ms/min linear drift over 10 minutes
        val segments = (0 until 5).map { i ->
            val min = 1 + i * 2
            val trueOffset = 500.0 + 120.0 * min
            SegmentMatchResult(
                index = i,
                positionLabel = "Seg $i",
                centerTimeMs = min * 60_000L,
                offsetMs = trueOffset.toLong(),
                rawOffsetSubMs = trueOffset,
                normalizedCorrelation = 0.82,
                envelopeCorrelation = 0.78,
                fingerprintVotes = 30,
                peakToSidelobeRatio = 3.5,
                qualityScore = 0.82,
                methodUsed = "GCC-PHAT",
                isInlier = true,
                isUsable = true,
            )
        }
        val summary = OffsetEstimator.aggregate(segments)
        println("Test Drift -> slope=${summary.driftMsPerMinute} ms/min pattern=${summary.patternType}")
        assertTrue(summary.hasSignificantDrift)
        assertEquals(SyncPatternType.PROGRESSIVE_DRIFT, summary.patternType)
        assertTrue(abs(summary.driftMsPerMinute - 120.0) <= 2.0)
    }

    @Test
    fun `uncorrelated noise reports manual verification required`() {
        val rngA = Random(11L)
        val rngB = Random(22L)
        val noiseA = FloatArray(sr * 6) { (rngA.nextFloat() * 2f - 1f) * 0.4f }
        val noiseB = FloatArray(sr * 6) { (rngB.nextFloat() * 2f - 1f) * 0.4f }
        val seg = OffsetEstimator.analyzeSegment(0, "Noise", 5000L, noiseA, noiseB, sr, maxLagMs = 2000L)
        val summary = OffsetEstimator.aggregate(listOf(seg))
        println("Test Uncorrelated Noise -> confidence=${summary.confidence} pattern=${summary.patternType}")
        assertEquals(SyncConfidence.MANUAL_VERIFICATION_REQUIRED, summary.confidence)
    }

    @Test
    fun `wav delay shifter positive and negative roundtrip`() {
        val orig = generateMovieLikeSignal(durationSec = 2, seed = 888L)
        val rawPcm = File(tempFolder.root, "source.pcm")
        PcmWaveStore.writeFloatArrayAsPcm16(orig, rawPcm)

        // Positive +250ms adds 250ms silence => 2.25s output
        val posOut = ByteArrayOutputStream()
        val posBytes = PcmWaveStore.writeDelayedWav(rawPcm, posOut, sr, 1, 250L)
        val posFile = File(tempFolder.root, "pos.wav").apply { writeBytes(posOut.toByteArray()) }
        val posHeader = PcmWaveStore.readWavHeader(posFile)!!
        assertEquals(2250L, posHeader.durationMs)
        assertEquals(posFile.length(), posBytes)

        // Negative -250ms trims 250ms => 1.75s output
        val negOut = ByteArrayOutputStream()
        PcmWaveStore.writeDelayedWav(rawPcm, negOut, sr, 1, -250L)
        val negFile = File(tempFolder.root, "neg.wav").apply { writeBytes(negOut.toByteArray()) }
        val negHeader = PcmWaveStore.readWavHeader(negFile)!!
        assertEquals(1750L, negHeader.durationMs)
    }
}
