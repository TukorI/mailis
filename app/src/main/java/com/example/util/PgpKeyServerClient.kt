package com.example.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class KeyLookupResult(
    val email: String,
    val armoredPublicKey: String,
    val source: String, // WKD or KEYSERVER
    val fingerprint: String
)

/**
 * Fetches public OpenPGP keys from Web Key Directory (WKD) and keys.openpgp.org (VKS/HKP).
 * Enforces HTTPS, public-IP-only DNS, disabled redirects, and a strict 2 MB response size cap.
 */
object PgpKeyServerClient {
    private const val Z_BASE_32 = "ybndrfg8ejkmcpqxot1uwisza345h769"
    private const val MAX_KEY_BYTES = 2 * 1024 * 1024

    private val publicOnlyDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            val safe = addresses.filterNot { UrlValidator.isPrivateOrReserved(it) }
            if (safe.isEmpty()) {
                throw UnknownHostException("Zieladresse ist aus Sicherheitsgründen blockiert.")
            }
            return safe
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(publicOnlyDns)
        .build()

    suspend fun lookupByEmail(rawEmail: String): Result<KeyLookupResult> = withContext(Dispatchers.IO) {
        val email = rawEmail.trim().lowercase()
        val emailRegex = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        if (!emailRegex.matches(email)) {
            return@withContext Result.failure(IllegalArgumentException("Bitte eine gültige E-Mail-Adresse eingeben."))
        }

        val domain = email.substringAfter("@")
        if (UrlValidator.validatePublicHost(domain).isFailure) {
            return@withContext Result.failure(IllegalArgumentException("Die E-Mail-Domain ist ungültig oder lokal."))
        }

        // 1. Try keys.openpgp.org VKS API first
        runCatching { fetchFromOpenPgpOrg(email) }.getOrNull()?.let {
            return@withContext Result.success(it)
        }

        // 2. Try standard WKD (direct method)
        runCatching { fetchFromWkd(email, advanced = false) }.getOrNull()?.let {
            return@withContext Result.success(it)
        }

        // 3. Try WKD advanced method (openpgpkey.<domain>)
        runCatching { fetchFromWkd(email, advanced = true) }.getOrNull()?.let {
            return@withContext Result.success(it)
        }

        Result.failure(
            Exception("Kein öffentlicher PGP-Schlüssel auf keys.openpgp.org oder per WKD für $email gefunden.")
        )
    }

    private fun fetchFromOpenPgpOrg(email: String): KeyLookupResult? {
        val encoded = URLEncoder.encode(email, "UTF-8")
        val request = Request.Builder()
            .url("https://keys.openpgp.org/vks/v1/by-email/$encoded")
            .header("User-Agent", "Mailis/1.0 (Open Source PGP Client)")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.byteStream()?.use { readBounded(it, MAX_KEY_BYTES) } ?: return null
            val body = String(bytes, Charsets.UTF_8)
            if (!body.contains("BEGIN PGP PUBLIC KEY BLOCK") || !body.contains("END PGP PUBLIC KEY BLOCK")) return null
            return KeyLookupResult(
                email = email,
                armoredPublicKey = body.trim(),
                source = "KEYSERVER",
                fingerprint = PgpUtils.computeFingerprint(body)
            )
        }
    }

    private fun fetchFromWkd(email: String, advanced: Boolean): KeyLookupResult? {
        val local = email.substringBefore("@")
        val domain = email.substringAfter("@")
        val hash = zBase32Sha1(local)
        val encodedLocal = URLEncoder.encode(local, "UTF-8")
        val rawUrl = if (advanced) {
            "https://openpgpkey.$domain/.well-known/openpgpkey/$domain/hu/$hash?l=$encodedLocal"
        } else {
            "https://$domain/.well-known/openpgpkey/hu/$hash?l=$encodedLocal"
        }
        val safeUrl = UrlValidator.validateHttpsUrl(rawUrl).getOrNull() ?: return null
        val request = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", "Mailis/1.0 (Open Source PGP Client)")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.byteStream()?.use { readBounded(it, MAX_KEY_BYTES) } ?: return null
            if (bytes.isEmpty()) return null
            val text = String(bytes, Charsets.UTF_8)
            val armored = if (text.contains("BEGIN PGP PUBLIC KEY BLOCK") && text.contains("END PGP PUBLIC KEY BLOCK")) {
                text.trim()
            } else {
                val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.DEFAULT).trim()
                "-----BEGIN PGP PUBLIC KEY BLOCK-----\nComment: Imported via WKD ($email)\n\n$b64\n-----END PGP PUBLIC KEY BLOCK-----"
            }
            return KeyLookupResult(
                email = email,
                armoredPublicKey = armored,
                source = "WKD",
                fingerprint = PgpUtils.computeFingerprint(armored)
            )
        }
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun zBase32Sha1(input: String): String {
        val hash = MessageDigest.getInstance("SHA-1").digest(input.lowercase().toByteArray(Charsets.UTF_8))
        val out = StringBuilder()
        var buffer = 0
        var bitsLeft = 0
        for (b in hash) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val index = (buffer shr (bitsLeft - 5)) and 0x1F
                out.append(Z_BASE_32[index])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val index = (buffer shl (5 - bitsLeft)) and 0x1F
            out.append(Z_BASE_32[index])
        }
        return out.toString()
    }
}
