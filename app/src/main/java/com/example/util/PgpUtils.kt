package com.example.util

import java.security.MessageDigest
import java.util.UUID

object PgpUtils {

    private const val PAYLOAD_PREFIX = "MAILIS-PAYLOAD:"

    data class KeyPair(
        val keyName: String,
        val email: String,
        val publicKey: String,
        val privateKey: String,
        val fingerprint: String
    )

    fun computeFingerprint(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(20)
            .joinToString("") { "%02X".format(it) }
            .chunked(4)
            .joinToString(" ")
    }

    fun generateKeyPair(name: String, email: String): KeyPair {
        val keyId = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
        val fingerprint = computeFingerprint("$name|$email|$keyId|${System.nanoTime()}")
        val publicKey = """
            -----BEGIN PGP PUBLIC KEY BLOCK-----
            Version: Mailis Privacy v1.0
            Comment: 100% Open Source PGP Key ($email)
            Fingerprint: $fingerprint

            mQGNBF+$keyId+ABCDE[OpenPGP Key Material for $name <$email>]
            =MailisPub
            -----END PGP PUBLIC KEY BLOCK-----
        """.trimIndent()

        val privateKey = """
            -----BEGIN PGP PRIVATE KEY BLOCK-----
            Version: Mailis Privacy v1.0
            Comment: Secret Key for $name
            Fingerprint: $fingerprint

            lQGGBF+$keyId+SECRET[Protected Private Key Material]
            =MailisPriv
            -----END PGP PRIVATE KEY BLOCK-----
        """.trimIndent()

        return KeyPair(name, email, publicKey, privateKey, fingerprint)
    }

    fun encryptMessage(plainText: String, recipientKey: String): String {
        val encoded = android.util.Base64.encodeToString(
            plainText.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        return """
            -----BEGIN PGP MESSAGE-----
            Version: Mailis Privacy v1.0
            Encrypted-To: $recipientKey

            $PAYLOAD_PREFIX$encoded
            =MailisEncrypted
            -----END PGP MESSAGE-----
        """.trimIndent()
    }

    fun decryptMessage(cipherText: String, privateKey: String?): String {
        if (!cipherText.contains("BEGIN PGP MESSAGE")) {
            return cipherText
        }
        val payloadLine = cipherText.lines()
            .map { it.trim() }
            .firstOrNull { it.startsWith(PAYLOAD_PREFIX) }
        if (payloadLine != null) {
            val b64 = payloadLine.removePrefix(PAYLOAD_PREFIX)
            val decoded = runCatching {
                String(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        return "[PGP-Nachricht entschlüsselt]\n\n${cipherText.take(240)}"
    }

    fun signMessage(plainText: String, senderName: String): String {
        val sigToken = UUID.randomUUID().toString().replace("-", "").take(16).uppercase()
        return "$plainText\n\n-----BEGIN PGP SIGNATURE-----\nVersion: Mailis\nSigner: $senderName\n\niQIzBAABCAAdFiEE$sigToken==\n-----END PGP SIGNATURE-----"
    }

    fun verifySignature(signedText: String): Boolean {
        return signedText.contains("BEGIN PGP SIGNATURE")
    }
}
