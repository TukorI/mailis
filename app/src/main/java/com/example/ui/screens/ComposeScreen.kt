package com.example.ui.screens

import android.content.Intent
import android.util.Patterns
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MarkEmailRead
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.ui.theme.MailisSwitch
import com.example.util.MarkdownFormatter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ComposeScreen(
    account: AccountEntity,
    draftId: Long = -1L,
    initialRecipient: String = "",
    initialSubject: String = "",
    initialBody: String = "",
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onEmailSent: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val allAccounts by viewModel.accounts.collectAsStateWithLifecycle()

    var selectedAccountId by remember(account.id, draftId) { mutableStateOf(account.id) }
    val activeAccount = allAccounts.find { it.id == selectedAccountId } ?: account
    var showAccountMenu by remember { mutableStateOf(false) }

    var recipient by remember(draftId, initialRecipient) { mutableStateOf(initialRecipient) }
    var subject by remember(draftId, initialSubject) { mutableStateOf(initialSubject) }
    var bodyValue by remember(draftId, initialBody) {
        mutableStateOf(TextFieldValue(initialBody, selection = TextRange(0)))
    }
    var requestReadReceipt by remember(draftId) { mutableStateOf(false) }
    var includeSignature by remember(activeAccount.id, activeAccount.signatureEnabled, draftId) {
        mutableStateOf(activeAccount.signatureEnabled)
    }
    var isPreviewMode by remember { mutableStateOf(false) }
    var showTemplatesDialog by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var recipientError by remember { mutableStateOf<String?>(null) }
    var sendError by remember { mutableStateOf<String?>(null) }
    val attachments = remember(draftId) { mutableStateListOf<AttachmentItem>() }
    val defaultAttachmentName = stringResource(R.string.attachment_default_name)

    LaunchedEffect(draftId) {
        if (draftId > 0L) {
            val draft = viewModel.getMessageById(draftId)
            if (draft != null) {
                selectedAccountId = draft.accountId
                recipient = draft.recipient
                subject = if (draft.subject == "(Kein Betreff)" || draft.subject == "(No subject)") "" else draft.subject
                bodyValue = TextFieldValue(draft.body, selection = TextRange(draft.body.length))
                requestReadReceipt = draft.requestReadReceipt
                attachments.clear()
                attachments.addAll(AttachmentItem.decodeList(draft.attachmentName, defaultAttachmentName))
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
    val hasAnyContent = recipient.isNotBlank() || subject.isNotBlank() ||
        bodyValue.text.isNotBlank() || attachments.isNotEmpty()

    val handleBack = {
        if (hasAnyContent && !isSending) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = true) {
        handleBack()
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
                                sendError = context.getString(R.string.compose_error_empty_draft)
                                return@IconButton
                            }
                            isSending = true
                            sendError = null
                            scope.launch {
                                val result = viewModel.sendMessage(
                                    account = activeAccount,
                                    recipient = recipient,
                                    subject = subject,
                                    body = bodyValue.text,
                                    attachments = attachments.toList(),
                                    requestReadReceipt = requestReadReceipt,
                                    includeSignature = includeSignature,
                                    asDraft = true,
                                    draftId = draftId
                                )
                                isSending = false
                                result.onSuccess {
                                    onEmailSent()
                                }.onFailure { err ->
                                    sendError = err.localizedMessage ?: context.getString(R.string.compose_error_draft_save)
                                }
                            }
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
                        onClick = {
                            val rawRecipients = recipient.split(",", ";")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                            val extractedRecipients = rawRecipients.map { raw ->
                                val angle = Regex("<([^>]+)>").find(raw)?.groupValues?.getOrNull(1)
                                (angle ?: raw).trim()
                            }
                            if (extractedRecipients.isEmpty() || extractedRecipients.any { !Patterns.EMAIL_ADDRESS.matcher(it).matches() }) {
                                recipientError = context.getString(R.string.compose_error_invalid_recipient)
                                return@IconButton
                            }
                            val normalizedRecipient = extractedRecipients.joinToString(", ")
                            recipientError = null
                            sendError = null
                            isSending = true
                            scope.launch {
                                val result = viewModel.sendMessage(
                                    account = activeAccount,
                                    recipient = normalizedRecipient,
                                    subject = subject,
                                    body = bodyValue.text,
                                    attachments = attachments.toList(),
                                    requestReadReceipt = requestReadReceipt,
                                    includeSignature = includeSignature,
                                    asDraft = false,
                                    draftId = draftId
                                )
                                isSending = false
                                result.onSuccess {
                                    onEmailSent()
                                }.onFailure { err ->
                                    sendError = err.localizedMessage ?: context.getString(R.string.compose_error_send_failed)
                                }
                            }
                        },
                        enabled = !isSending && recipient.isNotBlank(),
                        modifier = Modifier.testTag("compose_send_button")
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MailisBlue)
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.compose_send), tint = if (recipient.isNotBlank()) MailisBlue else MailisSecondaryLabel)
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

            androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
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
                }
                if (allAccounts.size > 1) {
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

            OutlinedTextField(
                value = recipient,
                onValueChange = {
                    recipient = it
                    recipientError = null
                },
                label = { Text(stringResource(R.string.compose_to)) },
                isError = recipientError != null,
                supportingText = recipientError?.let { err -> { Text(err) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_recipient_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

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
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "**", "**", boldPlaceholder) }
                    ) {
                        Icon(Icons.Default.FormatBold, contentDescription = stringResource(R.string.compose_bold))
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "*", "*", italicPlaceholder) }
                    ) {
                        Icon(Icons.Default.FormatItalic, contentDescription = stringResource(R.string.compose_italic))
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.prefixCurrentLine(bodyValue, "- ") }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = stringResource(R.string.compose_list))
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.insertLink(bodyValue, linkPlaceholder) }
                    ) {
                        Icon(Icons.Default.Link, contentDescription = stringResource(R.string.compose_link))
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "`", "`", codePlaceholder) }
                    ) {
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
                    val sig = if (includeSignature && activeAccount.signature.isNotBlank()) activeAccount.signature else null
                    val parts = listOfNotNull(bodyValue.text.ifBlank { null }, sig)
                    if (parts.isEmpty()) "" else parts.joinToString("\n\n")
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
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
                        modifier = Modifier
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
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
                        .height(180.dp)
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
                if (templates.isEmpty()) {
                    Text(stringResource(R.string.compose_no_templates), color = MailisSecondaryLabel)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.compose_discard_dialog_title)) },
            text = { Text(stringResource(R.string.compose_discard_dialog_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        isSending = true
                        scope.launch {
                            val result = viewModel.sendMessage(
                                account = activeAccount,
                                recipient = recipient,
                                subject = subject,
                                body = bodyValue.text,
                                attachments = attachments.toList(),
                                requestReadReceipt = requestReadReceipt,
                                includeSignature = includeSignature,
                                asDraft = true,
                                draftId = draftId
                            )
                            isSending = false
                            result.onSuccess {
                                onEmailSent()
                            }.onFailure { err ->
                                sendError = err.localizedMessage ?: context.getString(R.string.compose_error_draft_save)
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.compose_discard_dialog_save), color = MailisBlue, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showDiscardDialog = false }) {
                        Text(stringResource(R.string.compose_discard_dialog_keep_editing))
                    }
                    TextButton(
                        onClick = {
                            showDiscardDialog = false
                            onBack()
                        }
                    ) {
                        Text(stringResource(R.string.compose_discard_dialog_discard), color = MailisRed)
                    }
                }
            }
        )
    }
}
