package com.example.util

import com.example.data.MessageEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Pure Kotlin RFC 5322 `.eml` exporter for archiving or sharing individual emails.
 */
object EmlExporter {
    fun buildEml(message: MessageEntity): String {
        val dateFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US)
        val ts = if (message.timestamp > 0L) message.timestamp else System.currentTimeMillis()
        val msgId = message.messageIdHeader?.trim()?.takeIf { it.isNotBlank() }
            ?: "<${UUID.randomUUID()}@mailis.local>"

        val fromDisplay = sanitizeHeader(message.senderName)
        val fromAddr = sanitizeHeader(message.senderEmail.ifBlank { "unknown@mailis.local" })
        val fromHeader = if (fromDisplay.isNotBlank() && !fromDisplay.equals(fromAddr, ignoreCase = true)) {
            "\"${fromDisplay.replace("\"", "")}\" <$fromAddr>"
        } else {
            "<$fromAddr>"
        }

        val sb = StringBuilder()
        sb.append("From: ").append(fromHeader).append("\r\n")
        if (message.recipient.isNotBlank()) {
            sb.append("To: ").append(sanitizeHeader(message.recipient)).append("\r\n")
        }
        if (message.cc.isNotBlank()) {
            sb.append("Cc: ").append(sanitizeHeader(message.cc)).append("\r\n")
        }
        sb.append("Date: ").append(dateFormat.format(Date(ts))).append("\r\n")
        sb.append("Subject: ").append(sanitizeHeader(message.subject)).append("\r\n")
        sb.append("Message-ID: ").append(sanitizeHeader(msgId)).append("\r\n")
        if (!message.inReplyTo.isNullOrBlank()) {
            sb.append("In-Reply-To: ").append(sanitizeHeader(message.inReplyTo)).append("\r\n")
        }
        if (!message.referencesHeader.isNullOrBlank()) {
            sb.append("References: ").append(sanitizeHeader(message.referencesHeader)).append("\r\n")
        }
        sb.append("MIME-Version: 1.0\r\n")

        val html = message.bodyHtml
        if (!html.isNullOrBlank()) {
            val boundary = "mailis_eml_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            sb.append("Content-Type: multipart/alternative; boundary=\"").append(boundary).append("\"\r\n\r\n")
            sb.append("--").append(boundary).append("\r\n")
            sb.append("Content-Type: text/plain; charset=\"UTF-8\"\r\n")
            sb.append("Content-Transfer-Encoding: 8bit\r\n\r\n")
            sb.append(message.body.replace("\r\n", "\n").replace("\n", "\r\n")).append("\r\n")
            sb.append("--").append(boundary).append("\r\n")
            sb.append("Content-Type: text/html; charset=\"UTF-8\"\r\n")
            sb.append("Content-Transfer-Encoding: 8bit\r\n\r\n")
            sb.append(html.replace("\r\n", "\n").replace("\n", "\r\n")).append("\r\n")
            sb.append("--").append(boundary).append("--\r\n")
        } else {
            sb.append("Content-Type: text/plain; charset=\"UTF-8\"\r\n")
            sb.append("Content-Transfer-Encoding: 8bit\r\n\r\n")
            sb.append(message.body.replace("\r\n", "\n").replace("\n", "\r\n")).append("\r\n")
        }
        return sb.toString()
    }

    fun suggestFilename(subject: String): String {
        val cleaned = subject
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.')
            .take(50)
        return "${cleaned.ifBlank { "message" }}.eml"
    }

    private fun sanitizeHeader(value: String): String =
        value.replace("\r", " ").replace("\n", " ").replace("\u0000", "").trim()
}
