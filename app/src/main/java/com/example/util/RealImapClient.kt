package com.example.util

import android.util.Base64
import com.example.data.AttachmentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class FetchedEmail(
    val serverUid: Long,
    val folder: String,
    val senderName: String,
    val senderEmail: String,
    val recipient: String,
    val cc: String = "",
    val subject: String,
    val body: String,
    val timestamp: Long,
    val isRead: Boolean,
    val isStarred: Boolean,
    val hasAttachments: Boolean,
    val attachments: List<AttachmentItem> = emptyList(),
    val requestReadReceipt: Boolean = false,
    val bodyHtml: String? = null,
    val messageIdHeader: String? = null,
    val inReplyTo: String? = null,
    val referencesHeader: String? = null
)

data class FolderFetchResult(
    val emails: List<FetchedEmail>,
    val mailboxExists: Boolean,
    val totalOnServer: Int,
    val fetchedFromStart: Boolean
)

sealed class ImapAuth {
    data class Password(val value: String) : ImapAuth()
    data class OAuth2(val accessToken: String) : ImapAuth()
}

/**
 * Pure Kotlin / Java SSLSocket IMAP4rev1 TLS client (100% FLOSS, zero third-party deps).
 * Enforces public-IP DNS filtering, SNI, strict TLS hostname verification, bounded reads,
 * RFC 3501 Modified UTF-7 folder matching, BODYSTRUCTURE attachment metadata, on-demand
 * attachment downloads, IMAP APPEND, and proper IMAP string quoting.
 */
object RealImapClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val SO_TIMEOUT_MS = 25_000
    const val DEFAULT_FETCH_LIMIT = 25
    private const val MAX_LINE_BYTES = 65_536
    private const val MAX_LITERAL_BYTES = 320 * 1024
    private const val MAX_DRAIN_LITERAL_BYTES = 2 * 1024 * 1024
    private const val MAX_ATTACHMENT_DOWNLOAD_BYTES = 16 * 1024 * 1024
    private const val MAX_RESPONSE_LINES = 500
    private const val MAX_TEXT_FETCH_BYTES = 256 * 1024

    private fun tr(de: String, en: String): String =
        if (Locale.getDefault().language.startsWith("de")) de else en

    private val DATE_FORMATS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "dd MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "d MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss z",
        "EEE, d MMM yyyy HH:mm Z",
        "dd-MMM-yyyy HH:mm:ss Z",
        "d-MMM-yyyy HH:mm:ss Z"
    )

    suspend fun verifyLogin(
        rawHost: String,
        port: Int = 993,
        email: String,
        password: String
    ): Result<Unit> = verifyLogin(rawHost, port, email, ImapAuth.Password(password))

    suspend fun verifyLogin(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            withAuthenticatedSession(rawHost, port, email, auth) { _, _ -> }
        }
    }

    suspend fun fetchFolder(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        logicalFolder: String = "INBOX",
        fetchLimit: Int = DEFAULT_FETCH_LIMIT
    ): Result<FolderFetchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val safeLimit = fetchLimit.coerceIn(1, 200)
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val remoteMailbox = resolveRemoteMailbox(session, logicalFolder)
                    ?: return@withAuthenticatedSession FolderFetchResult(
                        emails = emptyList(),
                        mailboxExists = false,
                        totalOnServer = 0,
                        fetchedFromStart = true
                    )

                val exists = selectMailbox(session, remoteMailbox)
                    ?: return@withAuthenticatedSession FolderFetchResult(
                        emails = emptyList(),
                        mailboxExists = false,
                        totalOnServer = 0,
                        fetchedFromStart = false
                    )
                if (exists <= 0) {
                    return@withAuthenticatedSession FolderFetchResult(
                        emails = emptyList(),
                        mailboxExists = true,
                        totalOnServer = 0,
                        fetchedFromStart = true
                    )
                }

                val startSeq = maxOf(1, exists - safeLimit + 1)
                val tag = session.nextTag()
                session.send("$tag FETCH $startSeq:$exists (UID FLAGS INTERNALDATE BODYSTRUCTURE BODY.PEEK[]<0.$MAX_TEXT_FETCH_BYTES>)")
                val fetched = parseFetchResponses(session, tag, logicalFolder, email)
                    .sortedByDescending { it.timestamp }
                FolderFetchResult(
                    emails = fetched,
                    mailboxExists = true,
                    totalOnServer = exists,
                    fetchedFromStart = startSeq == 1
                )
            }
        }
    }

    suspend fun fetchMessageByUid(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        logicalFolder: String = "INBOX",
        uid: Long
    ): Result<FetchedEmail?> = withContext(Dispatchers.IO) {
        runCatching {
            if (uid <= 0L) return@runCatching null
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val remoteMailbox = resolveRemoteMailbox(session, logicalFolder)
                    ?: return@withAuthenticatedSession null
                val exists = selectMailbox(session, remoteMailbox) ?: 0
                if (exists <= 0) return@withAuthenticatedSession null
                val tag = session.nextTag()
                session.send("$tag UID FETCH $uid (UID FLAGS INTERNALDATE BODYSTRUCTURE BODY.PEEK[]<0.$MAX_TEXT_FETCH_BYTES>)")
                parseFetchResponses(session, tag, logicalFolder, email).firstOrNull()
            }
        }
    }

    /**
     * Downloads a single MIME attachment part on demand via `UID FETCH <uid> BODY.PEEK[<partId>]`
     * and decodes its Content-Transfer-Encoding (BASE64 / QUOTED-PRINTABLE / raw).
     */
    suspend fun fetchAttachmentBytes(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        logicalFolder: String,
        uid: Long,
        partId: String,
        encoding: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            require(uid > 0L) { tr("Ungültige Server-UID.", "Invalid server UID.") }
            val safePartId = partId.trim()
            require(Regex("^\\d+(?:\\.\\d+)*$").matches(safePartId)) {
                tr("Ungültige Anhangs-Teilekennung.", "Invalid attachment part identifier.")
            }
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val remoteMailbox = resolveRemoteMailbox(session, logicalFolder)
                    ?: throw IllegalStateException(
                        tr("Ordner $logicalFolder auf dem IMAP-Server nicht gefunden.", "Folder $logicalFolder not found on IMAP server.")
                    )
                if (!selectMailboxOk(session, remoteMailbox)) {
                    throw IllegalStateException(
                        tr("Ordner $remoteMailbox konnte nicht geöffnet werden.", "Could not open folder $remoteMailbox.")
                    )
                }
                val tag = session.nextTag()
                session.send("$tag UID FETCH $uid (BODY.PEEK[$safePartId])")
                var rawLiteral: ByteArray? = null
                var lines = 0
                while (lines < MAX_RESPONSE_LINES) {
                    val line = session.readLine() ?: break
                    lines++
                    if (line.startsWith("$tag ")) break
                    val literalMatch = Regex("\\{(\\d+)\\}$").find(line)
                    if (literalMatch != null) {
                        val size = literalMatch.groupValues[1].toIntOrNull() ?: 0
                        rawLiteral = session.readLiteralBytes(size, maxAllowed = MAX_ATTACHMENT_DOWNLOAD_BYTES)
                    }
                }
                val payload = rawLiteral ?: throw IllegalStateException(
                    tr("Anhang konnte vom Server nicht geladen werden.", "Attachment could not be fetched from server.")
                )
                when {
                    encoding.contains("base64", ignoreCase = true) -> {
                        val b64Text = String(payload, Charsets.ISO_8859_1).replace(Regex("\\s+"), "")
                        Base64.decode(b64Text, Base64.DEFAULT)
                    }
                    encoding.contains("quoted-printable", ignoreCase = true) -> {
                        decodeQuotedPrintableBytes(String(payload, Charsets.ISO_8859_1))
                    }
                    else -> payload
                }
            }
        }
    }

    /**
     * Appends a raw RFC 5322 message (e.g. sent email or draft) to a logical IMAP folder via IMAP APPEND.
     * Returns the assigned server UID if the server responds with UIDPLUS `[APPENDUID uidvalidity uid]`.
     */
    suspend fun appendMessage(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        logicalFolder: String,
        rfc5322: String,
        flags: List<String> = listOf("\\Seen")
    ): Result<Long?> = withContext(Dispatchers.IO) {
        runCatching {
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val remoteMailbox = resolveRemoteMailbox(session, logicalFolder)
                    ?: return@withAuthenticatedSession null
                val bytes = rfc5322.toByteArray(Charsets.UTF_8)
                val flagClause = if (flags.isNotEmpty()) "(${flags.joinToString(" ")}) " else ""
                val tag = session.nextTag()
                session.send("$tag APPEND ${quoteImap(remoteMailbox)} $flagClause{${bytes.size}}")

                var ready = false
                var lines = 0
                while (lines < 32) {
                    val line = session.readLine() ?: break
                    lines++
                    if (line.startsWith("+")) {
                        ready = true
                        break
                    }
                    if (line.startsWith("$tag ")) {
                        throw IllegalStateException(
                            tr("IMAP APPEND abgelehnt: $line", "IMAP APPEND rejected: $line")
                        )
                    }
                }
                if (!ready) {
                    throw IllegalStateException(
                        tr("IMAP-Server hat APPEND nicht bestätigt.", "IMAP server did not acknowledge APPEND.")
                    )
                }

                session.sendRawBytes(bytes)
                session.send("")
                val (ok, responseLine) = readUntilTaggedOk(session, tag)
                if (!ok) {
                    throw IllegalStateException(
                        tr("IMAP APPEND fehlgeschlagen: $responseLine", "IMAP APPEND failed: $responseLine")
                    )
                }
                Regex("\\[APPENDUID\\s+\\d+\\s+(\\d+)\\]", RegexOption.IGNORE_CASE)
                    .find(responseLine)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toLongOrNull()
            }
        }
    }

    suspend fun setFlag(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        logicalFolder: String,
        uid: Long,
        flag: String,
        add: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(uid > 0L) { tr("Ungültige Server-UID.", "Invalid server UID.") }
            require(flag == "\\Seen" || flag == "\\Flagged") {
                tr("Nicht unterstütztes IMAP-Flag.", "Unsupported IMAP flag.")
            }
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val remoteMailbox = resolveRemoteMailbox(session, logicalFolder)
                    ?: throw IllegalStateException(
                        tr("Ordner $logicalFolder auf dem IMAP-Server nicht gefunden.", "Folder $logicalFolder not found on IMAP server.")
                    )
                if (!selectMailboxOk(session, remoteMailbox)) {
                    throw IllegalStateException(
                        tr("Ordner $remoteMailbox konnte nicht geöffnet werden.", "Could not open folder $remoteMailbox.")
                    )
                }
                val op = if (add) "+FLAGS.SILENT" else "-FLAGS.SILENT"
                executeTaggedCommand(
                    session,
                    "UID STORE $uid $op ($flag)",
                    tr("Flag-Änderung fehlgeschlagen", "Updating flag failed")
                )
            }
        }
    }

    /**
     * Moves or permanently deletes a message by UID on IMAP.
     * Returns the new destination UID if the server responds with `[COPYUID ...]`, else null.
     */
    suspend fun moveOrDeleteMessage(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        sourceLogicalFolder: String,
        uid: Long,
        targetLogicalFolder: String?
    ): Result<Long?> = withContext(Dispatchers.IO) {
        runCatching {
            require(uid > 0L) { tr("Ungültige Server-UID.", "Invalid server UID.") }
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val sourceMailbox = resolveRemoteMailbox(session, sourceLogicalFolder)
                    ?: throw IllegalStateException(
                        tr("Quellordner $sourceLogicalFolder nicht gefunden.", "Source folder $sourceLogicalFolder not found.")
                    )
                if (!selectMailboxOk(session, sourceMailbox)) {
                    throw IllegalStateException(
                        tr("Ordner $sourceMailbox konnte nicht geöffnet werden.", "Could not open folder $sourceMailbox.")
                    )
                }

                if (targetLogicalFolder == null) {
                    executeTaggedCommand(session, "UID STORE $uid +FLAGS.SILENT (\\Deleted)", tr("Löschen markieren fehlgeschlagen", "Marking as deleted failed"))
                    executeTaggedCommand(session, "EXPUNGE", tr("Endgültiges Löschen fehlgeschlagen", "Permanent deletion failed"))
                    null
                } else {
                    val targetMailbox = resolveRemoteMailbox(session, targetLogicalFolder)
                        ?: throw IllegalStateException(
                            tr("Zielordner $targetLogicalFolder auf dem IMAP-Server nicht gefunden.", "Target folder $targetLogicalFolder not found on IMAP server.")
                        )
                    if (targetMailbox.equals(sourceMailbox, ignoreCase = true)) return@withAuthenticatedSession uid

                    val moveTag = session.nextTag()
                    session.send("$moveTag UID MOVE $uid ${quoteImap(targetMailbox)}")
                    val (movedOk, moveLines) = readUntilTaggedOkAllLines(session, moveTag)
                    if (movedOk) {
                        parseCopyUidDestination(moveLines)
                    } else {
                        val copyTag = session.nextTag()
                        session.send("$copyTag UID COPY $uid ${quoteImap(targetMailbox)}")
                        val (copiedOk, copyLines) = readUntilTaggedOkAllLines(session, copyTag)
                        if (!copiedOk) {
                            val err = copyLines.lastOrNull().orEmpty().take(160)
                            throw IllegalStateException(tr("Kopieren in $targetMailbox fehlgeschlagen: $err", "Copy to $targetMailbox failed: $err"))
                        }
                        executeTaggedCommand(session, "UID STORE $uid +FLAGS.SILENT (\\Deleted)", tr("Als gelöscht markieren fehlgeschlagen", "Marking as deleted failed"))
                        executeTaggedCommand(session, "EXPUNGE", tr("Entfernen aus $sourceMailbox fehlgeschlagen", "Removing from $sourceMailbox failed"))
                        parseCopyUidDestination(copyLines)
                    }
                }
            }
        }
    }

    private fun parseCopyUidDestination(lines: List<String>): Long? {
        val pattern = Regex("\\[COPYUID\\s+\\d+\\s+[^\\s]+\\s+(\\d+)\\]", RegexOption.IGNORE_CASE)
        for (line in lines) {
            val match = pattern.find(line)
            if (match != null) {
                return match.groupValues[1].toLongOrNull()
            }
        }
        return null
    }

    /**
     * Lists non-standard IMAP mailboxes (excluding INBOX, Sent, Drafts, Archive, Trash, and \Noselect).
     * Returns wire mailbox names (Modified UTF-7).
     */
    suspend fun listCustomMailboxes(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                val mailboxes = listAllMailboxes(session)
                val reservedFlags = listOf("\\Sent", "\\Drafts", "\\Archive", "\\Trash", "\\Noselect", "\\All", "\\Junk")
                val reservedNames = listOf(
                    "inbox", "sent", "gesendet", "sent messages", "sent items", "sent mail",
                    "drafts", "draft", "entwürfe", "entwuerfe",
                    "archive", "archiv", "all mail", "alle nachrichten",
                    "trash", "papierkorb", "gelöscht", "deleted", "deleted items", "deleted messages",
                    "junk", "spam"
                )
                mailboxes.filter { (attrs, wireName) ->
                    val decoded = ImapProtocolHelpers.decodeModifiedUtf7(wireName)
                    val leaf = decoded.substringAfterLast('/').substringAfterLast('.').trim().lowercase(Locale.ROOT)
                    val hasReservedFlag = reservedFlags.any { flag -> attrs.contains(flag, ignoreCase = true) }
                    val isGmailContainer = wireName.equals("[Gmail]", ignoreCase = true)
                    !hasReservedFlag && !isGmailContainer && leaf !in reservedNames
                }.map { it.second }.distinct()
            }
        }
    }

    /**
     * Creates a new custom IMAP mailbox using RFC 3501 Modified UTF-7 encoding.
     * Returns the wire mailbox name created on the server.
     */
    suspend fun createMailbox(
        rawHost: String,
        port: Int = 993,
        email: String,
        auth: ImapAuth,
        displayName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = OutboxScheduler.sanitizeFolderName(displayName)
                ?: throw IllegalArgumentException(tr("Ungültiger Ordnername.", "Invalid folder name."))
            val wireName = ImapProtocolHelpers.encodeModifiedUtf7(clean)
            withAuthenticatedSession(rawHost, port, email, auth) { session, _ ->
                executeTaggedCommand(
                    session,
                    "CREATE ${quoteImap(wireName)}",
                    tr("Ordner konnte nicht erstellt werden", "Could not create folder")
                )
                wireName
            }
        }
    }

    private fun <T> withAuthenticatedSession(
        rawHost: String,
        port: Int,
        email: String,
        auth: ImapAuth,
        block: (ImapSession, String) -> T
    ): T {
        val host = UrlValidator.validatePublicHost(rawHost).getOrThrow()
        require(port in 1..65535) { tr("Ungültiger IMAP-Port: $port", "Invalid IMAP port: $port") }
        val cleanEmail = email.trim().replace("\r", "").replace("\n", "").replace("\u0000", "")
        require(cleanEmail.isNotEmpty()) { tr("Bitte E-Mail-Adresse eingeben.", "Please enter an email address.") }

        val safeAddr = InetAddress.getAllByName(host)
            .firstOrNull { !UrlValidator.isPrivateOrReserved(it) }
            ?: throw UnknownHostException(
                tr("Server-Adresse ist aus Sicherheitsgründen blockiert.", "Server address is blocked for security reasons.")
            )

        var plainSocket: Socket? = null
        var sslSocket: SSLSocket? = null
        try {
            plainSocket = Socket().apply {
                connect(InetSocketAddress(safeAddr, port), CONNECT_TIMEOUT_MS)
                soTimeout = SO_TIMEOUT_MS
            }
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            sslSocket = (factory.createSocket(plainSocket, host, port, true) as SSLSocket).apply {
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
                    tr("TLS-Zertifikat passt nicht zum Host $host.", "TLS certificate does not match host $host.")
                )
            }

            val session = ImapSession(
                input = BufferedInputStream(sslSocket.inputStream),
                rawOutput = sslSocket.outputStream,
                writer = BufferedWriter(OutputStreamWriter(sslSocket.outputStream, Charsets.UTF_8))
            )

            val greeting = session.readLine().orEmpty()
            if (!greeting.startsWith("* OK", ignoreCase = true) &&
                !greeting.startsWith("* PREAUTH", ignoreCase = true)
            ) {
                throw IllegalStateException(tr("Unerwartete Antwort vom IMAP-Server.", "Unexpected response from IMAP server."))
            }

            val loginTag = session.nextTag()
            when (auth) {
                is ImapAuth.Password -> {
                    val cleanPassword = auth.value.replace("\r", "").replace("\n", "").replace("\u0000", "")
                    require(cleanPassword.isNotEmpty()) { tr("Bitte Passwort eingeben.", "Please enter password.") }
                    session.send("$loginTag LOGIN ${quoteImap(cleanEmail)} ${quoteImap(cleanPassword)}")
                }
                is ImapAuth.OAuth2 -> {
                    val cleanToken = auth.accessToken.replace("\r", "").replace("\n", "").replace("\u0000", "")
                    require(cleanToken.isNotEmpty()) { tr("Kein gültiges OAuth2-Token vorhanden.", "No valid OAuth2 token available.") }
                    val sasl = "user=$cleanEmail\u0001auth=Bearer $cleanToken\u0001\u0001"
                    val encoded = Base64.encodeToString(sasl.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    session.send("$loginTag AUTHENTICATE XOAUTH2 $encoded")
                }
            }

            var loginOk = false
            var loginError: String? = null
            var lines = 0
            while (lines < MAX_RESPONSE_LINES) {
                val line = session.readLine() ?: break
                lines++
                if (line.startsWith("+")) {
                    session.send("")
                    continue
                }
                if (line.startsWith("$loginTag ")) {
                    if (line.startsWith("$loginTag OK", ignoreCase = true)) {
                        loginOk = true
                    } else {
                        loginError = line.substringAfter(" ", "").trim()
                    }
                    break
                }
            }
            if (!loginOk) {
                val hint = when {
                    auth is ImapAuth.OAuth2 ->
                        tr(
                            "OAuth2-Anmeldung abgelehnt. Bitte in Outlook.com unter Einstellungen → E-Mail → Weiterleitung und IMAP prüfen, ob IMAP aktiviert ist, und erneut anmelden.",
                            "OAuth2 sign-in rejected. Please check Outlook.com Settings → Mail → Forwarding and IMAP to ensure IMAP is enabled, then sign in again."
                        )
                    host.contains("office365", ignoreCase = true) ||
                        host.contains("outlook", ignoreCase = true) ->
                        tr(
                            "Microsoft/Outlook erfordert OAuth2. Bitte über „Mit Microsoft anmelden“ verbinden.",
                            "Microsoft/Outlook requires OAuth2. Please connect via \"Sign in with Microsoft\"."
                        )
                    host.contains("gmail", ignoreCase = true) ->
                        tr(
                            "Gmail benötigt ein Google App-Passwort (bei aktivierter 2FA).",
                            "Gmail requires a Google App Password (when 2FA is enabled)."
                        )
                    else ->
                        loginError?.takeIf { it.isNotBlank() } ?: tr(
                            "Anmeldung abgelehnt (Passwort oder IMAP-Zugriff prüfen).",
                            "Sign-in rejected (check password or IMAP access)."
                        )
                }
                throw IllegalStateException(tr("Anmeldung fehlgeschlagen: $hint", "Sign-in failed: $hint"))
            }

            val result = block(session, host)
            runCatching {
                val logoutTag = session.nextTag()
                session.send("$logoutTag LOGOUT")
            }
            return result
        } finally {
            runCatching { sslSocket?.close() }
            runCatching { plainSocket?.close() }
        }
    }

    private fun listAllMailboxes(session: ImapSession): List<Pair<String, String>> {
        val tag = session.nextTag()
        session.send("$tag LIST \"\" \"*\"")
        val mailboxes = mutableListOf<Pair<String, String>>()
        var lines = 0
        while (lines < MAX_RESPONSE_LINES) {
            val line = session.readLine() ?: break
            lines++
            if (line.startsWith("$tag ")) break
            if (line.startsWith("* LIST ", ignoreCase = true)) {
                val attrsEnd = line.indexOf(')')
                val attrs = if (attrsEnd > 0) line.substring(0, attrsEnd + 1) else ""
                val rawName = parseMailboxName(line.substring((attrsEnd + 1).coerceAtLeast(0)))
                if (rawName.isNotBlank()) mailboxes.add(attrs to rawName)
            }
        }
        return mailboxes
    }

    private fun resolveRemoteMailbox(session: ImapSession, logicalFolder: String): String? {
        if (logicalFolder.equals("INBOX", ignoreCase = true)) return "INBOX"

        val mailboxes = listAllMailboxes(session)

        val (specialFlag, fallbacks) = when (logicalFolder.uppercase(Locale.ROOT)) {
            "SENT" -> "\\Sent" to listOf("Sent", "Gesendet", "Sent Messages", "Sent Items", "Sent Mail", "INBOX.Sent", "[Gmail]/Sent Mail", "[Gmail]/Gesendet")
            "DRAFTS" -> "\\Drafts" to listOf("Drafts", "Draft", "Entwürfe", "Entwuerfe", "INBOX.Drafts", "[Gmail]/Drafts", "[Gmail]/Entwürfe")
            "ARCHIVE" -> "\\Archive" to listOf("Archive", "Archiv", "INBOX.Archive", "[Gmail]/All Mail", "[Gmail]/Alle Nachrichten")
            "TRASH" -> "\\Trash" to listOf("Trash", "Papierkorb", "Gelöscht", "Deleted", "Deleted Items", "Deleted Messages", "INBOX.Trash", "[Gmail]/Trash", "[Gmail]/Papierkorb")
            else -> {
                val decodedTarget = ImapProtocolHelpers.decodeModifiedUtf7(logicalFolder)
                return mailboxes.firstOrNull { (_, wireName) ->
                    wireName.equals(logicalFolder, ignoreCase = true) ||
                        ImapProtocolHelpers.decodeModifiedUtf7(wireName).equals(decodedTarget, ignoreCase = true)
                }?.second
            }
        }

        mailboxes.firstOrNull { (attrs, _) -> attrs.contains(specialFlag, ignoreCase = true) }?.let {
            return it.second
        }
        return mailboxes.firstOrNull { (_, wireName) ->
            val decoded = ImapProtocolHelpers.decodeModifiedUtf7(wireName)
            fallbacks.any { fb ->
                wireName.equals(fb, ignoreCase = true) ||
                    wireName.endsWith("/$fb", ignoreCase = true) ||
                    decoded.equals(fb, ignoreCase = true) ||
                    decoded.endsWith("/$fb", ignoreCase = true) ||
                    decoded.endsWith(".$fb", ignoreCase = true)
            }
        }?.second
    }

    private fun parseMailboxName(tail: String): String {
        val trimmed = tail.trim()
        val lastQuoteEnd = trimmed.lastIndexOf('"')
        if (trimmed.endsWith("\"") && lastQuoteEnd > 0) {
            val start = trimmed.lastIndexOf('"', lastQuoteEnd - 1)
            if (start >= 0) return trimmed.substring(start + 1, lastQuoteEnd)
        }
        return trimmed.substringAfterLast(' ').trim('"')
    }

    private fun selectMailbox(session: ImapSession, mailbox: String): Int? {
        val tag = session.nextTag()
        session.send("$tag SELECT ${quoteImap(mailbox)}")
        var exists = 0
        var ok = false
        var lines = 0
        while (lines < MAX_RESPONSE_LINES) {
            val line = session.readLine() ?: break
            lines++
            val existsMatch = Regex("^\\*\\s+(\\d+)\\s+EXISTS$", RegexOption.IGNORE_CASE).find(line)
            if (existsMatch != null) {
                exists = existsMatch.groupValues[1].toIntOrNull() ?: 0
            }
            if (line.startsWith("$tag ")) {
                ok = line.startsWith("$tag OK", ignoreCase = true)
                break
            }
        }
        return if (ok) exists else null
    }

    private fun selectMailboxOk(session: ImapSession, mailbox: String): Boolean {
        val tag = session.nextTag()
        session.send("$tag SELECT ${quoteImap(mailbox)}")
        return readUntilTaggedOk(session, tag).first
    }

    private fun executeTaggedCommand(session: ImapSession, command: String, errorPrefix: String) {
        val tag = session.nextTag()
        session.send("$tag $command")
        val (ok, line) = readUntilTaggedOk(session, tag)
        if (!ok) {
            val fallback = tr("Unbekannter IMAP-Fehler", "Unknown IMAP error")
            throw IllegalStateException("$errorPrefix: ${line.substringAfter(" ", fallback).take(160)}")
        }
    }

    private fun readUntilTaggedOk(session: ImapSession, tag: String): Pair<Boolean, String> {
        var lines = 0
        while (lines < MAX_RESPONSE_LINES) {
            val line = session.readLine() ?: break
            lines++
            if (line.startsWith("$tag ")) {
                return line.startsWith("$tag OK", ignoreCase = true) to line
            }
        }
        return false to ""
    }

    private fun readUntilTaggedOkAllLines(session: ImapSession, tag: String): Pair<Boolean, List<String>> {
        val collected = mutableListOf<String>()
        var lines = 0
        while (lines < MAX_RESPONSE_LINES) {
            val line = session.readLine() ?: break
            lines++
            collected.add(line)
            if (line.startsWith("$tag ")) {
                return line.startsWith("$tag OK", ignoreCase = true) to collected
            }
        }
        return false to collected
    }

    private fun parseFetchResponses(
        session: ImapSession,
        tag: String,
        logicalFolder: String,
        accountEmail: String
    ): List<FetchedEmail> {
        val messages = mutableListOf<FetchedEmail>()
        var inFetch = false
        var uid = 0L
        var isRead = false
        var isStarred = false
        var internalDateRaw = ""
        var structureAttachments = emptyList<AttachmentItem>()
        var headerText = ""
        var bodyRaw = ""
        var rawRfc822 = ""
        var pendingKind = ""

        fun flushCurrent() {
            if (rawRfc822.isNotBlank() && headerText.isBlank()) {
                val normalized = rawRfc822.replace("\r\n", "\n")
                val sep = normalized.indexOf("\n\n")
                if (sep > 0) {
                    headerText = normalized.substring(0, sep)
                    bodyRaw = normalized.substring(sep + 2)
                } else {
                    bodyRaw = normalized
                }
            }
            if (inFetch && (headerText.isNotBlank() || bodyRaw.isNotBlank())) {
                val headers = parseHeaders(headerText)
                val (senderName, senderEmail) = parseAddress(decodeRawHeaderUtf8(headers["from"].orEmpty()))
                val subject = decodeMimeWords(decodeRawHeaderUtf8(headers["subject"].orEmpty()))
                    .ifBlank { tr("(Kein Betreff)", "(No subject)") }
                val recipient = decodeMimeWords(decodeRawHeaderUtf8(headers["to"].orEmpty()))
                    .ifBlank { accountEmail }
                val cc = decodeMimeWords(decodeRawHeaderUtf8(headers["cc"].orEmpty()))
                val contentType = headers["content-type"].orEmpty()
                val rootCte = headers["content-transfer-encoding"].orEmpty()
                val parsedHeaderDate = parseDateOrNull(headers["date"].orEmpty())
                val parsedInternalDate = parseDateOrNull(internalDateRaw)
                val timestamp = parsedHeaderDate ?: parsedInternalDate ?: 0L
                val requestReadReceipt = !headers["disposition-notification-to"].isNullOrBlank()
                val messageIdHeader = headers["message-id"]?.trim()?.takeIf { it.isNotBlank() }
                val inReplyTo = headers["in-reply-to"]?.trim()?.takeIf { it.isNotBlank() }
                val referencesHeader = headers["references"]?.trim()?.takeIf { it.isNotBlank() }

                val parsedMime = extractEmailBodiesAndAttachments(bodyRaw, contentType, rootCte)
                val mergedAttachments = if (structureAttachments.isNotEmpty()) {
                    structureAttachments
                } else {
                    parsedMime.attachments
                }
                val hasAttachments = mergedAttachments.isNotEmpty() ||
                    contentType.contains("multipart/mixed", ignoreCase = true) ||
                    bodyRaw.contains("Content-Disposition: attachment", ignoreCase = true)

                val fallbackUid = if (uid > 0L) uid else (subject + senderEmail + timestamp).hashCode().toLong() and 0x7FFFFFFFL
                messages.add(
                    FetchedEmail(
                        serverUid = fallbackUid,
                        folder = logicalFolder,
                        senderName = senderName.ifBlank {
                            senderEmail.substringBefore("@").ifBlank { tr("Unbekannt", "Unknown") }
                        },
                        senderEmail = senderEmail.ifBlank { tr("unbekannt", "unknown") },
                        recipient = recipient,
                        cc = cc,
                        subject = subject,
                        body = parsedMime.plainBody.ifBlank { tr("(Kein lesbarer Nachrichtentext)", "(No readable message text)") },
                        timestamp = timestamp,
                        isRead = isRead,
                        isStarred = isStarred,
                        hasAttachments = hasAttachments,
                        attachments = mergedAttachments,
                        requestReadReceipt = requestReadReceipt,
                        bodyHtml = parsedMime.htmlBody,
                        messageIdHeader = messageIdHeader,
                        inReplyTo = inReplyTo,
                        referencesHeader = referencesHeader
                    )
                )
            }
            inFetch = false
            uid = 0L
            isRead = false
            isStarred = false
            internalDateRaw = ""
            structureAttachments = emptyList()
            headerText = ""
            bodyRaw = ""
            rawRfc822 = ""
            pendingKind = ""
        }

        var lines = 0
        while (lines < MAX_RESPONSE_LINES * 4) {
            val line = session.readLine() ?: run {
                flushCurrent()
                break
            }
            lines++
            if (line.startsWith("$tag ")) {
                flushCurrent()
                break
            }

            if (line.startsWith("* ") && line.contains(" FETCH ", ignoreCase = true)) {
                flushCurrent()
                inFetch = true
            }

            if (!inFetch) continue

            Regex("\\bUID\\s+(\\d+)", RegexOption.IGNORE_CASE).find(line)?.let {
                uid = it.groupValues[1].toLongOrNull() ?: uid
            }
            Regex("\\bFLAGS\\s*\\(([^)]*)\\)", RegexOption.IGNORE_CASE).find(line)?.let {
                val flags = it.groupValues[1]
                isRead = flags.contains("\\Seen", ignoreCase = true)
                isStarred = flags.contains("\\Flagged", ignoreCase = true)
            }
            Regex("\\bINTERNALDATE\\s+\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.let {
                internalDateRaw = it.groupValues[1]
            }
            if (line.contains("BODYSTRUCTURE", ignoreCase = true)) {
                val parsed = ImapProtocolHelpers.parseBodyStructureAttachments(
                    fetchLine = line,
                    defaultAttachmentName = tr("Anhang", "Attachment")
                )
                if (parsed.isNotEmpty()) {
                    structureAttachments = parsed
                }
            }

            val literalMatch = Regex("\\{(\\d+)\\}$").find(line)
            if (literalMatch != null) {
                val size = literalMatch.groupValues[1].toIntOrNull() ?: 0
                val data = session.readLiteralBytes(size)
                val text = String(data, Charsets.ISO_8859_1)
                val isFull = line.contains("BODY[]", ignoreCase = true)
                val isHeader = line.contains("HEADER", ignoreCase = true)
                val isText = line.contains("BODY[TEXT]", ignoreCase = true)
                when {
                    isFull -> rawRfc822 = text
                    isHeader -> headerText = text
                    isText -> bodyRaw = text
                    pendingKind == "FULL" -> rawRfc822 = text
                    pendingKind == "HEADER" -> headerText = text
                    pendingKind == "TEXT" -> bodyRaw = text
                }
                pendingKind = ""
            } else if (line.contains("BODY[]", ignoreCase = true)) {
                pendingKind = "FULL"
            } else if (line.contains("BODY[HEADER", ignoreCase = true)) {
                pendingKind = "HEADER"
            } else if (line.contains("BODY[TEXT]", ignoreCase = true)) {
                pendingKind = "TEXT"
            }
        }

        return messages
    }

    private fun decodeRawHeaderUtf8(rawIso: String): String =
        if (rawIso.isEmpty() || rawIso.all { it.code <= 0x7F }) rawIso
        else String(rawIso.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)

    private fun parseHeaders(raw: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var lastKey: String? = null
        raw.replace("\r\n", "\n").split("\n").forEach { line ->
            if (line.isEmpty()) return@forEach
            if ((line.startsWith(" ") || line.startsWith("\t")) && lastKey != null) {
                result[lastKey] = (result[lastKey].orEmpty() + " " + line.trim()).trim()
            } else {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                    val value = line.substring(colon + 1).trim()
                    result[key] = value
                    lastKey = key
                }
            }
        }
        return result
    }

    internal fun parseAddress(raw: String): Pair<String, String> {
        val decoded = decodeMimeWords(raw).trim()
        val angleMatch = Regex("^(.*?)<([^>]+)>.*$").find(decoded)
        if (angleMatch != null) {
            val name = angleMatch.groupValues[1].trim().trim('"').trim()
            val email = angleMatch.groupValues[2].trim()
            return name to email
        }
        val commentMatch = Regex("^([^\\s(]+@[^\\s(]+)\\s*\\(([^)]+)\\)$").find(decoded)
        if (commentMatch != null) {
            val email = commentMatch.groupValues[1].trim().trim('"')
            val name = commentMatch.groupValues[2].trim().trim('"')
            return name to email
        }
        val clean = decoded.trim('"').trim()
        return "" to clean
    }

    internal fun parseDateOrNull(raw: String): Long? {
        if (raw.isBlank()) return null
        val cleaned = raw.trim()
            .replace(Regex("\\s+"), " ")
            .replace(Regex("\\s+\\([^)]*\\)$"), "")
        for (pattern in DATE_FORMATS) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(cleaned)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    internal fun parseDate(raw: String): Long = parseDateOrNull(raw) ?: 0L

    private data class ParsedMimeBodies(
        val plainBody: String,
        val htmlBody: String?,
        val attachments: List<AttachmentItem>
    )

    private fun extractEmailBodiesAndAttachments(
        rawBody: String,
        rootContentType: String,
        rootTransferEncoding: String = "",
        depth: Int = 0
    ): ParsedMimeBodies {
        val normalized = rawBody.replace("\r\n", "\n")
        val boundaryMatch = Regex(
            """boundary\s*=\s*(?:"([^"]+)"|([^;\s]+))""",
            RegexOption.IGNORE_CASE
        ).find(rootContentType)
        val boundary = boundaryMatch?.let {
            (it.groupValues[1].ifEmpty { it.groupValues[2] }).trim()
        }

        var foundPlain: String? = null
        var foundHtml: String? = null
        val attachments = mutableListOf<AttachmentItem>()

        if (!boundary.isNullOrEmpty() && depth < 5) {
            // Skip index 0 (MIME preamble before first --boundary)
            val parts = normalized.split("--$boundary").drop(1)
            for (part in parts) {
                val trimmed = part.trim()
                if (trimmed.isEmpty() || trimmed == "--" || trimmed.startsWith("--")) continue
                val splitIdx = trimmed.indexOf("\n\n")
                if (splitIdx <= 0) continue
                val partHeaders = parseHeaders(trimmed.substring(0, splitIdx))
                val partContent = trimmed.substring(splitIdx + 2)
                    .trimEnd()
                    .removeSuffix("--")
                    .trim()
                val ct = partHeaders["content-type"].orEmpty()
                val cte = partHeaders["content-transfer-encoding"].orEmpty()
                val disp = partHeaders["content-disposition"].orEmpty()

                val isExplicitAttachment = disp.contains("attachment", ignoreCase = true)
                val filename = extractAttachmentFilename(disp, ct)
                if (isExplicitAttachment || (!ct.contains("text/", ignoreCase = true) && !ct.contains("multipart/", ignoreCase = true) && filename != null)) {
                    val mime = ct.substringBefore(';').trim().ifBlank { "application/octet-stream" }
                    val approxBytes = estimatePartSizeBytes(partContent, cte)
                    attachments.add(
                        AttachmentItem(
                            name = decodeMimeWords(decodeRawHeaderUtf8(filename ?: tr("Anhang", "Attachment"))),
                            uriString = "",
                            sizeBytes = approxBytes,
                            mimeType = mime,
                            encoding = cte.trim().uppercase(Locale.ROOT)
                        )
                    )
                    continue
                }

                if (ct.contains("multipart/", ignoreCase = true)) {
                    val nested = extractEmailBodiesAndAttachments(partContent, ct, cte, depth + 1)
                    if (foundPlain.isNullOrBlank() && nested.plainBody.isNotBlank()) foundPlain = nested.plainBody
                    if (foundHtml.isNullOrBlank() && !nested.htmlBody.isNullOrBlank()) foundHtml = nested.htmlBody
                    attachments.addAll(nested.attachments)
                    continue
                }

                val charset = extractCharset(ct)
                val decoded = decodeTransferEncoding(partContent, cte, charset)
                when {
                    ct.contains("text/html", ignoreCase = true) -> {
                        if (foundHtml.isNullOrBlank()) {
                            foundHtml = sanitizeEmailHtml(decoded).take(200_000)
                        }
                    }
                    ct.contains("text/plain", ignoreCase = true) || ct.isBlank() -> {
                        if (foundPlain.isNullOrBlank()) {
                            foundPlain = cleanPlainText(decoded).take(12_000)
                        }
                    }
                }
            }
        }

        if (foundHtml.isNullOrBlank()) {
            val htmlPartMatch = Regex(
                """(?is)content-type\s*:\s*text/html[^\n]*(?:\n[ \t][^\n]*)*""",
                RegexOption.IGNORE_CASE
            ).find(normalized)
            if (htmlPartMatch != null) {
                val startOfHeaders = normalized.lastIndexOf("\n\n", htmlPartMatch.range.first).let {
                    if (it >= 0) it + 2 else 0
                }
                val endOfHeaders = normalized.indexOf("\n\n", htmlPartMatch.range.last)
                if (endOfHeaders > startOfHeaders) {
                    val partHeaders = parseHeaders(normalized.substring(startOfHeaders, endOfHeaders))
                    val rest = normalized.substring(endOfHeaders + 2)
                    val endOfPart = Regex("""(?m)^--[^\s]{4,}""").find(rest)?.range?.first ?: rest.length
                    val partContent = rest.substring(0, endOfPart).trim()
                    val charset = extractCharset(partHeaders["content-type"].orEmpty())
                    val cte = partHeaders["content-transfer-encoding"].orEmpty()
                    val decoded = decodeTransferEncoding(partContent, cte, charset)
                    if (decoded.contains("<", ignoreCase = true)) {
                        foundHtml = sanitizeEmailHtml(decoded).take(200_000)
                    }
                }
            }
        }

        if (!foundPlain.isNullOrBlank() || !foundHtml.isNullOrBlank() || attachments.isNotEmpty()) {
            val finalPlain = foundPlain?.takeIf { it.isNotBlank() }
                ?: foundHtml?.let { cleanPlainText(stripHtml(it)).take(12_000) }
                ?: ""
            return ParsedMimeBodies(finalPlain, foundHtml, attachments)
        }

        val charset = extractCharset(rootContentType)
        val rawDecoded = decodeTransferEncoding(normalized, rootTransferEncoding, charset).let {
            if (rootTransferEncoding.isBlank() && (it.contains("=3D") || it.contains("=C3="))) {
                decodeQuotedPrintable(it, charset)
            } else it
        }
        val looksLikeHtml = rootContentType.contains("text/html", ignoreCase = true) ||
            Regex("(?i)<(!doctype\\s+html|html|body|table|div)\\b").containsMatchIn(rawDecoded)
        return if (looksLikeHtml) {
            val safeHtml = sanitizeEmailHtml(rawDecoded).take(200_000)
            ParsedMimeBodies(cleanPlainText(stripHtml(safeHtml)).take(12_000), safeHtml, attachments)
        } else {
            ParsedMimeBodies(cleanPlainText(rawDecoded).take(12_000), null, attachments)
        }
    }

    private fun extractAttachmentFilename(contentDisposition: String, contentType: String): String? {
        val pattern = Regex("""(?:filename|name)\s*=\s*(?:"([^"]+)"|([^;\s]+))""", RegexOption.IGNORE_CASE)
        return pattern.find(contentDisposition)?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).trim() }
            ?: pattern.find(contentType)?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).trim() }
    }

    private fun estimatePartSizeBytes(partContent: String, cte: String): Long {
        if (partContent.isBlank()) return 0L
        return if (cte.contains("base64", ignoreCase = true)) {
            val cleanLen = partContent.count { !it.isWhitespace() && it != '=' }
            ((cleanLen * 3L) / 4L).coerceAtLeast(1L)
        } else {
            partContent.length.toLong()
        }
    }

    internal fun sanitizeEmailHtml(html: String): String {
        var cleaned = html
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
            .replace(Regex("(?is)<iframe[^>]*>.*?</iframe>"), "")
            .replace(Regex("(?is)<object[^>]*>.*?</object>"), "")
            .replace(Regex("(?is)<embed[^>]*>.*?</embed>"), "")
            .replace(Regex("(?is)<applet[^>]*>.*?</applet>"), "")
            .replace(Regex("(?is)<form[^>]*>.*?</form>"), "")
            .replace(Regex("(?is)<svg[^>]*>.*?</svg>"), "")
            .replace(Regex("(?is)<(?:script|iframe|object|embed|applet|frame|frameset|base|link|meta|form|svg)\\b[^>]*>"), "")
            .replace(Regex("(?i)\\s(?:on[a-z]+|srcdoc|formaction|xlink:href)\\s*=\\s*\"[^\"]*\""), "")
            .replace(Regex("(?i)\\s(?:on[a-z]+|srcdoc|formaction|xlink:href)\\s*=\\s*'[^']*'"), "")
            .replace(Regex("(?i)\\s(?:on[a-z]+|srcdoc|formaction|xlink:href)\\s*=\\s*[^\\s>]+"), "")
            .replace(Regex("(?is)@import\\b[^;\"']*;?"), "")

        val uriAttrPattern = Regex("""(?is)\b(href|src|action|poster|background)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
        cleaned = uriAttrPattern.replace(cleaned) { match ->
            val attr = match.groupValues[1]
            val rawVal = (match.groupValues[2].ifEmpty { match.groupValues[3].ifEmpty { match.groupValues[4] } }).trim()
            if (isSafeHtmlAttributeUri(rawVal)) {
                match.value
            } else {
                "$attr=\"\""
            }
        }
        return cleaned.trim()
    }

    private fun isSafeHtmlAttributeUri(rawValue: String): Boolean {
        val decoded = decodeHtmlEntitiesForSchemeCheck(rawValue)
        val compact = decoded.filter { !it.isWhitespace() && it.code >= 32 && it.code != 127 }
        if (compact.isEmpty() || compact.startsWith("#")) return true
        val colonIdx = compact.indexOf(':')
        if (colonIdx < 0) return true
        val scheme = compact.substring(0, colonIdx).lowercase(Locale.ROOT)
        return scheme == "https" || scheme == "http" || scheme == "mailto"
    }

    private fun decodeHtmlEntitiesForSchemeCheck(value: String): String {
        val withHex = Regex("&#x([0-9a-fA-F]+);?").replace(value) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        val withDec = Regex("&#([0-9]+);?").replace(withHex) { m ->
            val cp = m.groupValues[1].toIntOrNull(10)
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        return withDec.replace("&colon;", ":", ignoreCase = true)
            .replace("&tab;", "\t", ignoreCase = true)
            .replace("&newline;", "\n", ignoreCase = true)
    }

    fun cleanPlainText(text: String): String {
        val trackingUrl = """https?://[^\]\s)>]*(?:utm_|mc_cid|mc_eid|fbclid|gclid|yclid|trk=|/track/|tracking)[^\]\s)>]*"""
        return text
            .replace("\r\n", "\n")
            .replace(Regex("""\[$trackingUrl\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(\s*$trackingUrl\s*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<\s*$trackingUrl\s*>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""(?im)^\s*<?$trackingUrl>?\s*$"""), "")
            .replace(Regex("(?m)^\\s*[_&?](utm_|mc_|ref=|trk|sig|token)\\S*$"), "")
            .replace(Regex("(?m)^[ \\t]*[-_.=]{10,}[ \\t]*$"), "")
            .replace(Regex("(?m)^[ \\t]+$"), "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun extractCharset(contentType: String): Charset {
        val name = Regex("charset=\"?([^;\"\\s]+)\"?", RegexOption.IGNORE_CASE)
            .find(contentType)
            ?.groupValues?.getOrNull(1)
            ?: "UTF-8"
        return runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }

    private fun decodeTransferEncoding(content: String, encoding: String, charset: Charset): String {
        return when {
            encoding.contains("base64", ignoreCase = true) -> {
                val cleaned = content.replace(Regex("\\s+"), "")
                runCatching {
                    String(Base64.decode(cleaned, Base64.DEFAULT), charset)
                }.getOrDefault(content)
            }
            encoding.contains("quoted-printable", ignoreCase = true) -> {
                decodeQuotedPrintable(content, charset)
            }
            else -> {
                runCatching {
                    String(content.toByteArray(Charsets.ISO_8859_1), charset)
                }.getOrDefault(content)
            }
        }
    }

    private fun decodeQuotedPrintableBytes(input: String): ByteArray {
        val joined = input.replace("=\r\n", "").replace("=\n", "")
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < joined.length) {
            val ch = joined[i]
            if (ch == '=' && i + 2 < joined.length) {
                val hex = joined.substring(i + 1, i + 3)
                val byteVal = hex.toIntOrNull(16)
                if (byteVal != null) {
                    out.write(byteVal)
                    i += 3
                    continue
                }
            }
            out.write(ch.code and 0xFF)
            i++
        }
        return out.toByteArray()
    }

    internal fun decodeQuotedPrintable(input: String, charset: Charset): String {
        val joined = input.replace("=\r\n", "").replace("=\n", "")
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < joined.length) {
            val ch = joined[i]
            if (ch == '=' && i + 2 < joined.length) {
                val hex = joined.substring(i + 1, i + 3)
                val byteVal = hex.toIntOrNull(16)
                if (byteVal != null) {
                    out.write(byteVal)
                    i += 3
                    continue
                }
            }
            if (ch.code <= 0x7F) {
                out.write(ch.code)
            } else {
                out.write(ch.toString().toByteArray(charset))
            }
            i++
        }
        return String(out.toByteArray(), charset)
    }

    internal fun decodeMimeWords(input: String): String {
        val collapsed = input.replace(Regex("(\\?=)[ \\t]+(=\\?)"), "$1$2")
        val pattern = Regex("=\\?([^?]+)\\?([BbQq])\\?([^?]+)\\?=")
        return pattern.replace(collapsed) { match ->
            val charsetName = match.groupValues[1]
            val encoding = match.groupValues[2].uppercase(Locale.ROOT)
            val payload = match.groupValues[3]
            val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
            runCatching {
                when (encoding) {
                    "B" -> String(Base64.decode(payload, Base64.DEFAULT), charset)
                    "Q" -> decodeQuotedPrintable(payload.replace('_', ' '), charset)
                    else -> match.value
                }
            }.getOrDefault(match.value)
        }
    }

    private fun stripHtml(html: String): String {
        return html
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n\n")
            .replace(Regex("(?i)</div>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun quoteImap(value: String): String {
        val escaped = value
            .replace("\r", "")
            .replace("\n", "")
            .replace("\u0000", "")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        return "\"$escaped\""
    }

    private class ImapSession(
        private val input: BufferedInputStream,
        private val rawOutput: java.io.OutputStream,
        private val writer: BufferedWriter
    ) {
        private var tagCounter = 0

        fun nextTag(): String {
            tagCounter++
            return "M%04d".format(tagCounter)
        }

        fun send(command: String) {
            writer.write(command)
            writer.write("\r\n")
            writer.flush()
        }

        fun sendRawBytes(bytes: ByteArray) {
            writer.flush()
            rawOutput.write(bytes)
            rawOutput.flush()
        }

        fun readLine(): String? {
            val out = ByteArrayOutputStream()
            var sawEof = false
            while (out.size() < MAX_LINE_BYTES) {
                val b = input.read()
                if (b == -1) {
                    sawEof = true
                    break
                }
                if (b == '\n'.code) break
                if (b != '\r'.code) out.write(b)
            }
            if (sawEof && out.size() == 0) return null
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        fun readLiteralBytes(
            declaredSize: Int,
            maxAllowed: Int = MAX_DRAIN_LITERAL_BYTES
        ): ByteArray {
            if (declaredSize < 0 || declaredSize > maxAllowed) {
                throw IllegalStateException(
                    tr("IMAP-Nachricht überschreitet die zulässige Größe.", "IMAP message exceeds maximum allowed size.")
                )
            }
            val keepLimit = if (maxAllowed > MAX_LITERAL_BYTES) maxAllowed else MAX_LITERAL_BYTES
            val toRead = declaredSize.coerceIn(0, keepLimit)
            val out = ByteArrayOutputStream(minOf(toRead, 8192))
            val buf = ByteArray(8192)
            var remaining = declaredSize
            while (remaining > 0) {
                val chunk = minOf(buf.size, remaining)
                val read = input.read(buf, 0, chunk)
                if (read <= 0) break
                if (out.size() < keepLimit) {
                    val keep = minOf(read, keepLimit - out.size())
                    out.write(buf, 0, keep)
                }
                remaining -= read
            }
            return out.toByteArray()
        }
    }
}
