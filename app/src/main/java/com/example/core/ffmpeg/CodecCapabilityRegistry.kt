package com.example.core.ffmpeg

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import com.example.core.model.CodecSupportInfo
import com.example.core.model.ContainerSupportInfo
import com.example.core.model.SupportStatus

/**
 * Probes actual Android [MediaCodecList] decoders on the running device so the app
 * never advertises a codec as supported unless this build can truly decode it.
 *
 * Includes MIME alias normalization (e.g. `audio/eac3`, `audio/eac3-joc`, `audio/x-eac3`,
 * `audio/ec3`, `audio/ec-3`, `audio/ddp`) so real device decoders are never missed due to
 * OEM or extractor MIME tagging differences.
 */
object CodecCapabilityRegistry {

    private data class CodecSpec(
        val label: String,
        val mimeTypes: List<String>,
        val requiresFfmpegWhenMissing: Boolean,
        val note: String,
    )

    private val mimeAliasGroups: List<List<String>> = listOf(
        listOf("audio/eac3", "audio/eac3-joc", "audio/x-eac3", "audio/ec3", "audio/ec-3", "audio/ddp"),
        listOf("audio/ac3", "audio/x-ac3", "audio/dolby-ac3"),
        listOf("audio/mp4a-latm", "audio/aac", "audio/x-aac", "audio/aacp", "audio/mp4"),
        listOf("audio/opus", "audio/x-opus"),
        listOf("audio/vorbis", "audio/x-vorbis"),
        listOf("audio/mpeg", "audio/mp3", "audio/x-mp3"),
        listOf("audio/flac", "audio/x-flac"),
        listOf("audio/raw", "audio/wav", "audio/x-wav", "audio/wave"),
        listOf("audio/alac", "audio/x-alac"),
        listOf("audio/vnd.dts", "audio/dts", "audio/x-dts"),
        listOf("audio/vnd.dts.hd", "audio/dts-hd", "audio/vnd.dts.hd;profile=lbr"),
        listOf("audio/true-hd", "audio/truehd", "audio/x-truehd", "audio/mlp"),
        listOf("audio/x-ms-wma", "audio/wma"),
    )

    private val codecSpecs = listOf(
        CodecSpec(
            label = "AAC / M4A",
            mimeTypes = listOf("audio/mp4a-latm"),
            requiresFfmpegWhenMissing = false,
            note = "Hardware/software decoded natively on all Android devices",
        ),
        CodecSpec(
            label = "EAC3 (Dolby Digital Plus)",
            mimeTypes = listOf("audio/eac3", "audio/eac3-joc"),
            requiresFfmpegWhenMissing = true,
            note = "Available when device firmware includes a Dolby EAC3 decoder or FFmpeg is built in",
        ),
        CodecSpec(
            label = "AC3 (Dolby Digital)",
            mimeTypes = listOf("audio/ac3"),
            requiresFfmpegWhenMissing = true,
            note = "Available when device firmware includes an AC3 decoder or FFmpeg is built in",
        ),
        CodecSpec(
            label = "MP3",
            mimeTypes = listOf("audio/mpeg"),
            requiresFfmpegWhenMissing = false,
            note = "Standard MPEG-1/2 Layer III decoding",
        ),
        CodecSpec(
            label = "FLAC",
            mimeTypes = listOf("audio/flac"),
            requiresFfmpegWhenMissing = false,
            note = "Lossless decoding via Android platform FLAC decoder",
        ),
        CodecSpec(
            label = "Opus",
            mimeTypes = listOf("audio/opus"),
            requiresFfmpegWhenMissing = false,
            note = "Native platform Opus decoding (API 21+)",
        ),
        CodecSpec(
            label = "Vorbis",
            mimeTypes = listOf("audio/vorbis"),
            requiresFfmpegWhenMissing = false,
            note = "Native Ogg/WebM Vorbis decoding",
        ),
        CodecSpec(
            label = "WAV / Linear PCM",
            mimeTypes = listOf("audio/raw"),
            requiresFfmpegWhenMissing = false,
            note = "Direct streaming RIFF PCM reader built in (16/24/32-bit)",
        ),
        CodecSpec(
            label = "ALAC (Apple Lossless)",
            mimeTypes = listOf("audio/alac"),
            requiresFfmpegWhenMissing = true,
            note = "Supported only if device exposes an ALAC decoder or FFmpeg build is enabled",
        ),
        CodecSpec(
            label = "DTS / DTS-HD",
            mimeTypes = listOf("audio/vnd.dts", "audio/vnd.dts.hd"),
            requiresFfmpegWhenMissing = true,
            note = "Licensed codec; usually absent from stock Android MediaCodec without custom FFmpeg",
        ),
        CodecSpec(
            label = "Dolby TrueHD",
            mimeTypes = listOf("audio/true-hd"),
            requiresFfmpegWhenMissing = true,
            note = "Requires device firmware decoder or custom ARM64 FFmpeg build",
        ),
        CodecSpec(
            label = "WMA",
            mimeTypes = listOf("audio/x-ms-wma"),
            requiresFfmpegWhenMissing = true,
            note = "Requires custom ARM64 FFmpeg build on most Android devices",
        ),
    )

    @Volatile
    private var decoderMapCache: Map<String, List<String>>? = null

    private fun getDecoderMap(): Map<String, List<String>> {
        val existing = decoderMapCache
        if (!existing.isNullOrEmpty()) return existing

        val map = mutableMapOf<String, MutableList<String>>()
        runCatching {
            val infos = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            for (info in infos) {
                if (info.isEncoder) continue
                for (type in info.supportedTypes) {
                    val key = type.trim().lowercase()
                    map.getOrPut(key) { mutableListOf() }.add(info.name)
                }
            }
        }
        if (map.isNotEmpty()) {
            decoderMapCache = map
        }
        return map
    }

    /**
     * Returns canonical and alias MIME types for [mimeType] (e.g. EAC3 <-> EAC3-JOC <-> EC3).
     */
    fun mimeAliasesFor(mimeType: String): List<String> {
        val normalized = mimeType.trim().lowercase()
        if (normalized.isEmpty()) return emptyList()
        val group = mimeAliasGroups.firstOrNull { normalized in it }
        return if (group != null) {
            // Put exact reported MIME first, then all aliases
            (listOf(normalized) + group).distinct()
        } else {
            listOf(normalized)
        }
    }

    /**
     * Infers canonical MIME type from filename extension when a container or raw bitstream
     * reports an empty or generic MIME (such as `application/octet-stream`).
     */
    fun normalizeTrackMime(reportedMime: String, displayName: String = ""): String {
        val cleaned = reportedMime.trim().lowercase()
        if (cleaned.startsWith("audio/") && cleaned != "audio/octet-stream" && cleaned != "audio/*") {
            return when (cleaned) {
                "audio/x-eac3", "audio/ec3", "audio/ec-3", "audio/ddp" -> "audio/eac3"
                "audio/x-ac3", "audio/dolby-ac3" -> "audio/ac3"
                "audio/x-opus" -> "audio/opus"
                "audio/x-flac" -> "audio/flac"
                "audio/x-mp3", "audio/mp3" -> "audio/mpeg"
                "audio/aac", "audio/x-aac", "audio/aacp" -> "audio/mp4a-latm"
                else -> cleaned
            }
        }
        return when (displayName.substringAfterLast('.', "").lowercase()) {
            "eac3", "ec3", "ddp" -> "audio/eac3"
            "ac3" -> "audio/ac3"
            "opus" -> "audio/opus"
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "aac", "m4a" -> "audio/mp4a-latm"
            "ogg", "oga" -> "audio/vorbis"
            "wav", "pcm" -> "audio/raw"
            "alac" -> "audio/alac"
            "dts" -> "audio/vnd.dts"
            "thd" -> "audio/true-hd"
            "wma" -> "audio/x-ms-wma"
            else -> cleaned
        }
    }

    /**
     * Queries only platform Android `MediaCodecList` decoders (excluding FFmpeg fallback).
     */
    fun findMediaCodecDecodersOnly(mimeType: String, format: MediaFormat? = null): List<String> {
        val normalized = mimeType.trim().lowercase()
        val aliases = mimeAliasesFor(normalized)
        if (aliases.any { it == "audio/raw" || it == "audio/wav" || it == "audio/x-wav" || it == "audio/wave" }) {
            return listOf("Nexora Streaming PCM Reader")
        }

        val map = getDecoderMap()
        val found = linkedSetOf<String>()
        for (alias in aliases) {
            map[alias]?.forEach { found.add(it) }
        }

        if (format != null && found.isEmpty()) {
            runCatching {
                val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
                codecList.findDecoderForFormat(format)?.let { found.add(it) }
            }
        }
        return found.toList()
    }

    /**
     * Queries all real hardware/software decoders matching [mimeType] or its standard aliases,
     * plus `MediaCodecList.findDecoderForFormat` when [format] is provided, and appends the
     * bundled FFmpegKit decoder when actually compiled into this APK.
     */
    fun findDecoders(mimeType: String, format: MediaFormat? = null): List<String> {
        val normalized = mimeType.trim().lowercase()
        val aliases = mimeAliasesFor(normalized)
        if (aliases.any { it == "audio/raw" || it == "audio/wav" || it == "audio/x-wav" || it == "audio/wave" }) {
            return listOf("Nexora Streaming PCM Reader")
        }

        val found = linkedSetOf<String>()
        found.addAll(findMediaCodecDecodersOnly(normalized, format))
        FfmpegKitEngine.findDecoderLabelForMime(normalized)?.let { found.add(it) }
        return found.toList()
    }

    fun isMimeSupported(mimeType: String, format: MediaFormat? = null): Boolean {
        val normalized = mimeType.trim().lowercase()
        if (normalized == "audio/raw" || normalized == "audio/wav" || normalized == "audio/x-wav" || normalized == "audio/wave") {
            return true
        }
        if (FfmpegNativeBridge.isAvailable) return true
        if (FfmpegKitEngine.canDecodeMime(normalized)) return true
        return findMediaCodecDecodersOnly(normalized, format).isNotEmpty()
    }

    /**
     * Creates a real Android [MediaCodec] decoder using the exact discovered decoder name
     * when available, falling back across canonical MIME aliases (e.g. `audio/eac3-joc` -> `audio/eac3`).
     */
    fun createDecoder(mimeType: String, format: MediaFormat): MediaCodec {
        val decoders = findMediaCodecDecodersOnly(mimeType, format)
        for (name in decoders) {
            if (name == "Nexora Streaming PCM Reader") continue
            val created = runCatching { MediaCodec.createByCodecName(name) }.getOrNull()
            if (created != null) return created
        }
        for (alias in mimeAliasesFor(mimeType)) {
            val created = runCatching { MediaCodec.createDecoderByType(alias) }.getOrNull()
            if (created != null) return created
        }
        throw IllegalStateException(
            "No MediaCodec decoder available on this device for ${prettyCodecName(mimeType)} ($mimeType).",
        )
    }

    fun inspectAudioCodecs(): List<CodecSupportInfo> {
        val ffmpegBuilt = FfmpegNativeBridge.isAvailable
        val ffmpegKitBuilt = FfmpegKitEngine.isAvailable
        return codecSpecs.map { spec ->
            val foundDecoders = spec.mimeTypes.flatMap { findDecoders(it) }.distinct()
            val hasFfmpegKit = spec.mimeTypes.any { FfmpegKitEngine.canDecodeMime(it) }
            val status = when {
                foundDecoders.isNotEmpty() -> SupportStatus.SUPPORTED
                ffmpegBuilt -> SupportStatus.SUPPORTED
                spec.requiresFfmpegWhenMissing -> SupportStatus.REQUIRES_FFMPEG
                else -> SupportStatus.DEVICE_DEPENDENT
            }
            val effectiveNote = when {
                hasFfmpegKit && foundDecoders.none { !it.startsWith("FFmpegKit") } ->
                    "Decoded offline via bundled FFmpegKit ${FfmpegKitEngine.versionShort()} fallback (16KB-aligned)"
                ffmpegKitBuilt && spec.requiresFfmpegWhenMissing && !hasFfmpegKit ->
                    "Not included in this bundled FFmpegKit build; requires custom NDK build"
                else -> spec.note
            }
            CodecSupportInfo(
                codecLabel = spec.label,
                mimeType = spec.mimeTypes.first(),
                status = status,
                decoderNames = foundDecoders,
                note = effectiveNote,
            )
        }
    }

    fun inspectContainers(): List<ContainerSupportInfo> {
        val hasFfmpeg = FfmpegNativeBridge.isAvailable || FfmpegKitEngine.isAvailable
        return listOf(
            ContainerSupportInfo("MP4 / M4V / MOV", ".mp4, .m4v, .mov", SupportStatus.SUPPORTED, "Native demux & zero-loss MediaMuxer output"),
            ContainerSupportInfo("MKV / WebM", ".mkv, .webm", SupportStatus.SUPPORTED, if (hasFfmpeg) "Demux via MediaExtractor or bundled FFmpegKit" else "Demux via MediaExtractor (codec dependent); export muxes to MP4"),
            ContainerSupportInfo("MPEG-TS / M2TS", ".ts, .m2ts", if (hasFfmpeg) SupportStatus.SUPPORTED else SupportStatus.DEVICE_DEPENDENT, if (hasFfmpeg) "Supported via bundled FFmpegKit fallback" else "Platform extractor support varies by OEM firmware"),
            ContainerSupportInfo("AVI / FLV / VOB / MPEG", ".avi, .flv, .vob, .mpg", if (hasFfmpeg) SupportStatus.SUPPORTED else SupportStatus.REQUIRES_FFMPEG, if (hasFfmpeg) "Demux & decode via bundled FFmpegKit" else "Full demuxing requires custom NDK FFmpeg build"),
            ContainerSupportInfo("3GP", ".3gp", SupportStatus.SUPPORTED, "Native Android demuxing"),
            ContainerSupportInfo("RAW EAC3 / AC3 / DTS / TrueHD", ".eac3, .ec3, .ac3, .dts, .thd", if (hasFfmpeg) SupportStatus.SUPPORTED else SupportStatus.REQUIRES_FFMPEG, if (hasFfmpeg) "Direct offline probe & decode via bundled FFmpegKit" else "Requires FFmpeg build"),
            ContainerSupportInfo("WAV / FLAC / M4A / MP3 / OGG", ".wav, .flac, .m4a, .mp3, .ogg", SupportStatus.SUPPORTED, "Standalone reference & target audio containers"),
        )
    }

    fun prettyCodecName(mimeType: String): String = when (mimeType.trim().lowercase()) {
        "audio/mp4a-latm", "audio/aac", "audio/x-aac", "audio/aacp" -> "AAC"
        "audio/eac3", "audio/x-eac3", "audio/ec3", "audio/ec-3", "audio/ddp" -> "EAC3"
        "audio/eac3-joc" -> "EAC3-JOC (Atmos)"
        "audio/ac3", "audio/x-ac3", "audio/dolby-ac3" -> "AC3"
        "audio/mpeg", "audio/mp3", "audio/x-mp3" -> "MP3"
        "audio/flac", "audio/x-flac" -> "FLAC"
        "audio/opus", "audio/x-opus" -> "Opus"
        "audio/vorbis", "audio/x-vorbis" -> "Vorbis"
        "audio/raw", "audio/wav", "audio/x-wav", "audio/wave" -> "PCM / WAV"
        "audio/alac", "audio/x-alac" -> "ALAC"
        "audio/vnd.dts", "audio/dts", "audio/x-dts" -> "DTS"
        "audio/vnd.dts.hd", "audio/dts-hd" -> "DTS-HD"
        "audio/true-hd", "audio/truehd", "audio/x-truehd", "audio/mlp" -> "TrueHD"
        "audio/x-ms-wma", "audio/wma" -> "WMA"
        "video/avc" -> "H.264 / AVC"
        "video/hevc" -> "H.265 / HEVC"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/av01" -> "AV1"
        else -> mimeType.substringAfter('/').uppercase()
    }

    fun detectContainerLabel(displayName: String, mimeType: String): String {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mkv" -> "MKV"
            "mp4" -> "MP4"
            "m4v" -> "M4V"
            "mov" -> "MOV"
            "avi" -> "AVI"
            "webm" -> "WebM"
            "ts" -> "TS"
            "m2ts" -> "M2TS"
            "mpeg", "mpg" -> "MPEG"
            "vob" -> "VOB"
            "flv" -> "FLV"
            "3gp" -> "3GP"
            "eac3", "ec3", "ddp" -> "EAC3"
            "ac3" -> "AC3"
            "aac" -> "AAC"
            "m4a" -> "M4A"
            "mp3" -> "MP3"
            "flac" -> "FLAC"
            "dts" -> "DTS"
            "thd" -> "TrueHD"
            "opus" -> "Opus"
            "ogg", "oga" -> "OGG"
            "wav" -> "WAV"
            "alac" -> "ALAC"
            "wma" -> "WMA"
            else -> mimeType.substringAfter('/', "MEDIA").uppercase()
        }
    }
}
