package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.ReplyAll
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.MarkAsUnread
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AttachmentItem
import com.example.data.MessageEntity
import com.example.ui.EmailViewModel
import com.example.ui.PendingComposeData
import com.example.ui.components.SenderAvatar
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.util.AttachmentDownloader
import com.example.util.EmlExporter
import com.example.util.ImapProtocolHelpers
import com.example.util.InlineCidResolver
import com.example.util.MarkdownFormatter
import com.example.util.RealImapClient
import com.example.util.RealSmtpClient
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageDetailScreen(
    messageId: Long,
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onCompose: (Long, PendingComposeData) -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<MessageEntity?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isDeleting by remember { mutableStateOf(false) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var downloadingPartKey by remember { mutableStateOf<String?>(null) }
    var pendingSaveAttachment by remember { mutableStateOf<AttachmentItem?>(null) }
    var isSendingReceipt by remember { mutableStateOf(false) }
    var receiptError by remember { mutableStateOf<String?>(null) }
    var threadMessages by remember { mutableStateOf<List<MessageEntity>>(emptyList()) }
    var expandedThreadIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var inlineCidMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showMoveFolderDialog by remember { mutableStateOf(false) }

    val defaultTargetLang = remember {
        val deviceLang = Locale.getDefault().language.lowercase(Locale.ROOT)
        TranslatorClient.supportedLanguages.firstOrNull { it.code == deviceLang }?.code ?: "en"
    }
    var selectedLang by remember { mutableStateOf(defaultTargetLang) }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var isTranslating by remember { mutableStateOf(false) }

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val source = pendingSaveAttachment
        pendingSaveAttachment = null
        if (destUri != null && source != null && source.uriString.isNotBlank()) {
            scope.launch {
                val copyRes = AttachmentDownloader.copyUriToDestination(
                    context = context,
                    sourceUri = source.uriString.toUri(),
                    destinationUri = destUri
                )
                copyRes.onSuccess {
                    Toast.makeText(context, resources.getString(R.string.detail_attachment_saved), Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    attachmentError = err.localizedMessage ?: resources.getString(R.string.detail_attachment_download_failed)
                }
            }
        }
    }

    val exportEmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("message/rfc822")
    ) { destUri ->
        val msgToExport = message
        if (destUri != null && msgToExport != null) {
            runCatching {
                val eml = EmlExporter.buildEml(msgToExport)
                context.contentResolver.openOutputStream(destUri)?.use { out ->
                    out.write(eml.toByteArray(Charsets.UTF_8))
                } ?: error("Output stream unavailable")
            }.onSuccess {
                Toast.makeText(context, resources.getString(R.string.detail_eml_saved), Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, resources.getString(R.string.detail_eml_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(messageId) {
        isLoading = true
        translatedText = null
        translationError = null
        attachmentError = null
        receiptError = null
        inlineCidMap = emptyMap()
        threadMessages = emptyList()
        expandedThreadIds = emptySet()
        val loaded = viewModel.getMessageById(messageId)
        message = loaded
        isLoading = false
        if (loaded != null) {
            val activeMsg = if (loaded.body.isBlank() && loaded.bodyHtml.isNullOrBlank()) {
                val upgraded = viewModel.ensureFullMessage(loaded)
                if (upgraded != loaded) {
                    message = upgraded
                }
                upgraded
            } else {
                loaded
            }
            threadMessages = runCatching { viewModel.getThreadMessages(activeMsg) }.getOrDefault(emptyList())
            if (!activeMsg.bodyHtml.isNullOrBlank()) {
                inlineCidMap = runCatching { viewModel.resolveInlineImages(activeMsg) }.getOrDefault(emptyMap())
            }
        }
    }

    fun openLocalAttachment(file: AttachmentItem) {
        attachmentError = null
        val uri = runCatching { file.uriString.toUri() }.getOrNull()
        val allowedFileProvider = "${context.packageName}.fileprovider"
        val authority = uri?.authority.orEmpty()
        val isOwnOtherAuthority = authority.startsWith(context.packageName, ignoreCase = true) &&
            !authority.equals(allowedFileProvider, ignoreCase = true)
        if (uri == null || !uri.scheme.equals("content", ignoreCase = true) || isOwnOtherAuthority) {
            attachmentError = resources.getString(R.string.detail_attachment_unsafe)
            return
        }
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, file.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(viewIntent)
        }.onFailure {
            attachmentError = resources.getString(R.string.detail_attachment_no_app)
        }
    }

    val currentMsg = message

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title), fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back), tint = MailisBlue)
                    }
                },
                actions = {
                    val msg = currentMsg
                    if (msg != null) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    viewModel.toggleStar(msg)
                                    message = msg.copy(isStarred = !msg.isStarred)
                                }
                            },
                            modifier = Modifier.testTag("detail_star_button")
                        ) {
                            Icon(
                                imageVector = if (msg.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = stringResource(R.string.detail_star),
                                tint = if (msg.isStarred) MailisOrange else MailisSecondaryLabel
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val nextRead = !msg.isRead
                                    viewModel.toggleReadStatus(msg)
                                    message = msg.copy(isRead = nextRead)
                                }
                            },
                            modifier = Modifier.testTag("detail_unread_button")
                        ) {
                            Icon(
                                imageVector = if (msg.isRead) Icons.Default.MarkAsUnread else Icons.Default.Mail,
                                contentDescription = stringResource(
                                    if (msg.isRead) R.string.detail_mark_unread else R.string.detail_mark_read
                                ),
                                tint = MailisBlue
                            )
                        }
                        IconButton(
                            onClick = { showMoveFolderDialog = true },
                            modifier = Modifier.testTag("detail_move_folder_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                contentDescription = stringResource(R.string.folder_move_to),
                                tint = MailisBlue
                            )
                        }
                        IconButton(
                            onClick = { exportEmlLauncher.launch(EmlExporter.suggestFilename(msg.subject)) },
                            modifier = Modifier.testTag("detail_export_eml_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SaveAlt,
                                contentDescription = stringResource(R.string.detail_export_eml),
                                tint = MailisBlue
                            )
                        }
                    }
                    IconButton(
                        enabled = !isDeleting && currentMsg != null,
                        onClick = {
                            val msgToDelete = currentMsg ?: return@IconButton
                            isDeleting = true
                            scope.launch {
                                viewModel.trashOrDeleteMessage(msgToDelete)
                                isDeleting = false
                                onBack()
                            }
                        },
                        modifier = Modifier.testTag("detail_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(
                                if (currentMsg?.folder == "TRASH") R.string.detail_delete_forever else R.string.detail_move_to_trash
                            ),
                            tint = MailisRed
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        if (currentMsg == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = MailisBlue)
                } else {
                    Text(
                        text = stringResource(R.string.detail_not_found),
                        color = MailisSecondaryLabel,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            val defaultAttachmentName = stringResource(R.string.attachment_default_name)
            val allDecodedAttachments = remember(currentMsg.attachmentName, defaultAttachmentName) {
                AttachmentItem.decodeList(currentMsg.attachmentName, defaultAttachmentName)
            }
            val attachments = remember(allDecodedAttachments) {
                allDecodedAttachments.filterNot { it.isInline }
            }
            val ownerAccount = remember(accounts, currentMsg.accountId) {
                accounts.find { it.id == currentMsg.accountId } ?: accounts.firstOrNull()
            }
            val otherThreadMessages = remember(threadMessages, currentMsg.id) {
                threadMessages.filter { it.id != currentMsg.id }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = currentMsg.subject,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )

                if (otherThreadMessages.isNotEmpty()) {
                    Text(
                        text = pluralStringResource(R.plurals.detail_thread_messages, threadMessages.size, threadMessages.size),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MailisBlue
                    )
                    otherThreadMessages.forEach { tMsg ->
                        val isExpanded = tMsg.id in expandedThreadIds
                        val tDate = remember(tMsg.timestamp) {
                            SimpleDateFormat("dd.MM., HH:mm", Locale.getDefault()).format(Date(tMsg.timestamp))
                        }
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expandedThreadIds = if (isExpanded) {
                                        expandedThreadIds - tMsg.id
                                    } else {
                                        expandedThreadIds + tMsg.id
                                    }
                                }
                                .testTag("thread_message_card_${tMsg.id}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        SenderAvatar(name = tMsg.senderName, email = tMsg.senderEmail, size = 28.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = tMsg.senderName.ifBlank { tMsg.senderEmail },
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(tDate, fontSize = 11.sp, color = MailisSecondaryLabel)
                                        Icon(
                                            if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = MailisSecondaryLabel,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (isExpanded) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.surface)
                                    SelectionContainer {
                                        Text(
                                            text = RealImapClient.cleanPlainText(tMsg.body),
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                } else {
                                    Text(
                                        text = RealImapClient.cleanPlainText(tMsg.body).replace(Regex("\\s+"), " ").trim(),
                                        fontSize = 12.sp,
                                        color = MailisSecondaryLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    SenderAvatar(
                        name = currentMsg.senderName,
                        email = currentMsg.senderEmail,
                        size = 42.dp
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentMsg.senderName.ifBlank { currentMsg.senderEmail },
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (currentMsg.senderEmail.isNotBlank() && !currentMsg.senderName.equals(currentMsg.senderEmail, ignoreCase = true)) {
                            Text(
                                text = "<${currentMsg.senderEmail}>",
                                fontSize = 12.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.inbox_to_recipient, currentMsg.recipient),
                            fontSize = 12.sp,
                            color = MailisSecondaryLabel
                        )
                        if (currentMsg.cc.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.inbox_cc_recipient, currentMsg.cc),
                                fontSize = 12.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                        if (currentMsg.timestamp > 0L) {
                            Spacer(modifier = Modifier.height(2.dp))
                            val formattedDate = remember(currentMsg.timestamp) {
                                SimpleDateFormat("EEE, dd. MMM yyyy, HH:mm", Locale.getDefault()).format(Date(currentMsg.timestamp))
                            }
                            Text(
                                text = formattedDate,
                                fontSize = 12.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                    }
                }

                if (currentMsg.requestReadReceipt && currentMsg.folder == "INBOX") {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        if (currentMsg.readReceiptConfirmed) Icons.Default.CheckCircle else Icons.Default.MarkEmailRead,
                                        contentDescription = null,
                                        tint = if (currentMsg.readReceiptConfirmed) MailisGreen else MailisBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            if (currentMsg.readReceiptConfirmed) {
                                                R.string.detail_read_receipt_sent
                                            } else {
                                                R.string.detail_read_receipt_requested
                                            }
                                        ),
                                        fontSize = 13.sp
                                    )
                                }
                                if (!currentMsg.readReceiptConfirmed) {
                                    TextButton(
                                        enabled = !isSendingReceipt,
                                        onClick = {
                                            isSendingReceipt = true
                                            receiptError = null
                                            scope.launch {
                                                viewModel.confirmReadReceipt(currentMsg, ownerAccount)
                                                    .onSuccess {
                                                        message = currentMsg.copy(readReceiptConfirmed = true)
                                                    }
                                                    .onFailure { err ->
                                                        receiptError = err.localizedMessage ?: resources.getString(R.string.detail_receipt_failed)
                                                    }
                                                isSendingReceipt = false
                                            }
                                        }
                                    ) {
                                        if (isSendingReceipt) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MailisBlue)
                                        } else {
                                            Text(stringResource(R.string.detail_send_receipt), color = MailisBlue, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            if (receiptError != null) {
                                Text(receiptError!!, fontSize = 12.sp, color = MailisRed)
                            }
                        }
                    }
                }

                if (attachments.isNotEmpty()) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(stringResource(R.string.detail_attachments_count, attachments.size), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            attachments.forEach { file ->
                                val hasLocalUri = file.uriString.isNotBlank()
                                val canDownload = !hasLocalUri && file.partId.isNotBlank() && currentMsg.serverUid != null
                                val partKey = "${file.partId}:${file.name}"
                                val isDownloadingThis = downloadingPartKey == partKey

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(
                                            if ((hasLocalUri || canDownload) && !isDownloadingThis) {
                                                Modifier.clickable {
                                                    attachmentError = null
                                                    if (hasLocalUri) {
                                                        openLocalAttachment(file)
                                                    } else {
                                                        downloadingPartKey = partKey
                                                        scope.launch {
                                                            viewModel.downloadAttachment(currentMsg, file)
                                                                .onSuccess { (updatedMsg, downloadedFile) ->
                                                                    message = updatedMsg
                                                                    openLocalAttachment(downloadedFile)
                                                                }
                                                                .onFailure { err ->
                                                                    attachmentError = err.localizedMessage
                                                                        ?: resources.getString(R.string.detail_attachment_download_failed)
                                                                }
                                                            downloadingPartKey = null
                                                        }
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isDownloadingThis) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MailisBlue)
                                    } else {
                                        Icon(
                                            imageVector = if (hasLocalUri) Icons.Default.AttachFile else Icons.Default.Download,
                                            contentDescription = stringResource(R.string.detail_open_attachment),
                                            tint = if (hasLocalUri || canDownload) MailisBlue else MailisSecondaryLabel,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(file.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        val subtitle = when {
                                            isDownloadingThis -> stringResource(R.string.detail_attachment_downloading)
                                            hasLocalUri -> "${file.formattedSize(context)} • ${file.mimeType}"
                                            canDownload -> "${file.formattedSize(context)} • ${stringResource(R.string.detail_attachment_tap_download)}"
                                            else -> "${file.formattedSize(context)} • ${stringResource(R.string.detail_attachment_server_only)}"
                                        }
                                        Text(subtitle, fontSize = 11.sp, color = MailisSecondaryLabel)
                                    }
                                    if (hasLocalUri || canDownload) {
                                        IconButton(
                                            enabled = !isDownloadingThis,
                                            onClick = {
                                                attachmentError = null
                                                if (hasLocalUri) {
                                                    pendingSaveAttachment = file
                                                    saveDocumentLauncher.launch(file.name)
                                                } else {
                                                    downloadingPartKey = partKey
                                                    scope.launch {
                                                        viewModel.downloadAttachment(currentMsg, file)
                                                            .onSuccess { (updatedMsg, downloadedFile) ->
                                                                message = updatedMsg
                                                                pendingSaveAttachment = downloadedFile
                                                                saveDocumentLauncher.launch(downloadedFile.name)
                                                            }
                                                            .onFailure { err ->
                                                                attachmentError = err.localizedMessage
                                                                    ?: resources.getString(R.string.detail_attachment_download_failed)
                                                            }
                                                        downloadingPartKey = null
                                                    }
                                                }
                                            },
                                            modifier = Modifier.testTag("detail_save_attachment_${file.partId.ifBlank { file.name }}")
                                        ) {
                                            Icon(
                                                Icons.Default.SaveAlt,
                                                contentDescription = stringResource(R.string.detail_save_attachment),
                                                tint = MailisBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (attachmentError != null) {
                                Text(attachmentError!!, fontSize = 12.sp, color = MailisRed)
                            }
                        }
                    }
                }

                val hasHtml = !currentMsg.bodyHtml.isNullOrBlank()
                val senderTrusted = remember(currentMsg.senderEmail, settings.trustedImageSenders) {
                    currentMsg.senderEmail.trim().lowercase(Locale.ROOT) in settings.trustedImageSenders
                }
                var showPlainText by remember(currentMsg.id) { mutableStateOf(false) }
                var allowRemoteImages by remember(currentMsg.id, senderTrusted) { mutableStateOf(senderTrusted) }
                var darkHtmlReader by remember(currentMsg.id, settings.darkHtmlReaderEnabled) {
                    mutableStateOf(settings.darkHtmlReaderEnabled)
                }
                val plainBody = remember(currentMsg.body) { RealImapClient.cleanPlainText(currentMsg.body) }
                val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

                if (hasHtml) {
                    val html = currentMsg.bodyHtml.orEmpty()
                    val remoteImageCount = remember(html) { countRemoteImages(html) }
                    if (remoteImageCount > 0 && !allowRemoteImages && !showPlainText) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MailisBlue.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.Image, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = pluralStringResource(R.plurals.detail_images_blocked_count, remoteImageCount, remoteImageCount),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = { allowRemoteImages = true },
                                        modifier = Modifier.testTag("detail_load_images_button")
                                    ) {
                                        Text(stringResource(R.string.detail_load_images), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MailisBlue)
                                    }
                                    if (currentMsg.senderEmail.contains("@")) {
                                        TextButton(
                                            onClick = {
                                                viewModel.addTrustedImageSender(currentMsg.senderEmail)
                                                allowRemoteImages = true
                                            },
                                            modifier = Modifier.testTag("detail_trust_sender_button")
                                        ) {
                                            Text(stringResource(R.string.detail_trust_sender), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MailisGreen)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isDarkTheme && !showPlainText) {
                            TextButton(
                                onClick = { darkHtmlReader = !darkHtmlReader },
                                modifier = Modifier.testTag("detail_dark_html_toggle")
                            ) {
                                Icon(
                                    imageVector = if (darkHtmlReader) Icons.Default.DarkMode else Icons.Default.LightMode,
                                    contentDescription = null,
                                    tint = MailisBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(
                                        if (darkHtmlReader) R.string.detail_dark_html_on else R.string.detail_dark_html_off
                                    ),
                                    fontSize = 12.sp,
                                    color = MailisBlue
                                )
                            }
                        }
                        TextButton(onClick = { showPlainText = !showPlainText }) {
                            Text(
                                text = stringResource(
                                    if (showPlainText) R.string.detail_view_html else R.string.detail_view_plain
                                ),
                                fontSize = 12.sp,
                                color = MailisBlue
                            )
                        }
                    }
                }

                if (hasHtml && !showPlainText) {
                    val useDarkHtml = isDarkTheme && darkHtmlReader
                    val resolvedHtml = remember(currentMsg.bodyHtml, inlineCidMap) {
                        InlineCidResolver.replaceCidsWithDataUris(currentMsg.bodyHtml.orEmpty(), inlineCidMap)
                    }
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (useDarkHtml) MaterialTheme.colorScheme.surface else Color.White
                        )
                    ) {
                        SafeEmailHtmlView(
                            html = resolvedHtml,
                            allowRemoteImages = allowRemoteImages,
                            useDarkReader = useDarkHtml,
                            modifier = Modifier.fillMaxWidth(),
                            hasInlineDataImages = inlineCidMap.isNotEmpty()
                        )
                    }
                } else {
                    val annotatedBody = remember(plainBody) {
                        MarkdownFormatter.linkifyPlainText(
                            text = plainBody,
                            linkColor = MailisBlue,
                            quoteColor = MailisSecondaryLabel
                        )
                    }

                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        SelectionContainer {
                            Text(
                                text = annotatedBody,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 22.sp
                            )
                        }
                    }
                }

                val hasCustomTranslator = UrlValidator.validateHttpsUrl(settings.translatorEndpoint)
                    .map { !TranslatorClient.isBlockedPublicHost(it.host) }
                    .getOrDefault(false)
                if (hasCustomTranslator) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Translate, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.detail_translator_title), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TranslatorClient.supportedLanguages.forEach { lang ->
                                    FilterChip(
                                        selected = selectedLang == lang.code,
                                        onClick = { selectedLang = lang.code },
                                        label = { Text(stringResource(lang.labelRes), fontSize = 12.sp) }
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    isTranslating = true
                                    translationError = null
                                    scope.launch {
                                        viewModel.translateMessage(plainBody, selectedLang)
                                            .onSuccess { translatedText = it }
                                            .onFailure { translationError = it.localizedMessage ?: resources.getString(R.string.detail_translate_failed) }
                                        isTranslating = false
                                    }
                                },
                                enabled = !isTranslating,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("detail_translate_button")
                            ) {
                                if (isTranslating) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MailisBlue)
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(stringResource(R.string.detail_translate_button))
                            }
                            if (translationError != null) {
                                Text(translationError!!, fontSize = 12.sp, color = MailisRed)
                            }
                            if (translatedText != null) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                                Text(translatedText!!, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                }

                // Reply / Reply All / Forward action row
                val isSentFolder = currentMsg.folder == "SENT"
                val replyTarget = remember(currentMsg.folder, currentMsg.senderEmail, currentMsg.recipient) {
                    if (isSentFolder) {
                        RealSmtpClient.parseRecipients(currentMsg.recipient).joinToString(", ")
                    } else {
                        RealSmtpClient.sanitizeEmailAddress(currentMsg.senderEmail)
                    }
                }
                val selfEmail = ownerAccount?.email?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val replyAllCc = remember(currentMsg.recipient, currentMsg.cc, replyTarget, selfEmail) {
                    if (isSentFolder) {
                        currentMsg.cc.trim()
                    } else {
                        val toSet = RealSmtpClient.parseRecipients(replyTarget).map { it.lowercase(Locale.ROOT) }.toSet()
                        val candidates = RealSmtpClient.parseRecipients(currentMsg.recipient) +
                            RealSmtpClient.parseRecipients(currentMsg.cc)
                        candidates
                            .filter { addr ->
                                val lower = addr.lowercase(Locale.ROOT)
                                lower != selfEmail && lower !in toSet
                            }
                            .distinctBy { it.lowercase(Locale.ROOT) }
                            .joinToString(", ")
                    }
                }
                val showReplyAll = !isSentFolder && replyAllCc.isNotBlank()

                fun buildQuotedBody(isForward: Boolean): String {
                    val dateStr = if (currentMsg.timestamp > 0L) {
                        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(currentMsg.timestamp))
                    } else ""
                    val header = resources.getString(
                        if (isForward) R.string.detail_quote_forwarded_header else R.string.detail_quote_original_header
                    )
                    val fromLine = resources.getString(
                        R.string.detail_quote_from,
                        "${currentMsg.senderName.ifBlank { currentMsg.senderEmail }} <${currentMsg.senderEmail}>"
                    )
                    val dateLine = resources.getString(R.string.detail_quote_date, dateStr)
                    val subjectLine = resources.getString(R.string.detail_quote_subject, currentMsg.subject)
                    val bodySource = plainBody.trim()
                    val quoted = if (isForward) bodySource else bodySource.lines().joinToString("\n") { line -> "> $line" }
                    return "\n\n\n$header\n$fromLine\n$dateLine\n$subjectLine\n\n$quoted"
                }

                fun buildThreadReferences(): Pair<String?, String?> {
                    val parentId = currentMsg.messageIdHeader?.trim()?.takeIf { it.isNotBlank() } ?: return null to null
                    val existingRefs = currentMsg.referencesHeader?.trim().orEmpty()
                    val combinedRefs = when {
                        existingRefs.isBlank() -> parentId
                        existingRefs.contains(parentId) -> existingRefs
                        else -> "$existingRefs $parentId"
                    }
                    return parentId to combinedRefs
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (replyTarget.contains("@")) {
                        Button(
                            onClick = {
                                val replySubject = if (currentMsg.subject.startsWith("Re:", ignoreCase = true)) {
                                    currentMsg.subject
                                } else {
                                    "Re: ${currentMsg.subject}"
                                }
                                val (inReplyToHeader, refsHeader) = buildThreadReferences()
                                onCompose(
                                    currentMsg.accountId,
                                    PendingComposeData(
                                        recipient = replyTarget,
                                        cc = if (isSentFolder) currentMsg.cc else "",
                                        subject = replySubject,
                                        body = buildQuotedBody(isForward = false),
                                        inReplyTo = inReplyToHeader,
                                        references = refsHeader
                                    )
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_reply_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MailisBlue)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (isSentFolder) R.string.detail_write_again else R.string.detail_reply
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    if (showReplyAll) {
                        OutlinedButton(
                            onClick = {
                                val replySubject = if (currentMsg.subject.startsWith("Re:", ignoreCase = true)) {
                                    currentMsg.subject
                                } else {
                                    "Re: ${currentMsg.subject}"
                                }
                                val (inReplyToHeader, refsHeader) = buildThreadReferences()
                                onCompose(
                                    currentMsg.accountId,
                                    PendingComposeData(
                                        recipient = replyTarget,
                                        cc = replyAllCc,
                                        subject = replySubject,
                                        body = buildQuotedBody(isForward = false),
                                        inReplyTo = inReplyToHeader,
                                        references = refsHeader
                                    )
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_reply_all_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ReplyAll, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.detail_reply_all), color = MailisBlue, maxLines = 1)
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val fwdSubject = if (currentMsg.subject.startsWith("Fwd:", ignoreCase = true) ||
                            currentMsg.subject.startsWith("WG:", ignoreCase = true)
                        ) {
                            currentMsg.subject
                        } else {
                            "Fwd: ${currentMsg.subject}"
                        }
                        val localAttachments = attachments.filter { it.uriString.isNotBlank() }
                        onCompose(
                            currentMsg.accountId,
                            PendingComposeData(
                                recipient = "",
                                subject = fwdSubject,
                                body = buildQuotedBody(isForward = true),
                                attachments = localAttachments
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_forward_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.detail_forward), color = MailisBlue)
                }
            }
        }
    }

    if (showMoveFolderDialog && currentMsg != null) {
        val customFoldersFlow = remember(currentMsg.accountId) { viewModel.customFoldersFlow(currentMsg.accountId) }
        val customFolders by customFoldersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
        val standardTargets = listOf(
            "INBOX" to stringResource(R.string.folder_inbox),
            "ARCHIVE" to stringResource(R.string.folder_archive),
            "TRASH" to stringResource(R.string.folder_trash)
        )
        val allTargets = standardTargets + customFolders.map { wire ->
            wire to ImapProtocolHelpers.decodeModifiedUtf7(wire)
        }
        AlertDialog(
            onDismissRequest = { showMoveFolderDialog = false },
            title = { Text(stringResource(R.string.folder_move_to)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    allTargets.filter { it.first != currentMsg.folder }.forEach { (key, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    showMoveFolderDialog = false
                                    scope.launch {
                                        viewModel.moveMessageToFolder(currentMsg, key)
                                            .onSuccess {
                                                Toast.makeText(
                                                    context,
                                                    resources.getString(R.string.folder_moved, label),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                onBack()
                                            }
                                            .onFailure { err ->
                                                Toast.makeText(
                                                    context,
                                                    err.localizedMessage ?: resources.getString(R.string.error_imap_sync_change),
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(label, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoveFolderDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

internal fun countRemoteImages(html: String): Int {
    val imgMatches = Regex("(?i)<img[^>]+src\\s*=\\s*[\"']?(https?://[^\"'\\s>]+)")
        .findAll(html)
        .map { it.groupValues[1] }
        .toSet()
    val cssMatches = Regex("(?i)url\\s*\\(\\s*[\"']?(https?://[^\"'\\s)]+)")
        .findAll(html)
        .map { it.groupValues[1] }
        .toSet()
    return (imgMatches + cssMatches).size
}

@Composable
private fun SafeEmailHtmlView(
    html: String,
    allowRemoteImages: Boolean,
    useDarkReader: Boolean,
    modifier: Modifier = Modifier,
    hasInlineDataImages: Boolean = false
) {
    val context = LocalContext.current
    val currentAllowRemoteImages by rememberUpdatedState(allowRemoteImages)
    var measuredHeightDp by remember(html, allowRemoteImages, useDarkReader) { mutableIntStateOf(240) }
    val csp = when {
        allowRemoteImages && hasInlineDataImages -> "default-src 'none'; img-src https: data:; style-src 'unsafe-inline';"
        allowRemoteImages -> "default-src 'none'; img-src https:; style-src 'unsafe-inline';"
        hasInlineDataImages -> "default-src 'none'; img-src data:; style-src 'unsafe-inline';"
        else -> "default-src 'none'; style-src 'unsafe-inline';"
    }
    val darkReaderCss = if (useDarkReader) {
        """
        html { background: #1c1c1e; filter: invert(0.92) hue-rotate(180deg); }
        img, picture, video, svg { filter: invert(1) hue-rotate(180deg); }
        """.trimIndent()
    } else {
        ""
    }
    val wrappedHtml = remember(html, csp, useDarkReader) {
        """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <meta http-equiv="Content-Security-Policy" content="$csp">
            <style>
                body { font-family: sans-serif; color: #1c1c1e; background: #ffffff; margin: 12px; word-wrap: break-word; overflow-wrap: anywhere; line-height: 1.45; }
                img { max-width: 100%; height: auto; }
                table { max-width: 100% !important; width: auto !important; }
                a { color: #007aff; }
                $darkReaderCss
            </style>
        </head>
        <body>$html</body>
        </html>
        """.trimIndent()
    }

    AndroidView(
        modifier = modifier.height(measuredHeightDp.dp),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = false
                    javaScriptCanOpenWindowsAutomatically = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    domStorageEnabled = false
                    @Suppress("DEPRECATION")
                    saveFormData = false
                    @Suppress("DEPRECATION")
                    setGeolocationEnabled(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    loadsImagesAutomatically = allowRemoteImages
                    blockNetworkImage = !allowRemoteImages
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val url = request?.url?.toString()
                        return if (shouldAllowWebViewResource(url, currentAllowRemoteImages)) {
                            null
                        } else {
                            WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val uri = request?.url ?: return true
                        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
                        if (scheme == "http" || scheme == "https") {
                            if (!uri.host.isNullOrBlank()) {
                                runCatching {
                                    val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                        addCategory(Intent.CATEGORY_BROWSABLE)
                                    }
                                    context.startActivity(viewIntent)
                                }
                            }
                        } else if (scheme == "mailto") {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }
                        }
                        return true
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        val measureHeight = {
                            val h = view?.contentHeight ?: 0
                            if (h > 40) {
                                measuredHeightDp = h.coerceIn(80, 4000)
                            }
                        }
                        view?.postDelayed(measureHeight, 200)
                        view?.postDelayed(measureHeight, 800)
                    }
                }
                tag = "$allowRemoteImages:$useDarkReader:${wrappedHtml.hashCode()}"
                loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.settings.loadsImagesAutomatically = allowRemoteImages
            webView.settings.blockNetworkImage = !allowRemoteImages
            val tagKey = "$allowRemoteImages:$useDarkReader:${wrappedHtml.hashCode()}"
            if (webView.tag != tagKey) {
                webView.tag = tagKey
                webView.loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        }
    )
}

internal fun shouldAllowWebViewResource(url: String?, allowRemoteImages: Boolean): Boolean {
    if (url.isNullOrBlank()) return false
    if (url.equals("about:blank", ignoreCase = true)) return true
    if (url.startsWith("data:image/", ignoreCase = true)) return true
    if (!allowRemoteImages) return false
    val parsed = UrlValidator.validateHttpsUrl(url).getOrNull() ?: return false
    return runCatching {
        val addrs = InetAddress.getAllByName(parsed.host)
        addrs.isNotEmpty() && addrs.all { !UrlValidator.isPrivateOrReserved(it) }
    }.getOrDefault(false)
}
