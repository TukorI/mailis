package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.MarkAsUnread
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import java.text.SimpleDateFormat
import java.util.Date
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AttachmentItem
import com.example.data.MessageEntity
import com.example.ui.EmailViewModel
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.util.MarkdownFormatter
import com.example.util.RealImapClient
import com.example.util.TranslatorClient
import com.example.util.UrlValidator
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageDetailScreen(
    messageId: Long,
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onReply: (Long, String, String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<MessageEntity?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isDeleting by remember { mutableStateOf(false) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var isSendingReceipt by remember { mutableStateOf(false) }
    var receiptError by remember { mutableStateOf<String?>(null) }

    var selectedLang by remember { mutableStateOf("de") }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var isTranslating by remember { mutableStateOf(false) }

    LaunchedEffect(messageId) {
        isLoading = true
        translatedText = null
        translationError = null
        attachmentError = null
        receiptError = null
        val loaded = viewModel.getMessageById(messageId)
        message = loaded
        isLoading = false
        if (loaded != null && loaded.body.isBlank() && loaded.bodyHtml.isNullOrBlank()) {
            val upgraded = viewModel.ensureFullMessage(loaded)
            if (upgraded != loaded) {
                message = upgraded
            }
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
            val attachments = remember(currentMsg.attachmentName, defaultAttachmentName) {
                AttachmentItem.decodeList(currentMsg.attachmentName, defaultAttachmentName)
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MailisBlue.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = currentMsg.senderName.ifBlank { currentMsg.senderEmail }.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            color = MailisBlue
                        )
                    }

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
                                                val account = accounts.find { it.id == currentMsg.accountId } ?: accounts.firstOrNull()
                                                viewModel.confirmReadReceipt(currentMsg, account)
                                                    .onSuccess {
                                                        message = currentMsg.copy(readReceiptConfirmed = true)
                                                    }
                                                    .onFailure { err ->
                                                        receiptError = err.localizedMessage ?: context.getString(R.string.detail_receipt_failed)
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(stringResource(R.string.detail_attachments_count, attachments.size), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            attachments.forEach { file ->
                                val hasLocalUri = file.uriString.isNotBlank()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(
                                            if (hasLocalUri) {
                                                Modifier.clickable {
                                                    attachmentError = null
                                                    val uri = runCatching { Uri.parse(file.uriString) }.getOrNull()
                                                    if (uri == null ||
                                                        !uri.scheme.equals("content", ignoreCase = true) ||
                                                        uri.authority.orEmpty().startsWith(context.packageName, ignoreCase = true)
                                                    ) {
                                                        attachmentError = context.getString(R.string.detail_attachment_unsafe)
                                                        return@clickable
                                                    }
                                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(uri, file.mimeType.ifBlank { "*/*" })
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    runCatching {
                                                        context.startActivity(viewIntent)
                                                    }.onFailure {
                                                        attachmentError = context.getString(R.string.detail_attachment_no_app)
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .padding(horizontal = 4.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.AttachFile,
                                        contentDescription = stringResource(R.string.detail_open_attachment),
                                        tint = if (hasLocalUri) MailisBlue else MailisSecondaryLabel,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(file.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        val subtitle = if (hasLocalUri) {
                                            "${file.formattedSize(context)} • ${file.mimeType}"
                                        } else {
                                            "${file.formattedSize(context)} • ${stringResource(R.string.detail_attachment_server_only)}"
                                        }
                                        Text(subtitle, fontSize = 11.sp, color = MailisSecondaryLabel)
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
                var showPlainText by remember(currentMsg.id) { mutableStateOf(false) }
                var allowRemoteImages by remember(currentMsg.id) { mutableStateOf(false) }
                val plainBody = remember(currentMsg.body) { RealImapClient.cleanPlainText(currentMsg.body) }

                if (hasHtml) {
                    val html = currentMsg.bodyHtml.orEmpty()
                    val hasRemoteImages = remember(html) {
                        Regex("(?i)(<img[^>]+src\\s*=\\s*[\"']?https?://|url\\s*\\(\\s*[\"']?https?://)").containsMatchIn(html)
                    }
                    if (hasRemoteImages && !allowRemoteImages && !showPlainText) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MailisBlue.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Image, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = stringResource(R.string.detail_images_blocked),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                TextButton(
                                    onClick = { allowRemoteImages = true },
                                    modifier = Modifier.testTag("detail_load_images_button")
                                ) {
                                    Text(stringResource(R.string.detail_load_images), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MailisBlue)
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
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

                val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                if (hasHtml && !showPlainText) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.White
                        )
                    ) {
                        SafeEmailHtmlView(
                            html = currentMsg.bodyHtml.orEmpty(),
                            allowRemoteImages = allowRemoteImages,
                            isDarkTheme = isDarkTheme,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    val annotatedBody = remember(plainBody) {
                        MarkdownFormatter.parseToAnnotatedString(
                            markdown = plainBody,
                            linkColor = MailisBlue,
                            codeBg = Color.Gray.copy(alpha = 0.2f)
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
                                            .onFailure { translationError = it.localizedMessage ?: context.getString(R.string.detail_translate_failed) }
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

                val replyTarget = remember(currentMsg.folder, currentMsg.senderEmail, currentMsg.recipient) {
                    val raw = if (currentMsg.folder == "SENT") currentMsg.recipient else currentMsg.senderEmail
                    extractEmailAddress(raw)
                }

                if (replyTarget.contains("@")) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            val replySubject = if (currentMsg.subject.startsWith("Re:", ignoreCase = true)) {
                                currentMsg.subject
                            } else {
                                "Re: ${currentMsg.subject}"
                            }
                            val dateStr = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                                .format(Date(currentMsg.timestamp))
                            val quoteHeader = "\n\n\n--- Ursprüngliche Nachricht ---\n" +
                                "Von: ${currentMsg.senderName.ifBlank { currentMsg.senderEmail }} <${currentMsg.senderEmail}>\n" +
                                "Datum: $dateStr\n" +
                                "Betreff: ${currentMsg.subject}\n\n"
                            val quoteBody = currentMsg.body.trim().lines().joinToString("\n") { line -> "> $line" }
                            val fullQuote = quoteHeader + quoteBody
                            onReply(currentMsg.accountId, replyTarget, replySubject, fullQuote)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_reply_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MailisBlue)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            stringResource(
                                if (currentMsg.folder == "SENT") R.string.detail_write_again else R.string.detail_reply
                            )
                        )
                    }
                }
            }
        }
    }
}

private fun extractEmailAddress(raw: String): String {
    val trimmed = raw.trim()
    val angle = Regex("<([^>]+)>").find(trimmed)?.groupValues?.getOrNull(1)
    return (angle ?: trimmed).trim()
}

@Composable
private fun SafeEmailHtmlView(
    html: String,
    allowRemoteImages: Boolean,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentAllowRemoteImages by rememberUpdatedState(allowRemoteImages)
    var measuredHeightDp by remember(html, allowRemoteImages, isDarkTheme) { mutableStateOf(240) }
    val csp = if (allowRemoteImages) {
        "default-src 'none'; img-src https:; style-src 'unsafe-inline';"
    } else {
        "default-src 'none'; style-src 'unsafe-inline';"
    }
    val textColor = if (isDarkTheme) "#f2f2f7" else "#1c1c1e"
    val bgColor = if (isDarkTheme) "#1c1c1e" else "#ffffff"
    val linkHex = if (isDarkTheme) "#4da3ff" else "#007aff"
    val wrappedHtml = remember(html, csp, textColor, bgColor, linkHex) {
        """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <meta http-equiv="Content-Security-Policy" content="$csp">
            <style>
                body { font-family: sans-serif; color: $textColor; background: $bgColor; margin: 12px; word-wrap: break-word; overflow-wrap: anywhere; line-height: 1.45; }
                img { max-width: 100%; height: auto; }
                table { max-width: 100% !important; width: auto !important; }
                a { color: $linkHex; }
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
                tag = "$allowRemoteImages:$isDarkTheme:${wrappedHtml.hashCode()}"
                loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.settings.loadsImagesAutomatically = allowRemoteImages
            webView.settings.blockNetworkImage = !allowRemoteImages
            val tagKey = "$allowRemoteImages:$isDarkTheme:${wrappedHtml.hashCode()}"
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
    if (!allowRemoteImages) return false
    val parsed = UrlValidator.validateHttpsUrl(url).getOrNull() ?: return false
    return runCatching {
        val addrs = InetAddress.getAllByName(parsed.host)
        addrs.isNotEmpty() && addrs.all { !UrlValidator.isPrivateOrReserved(it) }
    }.getOrDefault(false)
}
