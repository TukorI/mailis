package com.example.util

import com.example.data.MessageEntity
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ParsedSearchQuery(
    val freeTerms: List<String> = emptyList(),
    val from: String? = null,
    val to: String? = null,
    val folder: String? = null,
    val hasAttachment: Boolean? = null,
    val isUnread: Boolean? = null,
    val isStarred: Boolean? = null,
    val afterMs: Long? = null,
    val beforeMs: Long? = null
) {
    val requiresAllFolders: Boolean
        get() = folder != null || from != null || to != null || afterMs != null || beforeMs != null
}

/**
 * Pure Kotlin structured search query parser supporting:
 * `from:alice`, `to:bob`, `folder:SENT`, `has:attachment`, `is:unread`, `is:starred`,
 * `after:2026-01-01`, `before:2026-12-31`, plus free-text terms.
 */
object SearchQueryParser {
    private val TOKEN_REGEX = Regex("""(\w+):"([^"]+)"|(\w+):(\S+)|"([^"]+)"|(\S+)""")

    fun parse(raw: String): ParsedSearchQuery {
        if (raw.isBlank()) return ParsedSearchQuery()
        val freeTerms = mutableListOf<String>()
        var from: String? = null
        var to: String? = null
        var folder: String? = null
        var hasAttachment: Boolean? = null
        var isUnread: Boolean? = null
        var isStarred: Boolean? = null
        var afterMs: Long? = null
        var beforeMs: Long? = null

        for (match in TOKEN_REGEX.findAll(raw)) {
            val key = (match.groupValues[1].ifEmpty { match.groupValues[3] }).lowercase(Locale.ROOT)
            val value = match.groupValues[2].ifEmpty { match.groupValues[4] }
            when (key) {
                "from", "von" -> from = value.trim()
                "to", "an" -> to = value.trim()
                "folder", "ordner" -> folder = value.trim().uppercase(Locale.ROOT)
                "has" -> when (value.lowercase(Locale.ROOT)) {
                    "attachment", "attachments", "anhang", "anhänge" -> hasAttachment = true
                }
                "is", "ist" -> when (value.lowercase(Locale.ROOT)) {
                    "unread", "ungelesen" -> isUnread = true
                    "read", "gelesen" -> isUnread = false
                    "starred", "markiert", "flag", "flagged" -> isStarred = true
                }
                "after", "nach" -> parseDateStartMs(value)?.let { afterMs = it }
                "before", "vor" -> parseDateEndMs(value)?.let { beforeMs = it }
                else -> {
                    val free = match.groupValues[5].ifEmpty { match.groupValues[6] }.ifEmpty { match.value }
                    if (free.isNotBlank()) freeTerms.add(free)
                }
            }
        }
        return ParsedSearchQuery(
            freeTerms = freeTerms,
            from = from,
            to = to,
            folder = folder,
            hasAttachment = hasAttachment,
            isUnread = isUnread,
            isStarred = isStarred,
            afterMs = afterMs,
            beforeMs = beforeMs
        )
    }

    fun matches(
        msg: MessageEntity,
        parsed: ParsedSearchQuery,
        extraUnread: Boolean = false,
        extraStarred: Boolean = false,
        extraAttachments: Boolean = false
    ): Boolean {
        if ((extraUnread || parsed.isUnread == true) && msg.isRead) return false
        if (parsed.isUnread == false && !msg.isRead) return false
        if ((extraStarred || parsed.isStarred == true) && !msg.isStarred) return false
        if ((extraAttachments || parsed.hasAttachment == true) && !msg.hasAttachments) return false
        if (parsed.folder != null && !msg.folder.equals(parsed.folder, ignoreCase = true) &&
            !ImapProtocolHelpers.decodeModifiedUtf7(msg.folder).equals(parsed.folder, ignoreCase = true)
        ) return false
        if (parsed.from != null &&
            !msg.senderName.contains(parsed.from, ignoreCase = true) &&
            !msg.senderEmail.contains(parsed.from, ignoreCase = true)
        ) return false
        if (parsed.to != null &&
            !msg.recipient.contains(parsed.to, ignoreCase = true) &&
            !msg.cc.contains(parsed.to, ignoreCase = true)
        ) return false
        if (parsed.afterMs != null && msg.timestamp < parsed.afterMs) return false
        if (parsed.beforeMs != null && msg.timestamp > parsed.beforeMs) return false

        for (term in parsed.freeTerms) {
            val hit = msg.subject.contains(term, ignoreCase = true) ||
                msg.senderName.contains(term, ignoreCase = true) ||
                msg.senderEmail.contains(term, ignoreCase = true) ||
                msg.recipient.contains(term, ignoreCase = true) ||
                msg.cc.contains(term, ignoreCase = true) ||
                msg.body.contains(term, ignoreCase = true)
            if (!hit) return false
        }
        return true
    }

    private fun parseDateStartMs(raw: String): Long? = runCatching {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getDefault()
        }
        sdf.parse(raw.trim())?.time
    }.getOrNull()

    private fun parseDateEndMs(raw: String): Long? = parseDateStartMs(raw)?.let { it + 86_399_999L }
}
