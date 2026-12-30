package com.example.util

import android.util.Base64
import com.example.data.PgpKeyEntity
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passphrase-encrypted export/import of the Mailis PGP keyring (.asc armored backup)
 * using PBKDF2WithHmacSHA256 + AES-256-GCM.
 */
object PgpBackupCrypto {
    private const val HEADER = "-----BEGIN MAILIS PGP BACKUP-----"
    private const val FOOTER = "-----END MAILIS PGP BACKUP-----"
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val MAX_BACKUP_CHARS = 2 * 1024 * 1024
    private const val MAX_KEYS_COUNT = 500

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            val encoded = factory.generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun exportKeyring(keys: List<PgpKeyEntity>, passphrase: String): String {
        require(passphrase.length >= 6) { "Passwort muss mindestens 6 Zeichen lang sein." }

        val jsonArray = JSONArray()
        keys.forEach { key ->
            jsonArray.put(
                JSONObject().apply {
                    put("email", key.email)
                    put("keyName", key.keyName)
                    put("publicKey", key.publicKey)
                    put("privateKey", key.privateKey ?: JSONObject.NULL)
                    put("isPrivate", key.isPrivate)
                    put("createdAt", key.createdAt)
                    put("fingerprint", key.fingerprint ?: JSONObject.NULL)
                    put("source", key.source)
                }
            )
        }

        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val secretKey = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(jsonArray.toString().toByteArray(StandardCharsets.UTF_8))

        val envelope = JSONObject().apply {
            put("v", 1)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("data", Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
        }.toString()

        val wrapped = Base64.encodeToString(envelope.toByteArray(StandardCharsets.UTF_8), Base64.DEFAULT)
            .trim()
        return buildString {
            appendLine(HEADER)
            appendLine("Version: Mailis Backup v1.0 (AES-256-GCM / PBKDF2-SHA256)")
            appendLine()
            appendLine(wrapped)
            append(FOOTER)
        }
    }

    fun importKeyring(armoredText: String, passphrase: String): Result<List<PgpKeyEntity>> = runCatching {
        require(armoredText.length <= MAX_BACKUP_CHARS) { "Backup-Datei ist zu groß (max. 2 MB)." }
        val startIdx = armoredText.indexOf(HEADER)
        val endIdx = armoredText.indexOf(FOOTER)
        require(startIdx >= 0 && endIdx > startIdx) { "Ungültiges Mailis-Backup-Format." }

        val bodyLines = armoredText
            .substring(startIdx + HEADER.length, endIdx)
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("Version:") && !it.startsWith("Comment:") }
            .joinToString("")

        val envelopeStr = String(Base64.decode(bodyLines, Base64.DEFAULT), StandardCharsets.UTF_8)
        val envelope = JSONObject(envelopeStr)
        val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        require(salt.size == SALT_BYTES && iv.size == IV_BYTES) { "Beschädigte Backup-Parameter." }
        val cipherBytes = Base64.decode(envelope.getString("data"), Base64.NO_WRAP)

        val secretKey = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plainJson = String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)

        val array = JSONArray(plainJson)
        require(array.length() <= MAX_KEYS_COUNT) { "Backup enthält zu viele Schlüssel." }
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val priv = if (obj.isNull("privateKey")) null else obj.optString("privateKey").takeIf { it.isNotBlank() }
                val fp = if (obj.isNull("fingerprint")) null else obj.optString("fingerprint").takeIf { it.isNotBlank() }
                add(
                    PgpKeyEntity(
                        email = obj.getString("email"),
                        keyName = obj.getString("keyName"),
                        publicKey = obj.getString("publicKey"),
                        privateKey = priv,
                        isPrivate = obj.optBoolean("isPrivate", priv != null),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        fingerprint = fp,
                        source = obj.optString("source", "IMPORTED")
                    )
                )
            }
        }
    }
}
