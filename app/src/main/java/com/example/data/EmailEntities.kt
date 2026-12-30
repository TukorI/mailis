package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val providerName: String,
    val email: String,
    val serverName: String,
    val imapHost: String,
    val imapPort: Int = 993,
    val smtpHost: String,
    val smtpPort: Int = 465,
    val displayName: String = "",
    val signature: String = "--\nGesendet mit Mailis",
    val signatureEnabled: Boolean = true,
    val isAuthenticated: Boolean = false,
    val isDefault: Boolean = false,
    val authType: String = AUTH_PASSWORD
) {
    fun isMicrosoftOAuth(): Boolean =
        authType == AUTH_OAUTH2_MICROSOFT ||
            providerName.equals("Outlook", ignoreCase = true) ||
            imapHost.contains("office365", ignoreCase = true) ||
            imapHost.contains("outlook", ignoreCase = true)

    companion object {
        const val AUTH_PASSWORD = "PASSWORD"
        const val AUTH_OAUTH2_MICROSOFT = "OAUTH2_MICROSOFT"
    }
}

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountId: Long,
    val folder: String, // INBOX, SENT, DRAFTS, TRASH, ARCHIVE
    val senderName: String,
    val senderEmail: String,
    val recipient: String,
    val subject: String,
    val body: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val isStarred: Boolean = false,
    val isEncrypted: Boolean = false,
    val isSigned: Boolean = false,
    val pgpStatus: String = "NONE",
    val hasAttachments: Boolean = false,
    val attachmentName: String? = null, // JSON-encoded or serialized list of AttachmentItem
    val requestReadReceipt: Boolean = false,
    val readReceiptConfirmed: Boolean = false,
    val expiresAt: Long? = null,
    val isLocalProtected: Boolean = false,
    val serverUid: Long? = null,
    val bodyHtml: String? = null
)

@Entity(tableName = "pgp_keys")
data class PgpKeyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val email: String,
    val keyName: String,
    val publicKey: String,
    val privateKey: String?,
    val isPrivate: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val fingerprint: String? = null,
    val source: String = "LOCAL" // LOCAL, IMPORTED, KEYSERVER, WKD
)

@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val content: String
)
