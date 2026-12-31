package com.example.util

import com.example.data.AccountEntity
import com.example.data.MailisSettings
import com.example.data.SwipeAction
import com.example.data.TemplateEntity
import com.example.data.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class RestoredBackup(
    val accounts: List<AccountEntity>,
    val templates: List<TemplateEntity>,
    val settings: MailisSettings
)

/**
 * Passphrase-encrypted JSON settings backup/restore (PBKDF2WithHmacSHA256 + AES/GCM/NoPadding).
 * Never exports passwords, OAuth tokens, or cached email bodies.
 */
object SettingsBackupManager {
    private const val BACKUP_VERSION = 1
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val MIN_PASSPHRASE_LENGTH = 6

    fun exportEncrypted(
        accounts: List<AccountEntity>,
        templates: List<TemplateEntity>,
        settings: MailisSettings,
        passphrase: String
    ): Result<String> = runCatching {
        require(passphrase.length >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters."
        }
        val plaintext = serializePayload(accounts, templates, settings).toByteArray(Charsets.UTF_8)
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)

        JSONObject().apply {
            put("app", "mailis")
            put("version", BACKUP_VERSION)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", PBKDF2_ITERATIONS)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("data", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }.toString(2)
    }

    fun importEncrypted(envelopeJson: String, passphrase: String): Result<RestoredBackup> = runCatching {
        require(passphrase.isNotEmpty()) { "Passphrase is required." }
        val env = JSONObject(envelopeJson)
        require(env.optString("app") == "mailis") { "Not a Mailis backup file." }
        val iterations = env.optInt("iterations", PBKDF2_ITERATIONS).coerceIn(10_000, 500_000)
        val salt = Base64.decode(env.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(env.getString("iv"), Base64.NO_WRAP)
        val ciphertext = Base64.decode(env.getString("data"), Base64.NO_WRAP)

        val key = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        deserializePayload(plaintext)
    }

    internal fun serializePayload(
        accounts: List<AccountEntity>,
        templates: List<TemplateEntity>,
        settings: MailisSettings
    ): String {
        val accountsArr = JSONArray()
        accounts.forEach { acc ->
            accountsArr.put(
                JSONObject().apply {
                    put("providerName", acc.providerName)
                    put("email", acc.email)
                    put("imapHost", acc.imapHost)
                    put("imapPort", acc.imapPort)
                    put("smtpHost", acc.smtpHost)
                    put("smtpPort", acc.smtpPort)
                    put("displayName", acc.displayName)
                    put("signature", acc.signature)
                    put("signatureEnabled", acc.signatureEnabled)
                    put("vacationTemplate", acc.vacationTemplate)
                    put("authType", acc.authType)
                }
            )
        }
        val templatesArr = JSONArray()
        templates.forEach { tpl ->
            templatesArr.put(
                JSONObject().apply {
                    put("title", tpl.title)
                    put("content", tpl.content)
                }
            )
        }
        val settingsObj = JSONObject().apply {
            put("themeMode", settings.themeMode.name)
            put("isUnifiedInbox", settings.isUnifiedInbox)
            put("swipeLeftAction", settings.swipeLeftAction.name)
            put("swipeRightAction", settings.swipeRightAction.name)
            put("translatorEndpoint", settings.translatorEndpoint)
            put("backgroundSyncIntervalMinutes", settings.backgroundSyncIntervalMinutes)
            put("appLockEnabled", settings.appLockEnabled)
            put("screenshotProtectionEnabled", settings.screenshotProtectionEnabled)
            put("undoSendDelaySeconds", settings.undoSendDelaySeconds)
            put("conversationViewEnabled", settings.conversationViewEnabled)
            put("darkHtmlReaderEnabled", settings.darkHtmlReaderEnabled)
            put("trustedImageSenders", JSONArray(settings.trustedImageSenders.toList()))
        }
        return JSONObject().apply {
            put("accounts", accountsArr)
            put("templates", templatesArr)
            put("settings", settingsObj)
        }.toString()
    }

    private fun deserializePayload(json: String): RestoredBackup {
        val root = JSONObject(json)
        val accounts = mutableListOf<AccountEntity>()
        val accArr = root.optJSONArray("accounts") ?: JSONArray()
        for (i in 0 until accArr.length()) {
            val obj = accArr.getJSONObject(i)
            val email = obj.optString("email").trim()
            if (email.isBlank()) continue
            accounts.add(
                AccountEntity(
                    providerName = obj.optString("providerName", "IMAP"),
                    email = email,
                    imapHost = obj.optString("imapHost"),
                    imapPort = obj.optInt("imapPort", 993),
                    smtpHost = obj.optString("smtpHost"),
                    smtpPort = obj.optInt("smtpPort", 465),
                    displayName = obj.optString("displayName"),
                    signature = obj.optString("signature"),
                    signatureEnabled = obj.optBoolean("signatureEnabled", true),
                    vacationTemplate = obj.optString("vacationTemplate"),
                    isAuthenticated = false,
                    authType = obj.optString("authType", AccountEntity.AUTH_PASSWORD)
                )
            )
        }
        val templates = mutableListOf<TemplateEntity>()
        val tplArr = root.optJSONArray("templates") ?: JSONArray()
        for (i in 0 until tplArr.length()) {
            val obj = tplArr.getJSONObject(i)
            val title = obj.optString("title").trim()
            val content = obj.optString("content")
            if (title.isNotBlank()) {
                templates.add(TemplateEntity(title = title, content = content))
            }
        }
        val s = root.optJSONObject("settings") ?: JSONObject()
        val trustedArr = s.optJSONArray("trustedImageSenders") ?: JSONArray()
        val trustedSet = mutableSetOf<String>()
        for (i in 0 until trustedArr.length()) {
            val sender = trustedArr.optString(i).trim().lowercase()
            if (sender.isNotBlank()) trustedSet.add(sender)
        }
        val restoredSettings = MailisSettings(
            themeMode = runCatching { ThemeMode.valueOf(s.optString("themeMode")) }.getOrDefault(ThemeMode.SYSTEM),
            isUnifiedInbox = s.optBoolean("isUnifiedInbox", false),
            swipeLeftAction = runCatching { SwipeAction.valueOf(s.optString("swipeLeftAction")) }.getOrDefault(SwipeAction.DELETE),
            swipeRightAction = runCatching { SwipeAction.valueOf(s.optString("swipeRightAction")) }.getOrDefault(SwipeAction.ARCHIVE),
            translatorEndpoint = s.optString("translatorEndpoint"),
            backgroundSyncIntervalMinutes = s.optInt("backgroundSyncIntervalMinutes", 0),
            appLockEnabled = s.optBoolean("appLockEnabled", false),
            screenshotProtectionEnabled = s.optBoolean("screenshotProtectionEnabled", false),
            undoSendDelaySeconds = s.optInt("undoSendDelaySeconds", 5),
            conversationViewEnabled = s.optBoolean("conversationViewEnabled", false),
            darkHtmlReaderEnabled = s.optBoolean("darkHtmlReaderEnabled", true),
            trustedImageSenders = trustedSet
        )
        return RestoredBackup(accounts = accounts, templates = templates, settings = restoredSettings)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
