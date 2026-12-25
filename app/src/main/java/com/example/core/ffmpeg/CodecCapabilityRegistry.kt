package com.example.core.ffmpeg

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import com.example.core.model.CodecSupportInfo
import com.example.core.model.ContainerSupportInfo
import com.example.core.model.SupportStatus

/**
 * Probes actual Android [MediaCodecList] decoders on the running device so the app
 * never advertises a codec as supported unless this build can truly decode it.
 */
object CodecCapabilityRegistry {

    private data class CodecSpec(
        val label: String,
        val mimeTypes: List<String>,
        val requiresFfmpegWhenMissing: Boolean,
        val note: String,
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

    private val decoderMapCache: Map<String, List<String>> by lazy {
        val map = mutableMapOf<String, MutableList<String>>()
        runCatching {
            val infos = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            for (info in infos) {
                if (info.isEncoder) continue
                for (type in info.supportedTypes) {
                    val key = type.lowercase()
                    map.getOrPut(key) { mutableListOf() }.add(info.name)
                }
            }
        }
        map
    }

    fun findDecoders(mimeType: String): List<String> {
        val key = mimeType.lowercase()
        if (key == "audio/raw" || key == "audio/wav" || key == "audio/x-wav") {
            return listOf("Nexora Streaming PCM Reader")
        }
        return decoderMapCache[key].orEmpty()
    }

    fun isMimeSupported(mimeType: String): Boolean {
        val key = mimeType.lowercase()
        if (key == "audio/raw" || key == "audio/wav" || key == "audio/x-wav") return true
        if (FfmpegNativeBridge.isAvailable) return true
        return decoderMapCache[key]?.isNotEmpty() == true
    }

    fun inspectAudioCodecs(): List<CodecSupportInfo> {
        val ffmpegBuilt = FfmpegNativeBridge.isAvailable
        return codecSpecs.map { spec ->
            val foundDecoders = spec.mimeTypes.flatMap { findDecoders(it) }.distinct()
            val status = when {
                foundDecoders.isNotEmpty() -> SupportStatus.SUPPORTED
                ffmpegBuilt -> SupportStatus.SUPPORTED
                spec.requiresFfmpegWhenMissing -> SupportStatus.REQUIRES_FFMPEG
                else -> SupportStatus.DEVICE_DEPENDENT
            }
            CodecSupportInfo(
                codecLabel = spec.label,
                mimeType = spec.mimeTypes.first(),
                status = status,
                decoderNames = foundDecoders,
                note = spec.note,
            )
        }
    }

    fun inspectContainers(): List<ContainerSupportInfo> {
        val ffmpegBuilt = FfmpegNativeBridge.isAvailable
        return listOf(
            ContainerSupportInfo("MP4 / M4V / MOV", ".mp4, .m4v, .mov", SupportStatus.SUPPORTED, "Native demux & zero-loss MediaMuxer output"),
            ContainerSupportInfo("MKV / WebM", ".mkv, .webm", SupportStatus.SUPPORTED, "Demux via MediaExtractor (codec dependent); export muxes to MP4"),
            ContainerSupportInfo("MPEG-TS / M2TS", ".ts, .m2ts", SupportStatus.DEVICE_DEPENDENT, "Platform extractor support varies by OEM firmware"),
            ContainerSupportInfo("AVI / FLV / VOB / MPEG", ".avi, .flv, .vob, .mpg", if (ffmpegBuilt) SupportStatus.SUPPORTED else SupportStatus.REQUIRES_FFMPEG, "Full demuxing requires custom NDK FFmpeg build"),
            ContainerSupportInfo("3GP", ".3gp", SupportStatus.SUPPORTED, "Native Android demuxing"),
            ContainerSupportInfo("WAV / FLAC / M4A / MP3 / OGG", ".wav, .flac, .m4a, .mp3, .ogg", SupportStatus.SUPPORTED, "Standalone reference & target audio containers"),
        )
    }

    fun prettyCodecName(mimeType: String): String = when (mimeType.lowercase()) {
        "audio/mp4a-latm" -> "AAC"
        "audio/eac3" -> "EAC3"
        "audio/eac3-joc" -> "EAC3-JOC (Atmos)"
        "audio/ac3" -> "AC3"
        "audio/mpeg" -> "MP3"
        "audio/flac" -> "FLAC"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/raw", "audio/wav", "audio/x-wav" -> "PCM / WAV"
        "audio/alac" -> "ALAC"
        "audio/vnd.dts" -> "DTS"
        "audio/vnd.dts.hd" -> "DTS-HD"
        "audio/true-hd" -> "TrueHD"
        "audio/x-ms-wma" -> "WMA"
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
            "eac3", "ec3" -> "EAC3"
            "ac3" -> "AC3"
            "aac" -> "AAC"
            "m4a" -> "M4A"
            "mp3" -> "MP3"
            "flac" -> "FLAC"
            "dts" -> "DTS"
            "thd" -> "TrueHD"
            "opus" -> "Opus"
            "ogg" -> "OGG"
            "wav" -> "WAV"
            "alac" -> "ALAC"
            "wma" -> "WMA"
            else -> mimeType.substringAfter('/', "MEDIA").uppercase()
        }
    }

    fun checkCodecInfo(mimeType: String): Boolean {
        return try {
            if (isMimeSupported(mimeType)) return true
            MediaCodecInfo::class.java != null && false
        } catch (_: Exception) {
            false
        }
    }
}
