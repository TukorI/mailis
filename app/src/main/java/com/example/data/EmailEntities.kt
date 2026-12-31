package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val providerName: String,
    val email: String,
    val imapHost: String,
    val imapPort: Int = 993,
    val smtpHost: String,
    val smtpPort: Int = 465,
    val displayName: String = "",
    val signature: String = "",
    val signatureEnabled: Boolean = true,
    val vacationTemplate: String = "",
    val isAuthenticated: Boolean = false,
    val authType: String = AUTH_PASSWORD
) {
    fun isMicrosoftOAuth(): Boolean =
        authType == AUTH_OAUTH2_MICROSOFT ||
            providerName.equals("Outlook", ignoreCase = true)

    companion object {
        const val AUTH_PASSWORD = "PASSWORD"
        const val AUTH_OAUTH2_MICROSOFT = "OAUTH2_MICROSOFT"
    }
}

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountId: Long,
    val folder: String, // INBOX, SENT, DRAFTS, OUTBOX, TRASH, ARCHIVE, or custom IMAP folder
    val senderName: String,
    val senderEmail: String,
    val recipient: String,
    val subject: String,
    val body: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val isStarred: Boolean = false,
    val hasAttachments: Boolean = false,
    val attachmentName: String? = null, // JSON-encoded list of AttachmentItem
    val requestReadReceipt: Boolean = false,
    val readReceiptConfirmed: Boolean = false,
    val serverUid: Long? = null,
    val bodyHtml: String? = null,
    val cc: String = "",
    val bcc: String = "",
    val messageIdHeader: String? = null,
    val inReplyTo: String? = null,
    val referencesHeader: String? = null,
    val scheduledAtMs: Long = 0L
)

@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val content: String
)
