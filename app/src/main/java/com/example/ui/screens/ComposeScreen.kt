package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.util.Patterns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.ScheduleSend
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AccountEntity
import com.example.data.AttachmentItem
import com.example.ui.EmailViewModel
import com.example.ui.PendingComposeData
import com.example.ui.SendOutcome
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.ui.theme.MailisSwitch
import com.example.util.MarkdownFormatter
import com.example.util.OutboxScheduler
import com.example.util.RealSmtpClient
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ComposeScreen(
    account: AccountEntity,
    draftId: Long = -1L,
    initialCompose: PendingComposeData = PendingComposeData(),
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onEmailSent: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val allAccounts by viewModel.accounts.collectAsStateWithLifecycle()
    val knownContacts by viewModel.knownContacts.collectAsStateWithLifecycle()

    var selectedAccountId by remember(account.id, draftId) { mutableLongStateOf(account.id) }
    val activeAccount = allAccounts.find { it.id == selectedAccountId } ?: account
    var showAccountMenu by remember { mutableStateOf(false) }

    var recipient by remember(draftId, initialCompose) { mutableStateOf(initialCompose.recipient) }
    var cc by remember(draftId, initialCompose) { mutableStateOf(initialCompose.cc) }
    var bcc by remember(draftId, initialCompose) { mutableStateOf(initialCompose.bcc) }
    var showCcBcc by remember(draftId, initialCompose) {
        mutableStateOf(initialCompose.cc.isNotBlank() || initialCompose.bcc.isNotBlank())
    }
    var subject by remember(draftId, initialCompose) { mutableStateOf(initialCompose.subject) }
    var bodyValue by remember(draftId, initialCompose) {
        mutableStateOf(TextFieldValue(initialCompose.body, selection = TextRange(0)))
    }
    var inReplyTo by remember(draftId, initialCompose) { mutableStateOf(initialCompose.inReplyTo) }
    var references by remember(draftId, initialCompose) { mutableStateOf(initialCompose.references) }

    var requestReadReceipt by remember(draftId) { mutableStateOf(false) }
    var includeSignature by remember(activeAccount.id, activeAccount.signatureEnabled, draftId) {
        mutableStateOf(activeAccount.signatureEnabled)
    }
    var isPreviewMode by remember { mutableStateOf(false) }
    var showTemplatesDialog by remember { mutableStateOf(false) }
    var showSendLaterDialog by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var recipientError by remember { mutableStateOf<String?>(null) }
    var ccBccError by remember { mutableStateOf<String?>(null) }
    var sendError by remember { mutableStateOf<String?>(null) }
    val attachments = remember(draftId, initialCompose) {
        mutableStateListOf<AttachmentItem>().apply { addAll(initialCompose.attachments) }
    }
    val defaultAttachmentName = stringResource(R.string.attachment_default_name)

    // Baseline snapshot for accurate dirty-state detection (so Reply + immediate Back doesn't prompt)
    var baselineRecipient by remember(draftId, initialCompose) { mutableStateOf(initialCompose.recipient) }
    var baselineCc by remember(draftId, initialCompose) { mutableStateOf(initialCompose.cc) }
    var baselineBcc by remember(draftId, initialCompose) { mutableStateOf(initialCompose.bcc) }
    var baselineSubject by remember(draftId, initialCompose) { mutableStateOf(initialCompose.subject) }
    var baselineBody by remember(draftId, initialCompose) { mutableStateOf(initialCompose.body) }
    var baselineAttachmentKeys by remember(draftId, initialCompose) {
        mutableStateOf(initialCompose.attachments.map { "${it.name}|${it.uriString}" })
    }

    LaunchedEffect(draftId) {
        if (draftId > 0L) {
            val draft = viewModel.getMessageById(draftId)
            if (draft != null) {
                selectedAccountId = draft.accountId
                recipient = draft.recipient
                cc = draft.cc
                bcc = draft.bcc
                showCcBcc = draft.cc.isNotBlank() || draft.bcc.isNotBlank()
                val loadedSubject = if (draft.subject == "(Kein Betreff)" || draft.subject == "(No subject)") "" else draft.subject
                subject = loadedSubject
                bodyValue = TextFieldValue(draft.body, selection = TextRange(draft.body.length))
                requestReadReceipt = draft.requestReadReceipt
                inReplyTo = draft.inReplyTo
                references = draft.referencesHeader
                attachments.clear()
                val decoded = AttachmentItem.decodeList(draft.attachmentName, defaultAttachmentName)
                attachments.addAll(decoded)

                baselineRecipient = draft.recipient
                baselineCc = draft.cc
                baselineBcc = draft.bcc
                baselineSubject = loadedSubject
                baselineBody = draft.body
                baselineAttachmentKeys = decoded.map { "${it.name}|${it.uriString}" }
            }
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val item = AttachmentItem.fromUri(context, uri)
            if (attachments.none { it.uriString == item.uriString }) {
                attachments.add(item)
            }
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val item = AttachmentItem.fromUri(context, uri)
            if (attachments.none { it.uriString == item.uriString }) {
                attachments.add(item)
            }
        }
    }

    var showDiscardDialog by remember { mutableStateOf(false) }
    val hasAnyContent = recipient.isNotBlank() || cc.isNotBlank() || bcc.isNotBlank() ||
        subject.isNotBlank() || bodyValue.text.isNotBlank() || attachments.isNotEmpty()
    val currentAttachmentKeys = attachments.map { "${it.name}|${it.uriString}" }
    val hasUnsavedChanges = recipient != baselineRecipient ||
        cc != baselineCc ||
        bcc != baselineBcc ||
        subject != baselineSubject ||
        bodyValue.text != baselineBody ||
        currentAttachmentKeys != baselineAttachmentKeys

    val handleBack = {
        if (hasUnsavedChanges && hasAnyContent && !isSending) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = true) {
        handleBack()
    }

    fun saveAsDraft() {
        isSending = true
        sendError = null
        scope.launch {
            val result = viewModel.sendMessage(
                account = activeAccount,
                recipient = recipient,
                cc = cc,
                bcc = bcc,
                subject = subject,
                body = bodyValue.text,
                attachments = attachments.toList(),
                requestReadReceipt = requestReadReceipt,
                includeSignature = includeSignature,
                asDraft = true,
                draftId = draftId,
                inReplyTo = inReplyTo,
                references = references
            )
            isSending = false
            result.onSuccess {
                onEmailSent()
            }.onFailure { err ->
                sendError = err.localizedMessage ?: resources.getString(R.string.compose_error_draft_save)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            if (draftId > 0L) R.string.compose_title_edit_draft else R.string.compose_title_new
                        ),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleBack, modifier = Modifier.testTag("compose_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_cancel), tint = MailisBlue)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (!hasAnyContent) {
                                sendError = resources.getString(R.string.compose_error_empty_draft)
                                return@IconButton
                            }
                            saveAsDraft()
                        },
                        enabled = !isSending && hasAnyContent,
                        modifier = Modifier.testTag("compose_draft_button")
                    ) {
                        Icon(
                            Icons.Default.Save,
                            contentDescription = stringResource(R.string.compose_save_draft),
                            tint = if (hasAnyContent) MailisBlue else MailisSecondaryLabel
                        )
                    }
                    IconButton(
                        onClick = { showSendLaterDialog = true },
                        enabled = !isSending && recipient.isNotBlank(),
                        modifier = Modifier.testTag("compose_send_later_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ScheduleSend,
                            contentDescription = stringResource(R.string.compose_send_later),
                            tint = if (recipient.isNotBlank()) MailisBlue else MailisSecondaryLabel
                        )
                    }
                    IconButton(
                        onClick = {
                            val extractedTo = extractAndValidateAddressList(recipient)
                            if (extractedTo == null || extractedTo.isEmpty()) {
                                recipientError = resources.getString(R.string.compose_error_invalid_recipient)
                                return@IconButton
                            }
                            val extractedCc = if (cc.isBlank()) emptyList() else extractAndValidateAddressList(cc)
                            val extractedBcc = if (bcc.isBlank()) emptyList() else extractAndValidateAddressList(bcc)
                            if (extractedCc == null || extractedBcc == null) {
                                ccBccError = resources.getString(R.string.compose_error_invalid_cc_bcc)
                                return@IconButton
                            }
                            recipientError = null
                            ccBccError = null
                            sendError = null
                            isSending = true
                            scope.launch {
                                val result = viewModel.sendOrScheduleMessage(
                                    account = activeAccount,
                                    recipient = extractedTo.joinToString(", "),
                                    cc = extractedCc.joinToString(", "),
                                    bcc = extractedBcc.joinToString(", "),
                                    subject = subject,
                                    body = bodyValue.text,
                                    attachments = attachments.toList(),
                                    requestReadReceipt = requestReadReceipt,
                                    includeSignature = includeSignature,
                                    asDraft = false,
                                    draftId = draftId,
                                    inReplyTo = inReplyTo,
                                    references = references
                                )
                                isSending = false
                                result.onSuccess { outcome ->
                                    if (outcome == SendOutcome.QueuedOffline) {
                                        Toast.makeText(
                                            context,
                                            resources.getString(R.string.compose_queued_outbox),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                    onEmailSent()
                                }.onFailure { err ->
                                    sendError = err.localizedMessage ?: resources.getString(R.string.compose_error_send_failed)
                                }
                            }
                        },
                        enabled = !isSending && recipient.isNotBlank(),
                        modifier = Modifier.testTag("compose_send_button")
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MailisBlue)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.compose_send),
                                tint = if (recipient.isNotBlank()) MailisBlue else MailisSecondaryLabel
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (sendError != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MailisRed.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = sendError!!,
                        color = MailisRed,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = activeAccount.email,
                    onValueChange = {},
                    label = { Text(stringResource(R.string.compose_from)) },
                    trailingIcon = {
                        if (allAccounts.size > 1) {
                            IconButton(onClick = { showAccountMenu = true }) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.compose_from), tint = MailisSecondaryLabel)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    shape = RoundedCornerShape(12.dp)
                )
                if (allAccounts.size > 1) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { showAccountMenu = true }
                    )
                    DropdownMenu(
                        expanded = showAccountMenu,
                        onDismissRequest = { showAccountMenu = false }
                    ) {
                        allAccounts.forEach { acc ->
                            DropdownMenuItem(
                                text = { Text(acc.email) },
                                onClick = {
                                    selectedAccountId = acc.id
                                    showAccountMenu = false
                                }
                            )
                        }
                    }
                }
            }

            RecipientFieldWithSuggestions(
                value = recipient,
                onValueChange = {
                    recipient = it
                    recipientError = null
                },
                label = stringResource(R.string.compose_to),
                isError = recipientError != null,
                supportingText = recipientError,
                knownContacts = knownContacts,
                testTagName = "compose_recipient_input",
                trailingContent = {
                    IconButton(
                        onClick = { showCcBcc = !showCcBcc },
                        modifier = Modifier.testTag("compose_cc_bcc_toggle")
                    ) {
                        Icon(
                            imageVector = if (showCcBcc) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = stringResource(R.string.compose_cc_bcc_toggle),
                            tint = MailisBlue
                        )
                    }
                }
            )

            if (showCcBcc) {
                RecipientFieldWithSuggestions(
                    value = cc,
                    onValueChange = {
                        cc = it
                        ccBccError = null
                    },
                    label = stringResource(R.string.compose_cc),
                    isError = ccBccError != null,
                    supportingText = null,
                    knownContacts = knownContacts,
                    testTagName = "compose_cc_input"
                )
                RecipientFieldWithSuggestions(
                    value = bcc,
                    onValueChange = {
                        bcc = it
                        ccBccError = null
                    },
                    label = stringResource(R.string.compose_bcc),
                    isError = ccBccError != null,
                    supportingText = ccBccError,
                    knownContacts = knownContacts,
                    testTagName = "compose_bcc_input"
                )
            }

            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text(stringResource(R.string.compose_subject)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_subject_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showTemplatesDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("compose_templates_button")
                ) {
                    Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.compose_template))
                }
                OutlinedButton(
                    onClick = { docPicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("compose_attach_docs_button")
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.compose_files))
                }
                OutlinedButton(
                    onClick = {
                        mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("compose_attach_media_button")
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.compose_photos))
                }
            }

            if (attachments.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    attachments.forEach { file ->
                        InputChip(
                            selected = true,
                            onClick = { attachments.remove(file) },
                            label = { Text("${file.name} (${file.formattedSize(context)})", fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_remove), modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }

            val boldPlaceholder = stringResource(R.string.compose_bold).lowercase()
            val italicPlaceholder = stringResource(R.string.compose_italic).lowercase()
            val codePlaceholder = stringResource(R.string.compose_code).lowercase()
            val linkPlaceholder = stringResource(R.string.compose_link_placeholder)

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "**", "**", boldPlaceholder) }) {
                        Icon(Icons.Default.FormatBold, contentDescription = stringResource(R.string.compose_bold))
                    }
                    IconButton(onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "*", "*", italicPlaceholder) }) {
                        Icon(Icons.Default.FormatItalic, contentDescription = stringResource(R.string.compose_italic))
                    }
                    IconButton(onClick = { bodyValue = MarkdownFormatter.prefixCurrentLine(bodyValue, "- ") }) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = stringResource(R.string.compose_list))
                    }
                    IconButton(onClick = { bodyValue = MarkdownFormatter.insertLink(bodyValue, linkPlaceholder) }) {
                        Icon(Icons.Default.Link, contentDescription = stringResource(R.string.compose_link))
                    }
                    IconButton(onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "`", "`", codePlaceholder) }) {
                        Icon(Icons.Default.Code, contentDescription = stringResource(R.string.compose_code))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilterChip(
                        selected = isPreviewMode,
                        onClick = { isPreviewMode = !isPreviewMode },
                        label = { Text(stringResource(R.string.compose_preview), fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }

            if (isPreviewMode) {
                val previewMarkdown = remember(bodyValue.text, includeSignature, activeAccount.signature) {
                    if (includeSignature && activeAccount.signature.isNotBlank()) {
                        OutboxScheduler.appendSignatureIfMissing(bodyValue.text, activeAccount.signature)
                    } else {
                        bodyValue.text
                    }
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    val formatted = MarkdownFormatter.parseToAnnotatedString(
                        markdown = previewMarkdown.ifBlank { stringResource(R.string.compose_no_preview) },
                        linkColor = MailisBlue,
                        codeBg = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Text(
                        text = formatted,
                        modifier = Modifier.padding(16.dp),
                        fontSize = 15.sp,
                        lineHeight = 22.sp
                    )
                }
            } else {
                OutlinedTextField(
                    value = bodyValue,
                    onValueChange = { bodyValue = it },
                    label = { Text(stringResource(R.string.compose_body_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp)
                        .testTag("compose_body_input"),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.MarkEmailRead, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.compose_request_read_receipt), fontSize = 14.sp)
                    }
                    MailisSwitch(
                        checked = requestReadReceipt,
                        onCheckedChange = { requestReadReceipt = it }
                    )
                }
            }

            if (activeAccount.signature.isNotBlank()) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.compose_signature_this_email),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = activeAccount.signature.replace("\n", " "),
                                fontSize = 11.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                        MailisSwitch(
                            checked = includeSignature,
                            onCheckedChange = { includeSignature = it },
                            modifier = Modifier.testTag("compose_signature_toggle_button")
                        )
                    }
                }
            }
        }
    }

    if (showTemplatesDialog) {
        AlertDialog(
            onDismissRequest = { showTemplatesDialog = false },
            title = { Text(stringResource(R.string.compose_insert_template)) },
            text = {
                val hasVacation = activeAccount.vacationTemplate.isNotBlank()
                if (templates.isEmpty() && !hasVacation) {
                    Text(stringResource(R.string.compose_no_templates), color = MailisSecondaryLabel)
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasVacation) {
                            Card(
                                onClick = {
                                    val tplText = activeAccount.vacationTemplate
                                    val newText = if (bodyValue.text.isBlank()) tplText else "${bodyValue.text}\n\n$tplText"
                                    bodyValue = TextFieldValue(newText, selection = TextRange(newText.length))
                                    showTemplatesDialog = false
                                },
                                colors = CardDefaults.cardColors(containerColor = MailisBlue.copy(alpha = 0.12f))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(stringResource(R.string.compose_vacation_template_title), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MailisBlue)
                                    Text(
                                        text = activeAccount.vacationTemplate.take(70),
                                        fontSize = 12.sp,
                                        color = MailisSecondaryLabel
                                    )
                                }
                            }
                        }
                        templates.forEach { tpl ->
                            Card(
                                onClick = {
                                    val newText = if (bodyValue.text.isBlank()) tpl.content else "${bodyValue.text}\n\n${tpl.content}"
                                    bodyValue = TextFieldValue(newText, selection = TextRange(newText.length))
                                    showTemplatesDialog = false
                                },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(tpl.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(
                                        text = if (tpl.content.length > 70) tpl.content.take(70) + "…" else tpl.content,
                                        fontSize = 12.sp,
                                        color = MailisSecondaryLabel
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTemplatesDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            }
        )
    }

    if (showSendLaterDialog) {
        val presets = remember { OutboxScheduler.computePresetTimes() }
        val fmt = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }

        fun scheduleAt(triggerAtMs: Long) {
            val extractedTo = extractAndValidateAddressList(recipient)
            if (extractedTo == null || extractedTo.isEmpty()) {
                recipientError = resources.getString(R.string.compose_error_invalid_recipient)
                showSendLaterDialog = false
                return
            }
            val extractedCc = if (cc.isBlank()) emptyList() else extractAndValidateAddressList(cc)
            val extractedBcc = if (bcc.isBlank()) emptyList() else extractAndValidateAddressList(bcc)
            if (extractedCc == null || extractedBcc == null) {
                ccBccError = resources.getString(R.string.compose_error_invalid_cc_bcc)
                showSendLaterDialog = false
                return
            }
            showSendLaterDialog = false
            recipientError = null
            ccBccError = null
            sendError = null
            isSending = true
            scope.launch {
                val res = viewModel.scheduleMessageForLater(
                    account = activeAccount,
                    recipient = extractedTo.joinToString(", "),
                    cc = extractedCc.joinToString(", "),
                    bcc = extractedBcc.joinToString(", "),
                    subject = subject,
                    body = bodyValue.text,
                    attachments = attachments.toList(),
                    requestReadReceipt = requestReadReceipt,
                    includeSignature = includeSignature,
                    draftId = draftId,
                    inReplyTo = inReplyTo,
                    references = references,
                    scheduledAtMs = triggerAtMs
                )
                isSending = false
                res.onSuccess {
                    Toast.makeText(
                        context,
                        resources.getString(R.string.compose_send_later_scheduled, fmt.format(Date(triggerAtMs))),
                        Toast.LENGTH_LONG
                    ).show()
                    onEmailSent()
                }.onFailure { err ->
                    sendError = err.localizedMessage ?: resources.getString(R.string.compose_send_later_invalid_time)
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showSendLaterDialog = false },
            title = { Text(stringResource(R.string.compose_send_later_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    presets.forEach { preset ->
                        val labelRes = when (preset.key) {
                            "plus_1h" -> R.string.compose_send_later_plus_1h
                            "today_18" -> R.string.compose_send_later_today_18
                            "tomorrow_8" -> R.string.compose_send_later_tomorrow_8
                            else -> R.string.compose_send_later_next_monday_9
                        }
                        TextButton(
                            onClick = { scheduleAt(preset.triggerAtMs) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(labelRes), fontWeight = FontWeight.Medium)
                                Text(fmt.format(Date(preset.triggerAtMs)), fontSize = 12.sp, color = MailisSecondaryLabel)
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    TextButton(
                        onClick = {
                            val cal = Calendar.getInstance()
                            DatePickerDialog(
                                context,
                                { _, y, m, d ->
                                    TimePickerDialog(
                                        context,
                                        { _, h, min ->
                                            val chosen = Calendar.getInstance().apply {
                                                set(y, m, d, h, min, 0)
                                                set(Calendar.MILLISECOND, 0)
                                            }.timeInMillis
                                            scheduleAt(chosen)
                                        },
                                        cal.get(Calendar.HOUR_OF_DAY),
                                        cal.get(Calendar.MINUTE),
                                        true
                                    ).show()
                                },
                                cal.get(Calendar.YEAR),
                                cal.get(Calendar.MONTH),
                                cal.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.compose_send_later_custom), color = MailisBlue, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSendLaterDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.compose_discard_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.compose_discard_dialog_text))
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                showDiscardDialog = false
                                saveAsDraft()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(R.string.compose_discard_dialog_save),
                                color = MailisBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        TextButton(
                            onClick = {
                                showDiscardDialog = false
                                onBack()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.compose_discard_dialog_discard), color = MailisRed)
                        }
                        TextButton(
                            onClick = { showDiscardDialog = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.compose_discard_dialog_keep_editing))
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }
}

@Composable
private fun RecipientFieldWithSuggestions(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    supportingText: String?,
    knownContacts: List<String>,
    testTagName: String,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val activeToken = remember(value) {
        value.substringAfterLast(',').substringAfterLast(';').trim()
    }
    val suggestions = remember(activeToken, knownContacts, value) {
        if (activeToken.length < 2 || knownContacts.isEmpty()) {
            emptyList()
        } else {
            val alreadyEntered = value.split(",", ";").map { it.trim().lowercase() }.toSet()
            knownContacts.filter { contact ->
                contact.contains(activeToken, ignoreCase = true) &&
                    contact.lowercase() !in alreadyEntered &&
                    !contact.equals(activeToken, ignoreCase = true)
            }.take(4)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            isError = isError,
            supportingText = supportingText?.let { err -> { Text(err) } },
            trailingIcon = trailingContent,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTagName),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )
        if (suggestions.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column {
                    suggestions.forEachIndexed { idx, email ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val lastSep = maxOf(value.lastIndexOf(','), value.lastIndexOf(';'))
                                    val prefix = if (lastSep >= 0) value.substring(0, lastSep + 1).trimEnd() + " " else ""
                                    onValueChange("$prefix$email, ")
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(email, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                        if (idx < suggestions.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun extractAndValidateAddressList(raw: String): List<String>? {
    val parts = raw.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return emptyList()
    val extracted = parts.map { token ->
        RealSmtpClient.sanitizeEmailAddress(token)
    }
    if (extracted.any { it.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(it).matches() }) {
        return null
    }
    return extracted.distinctBy { it.lowercase() }
}
