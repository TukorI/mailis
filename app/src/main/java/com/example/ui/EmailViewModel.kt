package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AccountEntity
import com.example.data.AppPreferences
import com.example.data.AttachmentItem
import com.example.data.EmailRepository
import com.example.data.MailisSettings
import com.example.data.MessageEntity
import com.example.data.PgpKeyEntity
import com.example.data.SwipeAction
import com.example.data.TemplateEntity
import com.example.util.CredentialStore
import com.example.util.ImapAuth
import com.example.util.ImapConnectionState
import com.example.util.ImapIdleManager
import com.example.util.KeyLookupResult
import com.example.util.MicrosoftOAuthManager
import com.example.util.PgpBackupCrypto
import com.example.util.PgpKeyServerClient
import com.example.util.PgpUtils
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    private val imapIdleManager = ImapIdleManager(viewModelScope)

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val _oauthState = MutableStateFlow<OAuthUiState>(OAuthUiState.Idle)
    val oauthState: StateFlow<OAuthUiState> = _oauthState.asStateFlow()

    private var pendingSetup: PendingAccountSetup? = null

    val accounts: StateFlow<List<AccountEntity>> = repository.accounts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _accountsLoaded = MutableStateFlow(false)
    val accountsLoaded: StateFlow<Boolean> = _accountsLoaded.asStateFlow()

    val pgpKeys: StateFlow<List<PgpKeyEntity>> = repository.pgpKeys
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val templates: StateFlow<List<TemplateEntity>> = repository.templates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<MailisSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MailisSettings())

    val imapState: StateFlow<ImapConnectionState> = imapIdleManager.state

    init {
        viewModelScope.launch {
            repository.seedDefaultTemplatesIfEmpty()
            // Mark accounts as loaded once the first emission arrives
            repository.accounts.first()
            _accountsLoaded.value = true
        }
        viewModelScope.launch {
            combine(settings, accounts) { s, accs ->
                val acc = accs.firstOrNull()
                Triple(s.isImapIdleEnabled, acc, acc?.isAuthenticated == true)
            }
                .distinctUntilChanged()
                .collect { (idleEnabled, defaultAccount, isAuthed) ->
                    if (idleEnabled && defaultAccount != null) {
                        imapIdleManager.start(
                            rawHost = defaultAccount.imapHost,
                            port = defaultAccount.imapPort,
                            isAuthenticated = isAuthed
                        )
                    } else if (!idleEnabled) {
                        imapIdleManager.stop()
                    }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        imapIdleManager.stop()
    }

    fun toggleDarkMode(enabled: Boolean) {
        viewModelScope.launch { prefs.setDarkMode(enabled) }
    }

    fun toggleUnifiedInbox(enabled: Boolean) {
        viewModelScope.launch { prefs.setUnifiedInbox(enabled) }
    }

    fun toggleDbEncryption(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setDbEncryption(enabled)
            repository.reencryptAll(enabled)
        }
    }

    fun toggleImapIdle(enabled: Boolean, account: AccountEntity?) {
        viewModelScope.launch {
            prefs.setImapIdle(enabled)
            if (enabled && account != null) {
                imapIdleManager.start(
                    rawHost = account.imapHost,
                    port = account.imapPort,
                    isAuthenticated = account.isAuthenticated
                )
            } else {
                imapIdleManager.stop()
            }
        }
    }

    fun reconnectImapIdle(account: AccountEntity) {
        imapIdleManager.start(
            rawHost = account.imapHost,
            port = account.imapPort,
            isAuthenticated = account.isAuthenticated
        )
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

    fun handleOAuthRedirect(uri: android.net.Uri) {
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
            if (targetAccountId != null) {
                val existing = accounts.value.find { it.id == targetAccountId }
                    ?: repository.accounts.first().find { it.id == targetAccountId }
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
                syncFolder(updated, "INBOX")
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
                    .ifBlank {
                        resolvedEmail.substringBefore("@")
                            .split(".", "_", "-")
                            .filter { it.isNotBlank() }
                            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                            .ifBlank { resolvedEmail }
                    }
                val existingAccount = accounts.value.find { it.email.equals(resolvedEmail, ignoreCase = true) }
                val accountId = if (existingAccount != null) {
                    val updated = existingAccount.copy(
                        displayName = resolvedName,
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
                        isDefault = accounts.value.isEmpty(),
                        authType = AccountEntity.AUTH_OAUTH2_MICROSOFT
                    )
                    repository.insertAccount(account)
                }
                val saved = credentialStore.saveOAuthTokens(accountId, tokens)
                if (!saved) {
                    repository.updateAccount(
                        (accounts.value.find { it.id == accountId } ?: repository.accounts.first().first { it.id == accountId })
                            .copy(isAuthenticated = false)
                    )
                    _oauthState.value = OAuthUiState.Error("Token konnte nicht sicher im Android Keystore gespeichert werden.")
                    return@launch
                }
                val finalAccount = repository.accounts.first().find { it.id == accountId }
                _oauthState.value = OAuthUiState.Completed(accountId, isNewAccount = true)
                if (finalAccount != null) {
                    syncFolder(finalAccount, "INBOX")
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
        signatureEnabled: Boolean,
        skipAuth: Boolean = false
    ): Result<Long> {
        val trimmedEmail = email.trim()
        val trimmedImap = imapHost.trim()
        val trimmedSmtp = smtpHost.trim()

        if (!skipAuth) {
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
        }

        val resolvedName = displayName.trim().ifBlank {
            trimmedEmail.substringBefore("@")
                .split(".", "_", "-")
                .filter { it.isNotBlank() }
                .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                .ifBlank { trimmedEmail }
        }
        val isFirst = accounts.value.isEmpty()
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
            isAuthenticated = !skipAuth,
            isDefault = isFirst
        )
        val newId = repository.insertAccount(account)
        if (!skipAuth && password.isNotEmpty()) {
            val saved = credentialStore.savePassword(newId, password)
            if (saved) {
                viewModelScope.launch {
                    syncFolder(account.copy(id = newId), "INBOX", passwordOverride = password)
                }
            } else {
                repository.updateAccount(account.copy(id = newId, isAuthenticated = false))
            }
        }
        return Result.success(newId)
    }

    fun syncFolder(account: AccountEntity, folder: String = "INBOX", passwordOverride: String? = null) {
        if (_syncState.value is SyncState.Syncing) return
        viewModelScope.launch {
            val auth: ImapAuth = if (passwordOverride != null) {
                ImapAuth.Password(passwordOverride)
            } else if (account.isMicrosoftOAuth()) {
                var tokens = credentialStore.getOAuthTokens(account.id)
                if (tokens == null) {
                    if (account.isAuthenticated) {
                        repository.updateAccount(account.copy(isAuthenticated = false))
                    }
                    _syncState.value = SyncState.NeedsPassword(
                        accountId = account.id,
                        message = "Bitte mit Microsoft (OAuth2) anmelden, um E-Mails abzurufen."
                    )
                    return@launch
                }
                val now = System.currentTimeMillis()
                if (tokens.accessToken.isBlank() || tokens.expiresAtMs <= now + 60_000L) {
                    _syncState.value = SyncState.Syncing
                    val refreshed = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken)
                    if (refreshed.isFailure) {
                        repository.updateAccount(account.copy(isAuthenticated = false))
                        _syncState.value = SyncState.NeedsPassword(
                            accountId = account.id,
                            message = "Microsoft-Sitzung abgelaufen. Bitte erneut anmelden."
                        )
                        return@launch
                    }
                    tokens = refreshed.getOrThrow()
                    if (!credentialStore.saveOAuthTokens(account.id, tokens)) {
                        _syncState.value = SyncState.Error("Aktualisiertes Token konnte nicht sicher gespeichert werden.")
                        return@launch
                    }
                }
                ImapAuth.OAuth2(tokens.accessToken)
            } else {
                val password = credentialStore.getPassword(account.id)
                if (password.isNullOrBlank()) {
                    if (account.isAuthenticated) {
                        repository.updateAccount(account.copy(isAuthenticated = false))
                    }
                    _syncState.value = SyncState.NeedsPassword(
                        accountId = account.id,
                        message = "Nicht angemeldet. Bitte Passwort eingeben, um E-Mails abzurufen."
                    )
                    return@launch
                }
                ImapAuth.Password(password)
            }

            _syncState.value = SyncState.Syncing
            val result = RealImapClient.fetchFolder(
                rawHost = account.imapHost,
                port = account.imapPort,
                email = account.email,
                auth = auth,
                logicalFolder = folder
            )

            result.onSuccess { fetchedList ->
                if (passwordOverride != null) {
                    credentialStore.savePassword(account.id, passwordOverride)
                }
                if (!account.isAuthenticated) {
                    repository.updateAccount(account.copy(isAuthenticated = true))
                }

                val encryptLocally = settings.value.isDbEncryptionEnabled
                var newCount = 0
                fetchedList.forEach { item ->
                    val existing = repository.findByServerUid(account.id, item.folder, item.serverUid)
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
                            ),
                            encryptLocally = encryptLocally
                        )
                        newCount++
                    } else if (existing.isRead != item.isRead ||
                        existing.isStarred != item.isStarred ||
                        (existing.bodyHtml.isNullOrBlank() && !item.bodyHtml.isNullOrBlank()) ||
                        existing.body != item.body
                    ) {
                        repository.updateMessage(
                            existing.copy(
                                isRead = item.isRead,
                                isStarred = item.isStarred,
                                body = item.body,
                                bodyHtml = item.bodyHtml ?: existing.bodyHtml
                            ),
                            encryptLocally = encryptLocally
                        )
                    }
                }
                _syncState.value = SyncState.Success(newMessages = newCount, totalFetched = fetchedList.size)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Abruf vom Server fehlgeschlagen."
                if (msg.contains("Anmeldung fehlgeschlagen", ignoreCase = true) ||
                    msg.contains("OAuth2", ignoreCase = true)
                ) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                    _syncState.value = SyncState.NeedsPassword(account.id, msg)
                } else {
                    _syncState.value = SyncState.Error(msg)
                }
            }
        }
    }

    suspend fun ensureFullMessage(message: MessageEntity): MessageEntity {
        val uid = message.serverUid ?: return message
        if (!message.bodyHtml.isNullOrBlank() || message.isEncrypted) return message
        if (message.folder == "DRAFTS" || message.folder == "SENT") return message
        val account = accounts.value.find { it.id == message.accountId }
            ?: repository.accounts.first().find { it.id == message.accountId }
            ?: return message

        val auth: ImapAuth = if (account.isMicrosoftOAuth()) {
            var tokens = credentialStore.getOAuthTokens(account.id) ?: return message
            if (tokens.accessToken.isBlank() || tokens.expiresAtMs <= System.currentTimeMillis() + 60_000L) {
                tokens = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken).getOrNull() ?: return message
                if (!credentialStore.saveOAuthTokens(account.id, tokens)) return message
            }
            ImapAuth.OAuth2(tokens.accessToken)
        } else {
            val pw = credentialStore.getPassword(account.id) ?: return message
            ImapAuth.Password(pw)
        }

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
            repository.updateMessage(updated, encryptLocally = settings.value.isDbEncryptionEnabled)
        }
        return updated
    }

    private suspend fun resolveAuthForAccount(account: AccountEntity): Result<ImapAuth> {
        return if (account.isMicrosoftOAuth()) {
            var tokens = credentialStore.getOAuthTokens(account.id)
                ?: return Result.failure(
                    IllegalStateException("Bitte zuerst mit Microsoft (OAuth2) anmelden, um E-Mails zu senden.")
                )
            val now = System.currentTimeMillis()
            if (tokens.accessToken.isBlank() || tokens.expiresAtMs <= now + 60_000L) {
                val refreshed = MicrosoftOAuthManager.refreshAccessToken(tokens.refreshToken)
                if (refreshed.isFailure) {
                    repository.updateAccount(account.copy(isAuthenticated = false))
                    return Result.failure(
                        IllegalStateException("Microsoft-Sitzung abgelaufen. Bitte im Posteingang erneut anmelden.")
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
                Result.failure(
                    IllegalStateException("Konto ist nicht angemeldet. Bitte zuerst Passwort eingeben oder als Entwurf speichern.")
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
        encryptPgp: Boolean,
        signPgp: Boolean,
        attachments: List<AttachmentItem> = emptyList(),
        requestReadReceipt: Boolean = false,
        expiresAt: Long? = null,
        isLocalProtected: Boolean = false,
        asDraft: Boolean = false
    ): Result<Unit> {
        val encryptLocally = settings.value.isDbEncryptionEnabled
        val finalBody = if (!asDraft && account.signatureEnabled && account.signature.isNotBlank()) {
            "$body\n\n${account.signature}"
        } else {
            body
        }
        val processedBody = when {
            asDraft -> finalBody
            encryptPgp -> PgpUtils.encryptMessage(finalBody, recipient.trim())
            signPgp -> PgpUtils.signMessage(finalBody, account.email)
            else -> finalBody
        }
        val resolvedSubject = subject.ifBlank { "(Kein Betreff)" }

        if (!asDraft) {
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
                fromName = account.displayName.ifBlank { account.email.substringBefore("@") },
                toEmail = recipient.trim(),
                subject = resolvedSubject,
                body = processedBody,
                auth = authResult.getOrThrow(),
                requestReadReceipt = requestReadReceipt
            )
            if (smtpResult.isFailure) {
                return Result.failure(
                    smtpResult.exceptionOrNull()
                        ?: IllegalStateException("SMTP-Versand fehlgeschlagen.")
                )
            }
        }

        val msg = MessageEntity(
            accountId = account.id,
            folder = if (asDraft) "DRAFTS" else "SENT",
            senderName = "Ich",
            senderEmail = account.email,
            recipient = recipient.trim(),
            subject = resolvedSubject,
            body = processedBody,
            timestamp = System.currentTimeMillis(),
            isRead = true,
            isEncrypted = !asDraft && encryptPgp,
            isSigned = !asDraft && signPgp,
            pgpStatus = when {
                asDraft -> "NONE"
                encryptPgp -> "ENCRYPTED"
                signPgp -> "VALID"
                else -> "NONE"
            },
            hasAttachments = attachments.isNotEmpty(),
            attachmentName = AttachmentItem.encodeList(attachments),
            requestReadReceipt = requestReadReceipt,
            expiresAt = expiresAt,
            isLocalProtected = isLocalProtected
        )
        repository.insertMessage(msg, encryptLocally = encryptLocally)
        return Result.success(Unit)
    }

    suspend fun performSwipeAction(message: MessageEntity, action: SwipeAction) {
        when (action) {
            SwipeAction.ARCHIVE -> repository.moveToFolder(message.id, "ARCHIVE")
            SwipeAction.DELETE -> {
                if (message.folder == "TRASH") {
                    repository.deleteMessage(message.id)
                } else {
                    repository.moveToFolder(message.id, "TRASH")
                }
            }
            SwipeAction.TOGGLE_READ -> repository.setReadStatus(message.id, !message.isRead)
            SwipeAction.STAR -> repository.updateMessage(
                message.copy(isStarred = !message.isStarred),
                encryptLocally = settings.value.isDbEncryptionEnabled
            )
            SwipeAction.NONE -> Unit
        }
    }

    suspend fun confirmReadReceipt(message: MessageEntity, account: AccountEntity?) {
        repository.confirmReadReceipt(message.id)
        if (account != null) {
            val receiptSubject = "Lesebestätigung: ${message.subject}"
            val receiptBody = "Die Nachricht \"${message.subject}\" wurde von ${account.email} geöffnet."
            resolveAuthForAccount(account).onSuccess { auth ->
                RealSmtpClient.sendEmail(
                    rawHost = account.smtpHost,
                    port = account.smtpPort,
                    fromEmail = account.email,
                    fromName = account.displayName.ifBlank { account.email.substringBefore("@") },
                    toEmail = message.senderEmail,
                    subject = receiptSubject,
                    body = receiptBody,
                    auth = auth
                )
            }
            repository.insertMessage(
                MessageEntity(
                    accountId = account.id,
                    folder = "SENT",
                    senderName = "Ich",
                    senderEmail = account.email,
                    recipient = message.senderEmail,
                    subject = receiptSubject,
                    body = receiptBody,
                    isRead = true,
                    pgpStatus = "NONE"
                ),
                encryptLocally = settings.value.isDbEncryptionEnabled
            )
        }
    }

    suspend fun moveMessageToFolder(id: Long, folder: String) = repository.moveToFolder(id, folder)

    suspend fun generateNewPgpKey(name: String, email: String) {
        val kp = PgpUtils.generateKeyPair(name.trim(), email.trim())
        repository.insertKey(
            PgpKeyEntity(
                email = email.trim(),
                keyName = name.trim(),
                publicKey = kp.publicKey,
                privateKey = kp.privateKey,
                isPrivate = true,
                fingerprint = kp.fingerprint,
                source = "LOCAL"
            ),
            encryptLocally = settings.value.isDbEncryptionEnabled
        )
    }

    suspend fun importPgpKey(
        name: String,
        email: String,
        publicKey: String,
        source: String = "IMPORTED",
        fingerprint: String? = null
    ) {
        repository.insertKey(
            PgpKeyEntity(
                email = email.trim(),
                keyName = name.trim(),
                publicKey = publicKey.trim(),
                privateKey = null,
                isPrivate = false,
                fingerprint = fingerprint ?: PgpUtils.computeFingerprint(publicKey),
                source = source
            ),
            encryptLocally = settings.value.isDbEncryptionEnabled
        )
    }

    suspend fun lookupKeyOnServer(email: String): Result<KeyLookupResult> =
        PgpKeyServerClient.lookupByEmail(email)

    suspend fun exportEncryptedBackup(passphrase: String): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val allKeys = repository.getAllKeysOnce()
            PgpBackupCrypto.exportKeyring(allKeys, passphrase)
        }
    }

    suspend fun importEncryptedBackup(armoredText: String, passphrase: String): Result<Int> {
        val decoded = withContext(Dispatchers.Default) {
            PgpBackupCrypto.importKeyring(armoredText, passphrase)
        }
        return decoded.map { importedKeys ->
            val encrypt = settings.value.isDbEncryptionEnabled
            val existingFingerprints = repository.getAllKeysOnce()
                .mapNotNull { it.fingerprint?.trim()?.uppercase() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            var insertedCount = 0
            importedKeys.forEach { key ->
                val fp = key.fingerprint?.trim()?.uppercase().orEmpty()
                if (fp.isEmpty() || existingFingerprints.add(fp)) {
                    repository.insertKey(key.copy(id = 0L), encryptLocally = encrypt)
                    insertedCount++
                }
            }
            insertedCount
        }
    }

    suspend fun translateMessage(text: String, targetLang: String): Result<String> =
        TranslatorClient.translate(text, targetLang, settings.value.translatorEndpoint)

    suspend fun saveTemplate(id: Long = 0L, title: String, content: String) {
        val entity = TemplateEntity(id = id, title = title.trim(), content = content.trim())
        if (id == 0L) repository.insertTemplate(entity) else repository.updateTemplate(entity)
    }

    suspend fun deleteTemplate(id: Long) = repository.deleteTemplate(id)

    suspend fun deleteKey(id: Long) = repository.deleteKey(id)

    suspend fun deleteAccount(id: Long) {
        credentialStore.deletePassword(id)
        repository.deleteAccount(id)
    }

    suspend fun deleteMessage(id: Long) = repository.deleteMessage(id)

    suspend fun toggleStar(message: MessageEntity) {
        repository.updateMessage(
            message.copy(isStarred = !message.isStarred),
            encryptLocally = settings.value.isDbEncryptionEnabled
        )
    }

    suspend fun markAsRead(message: MessageEntity) {
        if (!message.isRead) {
            repository.setReadStatus(message.id, true)
        }
    }
}
