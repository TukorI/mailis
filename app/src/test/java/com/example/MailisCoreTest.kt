package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AccountEntity
import com.example.data.EmailRepository
import com.example.data.MessageEntity
import com.example.util.MarkdownFormatter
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

        val noisy = """
            Hallo Max!
            [https://crm.example.com/track/click/1234567890abcdef1234567890abcdef?utm_source=email]
            Zum Shop (https://shop.example.at/?utm_source=email&utm_medium=newsletter&utm_campaign=sale)
            ----------------------------------------
            Alles Gute!
        """.trimIndent()
        val cleaned = RealImapClient.cleanPlainText(noisy)
        assertTrue(cleaned.contains("Hallo Max!"))
        assertTrue(cleaned.contains("Alles Gute!"))
        assertFalse(cleaned.contains("utm_source"))
        assertFalse(cleaned.contains("----"))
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
            serverName = "mail.outlook-fan.example.org",
            imapHost = "mail.outlook-fan.example.org",
            smtpHost = "smtp.example.org"
        )
        assertFalse(custom.isMicrosoftOAuth())

        val outlook = custom.copy(providerName = "Outlook", authType = AccountEntity.AUTH_OAUTH2_MICROSOFT)
        assertTrue(outlook.isMicrosoftOAuth())
    }

    @Test
    fun `translator rejects blank endpoint instead of calling paid public server`() = runBlocking {
        val res = TranslatorClient.translate("Hello world", "de", "")
        assertTrue(res.isFailure)
    }

    @Test
    fun `deleting account removes associated messages and moved message matches cleanly`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EmailRepository(context)
        val accId = repo.insertAccount(
            AccountEntity(
                providerName = "Benutzerdefiniert",
                email = "test-delete@example.at",
                serverName = "imap.example.at",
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
}
