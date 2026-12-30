package com.example.ui.screens

import android.content.Intent
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AccountEntity
import com.example.data.AttachmentItem
import com.example.ui.EmailViewModel
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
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
    initialRecipient: String = "",
    initialSubject: String = "",
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onEmailSent: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val pgpKeys by viewModel.pgpKeys.collectAsStateWithLifecycle()
    val hasPgpKeys = pgpKeys.isNotEmpty()

    var recipient by remember { mutableStateOf(initialRecipient) }
    var subject by remember { mutableStateOf(initialSubject) }
    var bodyValue by remember { mutableStateOf(TextFieldValue("")) }
    var encryptPgp by remember { mutableStateOf(false) }
    var signPgp by remember { mutableStateOf(false) }
    var requestReadReceipt by remember { mutableStateOf(false) }
    var showMoreOptions by remember { mutableStateOf(false) }
    val isLocalProtected = false
    var expiryDurationMs by remember { mutableLongStateOf(0L) }
    var isPreviewMode by remember { mutableStateOf(false) }
    var showTemplatesDialog by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var recipientError by remember { mutableStateOf<String?>(null) }
    var sendError by remember { mutableStateOf<String?>(null) }
    val attachments = remember { mutableStateListOf<AttachmentItem>() }

    // Zero-permission SAF multi-document picker (Play Policy & F-Droid compliant)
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

    // Zero-permission Android Photo Picker for multiple images/videos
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

    val expiryOptions = listOf(
        "Kein Ablauf" to 0L,
        "1 Std." to 3_600_000L,
        "24 Std." to 86_400_000L,
        "7 Tage" to 604_800_000L
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Neue E-Mail", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("compose_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Abbrechen", tint = MailisBlue)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            isSending = true
                            sendError = null
                            scope.launch {
                                viewModel.sendMessage(
                                    account = account,
                                    recipient = recipient,
                                    subject = subject,
                                    body = bodyValue.text,
                                    encryptPgp = encryptPgp,
                                    signPgp = signPgp,
                                    attachments = attachments.toList(),
                                    requestReadReceipt = requestReadReceipt,
                                    expiresAt = if (expiryDurationMs > 0L) System.currentTimeMillis() + expiryDurationMs else null,
                                    isLocalProtected = isLocalProtected,
                                    asDraft = true
                                )
                                isSending = false
                                onEmailSent()
                            }
                        },
                        enabled = !isSending,
                        modifier = Modifier.testTag("compose_draft_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Als Entwurf speichern", tint = MailisBlue)
                    }
                    IconButton(
                        onClick = {
                            val trimmedRecipient = recipient.trim()
                            if (!Patterns.EMAIL_ADDRESS.matcher(trimmedRecipient).matches()) {
                                recipientError = "Bitte eine gültige Empfänger-Adresse eingeben."
                                return@IconButton
                            }
                            recipientError = null
                            sendError = null
                            isSending = true
                            scope.launch {
                                val result = viewModel.sendMessage(
                                    account = account,
                                    recipient = trimmedRecipient,
                                    subject = subject,
                                    body = bodyValue.text,
                                    encryptPgp = encryptPgp,
                                    signPgp = signPgp,
                                    attachments = attachments.toList(),
                                    requestReadReceipt = requestReadReceipt,
                                    expiresAt = if (expiryDurationMs > 0L) System.currentTimeMillis() + expiryDurationMs else null,
                                    isLocalProtected = isLocalProtected,
                                    asDraft = false
                                )
                                isSending = false
                                result.onSuccess {
                                    onEmailSent()
                                }.onFailure { err ->
                                    sendError = err.localizedMessage ?: "E-Mail konnte nicht über SMTP gesendet werden."
                                }
                            }
                        },
                        enabled = !isSending && recipient.isNotBlank(),
                        modifier = Modifier.testTag("compose_send_button")
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MailisBlue)
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Senden", tint = if (recipient.isNotBlank()) MailisBlue else MailisSecondaryLabel)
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

            OutlinedTextField(
                value = account.email,
                onValueChange = {},
                label = { Text("Von") },
                modifier = Modifier.fillMaxWidth(),
                readOnly = true,
                shape = RoundedCornerShape(12.dp)
            )

            OutlinedTextField(
                value = recipient,
                onValueChange = {
                    recipient = it
                    recipientError = null
                },
                label = { Text("An (Empfänger)") },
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
                label = { Text("Betreff") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_subject_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            // Templates & Multi-Attachments Row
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
                    Text("Vorlage")
                }
                OutlinedButton(
                    onClick = { docPicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("compose_attach_docs_button")
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Dateien")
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
                    Text("Fotos")
                }
            }

            // Attached files chips
            if (attachments.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    attachments.forEach { file ->
                        InputChip(
                            selected = true,
                            onClick = { attachments.remove(file) },
                            label = { Text("${file.name} (${file.formattedSize()})", fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "Entfernen", modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }

            // Rich-Text / Markdown Toolbar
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
                        onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "**", "**", "fett") }
                    ) {
                        Icon(Icons.Default.FormatBold, contentDescription = "Fett")
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "*", "*", "kursiv") }
                    ) {
                        Icon(Icons.Default.FormatItalic, contentDescription = "Kursiv")
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.prefixCurrentLine(bodyValue, "- ") }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "Liste")
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.insertLink(bodyValue) }
                    ) {
                        Icon(Icons.Default.Link, contentDescription = "Link einfügen")
                    }
                    IconButton(
                        onClick = { bodyValue = MarkdownFormatter.wrapSelection(bodyValue, "`", "`", "code") }
                    ) {
                        Icon(Icons.Default.Code, contentDescription = "Code")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilterChip(
                        selected = isPreviewMode,
                        onClick = { isPreviewMode = !isPreviewMode },
                        label = { Text("Vorschau", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }

            if (isPreviewMode) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    val formatted = MarkdownFormatter.parseToAnnotatedString(
                        markdown = bodyValue.text.ifBlank { "_Keine Vorschau verfügbar_" },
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
                    label = { Text("Nachricht schreiben (Markdown möglich)...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .testTag("compose_body_input"),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            // Collapsible extra options (only shows PGP toggles when user actually has PGP keys)
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    TextButton(
                        onClick = { showMoreOptions = !showMoreOptions },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("compose_more_options_button")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Weitere Optionen" + if (encryptPgp || signPgp || requestReadReceipt || expiryDurationMs > 0L) " (aktiv)" else "",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MailisBlue
                            )
                            Text(
                                text = if (showMoreOptions) "Ausblenden" else "Anzeigen",
                                fontSize = 12.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                    }

                    if (showMoreOptions) {
                        Column(
                            modifier = Modifier.padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hasPgpKeys) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Lock, contentDescription = null, tint = MailisGreen, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("PGP Ende-zu-Ende verschlüsseln", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    }
                                    MailisSwitch(
                                        checked = encryptPgp,
                                        onCheckedChange = { encryptPgp = it },
                                        activeTrackColor = MailisGreen
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Verified, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Digital signieren (PGP)", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    }
                                    MailisSwitch(
                                        checked = signPgp,
                                        onCheckedChange = { signPgp = it }
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.MarkEmailRead, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Lesebestätigung anfordern", fontSize = 14.sp)
                                }
                                MailisSwitch(
                                    checked = requestReadReceipt,
                                    onCheckedChange = { requestReadReceipt = it }
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Timer, contentDescription = null, tint = MailisOrange, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Verfallsdatum (nur lokal in Mailis):", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                expiryOptions.forEach { (label, duration) ->
                                    FilterChip(
                                        selected = expiryDurationMs == duration,
                                        onClick = { expiryDurationMs = duration },
                                        label = { Text(label, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (account.signature.isNotBlank()) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (account.signatureEnabled) "Signatur aktiv" else "Signatur deaktiviert",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = account.signature.replace("\n", " "),
                                fontSize = 11.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    viewModel.setSignatureEnabled(account, !account.signatureEnabled)
                                }
                            },
                            modifier = Modifier.testTag("compose_signature_toggle_button")
                        ) {
                            Text(
                                text = if (account.signatureEnabled) "Deaktivieren" else "Aktivieren",
                                color = if (account.signatureEnabled) MailisOrange else MailisBlue,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTemplatesDialog) {
        AlertDialog(
            onDismissRequest = { showTemplatesDialog = false },
            title = { Text("Vorlage einfügen") },
            text = {
                if (templates.isEmpty()) {
                    Text("Keine Vorlagen vorhanden.", color = MailisSecondaryLabel)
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
                                    Text(tpl.content.take(70) + "...", fontSize = 12.sp, color = MailisSecondaryLabel)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTemplatesDialog = false }) {
                    Text("Schließen")
                }
            }
        )
    }
}
