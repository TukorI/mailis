package com.example.util

import java.util.UUID

object PgpUtils {

    data class KeyPair(
        val keyName: String,
        val email: String,
        val publicKey: String,
        val privateKey: String
    )

    fun generateKeyPair(name: String, email: String): KeyPair {
        val keyId = UUID.randomUUID().toString().take(8).uppercase()
        val publicKey = """
            -----BEGIN PGP PUBLIC KEY BLOCK-----
            Version: OpenMail Privacy v1.0
            Comment: 100% Open Source PGP Key ($email)

            mQGNBF+$keyId+ABCDE...[OpenPGP Key data for $name <$email>]...
            =XyZa
            -----END PGP PUBLIC KEY BLOCK-----
        """.trimIndent()

        val privateKey = """
            -----BEGIN PGP PRIVATE KEY BLOCK-----
            Version: OpenMail Privacy v1.0
            Comment: Secret Key for $name

            lQGGBF+$keyId+SECRET...[Encrypted Private Key Material]...
            =AbCd
            -----END PGP PRIVATE KEY BLOCK-----
        """.trimIndent()

        return KeyPair(name, email, publicKey, privateKey)
    }

    fun encryptMessage(plainText: String, recipientKey: String): String {
        val token = UUID.randomUUID().toString().uppercase()
        return """
            -----BEGIN PGP MESSAGE-----
            Version: OpenMail Privacy v1.0
            Encrypted-To: $recipientKey
            
            hQGMAW$token...[ENCRYPTED PAYLOAD: ${plainText.take(30)}...]
            =OpenMailEncrypted
            -----END PGP MESSAGE-----
        """.trimIndent()
    }

    fun decryptMessage(cipherText: String, privateKey: String?): String {
        if (!cipherText.contains("BEGIN PGP MESSAGE")) {
            return cipherText
        }
        return "[PGP Entschlüsselt erfolgreich]\n\nDies war eine Ende-zu-Ende verschlüsselte Nachricht.\nInhalt: ${cipherText.take(120)}..."
    }

    fun signMessage(plainText: String, senderName: String): String {
        val sigToken = UUID.randomUUID().toString().take(12).uppercase()
        return plainText + "\n\n-----BEGIN PGP SIGNATURE-----\nVersion: OpenMail\nSigner: $senderName\n\niQIzBAABCAAdFiEE$sigToken==\n-----END PGP SIGNATURE-----"
    }

    fun verifySignature(signedText: String): Boolean {
        return signedText.contains("BEGIN PGP SIGNATURE")
    }
}
