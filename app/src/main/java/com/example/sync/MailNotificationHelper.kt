package com.example.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.MessageEntity

object MailNotificationHelper {
    const val CHANNEL_ID = "mailis_new_mail"
    const val EXTRA_OPEN_MESSAGE_ID = "mailis_open_message_id"
    const val EXTRA_ACTION_MESSAGE_ID = "mailis_action_message_id"
    const val EXTRA_NOTIFICATION_ID = "mailis_notification_id"
    const val ACTION_MARK_READ = "com.aistudio.openmail.client.ACTION_MARK_READ"
    const val ACTION_DELETE = "com.aistudio.openmail.client.ACTION_DELETE"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showNewMessagesNotifications(context: Context, messages: List<MessageEntity>) {
        if (messages.isEmpty() || !canPostNotifications(context)) return
        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)

        messages.take(5).forEach { msg ->
            val notificationId = (msg.id.toInt() and 0x7FFFFFFF).coerceAtLeast(1000)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_MESSAGE_ID, msg.id)
            }
            val openPi = PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val readIntent = Intent(context, MailNotificationActionReceiver::class.java).apply {
                action = ACTION_MARK_READ
                putExtra(EXTRA_ACTION_MESSAGE_ID, msg.id)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            val readPi = PendingIntent.getBroadcast(
                context,
                notificationId + 100_000,
                readIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val deleteIntent = Intent(context, MailNotificationActionReceiver::class.java).apply {
                action = ACTION_DELETE
                putExtra(EXTRA_ACTION_MESSAGE_ID, msg.id)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            val deletePi = PendingIntent.getBroadcast(
                context,
                notificationId + 200_000,
                deleteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val senderTitle = msg.senderName.ifBlank { msg.senderEmail }
            val preview = msg.body.replace(Regex("\\s+"), " ").trim().take(160)

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(senderTitle)
                .setContentText(msg.subject)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText("${msg.subject}\n$preview")
                )
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .addAction(
                    0,
                    context.getString(R.string.notification_action_mark_read),
                    readPi
                )
                .addAction(
                    0,
                    context.getString(R.string.common_delete),
                    deletePi
                )
                .build()

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                runCatching { manager.notify(notificationId, notification) }
            }
        }
    }
}
