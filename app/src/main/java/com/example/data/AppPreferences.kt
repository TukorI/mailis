package com.example.data

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mailis_preferences")

enum class ThemeMode(@StringRes val labelRes: Int) {
    SYSTEM(R.string.settings_theme_system),
    LIGHT(R.string.settings_theme_light),
    DARK(R.string.settings_theme_dark)
}

enum class SwipeAction(@StringRes val labelRes: Int) {
    ARCHIVE(R.string.swipe_archive),
    DELETE(R.string.swipe_delete),
    TOGGLE_READ(R.string.swipe_toggle_read),
    STAR(R.string.swipe_star),
    NONE(R.string.swipe_none)
}

data class MailisSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val isUnifiedInbox: Boolean = false,
    val swipeLeftAction: SwipeAction = SwipeAction.DELETE,
    val swipeRightAction: SwipeAction = SwipeAction.ARCHIVE,
    val translatorEndpoint: String = ""
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LEGACY_DARK_MODE = booleanPreferencesKey("dark_mode")
        val UNIFIED_INBOX = booleanPreferencesKey("unified_inbox")
        val SWIPE_LEFT = stringPreferencesKey("swipe_left")
        val SWIPE_RIGHT = stringPreferencesKey("swipe_right")
        val TRANSLATOR_URL = stringPreferencesKey("translator_url")
    }

    val settings: Flow<MailisSettings> = context.dataStore.data.map { prefs ->
        val savedMode = prefs[Keys.THEME_MODE]
        val resolvedThemeMode = when {
            savedMode != null -> runCatching { ThemeMode.valueOf(savedMode) }.getOrDefault(ThemeMode.SYSTEM)
            prefs.contains(Keys.LEGACY_DARK_MODE) -> {
                if (prefs[Keys.LEGACY_DARK_MODE] == true) ThemeMode.DARK else ThemeMode.LIGHT
            }
            else -> ThemeMode.SYSTEM
        }
        MailisSettings(
            themeMode = resolvedThemeMode,
            isUnifiedInbox = prefs[Keys.UNIFIED_INBOX] ?: false,
            swipeLeftAction = runCatching {
                SwipeAction.valueOf(prefs[Keys.SWIPE_LEFT] ?: SwipeAction.DELETE.name)
            }.getOrDefault(SwipeAction.DELETE),
            swipeRightAction = runCatching {
                SwipeAction.valueOf(prefs[Keys.SWIPE_RIGHT] ?: SwipeAction.ARCHIVE.name)
            }.getOrDefault(SwipeAction.ARCHIVE),
            translatorEndpoint = prefs[Keys.TRANSLATOR_URL] ?: ""
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit {
            it[Keys.THEME_MODE] = mode.name
            it.remove(Keys.LEGACY_DARK_MODE)
        }
    }

    suspend fun setUnifiedInbox(enabled: Boolean) {
        context.dataStore.edit { it[Keys.UNIFIED_INBOX] = enabled }
    }

    suspend fun setSwipeLeftAction(action: SwipeAction) {
        context.dataStore.edit { it[Keys.SWIPE_LEFT] = action.name }
    }

    suspend fun setSwipeRightAction(action: SwipeAction) {
        context.dataStore.edit { it[Keys.SWIPE_RIGHT] = action.name }
    }

    suspend fun setTranslatorEndpoint(url: String) {
        context.dataStore.edit { it[Keys.TRANSLATOR_URL] = url.trim() }
    }
}
