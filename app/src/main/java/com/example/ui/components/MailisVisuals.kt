package com.example.ui.components

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MessageEntity
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val AvatarPalette = listOf(
    Color(0xFF007AFF), // Blue
    Color(0xFF34C759), // Green
    Color(0xFFFF9500), // Orange
    Color(0xFFAF52DE), // Purple
    Color(0xFF5856D6), // Indigo
    Color(0xFFFF2D55), // Pink
    Color(0xFF00C7BE), // Teal
    Color(0xFF32ADE6)  // Cyan
)

fun avatarColorFor(seed: String): Color {
    val clean = seed.trim().lowercase(Locale.ROOT)
    if (clean.isEmpty()) return MailisBlue
    val idx = abs(clean.hashCode()) % AvatarPalette.size
    return AvatarPalette[idx]
}

fun extractInitials(name: String, email: String): String {
    val source = name.trim().ifBlank { email.substringBefore("@").trim() }
    if (source.isBlank()) return "?"
    val parts = source.split(Regex("[\\s._-]+")).filter { it.any(Char::isLetterOrDigit) }
    return when {
        parts.size >= 2 -> {
            val first = parts.first().firstOrNull(Char::isLetterOrDigit) ?: '?'
            val last = parts.last().firstOrNull(Char::isLetterOrDigit) ?: '?'
            "$first$last".uppercase(Locale.getDefault())
        }
        parts.size == 1 -> {
            parts.first().filter(Char::isLetterOrDigit).take(2).uppercase(Locale.getDefault()).ifBlank { "?" }
        }
        else -> source.take(1).uppercase(Locale.getDefault())
    }
}

@Composable
fun SenderAvatar(
    name: String,
    email: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    size: Dp = 40.dp
) {
    val seed = email.ifBlank { name }
    val tint = remember(seed) { avatarColorFor(seed) }
    val initials = remember(name, email) { extractInitials(name, email) }

    Crossfade(targetState = selected, label = "avatar_select") { isSelected ->
        if (isSelected) {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(MailisBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = stringResource(R.string.common_selected),
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.52f)
                )
            }
        } else {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    color = tint,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.36f).sp,
                    maxLines = 1
                )
            }
        }
    }
}

enum class DateGroup(@StringRes val labelRes: Int) {
    TODAY(R.string.inbox_date_today),
    YESTERDAY(R.string.inbox_date_yesterday),
    THIS_WEEK(R.string.inbox_date_this_week),
    OLDER(R.string.inbox_date_older)
}

fun dateGroupFor(timestamp: Long, nowMs: Long = System.currentTimeMillis()): DateGroup {
    if (timestamp <= 0L) return DateGroup.OLDER
    val now = Calendar.getInstance().apply { timeInMillis = nowMs }
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }

    val startOfToday = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    if (timestamp >= startOfToday) return DateGroup.TODAY

    val startOfYesterday = startOfToday - 86_400_000L
    if (timestamp >= startOfYesterday) return DateGroup.YESTERDAY

    val sevenDaysAgo = startOfToday - 6L * 86_400_000L
    if (timestamp >= sevenDaysAgo && target.get(Calendar.YEAR) == now.get(Calendar.YEAR)) {
        return DateGroup.THIS_WEEK
    }
    return DateGroup.OLDER
}

fun formatSmartTimestamp(context: Context, timestamp: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0L) return ""
    val locale = Locale.getDefault()
    val now = Calendar.getInstance().apply { timeInMillis = nowMs }
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }

    val startOfToday = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val startOfYesterday = startOfToday - 86_400_000L

    return when {
        timestamp >= startOfToday -> SimpleDateFormat("HH:mm", locale).format(Date(timestamp))
        timestamp >= startOfYesterday -> context.getString(R.string.inbox_date_yesterday)
        target.get(Calendar.YEAR) == now.get(Calendar.YEAR) -> SimpleDateFormat("d. MMM", locale).format(Date(timestamp))
        else -> SimpleDateFormat("dd.MM.yyyy", locale).format(Date(timestamp))
    }
}

private val THREAD_PREFIX_REGEX = Regex("^(?:(?:re|fwd|fw|aw|wg)\\s*:\\s*)+", RegexOption.IGNORE_CASE)

fun normalizeThreadSubject(subject: String): String {
    val cleaned = subject.trim().replace(THREAD_PREFIX_REGEX, "").trim()
    return cleaned.lowercase(Locale.ROOT)
}

data class ConversationGroup(
    val latest: MessageEntity,
    val messages: List<MessageEntity>
) {
    val count: Int get() = messages.size
    val hasUnread: Boolean get() = messages.any { !it.isRead }
    val anyStarred: Boolean get() = messages.any { it.isStarred }
    val anyAttachments: Boolean get() = messages.any { it.hasAttachments }
}

fun groupIntoConversations(messages: List<MessageEntity>): List<ConversationGroup> {
    if (messages.isEmpty()) return emptyList()
    val orderedKeys = LinkedHashMap<String, MutableList<MessageEntity>>()
    for (msg in messages) {
        val normSubject = normalizeThreadSubject(msg.subject)
        val key = if (normSubject.isNotBlank()) {
            "${msg.accountId}:$normSubject"
        } else {
            "single:${msg.id}"
        }
        orderedKeys.getOrPut(key) { mutableListOf() }.add(msg)
    }
    return orderedKeys.values.map { list ->
        val sorted = list.sortedByDescending { it.timestamp }
        ConversationGroup(latest = sorted.first(), messages = sorted)
    }
}

@Composable
fun localizedProviderName(providerName: String): String =
    if (providerName == "Benutzerdefiniert" || providerName == "Custom") {
        stringResource(R.string.setup_provider_custom)
    } else {
        providerName
    }

@Composable
fun BiometricLockOverlay(
    onUnlockRequest: () -> Unit,
    errorText: String? = null
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MailisBlue.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.lock_title),
                    tint = MailisBlue,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.lock_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.lock_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MailisSecondaryLabel,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp)
            )
            if (!errorText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorText,
                    fontSize = 13.sp,
                    color = MailisRed,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onUnlockRequest,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 320.dp)
                    .height(48.dp)
                    .testTag("lock_unlock_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MailisBlue)
            ) {
                Text(
                    text = stringResource(R.string.lock_unlock_button),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }
    }
}
