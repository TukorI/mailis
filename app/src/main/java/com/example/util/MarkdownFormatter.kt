package com.example.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration

/**
 * Lightweight Markdown formatting, clickable link preview, plain-text linkification,
 * and XSS-safe HTML conversion for Mailis.
 */
object MarkdownFormatter {

    private val BOLD_REGEX = Regex("""\*\*([^*\n]+?)\*\*""")
    private val ITALIC_STAR_REGEX = Regex("""(?<!\*)\*([^*\n]+?)\*(?!\*)""")
    private val ITALIC_UNDERSCORE_REGEX = Regex("""(?<![\w\\])_([^_\n]+?)_(?!\w)""")
    private val CODE_REGEX = Regex("""`([^`\n]+?)`""")
    private val LINK_REGEX = Regex("""\[([^\]\n]+)\]\(([^)\s]+)\)""")
    private val PLAIN_LINK_OR_EMAIL_REGEX = Regex(
        """(https?://[^\s<>()\[\]"']+)|(\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b)""",
        RegexOption.IGNORE_CASE
    )

    fun hasMarkdownFormatting(text: String): Boolean {
        if (text.isBlank()) return false
        val lines = text.replace("\r\n", "\n").split("\n")
        val hasBlockSyntax = lines.any { line ->
            line.startsWith("### ") ||
                line.startsWith("- ") ||
                line.startsWith("* ") ||
                line.startsWith(">") ||
                line.trim().startsWith("```")
        }
        return hasBlockSyntax ||
            BOLD_REGEX.containsMatchIn(text) ||
            ITALIC_STAR_REGEX.containsMatchIn(text) ||
            ITALIC_UNDERSCORE_REGEX.containsMatchIn(text) ||
            CODE_REGEX.containsMatchIn(text) ||
            LINK_REGEX.containsMatchIn(text)
    }

    /**
     * Converts Markdown to safe, self-contained HTML for MIME multipart/alternative sending.
     * Escapes all HTML characters first and permits only http/https/mailto link targets.
     */
    fun toHtml(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val out = StringBuilder()
        out.append("<!DOCTYPE html><html><body style=\"font-family:sans-serif;line-height:1.5;color:#1c1c1e;\">")
        var inList = false
        var inQuote = false
        var inCodeBlock = false

        fun closeList() {
            if (inList) {
                out.append("</ul>")
                inList = false
            }
        }

        fun closeQuote() {
            if (inQuote) {
                out.append("</blockquote>")
                inQuote = false
            }
        }

        lines.forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                closeList()
                closeQuote()
                if (!inCodeBlock) {
                    out.append("<pre style=\"background:#f2f2f7;padding:10px;border-radius:6px;overflow-x:auto;\"><code>")
                    inCodeBlock = true
                } else {
                    out.append("</code></pre>")
                    inCodeBlock = false
                }
                return@forEach
            }

            if (inCodeBlock) {
                out.append(escapeHtml(rawLine)).append("\n")
                return@forEach
            }

            when {
                rawLine.startsWith(">") -> {
                    closeList()
                    if (!inQuote) {
                        out.append("<blockquote style=\"margin:6px 0;padding:4px 12px;border-left:3px solid #c7c7cc;color:#636366;\">")
                        inQuote = true
                    }
                    val content = rawLine.removePrefix(">").removePrefix(" ")
                    out.append(inlineToHtml(content)).append("<br>")
                }
                rawLine.startsWith("### ") -> {
                    closeList()
                    closeQuote()
                    out.append("<h3 style=\"margin:12px 0 6px 0;\">")
                        .append(inlineToHtml(rawLine.removePrefix("### ")))
                        .append("</h3>")
                }
                rawLine.startsWith("- ") || rawLine.startsWith("* ") -> {
                    closeQuote()
                    if (!inList) {
                        out.append("<ul style=\"margin:6px 0;padding-left:20px;\">")
                        inList = true
                    }
                    out.append("<li>").append(inlineToHtml(rawLine.drop(2))).append("</li>")
                }
                rawLine.isBlank() -> {
                    closeList()
                    closeQuote()
                    out.append("<br>")
                }
                else -> {
                    closeList()
                    closeQuote()
                    out.append("<p style=\"margin:0 0 8px 0;\">")
                        .append(inlineToHtml(rawLine))
                        .append("</p>")
                }
            }
        }

        closeList()
        closeQuote()
        if (inCodeBlock) out.append("</code></pre>")
        out.append("</body></html>")
        return out.toString()
    }

    private fun isSafeScheme(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("mailto:", ignoreCase = true)

    private fun inlineToHtml(line: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < line.length) {
            when {
                line.startsWith("**", i) -> {
                    val end = line.indexOf("**", i + 2)
                    if (end > i + 2) {
                        sb.append("<strong>").append(escapeHtml(line.substring(i + 2, end))).append("</strong>")
                        i = end + 2
                    } else {
                        sb.append("**")
                        i += 2
                    }
                }
                line[i] == '*' -> {
                    val end = line.indexOf('*', i + 1)
                    if (end > i + 1) {
                        sb.append("<em>").append(escapeHtml(line.substring(i + 1, end))).append("</em>")
                        i = end + 1
                    } else {
                        sb.append('*')
                        i++
                    }
                }
                line[i] == '_' && (i == 0 || !line[i - 1].isLetterOrDigit()) -> {
                    val end = line.indexOf('_', i + 1)
                    val endBoundaryOk = end > i + 1 && (end + 1 == line.length || !line[end + 1].isLetterOrDigit())
                    if (endBoundaryOk) {
                        sb.append("<em>").append(escapeHtml(line.substring(i + 1, end))).append("</em>")
                        i = end + 1
                    } else {
                        sb.append('_')
                        i++
                    }
                }
                line[i] == '`' -> {
                    val end = line.indexOf('`', i + 1)
                    if (end > i + 1) {
                        sb.append("<code style=\"background:#f2f2f7;padding:1px 4px;border-radius:4px;\">")
                            .append(escapeHtml(line.substring(i + 1, end)))
                            .append("</code>")
                        i = end + 1
                    } else {
                        sb.append('`')
                        i++
                    }
                }
                line[i] == '[' -> {
                    val closeBracket = line.indexOf(']', i + 1)
                    val openParen = if (closeBracket != -1 && closeBracket + 1 < line.length && line[closeBracket + 1] == '(') closeBracket + 1 else -1
                    val closeParen = if (openParen != -1) line.indexOf(')', openParen + 1) else -1
                    if (closeBracket != -1 && openParen != -1 && closeParen != -1) {
                        val label = line.substring(i + 1, closeBracket)
                        val url = line.substring(openParen + 1, closeParen).trim()
                        if (isSafeScheme(url)) {
                            sb.append("<a href=\"").append(escapeHtml(url)).append("\">")
                                .append(escapeHtml(label))
                                .append("</a>")
                        } else {
                            sb.append(escapeHtml(label))
                        }
                        i = closeParen + 1
                    } else {
                        sb.append('[')
                        i++
                    }
                }
                else -> {
                    sb.append(escapeHtml(line[i].toString()))
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun wrapSelection(value: TextFieldValue, prefix: String, suffix: String = prefix, placeholder: String): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val selected = if (start < end) text.substring(start, end) else placeholder
        val replacement = "$prefix$selected$suffix"
        val newText = text.replaceRange(start, end, replacement)
        val newCursorStart = start + prefix.length
        val newCursorEnd = newCursorStart + selected.length
        return TextFieldValue(
            text = newText,
            selection = TextRange(newCursorStart, newCursorEnd)
        )
    }

    fun prefixCurrentLine(value: TextFieldValue, linePrefix: String): TextFieldValue {
        val text = value.text
        val cursor = value.selection.start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', startIndex = (cursor - 1).coerceAtLeast(0)).let {
            if (it == -1) 0 else it + 1
        }
        val newText = text.substring(0, lineStart) + linePrefix + text.substring(lineStart)
        val newCursor = cursor + linePrefix.length
        return TextFieldValue(
            text = newText,
            selection = TextRange(newCursor)
        )
    }

    fun insertLink(value: TextFieldValue, defaultLabel: String = "Linktext"): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val label = if (start < end) text.substring(start, end) else defaultLabel
        val replacement = "[$label](https://)"
        val newText = text.replaceRange(start, end, replacement)
        val urlStart = start + label.length + 3
        return TextFieldValue(
            text = newText,
            selection = TextRange(urlStart, urlStart + "https://".length)
        )
    }

    /**
     * Formats received plain-text emails WITHOUT mangling raw asterisks/underscores as Markdown.
     * Makes http/https URLs and email addresses genuinely clickable via [LinkAnnotation.Url],
     * and subtly styles quoted lines (`> ...`).
     */
    fun linkifyPlainText(
        text: String,
        linkColor: Color,
        quoteColor: Color = Color(0xFF8E8E93)
    ): AnnotatedString {
        return buildAnnotatedString {
            val lines = text.replace("\r\n", "\n").split("\n")
            lines.forEachIndexed { idx, line ->
                val isQuote = line.trimStart().startsWith(">")
                if (isQuote) {
                    pushStyle(SpanStyle(color = quoteColor, fontStyle = FontStyle.Italic))
                }
                appendLinkifiedLine(line, linkColor)
                if (isQuote) {
                    pop()
                }
                if (idx < lines.lastIndex) append("\n")
            }
        }
    }

    private fun AnnotatedString.Builder.appendLinkifiedLine(line: String, linkColor: Color) {
        var cursor = 0
        for (match in PLAIN_LINK_OR_EMAIL_REGEX.findAll(line)) {
            if (match.range.first > cursor) {
                append(line.substring(cursor, match.range.first))
            }
            val rawToken = match.value
            val cleanedToken = rawToken.trimEnd('.', ',', ';', ':', '!', '?', ')')
            val trailing = rawToken.substring(cleanedToken.length)
            val targetUrl = if (match.groupValues[1].isNotEmpty()) {
                cleanedToken
            } else {
                "mailto:$cleanedToken"
            }
            val linkStyle = TextLinkStyles(
                style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
            )
            pushLink(LinkAnnotation.Url(url = targetUrl, styles = linkStyle))
            append(cleanedToken)
            pop()
            if (trailing.isNotEmpty()) append(trailing)
            cursor = match.range.last + 1
        }
        if (cursor < line.length) {
            append(line.substring(cursor))
        }
    }

    fun parseToAnnotatedString(
        markdown: String,
        linkColor: Color,
        codeBg: Color,
        quoteColor: Color = Color(0xFF8E8E93)
    ): AnnotatedString {
        return buildAnnotatedString {
            val lines = markdown.lines()
            var inCodeBlock = false
            lines.forEachIndexed { lineIdx, rawLine ->
                if (rawLine.trim().startsWith("```")) {
                    inCodeBlock = !inCodeBlock
                    if (lineIdx < lines.lastIndex) append("\n")
                    return@forEachIndexed
                }
                if (inCodeBlock) {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg))
                    append(rawLine)
                    pop()
                } else {
                    when {
                        rawLine.startsWith(">") -> {
                            pushStyle(SpanStyle(color = quoteColor, fontStyle = FontStyle.Italic))
                            parseInline(rawLine, linkColor, codeBg)
                            pop()
                        }
                        rawLine.startsWith("### ") -> {
                            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                            parseInline(rawLine.removePrefix("### "), linkColor, codeBg)
                            pop()
                        }
                        rawLine.startsWith("- ") || rawLine.startsWith("* ") -> {
                            parseInline("• " + rawLine.drop(2), linkColor, codeBg)
                        }
                        else -> {
                            parseInline(rawLine, linkColor, codeBg)
                        }
                    }
                }
                if (lineIdx < lines.lastIndex) append("\n")
            }
        }
    }

    private fun AnnotatedString.Builder.parseInline(text: String, linkColor: Color, codeBg: Color) {
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(text.substring(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                text[i] == '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append('*')
                        i++
                    }
                }
                text[i] == '_' && (i == 0 || !text[i - 1].isLetterOrDigit()) -> {
                    val end = text.indexOf('_', i + 1)
                    val endBoundaryOk = end > i + 1 && (end + 1 == text.length || !text[end + 1].isLetterOrDigit())
                    if (endBoundaryOk) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append('_')
                        i++
                    }
                }
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg))
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append('`')
                        i++
                    }
                }
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    val openParen = if (closeBracket != -1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') closeBracket + 1 else -1
                    val closeParen = if (openParen != -1) text.indexOf(')', openParen + 1) else -1
                    if (closeBracket != -1 && openParen != -1 && closeParen != -1) {
                        val label = text.substring(i + 1, closeBracket)
                        val url = text.substring(openParen + 1, closeParen).trim()
                        if (isSafeScheme(url)) {
                            pushLink(
                                LinkAnnotation.Url(
                                    url = url,
                                    styles = TextLinkStyles(
                                        style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                                    )
                                )
                            )
                            append(label)
                            pop()
                        } else {
                            append(label)
                        }
                        i = closeParen + 1
                    } else {
                        append('[')
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}
