package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AccountEntity
import com.example.data.MessageEntity
import com.example.data.SwipeAction
import com.example.ui.EmailViewModel
import com.example.ui.OAuthUiState
import com.example.ui.SyncState
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import kotlinx.coroutines.launch

private data class FolderItem(
    val key: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val tint: Color
)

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
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val oauthState by viewModel.oauthState.collectAsStateWithLifecycle()
    val allAccounts by viewModel.accounts.collectAsStateWithLifecycle()
    val hasMoreMessages by viewModel.hasMoreMessages.collectAsStateWithLifecycle()

    LaunchedEffect(oauthState) {
        if (oauthState is OAuthUiState.Completed) {
            viewModel.clearOAuthState()
        }
    }

    val folders = remember {
        listOf(
            FolderItem("INBOX", R.string.folder_inbox, Icons.Default.Inbox, MailisBlue),
            FolderItem("SENT", R.string.folder_sent, Icons.Default.Send, MailisGreen),
            FolderItem("DRAFTS", R.string.folder_drafts, Icons.Default.Drafts, MailisOrange),
            FolderItem("ARCHIVE", R.string.folder_archive, Icons.Default.Archive, Color(0xFF5856D6)),
            FolderItem("TRASH", R.string.folder_trash, Icons.Default.Delete, MailisRed)
        )
    }
    var selectedTab by remember(account.id) { mutableIntStateOf(0) }
    var searchQuery by remember(account.id) { mutableStateOf("") }
    var loginTargetAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var showProfileSheet by remember { mutableStateOf(false) }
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

    val currentFolder = folders[selectedTab]
    val currentFolderLabel = stringResource(currentFolder.labelRes)
    val messagesFlow = remember(account.id, currentFolder.key, settings.isUnifiedInbox) {
        viewModel.getMessagesForFolder(account.id, currentFolder.key, settings.isUnifiedInbox)
    }
    val messages by messagesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val countsFlow = remember(account.id, settings.isUnifiedInbox) {
        viewModel.getFolderCounts(account.id, settings.isUnifiedInbox)
    }
    val folderCounts by countsFlow.collectAsStateWithLifecycle(initialValue = emptyMap())

    val filteredMessages = remember(messages, searchQuery) {
        if (searchQuery.isBlank()) messages else messages.filter {
            it.subject.contains(searchQuery, ignoreCase = true) ||
                it.senderName.contains(searchQuery, ignoreCase = true) ||
                it.senderEmail.contains(searchQuery, ignoreCase = true) ||
                it.recipient.contains(searchQuery, ignoreCase = true) ||
                it.body.contains(searchQuery, ignoreCase = true)
        }
    }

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
    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
    BackHandler(enabled = !drawerState.isOpen && searchQuery.isNotEmpty()) {
        searchQuery = ""
    }
    val isRefreshing = syncState is SyncState.Syncing

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        val sidebarContent: @Composable (onItemSelected: () -> Unit) -> Unit = { closeDrawer ->
            MailboxSidebar(
                displayName = displayName,
                email = if (settings.isUnifiedInbox && allAccounts.size > 1) {
                    stringResource(R.string.inbox_accounts_active, allAccounts.size)
                } else {
                    account.email
                },
                isAuthenticated = account.isAuthenticated,
                folders = folders,
                selectedIndex = selectedTab,
                folderCounts = folderCounts,
                onSelectFolder = { index ->
                    selectedTab = index
                    searchQuery = ""
                    viewModel.clearSyncState()
                    viewModel.resetHasMoreHint()
                    closeDrawer()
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
                topBar = {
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
                                            stringResource(R.string.inbox_folder_accounts, currentFolderLabel, allAccounts.size)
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
                },
                floatingActionButton = {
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
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("inbox_search_input"),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )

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
                                            text = stringResource(R.string.inbox_new_messages, state.newMessages),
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
                            viewModel.syncScope(account, currentFolder.key, settings.isUnifiedInbox)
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
                            if (filteredMessages.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier.fillParentMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (searchQuery.isNotBlank()) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(24.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Search,
                                                    contentDescription = null,
                                                    tint = MailisSecondaryLabel,
                                                    modifier = Modifier.size(56.dp)
                                                )
                                                Spacer(modifier = Modifier.height(10.dp))
                                                Text(
                                                    stringResource(R.string.inbox_search_empty_title, searchQuery),
                                                    color = MailisSecondaryLabel,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    stringResource(R.string.inbox_search_empty_subtitle),
                                                    color = MailisSecondaryLabel,
                                                    fontSize = 12.sp
                                                )
                                            }
                                        } else {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Icon(
                                                    currentFolder.icon,
                                                    contentDescription = null,
                                                    tint = MailisSecondaryLabel,
                                                    modifier = Modifier.size(56.dp)
                                                )
                                                Spacer(modifier = Modifier.height(10.dp))
                                                Text(
                                                    stringResource(R.string.inbox_empty_folder, currentFolderLabel),
                                                    color = MailisSecondaryLabel,
                                                    fontSize = 15.sp
                                                )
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
                                                    TextButton(
                                                        onClick = { triggerLogin(pendingLoginAccount) }
                                                    ) {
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
                            } else {
                                items(filteredMessages, key = { it.id }) { message ->
                                    SwipeableMessageItem(
                                        message = message,
                                        accountBadgeEmail = if (isUnifiedView) accountEmails[message.accountId] else null,
                                        leftAction = settings.swipeLeftAction,
                                        rightAction = settings.swipeRightAction,
                                        onSwipe = { action ->
                                            scope.launch { viewModel.performSwipeAction(message, action) }
                                        },
                                        onClick = {
                                            if (message.folder == "DRAFTS") {
                                                onOpenDraft(message.accountId, message.id)
                                            } else {
                                                scope.launch {
                                                    viewModel.markAsRead(message)
                                                    onNavigateToMessage(message.id)
                                                }
                                            }
                                        },
                                        onStarClick = {
                                            scope.launch { viewModel.toggleStar(message) }
                                        }
                                    )
                                }
                                if (hasMoreMessages && searchQuery.isBlank()) {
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
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(MailisBlue.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = displayName.take(1).uppercase(),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = MailisBlue
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$providerLabel • ${account.email}",
                            fontSize = 13.sp,
                            color = MailisSecondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                                            if (!isCurrent) onSwitchAccount(item.id)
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
                    Text(
                        text = targetForDialog.email,
                        fontSize = 13.sp,
                        color = MailisSecondaryLabel
                    )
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
}

@Composable
private fun MailboxSidebar(
    displayName: String,
    email: String,
    isAuthenticated: Boolean,
    folders: List<FolderItem>,
    selectedIndex: Int,
    folderCounts: Map<String, Int>,
    onSelectFolder: (Int) -> Unit,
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
                    val isSelected = index == selectedIndex
                    val count = folderCounts[folder.key] ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) MailisBlue.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onSelectFolder(index) }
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
                            text = stringResource(folder.labelRes),
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) MailisBlue else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (count > 0) {
                            Text(
                                text = count.toString(),
                                fontSize = 14.sp,
                                color = if (folder.key == "INBOX") MailisBlue else MailisSecondaryLabel,
                                fontWeight = if (folder.key == "INBOX") FontWeight.SemiBold else FontWeight.Normal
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
private fun SidebarToolRow(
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
private fun SwipeableMessageItem(
    message: MessageEntity,
    accountBadgeEmail: String?,
    leftAction: SwipeAction,
    rightAction: SwipeAction,
    onSwipe: (SwipeAction) -> Unit,
    onClick: () -> Unit,
    onStarClick: () -> Unit
) {
    val currentLeftAction by rememberUpdatedState(leftAction)
    val currentRightAction by rememberUpdatedState(rightAction)
    val currentOnSwipe by rememberUpdatedState(onSwipe)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> currentRightAction != SwipeAction.NONE
                SwipeToDismissBoxValue.EndToStart -> currentLeftAction != SwipeAction.NONE
                SwipeToDismissBoxValue.Settled -> false
            }
        }
    )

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
        enableDismissFromStartToEnd = rightAction != SwipeAction.NONE,
        enableDismissFromEndToStart = leftAction != SwipeAction.NONE,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val action = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> rightAction
                SwipeToDismissBoxValue.EndToStart -> leftAction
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
            onClick = onClick,
            onStarClick = onStarClick
        )
    }
}

@Composable
private fun MessageItemCard(
    message: MessageEntity,
    accountBadgeEmail: String?,
    onClick: () -> Unit,
    onStarClick: () -> Unit
) {
    val headerLabel = if (message.folder == "SENT" || message.folder == "DRAFTS") {
        stringResource(
            R.string.inbox_to_recipient,
            message.recipient.ifBlank { stringResource(R.string.inbox_no_recipient) }
        )
    } else {
        message.senderName
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("message_card_${message.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!message.isRead) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MailisBlue)
                )
            } else {
                Spacer(modifier = Modifier.width(10.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = headerLabel,
                        fontWeight = if (!message.isRead) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (message.hasAttachments) {
                        Icon(Icons.Default.AttachFile, contentDescription = stringResource(R.string.inbox_attachment_desc), tint = MailisSecondaryLabel, modifier = Modifier.size(15.dp))
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = message.subject,
                    fontWeight = if (!message.isRead) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                val previewText = com.example.util.RealImapClient.cleanPlainText(message.body)
                    .replace(Regex("[*`#]"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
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
            }

            IconButton(onClick = onStarClick) {
                Icon(
                    imageVector = if (message.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = stringResource(R.string.inbox_star_desc),
                    tint = if (message.isStarred) Color(0xFFFFCC00) else MailisSecondaryLabel
                )
            }
        }
    }
}

@Composable
private fun localizedProviderName(providerName: String): String =
    if (providerName == "Benutzerdefiniert" || providerName == "Custom") {
        stringResource(R.string.setup_provider_custom)
    } else {
        providerName
    }
