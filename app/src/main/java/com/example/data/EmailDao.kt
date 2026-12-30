package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY isDefault DESC, id ASC")
    fun getAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getAccountById(id: Long): AccountEntity?

    @Query("SELECT * FROM accounts ORDER BY isDefault DESC, id ASC LIMIT 1")
    suspend fun getDefaultAccount(): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: AccountEntity): Long

    @Update
    suspend fun updateAccount(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteAccount(id: Long)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE accountId = :accountId AND folder = :folder ORDER BY timestamp DESC")
    fun getMessagesForFolder(accountId: Long, folder: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE folder = :folder ORDER BY timestamp DESC")
    fun getAllMessagesForFolder(folder: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getMessageById(id: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE accountId = :accountId AND folder = :folder AND serverUid = :serverUid LIMIT 1")
    suspend fun findByServerUid(accountId: Long, folder: String, serverUid: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE accountId = :accountId AND folder = :folder AND serverUid IS NULL AND senderEmail = :senderEmail AND subject = :subject AND timestamp = :timestamp LIMIT 1")
    suspend fun findLocalMovedMatch(
        accountId: Long,
        folder: String,
        senderEmail: String,
        subject: String,
        timestamp: Long
    ): MessageEntity?

    @Query("SELECT * FROM messages")
    suspend fun getAllMessagesOnce(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Update
    suspend fun updateMessage(message: MessageEntity)

    @Query("UPDATE messages SET folder = :folder WHERE id = :id")
    suspend fun moveToFolder(id: Long, folder: String)

    @Query("UPDATE messages SET isRead = :isRead WHERE id = :id")
    suspend fun setReadStatus(id: Long, isRead: Boolean)

    @Query("UPDATE messages SET readReceiptConfirmed = 1 WHERE id = :id")
    suspend fun confirmReadReceipt(id: Long)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    @Query("DELETE FROM messages WHERE accountId = :accountId")
    suspend fun deleteMessagesForAccount(accountId: Long)

    @Query("SELECT COUNT(*) FROM messages WHERE accountId = :accountId AND folder = 'INBOX' AND isRead = 0")
    fun getUnreadCount(accountId: Long): Flow<Int>

    @Query("SELECT folder, COUNT(*) AS count FROM messages WHERE accountId = :accountId AND ((folder = 'INBOX' AND isRead = 0) OR folder != 'INBOX') GROUP BY folder")
    fun getFolderCounts(accountId: Long): Flow<List<FolderCount>>

    @Query("SELECT folder, COUNT(*) AS count FROM messages WHERE (folder = 'INBOX' AND isRead = 0) OR folder != 'INBOX' GROUP BY folder")
    fun getAllFolderCounts(): Flow<List<FolderCount>>
}

data class FolderCount(val folder: String, val count: Int)

@Dao
interface PgpKeyDao {
    @Query("SELECT * FROM pgp_keys ORDER BY isPrivate DESC, createdAt DESC")
    fun getAllKeys(): Flow<List<PgpKeyEntity>>

    @Query("SELECT * FROM pgp_keys")
    suspend fun getAllKeysOnce(): List<PgpKeyEntity>

    @Query("SELECT * FROM pgp_keys WHERE LOWER(email) = LOWER(:email) LIMIT 1")
    suspend fun findKeyByEmail(email: String): PgpKeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKey(key: PgpKeyEntity): Long

    @Update
    suspend fun updateKey(key: PgpKeyEntity)

    @Query("DELETE FROM pgp_keys WHERE id = :id")
    suspend fun deleteKey(id: Long)
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM templates ORDER BY title ASC")
    fun getAllTemplates(): Flow<List<TemplateEntity>>

    @Query("SELECT COUNT(*) FROM templates")
    suspend fun countTemplates(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: TemplateEntity): Long

    @Update
    suspend fun updateTemplate(template: TemplateEntity)

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun deleteTemplate(id: Long)
}
