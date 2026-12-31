package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        MessageEntity::class,
        TemplateEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class EmailDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun messageDao(): MessageDao
    abstract fun templateDao(): TemplateDao

    companion object {
        @Volatile
        private var INSTANCE: EmailDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN displayName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE accounts ADD COLUMN signatureEnabled INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN isAuthenticated INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN serverUid INTEGER")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN authType TEXT NOT NULL DEFAULT 'PASSWORD'")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN bodyHtml TEXT")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS pgp_keys")

                db.execSQL(
                    """
                    CREATE TABLE accounts_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        providerName TEXT NOT NULL,
                        email TEXT NOT NULL,
                        imapHost TEXT NOT NULL,
                        imapPort INTEGER NOT NULL,
                        smtpHost TEXT NOT NULL,
                        smtpPort INTEGER NOT NULL,
                        displayName TEXT NOT NULL,
                        signature TEXT NOT NULL,
                        signatureEnabled INTEGER NOT NULL,
                        isAuthenticated INTEGER NOT NULL,
                        authType TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO accounts_new (
                        id, providerName, email, imapHost, imapPort, smtpHost, smtpPort,
                        displayName, signature, signatureEnabled, isAuthenticated, authType
                    )
                    SELECT id, providerName, email, imapHost, imapPort, smtpHost, smtpPort,
                        displayName, signature, signatureEnabled, isAuthenticated, authType
                    FROM accounts
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE accounts")
                db.execSQL("ALTER TABLE accounts_new RENAME TO accounts")

                db.execSQL(
                    """
                    CREATE TABLE messages_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        accountId INTEGER NOT NULL,
                        folder TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        senderEmail TEXT NOT NULL,
                        recipient TEXT NOT NULL,
                        subject TEXT NOT NULL,
                        body TEXT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        isRead INTEGER NOT NULL,
                        isStarred INTEGER NOT NULL,
                        hasAttachments INTEGER NOT NULL,
                        attachmentName TEXT,
                        requestReadReceipt INTEGER NOT NULL,
                        readReceiptConfirmed INTEGER NOT NULL,
                        serverUid INTEGER,
                        bodyHtml TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO messages_new (
                        id, accountId, folder, senderName, senderEmail, recipient, subject, body,
                        timestamp, isRead, isStarred, hasAttachments, attachmentName,
                        requestReadReceipt, readReceiptConfirmed, serverUid, bodyHtml
                    )
                    SELECT id, accountId, folder, senderName, senderEmail, recipient, subject, body,
                        timestamp, isRead, isStarred, hasAttachments, attachmentName,
                        requestReadReceipt, readReceiptConfirmed, serverUid, bodyHtml
                    FROM messages
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE messages")
                db.execSQL("ALTER TABLE messages_new RENAME TO messages")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN cc TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN bcc TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN messageIdHeader TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN inReplyTo TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN referencesHeader TEXT")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN vacationTemplate TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN scheduledAtMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getDatabase(context: Context): EmailDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    EmailDatabase::class.java,
                    "mailis_database"
                )
                    .addMigrations(
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
