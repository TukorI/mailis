package com.example.data

import android.content.Context
import android.util.LruCache
import com.example.R
import com.example.util.CryptoStorage
import com.example.util.RealSmtpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.Locale

/**
 * Abstracts Room DAOs and transparently handles Android Keystore AES-256-GCM encryption
 * for locally cached message bodies and HTML content, using an in-memory bounded LRU cache
 * on Dispatchers.Default to eliminate repeated Keystore Binder IPC during scrolling/updates.
 */
class EmailRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = EmailDatabase.getDatabase(appContext)
    private val accountDao = db.accountDao()
    private val messageDao = db.messageDao()
    private val templateDao = db.templateDao()

    private val decryptCache = object : LruCache<String, String>(512) {}

    val accounts: Flow<List<AccountEntity>> = accountDao.getAllAccounts()
    val templates: Flow<List<TemplateEntity>> = templateDao.getAllTemplates()

    val knownContacts: Flow<List<String>> = messageDao.getRecentAddressRecords()
        .map { records ->
            val seen = LinkedHashMap<String, String>()
            fun register(raw: String) {
                raw.split(",", ";").forEach { token ->
                    val email = RealSmtpClient.sanitizeEmailAddress(token)
                    if (RealSmtpClient.isValidEmailAddress(email)) {
                        val key = email.lowercase(Locale.ROOT)
                        if (!seen.containsKey(key)) {
                            seen[key] = email
                        }
                    }
                }
            }
            records.forEach { rec ->
                register(rec.senderEmail)
                register(rec.recipient)
                register(rec.cc)
            }
            seen.values.toList()
        }
        .flowOn(Dispatchers.Default)

    fun getMessagesForFolder(accountId: Long, folder: String, unified: Boolean): Flow<List<MessageEntity>> {
        val source = if (unified) {
            messageDao.getAllMessagesForFolder(folder)
        } else {
            messageDao.getMessagesForFolder(accountId, folder)
        }
        return source
            .map { list -> list.map { decryptMessage(it, includeHtml = false) } }
            .flowOn(Dispatchers.Default)
    }

    fun getAllMessagesForScope(accountId: Long, unified: Boolean): Flow<List<MessageEntity>> {
        val source = if (unified) {
            messageDao.getAllMessages()
        } else {
            messageDao.getAllMessagesForAccount(accountId)
        }
        return source
            .map { list -> list.map { decryptMessage(it, includeHtml = false) } }
            .flowOn(Dispatchers.Default)
    }

    fun getFolderCounts(accountId: Long, unified: Boolean): Flow<Map<String, Int>> {
        val source = if (unified) messageDao.getAllFolderCounts() else messageDao.getFolderCounts(accountId)
        return source.map { list -> list.associate { it.folder to it.count } }
    }

    suspend fun getAllAccountsOnce(): List<AccountEntity> = accountDao.getAllAccountsOnce()

    suspend fun getOutboxMessagesOnce(): List<MessageEntity> =
        messageDao.getOutboxMessagesOnce().map { decryptMessage(it, includeHtml = true) }

    suspend fun getMessageById(id: Long): MessageEntity? {
        return messageDao.getMessageById(id)?.let { decryptMessage(it, includeHtml = true) }
    }

    suspend fun findByServerUid(accountId: Long, folder: String, serverUid: Long): MessageEntity? {
        return messageDao.findByServerUid(accountId, folder, serverUid)?.let { decryptMessage(it, includeHtml = true) }
    }

    suspend fun findByMessageIdHeader(accountId: Long, folder: String, messageIdHeader: String): MessageEntity? {
        return messageDao.findByMessageIdHeader(accountId, folder, messageIdHeader)
            ?.let { decryptMessage(it, includeHtml = true) }
    }

    suspend fun findLocalMovedMatch(
        accountId: Long,
        folder: String,
        senderEmail: String,
        subject: String,
        timestamp: Long
    ): MessageEntity? {
        return messageDao.findLocalMovedMatch(accountId, folder, senderEmail, subject, timestamp)
            ?.let { decryptMessage(it, includeHtml = true) }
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
        decryptCache.evictAll()
    }

    suspend fun insertMessage(message: MessageEntity, encryptLocally: Boolean = true): Long {
        val toStore = if (encryptLocally) {
            val encBody = CryptoStorage.encrypt(message.body)
            val encHtml = message.bodyHtml?.let { CryptoStorage.encrypt(it) }
            if (CryptoStorage.isEncrypted(encBody)) decryptCache.put(encBody, message.body)
            if (encHtml != null && CryptoStorage.isEncrypted(encHtml)) {
                decryptCache.put(encHtml, message.bodyHtml)
            }
            message.copy(body = encBody, bodyHtml = encHtml)
        } else {
            message
        }
        return messageDao.insertMessage(toStore)
    }

    suspend fun updateMessage(message: MessageEntity, encryptLocally: Boolean = true) {
        val toStore = if (encryptLocally) {
            val encBody = CryptoStorage.encrypt(message.body)
            val encHtml = message.bodyHtml?.let { CryptoStorage.encrypt(it) }
            if (CryptoStorage.isEncrypted(encBody)) decryptCache.put(encBody, message.body)
            if (encHtml != null && CryptoStorage.isEncrypted(encHtml)) {
                decryptCache.put(encHtml, message.bodyHtml)
            }
            message.copy(body = encBody, bodyHtml = encHtml)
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

    private fun decryptCached(stored: String): String {
        if (!CryptoStorage.isEncrypted(stored)) return stored
        decryptCache.get(stored)?.let { return it }
        val decrypted = CryptoStorage.decrypt(stored)
        decryptCache.put(stored, decrypted)
        return decrypted
    }

    private fun decryptMessage(msg: MessageEntity, includeHtml: Boolean): MessageEntity {
        val plainBody = decryptCached(msg.body)
        val plainHtml = if (includeHtml) {
            msg.bodyHtml?.let { decryptCached(it) }
        } else {
            msg.bodyHtml
        }
        return if (plainBody != msg.body || plainHtml != msg.bodyHtml) {
            msg.copy(body = plainBody, bodyHtml = plainHtml)
        } else {
            msg
        }
    }
}
