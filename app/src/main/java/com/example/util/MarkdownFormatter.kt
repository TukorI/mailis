package com.example.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration

/**
 * Lightweight Markdown formatting & rendering utilities for Mailis's Cupertino editor.
 */
object MarkdownFormatter {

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

    fun insertLink(value: TextFieldValue): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val label = if (start < end) text.substring(start, end) else "Linktext"
        val replacement = "[$label](https://)"
        val newText = text.replaceRange(start, end, replacement)
        val urlStart = start + label.length + 3
        return TextFieldValue(
            text = newText,
            selection = TextRange(urlStart, urlStart + "https://".length)
        )
    }

    fun parseToAnnotatedString(markdown: String, linkColor: Color, codeBg: Color): AnnotatedString {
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
                    val line = when {
                        rawLine.startsWith("### ") -> {
                            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                            val content = rawLine.removePrefix("### ")
                            parseInline(content, linkColor, codeBg)
                            pop()
                            null
                        }
                        rawLine.startsWith("- ") || rawLine.startsWith("* ") -> {
                            "• " + rawLine.drop(2)
                        }
                        else -> rawLine
                    }
                    if (line != null) {
                        parseInline(line, linkColor, codeBg)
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
                        pushStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                        append(label)
                        pop()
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
