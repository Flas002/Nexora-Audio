package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.AnalysisPreset
import com.example.core.model.ReferenceMode
import com.example.core.model.SyncAnalysisResult
import com.example.core.model.SyncConfidence
import com.example.core.model.SyncPatternType
import com.example.data.database.NexoraDatabase
import com.example.data.repository.SyncHistoryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Nexora Audio Sync`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Nexora Audio Sync", appName)
    }

    @Test
    fun `room database persists and deletes sync history`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = SyncHistoryRepository(db.syncHistoryDao())
            val sample = SyncAnalysisResult(
                referenceMode = ReferenceMode.VIDEO,
                referenceName = "movie_en.mkv",
                referenceUri = "content://ref/1",
                referenceTrackIndex = 1,
                referenceCodec = "AAC Stereo",
                referenceDurationMs = 7_200_000L,
                referenceSampleRate = 48000,
                referenceChannels = 2,
                targetName = "movie_hi.eac3",
                targetUri = "content://tgt/2",
                targetCodec = "EAC3 5.1",
                targetDurationMs = 7_201_250L,
                targetSampleRate = 48000,
                targetChannels = 6,
                recommendedDelayMs = 1250L,
                confidence = SyncConfidence.HIGH,
                patternType = SyncPatternType.CONSTANT_DELAY,
                driftMsPerMinute = 0.2,
                driftPpm = 3.3,
                hasSignificantDrift = false,
                matchQualityLabel = "Strong Consensus",
                explanation = "Test record",
                analysisEngineLabel = "Test",
                presetUsed = AnalysisPreset.BALANCED,
                elapsedMs = 4500L,
                segments = emptyList(),
                inlierCount = 5,
                usableCount = 5,
            )

            val id = repo.saveResult(sample)
            val savedList = repo.allResults.first()
            assertEquals(1, savedList.size)
            assertEquals(1250L, savedList.first().recommendedDelayMs)
            assertEquals("+1250 ms", savedList.first().formattedDelayMs)

            repo.updateFineTuneDelay(id, 1275L)
            assertEquals(1275L, repo.allResults.first().first().userFineTuneDelayMs)

            repo.deleteById(id)
            assertTrue(repo.allResults.first().isEmpty())
        } finally {
            db.close()
        }
    }
}
