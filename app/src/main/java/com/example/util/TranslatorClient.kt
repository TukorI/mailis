package com.example.util

import androidx.annotation.StringRes
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class TranslationLanguage(val code: String, @StringRes val labelRes: Int)

/**
 * Privacy-first translator using open-source LibreTranslate endpoints (self-hostable).
 * Enforces HTTPS, blocks private/loopback addresses (including post-DNS), and disables redirects.
 */
object TranslatorClient {
    private const val MAX_TEXT_CHARS = 10_000
    private const val MAX_RESPONSE_BYTES = 256_000

    private fun tr(de: String, en: String): String =
        if (Locale.getDefault().language.startsWith("de")) de else en

    val supportedLanguages = listOf(
        TranslationLanguage("de", R.string.lang_de),
        TranslationLanguage("en", R.string.lang_en),
        TranslationLanguage("fr", R.string.lang_fr),
        TranslationLanguage("es", R.string.lang_es),
        TranslationLanguage("it", R.string.lang_it)
    )

    fun isBlockedPublicHost(host: String): Boolean =
        host.equals("libretranslate.com", ignoreCase = true) ||
            host.endsWith(".libretranslate.com", ignoreCase = true)

    private val publicOnlyDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            val safe = addresses.filterNot { UrlValidator.isPrivateOrReserved(it) }
            if (safe.isEmpty()) {
                throw UnknownHostException(
                    tr("Zieladresse ist aus Sicherheitsgründen blockiert.", "Target address is blocked for security reasons.")
                )
            }
            return safe
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(publicOnlyDns)
        .build()

    suspend fun translate(
        text: String,
        targetLang: String,
        endpointUrl: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val rawUrl = endpointUrl.trim()
            require(rawUrl.isNotEmpty()) {
                tr("Kein eigener LibreTranslate-Server konfiguriert.", "No custom LibreTranslate server configured.")
            }
            val safeUrl = UrlValidator.validateHttpsUrl(rawUrl).getOrThrow()
            require(!isBlockedPublicHost(safeUrl.host)) {
                tr("Der öffentliche Server libretranslate.com benötigt einen bezahlten Schlüssel.", "The public libretranslate.com server requires a paid API key.")
            }
            require(supportedLanguages.any { it.code == targetLang }) {
                tr("Nicht unterstützte Zielsprache.", "Unsupported target language.")
            }
            val boundedText = text.take(MAX_TEXT_CHARS)
            require(boundedText.isNotBlank()) {
                tr("Kein Text zum Übersetzen vorhanden.", "No text available to translate.")
            }

            val json = JSONObject().apply {
                put("q", boundedText)
                put("source", "auto")
                put("target", targetLang)
                put("format", "text")
            }
            val body = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url(safeUrl)
                .post(body)
                .header("Accept", "application/json")
                .header("User-Agent", "Mailis/1.0 (Open Source Email Client)")
                .build()

            client.newCall(request).execute().use { response ->
                val bytes = response.body?.byteStream()?.use { it.readNBytesCompat(MAX_RESPONSE_BYTES) } ?: ByteArray(0)
                val raw = String(bytes, Charsets.UTF_8)
                if (!response.isSuccessful) {
                    val serverError = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                    throw IllegalStateException(
                        serverError?.takeIf { it.isNotBlank() }
                            ?: tr("Übersetzungsserver antwortete mit HTTP ${response.code}.", "Translator server responded with HTTP ${response.code}.")
                    )
                }
                val parsed = JSONObject(raw)
                val translated = parsed.optString("translatedText")
                if (translated.isBlank()) {
                    throw IllegalStateException(tr("Keine Übersetzung erhalten.", "No translation received."))
                }
                translated
            }
        }
    }

    private fun java.io.InputStream.readNBytesCompat(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val read = read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}
