package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mailis_preferences")

enum class SwipeAction(val label: String) {
    ARCHIVE("Archivieren"),
    DELETE("Löschen"),
    TOGGLE_READ("Gelesen / Ungelesen"),
    STAR("Favorit"),
    NONE("Keine Aktion")
}

data class MailisSettings(
    val isDarkMode: Boolean = false,
    val isUnifiedInbox: Boolean = false,
    val isBiometricLocked: Boolean = false,
    val isDbEncryptionEnabled: Boolean = true,
    val isImapIdleEnabled: Boolean = false,
    val swipeLeftAction: SwipeAction = SwipeAction.DELETE,
    val swipeRightAction: SwipeAction = SwipeAction.ARCHIVE,
    val translatorEndpoint: String = ""
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val UNIFIED_INBOX = booleanPreferencesKey("unified_inbox")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val DB_ENCRYPTION = booleanPreferencesKey("db_encryption")
        val IMAP_IDLE = booleanPreferencesKey("imap_idle")
        val SWIPE_LEFT = stringPreferencesKey("swipe_left")
        val SWIPE_RIGHT = stringPreferencesKey("swipe_right")
        val TRANSLATOR_URL = stringPreferencesKey("translator_url")
    }

    val settings: Flow<MailisSettings> = context.dataStore.data.map { prefs ->
        MailisSettings(
            isDarkMode = prefs[Keys.DARK_MODE] ?: false,
            isUnifiedInbox = prefs[Keys.UNIFIED_INBOX] ?: false,
            isBiometricLocked = prefs[Keys.BIOMETRIC_LOCK] ?: false,
            isDbEncryptionEnabled = prefs[Keys.DB_ENCRYPTION] ?: true,
            isImapIdleEnabled = prefs[Keys.IMAP_IDLE] ?: false,
            swipeLeftAction = runCatching {
                SwipeAction.valueOf(prefs[Keys.SWIPE_LEFT] ?: SwipeAction.DELETE.name)
            }.getOrDefault(SwipeAction.DELETE),
            swipeRightAction = runCatching {
                SwipeAction.valueOf(prefs[Keys.SWIPE_RIGHT] ?: SwipeAction.ARCHIVE.name)
            }.getOrDefault(SwipeAction.ARCHIVE),
            translatorEndpoint = prefs[Keys.TRANSLATOR_URL] ?: ""
        )
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setUnifiedInbox(enabled: Boolean) {
        context.dataStore.edit { it[Keys.UNIFIED_INBOX] = enabled }
    }

    suspend fun setBiometricLock(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setDbEncryption(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DB_ENCRYPTION] = enabled }
    }

    suspend fun setImapIdle(enabled: Boolean) {
        context.dataStore.edit { it[Keys.IMAP_IDLE] = enabled }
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
