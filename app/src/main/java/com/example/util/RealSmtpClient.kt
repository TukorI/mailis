package com.example.util

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class SmtpAttachment(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray
)

data class SentEmailPayload(
    val messageId: String,
    val rawRfc5322: String
)

/**
 * Pure Kotlin / Java SSLSocket SMTP client (100% FLOSS, zero proprietary SDKs).
 * Supports implicit TLS (port 465) and STARTTLS (port 587), AUTH XOAUTH2 (Microsoft/Outlook),
 * AUTH PLAIN, AUTH LOGIN, To/CC/BCC, threading headers (In-Reply-To/References),
 * RFC 5322 quoted-printable line wrapping, MIME multipart/alternative, and MIME attachments.
 */
object RealSmtpClient {
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val SO_TIMEOUT_MS = 35_000
    private const val MAX_RESPONSE_LINES = 64
    private const val MAX_LINE_CHARS = 16_384
    private val STRICT_EMAIL_REGEX = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+$")
    private val ANGLE_ADDR_REGEX = Regex("<([^<>]+)>")
    private val TRAILING_COMMENT_REGEX = Regex("\\s*\\([^)]*\\)\\s*$")

    private fun tr(de: String, en: String): String =
        if (Locale.getDefault().language.startsWith("de")) de else en

    suspend fun sendEmail(
        rawHost: String,
        port: Int,
        fromEmail: String,
        fromName: String,
        toEmail: String,
        subject: String,
        body: String,
        auth: ImapAuth,
        requestReadReceipt: Boolean = false,
        htmlBody: String? = null,
        attachments: List<SmtpAttachment> = emptyList(),
        ccEmail: String = "",
        bccEmail: String = "",
        inReplyTo: String? = null,
        references: String? = null
    ): Result<SentEmailPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val host = UrlValidator.validatePublicHost(rawHost).getOrThrow()
            require(port in 1..65535) { tr("Ungültiger SMTP-Port: $port", "Invalid SMTP port: $port") }

            val cleanFrom = sanitizeEmailAddress(fromEmail)
            val toRecipients = parseRecipients(toEmail)
            val ccRecipients = parseRecipients(ccEmail)
            val bccRecipients = parseRecipients(bccEmail)
            val allEnvelopeRecipients = (toRecipients + ccRecipients + bccRecipients)
                .distinctBy { it.lowercase(Locale.ROOT) }
            val cleanName = sanitizeHeaderValue(fromName)
            val cleanSubject = sanitizeHeaderValue(subject).ifBlank {
                tr("(Kein Betreff)", "(No subject)")
            }
            require(isValidEmailAddress(cleanFrom)) { tr("Ungültige Absender-Adresse.", "Invalid sender address.") }
            require(allEnvelopeRecipients.isNotEmpty() && allEnvelopeRecipients.all { isValidEmailAddress(it) }) {
                tr("Ungültige Empfänger-Adresse.", "Invalid recipient address.")
            }

            val safeAddr = InetAddress.getAllByName(host)
                .firstOrNull { !UrlValidator.isPrivateOrReserved(it) }
                ?: throw UnknownHostException(
                    tr("SMTP-Server-Adresse ist aus Sicherheitsgründen blockiert.", "SMTP server address is blocked for security reasons.")
                )

            val domain = cleanFrom.substringAfter("@", "mailis.local").ifBlank { "mailis.local" }
            val messageId = "<${UUID.randomUUID()}@$domain>"

            val rawRfc5322 = buildRfc5322Message(
                fromEmail = cleanFrom,
                fromName = cleanName,
                toEmail = toRecipients.joinToString(", "),
                ccEmail = ccRecipients.joinToString(", "),
                subject = cleanSubject,
                body = body,
                requestReadReceipt = requestReadReceipt,
                htmlBody = htmlBody,
                attachments = attachments,
                inReplyTo = inReplyTo,
                references = references,
                messageIdOverride = messageId,
                applyDotStuffing = false
            )
            val smtpDataBody = dotStuff(rawRfc5322)

            var plainSocket: Socket? = null
            var tlsSocket: SSLSocket? = null
            try {
                plainSocket = Socket().apply {
                    connect(InetSocketAddress(safeAddr, port), CONNECT_TIMEOUT_MS)
                    soTimeout = SO_TIMEOUT_MS
                }

                val useImplicitTls = port == 465
                var reader: BufferedReader
                var writer: BufferedWriter

                if (useImplicitTls) {
                    tlsSocket = wrapWithVerifiedTls(plainSocket, host, port)
                    reader = BufferedReader(InputStreamReader(tlsSocket.inputStream, Charsets.UTF_8))
                    writer = BufferedWriter(OutputStreamWriter(tlsSocket.outputStream, Charsets.UTF_8))
                    expectCode(readResponse(reader), 220, tr("SMTP-Begrüßung fehlgeschlagen", "SMTP greeting failed"))
                    val ehlo = sendCommand(writer, reader, "EHLO mailis.local")
                    expectCode(ehlo, 250, tr("EHLO fehlgeschlagen", "EHLO failed"))
                } else {
                    reader = BufferedReader(InputStreamReader(plainSocket.inputStream, Charsets.UTF_8))
                    writer = BufferedWriter(OutputStreamWriter(plainSocket.outputStream, Charsets.UTF_8))
                    expectCode(readResponse(reader), 220, tr("SMTP-Begrüßung fehlgeschlagen", "SMTP greeting failed"))
                    val ehlo1 = sendCommand(writer, reader, "EHLO mailis.local")
                    expectCode(ehlo1, 250, tr("EHLO fehlgeschlagen", "EHLO failed"))
                    if (!ehlo1.text.contains("STARTTLS", ignoreCase = true)) {
                        throw IllegalStateException(
                            tr(
                                "SMTP-Server unterstützt kein STARTTLS — unverschlüsselter Versand wird blockiert.",
                                "SMTP server does not support STARTTLS — unencrypted sending is blocked."
                            )
                        )
                    }
                    expectCode(sendCommand(writer, reader, "STARTTLS"), 220, tr("STARTTLS fehlgeschlagen", "STARTTLS failed"))
                    tlsSocket = wrapWithVerifiedTls(plainSocket, host, port)
                    reader = BufferedReader(InputStreamReader(tlsSocket.inputStream, Charsets.UTF_8))
                    writer = BufferedWriter(OutputStreamWriter(tlsSocket.outputStream, Charsets.UTF_8))
                    expectCode(
                        sendCommand(writer, reader, "EHLO mailis.local"),
                        250,
                        tr("EHLO nach STARTTLS fehlgeschlagen", "EHLO after STARTTLS failed")
                    )
                }

                authenticate(writer, reader, cleanFrom, auth)

                expectCode(sendCommand(writer, reader, "MAIL FROM:<$cleanFrom>"), 250, tr("Absender abgelehnt", "Sender rejected"))
                allEnvelopeRecipients.forEach { rcpt ->
                    expectCode(sendCommand(writer, reader, "RCPT TO:<$rcpt>"), 250, 251, tr("Empfänger abgelehnt", "Recipient rejected"))
                }
                expectCode(sendCommand(writer, reader, "DATA"), 354, tr("DATA-Befehl abgelehnt", "DATA command rejected"))

                writer.write(smtpDataBody)
                writer.write("\r\n.\r\n")
                writer.flush()

                expectCode(readResponse(reader), 250, tr("E-Mail wurde vom SMTP-Server abgelehnt", "Email was rejected by SMTP server"))
                runCatching { sendCommand(writer, reader, "QUIT") }
                SentEmailPayload(messageId = messageId, rawRfc5322 = rawRfc5322)
            } finally {
                runCatching { tlsSocket?.close() }
                runCatching { plainSocket?.close() }
            }
        }
    }

    internal fun parseRecipients(raw: String): List<String> =
        raw.split(",", ";")
            .map { sanitizeEmailAddress(it) }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

    private fun wrapWithVerifiedTls(plainSocket: Socket, host: String, port: Int): SSLSocket {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = (factory.createSocket(plainSocket, host, port, true) as SSLSocket).apply {
            val params = sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            params.serverNames = listOf(SNIHostName(host))
            sslParameters = params
            soTimeout = SO_TIMEOUT_MS
            startHandshake()
        }
        val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
        if (!verifier.verify(host, sslSocket.session)) {
            throw SSLPeerUnverifiedException(
                tr("TLS-Zertifikat passt nicht zum SMTP-Host $host.", "TLS certificate does not match SMTP host $host.")
            )
        }
        return sslSocket
    }

    private fun authenticate(
        writer: BufferedWriter,
        reader: BufferedReader,
        email: String,
        auth: ImapAuth
    ) {
        when (auth) {
            is ImapAuth.OAuth2 -> {
                val cleanToken = auth.accessToken.replace("\r", "").replace("\n", "").replace("\u0000", "")
                require(cleanToken.isNotEmpty()) { tr("Kein gültiges OAuth2-Token vorhanden.", "No valid OAuth2 token available.") }
                val sasl = "user=$email\u0001auth=Bearer $cleanToken\u0001\u0001"
                val encoded = Base64.encodeToString(sasl.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val resp = sendCommand(writer, reader, "AUTH XOAUTH2 $encoded")
                if (resp.code == 334) {
                    val errResp = sendCommand(writer, reader, "")
                    throw IllegalStateException(
                        tr("SMTP-OAuth2-Anmeldung fehlgeschlagen (${errResp.code}): ${errResp.text.take(180)}", "SMTP OAuth2 sign-in failed (${errResp.code}): ${errResp.text.take(180)}")
                    )
                }
                expectCode(resp, 235, tr("SMTP-OAuth2-Anmeldung abgelehnt", "SMTP OAuth2 sign-in rejected"))
            }
            is ImapAuth.Password -> {
                val cleanPw = auth.value.replace("\r", "").replace("\n", "").replace("\u0000", "")
                require(cleanPw.isNotEmpty()) { tr("Kein Passwort gespeichert.", "No password stored.") }
                val plainToken = Base64.encodeToString(
                    "\u0000$email\u0000$cleanPw".toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP
                )
                val plainResp = sendCommand(writer, reader, "AUTH PLAIN $plainToken")
                if (plainResp.code == 235) return

                val loginInit = sendCommand(writer, reader, "AUTH LOGIN")
                if (loginInit.code != 334) {
                    throw IllegalStateException(
                        tr("SMTP-Anmeldung abgelehnt: ${plainResp.text.take(160)}", "SMTP sign-in rejected: ${plainResp.text.take(160)}")
                    )
                }
                val userB64 = Base64.encodeToString(email.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                expectCode(sendCommand(writer, reader, userB64), 334, tr("SMTP-Benutzername abgelehnt", "SMTP username rejected"))
                val pwB64 = Base64.encodeToString(cleanPw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                expectCode(sendCommand(writer, reader, pwB64), 235, tr("SMTP-Passwort abgelehnt", "SMTP password rejected"))
            }
        }
    }

    internal fun buildRfc5322Message(
        fromEmail: String,
        fromName: String,
        toEmail: String,
        subject: String,
        body: String,
        requestReadReceipt: Boolean,
        htmlBody: String? = null,
        attachments: List<SmtpAttachment> = emptyList(),
        ccEmail: String = "",
        inReplyTo: String? = null,
        references: String? = null,
        messageIdOverride: String? = null,
        applyDotStuffing: Boolean = true
    ): String {
        val dateFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        val cleanFrom = sanitizeEmailAddress(fromEmail)
        val domain = cleanFrom.substringAfter("@", "mailis.local").ifBlank { "mailis.local" }
        val messageId = messageIdOverride ?: "<${UUID.randomUUID()}@$domain>"
        val fromHeader = if (fromName.isNotBlank() && !fromName.equals(cleanFrom, ignoreCase = true)) {
            "${encodeMimeWord(fromName)} <$cleanFrom>"
        } else {
            "<$cleanFrom>"
        }
        val toList = parseRecipients(toEmail)
        val ccList = parseRecipients(ccEmail)
        val toHeader = toList.joinToString(", ") { "<$it>" }
        val ccHeader = ccList.joinToString(", ") { "<$it>" }

        val encodedPlain = encodeQuotedPrintable(body)
        val encodedHtml = htmlBody?.takeIf { it.isNotBlank() }?.let { encodeQuotedPrintable(it) }

        val rawMessage = buildString {
            append("From: ").append(fromHeader).append("\r\n")
            if (toHeader.isNotBlank()) {
                append("To: ").append(toHeader).append("\r\n")
            }
            if (ccHeader.isNotBlank()) {
                append("Cc: ").append(ccHeader).append("\r\n")
            }
            append("Subject: ").append(encodeMimeWord(subject)).append("\r\n")
            append("Date: ").append(dateFormat.format(Date())).append("\r\n")
            append("Message-ID: ").append(messageId).append("\r\n")
            val cleanInReplyTo = sanitizeMessageIdHeader(inReplyTo)
            if (!cleanInReplyTo.isNullOrBlank()) {
                append("In-Reply-To: ").append(cleanInReplyTo).append("\r\n")
            }
            val cleanRefs = sanitizeReferencesHeader(references, cleanInReplyTo)
            if (!cleanRefs.isNullOrBlank()) {
                append("References: ").append(cleanRefs).append("\r\n")
            }
            if (requestReadReceipt) {
                append("Disposition-Notification-To: <").append(cleanFrom).append(">\r\n")
            }
            append("MIME-Version: 1.0\r\n")

            if (attachments.isEmpty()) {
                if (encodedHtml == null) {
                    append("Content-Type: text/plain; charset=UTF-8\r\n")
                    append("Content-Transfer-Encoding: quoted-printable\r\n")
                    append("\r\n")
                    append(encodedPlain)
                } else {
                    val altBoundary = "mailis_alt_${UUID.randomUUID().toString().replace("-", "")}"
                    append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n")
                    append("\r\n")
                    appendAlternativeParts(altBoundary, encodedPlain, encodedHtml)
                    append("--$altBoundary--")
                }
            } else {
                val mixBoundary = "mailis_mix_${UUID.randomUUID().toString().replace("-", "")}"
                append("Content-Type: multipart/mixed; boundary=\"$mixBoundary\"\r\n")
                append("\r\n")
                append("--$mixBoundary\r\n")
                if (encodedHtml == null) {
                    append("Content-Type: text/plain; charset=UTF-8\r\n")
                    append("Content-Transfer-Encoding: quoted-printable\r\n")
                    append("\r\n")
                    append(encodedPlain).append("\r\n")
                } else {
                    val altBoundary = "mailis_alt_${UUID.randomUUID().toString().replace("-", "")}"
                    append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n")
                    append("\r\n")
                    appendAlternativeParts(altBoundary, encodedPlain, encodedHtml)
                    append("--$altBoundary--\r\n")
                }
                attachments.forEach { att ->
                    val safeFilename = sanitizeFilename(att.filename)
                    val safeMime = sanitizeMimeType(att.mimeType)
                    val encodedName = encodeMimeWord(safeFilename)
                    append("--$mixBoundary\r\n")
                    append("Content-Type: $safeMime; name=\"$encodedName\"\r\n")
                    append("Content-Disposition: attachment; filename=\"$encodedName\"\r\n")
                    append("Content-Transfer-Encoding: base64\r\n")
                    append("\r\n")
                    append(encodeBase64Wrapped(att.bytes)).append("\r\n")
                }
                append("--$mixBoundary--")
            }
        }
        return if (applyDotStuffing) dotStuff(rawMessage) else rawMessage
    }

    private fun StringBuilder.appendAlternativeParts(
        boundary: String,
        plainBody: String,
        htmlBody: String
    ) {
        append("--$boundary\r\n")
        append("Content-Type: text/plain; charset=UTF-8\r\n")
        append("Content-Transfer-Encoding: quoted-printable\r\n")
        append("\r\n")
        append(plainBody).append("\r\n")
        append("--$boundary\r\n")
        append("Content-Type: text/html; charset=UTF-8\r\n")
        append("Content-Transfer-Encoding: quoted-printable\r\n")
        append("\r\n")
        append(htmlBody).append("\r\n")
    }

    /**
     * RFC 2045 Quoted-Printable encoder with 76-char soft line wrapping.
     * Guarantees every SMTP line stays well below the RFC 5322 998-character limit.
     */
    internal fun encodeQuotedPrintable(raw: String): String {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        val sb = StringBuilder(normalized.length + 64)
        val lines = normalized.split("\n")
        lines.forEachIndexed { lineIdx, line ->
            val bytes = line.toByteArray(Charsets.UTF_8)
            var col = 0
            for (i in bytes.indices) {
                val b = bytes[i].toInt() and 0xFF
                val isLastByte = i == bytes.lastIndex
                val mustEncode = when {
                    b == '='.code -> true
                    (b == ' '.code || b == '\t'.code) && isLastByte -> true
                    b in 33..126 || b == ' '.code || b == '\t'.code -> false
                    else -> true
                }
                val token = if (mustEncode) {
                    "=%02X".format(Locale.US, b)
                } else {
                    b.toChar().toString()
                }
                if (col + token.length > 75) {
                    sb.append("=\r\n")
                    col = 0
                }
                sb.append(token)
                col += token.length
            }
            if (lineIdx < lines.lastIndex) {
                sb.append("\r\n")
            }
        }
        return sb.toString()
    }

    private fun dotStuff(raw: String): String =
        raw.replace("\r\n", "\n")
            .replace("\r", "\n")
            .split("\n")
            .joinToString("\r\n") { line ->
                if (line.startsWith(".")) ".$line" else line
            }

    private fun encodeBase64Wrapped(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val raw = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return raw.chunked(76).joinToString("\r\n")
    }

    private fun encodeMimeWord(value: String): String {
        val asciiOnly = value.all { it.code in 32..126 && it != '"' }
        if (asciiOnly) return value
        val b64 = Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "=?UTF-8?B?$b64?="
    }

    private fun sanitizeHeaderValue(value: String): String =
        value.replace("\r", "").replace("\n", "").replace("\u0000", "").trim()

    private fun sanitizeMessageIdHeader(raw: String?): String? {
        val clean = raw?.let { sanitizeHeaderValue(it) }?.takeIf { it.isNotBlank() } ?: return null
        val wrapped = if (clean.startsWith("<") && clean.endsWith(">")) clean else "<${clean.trim('<', '>')}>"
        return if (wrapped.contains("@") && !wrapped.contains(" ")) wrapped else null
    }

    private fun sanitizeReferencesHeader(references: String?, inReplyTo: String?): String? {
        val ids = mutableListOf<String>()
        if (!references.isNullOrBlank()) {
            Regex("<[^<>\\s]+@[^<>\\s]+>").findAll(sanitizeHeaderValue(references)).forEach {
                ids.add(it.value)
            }
        }
        if (!inReplyTo.isNullOrBlank() && ids.none { it.equals(inReplyTo, ignoreCase = true) }) {
            ids.add(inReplyTo)
        }
        return ids.takeLast(10).takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    internal fun isValidEmailAddress(email: String): Boolean =
        email.length in 3..254 && !email.contains("..") && STRICT_EMAIL_REGEX.matches(email)

    internal fun sanitizeEmailAddress(value: String): String {
        val cleaned = sanitizeHeaderValue(value)
        val extracted = ANGLE_ADDR_REGEX.find(cleaned)?.groupValues?.getOrNull(1)
            ?: cleaned.replace(TRAILING_COMMENT_REGEX, "")
        return extracted.trim().filter { ch ->
            !ch.isWhitespace() && ch.code >= 32 && ch.code != 127 && ch != '<' && ch != '>' && ch != '"'
        }
    }

    private fun sanitizeFilename(name: String): String =
        sanitizeHeaderValue(name)
            .replace("\"", "_")
            .replace("\\", "_")
            .replace("/", "_")
            .ifBlank { tr("anhang.bin", "attachment.bin") }

    private fun sanitizeMimeType(mime: String): String {
        val clean = sanitizeHeaderValue(mime).substringBefore(';').trim()
        return if (Regex("^[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+$").matches(clean)) {
            clean
        } else {
            "application/octet-stream"
        }
    }

    private data class SmtpResponse(val code: Int, val text: String)

    private fun sendCommand(writer: BufferedWriter, reader: BufferedReader, command: String): SmtpResponse {
        writer.write(command)
        writer.write("\r\n")
        writer.flush()
        return readResponse(reader)
    }

    private fun readResponse(reader: BufferedReader): SmtpResponse {
        val sb = StringBuilder()
        var code = -1
        var lines = 0
        while (lines < MAX_RESPONSE_LINES) {
            val line = readBoundedLine(reader) ?: break
            lines++
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
            if (line.length >= 3) {
                code = line.substring(0, 3).toIntOrNull() ?: code
            }
            if (line.length < 4 || line[3] != '-') {
                break
            }
        }
        return SmtpResponse(code, sb.toString())
    }

    private fun readBoundedLine(reader: BufferedReader): String? {
        val sb = StringBuilder()
        var sawChar = false
        while (sb.length < MAX_LINE_CHARS) {
            val c = reader.read()
            if (c == -1) break
            sawChar = true
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        if (!sawChar) return null
        return sb.toString()
    }

    private fun expectCode(resp: SmtpResponse, expected: Int, errorPrefix: String) {
        if (resp.code != expected) {
            throw IllegalStateException("$errorPrefix (SMTP ${resp.code}): ${resp.text.take(180)}")
        }
    }

    private fun expectCode(resp: SmtpResponse, expected1: Int, expected2: Int, errorPrefix: String) {
        if (resp.code != expected1 && resp.code != expected2) {
            throw IllegalStateException("$errorPrefix (SMTP ${resp.code}): ${resp.text.take(180)}")
        }
    }
}
