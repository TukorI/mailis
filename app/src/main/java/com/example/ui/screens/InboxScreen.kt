package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AccountEntity
import com.example.data.MessageEntity
import com.example.ui.EmailViewModel
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.IOSGreen
import com.example.ui.theme.IOSSecondaryLabel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    account: AccountEntity,
    viewModel: EmailViewModel,
    onNavigateToCompose: () -> Unit,
    onNavigateToMessage: (Long) -> Unit,
    onNavigateToPgp: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(0) } // 0: Posteingang, 1: Gesendet, 2: Entwürfe
    var searchQuery by remember { mutableStateOf("") }
    val isUnifiedInbox by viewModel.isUnifiedInbox.collectAsStateWithLifecycle(initialValue = false)
    
    val folderName = when (selectedTab) {
        0 -> "INBOX"
        1 -> "SENT"
        else -> "DRAFTS"
    }

    val messagesFlow = viewModel.getMessagesForFolder(account.id, folderName, isUnifiedInbox)
    val messages by messagesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val filteredMessages = messages.filter {
        searchQuery.isBlank() ||
                it.subject.contains(searchQuery, ignoreCase = true) ||
                it.senderName.contains(searchQuery, ignoreCase = true) ||
                it.body.contains(searchQuery, ignoreCase = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(account.email, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(8.dp))
                            if (isUnifiedInbox) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = IOSBlue.copy(alpha = 0.2f)
                                ) {
                                    Text("Unified", modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp), fontSize = 10.sp, color = IOSBlue, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(IOSGreen)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("100% Sicher & Verschlüsselt", fontSize = 11.sp, color = IOSSecondaryLabel)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.simulateIncomingPush(context, account.id) }) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = "Push simulieren", tint = IOSBlue)
                    }
                    IconButton(onClick = onNavigateToPgp) {
                        Icon(Icons.Default.VpnKey, contentDescription = "PGP Schlüssel", tint = IOSBlue)
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Einstellungen", tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToCompose,
                containerColor = IOSBlue,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(Icons.Default.Edit, contentDescription = "Neue E-Mail")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Search bar for local full-text search
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("E-Mails durchsuchen (Volltext)...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = IOSSecondaryLabel) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            // iOS Segmented Tab Control
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TabButton("Posteingang", selectedTab == 0) { selectedTab = 0 }
                TabButton("Gesendet", selectedTab == 1) { selectedTab = 1 }
                TabButton("Entwürfe", selectedTab == 2) { selectedTab = 2 }
            }

            if (filteredMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Inbox, contentDescription = null, tint = IOSSecondaryLabel, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Keine Nachrichten gefunden", color = IOSSecondaryLabel, fontSize = 15.sp)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredMessages) { message ->
                        MessageItemCard(
                            message = message,
                            onClick = {
                                scope.launch {
                                    viewModel.markAsRead(message)
                                    onNavigateToMessage(message.id)
                                }
                            },
                            onStarClick = {
                                scope.launch { viewModel.toggleStar(message) }
                            },
                            onDeleteClick = {
                                scope.launch { viewModel.deleteMessage(message.id) }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RowScope.TabButton(text: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.onSurface else IOSSecondaryLabel
        )
    }
}

@Composable
fun MessageItemCard(
    message: MessageEntity,
    onClick: () -> Unit,
    onStarClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (!message.isRead) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (!message.isRead) 2.dp else 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!message.isRead) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(IOSBlue)
                )
                Spacer(modifier = Modifier.width(10.dp))
            } else {
                Spacer(modifier = Modifier.width(20.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = message.senderName,
                        fontWeight = if (!message.isRead) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (message.isEncrypted || message.pgpStatus == "VALID") {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "PGP Verschlüsselt",
                            tint = IOSGreen,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = message.subject,
                    fontWeight = if (!message.isRead) FontWeight.Medium else FontWeight.Normal,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = message.body,
                    fontSize = 13.sp,
                    color = IOSSecondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(onClick = onDeleteClick, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color.Red.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
            }

            IconButton(onClick = onStarClick, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (message.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "Markieren",
                    tint = if (message.isStarred) Color(0xFFFFCC00) else IOSSecondaryLabel
                )
            }
        }
    }
}
