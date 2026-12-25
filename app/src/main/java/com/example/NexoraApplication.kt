package com.example

import android.app.Application
import com.example.core.audio.AndroidMediaEngine
import com.example.core.service.SyncProcessingService
import com.example.core.sync.AudioSyncEngine
import com.example.data.database.NexoraDatabase
import com.example.data.repository.SyncHistoryRepository
import com.example.data.repository.UserPreferencesRepository

class AppContainer(application: Application) {
    val database: NexoraDatabase = NexoraDatabase.getInstance(application)
    val historyRepository: SyncHistoryRepository = SyncHistoryRepository(database.syncHistoryDao())
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(application)
    val mediaEngine: AndroidMediaEngine = AndroidMediaEngine(application)
    val syncEngine: AudioSyncEngine = AudioSyncEngine(mediaEngine)
}

class NexoraApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        SyncProcessingService.ensureChannel(this)
    }
}
