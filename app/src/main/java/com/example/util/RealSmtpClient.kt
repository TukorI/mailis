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

/**
 * Pure Kotlin / Java SSLSocket SMTP client (100% FLOSS, zero proprietary SDKs).
 * Supports implicit TLS (port 465) and STARTTLS (port 587), AUTH XOAUTH2 (Microsoft/Outlook),
 * AUTH PLAIN, AUTH LOGIN, multiple recipients, MIME multipart/alternative, and MIME attachments.
 */
object RealSmtpClient {
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val SO_TIMEOUT_MS = 35_000
    private const val MAX_RESPONSE_LINES = 64
    private const val MAX_LINE_CHARS = 16_384
    private val STRICT_EMAIL_REGEX = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+$")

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
        attachments: List<SmtpAttachment> = emptyList()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val host = UrlValidator.validatePublicHost(rawHost).getOrThrow()
            require(port in 1..65535) { tr("Ungültiger SMTP-Port: $port", "Invalid SMTP port: $port") }

            val cleanFrom = sanitizeEmailAddress(fromEmail)
            val recipients = parseRecipients(toEmail)
            val cleanName = sanitizeHeaderValue(fromName)
            val cleanSubject = sanitizeHeaderValue(subject).ifBlank {
                tr("(Kein Betreff)", "(No subject)")
            }
            require(isValidEmailAddress(cleanFrom)) { tr("Ungültige Absender-Adresse.", "Invalid sender address.") }
            require(recipients.isNotEmpty() && recipients.all { isValidEmailAddress(it) }) {
                tr("Ungültige Empfänger-Adresse.", "Invalid recipient address.")
            }

            val safeAddr = InetAddress.getAllByName(host)
                .firstOrNull { !UrlValidator.isPrivateOrReserved(it) }
                ?: throw UnknownHostException(
                    tr("SMTP-Server-Adresse ist aus Sicherheitsgründen blockiert.", "SMTP server address is blocked for security reasons.")
                )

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
                recipients.forEach { rcpt ->
                    expectCode(sendCommand(writer, reader, "RCPT TO:<$rcpt>"), 250, 251, tr("Empfänger abgelehnt", "Recipient rejected"))
                }
                expectCode(sendCommand(writer, reader, "DATA"), 354, tr("DATA-Befehl abgelehnt", "DATA command rejected"))

                val rfc5322 = buildRfc5322Message(
                    fromEmail = cleanFrom,
                    fromName = cleanName,
                    toEmail = recipients.joinToString(", "),
                    subject = cleanSubject,
                    body = body,
                    requestReadReceipt = requestReadReceipt,
                    htmlBody = htmlBody,
                    attachments = attachments
                )
                writer.write(rfc5322)
                writer.write("\r\n.\r\n")
                writer.flush()

                expectCode(readResponse(reader), 250, tr("E-Mail wurde vom SMTP-Server abgelehnt", "Email was rejected by SMTP server"))
                runCatching { sendCommand(writer, reader, "QUIT") }
                Unit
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
        attachments: List<SmtpAttachment> = emptyList()
    ): String {
        val dateFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        val domain = fromEmail.substringAfter("@", "mailis.local").ifBlank { "mailis.local" }
        val messageId = "<${UUID.randomUUID()}@$domain>"
        val fromHeader = if (fromName.isNotBlank() && !fromName.equals(fromEmail, ignoreCase = true)) {
            "${encodeMimeWord(fromName)} <$fromEmail>"
        } else {
            "<$fromEmail>"
        }
        val toHeader = parseRecipients(toEmail).joinToString(", ") { "<$it>" }

        val normalizedPlain = dotStuff(body)
        val normalizedHtml = htmlBody?.takeIf { it.isNotBlank() }?.let { dotStuff(it) }

        return buildString {
            append("From: ").append(fromHeader).append("\r\n")
            append("To: ").append(toHeader).append("\r\n")
            append("Subject: ").append(encodeMimeWord(subject)).append("\r\n")
            append("Date: ").append(dateFormat.format(Date())).append("\r\n")
            append("Message-ID: ").append(messageId).append("\r\n")
            if (requestReadReceipt) {
                append("Disposition-Notification-To: <").append(fromEmail).append(">\r\n")
            }
            append("MIME-Version: 1.0\r\n")

            if (attachments.isEmpty()) {
                if (normalizedHtml == null) {
                    append("Content-Type: text/plain; charset=UTF-8\r\n")
                    append("Content-Transfer-Encoding: 8bit\r\n")
                    append("\r\n")
                    append(normalizedPlain)
                } else {
                    val altBoundary = "mailis_alt_${UUID.randomUUID().toString().replace("-", "")}"
                    append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n")
                    append("\r\n")
                    appendAlternativeParts(altBoundary, normalizedPlain, normalizedHtml)
                    append("--$altBoundary--")
                }
            } else {
                val mixBoundary = "mailis_mix_${UUID.randomUUID().toString().replace("-", "")}"
                append("Content-Type: multipart/mixed; boundary=\"$mixBoundary\"\r\n")
                append("\r\n")
                append("--$mixBoundary\r\n")
                if (normalizedHtml == null) {
                    append("Content-Type: text/plain; charset=UTF-8\r\n")
                    append("Content-Transfer-Encoding: 8bit\r\n")
                    append("\r\n")
                    append(normalizedPlain).append("\r\n")
                } else {
                    val altBoundary = "mailis_alt_${UUID.randomUUID().toString().replace("-", "")}"
                    append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n")
                    append("\r\n")
                    appendAlternativeParts(altBoundary, normalizedPlain, normalizedHtml)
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
    }

    private fun StringBuilder.appendAlternativeParts(
        boundary: String,
        plainBody: String,
        htmlBody: String
    ) {
        append("--$boundary\r\n")
        append("Content-Type: text/plain; charset=UTF-8\r\n")
        append("Content-Transfer-Encoding: 8bit\r\n")
        append("\r\n")
        append(plainBody).append("\r\n")
        append("--$boundary\r\n")
        append("Content-Type: text/html; charset=UTF-8\r\n")
        append("Content-Transfer-Encoding: 8bit\r\n")
        append("\r\n")
        append(htmlBody).append("\r\n")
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

    internal fun isValidEmailAddress(email: String): Boolean =
        email.length in 3..254 && !email.contains("..") && STRICT_EMAIL_REGEX.matches(email)

    private fun sanitizeEmailAddress(value: String): String =
        sanitizeHeaderValue(value).filter { ch ->
            !ch.isWhitespace() && ch.code >= 32 && ch.code != 127 && ch != '<' && ch != '>' && ch != '"'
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
