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

        assertEquals("Posteingang • 2 Konten", deCtx.getString(R.string.inbox_folder_accounts, deCtx.getString(R.string.folder_inbox), 2))
        assertEquals("Inbox • 2 accounts", enCtx.getString(R.string.inbox_folder_accounts, enCtx.getString(R.string.folder_inbox), 2))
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
    }
}
