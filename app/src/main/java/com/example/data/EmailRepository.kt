package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.Flow

class EmailRepository(context: Context) {
    private val db = EmailDatabase.getDatabase(context)
    val accountDao = db.accountDao()
    val messageDao = db.messageDao()
    val pgpKeyDao = db.pgpKeyDao()

    suspend fun seedInitialDataIfNeeded() {
        // If no accounts exist, seed a demo account and sample messages
        // We can check inside a coroutine when app starts
    }
}
