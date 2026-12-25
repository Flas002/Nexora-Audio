package com.example.core.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.OpenableColumns
import com.example.core.dsp.AudioResampler
import com.example.core.ffmpeg.CodecCapabilityRegistry
import com.example.core.ffmpeg.FfmpegKitEngine
import com.example.core.model.AudioExportFormat
import com.example.core.model.AudioTrackInfo
import com.example.core.model.MediaFileInfo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Offline Android media engine using MediaExtractor + MediaCodec + MediaMuxer
 * with streaming temp PCM files and zero-loss video stream copying.
 *
 * Uses Storage Access Framework (SAF) URIs exclusively — zero broad storage permissions required.
 */
class AndroidMediaEngine(private val context: Context) {

    data class DecodedWindow(
        val monoSamples: FloatArray,
        val sampleRateHz: Int,
        val originalChannels: Int,
        val originalSampleRateHz: Int,
    )

    val tempDir: File
        get() = File(context.cacheDir, "nexora_temp").apply { mkdirs() }

    fun getCacheSizeBytes(): Long {
        val dir = File(context.cacheDir, "nexora_temp")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearTempCache() {
        val dir = File(context.cacheDir, "nexora_temp")
        if (dir.exists()) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    fun hasEnoughStorage(requiredBytes: Long): Boolean {
        return runCatching {
            val stat = StatFs(context.cacheDir.absolutePath)
            stat.availableBytes > (requiredBytes + 64L * 1024L * 1024L) // 64 MB safety headroom
        }.getOrDefault(true)
    }

    fun getAvailableStorageBytes(): Long {
        return runCatching {
            StatFs(context.cacheDir.absolutePath).availableBytes
        }.getOrDefault(-1L)
    }

    /**
     * Inspects a SAF URI for container type, duration, file size, video codec, and all audio tracks.
     */
    fun inspectMedia(uri: Uri): MediaFileInfo {
        val (displayName, sizeBytes) = queryFileMeta(uri)
        val mimeHint = context.contentResolver.getType(uri).orEmpty()
        val containerLabel = CodecCapabilityRegistry.detectContainerLabel(displayName, mimeHint)

        // Check standalone WAV files first for fast accurate header parsing
        if (displayName.lowercase().endsWith(".wav") || mimeHint.contains("wav", ignoreCase = true)) {
            val tempWav = File(tempDir, "inspect_${System.nanoTime()}.wav")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    // Read first 64 KB only for header check if huge
                    FileOutputStream(tempWav).use { out ->
                        val headerBuf = ByteArray(65536)
                        val n = input.read(headerBuf)
                        if (n > 0) out.write(headerBuf, 0, n)
                    }
                }
                val wavHeader = PcmWaveStore.readWavHeader(tempWav)
                if (wavHeader != null) {
                    // Use true file size when data chunk exceeds 64 KB probe
                    val effectiveDataSize = if (sizeBytes > wavHeader.dataOffsetBytes) {
                        sizeBytes - wavHeader.dataOffsetBytes
                    } else wavHeader.dataSizeBytes
                    val fullHeader = wavHeader.copy(dataSizeBytes = effectiveDataSize)
                    return MediaFileInfo(
                        uriString = uri.toString(),
                        displayName = displayName,
                        sizeBytes = sizeBytes,
                        durationMs = fullHeader.durationMs,
                        mimeType = mimeHint.ifBlank { "audio/wav" },
                        containerLabel = "WAV",
                        videoCodecLabel = null,
                        audioTracks = listOf(
                            AudioTrackInfo(
                                trackIndex = 0,
                                codecName = "PCM ${fullHeader.bitsPerSample}-bit",
                                mimeType = "audio/raw",
                                language = "und",
                                title = "Linear PCM Audio",
                                channelCount = fullHeader.channelCount,
                                sampleRateHz = fullHeader.sampleRateHz,
                                bitrateBps = (fullHeader.sampleRateHz.toLong() * fullHeader.bytesPerFrame * 8L),
                                durationMs = fullHeader.durationMs,
                                isSupportedByDevice = true,
                                decoderName = "Nexora Streaming PCM Reader",
                            ),
                        ),
                    )
                }
            } finally {
                tempWav.delete()
            }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val audioTracks = mutableListOf<AudioTrackInfo>()
            var videoCodec: String? = null
            var maxDurationMs = 0L

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else 0L
                val durationMs = durationUs / 1000L
                if (durationMs > maxDurationMs) maxDurationMs = durationMs

                if (mime.startsWith("video/") && videoCodec == null) {
                    videoCodec = CodecCapabilityRegistry.prettyCodecName(mime)
                } else {
                    val normalizedMime = CodecCapabilityRegistry.normalizeTrackMime(mime, displayName)
                    if (normalizedMime.startsWith("audio/")) {
                        val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else 2
                        val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        } else 48000
                        val bitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            format.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                        } else 0L
                        val lang = if (format.containsKey(MediaFormat.KEY_LANGUAGE)) {
                            format.getString(MediaFormat.KEY_LANGUAGE).orEmpty()
                        } else "und"
                        val mcDecoders = CodecCapabilityRegistry.findMediaCodecDecodersOnly(normalizedMime, format)
                        val ffDecoder = FfmpegKitEngine.findDecoderLabelForMime(normalizedMime)
                        val chosenDecoder = mcDecoders.firstOrNull() ?: ffDecoder
                        val supported = chosenDecoder != null
                        val ordinal = audioTracks.size

                        audioTracks.add(
                            AudioTrackInfo(
                                trackIndex = i,
                                audioStreamOrdinal = ordinal,
                                codecName = CodecCapabilityRegistry.prettyCodecName(normalizedMime),
                                mimeType = normalizedMime,
                                language = lang,
                                title = "Track ${ordinal + 1} • ${CodecCapabilityRegistry.prettyCodecName(normalizedMime)}",
                                channelCount = channels,
                                sampleRateHz = sampleRate,
                                bitrateBps = bitrate,
                                durationMs = durationMs,
                                isSupportedByDevice = supported,
                                decoderName = chosenDecoder,
                            ),
                        )
                    }
                }
            }

            if (audioTracks.isEmpty() && FfmpegKitEngine.isAvailable) {
                val probed = runCatching {
                    FfmpegKitEngine.inspectMedia(
                        context = context,
                        uri = uri,
                        displayName = displayName,
                        sizeBytes = sizeBytes,
                        containerLabel = containerLabel,
                        mimeHint = mimeHint,
                    )
                }.getOrNull()
                if (probed != null && probed.audioTracks.isNotEmpty()) return probed
            }

            return MediaFileInfo(
                uriString = uri.toString(),
                displayName = displayName,
                sizeBytes = sizeBytes,
                durationMs = maxDurationMs,
                mimeType = mimeHint,
                containerLabel = containerLabel,
                videoCodecLabel = videoCodec,
                audioTracks = audioTracks,
            )
        } catch (e: Exception) {
            if (FfmpegKitEngine.isAvailable) {
                val probed = runCatching {
                    FfmpegKitEngine.inspectMedia(
                        context = context,
                        uri = uri,
                        displayName = displayName,
                        sizeBytes = sizeBytes,
                        containerLabel = containerLabel,
                        mimeHint = mimeHint,
                    )
                }.getOrNull()
                if (probed != null) return probed
            }
            throw IllegalStateException(
                "Could not read '$displayName'. This container ($containerLabel) or codec may require a custom FFmpeg build. Details: ${e.message}",
                e,
            )
        } finally {
            extractor.release()
        }
    }

    /**
     * Decodes a bounded time window `[startMs, startMs + durationMs]` from [trackIndex]
     * directly into mono FloatArray downsampled to [targetSampleRateHz] (default 8 kHz).
     * Never loads the whole movie into memory.
     */
    suspend fun decodeWindowMono(
        uri: Uri,
        displayName: String,
        trackIndex: Int,
        startMs: Long,
        durationMs: Long,
        targetSampleRateHz: Int = AudioResampler.ANALYSIS_SAMPLE_RATE,
        audioStreamOrdinal: Int = 0,
    ): DecodedWindow {
        currentCoroutineContext().ensureActive()

        // Fast direct streaming path for WAV files
        if (displayName.lowercase().endsWith(".wav")) {
            val tempWav = File(tempDir, "win_${System.nanoTime()}.wav")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    PcmWaveStore.copyStreamToTempFile(input, tempWav)
                }
                val header = PcmWaveStore.readWavHeader(tempWav)
                if (header != null) {
                    val mono = PcmWaveStore.readWavWindowMono(tempWav, header, startMs, durationMs)
                    val resampled = AudioResampler.resample(mono, header.sampleRateHz, targetSampleRateHz)
                    return DecodedWindow(
                        monoSamples = resampled,
                        sampleRateHz = targetSampleRateHz,
                        originalChannels = header.channelCount,
                        originalSampleRateHz = header.sampleRateHz,
                    )
                }
            } finally {
                tempWav.delete()
            }
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            require(trackIndex in 0 until extractor.trackCount) {
                "Audio track index $trackIndex out of range"
            }
            val format = extractor.getTrackFormat(trackIndex)
            val rawMime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Track $trackIndex missing MIME type")
            val mime = CodecCapabilityRegistry.normalizeTrackMime(rawMime, displayName)
            if (CodecCapabilityRegistry.findMediaCodecDecodersOnly(mime, format).isEmpty()) {
                if (FfmpegKitEngine.canDecodeMime(mime)) {
                    return FfmpegKitEngine.decodeWindowMono(
                        context = context,
                        uri = uri,
                        displayName = displayName,
                        audioStreamOrdinal = audioStreamOrdinal,
                        startMs = startMs,
                        durationMs = durationMs,
                        targetSampleRateHz = targetSampleRateHz,
                        tempDir = tempDir,
                    )
                }
                throw IllegalStateException(
                    "Codec ${CodecCapabilityRegistry.prettyCodecName(mime)} ($mime) has no decoder on this device or in the bundled FFmpeg build.",
                )
            }

            extractor.selectTrack(trackIndex)
            val srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 48000
            val srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            val startUs = max(0L, startMs * 1000L)
            val endUs = startUs + durationMs * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            codec = CodecCapabilityRegistry.createDecoder(mime, format)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            // Pre-size bounded output collector for window duration (e.g. 25s @ 8kHz = 200,000 floats = 800 KB)
            val expectedOutSamples = ((durationMs * targetSampleRateHz) / 1000L).toInt() + targetSampleRateHz
            val chunkList = ArrayList<FloatArray>(32)
            var totalCollected = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val sampleTimeUs = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                            extractor.advance()
                            if (sampleTimeUs > endUs + 500_000L) {
                                inputDone = true
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val ptsUs = info.presentationTimeUs
                            if (ptsUs >= startUs - 50_000L && ptsUs <= endUs + 100_000L) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val pcmShorts = ShortArray(info.size / 2)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcmShorts)
                                val activeFormat = codec.outputFormat
                                val ch = if (activeFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    activeFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                } else srcChannels
                                val sr = if (activeFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    activeFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                } else srcSampleRate
                                val mono = AudioResampler.downmixToMono(pcmShorts, pcmShorts.size, ch)
                                val resampled = AudioResampler.resample(mono, sr, targetSampleRateHz)
                                chunkList.add(resampled)
                                totalCollected += resampled.size
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            totalCollected >= expectedOutSamples ||
                            info.presentationTimeUs > endUs + 100_000L
                        ) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone) outputDone = true
                    }
                }
            }

            val merged = FloatArray(totalCollected)
            var cursor = 0
            for (c in chunkList) {
                System.arraycopy(c, 0, merged, cursor, c.size)
                cursor += c.size
            }

            return DecodedWindow(
                monoSamples = merged,
                sampleRateHz = targetSampleRateHz,
                originalChannels = srcChannels,
                originalSampleRateHz = srcSampleRate,
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (FfmpegKitEngine.isAvailable) {
                return FfmpegKitEngine.decodeWindowMono(
                    context = context,
                    uri = uri,
                    displayName = displayName,
                    audioStreamOrdinal = audioStreamOrdinal,
                    startMs = startMs,
                    durationMs = durationMs,
                    targetSampleRateHz = targetSampleRateHz,
                    tempDir = tempDir,
                )
            }
            throw e
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /**
     * Streams a full audio track to a temporary raw PCM16 LE file on disk for lossless
     * delayed export or audio preview. Returns Pair(sampleRateHz, channelCount).
     */
    suspend fun decodeTrackToTempPcmFile(
        uri: Uri,
        displayName: String,
        trackIndex: Int,
        destPcmFile: File,
        maxDurationMs: Long = Long.MAX_VALUE,
        audioStreamOrdinal: Int = 0,
        onProgress: (Float) -> Unit = {},
    ): Pair<Int, Int> {
        currentCoroutineContext().ensureActive()

        // WAV shortcut: copy raw data section streaming
        if (displayName.lowercase().endsWith(".wav")) {
            val tempWav = File(tempDir, "src_${System.nanoTime()}.wav")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    PcmWaveStore.copyStreamToTempFile(input, tempWav)
                }
                val header = PcmWaveStore.readWavHeader(tempWav)
                    ?: throw IllegalStateException("Invalid WAV header")
                val maxBytes = if (maxDurationMs < Long.MAX_VALUE) {
                    min(header.dataSizeBytes, ((maxDurationMs * header.sampleRateHz) / 1000L) * header.bytesPerFrame)
                } else header.dataSizeBytes

                FileInputStream(tempWav).use { input ->
                    var skipLeft = header.dataOffsetBytes
                    while (skipLeft > 0L) {
                        val s = input.skip(skipLeft)
                        if (s <= 0L) break
                        skipLeft -= s
                    }
                    BufferedOutputStream(FileOutputStream(destPcmFile), 65536).use { out ->
                        val buf = ByteArray(65536)
                        var copied = 0L
                        while (copied < maxBytes) {
                            currentCoroutineContext().ensureActive()
                            val toRead = min(buf.size.toLong(), maxBytes - copied).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            copied += n
                            if (maxBytes > 0) onProgress((copied.toFloat() / maxBytes).coerceIn(0f, 1f))
                        }
                    }
                }
                return Pair(header.sampleRateHz, header.channelCount)
            } finally {
                tempWav.delete()
            }
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val format = extractor.getTrackFormat(trackIndex)
            val rawMime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Missing MIME type")
            val mime = CodecCapabilityRegistry.normalizeTrackMime(rawMime, displayName)
            if (CodecCapabilityRegistry.findMediaCodecDecodersOnly(mime, format).isEmpty()) {
                if (FfmpegKitEngine.canDecodeMime(mime)) {
                    return FfmpegKitEngine.decodeTrackToPcm16File(
                        context = context,
                        uri = uri,
                        displayName = displayName,
                        audioStreamOrdinal = audioStreamOrdinal,
                        destPcmFile = destPcmFile,
                        maxDurationMs = maxDurationMs,
                        onProgress = onProgress,
                    )
                }
                throw IllegalStateException(
                    "Codec ${CodecCapabilityRegistry.prettyCodecName(mime)} ($mime) has no decoder on this device or in the bundled FFmpeg build.",
                )
            }
            val totalDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 1L
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 48000
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            extractor.selectTrack(trackIndex)
            codec = CodecCapabilityRegistry.createDecoder(mime, format)
            codec.configure(format, null, null, 0)
            codec.start()

            val maxUs = if (maxDurationMs < Long.MAX_VALUE) maxDurationMs * 1000L else Long.MAX_VALUE
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val byteTransfer = ByteArray(65536)

            BufferedOutputStream(FileOutputStream(destPcmFile), 65536).use { out ->
                while (!outputDone) {
                    currentCoroutineContext().ensureActive()

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx) ?: continue
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                                if (pts > maxUs) inputDone = true
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                var remaining = info.size
                                while (remaining > 0) {
                                    val chunk = min(remaining, byteTransfer.size)
                                    outBuf.get(byteTransfer, 0, chunk)
                                    out.write(byteTransfer, 0, chunk)
                                    remaining -= chunk
                                }
                                if (totalDurationUs > 0) {
                                    onProgress((info.presentationTimeUs.toFloat() / totalDurationUs).coerceIn(0f, 1f))
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                                info.presentationTimeUs > maxUs
                            ) {
                                outputDone = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val fmt = codec.outputFormat
                            if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (inputDone) outputDone = true
                        }
                    }
                }
            }
            return Pair(sampleRate, channels)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (FfmpegKitEngine.isAvailable) {
                return FfmpegKitEngine.decodeTrackToPcm16File(
                    context = context,
                    uri = uri,
                    displayName = displayName,
                    audioStreamOrdinal = audioStreamOrdinal,
                    destPcmFile = destPcmFile,
                    maxDurationMs = maxDurationMs,
                    onProgress = onProgress,
                )
            }
            throw e
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /**
     * Option A: Exports corrected target audio with exact [delayMs] to a SAF URI.
     * Supports lossless WAV PCM16 and local AAC-LC M4A encoding.
     */
    suspend fun exportCorrectedAudio(
        targetUri: Uri,
        targetDisplayName: String,
        targetTrackIndex: Int,
        delayMs: Long,
        format: AudioExportFormat,
        outputUri: Uri,
        targetAudioStreamOrdinal: Int = 0,
        onStage: (String, Float) -> Unit,
    ): Long {
        val tempPcm = File(tempDir, "exp_src_${System.nanoTime()}.pcm")
        val tempOutFile = File(tempDir, "exp_out_${System.nanoTime()}.${format.extension}")
        try {
            onStage("Decoding target audio to temp PCM…", 0.05f)
            val (sampleRate, channels) = decodeTrackToTempPcmFile(
                uri = targetUri,
                displayName = targetDisplayName,
                trackIndex = targetTrackIndex,
                destPcmFile = tempPcm,
                audioStreamOrdinal = targetAudioStreamOrdinal,
                onProgress = { onStage("Decoding target audio…", 0.05f + it * 0.45f) },
            )

            val outBytes = when (format) {
                AudioExportFormat.WAV_PCM16 -> {
                    onStage("Applying exact ${delayMs} ms delay & writing lossless WAV…", 0.52f)
                    val outStream = context.contentResolver.openOutputStream(outputUri)
                        ?: throw IllegalStateException("Cannot open output destination URI")
                    outStream.use { dest ->
                        PcmWaveStore.writeDelayedWav(
                            sourcePcmFile = tempPcm,
                            destStream = dest,
                            sampleRateHz = sampleRate,
                            channelCount = channels,
                            delayMs = delayMs,
                            onProgress = { onStage("Writing WAV stream…", 0.52f + it * 0.46f) },
                        )
                    }
                }
                AudioExportFormat.M4A_AAC -> {
                    onStage("Encoding AAC-LC M4A with ${delayMs} ms delay…", 0.52f)
                    encodeDelayedPcmToAacM4a(
                        pcmFile = tempPcm,
                        sampleRateHz = sampleRate,
                        channelCount = min(channels, 2),
                        sourceChannels = channels,
                        delayMs = delayMs,
                        destM4a = tempOutFile,
                        onProgress = { onStage("Encoding AAC audio…", 0.52f + it * 0.38f) },
                    )
                    onStage("Copying M4A to destination…", 0.92f)
                    val outStream = context.contentResolver.openOutputStream(outputUri)
                        ?: throw IllegalStateException("Cannot open output destination URI")
                    outStream.use { dest ->
                        FileInputStream(tempOutFile).use { src ->
                            src.copyTo(dest, 65536)
                        }
                    }
                    tempOutFile.length()
                }
            }
            onStage("Export complete", 1f)
            return outBytes
        } finally {
            tempPcm.delete()
            tempOutFile.delete()
        }
    }

    /**
     * Option B: Muxes video (stream-copied lossless!) + optional original audio + delayed dubbed AAC track into MP4.
     * Never overwrites the original video file.
     */
    suspend fun muxCorrectedAudioIntoVideo(
        refVideoUri: Uri,
        refAudioTrackIndex: Int,
        includeOriginalAudio: Boolean,
        targetAudioUri: Uri,
        targetDisplayName: String,
        targetTrackIndex: Int,
        delayMs: Long,
        outputLanguageCode: String,
        outputUri: Uri,
        targetAudioStreamOrdinal: Int = 0,
        onStage: (String, Float) -> Unit,
    ): Pair<Long, String?> {
        val tempDubPcm = File(tempDir, "mux_dub_${System.nanoTime()}.pcm")
        val tempDubM4a = File(tempDir, "mux_dub_${System.nanoTime()}.m4a")
        val tempMuxMp4 = File(tempDir, "mux_out_${System.nanoTime()}.mp4")
        var warning: String? = null

        try {
            onStage("Decoding target dubbed audio…", 0.05f)
            val (sr, srcCh) = decodeTrackToTempPcmFile(
                uri = targetAudioUri,
                displayName = targetDisplayName,
                trackIndex = targetTrackIndex,
                destPcmFile = tempDubPcm,
                audioStreamOrdinal = targetAudioStreamOrdinal,
                onProgress = { onStage("Decoding target audio…", 0.05f + it * 0.30f) },
            )

            onStage("Applying ${delayMs} ms delay & encoding mux-ready AAC…", 0.36f)
            encodeDelayedPcmToAacM4a(
                pcmFile = tempDubPcm,
                sampleRateHz = sr,
                channelCount = min(srcCh, 2),
                sourceChannels = srcCh,
                delayMs = delayMs,
                destM4a = tempDubM4a,
                onProgress = { onStage("Encoding synced AAC track…", 0.36f + it * 0.28f) },
            )

            onStage("Stream-copying video & muxing audio tracks…", 0.65f)
            val videoExtractor = MediaExtractor()
            val dubExtractor = MediaExtractor()
            val muxer = MediaMuxer(tempMuxMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerStarted = false

            try {
                videoExtractor.setDataSource(context, refVideoUri, null)
                dubExtractor.setDataSource(tempDubM4a.absolutePath)

                var videoTrackSrc = -1
                var origAudioSrc = -1
                var videoDurationUs = 1L
                for (i in 0 until videoExtractor.trackCount) {
                    val fmt = videoExtractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (videoTrackSrc < 0 && mime.startsWith("video/")) {
                        videoTrackSrc = i
                        if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                            videoDurationUs = max(1L, fmt.getLong(MediaFormat.KEY_DURATION))
                        }
                    } else if (includeOriginalAudio && i == refAudioTrackIndex && mime.startsWith("audio/")) {
                        origAudioSrc = i
                    }
                }

                if (videoTrackSrc < 0) {
                    throw IllegalStateException("No video track found in reference file.")
                }

                val videoMuxIdx = muxer.addTrack(videoExtractor.getTrackFormat(videoTrackSrc))

                var origAudioMuxIdx = -1
                if (origAudioSrc >= 0) {
                    val origFmt = videoExtractor.getTrackFormat(origAudioSrc)
                    val origMime = origFmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (origMime == "audio/mp4a-latm" || origMime == "audio/ac3" || origMime == "audio/eac3") {
                        runCatching { origAudioMuxIdx = muxer.addTrack(origFmt) }
                            .onFailure {
                                warning = "Original audio ($origMime) could not be stream-copied into MP4 container; exported video + synced dubbed track."
                            }
                    } else {
                        warning = "Original audio ($origMime) is incompatible with MP4 stream-copy without FFmpeg; exported video + synced dubbed track."
                    }
                }

                val dubFmt = dubExtractor.getTrackFormat(0).apply {
                    setString(MediaFormat.KEY_LANGUAGE, outputLanguageCode.lowercase().ifBlank { "hin" })
                }
                val dubMuxIdx = muxer.addTrack(dubFmt)

                muxer.start()
                muxerStarted = true

                val buf = ByteBuffer.allocate(1024 * 1024)
                val info = MediaCodec.BufferInfo()

                // Copy video track (zero re-encoding!)
                videoExtractor.selectTrack(videoTrackSrc)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = videoExtractor.readSampleData(buf, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = videoExtractor.sampleTime
                    info.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(videoMuxIdx, buf, info)
                    videoExtractor.advance()
                    onStage("Copying video stream…", 0.65f + (info.presentationTimeUs.toFloat() / videoDurationUs).coerceIn(0f, 1f) * 0.16f)
                }
                videoExtractor.unselectTrack(videoTrackSrc)

                // Copy original audio track if compatible
                if (origAudioMuxIdx >= 0 && origAudioSrc >= 0) {
                    videoExtractor.selectTrack(origAudioSrc)
                    videoExtractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = videoExtractor.readSampleData(buf, 0)
                        if (size < 0) break
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = videoExtractor.sampleTime
                        info.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                        muxer.writeSampleData(origAudioMuxIdx, buf, info)
                        videoExtractor.advance()
                    }
                }

                // Mux delayed dubbed AAC track
                dubExtractor.selectTrack(0)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = dubExtractor.readSampleData(buf, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = dubExtractor.sampleTime
                    info.flags = 0
                    muxer.writeSampleData(dubMuxIdx, buf, info)
                    dubExtractor.advance()
                }
            } finally {
                if (muxerStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
                videoExtractor.release()
                dubExtractor.release()
            }

            onStage("Saving MP4 to destination…", 0.90f)
            val outStream = context.contentResolver.openOutputStream(outputUri)
                ?: throw IllegalStateException("Cannot open output destination URI")
            outStream.use { dest ->
                FileInputStream(tempMuxMp4).use { src ->
                    src.copyTo(dest, 65536)
                }
            }
            val finalSize = tempMuxMp4.length()
            onStage("Mux complete", 1f)
            return Pair(finalSize, warning)
        } finally {
            tempDubPcm.delete()
            tempDubM4a.delete()
            tempMuxMp4.delete()
        }
    }

    private suspend fun encodeDelayedPcmToAacM4a(
        pcmFile: File,
        sampleRateHz: Int,
        channelCount: Int,
        sourceChannels: Int,
        delayMs: Long,
        destM4a: File,
        onProgress: (Float) -> Unit,
    ) {
        val outputFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRateHz, channelCount).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, if (channelCount >= 2) 192_000 else 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(destM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1

        val srcBytesPerFrame = max(1, sourceChannels * 2)
        val outBytesPerFrame = max(1, channelCount * 2)
        val offsetFrames = ((delayMs * sampleRateHz) / 1000.0).toLong()
        val delayBytesSilence = if (offsetFrames > 0) offsetFrames * outBytesPerFrame else 0L
        var silenceLeft = delayBytesSilence
        val srcFileBytes = pcmFile.length()

        val totalExpectedOut = if (delayMs >= 0) {
            (srcFileBytes / srcBytesPerFrame) * outBytesPerFrame + delayBytesSilence
        } else {
            max(0L, ((srcFileBytes / srcBytesPerFrame) + offsetFrames) * outBytesPerFrame)
        }

        val rawReadBuf = ByteArray(8192)
        val info = MediaCodec.BufferInfo()
        var totalFramesSubmitted = 0L
        var inputDone = false
        var outputDone = false
        var processedBytes = 0L

        try {
            FileInputStream(pcmFile).use { input ->
                if (delayMs < 0L) {
                    var skipBytes = min(abs(offsetFrames) * srcBytesPerFrame, srcFileBytes)
                    while (skipBytes > 0L) {
                        val s = input.skip(skipBytes)
                        if (s <= 0L) break
                        skipBytes -= s
                    }
                }

                while (!outputDone) {
                    currentCoroutineContext().ensureActive()

                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx) ?: continue
                            inBuf.clear()
                            val capacity = inBuf.remaining()
                            val ptsUs = (totalFramesSubmitted * 1_000_000L) / sampleRateHz

                            if (silenceLeft > 0L) {
                                val zeros = min(silenceLeft, capacity.toLong()).toInt()
                                val alignedZeros = (zeros / outBytesPerFrame) * outBytesPerFrame
                                val putLen = max(0, alignedZeros)
                                inBuf.put(ByteArray(putLen))
                                silenceLeft -= putLen
                                totalFramesSubmitted += (putLen / outBytesPerFrame)
                                processedBytes += putLen
                                encoder.queueInputBuffer(inIdx, 0, putLen, ptsUs, 0)
                            } else {
                                val maxFrames = min(capacity / outBytesPerFrame, rawReadBuf.size / srcBytesPerFrame)
                                val n = input.read(rawReadBuf, 0, max(1, maxFrames) * srcBytesPerFrame)
                                if (n <= 0) {
                                    encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val framesRead = n / srcBytesPerFrame
                                    if (sourceChannels == channelCount) {
                                        inBuf.put(rawReadBuf, 0, framesRead * outBytesPerFrame)
                                    } else {
                                        // Downmix surround -> stereo for universal AAC compatibility
                                        val srcBb = ByteBuffer.wrap(rawReadBuf, 0, n).order(ByteOrder.LITTLE_ENDIAN)
                                        val dstShorts = ShortArray(framesRead * channelCount)
                                        for (f in 0 until framesRead) {
                                            val base = f * sourceChannels
                                            val l = srcBb.getShort(base * 2).toFloat()
                                            val r = if (sourceChannels > 1) srcBb.getShort((base + 1) * 2).toFloat() else l
                                            val c = if (sourceChannels >= 6) srcBb.getShort((base + 2) * 2).toFloat() * 0.707f else 0f
                                            if (channelCount == 1) {
                                                dstShorts[f] = ((l + r) * 0.5f + c).toInt().coerceIn(-32768, 32767).toShort()
                                            } else {
                                                dstShorts[f * 2] = (l + c).toInt().coerceIn(-32768, 32767).toShort()
                                                dstShorts[f * 2 + 1] = (r + c).toInt().coerceIn(-32768, 32767).toShort()
                                            }
                                        }
                                        inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(dstShorts)
                                        inBuf.position(framesRead * outBytesPerFrame)
                                    }
                                    totalFramesSubmitted += framesRead
                                    processedBytes += framesRead * outBytesPerFrame
                                    encoder.queueInputBuffer(inIdx, 0, framesRead * outBytesPerFrame, ptsUs, 0)
                                    if (totalExpectedOut > 0) {
                                        onProgress((processedBytes.toFloat() / totalExpectedOut).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                if (!muxerStarted) {
                                    trackIndex = muxer.addTrack(encoder.outputFormat)
                                    muxer.start()
                                    muxerStarted = true
                                }
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                muxer.writeSampleData(trackIndex, outBuf, info)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (inputDone) outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun queryFileMeta(uri: Uri): Pair<String, Long> {
        var name = "Selected Media"
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return Pair(name, size)
    }

    @Suppress("unused")
    private fun apiLevelCheck() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
}
