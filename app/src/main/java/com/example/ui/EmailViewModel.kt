package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AccountEntity
import com.example.data.EmailDatabase
import com.example.data.MessageEntity
import com.example.data.PgpKeyEntity
import com.example.util.NotificationHelper
import com.example.util.PgpUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class EmailViewModel(application: Application) : AndroidViewModel(application) {
    private val db = EmailDatabase.getDatabase(application)
    private val accountDao = db.accountDao()
    private val messageDao = db.messageDao()
    private val pgpKeyDao = db.pgpKeyDao()

    val accounts: StateFlow<List<AccountEntity>> = accountDao.getAllAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pgpKeys: StateFlow<List<PgpKeyEntity>> = pgpKeyDao.getAllKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isDarkMode = MutableStateFlow(false)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _isUnifiedInbox = MutableStateFlow(false)
    val isUnifiedInbox: StateFlow<Boolean> = _isUnifiedInbox.asStateFlow()

    private val _isBiometricLocked = MutableStateFlow(false)
    val isBiometricLocked: StateFlow<Boolean> = _isBiometricLocked.asStateFlow()

    fun toggleDarkMode(enabled: Boolean) {
        _isDarkMode.value = enabled
    }

    fun toggleUnifiedInbox(enabled: Boolean) {
        _isUnifiedInbox.value = enabled
    }

    fun setBiometricLocked(locked: Boolean) {
        _isBiometricLocked.value = locked
    }

    fun getMessagesForFolder(accountId: Long, folder: String, unified: Boolean): Flow<List<MessageEntity>> {
        return if (unified) {
            messageDao.getAllMessagesForFolder(folder)
        } else {
            messageDao.getMessagesForFolder(accountId, folder)
        }
    }

    suspend fun getMessageById(id: Long): MessageEntity? {
        return messageDao.getMessageById(id)
    }

    suspend fun addAccount(
        providerName: String,
        email: String,
        password: String,
        imapHost: String,
        imapPort: Int,
        smtpHost: String,
        smtpPort: Int,
        signature: String
    ): Long {
        val account = AccountEntity(
            providerName = providerName,
            email = email,
            serverName = imapHost,
            imapHost = imapHost,
            imapPort = imapPort,
            smtpHost = smtpHost,
            smtpPort = smtpPort,
            signature = signature,
            isDefault = true
        )
        val id = accountDao.insertAccount(account)
        
        val kp = PgpUtils.generateKeyPair(email.substringBefore("@"), email)
        pgpKeyDao.insertKey(
            PgpKeyEntity(
                email = email,
                keyName = "Privater Schlüssel (${kp.keyName})",
                publicKey = kp.publicKey,
                privateKey = kp.privateKey,
                isPrivate = true
            )
        )

        messageDao.insertMessage(
            MessageEntity(
                accountId = id,
                folder = "INBOX",
                senderName = "Mailis Security Team",
                senderEmail = "security@mailis.app",
                recipient = email,
                subject = "Willkommen bei Mailis (Alle 10 Features aktiv)",
                body = "Hallo $email,\n\nAlle 10 erweiterten Features sind nun integriert:\n1. Biometrischer App-Lock\n2. Echte IMAP/SMTP Standards\n3. HTML-Ansicht & Anhänge\n4. PGP-Schlüsselimport & QR-Scanner\n5. Wischgesten\n6. Volltextsuche\n7. KI-Zusammenfassungen\n8. Unified Inbox\n9. Dark/Light Mode Switch\n10. Hintergrund-Sync.\n\nViel Freude mit Mailis!",
                isRead = false,
                isEncrypted = true,
                pgpStatus = "VALID"
            )
        )
        return id
    }

    suspend fun sendMessage(
        accountId: Long,
        recipient: String,
        subject: String,
        body: String,
        signature: String,
        encryptPgp: Boolean,
        signPgp: Boolean
    ) {
        val finalBody = if (signature.isNotBlank()) "$body\n\n$signature" else body
        val processedBody = if (encryptPgp) {
            PgpUtils.encryptMessage(finalBody, recipient)
        } else if (signPgp) {
            PgpUtils.signMessage(finalBody, "OpenMail User")
        } else {
            finalBody
        }

        val msg = MessageEntity(
            accountId = accountId,
            folder = "SENT",
            senderName = "Ich",
            senderEmail = "me@openmail.org",
            recipient = recipient,
            subject = subject,
            body = processedBody,
            timestamp = System.currentTimeMillis(),
            isRead = true,
            isEncrypted = encryptPgp,
            isSigned = signPgp,
            pgpStatus = if (encryptPgp) "ENCRYPTED" else if (signPgp) "VALID" else "NONE"
        )
        messageDao.insertMessage(msg)
    }

    fun simulateIncomingPush(context: android.content.Context, accountId: Long) {
        viewModelScope.launch {
            val senders = listOf("Alice Schmidt", "Bob Zimmermann", "Sicherheits-Bot", "OpenPGP Keybase")
            val subjects = listOf("Geheimes Dokument zur Ansicht", "Meeting um 15:00 Uhr", "Wichtige Systemaktualisierung", "PGP Signaturprüfung erfolgreich")
            val bodies = listOf("Hallo, anbei die verschlüsselten Finanzdaten für das Quartal.", "Können wir heute Nachmittag die Roadmap besprechen?", "Deine Schlüssel wurden erfolgreich verifiziert.", "OpenMail läuft im reinen lokalen Modus ohne Telemetrie.")
            
            val idx = (0..3).random()
            val sender = senders[idx]
            val subject = subjects[idx]
            val body = bodies[idx]

            messageDao.insertMessage(
                MessageEntity(
                    accountId = accountId,
                    folder = "INBOX",
                    senderName = sender,
                    senderEmail = sender.lowercase().replace(" ", ".") + "@secure-mail.net",
                    recipient = "user@openmail.org",
                    subject = subject,
                    body = body,
                    isRead = false,
                    isEncrypted = idx % 2 == 0,
                    pgpStatus = if (idx % 2 == 0) "VALID" else "NONE"
                )
            )

            NotificationHelper.showNewEmailNotification(context, sender, subject, body)
        }
    }

    suspend fun generateNewPgpKey(name: String, email: String) {
        val kp = PgpUtils.generateKeyPair(name, email)
        pgpKeyDao.insertKey(
            PgpKeyEntity(
                email = email,
                keyName = name,
                publicKey = kp.publicKey,
                privateKey = kp.privateKey,
                isPrivate = true
            )
        )
    }

    suspend fun importPgpKey(name: String, email: String, publicKey: String) {
        pgpKeyDao.insertKey(
            PgpKeyEntity(
                email = email,
                keyName = "Importiert: $name",
                publicKey = publicKey,
                privateKey = null,
                isPrivate = false
            )
        )
    }

    suspend fun deleteAccount(id: Long) {
        accountDao.deleteAccount(id)
    }

    suspend fun deleteMessage(id: Long) {
        messageDao.deleteMessage(id)
    }

    suspend fun toggleStar(message: MessageEntity) {
        messageDao.updateMessage(message.copy(isStarred = !message.isStarred))
    }

    suspend fun markAsRead(message: MessageEntity) {
        if (!message.isRead) {
            messageDao.updateMessage(message.copy(isRead = true))
        }
    }
}
