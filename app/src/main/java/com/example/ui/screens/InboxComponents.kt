package com.example.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MessageEntity
import com.example.data.SwipeAction
import com.example.ui.components.SenderAvatar
import com.example.ui.components.formatSmartTimestamp
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.util.RealImapClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class FolderItem(
    val key: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val tint: Color,
    val displayLabel: String? = null
)

@Composable
internal fun MailboxSidebar(
    displayName: String,
    email: String,
    isAuthenticated: Boolean,
    folders: List<FolderItem>,
    customFolders: List<FolderItem> = emptyList(),
    selectedFolderKey: String,
    folderCounts: Map<String, Int>,
    onSelectFolderKey: (String) -> Unit,
    onCreateCustomFolder: () -> Unit = {},
    onRefreshCustomFolders: () -> Unit = {},
    onOpenTemplates: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenProfile)
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.sidebar_title),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = displayName,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isAuthenticated) email else stringResource(R.string.inbox_email_not_signed_in, email),
                fontSize = 12.sp,
                color = if (isAuthenticated) MailisSecondaryLabel else MailisOrange,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column {
                folders.forEachIndexed { index, folder ->
                    val isSelected = folder.key == selectedFolderKey
                    val count = folderCounts[folder.key] ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) MailisBlue.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onSelectFolderKey(folder.key) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("sidebar_folder_${folder.key.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(folder.tint.copy(alpha = if (isSelected) 0.22f else 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = folder.icon,
                                contentDescription = null,
                                tint = folder.tint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = folder.displayLabel ?: stringResource(folder.labelRes),
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) MailisBlue else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (count > 0) {
                            Text(
                                text = count.toString(),
                                fontSize = 14.sp,
                                color = when (folder.key) {
                                    "INBOX" -> MailisBlue
                                    "OUTBOX" -> MailisOrange
                                    else -> MailisSecondaryLabel
                                },
                                fontWeight = if (folder.key == "INBOX" || folder.key == "OUTBOX") FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                    if (index < folders.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }

        // Custom IMAP Folders section
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.sidebar_custom_folders),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MailisSecondaryLabel,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onRefreshCustomFolders,
                        modifier = Modifier.testTag("sidebar_refresh_folders_button")
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.sidebar_refresh_folders),
                            tint = MailisSecondaryLabel,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onCreateCustomFolder,
                        modifier = Modifier.testTag("sidebar_add_folder_button")
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = stringResource(R.string.sidebar_add_folder),
                            tint = MailisBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                customFolders.forEachIndexed { index, folder ->
                    val isSelected = folder.key == selectedFolderKey
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) MailisBlue.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onSelectFolderKey(folder.key) }
                            .padding(horizontal = 14.dp, vertical = 11.dp)
                            .testTag("sidebar_custom_folder_$index"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (isSelected) MailisBlue else MailisSecondaryLabel,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = folder.displayLabel ?: folder.key,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) MailisBlue else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column {
                SidebarToolRow(
                    icon = Icons.Default.Description,
                    tint = MailisOrange,
                    label = stringResource(R.string.sidebar_templates),
                    tag = "sidebar_templates_row",
                    onClick = onOpenTemplates
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 56.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                )
                SidebarToolRow(
                    icon = Icons.Default.Settings,
                    tint = MailisSecondaryLabel,
                    label = stringResource(R.string.sidebar_settings),
                    tag = "sidebar_settings_row",
                    onClick = onOpenSettings
                )
            }
        }
    }
}

@Composable
internal fun SidebarToolRow(
    icon: ImageVector,
    tint: Color,
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeableMessageItem(
    message: MessageEntity,
    accountBadgeEmail: String?,
    threadCount: Int,
    isUnread: Boolean,
    isStarred: Boolean,
    hasAttachments: Boolean,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    leftAction: SwipeAction,
    rightAction: SwipeAction,
    onSwipe: (SwipeAction) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStarClick: () -> Unit,
    onOutboxSendNow: (() -> Unit)? = null,
    onOutboxEdit: (() -> Unit)? = null,
    onOutboxCancel: (() -> Unit)? = null
) {
    val effectiveLeftAction = if (inSelectionMode || (leftAction == SwipeAction.ARCHIVE && (message.folder == "ARCHIVE" || message.folder == "OUTBOX"))) {
        SwipeAction.NONE
    } else {
        leftAction
    }
    val effectiveRightAction = if (inSelectionMode || (rightAction == SwipeAction.ARCHIVE && (message.folder == "ARCHIVE" || message.folder == "OUTBOX"))) {
        SwipeAction.NONE
    } else {
        rightAction
    }

    val currentLeftAction by rememberUpdatedState(effectiveLeftAction)
    val currentRightAction by rememberUpdatedState(effectiveRightAction)
    val currentOnSwipe by rememberUpdatedState(onSwipe)

    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        when (dismissState.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> {
                val action = currentRightAction
                if (action != SwipeAction.NONE) {
                    currentOnSwipe(action)
                    dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                }
            }
            SwipeToDismissBoxValue.EndToStart -> {
                val action = currentLeftAction
                if (action != SwipeAction.NONE) {
                    currentOnSwipe(action)
                    dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                }
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = effectiveRightAction != SwipeAction.NONE,
        enableDismissFromEndToStart = effectiveLeftAction != SwipeAction.NONE,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val action = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> effectiveRightAction
                SwipeToDismissBoxValue.EndToStart -> effectiveLeftAction
                SwipeToDismissBoxValue.Settled -> SwipeAction.NONE
            }
            val bgColor = when (action) {
                SwipeAction.DELETE -> MailisRed
                SwipeAction.ARCHIVE -> MailisBlue
                SwipeAction.TOGGLE_READ -> MailisGreen
                SwipeAction.STAR -> MailisOrange
                SwipeAction.NONE -> Color.Transparent
            }
            val icon = when (action) {
                SwipeAction.DELETE -> Icons.Default.Delete
                SwipeAction.ARCHIVE -> Icons.Default.Archive
                SwipeAction.TOGGLE_READ -> Icons.Default.MarkEmailRead
                SwipeAction.STAR -> Icons.Default.Star
                SwipeAction.NONE -> null
            }
            val alignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                Alignment.CenterStart
            } else {
                Alignment.CenterEnd
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(bgColor)
                    .padding(horizontal = 20.dp),
                contentAlignment = alignment
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = stringResource(action.labelRes), tint = Color.White)
                }
            }
        }
    ) {
        MessageItemCard(
            message = message,
            accountBadgeEmail = accountBadgeEmail,
            threadCount = threadCount,
            isUnread = isUnread,
            isStarred = isStarred,
            hasAttachments = hasAttachments,
            isSelected = isSelected,
            onClick = onClick,
            onLongClick = onLongClick,
            onStarClick = onStarClick,
            onOutboxSendNow = onOutboxSendNow,
            onOutboxEdit = onOutboxEdit,
            onOutboxCancel = onOutboxCancel
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageItemCard(
    message: MessageEntity,
    accountBadgeEmail: String?,
    threadCount: Int,
    isUnread: Boolean,
    isStarred: Boolean,
    hasAttachments: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStarClick: () -> Unit,
    onOutboxSendNow: (() -> Unit)? = null,
    onOutboxEdit: (() -> Unit)? = null,
    onOutboxCancel: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isOutgoing = message.folder == "SENT" || message.folder == "DRAFTS" || message.folder == "OUTBOX"
    val headerLabel = if (isOutgoing) {
        stringResource(
            R.string.inbox_to_recipient,
            message.recipient.ifBlank { stringResource(R.string.inbox_no_recipient) }
        )
    } else {
        message.senderName.ifBlank { message.senderEmail }
    }
    val avatarName = if (isOutgoing) message.recipient else message.senderName
    val avatarEmail = if (isOutgoing) message.recipient else message.senderEmail
    val formattedTime = remember(message.timestamp) {
        formatSmartTimestamp(context, message.timestamp)
    }
    val previewText = remember(message.body) {
        RealImapClient.cleanPlainText(message.body)
            .replace(Regex("[*`#]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("message_card_${message.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MailisBlue.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(contentAlignment = Alignment.TopStart) {
                SenderAvatar(
                    name = avatarName,
                    email = avatarEmail,
                    selected = isSelected,
                    size = 40.dp
                )
                if (isUnread && !isSelected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MailisBlue)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = headerLabel,
                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    if (threadCount > 1) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = threadCount.toString(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MailisSecondaryLabel,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    if (hasAttachments) {
                        Icon(
                            Icons.Default.AttachFile,
                            contentDescription = stringResource(R.string.inbox_attachment_desc),
                            tint = MailisSecondaryLabel,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    if (formattedTime.isNotEmpty()) {
                        Text(
                            text = formattedTime,
                            fontSize = 11.sp,
                            fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isUnread) MailisBlue else MailisSecondaryLabel
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = message.subject,
                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = previewText,
                    fontSize = 13.sp,
                    color = MailisSecondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!accountBadgeEmail.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = accountBadgeEmail,
                        fontSize = 11.sp,
                        color = MailisBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (message.folder == "OUTBOX") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isFutureScheduled = message.scheduledAtMs > System.currentTimeMillis()
                        val badgeText = if (isFutureScheduled) {
                            val fmt = remember(message.scheduledAtMs) {
                                SimpleDateFormat("dd.MM., HH:mm", Locale.getDefault()).format(Date(message.scheduledAtMs))
                            }
                            stringResource(R.string.outbox_scheduled_badge, fmt)
                        } else {
                            stringResource(R.string.outbox_queued_badge)
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MailisOrange.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MailisOrange,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(badgeText, fontSize = 11.sp, color = MailisOrange, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (onOutboxSendNow != null || onOutboxEdit != null || onOutboxCancel != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (onOutboxSendNow != null) {
                                TextButton(
                                    onClick = onOutboxSendNow,
                                    modifier = Modifier.testTag("outbox_send_now_${message.id}")
                                ) {
                                    Text(stringResource(R.string.outbox_action_send_now), fontSize = 12.sp, color = MailisBlue)
                                }
                            }
                            if (onOutboxEdit != null) {
                                TextButton(
                                    onClick = onOutboxEdit,
                                    modifier = Modifier.testTag("outbox_edit_${message.id}")
                                ) {
                                    Text(stringResource(R.string.outbox_action_edit), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                            if (onOutboxCancel != null) {
                                TextButton(
                                    onClick = onOutboxCancel,
                                    modifier = Modifier.testTag("outbox_cancel_${message.id}")
                                ) {
                                    Text(stringResource(R.string.outbox_action_cancel), fontSize = 12.sp, color = MailisRed)
                                }
                            }
                        }
                    }
                }
            }

            IconButton(onClick = onStarClick) {
                Icon(
                    imageVector = if (isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = stringResource(R.string.inbox_star_desc),
                    tint = if (isStarred) MailisOrange else MailisSecondaryLabel
                )
            }
        }
    }
}
