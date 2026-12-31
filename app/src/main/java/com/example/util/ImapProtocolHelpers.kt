package com.example.util

import com.example.data.AttachmentItem
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Pure Kotlin helpers for IMAP4rev1 protocol parsing:
 * - RFC 3501 Modified UTF-7 mailbox name decoding (e.g. `Entw&APw-rfe` -> `Entwürfe`)
 * - RFC 3501 BODYSTRUCTURE S-expression parsing for accurate attachment metadata & part IDs
 */
object ImapProtocolHelpers {

    private const val MOD_BASE64_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+,"

    /**
     * Decodes RFC 3501 Section 5.1.3 Modified UTF-7 mailbox names (e.g., `Entw&APw-rfe` -> `Entwürfe`).
     * Returns the original string safely if any malformed sequence is encountered.
     */
    fun decodeModifiedUtf7(input: String): String {
        if (!input.contains('&')) return input
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch != '&') {
                out.append(ch)
                i++
                continue
            }
            val dash = input.indexOf('-', i + 1)
            if (dash < 0) {
                out.append(input.substring(i))
                break
            }
            if (dash == i + 1) {
                // "&-" encodes a literal '&'
                out.append('&')
                i = dash + 1
                continue
            }
            val encoded = input.substring(i + 1, dash)
            val decoded = decodeModifiedBase64Utf16Be(encoded)
            if (decoded != null) {
                out.append(decoded)
            } else {
                out.append('&').append(encoded).append('-')
            }
            i = dash + 1
        }
        return out.toString()
    }

    private fun decodeModifiedBase64Utf16Be(encoded: String): String? {
        val bytes = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in encoded) {
            val val6 = MOD_BASE64_ALPHABET.indexOf(c)
            if (val6 < 0) return null
            buffer = (buffer shl 6) or val6
            bits += 6
            while (bits >= 8) {
                bits -= 8
                bytes.write((buffer shr bits) and 0xFF)
            }
        }
        val raw = bytes.toByteArray()
        if (raw.size < 2) return ""
        val evenLen = raw.size - (raw.size % 2)
        return String(raw, 0, evenLen, Charsets.UTF_16BE)
    }

    /**
     * Encodes mailbox names into RFC 3501 Section 5.1.3 Modified UTF-7 for IMAP CREATE.
     */
    fun encodeModifiedUtf7(input: String): String {
        val out = StringBuilder(input.length)
        val nonAscii = StringBuilder()

        fun flushNonAscii() {
            if (nonAscii.isEmpty()) return
            val bytes = nonAscii.toString().toByteArray(Charsets.UTF_16BE)
            out.append('&')
            var buffer = 0
            var bits = 0
            for (b in bytes) {
                buffer = (buffer shl 8) or (b.toInt() and 0xFF)
                bits += 8
                while (bits >= 6) {
                    bits -= 6
                    out.append(MOD_BASE64_ALPHABET[(buffer shr bits) and 0x3F])
                }
            }
            if (bits > 0) {
                out.append(MOD_BASE64_ALPHABET[(buffer shl (6 - bits)) and 0x3F])
            }
            out.append('-')
            nonAscii.setLength(0)
        }

        for (ch in input) {
            if (ch in '\u0020'..'\u007E') {
                flushNonAscii()
                if (ch == '&') out.append("&-") else out.append(ch)
            } else {
                nonAscii.append(ch)
            }
        }
        flushNonAscii()
        return out.toString()
    }

    private sealed class SExpr {
        data class Atom(val value: String) : SExpr()
        data class Str(val value: String) : SExpr()
        data object Nil : SExpr()
        data class ListNode(val items: List<SExpr>) : SExpr()
    }

    /**
     * Parses an IMAP FETCH line containing `BODYSTRUCTURE (...)` and returns attachment items
     * with exact IMAP section `partId`, `mimeType`, `encoding`, `name`, and decoded `sizeBytes`.
     */
    fun parseBodyStructureAttachments(
        fetchLine: String,
        defaultAttachmentName: String = "Attachment"
    ): List<AttachmentItem> {
        val idx = fetchLine.indexOf("BODYSTRUCTURE", ignoreCase = true)
        if (idx < 0) return emptyList()
        val openIdx = fetchLine.indexOf('(', idx)
        if (openIdx < 0) return emptyList()

        val parser = SExprParser(fetchLine, openIdx)
        val root = parser.parseNode() as? SExpr.ListNode ?: return emptyList()
        val results = mutableListOf<AttachmentItem>()
        collectAttachments(root, prefix = "", results = results, defaultName = defaultAttachmentName)
        return results
    }

    private fun collectAttachments(
        node: SExpr.ListNode,
        prefix: String,
        results: MutableList<AttachmentItem>,
        defaultName: String
    ) {
        val items = node.items
        if (items.isEmpty()) return

        // Multipart node starts with one or more nested ListNodes followed by subtype string
        if (items.first() is SExpr.ListNode) {
            var partIndex = 1
            for (child in items) {
                if (child is SExpr.ListNode) {
                    val partId = if (prefix.isEmpty()) "$partIndex" else "$prefix.$partIndex"
                    collectAttachments(child, partId, results, defaultName)
                    partIndex++
                } else {
                    break
                }
            }
            return
        }

        // Single-part node:
        // 0: type, 1: subtype, 2: params, 3: id, 4: desc, 5: encoding, 6: octets,
        // [7: lines (if TEXT) or envelope+body+lines (if MESSAGE/RFC822)],
        // then extension fields: md5, disposition, language, location
        val type = items.getOrNull(0).asText().lowercase(Locale.ROOT)
        val subtype = items.getOrNull(1).asText().lowercase(Locale.ROOT)
        if (type.isBlank() || subtype.isBlank()) return

        val params = parseKvList(items.getOrNull(2))
        val rawContentId = items.getOrNull(3).asText().trim()
        val normalizedCid = if (rawContentId.isNotBlank()) InlineCidResolver.normalizeCid(rawContentId) else ""
        val encoding = items.getOrNull(5).asText().uppercase(Locale.ROOT)
        val rawOctets = items.getOrNull(6).asText().toLongOrNull() ?: 0L

        val extStart = when {
            type == "text" -> 8
            type == "message" && subtype == "rfc822" -> 10
            else -> 7
        }
        val dispNode = items.getOrNull(extStart + 1) as? SExpr.ListNode
        val dispType = dispNode?.items?.getOrNull(0).asText().lowercase(Locale.ROOT)
        val dispParams = parseKvList(dispNode?.items?.getOrNull(1))

        val rawFilename = dispParams["filename"]
            ?: dispParams["filename*"]?.let { decodeRfc2231Value(it) }
            ?: params["name"]
            ?: params["name*"]?.let { decodeRfc2231Value(it) }

        val isInlineImage = type == "image" && (dispType == "inline" || normalizedCid.isNotBlank())
        val isAttachment = dispType == "attachment" ||
            (!rawFilename.isNullOrBlank() && type != "multipart") ||
            (type != "text" && type != "multipart" && dispType != "inline") ||
            isInlineImage

        if (isAttachment) {
            val sectionId = prefix.ifBlank { "1" }
            val decodedSize = if (encoding == "BASE64" && rawOctets > 0L) {
                ((rawOctets * 3L) / 4L).coerceAtLeast(1L)
            } else {
                rawOctets
            }
            val cleanName = rawFilename
                ?.let { RealImapClient.decodeMimeWords(it) }
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: if (normalizedCid.isNotBlank()) {
                    "inline_${normalizedCid.substringBefore("@").take(24)}.${subtype.take(8).ifBlank { "png" }}"
                } else {
                    "$defaultName.${subtype.take(8).ifBlank { "bin" }}"
                }

            results.add(
                AttachmentItem(
                    name = cleanName,
                    uriString = "",
                    sizeBytes = decodedSize,
                    mimeType = "$type/$subtype",
                    partId = sectionId,
                    encoding = encoding,
                    contentId = normalizedCid,
                    isInline = isInlineImage && dispType != "attachment"
                )
            )
        }
    }

    private fun decodeRfc2231Value(raw: String): String {
        val afterQuotes = raw.substringAfter("''", raw)
        return runCatching {
            java.net.URLDecoder.decode(afterQuotes, "UTF-8")
        }.getOrDefault(afterQuotes)
    }

    private fun parseKvList(node: SExpr?): Map<String, String> {
        val list = (node as? SExpr.ListNode)?.items ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        var i = 0
        while (i + 1 < list.size) {
            val k = list[i].asText().lowercase(Locale.ROOT)
            val v = list[i + 1].asText()
            if (k.isNotBlank()) map[k] = v
            i += 2
        }
        return map
    }

    private fun SExpr?.asText(): String = when (this) {
        is SExpr.Str -> value
        is SExpr.Atom -> value
        else -> ""
    }

    private class SExprParser(private val src: String, private var pos: Int) {
        fun parseNode(): SExpr? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '(' -> parseList()
                '"' -> parseQuoted()
                ')' -> null
                else -> parseAtom()
            }
        }

        private fun parseList(): SExpr.ListNode {
            pos++ // skip '('
            val items = mutableListOf<SExpr>()
            while (pos < src.length) {
                skipWs()
                if (pos >= src.length) break
                if (src[pos] == ')') {
                    pos++
                    break
                }
                val item = parseNode() ?: break
                items.add(item)
            }
            return SExpr.ListNode(items)
        }

        private fun parseQuoted(): SExpr.Str {
            pos++ // skip opening '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '\\' && pos < src.length) {
                    sb.append(src[pos++])
                } else if (c == '"') {
                    break
                } else {
                    sb.append(c)
                }
            }
            return SExpr.Str(sb.toString())
        }

        private fun parseAtom(): SExpr {
            val start = pos
            while (pos < src.length) {
                val c = src[pos]
                if (c == ' ' || c == '\t' || c == '(' || c == ')' || c == '"') break
                pos++
            }
            val token = src.substring(start, pos)
            return if (token.equals("NIL", ignoreCase = true)) SExpr.Nil else SExpr.Atom(token)
        }

        private fun skipWs() {
            while (pos < src.length && (src[pos] == ' ' || src[pos] == '\t')) pos++
        }
    }
}
