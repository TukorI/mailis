package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AccountEntity
import com.example.data.AppPreferences
import com.example.data.AttachmentItem
import com.example.data.EmailRepository
import com.example.data.MailisSettings
import com.example.data.MessageEntity
import com.example.data.SwipeAction
import com.example.data.TemplateEntity
import com.example.data.ThemeMode
import com.example.sync.BackgroundSyncScheduler
import com.example.sync.BackgroundSyncWorker
import com.example.util.AttachmentDownloader
import com.example.util.CredentialStore
import com.example.util.ImapAuth
import com.example.util.InlineCidResolver
import com.example.util.MarkdownFormatter
import com.example.util.MicrosoftOAuthManager
import com.example.util.OutboxScheduler
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import com.example.util.SettingsBackupManager
import com.example.util.SmtpAttachment
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

sealed class SyncState {
    data object Idle : SyncState()
    data object Syncing : SyncState()
    data class Success(val newMessages: Int, val totalFetched: Int) : SyncState()
    data class NeedsPassword(val accountId: Long, val message: String) : SyncState()
    data class Error(val message: String) : SyncState()
}

sealed class SendOutcome {
    data object Sent : SendOutcome()
    data object SavedDraft : SendOutcome()
    data object QueuedOffline : SendOutcome()
    data object ScheduledWithUndo : SendOutcome()
    data class ScheduledLater(val triggerAtMs: Long) : SendOutcome()
}

data class PendingAccountSetup(
    val providerName: String = "Outlook",
    val displayName: String = "",
    val email: String = "",
    val imapHost: String = "outlook.office365.com",
    val imapPort: Int = 993,
    val smtpHost: String = "smtp.office365.com",
    val smtpPort: Int = 587,
    val signature: String = "",
    val signatureEnabled: Boolean = true
)

data class PendingComposeData(
    val recipient: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String? = null,
    val references: String? = null,
    val attachments: List<AttachmentItem> = emptyList()
)

data class PendingUndoBanner(
    val id: Long,
    @StringRes val labelRes: Int,
    val isSendUndo: Boolean = false
)

sealed class OAuthUiState {
    data object Idle : OAuthUiState()
    data object WaitingForBrowser : OAuthUiState()
    data object Exchanging : OAuthUiState()
    data class Completed(val accountId: Long, val isNewAccount: Boolean) : OAuthUiState()
    data class Error(val message: String) : OAuthUiState()
}

class EmailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = EmailRepository(application)
    private val prefs = AppPreferences(application)
    private val credentialStore = CredentialStore(application)
    private val oauthSetupPrefs = application.getSharedPreferences("mailis_oauth_setup", Context.MODE_PRIVATE)

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val _oauthState = MutableStateFlow<OAuthUiState>(OAuthUiState.Idle)
    val oauthState: StateFlow<OAuthUiState> = _oauthState.asStateFlow()

    private val _hasMoreMessages = MutableStateFlow(false)
    val hasMoreMessages: StateFlow<Boolean> = _hasMoreMessages.asStateFlow()

    private val _pendingUndoBanner = MutableStateFlow<PendingUndoBanner?>(null)
    val pendingUndoBanner: StateFlow<PendingUndoBanner?> = _pendingUndoBanner.asStateFlow()

    private val folderFetchLimits = mutableMapOf<String, Int>()
    private var activeSyncJob: Job? = null
    private var activeSyncScopeKey: String? = null

    private var pendingUndoJob: Job? = null
    private var pendingUndoRevert: (suspend () -> Unit)? = null
    private var pendingSendDraftId: Long? = null

    val accounts: StateFlow<List<AccountEntity>> = repository.accounts
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _accountsLoaded = MutableStateFlow(false)
    val accountsLoaded: StateFlow<Boolean> = _accountsLoaded.asStateFlow()

    val templates: StateFlow<List<TemplateEntity>> = repository.templates
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val knownContacts: StateFlow<List<String>> = repository.knownContacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<MailisSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, MailisSettings())

    private fun str(@StringRes resId: Int, vararg args: Any): String =
        getApplication<Application>().getString(resId, *args)

    init {
        viewModelScope.launch {
            repository.seedDefaultTemplatesIfEmpty()
            val currentSettings = prefs.settings.first()
            if (currentSettings.backgroundSyncIntervalMinutes > 0) {
                BackgroundSyncScheduler.schedule(getApplication(), currentSettings.backgroundSyncIntervalMinutes)
            }
            repository.accounts.first()
            _accountsLoaded.value = true
            flushOutbox()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun toggleUnifiedInbox(enabled: Boolean) {
        viewModelScope.launch { prefs.setUnifiedInbox(enabled) }
    }

    fun setSwipeLeftAction(action: SwipeAction) {
        viewModelScope.launch { prefs.setSwipeLeftAction(action) }
    }

    fun setSwipeRightAction(action: SwipeAction) {
        viewModelScope.launch { prefs.setSwipeRightAction(action) }
    }

    fun setActiveAccountId(accountId: Long) {
        viewModelScope.launch { prefs.setActiveAccountId(accountId) }
    }

    fun setBackgroundSyncIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            prefs.setBackgroundSyncIntervalMinutes(minutes)
            BackgroundSyncScheduler.schedule(getApplication(), minutes)
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setAppLockEnabled(enabled) }
    }

    fun setScreenshotProtectionEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setScreenshotProtectionEnabled(enabled) }
    }

    fun setUndoSendDelaySeconds(seconds: Int) {
        viewModelScope.launch { prefs.setUndoSendDelaySeconds(seconds) }
    }

    fun setConversationViewEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setConversationViewEnabled(enabled) }
    }

    fun setDarkHtmlReaderEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setDarkHtmlReaderEnabled(enabled) }
    }

    fun addTrustedImageSender(email: String) {
        viewModelScope.launch { prefs.addTrustedImageSender(email) }
    }

    fun clearTrustedImageSenders() {
        viewModelScope.launch { prefs.clearTrustedImageSenders() }
    }

    suspend fun setTranslatorEndpoint(url: String): Result<Unit> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            prefs.setTranslatorEndpoint("")
            return Result.success(Unit)
        }
        val validated = UrlValidator.validateHttpsUrl(trimmed)
        if (validated.isFailure) {
            return Result.failure(validated.exceptionOrNull() ?: IllegalArgumentException(str(R.string.settings_translator_invalid)))
        }
        val validUrl = validated.getOrThrow()
        if (TranslatorClient.isBlockedPublicHost(validUrl.host)) {
            return Result.failure(IllegalArgumentException(str(R.string.settings_translator_public_blocked)))
        }
        prefs.setTranslatorEndpoint(validUrl.toString())
        return Result.success(Unit)
    }

    fun getMessagesForFolder(accountId: Long, folder: String, unified: Boolean): Flow<List<MessageEntity>> {
        return repository.getMessagesForFolder(accountId, folder, unified)
    }

    fun getAllMessagesForScope(accountId: Long, unified: Boolean): Flow<List<MessageEntity>> {
        return repository.getAllMessagesForScope(accountId, unified)
    }

    fun getFolderCounts(accountId: Long, unified: Boolean): Flow<Map<String, Int>> {
        return repository.getFolderCounts(accountId, unified)
    }

    suspend fun getMessageById(id: Long): MessageEntity? = repository.getMessageById(id)

    suspend fun updateAccount(account: AccountEntity) = repository.updateAccount(account)

    fun clearSyncState() {
        _syncState.value = SyncState.Idle
    }

    fun clearOAuthState() {
        _oauthState.value = OAuthUiState.Idle
    }

    /**
     * Resets a stuck `WaitingForBrowser` OAuth state when the user returns from the browser
     * without completing Microsoft sign-in or taps Cancel.
     */
    fun cancelPendingOAuth() {
        if (_oauthState.value is OAuthUiState.WaitingForBrowser) {
            clearPendingSetup()
            _oauthState.value = OAuthUiState.Idle
        }
    }

    fun resetHasMoreHint() {
        _hasMoreMessages.value = false
    }

    fun startMicrosoftOAuth(
        context: Context,
        loginHint: String? = null,
        targetAccountId: Long? = null,
        setup: PendingAccountSetup? = null
    ) {
        if (setup != null) {
            savePendingSetup(setup)
        } else {
            clearPendingSetup()
        }
        _oauthState.value = OAuthUiState.WaitingForBrowser
        val launched = MicrosoftOAuthManager.launchSignIn(
            context = context,
            loginHint = loginHint,
            targetAccountId = targetAccountId
        )
        launched.onFailure { err ->
            _oauthState.value = OAuthUiState.Error(
                err.localizedMessage ?: str(R.string.error_oauth_browser)
            )
        }
    }

    fun handleOAuthRedirect(uri: Uri) {
        if (!MicrosoftOAuthManager.isOAuthRedirect(uri)) return
        _oauthState.value = OAuthUiState.Exchanging
        viewModelScope.launch {
            val result = MicrosoftOAuthManager.handleRedirectUri(getApplication(), uri)
            result.onFailure { err ->
                _oauthState.value = OAuthUiState.Error(
                    err.localizedMessage ?: str(R.string.error_oauth_failed)
                )
                return@launch
            }

            val (targetAccountId, tokens) = result.getOrThrow()
            val currentAccounts = repository.accounts.first()

            if (targetAccountId != null) {
                val existing = currentAccounts.find { it.id == targetAccountId }
                if (existing == null) {
                    _oauthState.value = OAuthUiState.Error(str(R.string.error_account_not_found))
                    return@launch
                }
                val imapCheck = RealImapClient.verifyLogin(
                    rawHost = existing.imapHost,
                    port = existing.imapPort,
                    email = existing.email,
                    auth = ImapAuth.OAuth2(tokens.accessToken)
                )
                if (imapCheck.isFailure) {
                    _oauthState.value = OAuthUiState.Error(
                        imapCheck.exceptionOrNull()?.localizedMessage ?: str(R.string.error_imap_xoauth_rejected)
                    )
                    return@launch
                }
                val saved = credentialStore.saveOAuthTokens(existing.id, tokens)
                if (!saved) {
                    _oauthState.value = OAuthUiState.Error(str(R.string.error_keystore_token_save))
                    return@launch
                }
                val updated = existing.copy(
                    authType = AccountEntity.AUTH_OAUTH2_MICROSOFT,
                    isAuthenticated = true
                )
                repository.updateAccount(updated)
                prefs.setActiveAccountId(existing.id)
                _oauthState.value = OAuthUiState.Completed(existing.id, isNewAccount = false)
                syncScope(updated, "INBOX", unified = false)
            } else {
                val setup = consumePendingSetup()
                    ?: PendingAccountSetup(signature = str(R.string.default_signature))
                val resolvedEmail = tokens.idTokenEmail?.trim()?.takeIf { it.isNotBlank() }
                    ?: setup.email.trim()
                if (resolvedEmail.isBlank()) {
                    _oauthState.value = OAuthUiState.Error(str(R.string.error_oauth_no_email))
                    return@launch
                }
                val imapCheck = RealImapClient.verifyLogin(
                    rawHost = setup.imapHost,
                    port = setup.imapPort,
                    email = resolvedEmail,
                    auth = ImapAuth.OAuth2(tokens.accessToken)
                )
                if (imapCheck.isFailure) {
                    _oauthState.value = OAuthUiState.Error(
                        imapCheck.exceptionOrNull()?.localizedMessage ?: str(R.string.error_imap_xoauth_rejected)
                    )
                    return@launch
                }
                val resolvedName = setup.displayName.trim()
                    .ifBlank { tokens.idTokenName.orEmpty().trim() }
                    .ifBlank { deriveDisplayName(resolvedEmail) }

                val existingAccount = currentAccounts.find { it.email.equals(resolvedEmail, ignoreCase = true) }
                val accountId = if (existingAccount != null) {
                    val updated = existingAccount.copy(
                        displayName = resolvedName,
                        imapHost = setup.imapHost,
                        imapPort = setup.imapPort,
                        smtpHost = setup.smtpHost,
                        smtpPort = setup.smtpPort,
                        signature = setup.signature.ifBlank { str(R.string.default_signature) },
                        signatureEnabled = setup.signatureEnabled,
                        authType = AccountEntity.AUTH_OAUTH2_MICROSOFT,
                        isAuthenticated = true
                    )
                    repository.updateAccount(updated)
                    existingAccount.id
                } else {
                    val account = AccountEntity(
                        providerName = setup.providerName,
                        displayName = resolvedName,
                        email = resolvedEmail,
                        imapHost = setup.imapHost,
                        imapPort = setup.imapPort,
                        smtpHost = setup.smtpHost,
                        smtpPort = setup.smtpPort,
                        signature = setup.signature.ifBlank { str(R.string.default_signature) },
                        signatureEnabled = setup.signatureEnabled,
                        isAuthenticated = true,
                        authType = AccountEntity.AUTH_OAUTH2_MICROSOFT
                    )
                    repository.insertAccount(account)
                }
                val saved = credentialStore.saveOAuthTokens(accountId, tokens)
                if (!saved) {
                    val storedAccount = repository.accounts.first().find { it.id == accountId }
                    if (storedAccount != null) {
                        repository.updateAccount(storedAccount.copy(isAuthenticated = false))
                    }
                    _oauthState.value = OAuthUiState.Error(str(R.string.error_keystore_token_save))
                    return@launch
                }
                prefs.setActiveAccountId(accountId)
                val finalAccount = repository.accounts.first().find { it.id == accountId }
                _oauthState.value = OAuthUiState.Completed(accountId, isNewAccount = existingAccount == null)
                if (finalAccount != null) {
                    syncScope(finalAccount, "INBOX", unified = false)
                }
            }
        }
    }

    suspend fun addAccount(
        providerName: String,
        displayName: String,
        email: String,
        password: String,
        imapHost: String,
        imapPort: Int,
        smtpHost: String,
        smtpPort: Int,
        signature: String,
        signatureEnabled: Boolean
    ): Result<Long> {
        val trimmedEmail = email.trim()
        val trimmedImap = imapHost.trim()
        val trimmedSmtp = smtpHost.trim()

        val currentAccounts = repository.accounts.first()
        if (currentAccounts.any { it.email.equals(trimmedEmail, ignoreCase = true) }) {
            return Result.failure(
                IllegalStateException(str(R.string.setup_error_duplicate_account, trimmedEmail))
            )
        }

        val loginCheck = RealImapClient.verifyLogin(
            rawHost = trimmedImap,
            port = imapPort,
            email = trimmedEmail,
            password = password
        )
        if (loginCheck.isFailure) {
            return Result.failure(
                loginCheck.exceptionOrNull()
                    ?: IllegalStateException(str(R.string.error_server_login_failed))
            )
        }

        val resolvedName = displayName.trim().ifBlank { deriveDisplayName(trimmedEmail) }
        val account = AccountEntity(
            providerName = providerName,
            displayName = resolvedName,
            email = trimmedEmail,
            imapHost = trimmedImap,
            imapPort = imapPort,
            smtpHost = trimmedSmtp,
            smtpPort = smtpPort,
            signature = signature,
            signatureEnabled = signatureEnabled,
            isAuthenticated = true,
            authType = AccountEntity.AUTH_PASSWORD
        )
        val targetId = repository.insertAccount(account)

        val saved = credentialStore.savePassword(targetId, password)
        if (!saved) {
            val stored = repository.accounts.first().find { it.id == targetId }
            if (stored != null) {
                repository.updateAccount(stored.copy(isAuthenticated = false))
            }
            return Result.failure(
                IllegalStateException(str(R.string.error_keystore_password_save))
            )
        }

        prefs.setActiveAccountId(targetId)
        val finalAccount = repository.accounts.first().find { it.id == targetId }
        if (finalAccount != null) {
            viewModelScope.launch {
                syncScope(finalAccount, "INBOX", unified = false, passwordOverride = password)
            }
        }
        return Result.success(targetId)
    }

    fun loadOlderMessages(activeAccount: AccountEntity, folder: String, unified: Boolean) {
        if (folder == "OUTBOX") return
        val key = scopeKey(activeAccount.id, folder, unified)
        if (_syncState.value is SyncState.Syncing && activeSyncScopeKey == key) return
        val nextLimit = ((folderFetchLimits[key] ?: RealImapClient.DEFAULT_FETCH_LIMIT) + 25).coerceAtMost(200)
        folderFetchLimits[key] = nextLimit
        syncScope(activeAccount, folder, unified)
    }

    fun syncScope(
        activeAccount: AccountEntity,
        folder: String = "INBOX",
        unified: Boolean = false,
        passwordOverride: String? = null
    ) {
        if (folder == "OUTBOX") {
            viewModelScope.launch { flushOutbox() }
            return
        }
        val limitKey = scopeKey(activeAccount.id, folder, unified)
        // Skip only if the exact same scope is already syncing; if user switched folders, cancel old sync and start the new one.
        if (activeSyncJob?.isActive == true) {
            if (activeSyncScopeKey == limitKey && passwordOverride == null) return
            activeSyncJob?.cancel()
        }
        activeSyncScopeKey = limitKey
        val fetchLimit = folderFetchLimits[limitKey] ?: RealImapClient.DEFAULT_FETCH_LIMIT

        activeSyncJob = viewModelScope.launch {
            _syncState.value = SyncState.Syncing
            flushOutbox()

            val allAccounts = repository.accounts.first()
            val targets = if (unified && passwordOverride == null && allAccounts.size > 1) {
                listOf(activeAccount) + allAccounts.filter { it.id != activeAccount.id }
            } else {
                listOf(activeAccount)
            }

            var totalNew = 0
            var totalFetched = 0
            var anyMore = false
            var anySucceeded = false
            var firstNeedsPassword: SyncState.NeedsPassword? = null
            var firstError: SyncState.Error? = null

            for ((index, target) in targets.withIndex()) {
                val override = if (index == 0) passwordOverride else null
                when (val outcome = syncSingleAccount(target, folder, override, fetchLimit)) {
                    is SingleSyncOutcome.Success -> {
                        anySucceeded = true
                        totalNew += outcome.newMessages
                        totalFetched += outcome.totalFetched
                        if (outcome.hasMore) anyMore = true
                    }
                    is SingleSyncOutcome.NeedsPassword -> {
                        if (firstNeedsPassword == null) {
                            firstNeedsPassword = SyncState.NeedsPassword(target.id, outcome.message)
                        }
                    }
                    is SingleSyncOutcome.Error -> {
                        if (firstError == null) {
                            firstError = SyncState.Error(outcome.message)
                        }
                    }
                }
            }

            _hasMoreMessages.value = anyMore
            _syncState.value = when {
                firstNeedsPassword != null -> firstNeedsPassword
                anySucceeded -> SyncState.Success(newMessages = totalNew, totalFetched = totalFetched)
                firstError != null -> firstError
                else -> SyncState.Idle
            }
        }
    }

    private fun scopeKey(accountId: Long, folder: String, unified: Boolean): String =
        if (unified) "UNIFIED:$folder" else "$accountId:$folder"

    private sealed class SingleSyncOutcome {
        data class Success(val newMessages: Int, val totalFetched: Int, val hasMore: Boolean) : SingleSyncOutcome()
        data class NeedsPassword(val message: String) : SingleSyncOutcome()
        data class Error(val message: String) : SingleSyncOutcome()
    }

    private suspend fun syncSingleAccount(
        account: AccountEntity,
        folder: String,
        passwordOverride: String?,
        fetchLimit: Int
    ): SingleSyncOutcome {
        val auth: ImapAuth = if (passwordOverride != null) {
            ImapAuth.Password(passwordOverride)
        } else {
            resolveAuthForAccount(account).getOrElse { err ->
                val msg = err.localizedMessage ?: str(R.string.error_auth_required)
                return if (msg.contains("Keystore", ignoreCase = true)) {
                    SingleSyncOutcome.Error(msg)
                } else {
                    SingleSyncOutcome.NeedsPassword(msg)
                }
            }
        }

        val result = RealImapClient.fetchFolder(
            rawHost = account.imapHost,
            port = account.imapPort,
            email = account.email,
            auth = auth,
            logicalFolder = folder,
            fetchLimit = fetchLimit
        )

        return result.fold(
            onSuccess = { fetchResult ->
                if (passwordOverride != null) {
                    credentialStore.savePassword(account.id, passwordOverride)
                }
                if (!account.isAuthenticated) {
                    repository.updateAccount(account.copy(isAuthenticated = true))
                }

                val fetchedList = fetchResult.emails
                if (fetchResult.mailboxExists) {
                    val serverUids = fetchedList.map { it.serverUid }.toSet()
                    val minUid = if (fetchResult.fetchedFromStart) null else serverUids.minOrNull()
                    if (fetchResult.totalOnServer == 0 || fetchResult.fetchedFromStart || minUid != null) {
                        repository.deleteMissingServerMessages(
                            accountId = account.id,
                            folder = folder,
                            serverUids = serverUids,
                            minServerUid = minUid
                        )
                    }
                }

                var newCount = 0
                fetchedList.forEach { item ->
                    val existing = repository.findByServerUid(account.id, item.folder, item.serverUid)
                        ?: item.messageIdHeader?.let {
                            repository.findByMessageIdHeader(account.id, item.folder, it)
                        }
                        ?: repository.findLocalMovedMatch(
                            accountId = account.id,
                            folder = item.folder,
                            senderEmail = item.senderEmail,
                            subject = item.subject,
                            timestamp = item.timestamp
                        )
                    val encodedAttachments = AttachmentItem.encodeList(item.attachments)
                    if (existing == null) {
                        repository.insertMessage(
                            MessageEntity(
                                accountId = account.id,
                                folder = item.folder,
                                senderName = item.senderName,
                                senderEmail = item.senderEmail,
                                recipient = item.recipient,
                                cc = item.cc,
                                subject = item.subject,
                                body = item.body,
                                timestamp = item.timestamp,
                                isRead = item.isRead,
                                isStarred = item.isStarred,
                                hasAttachments = item.hasAttachments,
                                attachmentName = encodedAttachments,
                                requestReadReceipt = item.requestReadReceipt,
                                serverUid = item.serverUid,
                                bodyHtml = item.bodyHtml,
                                messageIdHeader = item.messageIdHeader,
                                inReplyTo = item.inReplyTo,
                                referencesHeader = item.referencesHeader
                            )
                        )
                        newCount++
                    } else {
                        val isNewerLocalDraft = existing.folder == "DRAFTS" && existing.timestamp > item.timestamp + 60_000L
                        val nextAttachments = mergeAttachmentMetadata(existing.attachmentName, encodedAttachments)
                        val nextReceipt = existing.requestReadReceipt || item.requestReadReceipt
                        val needsUpdate = existing.serverUid != item.serverUid ||
                            existing.isRead != item.isRead ||
                            existing.isStarred != item.isStarred ||
                            existing.attachmentName != nextAttachments ||
                            existing.requestReadReceipt != nextReceipt ||
                            existing.cc != item.cc.ifBlank { existing.cc } ||
                            existing.messageIdHeader == null && item.messageIdHeader != null ||
                            (!isNewerLocalDraft && (
                                (existing.bodyHtml.isNullOrBlank() && !item.bodyHtml.isNullOrBlank()) ||
                                    existing.body != item.body
                                ))
                        if (needsUpdate) {
                            repository.updateMessage(
                                existing.copy(
                                    serverUid = item.serverUid,
                                    isRead = item.isRead,
                                    isStarred = item.isStarred,
                                    hasAttachments = existing.hasAttachments || item.hasAttachments,
                                    attachmentName = nextAttachments,
                                    requestReadReceipt = nextReceipt,
                                    cc = item.cc.ifBlank { existing.cc },
                                    messageIdHeader = item.messageIdHeader ?: existing.messageIdHeader,
                                    inReplyTo = item.inReplyTo ?: existing.inReplyTo,
                                    referencesHeader = item.referencesHeader ?: existing.referencesHeader,
                                    body = if (isNewerLocalDraft) existing.body else item.body,
                                    bodyHtml = if (isNewerLocalDraft) existing.bodyHtml else (item.bodyHtml ?: existing.bodyHtml)
                                )
                            )
                        }
                    }
                }
                SingleSyncOutcome.Success(
                    newMessages = newCount,
                    totalFetched = fetchedList.size,
                    hasMore = fetchResult.mailboxExists && !fetchResult.fetchedFromStart
                )
            },
            onFailure = { err ->
                val msg = err.localizedMessage ?: str(R.string.error_fetch_failed)
                if (msg.contains("Anmeldung fehlgeschlagen", ignoreCase = true) ||
                    msg.contains("Sign-in failed", ignoreCase = true) ||
                    msg.contains("OAuth2", ignoreCase = true)
                ) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                    SingleSyncOutcome.NeedsPassword(msg)
                } else {
                    SingleSyncOutcome.Error(msg)
                }
            }
        )
    }

    /**
     * Preserves already-downloaded local FileProvider URIs while upgrading server `partId`/size metadata.
     */
    private fun mergeAttachmentMetadata(existingJson: String?, incomingJson: String?): String? {
        if (existingJson.isNullOrBlank()) return incomingJson
        if (incomingJson.isNullOrBlank()) return existingJson
        val existingList = AttachmentItem.decodeList(existingJson)
        val incomingList = AttachmentItem.decodeList(incomingJson)
        if (existingList.any { it.uriString.isNotBlank() }) {
            val merged = incomingList.map { inc ->
                val match = existingList.find { it.name == inc.name && it.uriString.isNotBlank() }
                if (match != null) inc.copy(uriString = match.uriString) else inc
            }
            return AttachmentItem.encodeList(merged)
        }
        return incomingJson
    }

    suspend fun ensureFullMessage(message: MessageEntity): MessageEntity {
        val uid = message.serverUid ?: return message
        if (message.body.isNotBlank() || !message.bodyHtml.isNullOrBlank()) return message
        if (message.folder == "DRAFTS" || message.folder == "SENT" || message.folder == "OUTBOX") return message
        val account = repository.accounts.first().find { it.id == message.accountId } ?: return message
        val auth = resolveAuthForAccount(account).getOrNull() ?: return message

        val fetched = RealImapClient.fetchMessageByUid(
            rawHost = account.imapHost,
            port = account.imapPort,
            email = account.email,
            auth = auth,
            logicalFolder = message.folder,
            uid = uid
        ).getOrNull() ?: return message

        val updated = message.copy(
            body = fetched.body,
            bodyHtml = fetched.bodyHtml ?: message.bodyHtml,
            attachmentName = mergeAttachmentMetadata(message.attachmentName, AttachmentItem.encodeList(fetched.attachments)),
            requestReadReceipt = message.requestReadReceipt || fetched.requestReadReceipt,
            cc = fetched.cc.ifBlank { message.cc },
            messageIdHeader = fetched.messageIdHeader ?: message.messageIdHeader,
            inReplyTo = fetched.inReplyTo ?: message.inReplyTo,
            referencesHeader = fetched.referencesHeader ?: message.referencesHeader
        )
        if (updated != message) {
            repository.updateMessage(updated)
        }
        return updated
    }

    /**
     * Downloads a server attachment part on demand via IMAP `BODY.PEEK[partId]` into cache
     * and persists the local FileProvider URI on the message's attachment metadata.
     */
    suspend fun downloadAttachment(
        message: MessageEntity,
        attachment: AttachmentItem
    ): Result<Pair<MessageEntity, AttachmentItem>> {
        val uid = message.serverUid
            ?: return Result.failure(IllegalStateException(str(R.string.detail_attachment_download_failed)))
        if (attachment.partId.isBlank()) {
            return Result.failure(IllegalStateException(str(R.string.detail_attachment_server_only)))
        }
        val account = repository.accounts.first().find { it.id == message.accountId }
            ?: return Result.failure(IllegalStateException(str(R.string.error_account_not_found)))
        val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }

        val downloaded = AttachmentDownloader.downloadToCacheAndGetUri(
            context = getApplication(),
            account = account,
            auth = auth,
            logicalFolder = message.folder,
            serverUid = uid,
            attachment = attachment
        ).getOrElse { return Result.failure(it) }

        val (file, uri) = downloaded
        val updatedAttachment = attachment.copy(
            uriString = uri.toString(),
            sizeBytes = if (file.length() > 0L) file.length() else attachment.sizeBytes
        )
        val allAttachments = AttachmentItem.decodeList(message.attachmentName).map { item ->
            if (item.partId == attachment.partId && item.name == attachment.name) updatedAttachment else item
        }
        val updatedMsg = message.copy(attachmentName = AttachmentItem.encodeList(allAttachments))
        repository.updateMessage(updatedMsg)
        return Result.success(updatedMsg to updatedAttachment)
    }

    private suspend fun resolveAuthForAccount(account: AccountEntity): Result<ImapAuth> {
        return if (account.isMicrosoftOAuth()) {
            var tokens = credentialStore.getOAuthTokens(account.id)
            if (tokens == null) {
                if (account.isAuthenticated) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                }
                return Result.failure(
                    IllegalStateException(str(R.string.error_oauth_required, account.email))
                )
            }
            if (tokens.isExpiredSoon()) {
                val refreshed = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken)
                if (refreshed.isFailure) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                    return Result.failure(
                        IllegalStateException(str(R.string.error_oauth_expired, account.email))
                    )
                }
                tokens = refreshed.getOrThrow()
                if (!credentialStore.saveOAuthTokens(account.id, tokens)) {
                    return Result.failure(
                        IllegalStateException(str(R.string.error_keystore_token_refresh))
                    )
                }
            }
            Result.success(ImapAuth.OAuth2(tokens.accessToken))
        } else {
            val password = credentialStore.getPassword(account.id)
            if (password.isNullOrBlank()) {
                if (account.isAuthenticated) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                }
                Result.failure(
                    IllegalStateException(str(R.string.error_password_missing, account.email))
                )
            } else {
                Result.success(ImapAuth.Password(password))
            }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * Schedules an email send with a configurable undo buffer (e.g., 5 seconds).
     * Saves immediately as a local draft; if the user taps Undo in time, sending is cancelled
     * and the draft remains safely available in Drafts.
     */
    suspend fun sendOrScheduleMessage(
        account: AccountEntity,
        recipient: String,
        cc: String = "",
        bcc: String = "",
        subject: String,
        body: String,
        attachments: List<AttachmentItem> = emptyList(),
        requestReadReceipt: Boolean = false,
        includeSignature: Boolean = account.signatureEnabled,
        asDraft: Boolean = false,
        draftId: Long = -1L,
        inReplyTo: String? = null,
        references: String? = null
    ): Result<SendOutcome> {
        val undoSeconds = settings.value.undoSendDelaySeconds
        if (!asDraft && undoSeconds > 0 && isNetworkAvailable()) {
            // Save temporarily as local draft first so nothing is lost if user cancels
            val cleanRecipient = recipient.trim()
            val cleanCc = cc.trim()
            val cleanBcc = bcc.trim()
            val resolvedSubject = subject.trim().ifBlank { str(R.string.common_no_subject) }
            val tempDraft = MessageEntity(
                id = if (draftId > 0L) draftId else 0L,
                accountId = account.id,
                folder = "DRAFTS",
                senderName = str(R.string.common_me),
                senderEmail = account.email,
                recipient = cleanRecipient,
                cc = cleanCc,
                bcc = cleanBcc,
                subject = resolvedSubject,
                body = body,
                timestamp = System.currentTimeMillis(),
                isRead = true,
                hasAttachments = attachments.isNotEmpty(),
                attachmentName = AttachmentItem.encodeList(attachments),
                requestReadReceipt = requestReadReceipt,
                inReplyTo = inReplyTo,
                referencesHeader = references
            )
            val storedDraftId = if (draftId > 0L) {
                repository.updateMessage(tempDraft)
                draftId
            } else {
                repository.insertMessage(tempDraft)
            }

            commitPendingUndoImmediately()
            val bannerId = System.currentTimeMillis()
            pendingSendDraftId = storedDraftId
            pendingUndoRevert = {
                // Draft stays in DRAFTS folder so user can reopen/edit it immediately
                pendingSendDraftId = null
            }
            _pendingUndoBanner.value = PendingUndoBanner(
                id = bannerId,
                labelRes = R.string.inbox_undo_sending,
                isSendUndo = true
            )
            pendingUndoJob = viewModelScope.launch {
                delay(undoSeconds * 1000L)
                if (_pendingUndoBanner.value?.id == bannerId) {
                    _pendingUndoBanner.value = null
                }
                pendingUndoRevert = null
                pendingSendDraftId = null
                val sendRes = sendMessage(
                    account = account,
                    recipient = recipient,
                    cc = cc,
                    bcc = bcc,
                    subject = subject,
                    body = body,
                    attachments = attachments,
                    requestReadReceipt = requestReadReceipt,
                    includeSignature = includeSignature,
                    asDraft = false,
                    draftId = storedDraftId,
                    inReplyTo = inReplyTo,
                    references = references
                )
                sendRes.onFailure { err ->
                    _syncState.value = SyncState.Error(
                        err.localizedMessage ?: str(R.string.compose_error_send_failed)
                    )
                }
            }
            return Result.success(SendOutcome.ScheduledWithUndo)
        }

        return sendMessage(
            account = account,
            recipient = recipient,
            cc = cc,
            bcc = bcc,
            subject = subject,
            body = body,
            attachments = attachments,
            requestReadReceipt = requestReadReceipt,
            includeSignature = includeSignature,
            asDraft = asDraft,
            draftId = draftId,
            inReplyTo = inReplyTo,
            references = references
        )
    }

    suspend fun sendMessage(
        account: AccountEntity,
        recipient: String,
        cc: String = "",
        bcc: String = "",
        subject: String,
        body: String,
        attachments: List<AttachmentItem> = emptyList(),
        requestReadReceipt: Boolean = false,
        includeSignature: Boolean = account.signatureEnabled,
        asDraft: Boolean = false,
        draftId: Long = -1L,
        inReplyTo: String? = null,
        references: String? = null
    ): Result<SendOutcome> {
        val cleanRecipient = recipient.trim()
        val cleanCc = cc.trim()
        val cleanBcc = bcc.trim()
        val resolvedSubject = subject.trim().ifBlank { str(R.string.common_no_subject) }
        val finalBody = if (!asDraft && includeSignature && account.signature.isNotBlank()) {
            OutboxScheduler.appendSignatureIfMissing(body, account.signature)
        } else {
            body
        }

        val htmlBody = if (!asDraft && MarkdownFormatter.hasMarkdownFormatting(finalBody)) {
            MarkdownFormatter.toHtml(finalBody)
        } else {
            null
        }

        if (!asDraft) {
            val smtpAttachments = readSmtpAttachments(attachments).getOrElse { err ->
                return Result.failure(err)
            }
            val authResult = resolveAuthForAccount(account)
            if (authResult.isFailure) {
                return Result.failure(
                    authResult.exceptionOrNull()
                        ?: IllegalStateException(str(R.string.error_account_not_signed_in))
                )
            }
            val auth = authResult.getOrThrow()

            // Offline queueing into OUTBOX
            if (!isNetworkAvailable()) {
                return queueIntoOutbox(
                    account = account,
                    cleanRecipient = cleanRecipient,
                    cleanCc = cleanCc,
                    cleanBcc = cleanBcc,
                    resolvedSubject = resolvedSubject,
                    finalBody = finalBody,
                    htmlBody = htmlBody,
                    attachments = attachments,
                    requestReadReceipt = requestReadReceipt,
                    draftId = draftId,
                    inReplyTo = inReplyTo,
                    references = references
                )
            }

            val smtpResult = RealSmtpClient.sendEmail(
                rawHost = account.smtpHost,
                port = account.smtpPort,
                fromEmail = account.email,
                fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
                toEmail = cleanRecipient,
                ccEmail = cleanCc,
                bccEmail = cleanBcc,
                subject = resolvedSubject,
                body = finalBody,
                auth = auth,
                requestReadReceipt = requestReadReceipt,
                htmlBody = htmlBody,
                attachments = smtpAttachments,
                inReplyTo = inReplyTo,
                references = references
            )
            if (smtpResult.isFailure) {
                val err = smtpResult.exceptionOrNull()
                if (err is IOException) {
                    return queueIntoOutbox(
                        account = account,
                        cleanRecipient = cleanRecipient,
                        cleanCc = cleanCc,
                        cleanBcc = cleanBcc,
                        resolvedSubject = resolvedSubject,
                        finalBody = finalBody,
                        htmlBody = htmlBody,
                        attachments = attachments,
                        requestReadReceipt = requestReadReceipt,
                        draftId = draftId,
                        inReplyTo = inReplyTo,
                        references = references
                    )
                }
                return Result.failure(err ?: IllegalStateException(str(R.string.error_smtp_send_failed)))
            }

            val sentPayload = smtpResult.getOrThrow()
            if (draftId > 0L) {
                val draftMsg = repository.getMessageById(draftId)
                repository.deleteMessage(draftId)
                val serverUid = draftMsg?.serverUid
                if (serverUid != null && serverUid > 0L) {
                    runCatching {
                        RealImapClient.moveOrDeleteMessage(
                            rawHost = account.imapHost,
                            port = account.imapPort,
                            email = account.email,
                            auth = auth,
                            sourceLogicalFolder = "DRAFTS",
                            uid = serverUid,
                            targetLogicalFolder = null
                        )
                    }
                }
            }

            // Mirror sent email to IMAP Sent folder on providers that do NOT auto-save SMTP sends
            var sentUid: Long? = null
            if (!BackgroundSyncWorker.providerAutoSavesSent(account.imapHost)) {
                sentUid = runCatching {
                    RealImapClient.appendMessage(
                        rawHost = account.imapHost,
                        port = account.imapPort,
                        email = account.email,
                        auth = auth,
                        logicalFolder = "SENT",
                        rfc5322 = sentPayload.rawRfc5322,
                        flags = listOf("\\Seen")
                    ).getOrNull()
                }.getOrNull()
            }

            repository.insertMessage(
                MessageEntity(
                    accountId = account.id,
                    folder = "SENT",
                    senderName = str(R.string.common_me),
                    senderEmail = account.email,
                    recipient = cleanRecipient,
                    cc = cleanCc,
                    subject = resolvedSubject,
                    body = finalBody,
                    timestamp = System.currentTimeMillis(),
                    isRead = true,
                    hasAttachments = attachments.isNotEmpty(),
                    attachmentName = AttachmentItem.encodeList(attachments),
                    requestReadReceipt = requestReadReceipt,
                    serverUid = sentUid,
                    bodyHtml = htmlBody,
                    messageIdHeader = sentPayload.messageId,
                    inReplyTo = inReplyTo,
                    referencesHeader = references
                )
            )
            return Result.success(SendOutcome.Sent)
        }

        // Save Draft locally + best-effort IMAP APPEND to server DRAFTS folder
        val existingDraft = if (draftId > 0L) repository.getMessageById(draftId) else null
        var remoteDraftUid: Long? = existingDraft?.serverUid
        if (account.isAuthenticated && isNetworkAvailable()) {
            val auth = resolveAuthForAccount(account).getOrNull()
            if (auth != null) {
                runCatching {
                    if (remoteDraftUid != null && remoteDraftUid > 0L) {
                        RealImapClient.moveOrDeleteMessage(
                            rawHost = account.imapHost,
                            port = account.imapPort,
                            email = account.email,
                            auth = auth,
                            sourceLogicalFolder = "DRAFTS",
                            uid = remoteDraftUid,
                            targetLogicalFolder = null
                        )
                    }
                    val draftRfc = RealSmtpClient.buildRfc5322Message(
                        fromEmail = account.email,
                        fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
                        toEmail = cleanRecipient,
                        ccEmail = cleanCc,
                        subject = resolvedSubject,
                        body = finalBody,
                        requestReadReceipt = requestReadReceipt,
                        inReplyTo = inReplyTo,
                        references = references,
                        applyDotStuffing = false
                    )
                    remoteDraftUid = RealImapClient.appendMessage(
                        rawHost = account.imapHost,
                        port = account.imapPort,
                        email = account.email,
                        auth = auth,
                        logicalFolder = "DRAFTS",
                        rfc5322 = draftRfc,
                        flags = listOf("\\Draft", "\\Seen")
                    ).getOrNull()
                }
            }
        }

        val msg = MessageEntity(
            id = if (draftId > 0L) draftId else 0L,
            accountId = account.id,
            folder = "DRAFTS",
            senderName = str(R.string.common_me),
            senderEmail = account.email,
            recipient = cleanRecipient,
            cc = cleanCc,
            bcc = cleanBcc,
            subject = resolvedSubject,
            body = finalBody,
            timestamp = System.currentTimeMillis(),
            isRead = true,
            hasAttachments = attachments.isNotEmpty(),
            attachmentName = AttachmentItem.encodeList(attachments),
            requestReadReceipt = requestReadReceipt,
            serverUid = remoteDraftUid,
            bodyHtml = htmlBody,
            inReplyTo = inReplyTo,
            referencesHeader = references
        )
        if (draftId > 0L) {
            repository.updateMessage(msg)
        } else {
            repository.insertMessage(msg)
        }
        return Result.success(SendOutcome.SavedDraft)
    }

    private suspend fun queueIntoOutbox(
        account: AccountEntity,
        cleanRecipient: String,
        cleanCc: String,
        cleanBcc: String,
        resolvedSubject: String,
        finalBody: String,
        htmlBody: String?,
        attachments: List<AttachmentItem>,
        requestReadReceipt: Boolean,
        draftId: Long,
        inReplyTo: String?,
        references: String?,
        scheduledAtMs: Long = 0L
    ): Result<SendOutcome> {
        if (draftId > 0L) {
            repository.deleteMessage(draftId)
        }
        repository.insertMessage(
            MessageEntity(
                accountId = account.id,
                folder = "OUTBOX",
                senderName = str(R.string.common_me),
                senderEmail = account.email,
                recipient = cleanRecipient,
                cc = cleanCc,
                bcc = cleanBcc,
                subject = resolvedSubject,
                body = finalBody,
                timestamp = System.currentTimeMillis(),
                isRead = true,
                hasAttachments = attachments.isNotEmpty(),
                attachmentName = AttachmentItem.encodeList(attachments),
                requestReadReceipt = requestReadReceipt,
                bodyHtml = htmlBody,
                inReplyTo = inReplyTo,
                referencesHeader = references,
                scheduledAtMs = scheduledAtMs
            )
        )
        return if (scheduledAtMs > System.currentTimeMillis()) {
            BackgroundSyncScheduler.scheduleOneTimeOutboxFlush(
                getApplication(),
                scheduledAtMs - System.currentTimeMillis()
            )
            Result.success(SendOutcome.ScheduledLater(scheduledAtMs))
        } else {
            Result.success(SendOutcome.QueuedOffline)
        }
    }

    suspend fun scheduleMessageForLater(
        account: AccountEntity,
        recipient: String,
        cc: String = "",
        bcc: String = "",
        subject: String,
        body: String,
        attachments: List<AttachmentItem> = emptyList(),
        requestReadReceipt: Boolean = false,
        includeSignature: Boolean = account.signatureEnabled,
        draftId: Long = -1L,
        inReplyTo: String? = null,
        references: String? = null,
        scheduledAtMs: Long
    ): Result<SendOutcome> {
        if (scheduledAtMs <= System.currentTimeMillis()) {
            return Result.failure(IllegalArgumentException(str(R.string.compose_send_later_invalid_time)))
        }
        val finalBody = if (includeSignature && account.signature.isNotBlank()) {
            OutboxScheduler.appendSignatureIfMissing(body, account.signature)
        } else {
            body
        }
        val htmlBody = if (MarkdownFormatter.hasMarkdownFormatting(finalBody)) {
            MarkdownFormatter.toHtml(finalBody)
        } else null
        return queueIntoOutbox(
            account = account,
            cleanRecipient = recipient.trim(),
            cleanCc = cc.trim(),
            cleanBcc = bcc.trim(),
            resolvedSubject = subject.trim().ifBlank { str(R.string.common_no_subject) },
            finalBody = finalBody,
            htmlBody = htmlBody,
            attachments = attachments,
            requestReadReceipt = requestReadReceipt,
            draftId = draftId,
            inReplyTo = inReplyTo,
            references = references,
            scheduledAtMs = scheduledAtMs
        )
    }

    suspend fun sendOutboxMessageNow(msg: MessageEntity): Result<Unit> {
        if (!isNetworkAvailable()) {
            return Result.failure(IOException(str(R.string.error_smtp_send_failed)))
        }
        val allAccounts = repository.accounts.first()
        val account = allAccounts.find { it.id == msg.accountId }
            ?: return Result.failure(IllegalStateException(str(R.string.error_account_not_found)))
        val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }
        val items = AttachmentItem.decodeList(msg.attachmentName)
        val smtpAttachments = if (items.isNotEmpty()) {
            readSmtpAttachments(items).getOrElse { emptyList() }
        } else emptyList()
        val htmlBody = msg.bodyHtml ?: if (MarkdownFormatter.hasMarkdownFormatting(msg.body)) {
            MarkdownFormatter.toHtml(msg.body)
        } else null
        val sendRes = RealSmtpClient.sendEmail(
            rawHost = account.smtpHost,
            port = account.smtpPort,
            fromEmail = account.email,
            fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
            toEmail = msg.recipient,
            ccEmail = msg.cc,
            bccEmail = msg.bcc,
            subject = msg.subject,
            body = msg.body,
            auth = auth,
            requestReadReceipt = msg.requestReadReceipt,
            htmlBody = htmlBody,
            attachments = smtpAttachments,
            inReplyTo = msg.inReplyTo,
            references = msg.referencesHeader
        )
        if (sendRes.isFailure) {
            return Result.failure(sendRes.exceptionOrNull() ?: IOException(str(R.string.error_smtp_send_failed)))
        }
        val payload = sendRes.getOrThrow()
        var sentUid: Long? = null
        if (!BackgroundSyncWorker.providerAutoSavesSent(account.imapHost)) {
            sentUid = runCatching {
                RealImapClient.appendMessage(
                    rawHost = account.imapHost,
                    port = account.imapPort,
                    email = account.email,
                    auth = auth,
                    logicalFolder = "SENT",
                    rfc5322 = payload.rawRfc5322,
                    flags = listOf("\\Seen")
                ).getOrNull()
            }.getOrNull()
        }
        repository.updateMessage(
            msg.copy(
                folder = "SENT",
                timestamp = System.currentTimeMillis(),
                serverUid = sentUid,
                messageIdHeader = payload.messageId,
                bcc = "",
                scheduledAtMs = 0L
            )
        )
        return Result.success(Unit)
    }

    suspend fun cancelOutboxMessage(msg: MessageEntity) {
        repository.deleteMessage(msg.id)
    }

    suspend fun flushOutbox(): Int {
        if (!isNetworkAvailable()) return 0
        val queued = repository.getOutboxMessagesOnce()
        if (queued.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val allAccounts = repository.accounts.first()
        var sentCount = 0
        for (msg in queued) {
            if (!OutboxScheduler.isDueToSend(msg.scheduledAtMs, now)) continue
            val account = allAccounts.find { it.id == msg.accountId } ?: continue
            val auth = resolveAuthForAccount(account).getOrNull() ?: continue
            val items = AttachmentItem.decodeList(msg.attachmentName)
            val smtpAttachments = if (items.isNotEmpty()) {
                readSmtpAttachments(items).getOrElse { emptyList() }
            } else emptyList()
            val sendRes = RealSmtpClient.sendEmail(
                rawHost = account.smtpHost,
                port = account.smtpPort,
                fromEmail = account.email,
                fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
                toEmail = msg.recipient,
                ccEmail = msg.cc,
                bccEmail = msg.bcc,
                subject = msg.subject,
                body = msg.body,
                auth = auth,
                requestReadReceipt = msg.requestReadReceipt,
                htmlBody = msg.bodyHtml,
                attachments = smtpAttachments,
                inReplyTo = msg.inReplyTo,
                references = msg.referencesHeader
            )
            if (sendRes.isSuccess) {
                val payload = sendRes.getOrThrow()
                var sentUid: Long? = null
                if (!BackgroundSyncWorker.providerAutoSavesSent(account.imapHost)) {
                    sentUid = runCatching {
                        RealImapClient.appendMessage(
                            rawHost = account.imapHost,
                            port = account.imapPort,
                            email = account.email,
                            auth = auth,
                            logicalFolder = "SENT",
                            rfc5322 = payload.rawRfc5322,
                            flags = listOf("\\Seen")
                        ).getOrNull()
                    }.getOrNull()
                }
                repository.updateMessage(
                    msg.copy(
                        folder = "SENT",
                        timestamp = System.currentTimeMillis(),
                        serverUid = sentUid,
                        messageIdHeader = payload.messageId,
                        bcc = "",
                        scheduledAtMs = 0L
                    )
                )
                sentCount++
            }
        }
        return sentCount
    }

    private suspend fun readSmtpAttachments(items: List<AttachmentItem>): Result<List<SmtpAttachment>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val resolver = app.contentResolver
                val ownPackage = app.packageName
                val ownFileProvider = "$ownPackage.fileprovider"
                var totalBytes = 0L
                val maxTotalBytes = 15L * 1024L * 1024L
                val buffer = ByteArray(8192)
                items.map { item ->
                    val uri = runCatching { item.uriString.toUri() }.getOrNull()
                        ?: throw IllegalStateException(str(R.string.error_attachment_invalid_uri, item.name))
                    val authority = uri.authority.orEmpty()
                    val isOwnPrivateNonFileProvider = authority.startsWith(ownPackage, ignoreCase = true) &&
                        !authority.equals(ownFileProvider, ignoreCase = true)
                    if (!uri.scheme.equals("content", ignoreCase = true) || isOwnPrivateNonFileProvider) {
                        throw IllegalStateException(str(R.string.error_attachment_invalid_uri, item.name))
                    }
                    val out = java.io.ByteArrayOutputStream()
                    resolver.openInputStream(uri)?.use { stream ->
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > maxTotalBytes) {
                                throw IllegalStateException(str(R.string.error_attachment_too_large))
                            }
                            out.write(buffer, 0, read)
                        }
                    } ?: throw IllegalStateException(str(R.string.error_attachment_unreadable, item.name))
                    SmtpAttachment(
                        filename = item.name,
                        mimeType = item.mimeType,
                        bytes = out.toByteArray()
                    )
                }
            }
        }

    /**
     * Performs a swipe action with an Undo window for Archive and Delete operations.
     */
    suspend fun performSwipeAction(message: MessageEntity, action: SwipeAction) {
        when (action) {
            SwipeAction.ARCHIVE -> {
                if (message.folder != "ARCHIVE" && message.folder != "OUTBOX") {
                    moveOrDeleteBatchWithUndo(
                        messages = listOf(message),
                        targetFolder = "ARCHIVE",
                        labelRes = R.string.inbox_undo_archived
                    )
                }
            }
            SwipeAction.DELETE -> {
                val target = if (message.folder == "TRASH" || message.folder == "OUTBOX") null else "TRASH"
                moveOrDeleteBatchWithUndo(
                    messages = listOf(message),
                    targetFolder = target,
                    labelRes = if (target == null) R.string.inbox_undo_deleted else R.string.inbox_undo_moved_trash
                )
            }
            SwipeAction.TOGGLE_READ -> setReadStatusWithImapSync(message, !message.isRead)
            SwipeAction.STAR -> toggleStar(message)
            SwipeAction.NONE -> Unit
        }
    }

    suspend fun bulkSetReadStatus(messages: List<MessageEntity>, isRead: Boolean) {
        messages.forEach { msg ->
            if (msg.isRead != isRead) {
                setReadStatusWithImapSync(msg, isRead)
            }
        }
    }

    suspend fun bulkArchiveWithUndo(messages: List<MessageEntity>) {
        val eligible = messages.filter { it.folder != "ARCHIVE" && it.folder != "OUTBOX" }
        if (eligible.isEmpty()) return
        moveOrDeleteBatchWithUndo(eligible, targetFolder = "ARCHIVE", labelRes = R.string.inbox_undo_archived)
    }

    suspend fun bulkDeleteWithUndo(messages: List<MessageEntity>) {
        if (messages.isEmpty()) return
        val allPermanent = messages.all { it.folder == "TRASH" || it.folder == "OUTBOX" }
        moveOrDeleteBatchWithUndo(
            messages = messages,
            targetFolder = if (allPermanent) null else "TRASH",
            labelRes = if (allPermanent) R.string.inbox_undo_deleted else R.string.inbox_undo_moved_trash
        )
    }

    private suspend fun moveOrDeleteBatchWithUndo(
        messages: List<MessageEntity>,
        targetFolder: String?,
        @StringRes labelRes: Int
    ) {
        commitPendingUndoImmediately()
        val originals = messages.map { repository.getMessageById(it.id) ?: it }
        originals.forEach { msg ->
            val effectiveTarget = if (msg.folder == "TRASH" || msg.folder == "OUTBOX") null else targetFolder
            if (effectiveTarget == null) {
                repository.deleteMessage(msg.id)
            } else {
                repository.updateMessage(msg.copy(folder = effectiveTarget, serverUid = null))
            }
        }

        val bannerId = System.currentTimeMillis()
        pendingUndoRevert = {
            originals.forEach { orig ->
                val exists = repository.getMessageById(orig.id)
                if (exists == null) {
                    repository.insertMessage(orig)
                } else {
                    repository.updateMessage(orig)
                }
            }
        }
        _pendingUndoBanner.value = PendingUndoBanner(id = bannerId, labelRes = labelRes, isSendUndo = false)
        pendingUndoJob = viewModelScope.launch {
            delay(5_000L)
            if (_pendingUndoBanner.value?.id == bannerId) {
                _pendingUndoBanner.value = null
            }
            pendingUndoRevert = null
            originals.forEach { orig ->
                val effectiveTarget = if (orig.folder == "TRASH" || orig.folder == "OUTBOX") null else targetFolder
                syncMoveOrDeleteToImap(orig, effectiveTarget)
            }
        }
    }

    fun undoPendingAction() {
        val job = pendingUndoJob
        val revert = pendingUndoRevert
        pendingUndoJob = null
        pendingUndoRevert = null
        _pendingUndoBanner.value = null
        job?.cancel()
        if (revert != null) {
            viewModelScope.launch { revert() }
        }
    }

    fun dismissPendingUndoBanner() {
        _pendingUndoBanner.value = null
    }

    private fun commitPendingUndoImmediately() {
        // If a previous undo banner was active, let its IMAP job finish cleanly without reverting
        _pendingUndoBanner.value = null
        pendingUndoRevert = null
        pendingSendDraftId = null
    }

    suspend fun trashOrDeleteMessage(message: MessageEntity) {
        val target = if (message.folder == "TRASH" || message.folder == "OUTBOX") null else "TRASH"
        moveOrDeleteWithImapSync(message, targetFolder = target)
    }

    private suspend fun moveOrDeleteWithImapSync(message: MessageEntity, targetFolder: String?) {
        val fullOriginal = repository.getMessageById(message.id) ?: message
        if (targetFolder == null) {
            repository.deleteMessage(fullOriginal.id)
        } else {
            repository.updateMessage(fullOriginal.copy(folder = targetFolder, serverUid = null))
        }
        syncMoveOrDeleteToImap(fullOriginal, targetFolder)
    }

    private suspend fun syncMoveOrDeleteToImap(original: MessageEntity, targetFolder: String?) {
        val sourceFolder = original.folder
        val uid = original.serverUid ?: return
        if (sourceFolder == "OUTBOX") return
        val account = repository.accounts.first().find { it.id == original.accountId } ?: return
        if (!account.isAuthenticated) return
        val auth = resolveAuthForAccount(account).getOrNull() ?: return

        val remoteResult = RealImapClient.moveOrDeleteMessage(
            rawHost = account.imapHost,
            port = account.imapPort,
            email = account.email,
            auth = auth,
            sourceLogicalFolder = sourceFolder,
            uid = uid,
            targetLogicalFolder = targetFolder
        )
        remoteResult.onSuccess { newDestUid ->
            if (targetFolder != null && newDestUid != null && newDestUid > 0L) {
                val moved = repository.getMessageById(original.id)
                if (moved != null && moved.folder == targetFolder) {
                    repository.updateMessage(moved.copy(serverUid = newDestUid))
                }
            }
        }.onFailure { err ->
            if (targetFolder == null) {
                repository.insertMessage(original)
            } else {
                repository.updateMessage(original)
            }
            _syncState.value = SyncState.Error(
                err.localizedMessage ?: str(R.string.error_imap_sync_change)
            )
        }
    }

    private suspend fun setReadStatusWithImapSync(message: MessageEntity, isRead: Boolean) {
        repository.setReadStatus(message.id, isRead)
        val uid = message.serverUid
        if (uid != null && message.folder != "DRAFTS" && message.folder != "OUTBOX") {
            val account = repository.accounts.first().find { it.id == message.accountId }
            if (account != null && account.isAuthenticated) {
                val auth = resolveAuthForAccount(account).getOrNull() ?: return
                val remoteResult = RealImapClient.setFlag(
                    rawHost = account.imapHost,
                    port = account.imapPort,
                    email = account.email,
                    auth = auth,
                    logicalFolder = message.folder,
                    uid = uid,
                    flag = "\\Seen",
                    add = isRead
                )
                if (remoteResult.isFailure) {
                    repository.setReadStatus(message.id, message.isRead)
                }
            }
        }
    }

    suspend fun toggleStar(message: MessageEntity) {
        val newStarred = !message.isStarred
        val fullMsg = repository.getMessageById(message.id) ?: message
        repository.updateMessage(fullMsg.copy(isStarred = newStarred))
        val uid = fullMsg.serverUid
        if (uid != null && fullMsg.folder != "DRAFTS" && fullMsg.folder != "OUTBOX") {
            val account = repository.accounts.first().find { it.id == fullMsg.accountId }
            if (account != null && account.isAuthenticated) {
                val auth = resolveAuthForAccount(account).getOrNull() ?: return
                val remoteResult = RealImapClient.setFlag(
                    rawHost = account.imapHost,
                    port = account.imapPort,
                    email = account.email,
                    auth = auth,
                    logicalFolder = fullMsg.folder,
                    uid = uid,
                    flag = "\\Flagged",
                    add = newStarred
                )
                if (remoteResult.isFailure) {
                    repository.updateMessage(fullMsg)
                }
            }
        }
    }

    suspend fun markAsRead(message: MessageEntity) {
        if (!message.isRead) {
            setReadStatusWithImapSync(message, true)
        }
    }

    suspend fun toggleReadStatus(message: MessageEntity) {
        setReadStatusWithImapSync(message, !message.isRead)
    }

    suspend fun confirmReadReceipt(message: MessageEntity, account: AccountEntity?): Result<Unit> {
        if (account == null) {
            return Result.failure(IllegalStateException(str(R.string.error_receipt_no_account)))
        }
        val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }
        val receiptTarget = RealSmtpClient.sanitizeEmailAddress(message.senderEmail)
        val receiptSubject = str(R.string.receipt_subject_prefix, message.subject)
        val receiptBody = str(R.string.receipt_body, message.subject, account.email)

        val sendResult = RealSmtpClient.sendEmail(
            rawHost = account.smtpHost,
            port = account.smtpPort,
            fromEmail = account.email,
            fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
            toEmail = receiptTarget,
            subject = receiptSubject,
            body = receiptBody,
            auth = auth,
            inReplyTo = message.messageIdHeader
        )
        if (sendResult.isFailure) {
            return Result.failure(
                sendResult.exceptionOrNull()
                    ?: IllegalStateException(str(R.string.error_receipt_send_failed))
            )
        }

        val payload = sendResult.getOrThrow()
        var sentUid: Long? = null
        if (!BackgroundSyncWorker.providerAutoSavesSent(account.imapHost)) {
            sentUid = runCatching {
                RealImapClient.appendMessage(
                    rawHost = account.imapHost,
                    port = account.imapPort,
                    email = account.email,
                    auth = auth,
                    logicalFolder = "SENT",
                    rfc5322 = payload.rawRfc5322,
                    flags = listOf("\\Seen")
                ).getOrNull()
            }.getOrNull()
        }

        repository.confirmReadReceipt(message.id)
        repository.insertMessage(
            MessageEntity(
                accountId = account.id,
                folder = "SENT",
                senderName = str(R.string.common_me),
                senderEmail = account.email,
                recipient = receiptTarget,
                subject = receiptSubject,
                body = receiptBody,
                isRead = true,
                serverUid = sentUid,
                messageIdHeader = payload.messageId
            )
        )
        return Result.success(Unit)
    }

    suspend fun translateMessage(text: String, targetLang: String): Result<String> =
        TranslatorClient.translate(text, targetLang, settings.value.translatorEndpoint)

    suspend fun saveTemplate(id: Long = 0L, title: String, content: String) {
        val entity = TemplateEntity(id = id, title = title.trim(), content = content.trim())
        if (id == 0L) repository.insertTemplate(entity) else repository.updateTemplate(entity)
    }

    suspend fun deleteTemplate(id: Long) = repository.deleteTemplate(id)

    fun customFoldersFlow(accountId: Long): Flow<List<String>> = prefs.customFoldersFlow(accountId)

    suspend fun refreshCustomFolders(account: AccountEntity): Result<List<String>> {
        val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }
        return RealImapClient.listCustomMailboxes(
            rawHost = account.imapHost,
            port = account.imapPort,
            email = account.email,
            auth = auth
        ).onSuccess { list ->
            prefs.setCustomFolders(account.id, list)
        }
    }

    suspend fun createCustomFolder(account: AccountEntity, displayName: String): Result<String> {
        val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }
        return RealImapClient.createMailbox(
            rawHost = account.imapHost,
            port = account.imapPort,
            email = account.email,
            auth = auth,
            displayName = displayName
        ).onSuccess { wireName ->
            prefs.addCustomFolder(account.id, wireName)
        }
    }

    suspend fun moveMessageToFolder(message: MessageEntity, targetFolder: String): Result<Unit> {
        if (message.folder == targetFolder) return Result.success(Unit)
        val allAccounts = repository.accounts.first()
        val account = allAccounts.find { it.id == message.accountId }
        val serverUid = message.serverUid
        var nextUid: Long? = serverUid
        if (account != null && account.isAuthenticated && serverUid != null && serverUid > 0L && isNetworkAvailable()) {
            val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }
            val moveRes = RealImapClient.moveOrDeleteMessage(
                rawHost = account.imapHost,
                port = account.imapPort,
                email = account.email,
                auth = auth,
                sourceLogicalFolder = message.folder,
                uid = serverUid,
                targetLogicalFolder = targetFolder
            )
            if (moveRes.isFailure) {
                return Result.failure(moveRes.exceptionOrNull() ?: IOException(str(R.string.error_imap_sync_change)))
            }
            nextUid = moveRes.getOrNull()
        }
        repository.updateMessage(message.copy(folder = targetFolder, serverUid = nextUid))
        return Result.success(Unit)
    }

    suspend fun getThreadMessages(message: MessageEntity): List<MessageEntity> {
        val allForAccount = repository.getAllMessagesForScope(message.accountId, unified = false).first()
        val targetNorm = com.example.ui.components.normalizeThreadSubject(message.subject)
        val targetIds = buildSet {
            message.messageIdHeader?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            message.inReplyTo?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            message.referencesHeader?.split(Regex("\\s+"))?.filter { it.isNotBlank() }?.forEach { add(it) }
        }
        return allForAccount.filter { candidate ->
            if (candidate.folder == "DRAFTS" || candidate.folder == "OUTBOX" || candidate.folder == "TRASH") {
                return@filter candidate.id == message.id
            }
            val candidateIds = buildSet {
                candidate.messageIdHeader?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                candidate.inReplyTo?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                candidate.referencesHeader?.split(Regex("\\s+"))?.filter { it.isNotBlank() }?.forEach { add(it) }
            }
            val sharedId = targetIds.isNotEmpty() && candidateIds.any { it in targetIds }
            val sameSubject = targetNorm.isNotBlank() &&
                com.example.ui.components.normalizeThreadSubject(candidate.subject) == targetNorm
            candidate.id == message.id || sharedId || sameSubject
        }.sortedBy { it.timestamp }
    }

    suspend fun resolveInlineImages(message: MessageEntity): Map<String, String> = withContext(Dispatchers.IO) {
        val html = message.bodyHtml ?: return@withContext emptyMap()
        val referenced = InlineCidResolver.extractReferencedCids(html)
        if (referenced.isEmpty()) return@withContext emptyMap()
        val attachments = AttachmentItem.decodeList(message.attachmentName)
        val candidates = attachments.filter { it.contentId.isNotBlank() && it.contentId in referenced }
        if (candidates.isEmpty()) return@withContext emptyMap()

        val allAccounts = repository.accounts.first()
        val account = allAccounts.find { it.id == message.accountId } ?: return@withContext emptyMap()
        val auth = resolveAuthForAccount(account).getOrNull()
        val uid = message.serverUid

        val resolved = mutableMapOf<String, String>()
        for (item in candidates) {
            val bytes = if (item.uriString.isNotBlank()) {
                runCatching {
                    getApplication<Application>().contentResolver
                        .openInputStream(item.uriString.toUri())?.use { it.readBytes() }
                }.getOrNull()
            } else if (auth != null && uid != null && uid > 0L && item.partId.isNotBlank() && isNetworkAvailable()) {
                RealImapClient.fetchAttachmentBytes(
                    rawHost = account.imapHost,
                    port = account.imapPort,
                    email = account.email,
                    auth = auth,
                    logicalFolder = message.folder,
                    uid = uid,
                    partId = item.partId,
                    encoding = item.encoding
                ).getOrNull()
            } else null

            if (bytes != null && bytes.isNotEmpty() && bytes.size <= 3 * 1024 * 1024) {
                resolved[item.contentId] = InlineCidResolver.buildDataUri(item.mimeType, bytes)
            }
        }
        resolved
    }

    suspend fun exportSettingsBackup(passphrase: String): Result<String> {
        val accs = repository.accounts.first()
        val tpls = repository.templates.first()
        val currentSettings = settings.value
        return SettingsBackupManager.exportEncrypted(accs, tpls, currentSettings, passphrase)
    }

    suspend fun importSettingsBackup(json: String, passphrase: String): Result<Pair<Int, Int>> {
        val restored = SettingsBackupManager.importEncrypted(json, passphrase).getOrElse { return Result.failure(it) }
        val existingEmails = repository.accounts.first().map { it.email.lowercase() }.toSet()
        var addedAccounts = 0
        for (acc in restored.accounts) {
            if (acc.email.lowercase() !in existingEmails) {
                repository.insertAccount(acc.copy(id = 0L, isAuthenticated = false))
                addedAccounts++
            }
        }
        val existingTitles = repository.templates.first().map { it.title.lowercase() }.toSet()
        var addedTemplates = 0
        for (tpl in restored.templates) {
            if (tpl.title.lowercase() !in existingTitles) {
                repository.insertTemplate(tpl.copy(id = 0L))
                addedTemplates++
            }
        }
        prefs.applyBackupSettings(restored.settings)
        BackgroundSyncScheduler.schedule(getApplication(), restored.settings.backgroundSyncIntervalMinutes)
        return Result.success(addedAccounts to addedTemplates)
    }

    suspend fun deleteAccount(id: Long) {
        credentialStore.deletePassword(id)
        repository.deleteAccount(id)
        folderFetchLimits.keys.removeAll { it.startsWith("$id:") }
        pendingComposeData = null
        _syncState.value = SyncState.Idle
    }

    private fun savePendingSetup(setup: PendingAccountSetup) {
        oauthSetupPrefs.edit {
            putString("provider", setup.providerName)
            putString("display_name", setup.displayName)
            putString("email", setup.email)
            putString("imap_host", setup.imapHost)
            putInt("imap_port", setup.imapPort)
            putString("smtp_host", setup.smtpHost)
            putInt("smtp_port", setup.smtpPort)
            putString("signature", setup.signature)
            putBoolean("sig_enabled", setup.signatureEnabled)
            putBoolean("has_setup", true)
        }
    }

    private fun consumePendingSetup(): PendingAccountSetup? {
        if (!oauthSetupPrefs.getBoolean("has_setup", false)) return null
        val setup = PendingAccountSetup(
            providerName = oauthSetupPrefs.getString("provider", "Outlook").orEmpty(),
            displayName = oauthSetupPrefs.getString("display_name", "").orEmpty(),
            email = oauthSetupPrefs.getString("email", "").orEmpty(),
            imapHost = oauthSetupPrefs.getString("imap_host", "outlook.office365.com").orEmpty(),
            imapPort = oauthSetupPrefs.getInt("imap_port", 993),
            smtpHost = oauthSetupPrefs.getString("smtp_host", "smtp.office365.com").orEmpty(),
            smtpPort = oauthSetupPrefs.getInt("smtp_port", 587),
            signature = oauthSetupPrefs.getString("signature", "").orEmpty(),
            signatureEnabled = oauthSetupPrefs.getBoolean("sig_enabled", true)
        )
        clearPendingSetup()
        return setup
    }

    private fun clearPendingSetup() {
        oauthSetupPrefs.edit { clear() }
    }

    private var pendingComposeData: PendingComposeData? = null

    fun setPendingComposeData(data: PendingComposeData) {
        pendingComposeData = data
    }

    fun consumePendingComposeData(): PendingComposeData? {
        val data = pendingComposeData
        pendingComposeData = null
        return data
    }

    private fun deriveDisplayName(email: String): String =
        email.substringBefore("@")
            .split(".", "_", "-")
            .filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
            .ifBlank { email }
}
