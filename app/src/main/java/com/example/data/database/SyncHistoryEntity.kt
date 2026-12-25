package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sync_history")
data class SyncHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val referenceMode: String,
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
    val userFineTuneDelayMs: Long,
    val confidence: String,
    val patternType: String,
    val driftMsPerMinute: Double,
    val driftPpm: Double,
    val hasSignificantDrift: Boolean,
    val matchQualityLabel: String,
    val explanation: String,
    val analysisEngineLabel: String,
    val presetUsed: String,
    val elapsedMs: Long,
    val inlierCount: Int,
    val usableCount: Int,
    val segmentsJson: String,
)
