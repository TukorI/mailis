package com.example.data

import android.content.Context
import com.example.R
import com.example.util.CryptoStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Abstracts Room DAOs and transparently handles Android Keystore AES-256-GCM encryption
 * for locally cached message bodies and HTML content.
 */
class EmailRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = EmailDatabase.getDatabase(appContext)
    private val accountDao = db.accountDao()
    private val messageDao = db.messageDao()
    private val templateDao = db.templateDao()

    val accounts: Flow<List<AccountEntity>> = accountDao.getAllAccounts()
    val templates: Flow<List<TemplateEntity>> = templateDao.getAllTemplates()

    fun getMessagesForFolder(accountId: Long, folder: String, unified: Boolean): Flow<List<MessageEntity>> {
        val source = if (unified) {
            messageDao.getAllMessagesForFolder(folder)
        } else {
            messageDao.getMessagesForFolder(accountId, folder)
        }
        return source.map { list -> list.map { decryptMessage(it) } }
    }

    fun getFolderCounts(accountId: Long, unified: Boolean): Flow<Map<String, Int>> {
        val source = if (unified) messageDao.getAllFolderCounts() else messageDao.getFolderCounts(accountId)
        return source.map { list -> list.associate { it.folder to it.count } }
    }

    suspend fun getMessageById(id: Long): MessageEntity? {
        return messageDao.getMessageById(id)?.let { decryptMessage(it) }
    }

    suspend fun findByServerUid(accountId: Long, folder: String, serverUid: Long): MessageEntity? {
        return messageDao.findByServerUid(accountId, folder, serverUid)?.let { decryptMessage(it) }
    }

    suspend fun findLocalMovedMatch(
        accountId: Long,
        folder: String,
        senderEmail: String,
        subject: String,
        timestamp: Long
    ): MessageEntity? {
        return messageDao.findLocalMovedMatch(accountId, folder, senderEmail, subject, timestamp)
            ?.let { decryptMessage(it) }
    }

    suspend fun deleteMissingServerMessages(
        accountId: Long,
        folder: String,
        serverUids: Set<Long>,
        minServerUid: Long? = null
    ) {
        val local = messageDao.getMessagesForFolderOnce(accountId, folder)
        local.forEach { msg ->
            val uid = msg.serverUid ?: return@forEach
            val withinFetchedWindow = minServerUid == null || uid >= minServerUid
            if (withinFetchedWindow && uid !in serverUids) {
                messageDao.deleteMessage(msg.id)
            }
        }
    }

    suspend fun insertAccount(account: AccountEntity): Long = accountDao.insertAccount(account)

    suspend fun updateAccount(account: AccountEntity) = accountDao.updateAccount(account)

    suspend fun deleteAccount(id: Long) {
        messageDao.deleteMessagesForAccount(id)
        accountDao.deleteAccount(id)
    }

    suspend fun insertMessage(message: MessageEntity, encryptLocally: Boolean = true): Long {
        val toStore = if (encryptLocally) {
            message.copy(
                body = CryptoStorage.encrypt(message.body),
                bodyHtml = message.bodyHtml?.let { CryptoStorage.encrypt(it) }
            )
        } else {
            message
        }
        return messageDao.insertMessage(toStore)
    }

    suspend fun updateMessage(message: MessageEntity, encryptLocally: Boolean = true) {
        val toStore = if (encryptLocally) {
            message.copy(
                body = CryptoStorage.encrypt(message.body),
                bodyHtml = message.bodyHtml?.let { CryptoStorage.encrypt(it) }
            )
        } else {
            message
        }
        messageDao.updateMessage(toStore)
    }

    suspend fun setReadStatus(id: Long, isRead: Boolean) = messageDao.setReadStatus(id, isRead)

    suspend fun confirmReadReceipt(id: Long) = messageDao.confirmReadReceipt(id)

    suspend fun deleteMessage(id: Long) = messageDao.deleteMessage(id)

    suspend fun insertTemplate(template: TemplateEntity): Long = templateDao.insertTemplate(template)

    suspend fun updateTemplate(template: TemplateEntity) = templateDao.updateTemplate(template)

    suspend fun deleteTemplate(id: Long) = templateDao.deleteTemplate(id)

    suspend fun seedDefaultTemplatesIfEmpty() {
        if (templateDao.countTemplates() == 0) {
            templateDao.insertTemplate(
                TemplateEntity(
                    title = appContext.getString(R.string.default_template_1_title),
                    content = appContext.getString(R.string.default_template_1_body)
                )
            )
            templateDao.insertTemplate(
                TemplateEntity(
                    title = appContext.getString(R.string.default_template_2_title),
                    content = appContext.getString(R.string.default_template_2_body)
                )
            )
        }
    }

    private fun decryptMessage(msg: MessageEntity): MessageEntity {
        val plainBody = if (CryptoStorage.isEncrypted(msg.body)) CryptoStorage.decrypt(msg.body) else msg.body
        val plainHtml = msg.bodyHtml?.let { html ->
            if (CryptoStorage.isEncrypted(html)) CryptoStorage.decrypt(html) else html
        }
        return if (plainBody != msg.body || plainHtml != msg.bodyHtml) {
            msg.copy(body = plainBody, bodyHtml = plainHtml)
        } else {
            msg
        }
    }
}
