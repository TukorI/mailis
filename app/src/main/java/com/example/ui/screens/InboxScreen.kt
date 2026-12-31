package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MarkAsUnread
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Outbox
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AccountEntity
import com.example.ui.EmailViewModel
import com.example.ui.OAuthUiState
import com.example.ui.SyncState
import com.example.ui.components.ConversationGroup
import com.example.ui.components.DateGroup
import com.example.ui.components.SenderAvatar
import com.example.ui.components.dateGroupFor
import com.example.ui.components.groupIntoConversations
import com.example.ui.components.localizedProviderName
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.util.ImapProtocolHelpers
import com.example.util.SearchQueryParser
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    account: AccountEntity,
    viewModel: EmailViewModel,
    onNavigateToCompose: () -> Unit,
    onOpenDraft: (Long, Long) -> Unit,
    onNavigateToMessage: (Long) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTemplates: () -> Unit = {},
    onSwitchAccount: (Long) -> Unit = {},
    onNavigateToAddAccount: () -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val oauthState by viewModel.oauthState.collectAsStateWithLifecycle()
    val allAccounts by viewModel.accounts.collectAsStateWithLifecycle()
    val hasMoreMessages by viewModel.hasMoreMessages.collectAsStateWithLifecycle()
    val pendingUndoBanner by viewModel.pendingUndoBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(oauthState) {
        if (oauthState is OAuthUiState.Completed) {
            viewModel.clearOAuthState()
        }
    }

    LaunchedEffect(pendingUndoBanner?.id) {
        val banner = pendingUndoBanner ?: return@LaunchedEffect
        val label = resources.getString(banner.labelRes)
        val undoLabel = resources.getString(R.string.common_undo)
        snackbarHostState.currentSnackbarData?.dismiss()
        val result = snackbarHostState.showSnackbar(
            message = label,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoPendingAction()
        } else {
            viewModel.dismissPendingUndoBanner()
        }
    }

    val folders = remember {
        listOf(
            FolderItem("INBOX", R.string.folder_inbox, Icons.Default.Inbox, MailisBlue),
            FolderItem("SENT", R.string.folder_sent, Icons.AutoMirrored.Filled.Send, MailisGreen),
            FolderItem("DRAFTS", R.string.folder_drafts, Icons.Default.Drafts, MailisOrange),
            FolderItem("OUTBOX", R.string.folder_outbox, Icons.Default.Outbox, MailisOrange),
            FolderItem("ARCHIVE", R.string.folder_archive, Icons.Default.Archive, Color(0xFF5856D6)),
            FolderItem("TRASH", R.string.folder_trash, Icons.Default.Delete, MailisRed)
        )
    }
    val customFoldersFlow = remember(account.id) { viewModel.customFoldersFlow(account.id) }
    val customFolderWireNames by customFoldersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val customFolderItems = remember(customFolderWireNames) {
        customFolderWireNames.map { wire ->
            FolderItem(
                key = wire,
                labelRes = R.string.folder_inbox,
                icon = Icons.Default.Folder,
                tint = MailisSecondaryLabel,
                displayLabel = ImapProtocolHelpers.decodeModifiedUtf7(wire)
            )
        }
    }

    var selectedFolderKey by remember(account.id) { mutableStateOf("INBOX") }
    var searchQuery by remember(account.id) { mutableStateOf("") }
    var filterUnread by remember(account.id) { mutableStateOf(false) }
    var filterStarred by remember(account.id) { mutableStateOf(false) }
    var filterAttachments by remember(account.id) { mutableStateOf(false) }
    var searchAllFolders by remember(account.id) { mutableStateOf(false) }
    var selectedIds by remember(account.id, selectedFolderKey) { mutableStateOf(emptySet<Long>()) }

    var loginTargetAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }

    fun triggerLogin(target: AccountEntity = account) {
        if (target.isMicrosoftOAuth()) {
            viewModel.startMicrosoftOAuth(
                context = context,
                loginHint = target.email,
                targetAccountId = target.id
            )
        } else {
            loginPassword = ""
            loginTargetAccount = target
        }
    }

    val currentFolder = (folders + customFolderItems).find { it.key == selectedFolderKey } ?: folders.first()
    val currentFolderLabel = currentFolder.displayLabel ?: stringResource(currentFolder.labelRes)
    val parsedSearch = remember(searchQuery) { SearchQueryParser.parse(searchQuery) }
    val effectiveAllFolders = searchAllFolders || parsedSearch.requiresAllFolders

    val messagesFlow = remember(account.id, currentFolder.key, settings.isUnifiedInbox, effectiveAllFolders) {
        if (effectiveAllFolders) {
            viewModel.getAllMessagesForScope(account.id, settings.isUnifiedInbox)
        } else {
            viewModel.getMessagesForFolder(account.id, currentFolder.key, settings.isUnifiedInbox)
        }
    }
    val messages by messagesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val countsFlow = remember(account.id, settings.isUnifiedInbox) {
        viewModel.getFolderCounts(account.id, settings.isUnifiedInbox)
    }
    val folderCounts by countsFlow.collectAsStateWithLifecycle(initialValue = emptyMap())
    val outboxCount = folderCounts["OUTBOX"] ?: 0

    val hasActiveFilter = filterUnread || filterStarred || filterAttachments || effectiveAllFolders

    val filteredMessages = remember(messages, parsedSearch, filterUnread, filterStarred, filterAttachments) {
        messages.filter { msg ->
            SearchQueryParser.matches(
                msg = msg,
                parsed = parsedSearch,
                extraUnread = filterUnread,
                extraStarred = filterStarred,
                extraAttachments = filterAttachments
            )
        }
    }

    val conversationGroups = remember(filteredMessages, settings.conversationViewEnabled, currentFolder.key) {
        if (settings.conversationViewEnabled && currentFolder.key != "DRAFTS" && currentFolder.key != "OUTBOX") {
            groupIntoConversations(filteredMessages)
        } else {
            filteredMessages.map { ConversationGroup(latest = it, messages = listOf(it)) }
        }
    }

    val groupedByDate = remember(conversationGroups) {
        val now = System.currentTimeMillis()
        conversationGroups.groupBy { dateGroupFor(it.latest.timestamp, now) }
    }

    val selectedMessages = remember(selectedIds, conversationGroups) {
        if (selectedIds.isEmpty()) emptyList()
        else conversationGroups
            .filter { it.latest.id in selectedIds }
            .flatMap { it.messages }
    }
    val inSelectionMode = selectedIds.isNotEmpty()

    val allMailboxesLabel = stringResource(R.string.inbox_all_mailboxes)
    val displayName = remember(account.displayName, account.email, settings.isUnifiedInbox, allAccounts.size, allMailboxesLabel) {
        if (settings.isUnifiedInbox && allAccounts.size > 1) {
            allMailboxesLabel
        } else {
            account.displayName.ifBlank {
                account.email.substringBefore("@")
                    .split(".", "_", "-")
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                    .ifBlank { account.email }
            }
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    BackHandler(enabled = inSelectionMode) {
        selectedIds = emptySet()
    }
    BackHandler(enabled = !inSelectionMode && drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
    BackHandler(enabled = !inSelectionMode && !drawerState.isOpen && searchQuery.isNotEmpty()) {
        searchQuery = ""
    }
    val isRefreshing = syncState is SyncState.Syncing

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        val sidebarContent: @Composable (onItemSelected: () -> Unit) -> Unit = { closeDrawer ->
            MailboxSidebar(
                displayName = displayName,
                email = if (settings.isUnifiedInbox && allAccounts.size > 1) {
                    pluralStringResource(R.plurals.inbox_accounts_active, allAccounts.size, allAccounts.size)
                } else {
                    account.email
                },
                isAuthenticated = account.isAuthenticated,
                folders = folders,
                customFolders = customFolderItems,
                selectedFolderKey = selectedFolderKey,
                folderCounts = folderCounts,
                onSelectFolderKey = { key ->
                    selectedFolderKey = key
                    searchQuery = ""
                    searchAllFolders = false
                    selectedIds = emptySet()
                    viewModel.clearSyncState()
                    viewModel.resetHasMoreHint()
                    closeDrawer()
                },
                onCreateCustomFolder = {
                    newFolderName = ""
                    showCreateFolderDialog = true
                },
                onRefreshCustomFolders = {
                    scope.launch {
                        viewModel.refreshCustomFolders(account)
                            .onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.localizedMessage ?: resources.getString(R.string.folder_create_failed),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                    }
                },
                onOpenTemplates = {
                    closeDrawer()
                    onNavigateToTemplates()
                },
                onOpenSettings = {
                    closeDrawer()
                    onNavigateToSettings()
                },
                onOpenProfile = {
                    closeDrawer()
                    showProfileSheet = true
                }
            )
        }

        val mainContent: @Composable (showMenuButton: Boolean) -> Unit = { showMenuButton ->
            Scaffold(
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    if (inSelectionMode) {
                        val anyUnreadSelected = selectedMessages.any { !it.isRead }
                        TopAppBar(
                            navigationIcon = {
                                IconButton(
                                    onClick = { selectedIds = emptySet() },
                                    modifier = Modifier.testTag("inbox_selection_close_button")
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_cancel), tint = MailisBlue)
                                }
                            },
                            title = {
                                Text(
                                    text = pluralStringResource(R.plurals.inbox_selected_count, selectedIds.size, selectedIds.size),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            actions = {
                                IconButton(
                                    onClick = {
                                        val allIds = conversationGroups.map { it.latest.id }.toSet()
                                        selectedIds = if (selectedIds.size == allIds.size) emptySet() else allIds
                                    },
                                    modifier = Modifier.testTag("inbox_select_all_button")
                                ) {
                                    Icon(Icons.Default.SelectAll, contentDescription = stringResource(R.string.inbox_select_all), tint = MailisBlue)
                                }
                                IconButton(
                                    onClick = {
                                        val target = selectedMessages
                                        selectedIds = emptySet()
                                        scope.launch { viewModel.bulkSetReadStatus(target, isRead = anyUnreadSelected) }
                                    },
                                    modifier = Modifier.testTag("inbox_bulk_read_button")
                                ) {
                                    Icon(
                                        imageVector = if (anyUnreadSelected) Icons.Default.MarkEmailRead else Icons.Default.MarkAsUnread,
                                        contentDescription = stringResource(
                                            if (anyUnreadSelected) R.string.detail_mark_read else R.string.detail_mark_unread
                                        ),
                                        tint = MailisBlue
                                    )
                                }
                                if (currentFolder.key != "ARCHIVE" && currentFolder.key != "OUTBOX") {
                                    IconButton(
                                        onClick = {
                                            val target = selectedMessages
                                            selectedIds = emptySet()
                                            scope.launch { viewModel.bulkArchiveWithUndo(target) }
                                        },
                                        modifier = Modifier.testTag("inbox_bulk_archive_button")
                                    ) {
                                        Icon(Icons.Default.Archive, contentDescription = stringResource(R.string.swipe_archive), tint = MailisBlue)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val target = selectedMessages
                                        selectedIds = emptySet()
                                        scope.launch { viewModel.bulkDeleteWithUndo(target) }
                                    },
                                    modifier = Modifier.testTag("inbox_bulk_delete_button")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_delete), tint = MailisRed)
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                        )
                    } else {
                        TopAppBar(
                            navigationIcon = {
                                if (showMenuButton) {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier.testTag("inbox_drawer_button")
                                    ) {
                                        Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.inbox_open_drawer), tint = MailisBlue)
                                    }
                                }
                            },
                            title = {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showProfileSheet = true }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .testTag("inbox_profile_button")
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = displayName,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.inbox_open_profile),
                                            tint = MailisSecondaryLabel,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = when {
                                            settings.isUnifiedInbox && allAccounts.size > 1 ->
                                                pluralStringResource(R.plurals.inbox_folder_accounts, allAccounts.size, currentFolderLabel, allAccounts.size)
                                            account.isAuthenticated ->
                                                currentFolderLabel
                                            else ->
                                                stringResource(R.string.inbox_folder_not_signed_in, currentFolderLabel)
                                        },
                                        fontSize = 12.sp,
                                        color = if (account.isAuthenticated || (settings.isUnifiedInbox && allAccounts.size > 1)) {
                                            MailisSecondaryLabel
                                        } else {
                                            MailisOrange
                                        },
                                        maxLines = 1
                                    )
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = {
                                        viewModel.syncScope(account, currentFolder.key, settings.isUnifiedInbox)
                                    },
                                    enabled = !isRefreshing,
                                    modifier = Modifier.testTag("inbox_refresh_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.inbox_refresh), tint = MailisBlue)
                                }
                                IconButton(
                                    onClick = onNavigateToSettings,
                                    modifier = Modifier.testTag("inbox_settings_button")
                                ) {
                                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.inbox_settings), tint = MaterialTheme.colorScheme.onSurface)
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                        )
                    }
                },
                floatingActionButton = {
                    if (!inSelectionMode) {
                        FloatingActionButton(
                            onClick = onNavigateToCompose,
                            containerColor = MailisBlue,
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.testTag("inbox_compose_fab")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.inbox_new_email))
                        }
                    }
                }
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.inbox_search_hint)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MailisSecondaryLabel) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag("inbox_search_clear_button")
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.inbox_clear_search), tint = MailisSecondaryLabel)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("inbox_search_input"),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = filterUnread,
                            onClick = { filterUnread = !filterUnread },
                            label = { Text(stringResource(R.string.inbox_filter_unread), fontSize = 12.sp) },
                            leadingIcon = if (filterUnread) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            modifier = Modifier.testTag("inbox_filter_unread")
                        )
                        FilterChip(
                            selected = filterStarred,
                            onClick = { filterStarred = !filterStarred },
                            label = { Text(stringResource(R.string.inbox_filter_starred), fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("inbox_filter_starred")
                        )
                        FilterChip(
                            selected = filterAttachments,
                            onClick = { filterAttachments = !filterAttachments },
                            label = { Text(stringResource(R.string.inbox_filter_attachments), fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("inbox_filter_attachments")
                        )
                        FilterChip(
                            selected = searchAllFolders,
                            onClick = { searchAllFolders = !searchAllFolders },
                            label = { Text(stringResource(R.string.inbox_filter_all_folders), fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("inbox_filter_all_folders")
                        )
                        val quickOps = listOf(
                            "from:" to stringResource(R.string.inbox_search_op_from),
                            "has:attachment" to stringResource(R.string.inbox_search_op_attachment),
                            "is:unread" to stringResource(R.string.inbox_search_op_unread),
                            "is:starred" to stringResource(R.string.inbox_search_op_starred),
                            "folder:SENT" to stringResource(R.string.inbox_search_op_sent)
                        )
                        quickOps.forEach { (opToken, opLabel) ->
                            FilterChip(
                                selected = searchQuery.contains(opToken, ignoreCase = true),
                                onClick = {
                                    if (!searchQuery.contains(opToken, ignoreCase = true)) {
                                        searchQuery = if (searchQuery.isBlank()) opToken else "$searchQuery $opToken"
                                    }
                                },
                                label = { Text(opLabel, fontSize = 12.sp) }
                            )
                        }
                    }

                    if (outboxCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MailisOrange.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${stringResource(R.string.inbox_outbox_banner)} ($outboxCount)",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { scope.launch { viewModel.flushOutbox() } },
                                    modifier = Modifier.testTag("inbox_outbox_flush_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.inbox_outbox_send_now),
                                        color = MailisBlue,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    when (val state = syncState) {
                        is SyncState.NeedsPassword -> {
                            val targetAcc = allAccounts.find { it.id == state.accountId } ?: account
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MailisOrange.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = state.message,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = { triggerLogin(targetAcc) },
                                        modifier = Modifier.testTag("inbox_login_button")
                                    ) {
                                        Text(
                                            text = if (targetAcc.isMicrosoftOAuth()) {
                                                stringResource(R.string.inbox_microsoft_sign_in_short)
                                            } else {
                                                stringResource(R.string.common_sign_in)
                                            },
                                            color = MailisBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                        is SyncState.Error -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MailisRed.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = state.message,
                                        fontSize = 12.sp,
                                        color = MailisRed,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { viewModel.clearSyncState() }) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = MailisRed, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        is SyncState.Success -> {
                            if (state.newMessages > 0) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MailisGreen.copy(alpha = 0.12f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = pluralStringResource(R.plurals.inbox_new_messages, state.newMessages, state.newMessages),
                                            fontSize = 12.sp,
                                            color = MailisGreen,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { viewModel.clearSyncState() }) {
                                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = MailisGreen, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }

                    when (val oState = oauthState) {
                        is OAuthUiState.Exchanging -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MailisBlue.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.inbox_oauth_completing),
                                    fontSize = 12.sp,
                                    color = MailisBlue,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        is OAuthUiState.Error -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MailisRed.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = oState.message,
                                        fontSize = 12.sp,
                                        color = MailisRed,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { viewModel.clearOAuthState() }) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = MailisRed, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }

                    val isUnifiedView = settings.isUnifiedInbox && allAccounts.size > 1
                    val accountEmails = remember(allAccounts) { allAccounts.associate { it.id to it.email } }
                    val pendingLoginAccount = remember(isUnifiedView, allAccounts, account) {
                        if (isUnifiedView) {
                            allAccounts.firstOrNull { !it.isAuthenticated }
                        } else {
                            account.takeIf { !it.isAuthenticated }
                        }
                    }

                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = {
                            if (currentFolder.key == "OUTBOX") {
                                scope.launch { viewModel.flushOutbox() }
                            } else {
                                viewModel.syncScope(account, currentFolder.key, settings.isUnifiedInbox)
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (conversationGroups.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier.fillParentMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when {
                                            searchQuery.isNotBlank() -> {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    modifier = Modifier.padding(24.dp)
                                                ) {
                                                    Icon(Icons.Default.Search, contentDescription = null, tint = MailisSecondaryLabel, modifier = Modifier.size(56.dp))
                                                    Spacer(modifier = Modifier.height(10.dp))
                                                    Text(stringResource(R.string.inbox_search_empty_title, searchQuery), color = MailisSecondaryLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Text(stringResource(R.string.inbox_search_empty_subtitle), color = MailisSecondaryLabel, fontSize = 12.sp)
                                                }
                                            }
                                            hasActiveFilter -> {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    modifier = Modifier.padding(24.dp)
                                                ) {
                                                    Icon(currentFolder.icon, contentDescription = null, tint = MailisSecondaryLabel, modifier = Modifier.size(56.dp))
                                                    Spacer(modifier = Modifier.height(10.dp))
                                                    Text(stringResource(R.string.inbox_filter_empty_title), color = MailisSecondaryLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Text(stringResource(R.string.inbox_filter_empty_subtitle), color = MailisSecondaryLabel, fontSize = 12.sp)
                                                }
                                            }
                                            else -> {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Icon(currentFolder.icon, contentDescription = null, tint = MailisSecondaryLabel, modifier = Modifier.size(56.dp))
                                                    Spacer(modifier = Modifier.height(10.dp))
                                                    Text(stringResource(R.string.inbox_empty_folder, currentFolderLabel), color = MailisSecondaryLabel, fontSize = 15.sp)
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Text(
                                                        if (pendingLoginAccount == null) {
                                                            stringResource(R.string.inbox_pull_to_refresh)
                                                        } else {
                                                            stringResource(R.string.inbox_pull_or_sign_in)
                                                        },
                                                        color = MailisSecondaryLabel,
                                                        fontSize = 12.sp
                                                    )
                                                    if (pendingLoginAccount != null) {
                                                        Spacer(modifier = Modifier.height(10.dp))
                                                        TextButton(onClick = { triggerLogin(pendingLoginAccount) }) {
                                                            Text(
                                                                text = if (pendingLoginAccount.isMicrosoftOAuth()) {
                                                                    stringResource(R.string.inbox_sign_in_microsoft)
                                                                } else {
                                                                    stringResource(R.string.inbox_sign_in_now)
                                                                },
                                                                color = MailisBlue,
                                                                fontWeight = FontWeight.SemiBold
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                DateGroup.entries.forEach { group ->
                                    val groupItems = groupedByDate[group].orEmpty()
                                    if (groupItems.isNotEmpty()) {
                                        item(key = "header_${group.name}") {
                                            Text(
                                                text = stringResource(group.labelRes),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MailisSecondaryLabel,
                                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
                                            )
                                        }
                                        items(groupItems, key = { it.latest.id }) { convo ->
                                            val message = convo.latest
                                            val isSelected = message.id in selectedIds
                                            SwipeableMessageItem(
                                                message = message,
                                                accountBadgeEmail = if (isUnifiedView) accountEmails[message.accountId] else null,
                                                threadCount = convo.count,
                                                isUnread = convo.hasUnread,
                                                isStarred = convo.anyStarred,
                                                hasAttachments = convo.anyAttachments,
                                                isSelected = isSelected,
                                                inSelectionMode = inSelectionMode,
                                                leftAction = settings.swipeLeftAction,
                                                rightAction = settings.swipeRightAction,
                                                onSwipe = { action ->
                                                    scope.launch { viewModel.performSwipeAction(message, action) }
                                                },
                                                onClick = {
                                                    if (inSelectionMode) {
                                                        selectedIds = if (isSelected) selectedIds - message.id else selectedIds + message.id
                                                    } else if (message.folder == "DRAFTS" || message.folder == "OUTBOX") {
                                                        onOpenDraft(message.accountId, message.id)
                                                    } else {
                                                        scope.launch {
                                                            viewModel.markAsRead(message)
                                                            onNavigateToMessage(message.id)
                                                        }
                                                    }
                                                },
                                                onLongClick = {
                                                    selectedIds = if (isSelected) selectedIds - message.id else selectedIds + message.id
                                                },
                                                onStarClick = {
                                                    scope.launch { viewModel.toggleStar(message) }
                                                },
                                                onOutboxSendNow = if (message.folder == "OUTBOX") {
                                                    {
                                                        scope.launch {
                                                            viewModel.sendOutboxMessageNow(message)
                                                                .onSuccess {
                                                                    Toast.makeText(context, resources.getString(R.string.outbox_sent_single), Toast.LENGTH_SHORT).show()
                                                                }
                                                                .onFailure { err ->
                                                                    Toast.makeText(
                                                                        context,
                                                                        err.localizedMessage ?: resources.getString(R.string.outbox_send_failed),
                                                                        Toast.LENGTH_LONG
                                                                    ).show()
                                                                }
                                                        }
                                                    }
                                                } else null,
                                                onOutboxEdit = if (message.folder == "OUTBOX") {
                                                    { onOpenDraft(message.accountId, message.id) }
                                                } else null,
                                                onOutboxCancel = if (message.folder == "OUTBOX") {
                                                    { scope.launch { viewModel.cancelOutboxMessage(message) } }
                                                } else null
                                            )
                                        }
                                    }
                                }
                                if (hasMoreMessages && searchQuery.isBlank() && !hasActiveFilter) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    viewModel.loadOlderMessages(account, currentFolder.key, settings.isUnifiedInbox)
                                                },
                                                enabled = !isRefreshing,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.testTag("inbox_load_older_button")
                                            ) {
                                                Text(stringResource(R.string.inbox_load_older), color = MailisBlue)
                                            }
                                        }
                                    }
                                }
                                item { Spacer(modifier = Modifier.height(80.dp)) }
                            }
                        }
                    }
                }
            }
        }

        if (isWideScreen) {
            Row(modifier = Modifier.fillMaxSize()) {
                Surface(
                    modifier = Modifier
                        .width(272.dp)
                        .fillMaxHeight(),
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 1.dp
                ) {
                    sidebarContent {}
                }
                Box(modifier = Modifier.weight(1f)) {
                    mainContent(false)
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.width(292.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.background
                    ) {
                        sidebarContent { scope.launch { drawerState.close() } }
                    }
                }
            ) {
                mainContent(true)
            }
        }
    }

    if (showProfileSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val providerLabel = localizedProviderName(account.providerName)
        ModalBottomSheet(
            onDismissRequest = { showProfileSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SenderAvatar(name = displayName, email = account.email, size = 46.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(displayName, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$providerLabel • ${account.email}", fontSize = 13.sp, color = MailisSecondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = (if (account.isAuthenticated) MailisGreen else MailisOrange).copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = stringResource(
                                if (account.isAuthenticated) R.string.inbox_status_signed_in else R.string.inbox_status_signed_out
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (account.isAuthenticated) MailisGreen else MailisOrange
                        )
                    }
                }

                if (!account.isAuthenticated) {
                    Button(
                        onClick = {
                            showProfileSheet = false
                            triggerLogin(account)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("profile_sheet_login_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MailisBlue)
                    ) {
                        Text(
                            text = if (account.isMicrosoftOAuth()) {
                                stringResource(R.string.inbox_sign_in_microsoft)
                            } else {
                                stringResource(R.string.inbox_profile_sign_in_provider, providerLabel)
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (allAccounts.size > 1) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column {
                            allAccounts.forEachIndexed { index, item ->
                                val itemName = item.displayName.ifBlank { item.email.substringBefore("@") }
                                val isCurrent = item.id == account.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showProfileSheet = false
                                            if (!isCurrent) {
                                                viewModel.setActiveAccountId(item.id)
                                                onSwitchAccount(item.id)
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(if (item.isAuthenticated) MailisGreen else MailisOrange)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(itemName, fontSize = 14.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                                        Text(item.email, fontSize = 12.sp, color = MailisSecondaryLabel)
                                    }
                                    if (isCurrent) {
                                        Icon(Icons.Default.Check, contentDescription = stringResource(R.string.common_active), tint = MailisBlue, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (index < allAccounts.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 36.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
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
                            icon = Icons.Default.Person,
                            tint = MailisBlue,
                            label = stringResource(R.string.inbox_profile_edit),
                            tag = "profile_sheet_settings_row",
                            onClick = {
                                showProfileSheet = false
                                onNavigateToSettings()
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        )
                        SidebarToolRow(
                            icon = Icons.Default.PersonAdd,
                            tint = MailisGreen,
                            label = stringResource(R.string.inbox_profile_add_account),
                            tag = "profile_sheet_add_account_row",
                            onClick = {
                                showProfileSheet = false
                                onNavigateToAddAccount()
                            }
                        )
                    }
                }
            }
        }
    }

    val targetForDialog = loginTargetAccount
    if (targetForDialog != null) {
        val targetProviderLabel = localizedProviderName(targetForDialog.providerName)
        AlertDialog(
            onDismissRequest = {
                loginPassword = ""
                loginTargetAccount = null
            },
            title = { Text(stringResource(R.string.inbox_login_dialog_title, targetProviderLabel)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(targetForDialog.email, fontSize = 13.sp, color = MailisSecondaryLabel)
                    OutlinedTextField(
                        value = loginPassword,
                        onValueChange = { loginPassword = it },
                        label = { Text(stringResource(R.string.inbox_password_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = loginPassword.isNotBlank(),
                    onClick = {
                        val pw = loginPassword
                        loginPassword = ""
                        loginTargetAccount = null
                        viewModel.syncScope(targetForDialog, currentFolder.key, settings.isUnifiedInbox, passwordOverride = pw)
                    }
                ) { Text(stringResource(R.string.common_sign_in), color = MailisBlue, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    loginPassword = ""
                    loginTargetAccount = null
                }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text(stringResource(R.string.folder_create_title)) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text(stringResource(R.string.folder_create_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_folder_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newFolderName.trim().isNotEmpty(),
                    onClick = {
                        val name = newFolderName.trim()
                        showCreateFolderDialog = false
                        newFolderName = ""
                        scope.launch {
                            viewModel.createCustomFolder(account, name)
                                .onSuccess {
                                    Toast.makeText(
                                        context,
                                        resources.getString(R.string.folder_create_success, name),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        err.localizedMessage ?: resources.getString(R.string.folder_create_failed),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                        }
                    }
                ) {
                    Text(stringResource(R.string.common_save), color = MailisBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}
