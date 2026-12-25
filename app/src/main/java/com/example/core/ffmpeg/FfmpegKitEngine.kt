package com.example.core.ffmpeg

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.StreamInformation
import com.example.core.audio.AndroidMediaEngine
import com.example.core.dsp.AudioResampler
import com.example.core.model.AudioTrackInfo
import com.example.core.model.MediaFileInfo
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Bundled 16KB-aligned FFmpegKit engine (`com.moizhassan.ffmpeg:ffmpeg-kit-16kb`).
 *
 * Acts as a real offline fallback for media inspection and audio decoding whenever Android's
 * platform `MediaExtractor` / `MediaCodec` lacks a decoder (e.g., EAC3, AC3, DTS, TrueHD, WMA)
 * or fails to parse a container / raw bitstream.
 *
 * Probes the actual compiled-in decoders at runtime via `ffmpeg -decoders` so the app never
 * advertises a codec that this binary cannot truly decode.
 */
object FfmpegKitEngine {

    private const val DECODER_PREFIX = "FFmpegKit"

    private val decoderLineRegex = Regex("""^\s*A[A-Z.]{5}\s+([a-zA-Z0-9_]+)\s+""")

    @Volatile
    private var availabilityChecked: Boolean = false

    @Volatile
    private var availableCached: Boolean = false

    @Volatile
    private var versionCached: String = ""

    @Volatile
    private var audioDecodersCached: Set<String> = emptySet()

    private val lock = Any()

    /**
     * `true` when the bundled FFmpegKit native libraries load cleanly and execute in this runtime.
     * Safely returns `false` on plain JVM unit tests without throwing `UnsatisfiedLinkError`.
     */
    val isAvailable: Boolean
        get() {
            ensureInitialized()
            return availableCached
        }

    fun versionShort(): String {
        ensureInitialized()
        return versionCached.ifBlank { "6.x" }
    }

    fun availableAudioDecoders(): Set<String> {
        ensureInitialized()
        return audioDecodersCached
    }

    private fun ensureInitialized() {
        if (availabilityChecked) return
        synchronized(lock) {
            if (availabilityChecked) return
            val ok = runCatching {
                val verSession = FFmpegKit.executeWithArguments(arrayOf("-hide_banner", "-version"))
                if (!ReturnCode.isSuccess(verSession.returnCode)) {
                    false
                } else {
                    val out = verSession.output.orEmpty()
                    val firstLine = out.lineSequence().firstOrNull { it.contains("ffmpeg version", ignoreCase = true) }.orEmpty()
                    versionCached = firstLine
                        .substringAfter("ffmpeg version ", "")
                        .substringBefore(' ')
                        .ifBlank { "bundled" }

                    val decSession = FFmpegKit.executeWithArguments(arrayOf("-hide_banner", "-decoders"))
                    if (ReturnCode.isSuccess(decSession.returnCode)) {
                        audioDecodersCached = parseDecoderNamesFromOutput(decSession.output.orEmpty())
                    }
                    true
                }
            }.getOrDefault(false)
            availableCached = ok
            availabilityChecked = true
        }
    }

    /**
     * Pure-JVM helper parsing `ffmpeg -decoders` output into exact audio decoder short names.
     */
    fun parseDecoderNamesFromOutput(output: String): Set<String> {
        val result = linkedSetOf<String>()
        for (line in output.lineSequence()) {
            val match = decoderLineRegex.find(line) ?: continue
            val name = match.groupValues[1].trim().lowercase(Locale.US)
            if (name.isNotEmpty() && name != "=") {
                result.add(name)
            }
        }
        return result
    }

    /**
     * Pure-JVM mapping from canonical audio MIME type to FFmpeg decoder short names.
     */
    fun ffmpegDecoderCandidatesForMime(mimeType: String): List<String> =
        when (mimeType.trim().lowercase(Locale.US)) {
            "audio/eac3", "audio/eac3-joc", "audio/x-eac3", "audio/ec3", "audio/ec-3", "audio/ddp" ->
                listOf("eac3")
            "audio/ac3", "audio/x-ac3", "audio/dolby-ac3" ->
                listOf("ac3")
            "audio/vnd.dts", "audio/dts", "audio/x-dts", "audio/vnd.dts.hd", "audio/dts-hd" ->
                listOf("dca")
            "audio/true-hd", "audio/truehd", "audio/x-truehd", "audio/mlp" ->
                listOf("truehd", "mlp")
            "audio/alac", "audio/x-alac" ->
                listOf("alac")
            "audio/x-ms-wma", "audio/wma" ->
                listOf("wmav2", "wmapro", "wmav1", "wmalossless")
            "audio/opus", "audio/x-opus" ->
                listOf("libopus", "opus")
            "audio/vorbis", "audio/x-vorbis" ->
                listOf("libvorbis", "vorbis")
            "audio/flac", "audio/x-flac" ->
                listOf("flac")
            "audio/mp4a-latm", "audio/aac", "audio/x-aac", "audio/aacp" ->
                listOf("aac", "aac_fixed")
            "audio/mpeg", "audio/mp3", "audio/x-mp3" ->
                listOf("mp3", "mp3float")
            "audio/raw", "audio/wav", "audio/x-wav", "audio/wave" ->
                listOf("pcm_s16le", "pcm_s24le", "pcm_s32le", "pcm_f32le")
            else -> emptyList()
        }

    /**
     * Pure-JVM mapping from FFprobe/FFmpeg codec name to canonical MIME type.
     */
    fun mimeForFfmpegCodec(codecName: String): String {
        val c = codecName.trim().lowercase(Locale.US)
        return when {
            c == "eac3" -> "audio/eac3"
            c == "ac3" -> "audio/ac3"
            c == "dca" || c == "dts" -> "audio/vnd.dts"
            c == "truehd" || c == "mlp" -> "audio/true-hd"
            c == "alac" -> "audio/alac"
            c == "aac" || c == "aac_latm" || c == "aac_fixed" -> "audio/mp4a-latm"
            c == "mp3" || c == "mp3float" -> "audio/mpeg"
            c == "flac" -> "audio/flac"
            c == "opus" || c == "libopus" -> "audio/opus"
            c == "vorbis" || c == "libvorbis" -> "audio/vorbis"
            c.startsWith("wma") -> "audio/x-ms-wma"
            c.startsWith("pcm_") -> "audio/raw"
            c == "h264" || c == "avc" -> "video/avc"
            c == "hevc" || c == "h265" -> "video/hevc"
            c == "vp9" -> "video/x-vnd.on2.vp9"
            c == "av1" -> "video/av01"
            else -> "audio/$c"
        }
    }

    /**
     * Returns the display label for the real FFmpeg decoder backing [mimeType], or `null` if
     * FFmpegKit is unavailable or does not include a decoder for [mimeType].
     */
    fun findDecoderLabelForMime(mimeType: String): String? {
        if (!isAvailable) return null
        val decoder = ffmpegDecoderCandidatesForMime(mimeType)
            .firstOrNull { it in audioDecodersCached }
            ?: return null
        return "$DECODER_PREFIX ($decoder)"
    }

    fun canDecodeMime(mimeType: String): Boolean = findDecoderLabelForMime(mimeType) != null

    /**
     * Probes media metadata and streams using bundled FFprobeKit directly via SAF URI.
     * Supports raw elementary streams (`.eac3`, `.ac3`, `.dts`, `.thd`) and containers
     * that Android's `MediaExtractor` cannot parse.
     */
    fun inspectMedia(
        context: Context,
        uri: Uri,
        displayName: String,
        sizeBytes: Long,
        containerLabel: String,
        mimeHint: String,
    ): MediaFileInfo {
        if (!isAvailable) {
            throw IllegalStateException("Bundled FFmpeg engine is not available on this runtime.")
        }
        val safPath = FFmpegKitConfig.getSafParameterForRead(context, uri)
            ?: throw IllegalStateException("Could not open SAF stream for '$displayName'.")

        val session = FFprobeKit.getMediaInformation(safPath)
        val info = session.mediaInformation
            ?: throw IllegalStateException(
                "FFprobe could not parse '$displayName': ${session.allLogsAsString.takeLast(300)}",
            )

        val containerDurationMs = parseDurationMs(info.duration)
        var maxDurationMs = containerDurationMs
        var videoCodecLabel: String? = null
        val audioTracks = mutableListOf<AudioTrackInfo>()

        val streams = info.streams.orEmpty()
        for (stream in streams) {
            val type = stream.type?.lowercase(Locale.US).orEmpty()
            val codecRaw = stream.codec?.lowercase(Locale.US).orEmpty()
            val streamDurationMs = parseDurationMs(stream.getStringProperty("duration"))
            if (streamDurationMs > maxDurationMs) maxDurationMs = streamDurationMs

            if (type == "video" && videoCodecLabel == null) {
                val vidMime = mimeForFfmpegCodec(codecRaw)
                videoCodecLabel = CodecCapabilityRegistry.prettyCodecName(vidMime)
            } else if (type == "audio") {
                val mime = CodecCapabilityRegistry.normalizeTrackMime(
                    mimeForFfmpegCodec(codecRaw),
                    displayName,
                )
                val sampleRate = stream.sampleRate?.toIntOrNull() ?: 48000
                val channels = parseChannelCount(stream)
                val bitrate = stream.bitrate?.toLongOrNull()
                    ?: info.bitrate?.toLongOrNull()
                    ?: 0L
                var effectiveDurationMs = if (streamDurationMs > 0L) streamDurationMs else containerDurationMs
                if (effectiveDurationMs <= 0L && bitrate > 0L && sizeBytes > 0L) {
                    effectiveDurationMs = (sizeBytes * 8_000L) / bitrate
                    if (effectiveDurationMs > maxDurationMs) maxDurationMs = effectiveDurationMs
                }

                val lang = stream.allProperties
                    ?.optJSONObject("tags")
                    ?.optString("language")
                    .orEmpty()
                    .ifBlank { "und" }

                val ffDecoder = findDecoderLabelForMime(mime)
                val deviceDecoders = CodecCapabilityRegistry.findMediaCodecDecodersOnly(mime)
                val chosenDecoder = deviceDecoders.firstOrNull() ?: ffDecoder
                val supported = chosenDecoder != null

                val ordinal = audioTracks.size
                val streamIdx = stream.index?.toInt() ?: ordinal
                val pretty = CodecCapabilityRegistry.prettyCodecName(mime)
                audioTracks.add(
                    AudioTrackInfo(
                        trackIndex = streamIdx,
                        audioStreamOrdinal = ordinal,
                        codecName = pretty,
                        mimeType = mime,
                        language = lang,
                        title = "Track ${ordinal + 1} • $pretty",
                        channelCount = channels,
                        sampleRateHz = sampleRate,
                        bitrateBps = bitrate,
                        durationMs = effectiveDurationMs,
                        isSupportedByDevice = supported,
                        decoderName = chosenDecoder,
                    ),
                )
            }
        }

        // Fallback if FFprobe reported container format for a raw elementary stream with empty stream list
        if (audioTracks.isEmpty()) {
            val inferredMime = CodecCapabilityRegistry.normalizeTrackMime(mimeHint, displayName)
            if (inferredMime.startsWith("audio/")) {
                val ffDecoder = findDecoderLabelForMime(inferredMime)
                val bitrate = info.bitrate?.toLongOrNull() ?: 0L
                val estDurationMs = when {
                    maxDurationMs > 0L -> maxDurationMs
                    bitrate > 0L && sizeBytes > 0L -> (sizeBytes * 8_000L) / bitrate
                    else -> 0L
                }
                if (estDurationMs > maxDurationMs) maxDurationMs = estDurationMs
                audioTracks.add(
                    AudioTrackInfo(
                        trackIndex = 0,
                        audioStreamOrdinal = 0,
                        codecName = CodecCapabilityRegistry.prettyCodecName(inferredMime),
                        mimeType = inferredMime,
                        language = "und",
                        title = "Track 1 • ${CodecCapabilityRegistry.prettyCodecName(inferredMime)}",
                        channelCount = 2,
                        sampleRateHz = 48000,
                        bitrateBps = bitrate,
                        durationMs = estDurationMs,
                        isSupportedByDevice = ffDecoder != null,
                        decoderName = ffDecoder,
                    ),
                )
            }
        }

        return MediaFileInfo(
            uriString = uri.toString(),
            displayName = displayName,
            sizeBytes = sizeBytes,
            durationMs = maxDurationMs,
            mimeType = mimeHint.ifBlank { audioTracks.firstOrNull()?.mimeType.orEmpty() },
            containerLabel = containerLabel,
            videoCodecLabel = videoCodecLabel,
            audioTracks = audioTracks,
        )
    }

    /**
     * Decodes a bounded `[startMs, startMs + durationMs]` audio segment directly from [uri]
     * into mono normalized floats at [targetSampleRateHz] (default 8 kHz) via FFmpegKit.
     *
     * Uses fast input-side seeking (`-ss` before `-i`) first, and retries with accurate
     * output-side seeking if a raw elementary stream yields an empty buffer.
     */
    fun decodeWindowMono(
        context: Context,
        uri: Uri,
        displayName: String,
        audioStreamOrdinal: Int,
        startMs: Long,
        durationMs: Long,
        targetSampleRateHz: Int = AudioResampler.ANALYSIS_SAMPLE_RATE,
        tempDir: File,
    ): AndroidMediaEngine.DecodedWindow {
        if (!isAvailable) {
            throw IllegalStateException("Bundled FFmpeg decoder is unavailable for '$displayName'.")
        }
        val tempPcm = File(tempDir, "ffwin_${System.nanoTime()}.pcm")
        try {
            val startSec = formatSeconds(max(0L, startMs))
            val durSec = formatSeconds(max(500L, durationMs))

            // Fast input-side seek
            var ok = runWindowDecode(
                context = context,
                uri = uri,
                audioStreamOrdinal = audioStreamOrdinal,
                startSec = startSec,
                durSec = durSec,
                targetSampleRateHz = targetSampleRateHz,
                accurateSeek = false,
                outFile = tempPcm,
            )
            // Retry with accurate output-side seek for raw streams where -ss before -i overshoots
            if (!ok || tempPcm.length() < 2L) {
                tempPcm.delete()
                ok = runWindowDecode(
                    context = context,
                    uri = uri,
                    audioStreamOrdinal = audioStreamOrdinal,
                    startSec = startSec,
                    durSec = durSec,
                    targetSampleRateHz = targetSampleRateHz,
                    accurateSeek = true,
                    outFile = tempPcm,
                )
            }
            if (!ok || tempPcm.length() < 2L) {
                throw IllegalStateException("FFmpeg could not decode audio window from '$displayName'.")
            }

            val bytes = tempPcm.readBytes()
            val sampleCount = bytes.size / 2
            val floats = FloatArray(sampleCount)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until sampleCount) {
                floats[i] = bb.short / 32768f
            }

            return AndroidMediaEngine.DecodedWindow(
                monoSamples = floats,
                sampleRateHz = targetSampleRateHz,
                originalChannels = 1,
                originalSampleRateHz = targetSampleRateHz,
            )
        } finally {
            tempPcm.delete()
        }
    }

    private fun runWindowDecode(
        context: Context,
        uri: Uri,
        audioStreamOrdinal: Int,
        startSec: String,
        durSec: String,
        targetSampleRateHz: Int,
        accurateSeek: Boolean,
        outFile: File,
    ): Boolean {
        val safPath = FFmpegKitConfig.getSafParameterForRead(context, uri) ?: return false
        val args = if (accurateSeek) {
            arrayOf(
                "-y", "-hide_banner", "-loglevel", "error",
                "-i", safPath,
                "-ss", startSec,
                "-t", durSec,
                "-map", "0:a:$audioStreamOrdinal",
                "-vn", "-sn", "-dn",
                "-ac", "1",
                "-ar", targetSampleRateHz.toString(),
                "-f", "s16le",
                "-acodec", "pcm_s16le",
                outFile.absolutePath,
            )
        } else {
            arrayOf(
                "-y", "-hide_banner", "-loglevel", "error",
                "-ss", startSec,
                "-i", safPath,
                "-t", durSec,
                "-map", "0:a:$audioStreamOrdinal",
                "-vn", "-sn", "-dn",
                "-ac", "1",
                "-ar", targetSampleRateHz.toString(),
                "-f", "s16le",
                "-acodec", "pcm_s16le",
                outFile.absolutePath,
            )
        }
        val session = FFmpegKit.executeWithArguments(args)
        return ReturnCode.isSuccess(session.returnCode)
    }

    /**
     * Decodes a full audio track to a temporary signed 16-bit LE PCM file via FFmpegKit,
     * preserving original sample rate and channel count for lossless WAV export, M4A export, or muxing.
     */
    fun decodeTrackToPcm16File(
        context: Context,
        uri: Uri,
        displayName: String,
        audioStreamOrdinal: Int,
        destPcmFile: File,
        maxDurationMs: Long = Long.MAX_VALUE,
        onProgress: (Float) -> Unit = {},
    ): Pair<Int, Int> {
        if (!isAvailable) {
            throw IllegalStateException("Bundled FFmpeg decoder is unavailable for '$displayName'.")
        }

        // Probe native sample rate & channel count first
        var sampleRate = 48000
        var channels = 2
        runCatching {
            val probeSaf = FFmpegKitConfig.getSafParameterForRead(context, uri)
            if (probeSaf != null) {
                val info = FFprobeKit.getMediaInformation(probeSaf).mediaInformation
                val audioStreams = info?.streams.orEmpty().filter {
                    it.type?.equals("audio", ignoreCase = true) == true
                }
                val stream = audioStreams.getOrNull(audioStreamOrdinal) ?: audioStreams.firstOrNull()
                if (stream != null) {
                    sampleRate = stream.sampleRate?.toIntOrNull() ?: 48000
                    channels = parseChannelCount(stream)
                }
            }
        }

        onProgress(0.08f)
        val safPath = FFmpegKitConfig.getSafParameterForRead(context, uri)
            ?: throw IllegalStateException("Could not open SAF stream for '$displayName'.")

        val argList = mutableListOf(
            "-y", "-hide_banner", "-loglevel", "error",
            "-i", safPath,
            "-map", "0:a:$audioStreamOrdinal",
        )
        if (maxDurationMs < Long.MAX_VALUE && maxDurationMs > 0L) {
            argList.add("-t")
            argList.add(formatSeconds(maxDurationMs))
        }
        argList.addAll(
            listOf(
                "-vn", "-sn", "-dn",
                "-f", "s16le",
                "-acodec", "pcm_s16le",
                "-ar", sampleRate.toString(),
                "-ac", channels.toString(),
                destPcmFile.absolutePath,
            ),
        )

        val session = FFmpegKit.executeWithArguments(argList.toTypedArray())
        if (!ReturnCode.isSuccess(session.returnCode) || !destPcmFile.exists() || destPcmFile.length() == 0L) {
            val err = session.allLogsAsString.takeLast(400)
            throw IllegalStateException("FFmpeg failed decoding '$displayName': $err")
        }
        onProgress(1f)
        return Pair(sampleRate, channels)
    }

    private fun parseDurationMs(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val sec = raw.trim().toDoubleOrNull() ?: return 0L
        return if (sec.isFinite() && sec > 0.0) (sec * 1000.0).roundToLong() else 0L
    }

    private fun parseChannelCount(stream: StreamInformation): Int {
        val direct = stream.allProperties?.optInt("channels", 0) ?: 0
        if (direct > 0) return direct
        val layout = stream.channelLayout?.lowercase(Locale.US).orEmpty()
        return when {
            layout.contains("7.1") -> 8
            layout.contains("5.1") -> 6
            layout.contains("quad") -> 4
            layout.contains("2.1") -> 3
            layout.contains("mono") -> 1
            layout.contains("stereo") -> 2
            else -> 2
        }
    }

    private fun formatSeconds(ms: Long): String =
        String.format(Locale.US, "%.3f", ms / 1000.0)
}
