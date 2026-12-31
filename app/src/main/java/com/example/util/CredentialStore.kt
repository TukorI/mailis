package com.example.util

import android.content.Context
import androidx.core.content.edit

/**
 * Stores IMAP/SMTP credentials locally encrypted with Android Keystore AES-256-GCM.
 * Refuses to persist plaintext if Keystore encryption fails.
 */
class CredentialStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun savePassword(accountId: Long, password: String): Boolean {
        if (accountId <= 0L || password.isEmpty()) return false
        val encrypted = CryptoStorage.encrypt(password)
        if (!CryptoStorage.isEncrypted(encrypted)) return false
        prefs.edit { putString(keyFor(accountId), encrypted) }
        return true
    }

    fun getPassword(accountId: Long): String? {
        if (accountId <= 0L) return null
        val stored = prefs.getString(keyFor(accountId), null) ?: return null
        if (!CryptoStorage.isEncrypted(stored)) return null
        return CryptoStorage.decryptOrNull(stored)?.takeIf { it.isNotEmpty() }
    }

    fun deletePassword(accountId: Long) {
        prefs.edit {
            remove(keyFor(accountId))
            remove(oauthKeyFor(accountId))
        }
    }

    fun saveOAuthTokens(accountId: Long, tokens: OAuthTokens): Boolean {
        if (accountId <= 0L || tokens.accessToken.isBlank()) return false
        val json = org.json.JSONObject()
            .put("access_token", tokens.accessToken)
            .put("refresh_token", tokens.refreshToken)
            .put("expires_at_ms", tokens.expiresAtMs)
            .toString()
        val encrypted = CryptoStorage.encrypt(json)
        if (!CryptoStorage.isEncrypted(encrypted)) return false
        prefs.edit { putString(oauthKeyFor(accountId), encrypted) }
        return true
    }

    fun getOAuthTokens(accountId: Long): OAuthTokens? {
        if (accountId <= 0L) return null
        val stored = prefs.getString(oauthKeyFor(accountId), null) ?: return null
        if (!CryptoStorage.isEncrypted(stored)) return null
        val decrypted = CryptoStorage.decryptOrNull(stored)?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            val obj = org.json.JSONObject(decrypted)
            val access = obj.optString("access_token")
            val refresh = obj.optString("refresh_token")
            val exp = obj.optLong("expires_at_ms", 0L)
            if (access.isBlank() && refresh.isBlank()) null
            else OAuthTokens(accessToken = access, refreshToken = refresh, expiresAtMs = exp)
        }.getOrNull()
    }

    private fun keyFor(accountId: Long): String = "acct_pw_$accountId"
    private fun oauthKeyFor(accountId: Long): String = "acct_oauth_$accountId"

    companion object {
        private const val PREFS_NAME = "mailis_credentials"
    }
}
