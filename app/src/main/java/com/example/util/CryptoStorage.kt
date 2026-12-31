package com.example.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.Security
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware/Keystore-backed AES-256-GCM encryption for sensitive local Room fields
 * and credentials. 100% open-source Android SDK APIs (F-Droid safe).
 */
object CryptoStorage {
    private const val TAG = "MailisCrypto"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "mailis_local_db_aes_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX = "ENC_V1:"
    private const val GCM_TAG_LENGTH = 128
    private const val EXPECTED_IV_BYTES = 12

    private fun tr(de: String, en: String): String =
        if (Locale.getDefault().language.startsWith("de")) de else en

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    fun isKeystoreAvailable(): Boolean =
        runCatching { Security.getProvider(KEYSTORE_PROVIDER) != null }.getOrDefault(false)

    /**
     * Encrypts [plainText] via Android Keystore AES-256-GCM.
     * Returns null if encryption fails (e.g. Keystore error or unavailable in JVM tests).
     */
    fun encryptOrNull(plainText: String): String? {
        if (plainText.isEmpty() || isEncrypted(plainText)) return plainText
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$PREFIX$ivB64:$dataB64"
        } catch (e: Exception) {
            if (isKeystoreAvailable()) {
                runCatching { Log.w(TAG, "Keystore encryption failed: ${e.javaClass.simpleName}") }
            }
            null
        }
    }

    /**
     * Encrypts [plainText] when AndroidKeyStore is available.
     * For credential storage, callers MUST check [isEncrypted] or use [encryptOrNull]
     * to refuse persisting plaintext.
     */
    fun encrypt(plainText: String): String {
        if (plainText.isEmpty() || isEncrypted(plainText)) return plainText
        return encryptOrNull(plainText) ?: plainText
    }

    fun decryptOrNull(stored: String): String? {
        if (!isEncrypted(stored)) return stored
        return try {
            val payload = stored.removePrefix(PREFIX)
            val parts = payload.split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            if (iv.size != EXPECTED_IV_BYTES) return null
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun decrypt(stored: String): String =
        decryptOrNull(stored) ?: tr(
            "[Verschlüsselter lokaler Inhalt konnte nicht entschlüsselt werden]",
            "[Encrypted local content could not be decrypted]"
        )
}
