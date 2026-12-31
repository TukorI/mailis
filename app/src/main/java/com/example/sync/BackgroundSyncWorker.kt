package com.example.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.AccountEntity
import com.example.data.AttachmentItem
import com.example.data.EmailRepository
import com.example.data.MessageEntity
import com.example.util.CredentialStore
import com.example.util.ImapAuth
import com.example.util.MarkdownFormatter
import com.example.util.MicrosoftOAuthManager
import com.example.util.OutboxScheduler
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import java.util.concurrent.TimeUnit

/**
 * 100% FLOSS background IMAP sync & outbox flush powered by AndroidX WorkManager
 * (no Google Play Services / FCM required).
 */
class BackgroundSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = EmailRepository(applicationContext)
        val credentialStore = CredentialStore(applicationContext)
        val accounts = repo.getAllAccountsOnce().filter { it.isAuthenticated }
        if (accounts.isEmpty()) return Result.success()

        // 1. Flush queued offline outbox messages first
        flushOutbox(repo, credentialStore, accounts)

        // 2. Fetch INBOX for each authenticated account and collect genuinely new unread emails
        val newUnreadMessages = mutableListOf<MessageEntity>()
        for (account in accounts) {
            val auth = resolveAuth(credentialStore, account) ?: continue
            val fetch = RealImapClient.fetchFolder(
                rawHost = account.imapHost,
                port = account.imapPort,
                email = account.email,
                auth = auth,
                logicalFolder = "INBOX",
                fetchLimit = RealImapClient.DEFAULT_FETCH_LIMIT
            ).getOrNull() ?: continue

            val fetchedUids = mutableSetOf<Long>()
            for (item in fetch.emails) {
                fetchedUids.add(item.serverUid)
                val existing = repo.findByServerUid(account.id, "INBOX", item.serverUid)
                    ?: repo.findLocalMovedMatch(account.id, "INBOX", item.senderEmail, item.subject, item.timestamp)
                val encodedAttachments = AttachmentItem.encodeList(item.attachments)
                if (existing == null) {
                    val entity = MessageEntity(
                        accountId = account.id,
                        folder = "INBOX",
                        senderName = item.senderName,
                        senderEmail = item.senderEmail,
                        recipient = item.recipient,
                        cc = item.cc,
                        subject = item.subject,
                        body = item.body,
                        timestamp = item.timestamp,
                        isRead = item.isRead,
                        isStarred = item.isStarred,
                        hasAttachments = item.hasAttachments,
                        attachmentName = encodedAttachments,
                        requestReadReceipt = item.requestReadReceipt,
                        serverUid = item.serverUid,
                        bodyHtml = item.bodyHtml,
                        messageIdHeader = item.messageIdHeader,
                        inReplyTo = item.inReplyTo,
                        referencesHeader = item.referencesHeader
                    )
                    val insertedId = repo.insertMessage(entity)
                    if (!item.isRead) {
                        newUnreadMessages.add(entity.copy(id = insertedId))
                    }
                } else {
                    repo.updateMessage(
                        existing.copy(
                            serverUid = item.serverUid,
                            isRead = item.isRead,
                            isStarred = item.isStarred,
                            hasAttachments = item.hasAttachments,
                            attachmentName = encodedAttachments ?: existing.attachmentName,
                            bodyHtml = item.bodyHtml ?: existing.bodyHtml,
                            cc = item.cc.ifBlank { existing.cc },
                            messageIdHeader = item.messageIdHeader ?: existing.messageIdHeader
                        )
                    )
                }
            }
            if (fetch.mailboxExists) {
                val minUid = if (fetch.fetchedFromStart) null else fetchedUids.minOrNull()
                repo.deleteMissingServerMessages(account.id, "INBOX", fetchedUids, minUid)
            }
        }

        if (newUnreadMessages.isNotEmpty()) {
            MailNotificationHelper.showNewMessagesNotifications(applicationContext, newUnreadMessages)
        }
        return Result.success()
    }

    private suspend fun flushOutbox(
        repo: EmailRepository,
        credentialStore: CredentialStore,
        accounts: List<AccountEntity>
    ) {
        val queued = repo.getOutboxMessagesOnce()
        val now = System.currentTimeMillis()
        for (msg in queued) {
            if (!OutboxScheduler.isDueToSend(msg.scheduledAtMs, now)) continue
            val account = accounts.find { it.id == msg.accountId } ?: continue
            val auth = resolveAuth(credentialStore, account) ?: continue
            val htmlBody = msg.bodyHtml ?: if (MarkdownFormatter.hasMarkdownFormatting(msg.body)) {
                MarkdownFormatter.toHtml(msg.body)
            } else null

            val sendRes = RealSmtpClient.sendEmail(
                rawHost = account.smtpHost,
                port = account.smtpPort,
                fromEmail = account.email,
                fromName = account.displayName.ifBlank { account.email.substringBefore("@") },
                toEmail = msg.recipient,
                ccEmail = msg.cc,
                bccEmail = msg.bcc,
                subject = msg.subject,
                body = msg.body,
                auth = auth,
                requestReadReceipt = msg.requestReadReceipt,
                htmlBody = htmlBody,
                inReplyTo = msg.inReplyTo,
                references = msg.referencesHeader
            )
            if (sendRes.isSuccess) {
                val payload = sendRes.getOrThrow()
                var sentUid: Long? = null
                if (!providerAutoSavesSent(account.imapHost)) {
                    sentUid = RealImapClient.appendMessage(
                        rawHost = account.imapHost,
                        port = account.imapPort,
                        email = account.email,
                        auth = auth,
                        logicalFolder = "SENT",
                        rfc5322 = payload.rawRfc5322,
                        flags = listOf("\\Seen")
                    ).getOrNull()
                }
                repo.updateMessage(
                    msg.copy(
                        folder = "SENT",
                        timestamp = System.currentTimeMillis(),
                        serverUid = sentUid,
                        messageIdHeader = payload.messageId,
                        bcc = "",
                        scheduledAtMs = 0L
                    )
                )
            }
        }
    }

    private suspend fun resolveAuth(store: CredentialStore, account: AccountEntity): ImapAuth? {
        return if (account.isMicrosoftOAuth()) {
            val tokens = store.getOAuthTokens(account.id) ?: return null
            val active = if (tokens.isExpiredSoon()) {
                val refreshed = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken).getOrNull() ?: return null
                if (!store.saveOAuthTokens(account.id, refreshed)) return null
                refreshed
            } else {
                tokens
            }
            ImapAuth.OAuth2(active.accessToken)
        } else {
            val pw = store.getPassword(account.id) ?: return null
            ImapAuth.Password(pw)
        }
    }

    companion object {
        fun providerAutoSavesSent(imapHost: String): Boolean {
            val host = imapHost.lowercase()
            return host.contains("gmail.com") ||
                host.contains("googlemail.com") ||
                host.contains("office365.com") ||
                host.contains("outlook.com")
        }
    }
}

object BackgroundSyncScheduler {
    private const val WORK_NAME = "mailis_periodic_imap_sync"

    fun schedule(context: Context, intervalMinutes: Int) {
        val workManager = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
        if (intervalMinutes <= 0) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val safeMinutes = intervalMinutes.coerceAtLeast(15).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<BackgroundSyncWorker>(safeMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleOneTimeOutboxFlush(context: Context, delayMs: Long) {
        val workManager = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
        val safeDelayMs = delayMs.coerceAtLeast(1_000L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<BackgroundSyncWorker>()
            .setInitialDelay(safeDelayMs, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniqueWork(
            "mailis_scheduled_outbox_flush",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
