package com.example.data

import android.content.Context
import com.example.util.CryptoStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Abstracts Room DAOs and transparently handles Android Keystore AES-256-GCM encryption
 * for message bodies and private PGP keys.
 */
class EmailRepository(context: Context) {
    private val db = EmailDatabase.getDatabase(context)
    private val accountDao = db.accountDao()
    private val messageDao = db.messageDao()
    private val pgpKeyDao = db.pgpKeyDao()
    private val templateDao = db.templateDao()

    val accounts: Flow<List<AccountEntity>> = accountDao.getAllAccounts()
    val templates: Flow<List<TemplateEntity>> = templateDao.getAllTemplates()

    val pgpKeys: Flow<List<PgpKeyEntity>> = pgpKeyDao.getAllKeys().map { list ->
        list.map { decryptKey(it) }
    }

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

    suspend fun insertAccount(account: AccountEntity): Long = accountDao.insertAccount(account)

    suspend fun updateAccount(account: AccountEntity) = accountDao.updateAccount(account)

    suspend fun deleteAccount(id: Long) {
        messageDao.deleteMessagesForAccount(id)
        accountDao.deleteAccount(id)
    }

    suspend fun insertMessage(message: MessageEntity, encryptLocally: Boolean): Long {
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

    suspend fun updateMessage(message: MessageEntity, encryptLocally: Boolean) {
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

    suspend fun moveToFolder(id: Long, folder: String) = messageDao.moveToFolder(id, folder)

    suspend fun setReadStatus(id: Long, isRead: Boolean) = messageDao.setReadStatus(id, isRead)

    suspend fun confirmReadReceipt(id: Long) = messageDao.confirmReadReceipt(id)

    suspend fun deleteMessage(id: Long) = messageDao.deleteMessage(id)

    suspend fun insertKey(key: PgpKeyEntity, encryptLocally: Boolean): Long {
        val toStore = if (encryptLocally && key.privateKey != null) {
            key.copy(privateKey = CryptoStorage.encrypt(key.privateKey))
        } else {
            key
        }
        return pgpKeyDao.insertKey(toStore)
    }

    suspend fun getAllKeysOnce(): List<PgpKeyEntity> = pgpKeyDao.getAllKeysOnce().map { decryptKey(it) }

    suspend fun findKeyByEmail(email: String): PgpKeyEntity? = pgpKeyDao.findKeyByEmail(email)?.let { decryptKey(it) }

    suspend fun deleteKey(id: Long) = pgpKeyDao.deleteKey(id)

    suspend fun insertTemplate(template: TemplateEntity): Long = templateDao.insertTemplate(template)

    suspend fun updateTemplate(template: TemplateEntity) = templateDao.updateTemplate(template)

    suspend fun deleteTemplate(id: Long) = templateDao.deleteTemplate(id)

    suspend fun seedDefaultTemplatesIfEmpty() {
        if (templateDao.countTemplates() == 0) {
            templateDao.insertTemplate(
                TemplateEntity(
                    title = "Kurze Bestätigung",
                    content = "Hallo,\n\nvielen Dank für Ihre Nachricht. Ich habe alles erhalten und melde mich **schnellstmöglich** bei Ihnen."
                )
            )
            templateDao.insertTemplate(
                TemplateEntity(
                    title = "PGP-Hinweis",
                    content = "Hallo,\n\nfür vertrauliche Inhalte können Sie mir gerne meinen *öffentlichen PGP-Schlüssel* über `keys.openpgp.org` abrufen."
                )
            )
            templateDao.insertTemplate(
                TemplateEntity(
                    title = "Terminvorschlag",
                    content = "Hallo,\n\npasst Ihnen ein kurzes Gespräch an einem der folgenden Termine?\n- Dienstag, 10:00 Uhr\n- Donnerstag, 14:30 Uhr"
                )
            )
        }
    }

    suspend fun reencryptAll(encryptLocally: Boolean) {
        val messages = messageDao.getAllMessagesOnce()
        messages.forEach { msg ->
            val targetBody = if (encryptLocally) {
                CryptoStorage.encrypt(CryptoStorage.decrypt(msg.body))
            } else {
                CryptoStorage.decrypt(msg.body)
            }
            val targetHtml = msg.bodyHtml?.let { html ->
                if (encryptLocally) CryptoStorage.encrypt(CryptoStorage.decrypt(html))
                else CryptoStorage.decrypt(html)
            }
            if (targetBody != msg.body || targetHtml != msg.bodyHtml) {
                messageDao.updateMessage(msg.copy(body = targetBody, bodyHtml = targetHtml))
            }
        }
        val keys = pgpKeyDao.getAllKeysOnce()
        keys.forEach { key ->
            val priv = key.privateKey ?: return@forEach
            val targetPriv = if (encryptLocally) {
                CryptoStorage.encrypt(CryptoStorage.decrypt(priv))
            } else {
                CryptoStorage.decrypt(priv)
            }
            if (targetPriv != priv) {
                pgpKeyDao.updateKey(key.copy(privateKey = targetPriv))
            }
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

    private fun decryptKey(key: PgpKeyEntity): PgpKeyEntity {
        val priv = key.privateKey
        return if (priv != null && CryptoStorage.isEncrypted(priv)) {
            key.copy(privateKey = CryptoStorage.decrypt(priv))
        } else {
            key
        }
    }
}
