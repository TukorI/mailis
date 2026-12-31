package com.example.data

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.util.ImapProtocolHelpers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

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
    val translatorEndpoint: String = "",
    val activeAccountId: Long = -1L,
    val backgroundSyncIntervalMinutes: Int = 0,
    val appLockEnabled: Boolean = false,
    val screenshotProtectionEnabled: Boolean = false,
    val undoSendDelaySeconds: Int = 5,
    val conversationViewEnabled: Boolean = false,
    val darkHtmlReaderEnabled: Boolean = true,
    val trustedImageSenders: Set<String> = emptySet()
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LEGACY_DARK_MODE = booleanPreferencesKey("dark_mode")
        val UNIFIED_INBOX = booleanPreferencesKey("unified_inbox")
        val SWIPE_LEFT = stringPreferencesKey("swipe_left")
        val SWIPE_RIGHT = stringPreferencesKey("swipe_right")
        val TRANSLATOR_URL = stringPreferencesKey("translator_url")
        val ACTIVE_ACCOUNT_ID = longPreferencesKey("active_account_id")
        val BG_SYNC_MINUTES = intPreferencesKey("bg_sync_minutes")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val SCREENSHOT_PROTECTION = booleanPreferencesKey("screenshot_protection")
        val UNDO_SEND_SECONDS = intPreferencesKey("undo_send_seconds")
        val CONVERSATION_VIEW = booleanPreferencesKey("conversation_view")
        val DARK_HTML_READER = booleanPreferencesKey("dark_html_reader")
        val TRUSTED_IMAGE_SENDERS = stringSetPreferencesKey("trusted_image_senders")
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
            translatorEndpoint = prefs[Keys.TRANSLATOR_URL] ?: "",
            activeAccountId = prefs[Keys.ACTIVE_ACCOUNT_ID] ?: -1L,
            backgroundSyncIntervalMinutes = prefs[Keys.BG_SYNC_MINUTES] ?: 0,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            screenshotProtectionEnabled = prefs[Keys.SCREENSHOT_PROTECTION] ?: false,
            undoSendDelaySeconds = prefs[Keys.UNDO_SEND_SECONDS] ?: 5,
            conversationViewEnabled = prefs[Keys.CONVERSATION_VIEW] ?: false,
            darkHtmlReaderEnabled = prefs[Keys.DARK_HTML_READER] ?: true,
            trustedImageSenders = prefs[Keys.TRUSTED_IMAGE_SENDERS] ?: emptySet()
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

    suspend fun setActiveAccountId(accountId: Long) {
        context.dataStore.edit { it[Keys.ACTIVE_ACCOUNT_ID] = accountId }
    }

    suspend fun setBackgroundSyncIntervalMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.BG_SYNC_MINUTES] = minutes.coerceIn(0, 1440) }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setScreenshotProtectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SCREENSHOT_PROTECTION] = enabled }
    }

    suspend fun setUndoSendDelaySeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.UNDO_SEND_SECONDS] = seconds.coerceIn(0, 15) }
    }

    suspend fun setConversationViewEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONVERSATION_VIEW] = enabled }
    }

    suspend fun setDarkHtmlReaderEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_HTML_READER] = enabled }
    }

    suspend fun addTrustedImageSender(email: String) {
        val clean = email.trim().lowercase(Locale.ROOT)
        if (clean.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.TRUSTED_IMAGE_SENDERS] ?: emptySet()
            prefs[Keys.TRUSTED_IMAGE_SENDERS] = current + clean
        }
    }

    suspend fun clearTrustedImageSenders() {
        context.dataStore.edit { it[Keys.TRUSTED_IMAGE_SENDERS] = emptySet() }
    }

    fun customFoldersFlow(accountId: Long): Flow<List<String>> {
        val key = stringSetPreferencesKey("custom_folders_$accountId")
        return context.dataStore.data.map { prefs ->
            (prefs[key] ?: emptySet()).sortedBy { ImapProtocolHelpers.decodeModifiedUtf7(it).lowercase(Locale.ROOT) }
        }
    }

    suspend fun setCustomFolders(accountId: Long, folders: Collection<String>) {
        val key = stringSetPreferencesKey("custom_folders_$accountId")
        context.dataStore.edit { it[key] = folders.filter { f -> f.isNotBlank() }.toSet() }
    }

    suspend fun addCustomFolder(accountId: Long, folder: String) {
        val clean = folder.trim()
        if (clean.isBlank()) return
        val key = stringSetPreferencesKey("custom_folders_$accountId")
        context.dataStore.edit { prefs ->
            prefs[key] = (prefs[key] ?: emptySet()) + clean
        }
    }

    suspend fun applyBackupSettings(s: MailisSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = s.themeMode.name
            prefs[Keys.UNIFIED_INBOX] = s.isUnifiedInbox
            prefs[Keys.SWIPE_LEFT] = s.swipeLeftAction.name
            prefs[Keys.SWIPE_RIGHT] = s.swipeRightAction.name
            prefs[Keys.TRANSLATOR_URL] = s.translatorEndpoint.trim()
            prefs[Keys.BG_SYNC_MINUTES] = s.backgroundSyncIntervalMinutes.coerceIn(0, 1440)
            prefs[Keys.APP_LOCK_ENABLED] = s.appLockEnabled
            prefs[Keys.SCREENSHOT_PROTECTION] = s.screenshotProtectionEnabled
            prefs[Keys.UNDO_SEND_SECONDS] = s.undoSendDelaySeconds.coerceIn(0, 15)
            prefs[Keys.CONVERSATION_VIEW] = s.conversationViewEnabled
            prefs[Keys.DARK_HTML_READER] = s.darkHtmlReaderEnabled
            prefs[Keys.TRUSTED_IMAGE_SENDERS] = s.trustedImageSenders
        }
    }
}
