package com.example.core.model

import androidx.compose.runtime.Immutable

enum class ReferenceMode(val title: String, val shortLabel: String) {
    VIDEO("Reference Video", "Video"),
    AUDIO("Reference Audio", "Audio"),
}

enum class AnalysisPreset(
    val title: String,
    val description: String,
    val segmentCount: Int,
    val segmentDurationSec: Int,
    val maxSearchWindowSec: Int,
) {
    FAST(
        title = "Fast Scan",
        description = "3 segments × 20s • ±15s search window",
        segmentCount = 3,
        segmentDurationSec = 20,
        maxSearchWindowSec = 15,
    ),
    BALANCED(
        title = "Balanced",
        description = "5 segments × 25s • ±30s search window",
        segmentCount = 5,
        segmentDurationSec = 25,
        maxSearchWindowSec = 30,
    ),
    DEEP(
        title = "Deep Drift",
        description = "7 segments × 30s • ±60s search window",
        segmentCount = 7,
        segmentDurationSec = 30,
        maxSearchWindowSec = 60,
    ),
}

enum class SyncConfidence(val displayLabel: String) {
    HIGH("HIGH"),
    MEDIUM("MEDIUM"),
    LOW("LOW"),
    MANUAL_VERIFICATION_REQUIRED("MANUAL VERIFICATION REQUIRED"),
}

enum class SyncPatternType(val displayLabel: String, val explanation: String) {
    CONSTANT_DELAY(
        "Constant Delay",
        "All matching segments agree on a single steady offset across the timeline.",
    ),
    PROGRESSIVE_DRIFT(
        "Progressive Audio Drift",
        "Offset changes linearly from start to end (common with 23.976 / 24 / 25 fps mismatch).",
    ),
    VARIABLE_SYNC(
        "Variable Synchronization",
        "Segments lock cleanly but show non-linear offset shifts between parts.",
    ),
    EDITED_OR_MISSING_SCENES(
        "Edited / Missing Scenes",
        "One or more segments diverged sharply, indicating a cut or alternate edit.",
    ),
    INSUFFICIENT_MATERIAL(
        "Insufficient Matching Material",
        "Tracks are too short, mostly silent, or lack enough shared audio landmarks.",
    ),
    LOW_CONFIDENCE(
        "Low-Confidence Match",
        "Correlation peaks did not rise clearly above the noise floor. Verify manually.",
    ),
}

enum class AnalysisStage(val displayLabel: String) {
    IDLE("Ready"),
    VALIDATING("Validating media & storage"),
    INSPECTING("Reading stream headers"),
    DECODING_SEGMENTS("Decoding audio segments to temp PCM"),
    RESAMPLING("Downmixing & resampling to 8 kHz mono"),
    CROSS_CORRELATING("Running FFT cross-correlation & GCC-PHAT"),
    FINGERPRINTING("Matching spectral constellation fingerprints"),
    ESTIMATING_OFFSET("Rejecting outliers & checking progressive drift"),
    SAVING("Saving result to offline history"),
    COMPLETED("Analysis complete"),
    CANCELLED("Cancelled by user"),
    ERROR("Processing error"),
}

@Immutable
data class AudioTrackInfo(
    val trackIndex: Int,
    val codecName: String,
    val mimeType: String,
    val language: String,
    val title: String,
    val channelCount: Int,
    val sampleRateHz: Int,
    val bitrateBps: Long,
    val durationMs: Long,
    val isSupportedByDevice: Boolean,
    val decoderName: String? = null,
    val audioStreamOrdinal: Int = 0,
) {
    val channelLayoutLabel: String
        get() = when (channelCount) {
            1 -> "Mono"
            2 -> "Stereo (2.0)"
            3 -> "2.1"
            6 -> "5.1 Surround"
            8 -> "7.1 Surround"
            else -> "${channelCount}ch"
        }

    val displayLanguage: String
        get() = language.ifBlank { "und" }.uppercase()
}

@Immutable
data class MediaFileInfo(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val mimeType: String,
    val containerLabel: String,
    val videoCodecLabel: String? = null,
    val audioTracks: List<AudioTrackInfo> = emptyList(),
)

@Immutable
data class SegmentMatchResult(
    val index: Int,
    val positionLabel: String,
    val centerTimeMs: Long,
    val offsetMs: Long,
    val rawOffsetSubMs: Double,
    val normalizedCorrelation: Double,
    val envelopeCorrelation: Double,
    val fingerprintVotes: Int,
    val peakToSidelobeRatio: Double,
    val qualityScore: Double,
    val methodUsed: String,
    val isInlier: Boolean,
    val isUsable: Boolean,
    val refWaveformPreview: FloatArray = FloatArray(0),
    val targetWaveformPreview: FloatArray = FloatArray(0),
    val note: String = "",
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SegmentMatchResult) return false
        return index == other.index &&
            positionLabel == other.positionLabel &&
            centerTimeMs == other.centerTimeMs &&
            offsetMs == other.offsetMs &&
            rawOffsetSubMs == other.rawOffsetSubMs &&
            normalizedCorrelation == other.normalizedCorrelation &&
            envelopeCorrelation == other.envelopeCorrelation &&
            fingerprintVotes == other.fingerprintVotes &&
            peakToSidelobeRatio == other.peakToSidelobeRatio &&
            qualityScore == other.qualityScore &&
            methodUsed == other.methodUsed &&
            isInlier == other.isInlier &&
            isUsable == other.isUsable &&
            note == other.note
    }

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + positionLabel.hashCode()
        result = 31 * result + offsetMs.hashCode()
        result = 31 * result + qualityScore.hashCode()
        return result
    }
}

@Immutable
data class SyncAnalysisResult(
    val id: Long = 0,
    val timestampMs: Long = System.currentTimeMillis(),
    val referenceMode: ReferenceMode,
    val referenceName: String,
    val referenceUri: String,
    val referenceTrackIndex: Int,
    val referenceCodec: String,
    val referenceDurationMs: Long,
    val referenceSampleRate: Int,
    val referenceChannels: Int,
    val targetName: String,
    val targetUri: String,
    val targetCodec: String,
    val targetDurationMs: Long,
    val targetSampleRate: Int,
    val targetChannels: Int,
    val recommendedDelayMs: Long,
    val confidence: SyncConfidence,
    val patternType: SyncPatternType,
    val driftMsPerMinute: Double,
    val driftPpm: Double,
    val hasSignificantDrift: Boolean,
    val matchQualityLabel: String,
    val explanation: String,
    val analysisEngineLabel: String,
    val presetUsed: AnalysisPreset,
    val elapsedMs: Long,
    val segments: List<SegmentMatchResult>,
    val inlierCount: Int,
    val usableCount: Int,
    val userFineTuneDelayMs: Long = recommendedDelayMs,
) {
    val recommendedDelaySeconds: Double
        get() = recommendedDelayMs / 1000.0

    val formattedDelayMs: String
        get() = formatSignedMs(recommendedDelayMs)

    val formattedDelaySeconds: String
        get() = formatSignedSeconds(recommendedDelayMs)

    val directionLabel: String
        get() = when {
            recommendedDelayMs > 0L -> "Delay target audio"
            recommendedDelayMs < 0L -> "Advance target audio"
            else -> "Already aligned"
        }

    companion object {
        fun formatSignedMs(ms: Long): String = when {
            ms > 0L -> "+$ms ms"
            ms < 0L -> "$ms ms"
            else -> "0 ms"
        }

        fun formatSignedSeconds(ms: Long): String {
            val sec = ms / 1000.0
            return when {
                ms > 0L -> String.format(java.util.Locale.US, "+%.3f s", sec)
                ms < 0L -> String.format(java.util.Locale.US, "%.3f s", sec)
                else -> "0.000 s"
            }
        }
    }
}

@Immutable
data class AnalysisProgress(
    val stage: AnalysisStage = AnalysisStage.IDLE,
    val fraction: Float = 0f,
    val detailMessage: String = "",
    val completedSegments: Int = 0,
    val totalSegments: Int = 0,
    val elapsedMs: Long = 0L,
    val liveSegmentResults: List<SegmentMatchResult> = emptyList(),
)

enum class ExportMode(val title: String, val subtitle: String) {
    CORRECTED_AUDIO(
        title = "Export Corrected Audio",
        subtitle = "Apply exact millisecond delay to the target audio track",
    ),
    MUX_INTO_VIDEO(
        title = "Mux into Video (MP4)",
        subtitle = "Stream-copy video & original audio, add synced dubbed track",
    ),
}

enum class AudioExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val note: String,
) {
    WAV_PCM16(
        label = "WAV PCM 16-bit (Lossless)",
        extension = "wav",
        mimeType = "audio/wav",
        note = "Sample-accurate delay, zero re-encoding loss, universal compatibility",
    ),
    M4A_AAC(
        label = "M4A / AAC-LC",
        extension = "m4a",
        mimeType = "audio/mp4",
        note = "Compact high-bitrate AAC encoded locally via Android MediaCodec",
    ),
}

@Immutable
data class ExportProgress(
    val isRunning: Boolean = false,
    val fraction: Float = 0f,
    val stageMessage: String = "",
    val isComplete: Boolean = false,
    val outputUriString: String? = null,
    val outputFileName: String? = null,
    val outputSizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val warningMessage: String? = null,
)

enum class SupportStatus(val label: String) {
    SUPPORTED("Supported"),
    DEVICE_DEPENDENT("Device-dependent"),
    REQUIRES_FFMPEG("Requires FFmpeg build"),
    UNSUPPORTED("Unsupported"),
}

@Immutable
data class CodecSupportInfo(
    val codecLabel: String,
    val mimeType: String,
    val status: SupportStatus,
    val decoderNames: List<String>,
    val note: String,
)

@Immutable
data class ContainerSupportInfo(
    val containerLabel: String,
    val extensions: String,
    val status: SupportStatus,
    val note: String,
)

enum class PreviewMixMode(val label: String) {
    ORIGINAL_REF("Reference"),
    TARGET_DUB("Target"),
    BOTH_MIX("Both Mixed"),
}
