package com.example.util

import android.util.Base64
import java.util.Locale

/**
 * Pure Kotlin helper for resolving inline `cid:` image references inside HTML emails
 * into safe `data:<mime>;base64,...` URIs without enabling WebView file access.
 */
object InlineCidResolver {
    private val CID_SRC_REGEX = Regex("""(?i)(src\s*=\s*["']?)cid:([^"'\s>]+)""")

    fun normalizeCid(raw: String): String =
        raw.trim().removePrefix("<").removeSuffix(">").trim().lowercase(Locale.ROOT)

    fun extractReferencedCids(html: String): Set<String> =
        CID_SRC_REGEX.findAll(html)
            .map { normalizeCid(it.groupValues[2]) }
            .filter { it.isNotBlank() }
            .toSet()

    fun buildDataUri(mimeType: String, bytes: ByteArray): String {
        val safeMime = mimeType.trim().lowercase(Locale.ROOT).takeIf {
            it.startsWith("image/") && Regex("^[a-z0-9/+.\\-]+$").matches(it)
        } ?: "image/png"
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:$safeMime;base64,$encoded"
    }

    fun replaceCidsWithDataUris(html: String, cidToDataUri: Map<String, String>): String {
        if (cidToDataUri.isEmpty()) return html
        val normalizedMap = cidToDataUri.mapKeys { normalizeCid(it.key) }
        return CID_SRC_REGEX.replace(html) { match ->
            val prefix = match.groupValues[1]
            val cid = normalizeCid(match.groupValues[2])
            val replacement = normalizedMap[cid]
            if (replacement != null) "$prefix$replacement" else match.value
        }
    }
}
