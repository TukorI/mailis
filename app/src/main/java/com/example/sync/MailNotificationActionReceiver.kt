package com.example.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.data.AccountEntity
import com.example.data.EmailRepository
import com.example.util.CredentialStore
import com.example.util.ImapAuth
import com.example.util.MicrosoftOAuthManager
import com.example.util.RealImapClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles quick notification actions (Mark as read / Move to trash) in the background
 * and synchronizes them to IMAP without opening the UI.
 */
class MailNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val messageId = intent.getLongExtra(MailNotificationHelper.EXTRA_ACTION_MESSAGE_ID, -1L)
        val notifId = intent.getIntExtra(MailNotificationHelper.EXTRA_NOTIFICATION_ID, -1)
        if (messageId <= 0L) return

        if (notifId > 0) {
            runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = EmailRepository(appContext)
                val msg = repo.getMessageById(messageId) ?: return@launch
                val account = repo.getAllAccountsOnce().find { it.id == msg.accountId }
                val auth = account?.let { resolveAuth(appContext, it) }

                when (action) {
                    MailNotificationHelper.ACTION_MARK_READ -> {
                        repo.setReadStatus(msg.id, true)
                        val uid = msg.serverUid
                        if (account != null && auth != null && uid != null && uid > 0L) {
                            RealImapClient.setFlag(
                                rawHost = account.imapHost,
                                port = account.imapPort,
                                email = account.email,
                                auth = auth,
                                logicalFolder = msg.folder,
                                uid = uid,
                                flag = "\\Seen",
                                add = true
                            )
                        }
                    }
                    MailNotificationHelper.ACTION_DELETE -> {
                        val targetFolder = if (msg.folder == "TRASH") null else "TRASH"
                        if (targetFolder == null) {
                            repo.deleteMessage(msg.id)
                        } else {
                            repo.updateMessage(msg.copy(folder = targetFolder, serverUid = null))
                        }
                        val uid = msg.serverUid
                        if (account != null && auth != null && uid != null && uid > 0L) {
                            val moveRes = RealImapClient.moveOrDeleteMessage(
                                rawHost = account.imapHost,
                                port = account.imapPort,
                                email = account.email,
                                auth = auth,
                                sourceLogicalFolder = msg.folder,
                                uid = uid,
                                targetLogicalFolder = targetFolder
                            )
                            val newUid = moveRes.getOrNull()
                            if (targetFolder != null && newUid != null && newUid > 0L) {
                                repo.updateMessage(msg.copy(folder = targetFolder, serverUid = newUid))
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun resolveAuth(context: Context, account: AccountEntity): ImapAuth? {
        val store = CredentialStore(context)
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
}
