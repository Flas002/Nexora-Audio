package com.example.data.repository

import com.example.core.model.AnalysisPreset
import com.example.core.model.ReferenceMode
import com.example.core.model.SegmentMatchResult
import com.example.core.model.SyncAnalysisResult
import com.example.core.model.SyncConfidence
import com.example.core.model.SyncPatternType
import com.example.data.database.SyncHistoryDao
import com.example.data.database.SyncHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

class SyncHistoryRepository(private val dao: SyncHistoryDao) {

    val allResults: Flow<List<SyncAnalysisResult>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun saveResult(result: SyncAnalysisResult): Long {
        return dao.insert(result.toEntity())
    }

    suspend fun updateFineTuneDelay(id: Long, delayMs: Long) {
        if (id > 0L) dao.updateFineTuneDelay(id, delayMs)
    }

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()

    private fun SyncAnalysisResult.toEntity(): SyncHistoryEntity = SyncHistoryEntity(
        id = id,
        timestampMs = timestampMs,
        referenceMode = referenceMode.name,
        referenceName = referenceName,
        referenceUri = referenceUri,
        referenceTrackIndex = referenceTrackIndex,
        referenceCodec = referenceCodec,
        referenceDurationMs = referenceDurationMs,
        referenceSampleRate = referenceSampleRate,
        referenceChannels = referenceChannels,
        targetName = targetName,
        targetUri = targetUri,
        targetCodec = targetCodec,
        targetDurationMs = targetDurationMs,
        targetSampleRate = targetSampleRate,
        targetChannels = targetChannels,
        recommendedDelayMs = recommendedDelayMs,
        userFineTuneDelayMs = userFineTuneDelayMs,
        confidence = confidence.name,
        patternType = patternType.name,
        driftMsPerMinute = driftMsPerMinute,
        driftPpm = driftPpm,
        hasSignificantDrift = hasSignificantDrift,
        matchQualityLabel = matchQualityLabel,
        explanation = explanation,
        analysisEngineLabel = analysisEngineLabel,
        presetUsed = presetUsed.name,
        elapsedMs = elapsedMs,
        inlierCount = inlierCount,
        usableCount = usableCount,
        segmentsJson = encodeSegments(segments),
    )

    private fun SyncHistoryEntity.toDomain(): SyncAnalysisResult = SyncAnalysisResult(
        id = id,
        timestampMs = timestampMs,
        referenceMode = runCatching { ReferenceMode.valueOf(referenceMode) }.getOrDefault(ReferenceMode.VIDEO),
        referenceName = referenceName,
        referenceUri = referenceUri,
        referenceTrackIndex = referenceTrackIndex,
        referenceCodec = referenceCodec,
        referenceDurationMs = referenceDurationMs,
        referenceSampleRate = referenceSampleRate,
        referenceChannels = referenceChannels,
        targetName = targetName,
        targetUri = targetUri,
        targetCodec = targetCodec,
        targetDurationMs = targetDurationMs,
        targetSampleRate = targetSampleRate,
        targetChannels = targetChannels,
        recommendedDelayMs = recommendedDelayMs,
        confidence = runCatching { SyncConfidence.valueOf(confidence) }.getOrDefault(SyncConfidence.MANUAL_VERIFICATION_REQUIRED),
        patternType = runCatching { SyncPatternType.valueOf(patternType) }.getOrDefault(SyncPatternType.LOW_CONFIDENCE),
        driftMsPerMinute = driftMsPerMinute,
        driftPpm = driftPpm,
        hasSignificantDrift = hasSignificantDrift,
        matchQualityLabel = matchQualityLabel,
        explanation = explanation,
        analysisEngineLabel = analysisEngineLabel,
        presetUsed = runCatching { AnalysisPreset.valueOf(presetUsed) }.getOrDefault(AnalysisPreset.BALANCED),
        elapsedMs = elapsedMs,
        segments = decodeSegments(segmentsJson),
        inlierCount = inlierCount,
        usableCount = usableCount,
        userFineTuneDelayMs = userFineTuneDelayMs,
    )

    private fun encodeSegments(segments: List<SegmentMatchResult>): String {
        val arr = JSONArray()
        for (s in segments) {
            val obj = JSONObject()
            obj.put("index", s.index)
            obj.put("label", s.positionLabel)
            obj.put("centerMs", s.centerTimeMs)
            obj.put("offsetMs", s.offsetMs)
            obj.put("rawOffset", s.rawOffsetSubMs)
            obj.put("ncc", s.normalizedCorrelation)
            obj.put("env", s.envelopeCorrelation)
            obj.put("fpVotes", s.fingerprintVotes)
            obj.put("psr", s.peakToSidelobeRatio)
            obj.put("quality", s.qualityScore)
            obj.put("method", s.methodUsed)
            obj.put("inlier", s.isInlier)
            obj.put("usable", s.isUsable)
            obj.put("note", s.note)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodeSegments(json: String): List<SegmentMatchResult> {
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                SegmentMatchResult(
                    index = obj.optInt("index", i),
                    positionLabel = obj.optString("label", "Segment ${i + 1}"),
                    centerTimeMs = obj.optLong("centerMs", 0L),
                    offsetMs = obj.optLong("offsetMs", 0L),
                    rawOffsetSubMs = obj.optDouble("rawOffset", 0.0),
                    normalizedCorrelation = obj.optDouble("ncc", 0.0),
                    envelopeCorrelation = obj.optDouble("env", 0.0),
                    fingerprintVotes = obj.optInt("fpVotes", 0),
                    peakToSidelobeRatio = obj.optDouble("psr", 0.0),
                    qualityScore = obj.optDouble("quality", 0.0),
                    methodUsed = obj.optString("method", "Unknown"),
                    isInlier = obj.optBoolean("inlier", false),
                    isUsable = obj.optBoolean("usable", false),
                    note = obj.optString("note", ""),
                )
            }
        }.getOrDefault(emptyList())
    }
}
