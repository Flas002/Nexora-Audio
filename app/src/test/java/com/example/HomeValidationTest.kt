package com.example

import com.example.core.ffmpeg.CodecCapabilityRegistry
import com.example.core.ffmpeg.FfmpegKitEngine
import com.example.core.model.AudioTrackInfo
import com.example.core.model.MediaFileInfo
import com.example.core.model.ReferenceMode
import com.example.ui.MainUiState
import com.example.ui.pickDefaultReferenceTrack
import com.example.ui.pickDefaultTargetTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeValidationTest {

    private fun mkvWithOpusAndDts(): Pair<MediaFileInfo, List<AudioTrackInfo>> {
        val dtsTrack = AudioTrackInfo(
            trackIndex = 1,
            codecName = "DTS",
            mimeType = "audio/vnd.dts",
            language = "eng",
            title = "Track 1 • DTS",
            channelCount = 6,
            sampleRateHz = 48000,
            bitrateBps = 1_509_000L,
            durationMs = 7_200_000L,
            isSupportedByDevice = false,
            decoderName = null,
        )
        val opusEng = AudioTrackInfo(
            trackIndex = 2,
            codecName = "Opus",
            mimeType = "audio/opus",
            language = "eng",
            title = "Track 2 • Opus",
            channelCount = 2,
            sampleRateHz = 48000,
            bitrateBps = 192_000L,
            durationMs = 7_200_000L,
            isSupportedByDevice = true,
            decoderName = "c2.android.opus.decoder",
        )
        val aacHin = AudioTrackInfo(
            trackIndex = 3,
            codecName = "AAC",
            mimeType = "audio/mp4a-latm",
            language = "hin",
            title = "Track 3 • AAC",
            channelCount = 2,
            sampleRateHz = 48000,
            bitrateBps = 128_000L,
            durationMs = 7_200_000L,
            isSupportedByDevice = true,
            decoderName = "c2.android.aac.decoder",
        )
        val tracks = listOf(dtsTrack, opusEng, aacHin)
        val media = MediaFileInfo(
            uriString = "content://ref/kingdom.mkv",
            displayName = "Kingdom.mkv",
            sizeBytes = 4_200_000_000L,
            durationMs = 7_200_000L,
            mimeType = "video/x-matroska",
            containerLabel = "MKV",
            videoCodecLabel = "H.265 / HEVC",
            audioTracks = tracks,
        )
        return media to tracks
    }

    private fun targetEac3(supported: Boolean): Pair<MediaFileInfo, AudioTrackInfo> {
        val track = AudioTrackInfo(
            trackIndex = 0,
            codecName = "EAC3",
            mimeType = "audio/eac3",
            language = "hin",
            title = "Track 1 • EAC3",
            channelCount = 6,
            sampleRateHz = 48000,
            bitrateBps = 640_000L,
            durationMs = 7_201_250L,
            isSupportedByDevice = supported,
            decoderName = if (supported) "c2.dolby.eac3.decoder" else null,
        )
        val media = MediaFileInfo(
            uriString = "content://tgt/kingdom_hindi.eac3",
            displayName = "Kingdom Hindi.eac3",
            sizeBytes = 576_000_000L,
            durationMs = 7_201_250L,
            mimeType = "audio/eac3",
            containerLabel = "EAC3",
            videoCodecLabel = null,
            audioTracks = listOf(track),
        )
        return media to track
    }

    @Test
    fun `default reference track prefers supported English track over unsupported DTS`() {
        val (_, tracks) = mkvWithOpusAndDts()
        val chosen = pickDefaultReferenceTrack(tracks)
        assertEquals(2, chosen?.trackIndex)
        assertEquals("Opus", chosen?.codecName)
    }

    @Test
    fun `analyze enabled when MKV Opus ENG and supported EAC3 target are selected`() {
        val (refMedia, tracks) = mkvWithOpusAndDts()
        val refTrack = pickDefaultReferenceTrack(tracks)
        val (tgtMedia, tgtTrack) = targetEac3(supported = true)

        val state = MainUiState(
            referenceMode = ReferenceMode.VIDEO,
            referenceMedia = refMedia,
            selectedReferenceTrack = refTrack,
            targetMedia = tgtMedia,
            selectedTargetTrack = pickDefaultTargetTrack(listOf(tgtTrack)),
        )

        assertTrue(state.canStartAnalysis)
        assertNull(state.analyzeDisabledReason)
        assertFalse(state.hasUnsupportedSelection)
    }

    @Test
    fun `analyze disabled with explicit EAC3 reason when device lacks EAC3 decoder`() {
        val (refMedia, tracks) = mkvWithOpusAndDts()
        val refTrack = pickDefaultReferenceTrack(tracks)
        val (tgtMedia, tgtTrack) = targetEac3(supported = false)

        val state = MainUiState(
            referenceMode = ReferenceMode.VIDEO,
            referenceMedia = refMedia,
            selectedReferenceTrack = refTrack,
            targetMedia = tgtMedia,
            selectedTargetTrack = tgtTrack,
        )

        assertFalse(state.canStartAnalysis)
        assertTrue(state.hasUnsupportedSelection)
        val reason = state.analyzeDisabledReason.orEmpty()
        assertTrue("Expected EAC3 in reason: $reason", reason.contains("EAC3"))
        assertTrue("Expected audio/eac3 in reason: $reason", reason.contains("audio/eac3"))
    }

    @Test
    fun `eac3 mime normalization and alias expansion cover raw files and variants`() {
        assertEquals("audio/eac3", CodecCapabilityRegistry.normalizeTrackMime("", "Kingdom Hindi.eac3"))
        assertEquals("audio/eac3", CodecCapabilityRegistry.normalizeTrackMime("application/octet-stream", "Kingdom Hindi.ec3"))
        assertEquals("audio/eac3", CodecCapabilityRegistry.normalizeTrackMime("audio/x-eac3", "Kingdom Hindi.eac3"))
        assertEquals("audio/eac3", CodecCapabilityRegistry.normalizeTrackMime("audio/ec-3", ""))
        assertEquals("audio/opus", CodecCapabilityRegistry.normalizeTrackMime("audio/x-opus", "ref.mkv"))

        val aliases = CodecCapabilityRegistry.mimeAliasesFor("audio/eac3")
        assertTrue(aliases.contains("audio/eac3"))
        assertTrue(aliases.contains("audio/eac3-joc"))
        assertTrue(aliases.contains("audio/x-eac3"))
        assertTrue(aliases.contains("audio/ec3"))
    }

    @Test
    fun `ffmpeg decoder output parser extracts real audio decoders and ignores video`() {
        val sampleOutput = """
            Decoders:
             V..... = Video
             A..... = Audio
             S..... = Subtitle
             ------
             VFS..D h264                 H.264 / AVC / MPEG-4 AVC / MPEG-4 part 10
             A....D ac3                  ATSC A/52A (AC-3)
             A....D eac3                 ATSC A/52B (AC-3, E-AC-3)
             A....D dca                  DCA (DTS Coherent Acoustics) (codec dts)
             A....D truehd               TrueHD
             AF...D opus                 Opus
             S..... subrip               SubRip subtitle
        """.trimIndent()

        val parsed = FfmpegKitEngine.parseDecoderNamesFromOutput(sampleOutput)
        assertTrue(parsed.contains("ac3"))
        assertTrue(parsed.contains("eac3"))
        assertTrue(parsed.contains("dca"))
        assertTrue(parsed.contains("truehd"))
        assertTrue(parsed.contains("opus"))
        assertFalse(parsed.contains("h264"))
        assertFalse(parsed.contains("subrip"))
    }

    @Test
    fun `ffmpeg mime and decoder mappings cover EAC3 AC3 DTS TrueHD and WMA`() {
        assertEquals(listOf("eac3"), FfmpegKitEngine.ffmpegDecoderCandidatesForMime("audio/eac3"))
        assertEquals(listOf("eac3"), FfmpegKitEngine.ffmpegDecoderCandidatesForMime("audio/eac3-joc"))
        assertEquals(listOf("ac3"), FfmpegKitEngine.ffmpegDecoderCandidatesForMime("audio/ac3"))
        assertEquals(listOf("dca"), FfmpegKitEngine.ffmpegDecoderCandidatesForMime("audio/vnd.dts"))
        assertEquals(listOf("truehd", "mlp"), FfmpegKitEngine.ffmpegDecoderCandidatesForMime("audio/true-hd"))
        assertEquals("audio/eac3", FfmpegKitEngine.mimeForFfmpegCodec("eac3"))
        assertEquals("audio/ac3", FfmpegKitEngine.mimeForFfmpegCodec("ac3"))
        assertEquals("audio/vnd.dts", FfmpegKitEngine.mimeForFfmpegCodec("dca"))
        assertEquals("audio/true-hd", FfmpegKitEngine.mimeForFfmpegCodec("truehd"))
        assertEquals("video/hevc", FfmpegKitEngine.mimeForFfmpegCodec("hevc"))
    }

    @Test
    fun `analyze enabled when EAC3 target is backed by bundled FFmpegKit fallback`() {
        val (refMedia, tracks) = mkvWithOpusAndDts()
        val refTrack = pickDefaultReferenceTrack(tracks)
        val (tgtMedia, tgtTrack) = targetEac3(supported = true)
        val ffmpegBackedTrack = tgtTrack.copy(decoderName = "FFmpegKit (eac3)", audioStreamOrdinal = 0)

        val state = MainUiState(
            referenceMode = ReferenceMode.VIDEO,
            referenceMedia = refMedia,
            selectedReferenceTrack = refTrack,
            targetMedia = tgtMedia.copy(audioTracks = listOf(ffmpegBackedTrack)),
            selectedTargetTrack = ffmpegBackedTrack,
        )

        assertTrue(state.canStartAnalysis)
        assertNull(state.analyzeDisabledReason)
        assertFalse(state.hasUnsupportedSelection)
    }
}
