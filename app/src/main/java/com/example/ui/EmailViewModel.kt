package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AccountEntity
import com.example.data.AppPreferences
import com.example.data.AttachmentItem
import com.example.data.EmailRepository
import com.example.data.MailisSettings
import com.example.data.MessageEntity
import com.example.data.SwipeAction
import com.example.data.TemplateEntity
import com.example.util.CredentialStore
import com.example.util.ImapAuth
import com.example.util.MarkdownFormatter
import com.example.util.MicrosoftOAuthManager
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import com.example.util.SmtpAttachment
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class SyncState {
    data object Idle : SyncState()
    data object Syncing : SyncState()
    data class Success(val newMessages: Int, val totalFetched: Int) : SyncState()
    data class NeedsPassword(val accountId: Long, val message: String) : SyncState()
    data class Error(val message: String) : SyncState()
}

data class PendingAccountSetup(
    val providerName: String = "Outlook",
    val displayName: String = "",
    val email: String = "",
    val imapHost: String = "outlook.office365.com",
    val imapPort: Int = 993,
    val smtpHost: String = "smtp.office365.com",
    val smtpPort: Int = 587,
    val signature: String = "--\nGesendet mit Mailis",
    val signatureEnabled: Boolean = true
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

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val _oauthState = MutableStateFlow<OAuthUiState>(OAuthUiState.Idle)
    val oauthState: StateFlow<OAuthUiState> = _oauthState.asStateFlow()

    private var pendingSetup: PendingAccountSetup? = null

    val accounts: StateFlow<List<AccountEntity>> = repository.accounts
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _accountsLoaded = MutableStateFlow(false)
    val accountsLoaded: StateFlow<Boolean> = _accountsLoaded.asStateFlow()

    val templates: StateFlow<List<TemplateEntity>> = repository.templates
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val settings: StateFlow<MailisSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, MailisSettings())

    init {
        viewModelScope.launch {
            repository.seedDefaultTemplatesIfEmpty()
            repository.accounts.first()
            _accountsLoaded.value = true
        }
    }

    fun toggleDarkMode(enabled: Boolean) {
        viewModelScope.launch { prefs.setDarkMode(enabled) }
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

    suspend fun setTranslatorEndpoint(url: String): Result<Unit> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            prefs.setTranslatorEndpoint("")
            return Result.success(Unit)
        }
        val validated = UrlValidator.validateHttpsUrl(trimmed)
        return validated.map { validUrl ->
            prefs.setTranslatorEndpoint(validUrl.toString())
        }
    }

    fun getMessagesForFolder(accountId: Long, folder: String, unified: Boolean): Flow<List<MessageEntity>> {
        return repository.getMessagesForFolder(accountId, folder, unified)
    }

    fun getFolderCounts(accountId: Long, unified: Boolean): Flow<Map<String, Int>> {
        return repository.getFolderCounts(accountId, unified)
    }

    suspend fun getMessageById(id: Long): MessageEntity? = repository.getMessageById(id)

    suspend fun updateAccount(account: AccountEntity) = repository.updateAccount(account)

    suspend fun setSignatureEnabled(account: AccountEntity, enabled: Boolean) {
        repository.updateAccount(account.copy(signatureEnabled = enabled))
    }

    fun clearSyncState() {
        _syncState.value = SyncState.Idle
    }

    fun clearOAuthState() {
        _oauthState.value = OAuthUiState.Idle
    }

    fun startMicrosoftOAuth(
        context: Context,
        loginHint: String? = null,
        targetAccountId: Long? = null,
        setup: PendingAccountSetup? = null
    ) {
        pendingSetup = setup
        _oauthState.value = OAuthUiState.WaitingForBrowser
        val launched = MicrosoftOAuthManager.launchSignIn(
            context = context,
            loginHint = loginHint,
            targetAccountId = targetAccountId
        )
        launched.onFailure { err ->
            _oauthState.value = OAuthUiState.Error(
                err.localizedMessage ?: "Browser für die Microsoft-Anmeldung konnte nicht geöffnet werden."
            )
        }
    }

    fun handleOAuthRedirect(uri: Uri) {
        if (!MicrosoftOAuthManager.isOAuthRedirect(uri)) return
        _oauthState.value = OAuthUiState.Exchanging
        viewModelScope.launch {
            val result = MicrosoftOAuthManager.handleRedirectUri(uri)
            result.onFailure { err ->
                _oauthState.value = OAuthUiState.Error(
                    err.localizedMessage ?: "Microsoft-Anmeldung fehlgeschlagen."
                )
                return@launch
            }

            val (targetAccountId, tokens) = result.getOrThrow()
            val currentAccounts = repository.accounts.first()

            if (targetAccountId != null) {
                val existing = currentAccounts.find { it.id == targetAccountId }
                if (existing == null) {
                    _oauthState.value = OAuthUiState.Error("Konto wurde nicht gefunden.")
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
                        imapCheck.exceptionOrNull()?.localizedMessage ?: "IMAP-XOAUTH2-Anmeldung abgelehnt."
                    )
                    return@launch
                }
                val saved = credentialStore.saveOAuthTokens(existing.id, tokens)
                if (!saved) {
                    _oauthState.value = OAuthUiState.Error("Token konnte nicht sicher im Android Keystore gespeichert werden.")
                    return@launch
                }
                val updated = existing.copy(
                    authType = AccountEntity.AUTH_OAUTH2_MICROSOFT,
                    isAuthenticated = true
                )
                repository.updateAccount(updated)
                _oauthState.value = OAuthUiState.Completed(existing.id, isNewAccount = false)
                syncScope(updated, "INBOX", unified = false)
            } else {
                val setup = pendingSetup ?: PendingAccountSetup()
                pendingSetup = null
                val resolvedEmail = setup.email.trim().ifBlank { tokens.idTokenEmail.orEmpty().trim() }
                if (resolvedEmail.isBlank()) {
                    _oauthState.value = OAuthUiState.Error("Keine E-Mail-Adresse von Microsoft erhalten. Bitte E-Mail eingeben.")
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
                        imapCheck.exceptionOrNull()?.localizedMessage ?: "IMAP-XOAUTH2-Anmeldung abgelehnt."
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
                        signature = setup.signature,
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
                        serverName = setup.imapHost,
                        imapHost = setup.imapHost,
                        imapPort = setup.imapPort,
                        smtpHost = setup.smtpHost,
                        smtpPort = setup.smtpPort,
                        signature = setup.signature,
                        signatureEnabled = setup.signatureEnabled,
                        isAuthenticated = true,
                        isDefault = currentAccounts.isEmpty(),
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
                    _oauthState.value = OAuthUiState.Error("Token konnte nicht sicher im Android Keystore gespeichert werden.")
                    return@launch
                }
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

        val loginCheck = RealImapClient.verifyLogin(
            rawHost = trimmedImap,
            port = imapPort,
            email = trimmedEmail,
            password = password
        )
        if (loginCheck.isFailure) {
            return Result.failure(
                loginCheck.exceptionOrNull()
                    ?: IllegalStateException("Anmeldung beim Server fehlgeschlagen.")
            )
        }

        val currentAccounts = repository.accounts.first()
        val resolvedName = displayName.trim().ifBlank { deriveDisplayName(trimmedEmail) }
        val existingAccount = currentAccounts.find { it.email.equals(trimmedEmail, ignoreCase = true) }

        val targetId = if (existingAccount != null) {
            val updated = existingAccount.copy(
                providerName = providerName,
                displayName = resolvedName,
                serverName = trimmedImap,
                imapHost = trimmedImap,
                imapPort = imapPort,
                smtpHost = trimmedSmtp,
                smtpPort = smtpPort,
                signature = signature,
                signatureEnabled = signatureEnabled,
                authType = AccountEntity.AUTH_PASSWORD,
                isAuthenticated = true
            )
            repository.updateAccount(updated)
            existingAccount.id
        } else {
            val account = AccountEntity(
                providerName = providerName,
                displayName = resolvedName,
                email = trimmedEmail,
                serverName = trimmedImap,
                imapHost = trimmedImap,
                imapPort = imapPort,
                smtpHost = trimmedSmtp,
                smtpPort = smtpPort,
                signature = signature,
                signatureEnabled = signatureEnabled,
                isAuthenticated = true,
                isDefault = currentAccounts.isEmpty(),
                authType = AccountEntity.AUTH_PASSWORD
            )
            repository.insertAccount(account)
        }

        val saved = credentialStore.savePassword(targetId, password)
        if (!saved) {
            val stored = repository.accounts.first().find { it.id == targetId }
            if (stored != null) {
                repository.updateAccount(stored.copy(isAuthenticated = false))
            }
            return Result.failure(
                IllegalStateException("Passwort konnte nicht sicher im Android Keystore gespeichert werden.")
            )
        }

        val finalAccount = repository.accounts.first().find { it.id == targetId }
        if (finalAccount != null) {
            viewModelScope.launch {
                syncScope(finalAccount, "INBOX", unified = false, passwordOverride = password)
            }
        }
        return Result.success(targetId)
    }

    fun syncScope(
        activeAccount: AccountEntity,
        folder: String = "INBOX",
        unified: Boolean = false,
        passwordOverride: String? = null
    ) {
        if (_syncState.value is SyncState.Syncing) return
        viewModelScope.launch {
            _syncState.value = SyncState.Syncing
            val allAccounts = repository.accounts.first()
            val targets = if (unified && passwordOverride == null && allAccounts.size > 1) {
                listOf(activeAccount) + allAccounts.filter { it.id != activeAccount.id && it.isAuthenticated }
            } else {
                listOf(activeAccount)
            }

            var totalNew = 0
            var totalFetched = 0
            var anySucceeded = false
            var firstNeedsPassword: SyncState.NeedsPassword? = null
            var firstError: SyncState.Error? = null

            for ((index, target) in targets.withIndex()) {
                val override = if (index == 0) passwordOverride else null
                when (val outcome = syncSingleAccount(target, folder, override)) {
                    is SingleSyncOutcome.Success -> {
                        anySucceeded = true
                        totalNew += outcome.newMessages
                        totalFetched += outcome.totalFetched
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

            _syncState.value = when {
                firstNeedsPassword != null && !anySucceeded -> firstNeedsPassword
                firstNeedsPassword != null && targets.first().id == firstNeedsPassword.accountId -> firstNeedsPassword
                anySucceeded -> SyncState.Success(newMessages = totalNew, totalFetched = totalFetched)
                firstError != null -> firstError
                else -> SyncState.Idle
            }
        }
    }

    private sealed class SingleSyncOutcome {
        data class Success(val newMessages: Int, val totalFetched: Int) : SingleSyncOutcome()
        data class NeedsPassword(val message: String) : SingleSyncOutcome()
        data class Error(val message: String) : SingleSyncOutcome()
    }

    private suspend fun syncSingleAccount(
        account: AccountEntity,
        folder: String,
        passwordOverride: String?
    ): SingleSyncOutcome {
        val auth: ImapAuth = if (passwordOverride != null) {
            ImapAuth.Password(passwordOverride)
        } else {
            resolveAuthForAccount(account).getOrElse { err ->
                val msg = err.localizedMessage ?: "Anmeldung erforderlich."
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
            logicalFolder = folder
        )

        return result.fold(
            onSuccess = { fetchedList ->
                if (passwordOverride != null) {
                    credentialStore.savePassword(account.id, passwordOverride)
                }
                if (!account.isAuthenticated) {
                    repository.updateAccount(account.copy(isAuthenticated = true))
                }

                var newCount = 0
                fetchedList.forEach { item ->
                    val existing = repository.findByServerUid(account.id, item.folder, item.serverUid)
                        ?: repository.findLocalMovedMatch(
                            accountId = account.id,
                            folder = item.folder,
                            senderEmail = item.senderEmail,
                            subject = item.subject,
                            timestamp = item.timestamp
                        )
                    if (existing == null) {
                        repository.insertMessage(
                            MessageEntity(
                                accountId = account.id,
                                folder = item.folder,
                                senderName = item.senderName,
                                senderEmail = item.senderEmail,
                                recipient = item.recipient,
                                subject = item.subject,
                                body = item.body,
                                timestamp = item.timestamp,
                                isRead = item.isRead,
                                isStarred = item.isStarred,
                                hasAttachments = item.hasAttachments,
                                serverUid = item.serverUid,
                                bodyHtml = item.bodyHtml
                            )
                        )
                        newCount++
                    } else if (existing.serverUid != item.serverUid ||
                        existing.isRead != item.isRead ||
                        existing.isStarred != item.isStarred ||
                        (existing.bodyHtml.isNullOrBlank() && !item.bodyHtml.isNullOrBlank()) ||
                        existing.body != item.body
                    ) {
                        repository.updateMessage(
                            existing.copy(
                                serverUid = item.serverUid,
                                isRead = item.isRead,
                                isStarred = item.isStarred,
                                body = item.body,
                                bodyHtml = item.bodyHtml ?: existing.bodyHtml
                            )
                        )
                    }
                }
                SingleSyncOutcome.Success(newMessages = newCount, totalFetched = fetchedList.size)
            },
            onFailure = { err ->
                val msg = err.localizedMessage ?: "Abruf vom Server fehlgeschlagen."
                if (msg.contains("Anmeldung fehlgeschlagen", ignoreCase = true) ||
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

    suspend fun ensureFullMessage(message: MessageEntity): MessageEntity {
        val uid = message.serverUid ?: return message
        if (!message.bodyHtml.isNullOrBlank()) return message
        if (message.folder == "DRAFTS" || message.folder == "SENT") return message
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
            bodyHtml = fetched.bodyHtml ?: message.bodyHtml
        )
        if (updated != message) {
            repository.updateMessage(updated)
        }
        return updated
    }

    private suspend fun resolveAuthForAccount(account: AccountEntity): Result<ImapAuth> {
        return if (account.isMicrosoftOAuth()) {
            var tokens = credentialStore.getOAuthTokens(account.id)
            if (tokens == null) {
                if (account.isAuthenticated) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                }
                return Result.failure(
                    IllegalStateException("Bitte zuerst mit Microsoft (OAuth2) anmelden.")
                )
            }
            val now = System.currentTimeMillis()
            if (tokens.accessToken.isBlank() || tokens.expiresAtMs <= now + 60_000L) {
                val refreshed = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken)
                if (refreshed.isFailure) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                    return Result.failure(
                        IllegalStateException("Microsoft-Sitzung abgelaufen. Bitte erneut anmelden.")
                    )
                }
                tokens = refreshed.getOrThrow()
                if (!credentialStore.saveOAuthTokens(account.id, tokens)) {
                    return Result.failure(
                        IllegalStateException("Aktualisiertes OAuth2-Token konnte nicht im Android Keystore gespeichert werden.")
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
                    IllegalStateException("Nicht angemeldet. Bitte Passwort für ${account.email} eingeben.")
                )
            } else {
                Result.success(ImapAuth.Password(password))
            }
        }
    }

    suspend fun sendMessage(
        account: AccountEntity,
        recipient: String,
        subject: String,
        body: String,
        attachments: List<AttachmentItem> = emptyList(),
        requestReadReceipt: Boolean = false,
        asDraft: Boolean = false,
        draftId: Long = -1L
    ): Result<Unit> {
        val cleanRecipient = recipient.trim()
        val resolvedSubject = subject.trim().ifBlank { "(Kein Betreff)" }
        val finalBody = if (!asDraft && account.signatureEnabled && account.signature.isNotBlank()) {
            "$body\n\n${account.signature}"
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
                        ?: IllegalStateException("Konto ist nicht angemeldet.")
                )
            }
            val smtpResult = RealSmtpClient.sendEmail(
                rawHost = account.smtpHost,
                port = account.smtpPort,
                fromEmail = account.email,
                fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
                toEmail = cleanRecipient,
                subject = resolvedSubject,
                body = finalBody,
                auth = authResult.getOrThrow(),
                requestReadReceipt = requestReadReceipt,
                htmlBody = htmlBody,
                attachments = smtpAttachments
            )
            if (smtpResult.isFailure) {
                return Result.failure(
                    smtpResult.exceptionOrNull()
                        ?: IllegalStateException("SMTP-Versand fehlgeschlagen.")
                )
            }
            if (draftId > 0L) {
                repository.deleteMessage(draftId)
            }
        }

        val msg = MessageEntity(
            id = if (asDraft && draftId > 0L) draftId else 0L,
            accountId = account.id,
            folder = if (asDraft) "DRAFTS" else "SENT",
            senderName = "Ich",
            senderEmail = account.email,
            recipient = cleanRecipient,
            subject = resolvedSubject,
            body = finalBody,
            timestamp = System.currentTimeMillis(),
            isRead = true,
            hasAttachments = attachments.isNotEmpty(),
            attachmentName = AttachmentItem.encodeList(attachments),
            requestReadReceipt = requestReadReceipt,
            bodyHtml = htmlBody
        )
        if (asDraft && draftId > 0L) {
            repository.updateMessage(msg)
        } else {
            repository.insertMessage(msg)
        }
        return Result.success(Unit)
    }

    private suspend fun readSmtpAttachments(items: List<AttachmentItem>): Result<List<SmtpAttachment>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = getApplication<Application>().contentResolver
                var totalBytes = 0L
                val maxTotalBytes = 15L * 1024L * 1024L
                items.map { item ->
                    val uri = runCatching { Uri.parse(item.uriString) }.getOrNull()
                        ?: throw IllegalStateException("Anhang \"${item.name}\" hat keinen gültigen Dateipfad.")
                    val bytes = resolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes()
                    } ?: throw IllegalStateException("Anhang \"${item.name}\" konnte nicht gelesen werden.")
                    totalBytes += bytes.size
                    if (totalBytes > maxTotalBytes) {
                        throw IllegalStateException("Anhänge überschreiten das Gesamtlimit von 15 MB.")
                    }
                    SmtpAttachment(
                        filename = item.name,
                        mimeType = item.mimeType,
                        bytes = bytes
                    )
                }
            }
        }

    suspend fun performSwipeAction(message: MessageEntity, action: SwipeAction) {
        when (action) {
            SwipeAction.ARCHIVE -> {
                if (message.folder != "ARCHIVE") {
                    moveOrDeleteWithImapSync(message, targetFolder = "ARCHIVE")
                }
            }
            SwipeAction.DELETE -> {
                val target = if (message.folder == "TRASH") null else "TRASH"
                moveOrDeleteWithImapSync(message, targetFolder = target)
            }
            SwipeAction.TOGGLE_READ -> setReadStatusWithImapSync(message, !message.isRead)
            SwipeAction.STAR -> toggleStar(message)
            SwipeAction.NONE -> Unit
        }
    }

    suspend fun trashOrDeleteMessage(message: MessageEntity) {
        val target = if (message.folder == "TRASH") null else "TRASH"
        moveOrDeleteWithImapSync(message, targetFolder = target)
    }

    private suspend fun moveOrDeleteWithImapSync(message: MessageEntity, targetFolder: String?) {
        val sourceFolder = message.folder
        val uid = message.serverUid
        if (targetFolder == null) {
            repository.deleteMessage(message.id)
        } else {
            repository.updateMessage(message.copy(folder = targetFolder, serverUid = null))
        }

        if (uid != null && sourceFolder != "DRAFTS") {
            val account = repository.accounts.first().find { it.id == message.accountId }
            if (account != null && account.isAuthenticated) {
                val auth = resolveAuthForAccount(account).getOrNull()
                if (auth != null) {
                    val remoteResult = RealImapClient.moveOrDeleteMessage(
                        rawHost = account.imapHost,
                        port = account.imapPort,
                        email = account.email,
                        auth = auth,
                        sourceLogicalFolder = sourceFolder,
                        uid = uid,
                        targetLogicalFolder = targetFolder
                    )
                    if (remoteResult.isFailure) {
                        if (targetFolder == null) {
                            repository.insertMessage(message)
                        } else {
                            repository.updateMessage(message)
                        }
                        _syncState.value = SyncState.Error(
                            remoteResult.exceptionOrNull()?.localizedMessage
                                ?: "Änderung konnte nicht mit dem IMAP-Server synchronisiert werden."
                        )
                    }
                }
            }
        }
    }

    private suspend fun setReadStatusWithImapSync(message: MessageEntity, isRead: Boolean) {
        repository.setReadStatus(message.id, isRead)
        val uid = message.serverUid
        if (uid != null && message.folder != "DRAFTS") {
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
        repository.updateMessage(message.copy(isStarred = newStarred))
        val uid = message.serverUid
        if (uid != null && message.folder != "DRAFTS") {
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
                    flag = "\\Flagged",
                    add = newStarred
                )
                if (remoteResult.isFailure) {
                    repository.updateMessage(message)
                }
            }
        }
    }

    suspend fun markAsRead(message: MessageEntity) {
        if (!message.isRead) {
            setReadStatusWithImapSync(message, true)
        }
    }

    suspend fun confirmReadReceipt(message: MessageEntity, account: AccountEntity?): Result<Unit> {
        if (account == null) {
            return Result.failure(IllegalStateException("Kein passendes Konto zum Senden gefunden."))
        }
        val auth = resolveAuthForAccount(account).getOrElse { return Result.failure(it) }
        val receiptSubject = "Lesebestätigung: ${message.subject}"
        val receiptBody = "Die Nachricht \"${message.subject}\" wurde von ${account.email} geöffnet."

        val sendResult = RealSmtpClient.sendEmail(
            rawHost = account.smtpHost,
            port = account.smtpPort,
            fromEmail = account.email,
            fromName = account.displayName.ifBlank { deriveDisplayName(account.email) },
            toEmail = message.senderEmail,
            subject = receiptSubject,
            body = receiptBody,
            auth = auth
        )
        if (sendResult.isFailure) {
            return Result.failure(
                sendResult.exceptionOrNull()
                    ?: IllegalStateException("Lesebestätigung konnte nicht per SMTP gesendet werden.")
            )
        }

        repository.confirmReadReceipt(message.id)
        repository.insertMessage(
            MessageEntity(
                accountId = account.id,
                folder = "SENT",
                senderName = "Ich",
                senderEmail = account.email,
                recipient = message.senderEmail,
                subject = receiptSubject,
                body = receiptBody,
                isRead = true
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

    suspend fun deleteAccount(id: Long) {
        credentialStore.deletePassword(id)
        repository.deleteAccount(id)
        _syncState.value = SyncState.Idle
    }

    private fun deriveDisplayName(email: String): String =
        email.substringBefore("@")
            .split(".", "_", "-")
            .filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
            .ifBlank { email }
}
