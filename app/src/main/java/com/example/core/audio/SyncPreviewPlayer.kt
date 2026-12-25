package com.example.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.core.model.PreviewMixMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Real offline PCM preview player using Android [AudioTrack].
 * Allows live Before (0 ms) vs After (user fine-tuned ms) A/B auditioning of
 * reference and target audio mixed together so the user can verify lip-sync by ear.
 */
class SyncPreviewPlayer {

    private var audioTrack: AudioTrack? = null
    private var playbackJob: Job? = null

    suspend fun playPreview(
        refMono: FloatArray,
        tgtMono: FloatArray,
        sampleRateHz: Int,
        delayMs: Long,
        mixMode: PreviewMixMode,
        onFinished: () -> Unit,
    ) = withContext(Dispatchers.IO) {
        stop()
        if (refMono.isEmpty() && tgtMono.isEmpty()) {
            onFinished()
            return@withContext
        }

        val length = max(refMono.size, tgtMono.size)
        val lagSamples = ((delayMs * sampleRateHz) / 1000.0).toInt()
        // Positive delayMs delays target: output[i] hears target[i - lagSamples]
        val pcm16 = ShortArray(length)
        for (i in 0 until length) {
            val r = if (i < refMono.size) refMono[i] else 0f
            val tIdx = i - lagSamples
            val t = if (tIdx in tgtMono.indices) tgtMono[tIdx] else 0f
            val mixed = when (mixMode) {
                PreviewMixMode.ORIGINAL_REF -> r
                PreviewMixMode.TARGET_DUB -> t
                PreviewMixMode.BOTH_MIX -> (r * 0.55f + t * 0.55f)
            }
            pcm16[i] = (mixed.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        try {
            track.play()
            var offset = 0
            val chunkSize = 1024
            while (offset < pcm16.size) {
                currentCoroutineContext().ensureActive()
                val count = min(chunkSize, pcm16.size - offset)
                val written = track.write(pcm16, offset, count)
                if (written < 0) break
                offset += written
            }
        } catch (_: CancellationException) {
            // Normal stop
        } finally {
            runCatching {
                track.stop()
                track.release()
            }
            if (audioTrack === track) audioTrack = null
            onFinished()
        }
    }

    fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null
    }
}
