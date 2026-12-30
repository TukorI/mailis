package com.example.util

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.data.AppPreferences
import com.example.data.EmailDatabase
import com.example.data.MessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles Quick Reply (RemoteInput) and Mark-as-Read actions directly from push notifications.
 */
class QuickReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val messageId = intent.getLongExtra(NotificationHelper.EXTRA_MESSAGE_ID, -1L)
        val notificationId = intent.getIntExtra(NotificationHelper.EXTRA_NOTIFICATION_ID, 0)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val db = EmailDatabase.getDatabase(appContext)
                when (intent.action) {
                    NotificationHelper.ACTION_MARK_READ -> {
                        if (messageId > 0L) {
                            db.messageDao().setReadStatus(messageId, true)
                        }
                        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        manager.cancel(notificationId)
                    }

                    NotificationHelper.ACTION_QUICK_REPLY -> {
                        val replyText = RemoteInput.getResultsFromIntent(intent)
                            ?.getCharSequence(NotificationHelper.KEY_TEXT_REPLY)
                            ?.toString()
                            ?.trim()
                            ?.take(10_000)
                        if (!replyText.isNullOrBlank()) {
                            val accountId = intent.getLongExtra(NotificationHelper.EXTRA_ACCOUNT_ID, 0L)
                            val senderEmail = intent.getStringExtra(NotificationHelper.EXTRA_SENDER_EMAIL).orEmpty()
                            val subject = intent.getStringExtra(NotificationHelper.EXTRA_SUBJECT).orEmpty()
                            val encryptLocally = AppPreferences(appContext).settings.first().isDbEncryptionEnabled
                            val account = (if (accountId > 0L) db.accountDao().getAccountById(accountId) else db.accountDao().getDefaultAccount())
                                ?: return@launch
                            val finalBody = if (account.signatureEnabled && account.signature.isNotBlank()) {
                                "$replyText\n\n${account.signature}"
                            } else {
                                replyText
                            }
                            val replySubject = if (subject.startsWith("Re:", ignoreCase = true)) subject else "Re: $subject"
                            val credStore = CredentialStore(appContext)
                            val auth: ImapAuth? = if (account.isMicrosoftOAuth()) {
                                var tokens = credStore.getOAuthTokens(account.id)
                                if (tokens != null && (tokens.accessToken.isBlank() || tokens.expiresAtMs <= System.currentTimeMillis() + 60_000L)) {
                                    tokens = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken).getOrNull()?.also {
                                        credStore.saveOAuthTokens(account.id, it)
                                    }
                                }
                                tokens?.accessToken?.takeIf { it.isNotBlank() }?.let { ImapAuth.OAuth2(it) }
                            } else {
                                credStore.getPassword(account.id)?.takeIf { it.isNotBlank() }?.let { ImapAuth.Password(it) }
                            }
                            if (auth != null) {
                                RealSmtpClient.sendEmail(
                                    rawHost = account.smtpHost,
                                    port = account.smtpPort,
                                    fromEmail = account.email,
                                    fromName = account.displayName.ifBlank { account.email.substringBefore("@") },
                                    toEmail = senderEmail,
                                    subject = replySubject,
                                    body = finalBody,
                                    auth = auth
                                )
                            }
                            val storedBody = if (encryptLocally) CryptoStorage.encrypt(finalBody) else finalBody
                            db.messageDao().insertMessage(
                                MessageEntity(
                                    accountId = account.id,
                                    folder = "SENT",
                                    senderName = "Ich",
                                    senderEmail = account.email,
                                    recipient = senderEmail,
                                    subject = replySubject,
                                    body = storedBody,
                                    timestamp = System.currentTimeMillis(),
                                    isRead = true,
                                    isSigned = false,
                                    pgpStatus = "NONE"
                                )
                            )
                            if (messageId > 0L) {
                                db.messageDao().setReadStatus(messageId, true)
                            }
                            NotificationHelper.showReplyConfirmation(context, notificationId, senderEmail)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
