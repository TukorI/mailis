package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts")
    fun getAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getAccountById(id: Long): AccountEntity?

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Update
    suspend fun updateMessage(message: MessageEntity)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    @Query("SELECT COUNT(*) FROM messages WHERE accountId = :accountId AND folder = 'INBOX' AND isRead = 0")
    fun getUnreadCount(accountId: Long): Flow<Int>
}

@Dao
interface PgpKeyDao {
    @Query("SELECT * FROM pgp_keys")
    fun getAllKeys(): Flow<List<PgpKeyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKey(key: PgpKeyEntity): Long

    @Query("DELETE FROM pgp_keys WHERE id = :id")
    suspend fun deleteKey(id: Long)
}
