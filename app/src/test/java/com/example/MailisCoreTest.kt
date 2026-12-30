package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AccountEntity
import com.example.data.EmailRepository
import com.example.data.MessageEntity
import com.example.data.PgpKeyEntity
import com.example.util.PgpBackupCrypto
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `translator rejects blank endpoint instead of calling paid public server`() = runBlocking {
        val res = TranslatorClient.translate("Hello world", "de", "")
        assertTrue(res.isFailure)
    }

    @Test
    fun `pgp backup crypto roundtrips encrypted keyring`() {
        val sampleKey = PgpKeyEntity(
            email = "max@example.at",
            keyName = "Max Weber",
            publicKey = "-----BEGIN PGP PUBLIC KEY BLOCK-----\nABC\n-----END PGP PUBLIC KEY BLOCK-----",
            privateKey = "-----BEGIN PGP PRIVATE KEY BLOCK-----\nXYZ\n-----END PGP PRIVATE KEY BLOCK-----",
            isPrivate = true,
            fingerprint = "ABCD 1234 EF56"
        )
        val armored = PgpBackupCrypto.exportKeyring(listOf(sampleKey), "sicheresPasswort123")
        assertTrue(armored.contains("BEGIN MAILIS PGP BACKUP"))
        val restored = PgpBackupCrypto.importKeyring(armored, "sicheresPasswort123").getOrThrow()
        assertEquals(1, restored.size)
        assertEquals("max@example.at", restored.first().email)
        assertEquals(sampleKey.privateKey, restored.first().privateKey)
        assertTrue(PgpBackupCrypto.importKeyring(armored, "falschesPasswort").isFailure)
    }

    @Test
    fun `deleting account removes associated messages`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EmailRepository(context)
        val accId = repo.insertAccount(
            AccountEntity(
                providerName = "Custom",
                email = "test-delete@example.at",
                serverName = "imap.example.at",
                imapHost = "imap.example.at",
                smtpHost = "smtp.example.at",
                displayName = "Test"
            )
        )
        repo.insertMessage(
            MessageEntity(
                accountId = accId,
                folder = "INBOX",
                senderName = "Sender",
                senderEmail = "s@example.at",
                recipient = "test-delete@example.at",
                subject = "Hello",
                body = "Body"
            ),
            encryptLocally = false
        )
        assertEquals(1, repo.getMessagesForFolder(accId, "INBOX", unified = false).first().size)

        repo.deleteAccount(accId)
        assertEquals(0, repo.getMessagesForFolder(accId, "INBOX", unified = false).first().size)
    }
}
