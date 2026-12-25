package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.AnalysisPreset
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nexoraDataStore: DataStore<Preferences> by preferencesDataStore(name = "nexora_prefs")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val analysisPreset: AnalysisPreset = AnalysisPreset.BALANCED,
    val maxSearchWindowSec: Int = 30,
    val defaultDubLanguage: String = "hin",
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ANALYSIS_PRESET = stringPreferencesKey("analysis_preset")
        val MAX_SEARCH_SEC = intPreferencesKey("max_search_sec")
        val DEFAULT_DUB_LANG = stringPreferencesKey("default_dub_lang")
    }

    val preferencesFlow: Flow<UserPreferences> = context.nexoraDataStore.data.map { prefs ->
        UserPreferences(
            themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name) }
                .getOrDefault(ThemeMode.DARK),
            analysisPreset = runCatching {
                AnalysisPreset.valueOf(prefs[Keys.ANALYSIS_PRESET] ?: AnalysisPreset.BALANCED.name)
            }.getOrDefault(AnalysisPreset.BALANCED),
            maxSearchWindowSec = (prefs[Keys.MAX_SEARCH_SEC] ?: 30).coerceIn(5, 90),
            defaultDubLanguage = prefs[Keys.DEFAULT_DUB_LANG] ?: "hin",
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.nexoraDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAnalysisPreset(preset: AnalysisPreset) {
        context.nexoraDataStore.edit {
            it[Keys.ANALYSIS_PRESET] = preset.name
            it[Keys.MAX_SEARCH_SEC] = preset.maxSearchWindowSec
        }
    }

    suspend fun setMaxSearchWindowSec(seconds: Int) {
        context.nexoraDataStore.edit { it[Keys.MAX_SEARCH_SEC] = seconds.coerceIn(5, 90) }
    }

    suspend fun setDefaultDubLanguage(code: String) {
        context.nexoraDataStore.edit { it[Keys.DEFAULT_DUB_LANG] = code.lowercase().take(3) }
    }
}
