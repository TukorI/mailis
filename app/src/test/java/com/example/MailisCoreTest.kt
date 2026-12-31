package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AccountEntity
import com.example.data.EmailRepository
import com.example.data.MessageEntity
import com.example.util.CryptoStorage
import com.example.util.MarkdownFormatter
import com.example.util.MicrosoftOAuthManager
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import com.example.util.SmtpAttachment
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MailisCoreTest {

    @Test
    fun `url validator blocks loopback private ips and cleartext http`() {
        assertTrue(UrlValidator.validateHttpsUrl("https://translate.example.org/translate").isSuccess)
        assertTrue(UrlValidator.validateHttpsUrl("http://translate.example.org/translate").isFailure)
        assertTrue(UrlValidator.validateHttpsUrl("https://127.0.0.1/translate").isFailure)
        assertTrue(UrlValidator.validateHttpsUrl("https://192.168.1.5/translate").isFailure)
        assertTrue(UrlValidator.validatePublicHost("localhost").isFailure)
        assertTrue(UrlValidator.validatePublicHost("outlook.office365.com").isSuccess)
    }

    @Test
    fun `imap decoder handles utf8 quoted-printable adjacent mime words and cleans tracking urls`() {
        val qp = RealImapClient.decodeQuotedPrintable("Gr=C3=BC=C3=9Fe & Hallo äöü", Charsets.UTF_8)
        assertEquals("Grüße & Hallo äöü", qp)

        val subject = RealImapClient.decodeMimeWords("=?UTF-8?Q?Hallo_?= =?UTF-8?Q?Welt?=")
        assertEquals("Hallo Welt", subject)

        val longLegitUrl = "https://meet.example.org/join/secure-room-1234567890?passcode=abcdefghijklmnopqrstuvwxyz1234567890abcdefghijklmnopqrstuvwxyz1234567890abcdefghijklmnopqrstuvwxyz"
        val noisy = """
            Hallo Max!
            https://mailis.org/docs/guide
            $longLegitUrl
            [https://crm.example.com/track/click/1234567890abcdef1234567890abcdef?utm_source=email]
            Zum Shop (https://shop.example.at/?utm_source=email&utm_medium=newsletter&utm_campaign=sale)
            ----------------------------------------
            Alles Gute!
        """.trimIndent()
        val cleaned = RealImapClient.cleanPlainText(noisy)
        assertTrue(cleaned.contains("Hallo Max!"))
        assertTrue(cleaned.contains("https://mailis.org/docs/guide"))
        assertTrue(cleaned.contains(longLegitUrl))
        assertTrue(cleaned.contains("Alles Gute!"))
        assertFalse(cleaned.contains("utm_source"))
        assertFalse(cleaned.contains("----"))
    }

    @Test
    fun `parseDate handles rfc2822 single-digit day double spaces and timezones accurately`() {
        val standard = RealImapClient.parseDate("Wed, 2 Jan 2026 14:00:00 +0000")
        val doubleSpace = RealImapClient.parseDate("Wed,  2 Jan 2026 14:00:00 +0000")
        assertEquals(standard, doubleSpace)
        assertTrue(standard > 1700000000000L)
    }

    @Test
    fun `smtp builder encodes utf8 subject applies dot stuffing and optional read receipt`() {
        val rfc = RealSmtpClient.buildRfc5322Message(
            fromEmail = "max@example.at",
            fromName = "Max Müller",
            toEmail = "anna@example.at",
            subject = "Prüfung & Grüße",
            body = "Hallo Anna,\n.Zeile mit Punkt\nBis bald",
            requestReadReceipt = true
        )
        assertTrue(rfc.contains("To: <anna@example.at>\r\n"))
        assertTrue(rfc.contains("Subject: =?UTF-8?B?"))
        assertTrue(rfc.contains("Disposition-Notification-To: <max@example.at>\r\n"))
        assertTrue(rfc.contains("\r\n..Zeile mit Punkt\r\n"))
    }

    @Test
    fun `smtp builder generates multipart alternative html and multipart mixed attachments`() {
        val html = MarkdownFormatter.toHtml("Hallo **Anna**, siehe [Link](https://example.org)")
        val rfc = RealSmtpClient.buildRfc5322Message(
            fromEmail = "max@example.at",
            fromName = "Max",
            toEmail = "anna@example.at",
            subject = "Dokument",
            body = "Hallo **Anna**, siehe [Link](https://example.org)",
            requestReadReceipt = false,
            htmlBody = html,
            attachments = listOf(
                SmtpAttachment(
                    filename = "notiz.txt",
                    mimeType = "text/plain",
                    bytes = "Hallo Anhang".toByteArray(Charsets.UTF_8)
                )
            )
        )
        assertTrue(rfc.contains("Content-Type: multipart/mixed; boundary=\"mailis_mix_"))
        assertTrue(rfc.contains("Content-Type: multipart/alternative; boundary=\"mailis_alt_"))
        assertTrue(rfc.contains("<strong>Anna</strong>"))
        assertTrue(rfc.contains("Content-Disposition: attachment; filename=\"notiz.txt\""))
        assertTrue(rfc.contains("Content-Transfer-Encoding: base64"))
    }

    @Test
    fun `markdown formatter detects formatting and escapes xss and unsafe schemes`() {
        assertFalse(MarkdownFormatter.hasMarkdownFormatting("Hallo Welt\n\n--\nGesendet mit Mailis"))
        assertTrue(MarkdownFormatter.hasMarkdownFormatting("Das ist **wichtig**"))
        assertTrue(MarkdownFormatter.hasMarkdownFormatting("- Punkt 1"))

        val html = MarkdownFormatter.toHtml("<script>alert(1)</script> [böse](javascript:alert(1)) [ok](https://example.org)")
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse(html.contains("javascript:"))
        assertTrue(html.contains("<a href=\"https://example.org\">ok</a>"))
    }

    @Test
    fun `microsoft oauth detection does not misfire on custom hostnames`() {
        val custom = AccountEntity(
            providerName = "Benutzerdefiniert",
            email = "me@example.org",
            imapHost = "mail.outlook-fan.example.org",
            smtpHost = "smtp.example.org"
        )
        assertFalse(custom.isMicrosoftOAuth())

        val outlook = custom.copy(providerName = "Outlook", authType = AccountEntity.AUTH_OAUTH2_MICROSOFT)
        assertTrue(outlook.isMicrosoftOAuth())
    }

    @Test
    fun `translator rejects blank endpoint and public libretranslate host`() = runBlocking {
        assertTrue(TranslatorClient.translate("Hello world", "de", "").isFailure)
        assertTrue(TranslatorClient.translate("Hello world", "de", "https://libretranslate.com/translate").isFailure)
        assertTrue(TranslatorClient.translate("Hello world", "de", "https://api.libretranslate.com/translate").isFailure)
    }

    @Test
    fun `smtp recipient parser supports comma and semicolon multiple recipients`() {
        val parsed = RealSmtpClient.parseRecipients("anna@example.at; max@example.de, lisa@example.org, anna@example.at")
        assertEquals(listOf("anna@example.at", "max@example.de", "lisa@example.org"), parsed)
    }

    @Test
    fun `crypto storage decryptOrNull handles plaintext and malformed ciphertext safely`() {
        assertEquals("plain-secret", CryptoStorage.decryptOrNull("plain-secret"))
        assertNull(CryptoStorage.decryptOrNull("ENC_V1:invalid_base64"))
        assertNull(CryptoStorage.decryptOrNull("ENC_V1:AAAA:BBBB"))
    }

    @Test
    fun `microsoft oauth redirect uri matches applicationId`() {
        assertEquals("com.aistudio.openmail.client://oauth/redirect", MicrosoftOAuthManager.REDIRECT_URI)
        val valid = android.net.Uri.parse("com.aistudio.openmail.client://oauth/redirect?code=abc&state=xyz")
        val legacy = android.net.Uri.parse("com.openmail.client://oauth/redirect?code=abc&state=xyz")
        assertTrue(MicrosoftOAuthManager.isOAuthRedirect(valid))
        assertFalse(MicrosoftOAuthManager.isOAuthRedirect(legacy))
    }

    @Test
    fun `html email sanitizer strips base link meta unclosed tags and obfuscated javascript schemes`() {
        val malicious = """
            <base href="https://evil.example/">
            <link rel="stylesheet" href="https://evil.example/leak.css">
            <meta http-equiv="refresh" content="0;url=https://evil.example">
            <iframe src="https://evil.example/frame" srcdoc="<script>alert(1)</script>">
            <a href=javascript:alert(1)>unquoted</a>
            <a href="java&#x09;script:alert(2)">tab-entity</a>
            <a href="&#106;avascript:alert(3)">dec-entity</a>
            <a href="https://mailis.org/help">safe-link</a>
        """.trimIndent()
        val sanitized = RealImapClient.sanitizeEmailHtml(malicious)
        assertFalse(sanitized.contains("<base", ignoreCase = true))
        assertFalse(sanitized.contains("<link", ignoreCase = true))
        assertFalse(sanitized.contains("<meta", ignoreCase = true))
        assertFalse(sanitized.contains("<iframe", ignoreCase = true))
        assertFalse(sanitized.contains("srcdoc", ignoreCase = true))
        assertFalse(sanitized.contains("javascript:", ignoreCase = true))
        assertFalse(sanitized.contains("&#x09;", ignoreCase = true))
        assertFalse(sanitized.contains("&#106;", ignoreCase = true))
        assertTrue(sanitized.contains("href=\"https://mailis.org/help\""))
    }

    @Test
    fun `webview resource gate blocks private ips cleartext http file uris and disabled remote images`() {
        assertTrue(com.example.ui.screens.shouldAllowWebViewResource("about:blank", allowRemoteImages = false))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("https://example.org/logo.png", allowRemoteImages = false))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("http://example.org/logo.png", allowRemoteImages = true))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("file:///data/data/com.aistudio.openmail.client/shared_prefs/mailis_credentials.xml", allowRemoteImages = true))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("https://192.168.1.1/admin.png", allowRemoteImages = true))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("https://127.0.0.1/pixel.png", allowRemoteImages = true))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("https://localhost/pixel.png", allowRemoteImages = true))
    }

    @Test
    fun `url validator rejects obfuscated hex octal and ipv4-mapped loopback addresses`() {
        assertTrue(UrlValidator.validatePublicHost("0x7f000001").isFailure)
        assertTrue(UrlValidator.validatePublicHost("0177.0.0.1").isFailure)
        assertTrue(UrlValidator.validatePublicHost("[::ffff:127.0.0.1]").isFailure)
    }

    @Test
    fun `smtp strict email validation blocks command parameter injection`() {
        assertTrue(RealSmtpClient.isValidEmailAddress("user@example.at"))
        assertFalse(RealSmtpClient.isValidEmailAddress("user@example.at ORCPT=rfc822;evil"))
        assertFalse(RealSmtpClient.isValidEmailAddress("user..name@example.at"))
        assertFalse(RealSmtpClient.isValidEmailAddress("user@localhost"))
    }

    @Test
    fun `deleting account removes associated messages and moved message matches cleanly`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EmailRepository(context)
        val accId = repo.insertAccount(
            AccountEntity(
                providerName = "Benutzerdefiniert",
                email = "test-delete@example.at",
                imapHost = "imap.example.at",
                smtpHost = "smtp.example.at",
                displayName = "Test"
            )
        )
        val ts = 1700000000000L
        repo.insertMessage(
            MessageEntity(
                accountId = accId,
                folder = "ARCHIVE",
                senderName = "Sender",
                senderEmail = "s@example.at",
                recipient = "test-delete@example.at",
                subject = "Hello",
                body = "Body",
                timestamp = ts,
                serverUid = null
            ),
            encryptLocally = false
        )
        assertEquals(1, repo.getMessagesForFolder(accId, "ARCHIVE", unified = false).first().size)
        val matched = repo.findLocalMovedMatch(accId, "ARCHIVE", "s@example.at", "Hello", ts)
        assertNotNull(matched)

        repo.deleteAccount(accId)
        assertEquals(0, repo.getMessagesForFolder(accId, "ARCHIVE", unified = false).first().size)
    }

    @Test
    fun `german default and english localization resolve all strings and format args cleanly`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val deConfig = android.content.res.Configuration(baseContext.resources.configuration).apply {
            setLocale(java.util.Locale.GERMAN)
        }
        val deCtx = baseContext.createConfigurationContext(deConfig)

        val enConfig = android.content.res.Configuration(baseContext.resources.configuration).apply {
            setLocale(java.util.Locale.ENGLISH)
        }
        val enCtx = baseContext.createConfigurationContext(enConfig)

        assertEquals("Gemeinsamer Posteingang für mehrere Konten", deCtx.getString(R.string.settings_unified_subtitle))
        assertEquals("Unified Inbox for multiple accounts", enCtx.getString(R.string.settings_unified_subtitle))
        assertEquals("Erscheinungsbild", deCtx.getString(R.string.settings_theme_title))
        assertEquals("Appearance", enCtx.getString(R.string.settings_theme_title))
        assertEquals(com.example.data.ThemeMode.SYSTEM, com.example.data.MailisSettings().themeMode)

        assertEquals("Posteingang • 1 Konto", deCtx.resources.getQuantityString(R.plurals.inbox_folder_accounts, 1, deCtx.getString(R.string.folder_inbox), 1))
        assertEquals("Posteingang • 2 Konten", deCtx.resources.getQuantityString(R.plurals.inbox_folder_accounts, 2, deCtx.getString(R.string.folder_inbox), 2))
        assertEquals("Inbox • 1 account", enCtx.resources.getQuantityString(R.plurals.inbox_folder_accounts, 1, enCtx.getString(R.string.folder_inbox), 1))
        assertEquals("Inbox • 2 accounts", enCtx.resources.getQuantityString(R.plurals.inbox_folder_accounts, 2, enCtx.getString(R.string.folder_inbox), 2))
        assertEquals("Anhänge (3)", deCtx.getString(R.string.detail_attachments_count, 3))
        assertEquals("Attachments (3)", enCtx.getString(R.string.detail_attachments_count, 3))
        assertEquals("Favorit", deCtx.getString(R.string.detail_star))
        assertEquals("Favorite", enCtx.getString(R.string.detail_star))
        assertEquals("Als ungelesen markieren", deCtx.getString(R.string.detail_mark_unread))
        assertEquals("Mark as unread", enCtx.getString(R.string.detail_mark_unread))
        assertEquals("Entwurf speichern?", deCtx.getString(R.string.compose_discard_dialog_title))
        assertEquals("Save draft?", enCtx.getString(R.string.compose_discard_dialog_title))

        com.example.data.ThemeMode.entries.forEach { mode ->
            assertTrue(deCtx.getString(mode.labelRes).isNotBlank())
            assertTrue(enCtx.getString(mode.labelRes).isNotBlank())
        }
        com.example.data.SwipeAction.entries.forEach { action ->
            assertTrue(deCtx.getString(action.labelRes).isNotBlank())
            assertTrue(enCtx.getString(action.labelRes).isNotBlank())
        }
        TranslatorClient.supportedLanguages.forEach { lang ->
            assertTrue(deCtx.getString(lang.labelRes).isNotBlank())
            assertTrue(enCtx.getString(lang.labelRes).isNotBlank())
        }
        assertEquals("Postausgang", deCtx.getString(R.string.folder_outbox))
        assertEquals("Outbox", enCtx.getString(R.string.folder_outbox))
        assertEquals("Allen antworten", deCtx.getString(R.string.detail_reply_all))
        assertEquals("Reply all", enCtx.getString(R.string.detail_reply_all))
        assertEquals("Weiterleiten", deCtx.getString(R.string.detail_forward))
        assertEquals("Forward", enCtx.getString(R.string.detail_forward))
        assertTrue(deCtx.getString(R.string.compose_no_preview).startsWith("*"))
        assertTrue(enCtx.getString(R.string.compose_no_preview).startsWith("*"))
    }

    @Test
    fun `imap modified utf7 decoder decodes international mailbox names`() {
        assertEquals("Entwürfe", com.example.util.ImapProtocolHelpers.decodeModifiedUtf7("Entw&APw-rfe"))
        assertEquals("Gelöschte Elemente", com.example.util.ImapProtocolHelpers.decodeModifiedUtf7("Gel&APY-schte Elemente"))
        assertEquals("R&D", com.example.util.ImapProtocolHelpers.decodeModifiedUtf7("R&-D"))
        assertEquals("INBOX", com.example.util.ImapProtocolHelpers.decodeModifiedUtf7("INBOX"))
    }

    @Test
    fun `imap bodystructure parser extracts exact part ids filenames and encodings`() {
        val sample = "* 1 FETCH (UID 42 BODYSTRUCTURE ((\"TEXT\" \"PLAIN\" (\"CHARSET\" \"UTF-8\") NIL NIL \"QUOTED-PRINTABLE\" 120 4)" +
            "(\"APPLICATION\" \"PDF\" (\"NAME\" \"rechnung.pdf\") NIL NIL \"BASE64\" 20480 NIL (\"ATTACHMENT\" (\"FILENAME\" \"rechnung.pdf\")))" +
            " \"MIXED\"))"
        val parts = com.example.util.ImapProtocolHelpers.parseBodyStructureAttachments(sample)
        assertEquals(1, parts.size)
        assertEquals("2", parts[0].partId)
        assertEquals("rechnung.pdf", parts[0].name)
        assertEquals("application/pdf", parts[0].mimeType)
        assertEquals("BASE64", parts[0].encoding)
        assertTrue(parts[0].sizeBytes > 0L)
    }

    @Test
    fun `smtp parses display-name and comment recipients wraps long lines and never leaks bcc`() {
        val parsed = RealSmtpClient.parseRecipients("Max Mustermann <max@example.at>, anna@example.de (Anna)")
        assertEquals(listOf("max@example.at", "anna@example.de"), parsed)

        val veryLongLine = "Wort ".repeat(300)
        val rfc = RealSmtpClient.buildRfc5322Message(
            fromEmail = "me@example.at",
            fromName = "Me",
            toEmail = "max@example.at",
            ccEmail = "cc@example.at",
            subject = "Thread Test",
            body = veryLongLine,
            requestReadReceipt = false,
            inReplyTo = "<orig-1@example.at>",
            references = "<root@example.at> <orig-1@example.at>"
        )
        assertTrue(rfc.contains("Cc: <cc@example.at>\r\n"))
        assertTrue(rfc.contains("In-Reply-To: <orig-1@example.at>\r\n"))
        assertTrue(rfc.contains("References: <root@example.at> <orig-1@example.at>\r\n"))
        assertFalse(rfc.contains("Bcc:", ignoreCase = true))
        assertTrue(rfc.contains("Content-Transfer-Encoding: quoted-printable\r\n"))
        val maxBodyLine = rfc.substringAfter("\r\n\r\n").split("\r\n").maxOf { it.length }
        assertTrue("Expected RFC 2045 QP lines <= 76 chars, got $maxBodyLine", maxBodyLine <= 78)
    }

    @Test
    fun `imap parseAddress strips comments and parseDate returns 0L on invalid input`() {
        val (name, email) = RealImapClient.parseAddress("anna@example.at (Anna Weber)")
        assertEquals("Anna Weber", name)
        assertEquals("anna@example.at", email)
        assertEquals(0L, RealImapClient.parseDate("not-a-valid-date"))
    }

    @Test
    fun `markdown supports underscore italic blockquote and linkifyPlainText preserves underscores`() {
        assertTrue(MarkdownFormatter.hasMarkdownFormatting("Das ist _kursiv_ und > Zitat"))
        val html = MarkdownFormatter.toHtml("> Zitatzeile\n\nNormal _kursiv_ und var_name_ok")
        assertTrue(html.contains("<blockquote") && html.contains("Zitatzeile") && html.contains("</blockquote>"))
        assertTrue(html.contains("<em>kursiv</em>"))
        assertTrue(html.contains("var_name_ok"))

        val linked = MarkdownFormatter.linkifyPlainText(
            text = "Siehe https://example.org/a_b_c und max@example.at\n> Zitat",
            linkColor = androidx.compose.ui.graphics.Color.Blue,
            quoteColor = androidx.compose.ui.graphics.Color.Gray
        )
        assertTrue(linked.text.contains("https://example.org/a_b_c"))
        val linkAnnotations = linked.getLinkAnnotations(0, linked.length)
        assertEquals(2, linkAnnotations.size)
    }

    @Test
    fun `attachment filename sanitizer blocks path traversal`() {
        val safe = com.example.util.AttachmentDownloader.sanitizeLocalFilename("../../etc/passwd")
        assertFalse(safe.contains(".."))
        assertFalse(safe.contains("/"))
        assertTrue(safe.isNotBlank())
    }

    @Test
    fun `mailto parser extracts to cc bcc subject and body`() {
        val uri = android.net.Uri.parse("mailto:anna@example.at?cc=bob@example.at&subject=Hallo%20Mailis&body=Test%201%2B2")
        val parsed = MainActivity.parseMailtoUri(uri)
        assertNotNull(parsed)
        assertEquals("anna@example.at", parsed!!.recipient)
        assertEquals("bob@example.at", parsed.cc)
        assertEquals("Hallo Mailis", parsed.subject)
        assertEquals("Test 1+2", parsed.body)
    }

    @Test
    fun `conversation grouping initials and remote image counter work accurately`() {
        assertEquals("projekt update", com.example.ui.components.normalizeThreadSubject("Re: AW: Fwd: Projekt Update"))
        assertEquals("MM", com.example.ui.components.extractInitials("Max Mustermann", "max@example.at"))

        val m1 = MessageEntity(id = 1, accountId = 1, folder = "INBOX", senderName = "A", senderEmail = "a@ex.at", recipient = "me@ex.at", subject = "Projekt", body = "1", timestamp = 1000L, isRead = true)
        val m2 = MessageEntity(id = 2, accountId = 1, folder = "INBOX", senderName = "B", senderEmail = "b@ex.at", recipient = "me@ex.at", subject = "Re: Projekt", body = "2", timestamp = 2000L, isRead = false)
        val groups = com.example.ui.components.groupIntoConversations(listOf(m1, m2))
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].count)
        assertEquals(2L, groups[0].latest.id)
        assertTrue(groups[0].hasUnread)

        val imgHtml = "<img src=\"https://a.example/1.png\"><img src='https://b.example/px.gif'><div style=\"background:url(https://c.example/bg.jpg)\"></div>"
        assertEquals(3, com.example.ui.screens.countRemoteImages(imgHtml))
    }

    @Test
    fun `inline cid resolver parses bodystructure inline images and replaces src with data uri`() {
        val sample = "* 1 FETCH (UID 7 BODYSTRUCTURE ((\"TEXT\" \"HTML\" (\"CHARSET\" \"UTF-8\") NIL NIL \"QUOTED-PRINTABLE\" 200 5)" +
            "(\"IMAGE\" \"PNG\" (\"NAME\" \"logo.png\") \"<logo123@ex.at>\" NIL \"BASE64\" 1024 NIL (\"INLINE\" (\"FILENAME\" \"logo.png\")))" +
            " \"RELATED\"))"
        val parts = com.example.util.ImapProtocolHelpers.parseBodyStructureAttachments(sample)
        assertEquals(1, parts.size)
        assertTrue(parts[0].isInline)
        assertEquals("logo123@ex.at", parts[0].contentId)
        assertEquals("2", parts[0].partId)

        val html = "<p>Hi</p><img src=\"cid:logo123@ex.at\">"
        val cids = com.example.util.InlineCidResolver.extractReferencedCids(html)
        assertEquals(setOf("logo123@ex.at"), cids)
        val dataUri = com.example.util.InlineCidResolver.buildDataUri("image/png", byteArrayOf(1, 2, 3))
        val replaced = com.example.util.InlineCidResolver.replaceCidsWithDataUris(html, mapOf("LOGO123@EX.AT" to dataUri))
        assertTrue(replaced.contains("data:image/png;base64,"))
        assertFalse(replaced.contains("cid:logo123@ex.at"))
        assertTrue(com.example.ui.screens.shouldAllowWebViewResource(dataUri, allowRemoteImages = false))
        assertFalse(com.example.ui.screens.shouldAllowWebViewResource("data:text/html,<script>alert(1)</script>", allowRemoteImages = false))
    }

    @Test
    fun `modified utf7 round trip encodes and decodes custom folder names`() {
        val names = listOf("Verträge", "Kunden & Partner", "Archiv/2026", "Rechnungen")
        names.forEach { original ->
            val encoded = com.example.util.ImapProtocolHelpers.encodeModifiedUtf7(original)
            val decoded = com.example.util.ImapProtocolHelpers.decodeModifiedUtf7(encoded)
            assertEquals(original, decoded)
        }
    }

    @Test
    fun `search query parser evaluates operators and free text accurately`() {
        val msg = MessageEntity(
            id = 10,
            accountId = 1,
            folder = "SENT",
            senderName = "Alice Weber",
            senderEmail = "alice@example.at",
            recipient = "bob@example.de",
            subject = "Jahresrechnung 2026",
            body = "Im Anhang das PDF.",
            timestamp = 1767225600000L, // 2026-01-01 UTC
            isRead = false,
            isStarred = true,
            hasAttachments = true
        )
        val parsed = com.example.util.SearchQueryParser.parse("from:alice has:attachment is:unread is:starred folder:SENT Jahresrechnung")
        assertTrue(parsed.requiresAllFolders)
        assertTrue(com.example.util.SearchQueryParser.matches(msg, parsed))

        val wrongSender = com.example.util.SearchQueryParser.parse("from:charlie")
        assertFalse(com.example.util.SearchQueryParser.matches(msg, wrongSender))

        val wrongFolder = com.example.util.SearchQueryParser.parse("folder:INBOX")
        assertFalse(com.example.util.SearchQueryParser.matches(msg, wrongFolder))
    }

    @Test
    fun `eml exporter generates rfc5322 headers multipart html and safe filename`() {
        val msg = MessageEntity(
            id = 5,
            accountId = 1,
            folder = "INBOX",
            senderName = "Max Mustermann",
            senderEmail = "max@example.at",
            recipient = "me@example.at",
            cc = "team@example.at",
            subject = "Vertrag / 2026: Final?",
            body = "Hallo Welt",
            bodyHtml = "<p>Hallo <b>Welt</b></p>",
            timestamp = 1767225600000L,
            messageIdHeader = "<msg-5@example.at>",
            inReplyTo = "<msg-4@example.at>"
        )
        val eml = com.example.util.EmlExporter.buildEml(msg)
        assertTrue(eml.contains("From: \"Max Mustermann\" <max@example.at>\r\n"))
        assertTrue(eml.contains("To: me@example.at\r\n"))
        assertTrue(eml.contains("Cc: team@example.at\r\n"))
        assertTrue(eml.contains("Message-ID: <msg-5@example.at>\r\n"))
        assertTrue(eml.contains("In-Reply-To: <msg-4@example.at>\r\n"))
        assertTrue(eml.contains("multipart/alternative"))
        assertTrue(eml.contains("text/html"))

        val fname = com.example.util.EmlExporter.suggestFilename(msg.subject)
        assertTrue(fname.endsWith(".eml"))
        assertFalse(fname.contains("/"))
    }

    @Test
    fun `settings backup encrypts decrypts rejects wrong passphrase and excludes secrets`() {
        val accounts = listOf(
            AccountEntity(
                id = 1,
                providerName = "IMAP",
                email = "me@example.at",
                imapHost = "imap.example.at",
                smtpHost = "smtp.example.at",
                displayName = "Me",
                signature = "LG Me",
                vacationTemplate = "Bin im Urlaub",
                isAuthenticated = true
            )
        )
        val templates = listOf(com.example.data.TemplateEntity(id = 1, title = "Danke", content = "Vielen Dank!"))
        val settings = com.example.data.MailisSettings(
            themeMode = com.example.data.ThemeMode.DARK,
            undoSendDelaySeconds = 10,
            appLockEnabled = true
        )

        val serialized = com.example.util.SettingsBackupManager.serializePayload(accounts, templates, settings)
        assertFalse(serialized.contains("\"password\":", ignoreCase = true))
        assertFalse(serialized.contains("\"refreshToken\":", ignoreCase = true))
        assertFalse(serialized.contains("\"accessToken\":", ignoreCase = true))
        assertFalse(serialized.contains("\"clientSecret\":", ignoreCase = true))

        val encrypted = com.example.util.SettingsBackupManager.exportEncrypted(accounts, templates, settings, "sicheres-pw").getOrThrow()
        assertFalse(encrypted.contains("me@example.at"))

        val restored = com.example.util.SettingsBackupManager.importEncrypted(encrypted, "sicheres-pw").getOrThrow()
        assertEquals(1, restored.accounts.size)
        assertEquals("me@example.at", restored.accounts[0].email)
        assertEquals("Bin im Urlaub", restored.accounts[0].vacationTemplate)
        assertFalse(restored.accounts[0].isAuthenticated)
        assertEquals(1, restored.templates.size)
        assertEquals(com.example.data.ThemeMode.DARK, restored.settings.themeMode)
        assertTrue(restored.settings.appLockEnabled)

        val wrong = com.example.util.SettingsBackupManager.importEncrypted(encrypted, "falsches-pw")
        assertTrue(wrong.isFailure)
    }

    @Test
    fun `outbox scheduler presets signature idempotency lock grace and folder sanitizer work`() {
        val now = 1_767_260_000_000L
        assertTrue(com.example.util.OutboxScheduler.isDueToSend(0L, now))
        assertTrue(com.example.util.OutboxScheduler.isDueToSend(now - 1000L, now))
        assertFalse(com.example.util.OutboxScheduler.isDueToSend(now + 60_000L, now))

        val presets = com.example.util.OutboxScheduler.computePresetTimes(now)
        assertTrue(presets.size >= 3)
        assertTrue(presets.all { it.triggerAtMs > now })

        val sig = "Beste Grüße,\nMax"
        val once = com.example.util.OutboxScheduler.appendSignatureIfMissing("Hallo", sig)
        val twice = com.example.util.OutboxScheduler.appendSignatureIfMissing(once, sig)
        assertEquals(once, twice)

        assertFalse(com.example.util.OutboxScheduler.shouldRelockAfterBackground(true, now - 10_000L, now))
        assertTrue(com.example.util.OutboxScheduler.shouldRelockAfterBackground(true, now - 35_000L, now))
        assertFalse(com.example.util.OutboxScheduler.shouldRelockAfterBackground(false, now - 120_000L, now))

        assertNull(com.example.util.OutboxScheduler.sanitizeFolderName("INBOX"))
        assertNull(com.example.util.OutboxScheduler.sanitizeFolderName("   "))
        assertEquals("Rechnungen 2026", com.example.util.OutboxScheduler.sanitizeFolderName("Rechnungen 2026"))
    }
}
