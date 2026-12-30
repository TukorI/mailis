package com.example.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.example.MainActivity

object NotificationHelper {
    const val CHANNEL_ID = "mailis_push_channel"
    private const val CHANNEL_NAME = "Mailis Push Benachrichtigungen"
    const val ACTION_QUICK_REPLY = "com.aistudio.openmail.client.ACTION_QUICK_REPLY"
    const val ACTION_MARK_READ = "com.aistudio.openmail.client.ACTION_MARK_READ"
    const val KEY_TEXT_REPLY = "key_text_reply"
    const val EXTRA_MESSAGE_ID = "extra_message_id"
    const val EXTRA_ACCOUNT_ID = "extra_account_id"
    const val EXTRA_SENDER_EMAIL = "extra_sender_email"
    const val EXTRA_SUBJECT = "extra_subject"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Benachrichtigungen für neue E-Mails mit Schnellantwort"
                enableLights(true)
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun showNewEmailNotification(
        context: Context,
        messageId: Long,
        accountId: Long,
        senderName: String,
        senderEmail: String,
        subject: String,
        bodySnippet: String
    ) {
        ensureChannel(context)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notificationId = (messageId.takeIf { it > 0 } ?: System.currentTimeMillis()).toInt()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_MESSAGE_ID, messageId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel("Schnellantwort verfassen...")
            .build()

        val replyIntent = Intent(context, QuickReplyReceiver::class.java).apply {
            action = ACTION_QUICK_REPLY
            putExtra(EXTRA_MESSAGE_ID, messageId)
            putExtra(EXTRA_ACCOUNT_ID, accountId)
            putExtra(EXTRA_SENDER_EMAIL, senderEmail)
            putExtra(EXTRA_SUBJECT, subject)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 1000,
            replyIntent,
            replyFlags
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Antworten",
            replyPendingIntent
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()

        val markReadIntent = Intent(context, QuickReplyReceiver::class.java).apply {
            action = ACTION_MARK_READ
            putExtra(EXTRA_MESSAGE_ID, messageId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 2000,
            markReadIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val markReadAction = NotificationCompat.Action.Builder(
            android.R.drawable.checkbox_on_background,
            "Gelesen",
            markReadPendingIntent
        ).build()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Neue E-Mail von $senderName")
            .setContentText(subject)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$subject\n\n$bodySnippet"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(replyAction)
            .addAction(markReadAction)
            .build()

        runCatching {
            notificationManager.notify(notificationId, notification)
        }
    }

    fun showReplyConfirmation(context: Context, notificationId: Int, recipient: String) {
        ensureChannel(context)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val confirmation = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Antwort gesendet")
            .setContentText("An $recipient gespeichert im Ordner Gesendet.")
            .setAutoCancel(true)
            .setTimeoutAfter(4000)
            .build()
        runCatching { notificationManager.notify(notificationId, confirmation) }
    }
}
