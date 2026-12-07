package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "foliocast_prefs")

enum class ThemeMode {
    SYSTEM,
    PAPER_LIGHT,
    INK_DARK
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.PAPER_LIGHT,
    val readerFontSizeSp: Float = 17f,
    val readerLineHeightMultiplier: Float = 1.68f,
    val syncIntervalHours: Int = 6,
    val wifiOnlyAutoDownload: Boolean = true,
    val globalMaxEpisodesPerFeed: Int = 3,
    val targetTranslationLangCode: String = TranslateLanguage.CHINESE,
    val autoTranslateSubtitles: Boolean = true,
    val lastSyncTimeMs: Long = 0L
)

class UserPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val READER_FONT_SIZE = floatPreferencesKey("reader_font_size")
        val READER_LINE_HEIGHT = floatPreferencesKey("reader_line_height")
        val SYNC_INTERVAL_HOURS = intPreferencesKey("sync_interval_hours")
        val WIFI_ONLY_AUTO_DOWNLOAD = booleanPreferencesKey("wifi_only_auto_download")
        val GLOBAL_MAX_EPISODES = intPreferencesKey("global_max_episodes")
        val TARGET_LANG_CODE = stringPreferencesKey("target_lang_code")
        val AUTO_TRANSLATE_SUBTITLES = booleanPreferencesKey("auto_translate_subtitles")
        val LAST_SYNC_TIME = stringPreferencesKey("last_sync_time")
    }

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { name ->
                runCatching { ThemeMode.valueOf(name) }.getOrNull()
            } ?: ThemeMode.PAPER_LIGHT,
            readerFontSizeSp = prefs[Keys.READER_FONT_SIZE] ?: 17f,
            readerLineHeightMultiplier = prefs[Keys.READER_LINE_HEIGHT] ?: 1.68f,
            syncIntervalHours = prefs[Keys.SYNC_INTERVAL_HOURS] ?: 6,
            wifiOnlyAutoDownload = prefs[Keys.WIFI_ONLY_AUTO_DOWNLOAD] ?: true,
            globalMaxEpisodesPerFeed = prefs[Keys.GLOBAL_MAX_EPISODES] ?: 3,
            targetTranslationLangCode = prefs[Keys.TARGET_LANG_CODE] ?: TranslateLanguage.CHINESE,
            autoTranslateSubtitles = prefs[Keys.AUTO_TRANSLATE_SUBTITLES] ?: true,
            lastSyncTimeMs = prefs[Keys.LAST_SYNC_TIME]?.toLongOrNull() ?: 0L
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setReaderFontSize(sizeSp: Float) {
        context.dataStore.edit { it[Keys.READER_FONT_SIZE] = sizeSp.coerceIn(14f, 24f) }
    }

    suspend fun setReaderLineHeight(multiplier: Float) {
        context.dataStore.edit { it[Keys.READER_LINE_HEIGHT] = multiplier.coerceIn(1.35f, 2.1f) }
    }

    suspend fun setSyncIntervalHours(hours: Int) {
        context.dataStore.edit { it[Keys.SYNC_INTERVAL_HOURS] = hours.coerceIn(1, 24) }
    }

    suspend fun setWifiOnlyAutoDownload(wifiOnly: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_AUTO_DOWNLOAD] = wifiOnly }
    }

    suspend fun setGlobalMaxEpisodesPerFeed(count: Int) {
        context.dataStore.edit { it[Keys.GLOBAL_MAX_EPISODES] = count.coerceIn(1, 10) }
    }

    suspend fun setTargetTranslationLangCode(langCode: String) {
        context.dataStore.edit { it[Keys.TARGET_LANG_CODE] = langCode }
    }

    suspend fun setAutoTranslateSubtitles(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_TRANSLATE_SUBTITLES] = enabled }
    }

    suspend fun setLastSyncTime(timeMs: Long) {
        context.dataStore.edit { it[Keys.LAST_SYNC_TIME] = timeMs.toString() }
    }
}
