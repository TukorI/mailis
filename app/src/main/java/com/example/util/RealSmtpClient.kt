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

/**
 * Pure Kotlin / Java SSLSocket SMTP client (100% FLOSS, zero proprietary SDKs).
 * Supports implicit TLS (port 465) and STARTTLS (port 587), AUTH XOAUTH2 (Microsoft/Outlook),
 * AUTH PLAIN, and AUTH LOGIN with strict SNI, TLS hostname verification, and public-IP DNS filtering.
 */
object RealSmtpClient {
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val SO_TIMEOUT_MS = 25_000
    private const val MAX_RESPONSE_LINES = 64

    suspend fun sendEmail(
        rawHost: String,
        port: Int,
        fromEmail: String,
        fromName: String,
        toEmail: String,
        subject: String,
        body: String,
        auth: ImapAuth,
        requestReadReceipt: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val host = UrlValidator.validatePublicHost(rawHost).getOrThrow()
            require(port in 1..65535) { "Ungültiger SMTP-Port: $port" }

            val cleanFrom = sanitizeHeaderValue(fromEmail)
            val cleanTo = sanitizeHeaderValue(toEmail)
            val cleanName = sanitizeHeaderValue(fromName)
            val cleanSubject = sanitizeHeaderValue(subject).ifBlank { "(Kein Betreff)" }
            require(cleanFrom.contains("@")) { "Ungültige Absender-Adresse." }
            require(cleanTo.contains("@")) { "Ungültige Empfänger-Adresse." }

            val safeAddr = InetAddress.getAllByName(host)
                .firstOrNull { !UrlValidator.isPrivateOrReserved(it) }
                ?: throw UnknownHostException("SMTP-Server-Adresse ist aus Sicherheitsgründen blockiert.")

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
                    expectCode(readResponse(reader), 220, "SMTP-Begrüßung fehlgeschlagen")
                    val ehlo = sendCommand(writer, reader, "EHLO mailis.local")
                    expectCode(ehlo, 250, "EHLO fehlgeschlagen")
                } else {
                    reader = BufferedReader(InputStreamReader(plainSocket.inputStream, Charsets.UTF_8))
                    writer = BufferedWriter(OutputStreamWriter(plainSocket.outputStream, Charsets.UTF_8))
                    expectCode(readResponse(reader), 220, "SMTP-Begrüßung fehlgeschlagen")
                    val ehlo1 = sendCommand(writer, reader, "EHLO mailis.local")
                    expectCode(ehlo1, 250, "EHLO fehlgeschlagen")
                    if (!ehlo1.text.contains("STARTTLS", ignoreCase = true)) {
                        throw IllegalStateException("SMTP-Server unterstützt kein STARTTLS — unverschlüsselter Versand wird blockiert.")
                    }
                    expectCode(sendCommand(writer, reader, "STARTTLS"), 220, "STARTTLS fehlgeschlagen")
                    tlsSocket = wrapWithVerifiedTls(plainSocket, host, port)
                    reader = BufferedReader(InputStreamReader(tlsSocket.inputStream, Charsets.UTF_8))
                    writer = BufferedWriter(OutputStreamWriter(tlsSocket.outputStream, Charsets.UTF_8))
                    expectCode(sendCommand(writer, reader, "EHLO mailis.local"), 250, "EHLO nach STARTTLS fehlgeschlagen")
                }

                // Authenticate over the verified TLS channel
                authenticate(writer, reader, cleanFrom, auth)

                // Envelope & message data
                expectCode(sendCommand(writer, reader, "MAIL FROM:<$cleanFrom>"), 250, "Absender abgelehnt")
                expectCode(sendCommand(writer, reader, "RCPT TO:<$cleanTo>"), 250, 251, "Empfänger abgelehnt")
                expectCode(sendCommand(writer, reader, "DATA"), 354, "DATA-Befehl abgelehnt")

                val rfc5322 = buildRfc5322Message(
                    fromEmail = cleanFrom,
                    fromName = cleanName,
                    toEmail = cleanTo,
                    subject = cleanSubject,
                    body = body,
                    requestReadReceipt = requestReadReceipt
                )
                writer.write(rfc5322)
                writer.write("\r\n.\r\n")
                writer.flush()

                expectCode(readResponse(reader), 250, "E-Mail wurde vom SMTP-Server abgelehnt")
                runCatching { sendCommand(writer, reader, "QUIT") }
                Unit
            } finally {
                runCatching { tlsSocket?.close() }
                runCatching { plainSocket?.close() }
            }
        }
    }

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
            throw SSLPeerUnverifiedException("TLS-Zertifikat passt nicht zum SMTP-Host $host.")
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
                require(cleanToken.isNotEmpty()) { "Kein gültiges OAuth2-Token vorhanden." }
                val sasl = "user=$email\u0001auth=Bearer $cleanToken\u0001\u0001"
                val encoded = Base64.encodeToString(sasl.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val resp = sendCommand(writer, reader, "AUTH XOAUTH2 $encoded")
                if (resp.code == 334) {
                    val errResp = sendCommand(writer, reader, "")
                    throw IllegalStateException("SMTP-OAuth2-Anmeldung fehlgeschlagen (${errResp.code}): ${errResp.text.take(180)}")
                }
                expectCode(resp, 235, "SMTP-OAuth2-Anmeldung abgelehnt")
            }
            is ImapAuth.Password -> {
                val cleanPw = auth.value.replace("\r", "").replace("\n", "").replace("\u0000", "")
                require(cleanPw.isNotEmpty()) { "Kein Passwort gespeichert." }
                val plainToken = Base64.encodeToString(
                    "\u0000$email\u0000$cleanPw".toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP
                )
                val plainResp = sendCommand(writer, reader, "AUTH PLAIN $plainToken")
                if (plainResp.code == 235) return

                // Fallback to AUTH LOGIN for servers that disable AUTH PLAIN
                val loginInit = sendCommand(writer, reader, "AUTH LOGIN")
                if (loginInit.code != 334) {
                    throw IllegalStateException("SMTP-Anmeldung abgelehnt: ${plainResp.text.take(160)}")
                }
                val userB64 = Base64.encodeToString(email.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                expectCode(sendCommand(writer, reader, userB64), 334, "SMTP-Benutzername abgelehnt")
                val pwB64 = Base64.encodeToString(cleanPw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                expectCode(sendCommand(writer, reader, pwB64), 235, "SMTP-Passwort abgelehnt")
            }
        }
    }

    internal fun buildRfc5322Message(
        fromEmail: String,
        fromName: String,
        toEmail: String,
        subject: String,
        body: String,
        requestReadReceipt: Boolean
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

        val normalizedBody = body
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split("\n")
            .joinToString("\r\n") { line ->
                // RFC 5321 Section 4.5.2 dot-stuffing
                if (line.startsWith(".")) ".$line" else line
            }

        return buildString {
            append("From: ").append(fromHeader).append("\r\n")
            append("To: <").append(toEmail).append(">\r\n")
            append("Subject: ").append(encodeMimeWord(subject)).append("\r\n")
            append("Date: ").append(dateFormat.format(Date())).append("\r\n")
            append("Message-ID: ").append(messageId).append("\r\n")
            if (requestReadReceipt) {
                append("Disposition-Notification-To: <").append(fromEmail).append(">\r\n")
            }
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("Content-Transfer-Encoding: 8bit\r\n")
            append("\r\n")
            append(normalizedBody)
        }
    }

    private fun encodeMimeWord(value: String): String {
        val asciiOnly = value.all { it.code in 32..126 }
        if (asciiOnly) return value
        val b64 = Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "=?UTF-8?B?$b64?="
    }

    private fun sanitizeHeaderValue(value: String): String =
        value.replace("\r", "").replace("\n", "").replace("\u0000", "").trim()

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
            val line = reader.readLine() ?: break
            lines++
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
            if (line.length >= 3) {
                code = line.substring(0, 3).toIntOrNull() ?: code
            }
            // Multi-line SMTP response continues while 4th char is '-'
            if (line.length < 4 || line[3] != '-') {
                break
            }
        }
        return SmtpResponse(code, sb.toString())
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
