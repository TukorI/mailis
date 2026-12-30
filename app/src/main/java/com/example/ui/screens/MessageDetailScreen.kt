package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VpnKey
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AttachmentItem
import com.example.data.MessageEntity
import com.example.ui.EmailViewModel
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.util.MarkdownFormatter
import com.example.util.PgpUtils
import com.example.util.RealImapClient
import com.example.util.TranslatorClient
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageDetailScreen(
    messageId: Long,
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onReply: (Long, String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<MessageEntity?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isDecrypted by remember { mutableStateOf(false) }
    var isLocalUnlocked by remember { mutableStateOf(false) }
    var attachmentError by remember { mutableStateOf<String?>(null) }

    var selectedLang by remember { mutableStateOf("de") }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var isTranslating by remember { mutableStateOf(false) }

    LaunchedEffect(messageId) {
        isLoading = true
        isDecrypted = false
        isLocalUnlocked = false
        translatedText = null
        translationError = null
        attachmentError = null
        val loaded = viewModel.getMessageById(messageId)
        message = loaded
        isLoading = false
        if (loaded != null && loaded.bodyHtml.isNullOrBlank()) {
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
                title = { Text("E-Mail Details", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück", tint = MailisBlue)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                currentMsg?.let {
                                    viewModel.deleteMessage(it.id)
                                    onBack()
                                }
                            }
                        },
                        modifier = Modifier.testTag("detail_delete_button")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = MailisRed)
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
                        text = "Nachricht nicht gefunden oder wurde gelöscht.",
                        color = MailisSecondaryLabel,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            val isExpired = currentMsg.expiresAt != null && System.currentTimeMillis() > currentMsg.expiresAt
            val attachments = remember(currentMsg.attachmentName) {
                AttachmentItem.decodeList(currentMsg.attachmentName)
            }
            val dateFormatter = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY) }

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
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MailisBlue.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = currentMsg.senderName.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            color = MailisBlue
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentMsg.senderName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "An: ${currentMsg.recipient}",
                            fontSize = 12.sp,
                            color = MailisSecondaryLabel
                        )
                    }

                    if (currentMsg.isEncrypted || currentMsg.pgpStatus == "VALID" || currentMsg.pgpStatus == "ENCRYPTED") {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MailisGreen.copy(alpha = 0.15f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MailisGreen, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (currentMsg.isEncrypted) "PGP Verschlüsselt" else "PGP Signiert",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MailisGreen
                                )
                            }
                        }
                    }
                }

                // Expiry Badge
                if (currentMsg.expiresAt != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isExpired) MailisRed.copy(alpha = 0.15f) else MailisOrange.copy(alpha = 0.15f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Timer,
                                contentDescription = null,
                                tint = if (isExpired) MailisRed else MailisOrange,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isExpired) {
                                    "Diese Nachricht ist abgelaufen (${dateFormatter.format(Date(currentMsg.expiresAt))})."
                                } else {
                                    "Läuft ab am ${dateFormatter.format(Date(currentMsg.expiresAt))}"
                                },
                                fontSize = 12.sp,
                                color = if (isExpired) MailisRed else MailisOrange,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Read Receipt Banner
                if (currentMsg.requestReadReceipt && currentMsg.folder == "INBOX") {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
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
                                    text = if (currentMsg.readReceiptConfirmed) {
                                        "Lesebestätigung gesendet"
                                    } else {
                                        "Absender bittet um Lesebestätigung"
                                    },
                                    fontSize = 13.sp
                                )
                            }
                            if (!currentMsg.readReceiptConfirmed) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            val account = accounts.find { it.id == currentMsg.accountId } ?: accounts.firstOrNull()
                                            viewModel.confirmReadReceipt(currentMsg, account)
                                            message = currentMsg.copy(readReceiptConfirmed = true)
                                        }
                                    }
                                ) {
                                    Text("Senden", color = MailisBlue, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Real Attachments List (no hardcoded fake PDF!)
                if (attachments.isNotEmpty()) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Anhänge (${attachments.size})", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            attachments.forEach { file ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            attachmentError = null
                                            val uri = runCatching { Uri.parse(file.uriString) }.getOrNull()
                                            if (uri == null || uri.scheme != "content") {
                                                attachmentError = "Anhang kann aus Sicherheitsgründen nicht direkt geöffnet werden."
                                                return@clickable
                                            }
                                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(uri, file.mimeType.ifBlank { "*/*" })
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching {
                                                context.startActivity(viewIntent)
                                            }.onFailure {
                                                attachmentError = "Keine App zum Öffnen oder fehlende Dateiberechtigung."
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.AttachFile, contentDescription = "Anhang öffnen", tint = MailisBlue, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(file.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        Text("${file.formattedSize()} • ${file.mimeType}", fontSize = 11.sp, color = MailisSecondaryLabel)
                                    }
                                }
                            }
                            if (attachmentError != null) {
                                Text(attachmentError!!, fontSize = 12.sp, color = MailisRed)
                            }
                        }
                    }
                }

                // Local Protection Gate or Expired Gate
                if (isExpired) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Timer, contentDescription = null, tint = MailisRed, modifier = Modifier.size(36.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Inhalt wegen Verfallsdatum ausgeblendet.", fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else if (currentMsg.isLocalProtected && !isLocalUnlocked) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = MailisOrange, modifier = Modifier.size(36.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Lokaler Leseschutz aktiv", fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { isLocalUnlocked = true },
                                colors = ButtonDefaults.buttonColors(containerColor = MailisOrange)
                            ) {
                                Text("Nachricht anzeigen")
                            }
                        }
                    }
                } else {
                    val hasHtml = !currentMsg.isEncrypted && !currentMsg.bodyHtml.isNullOrBlank()
                    var showPlainText by remember(currentMsg.id) { mutableStateOf(false) }
                    var allowRemoteImages by remember(currentMsg.id) { mutableStateOf(false) }

                    val plainBody = if (isDecrypted || !currentMsg.isEncrypted) {
                        val raw = if (currentMsg.isEncrypted) PgpUtils.decryptMessage(currentMsg.body, "local-key") else currentMsg.body
                        RealImapClient.cleanPlainText(raw)
                    } else {
                        "Diese Nachricht ist Ende-zu-Ende PGP verschlüsselt.\nTippen Sie unten auf Entschlüsseln."
                    }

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
                                            text = "Externe Bilder aus Datenschutzgründen blockiert",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    TextButton(
                                        onClick = { allowRemoteImages = true },
                                        modifier = Modifier.testTag("detail_load_images_button")
                                    ) {
                                        Text("Bilder laden", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MailisBlue)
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
                                    text = if (showPlainText) "HTML-Ansicht" else "Nur-Text-Ansicht",
                                    fontSize = 12.sp,
                                    color = MailisBlue
                                )
                            }
                        }
                    }

                    if (hasHtml && !showPlainText) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            SafeEmailHtmlView(
                                html = currentMsg.bodyHtml.orEmpty(),
                                allowRemoteImages = allowRemoteImages,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        // Markdown / cleaned plain-text rendered body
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

                    if (currentMsg.isEncrypted && !isDecrypted) {
                        Button(
                            onClick = { isDecrypted = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MailisGreen)
                        ) {
                            Icon(Icons.Default.VpnKey, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Mit privatem PGP-Schlüssel entschlüsseln")
                        }
                    }

                    // Show In-App Translator only when a custom self-hosted LibreTranslate server is configured
                    val hasCustomTranslator = settings.translatorEndpoint.isNotBlank() &&
                        !settings.translatorEndpoint.equals("https://libretranslate.com/translate", ignoreCase = true)
                    if (hasCustomTranslator) Card(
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
                                Text("Übersetzer (LibreTranslate / Open Source)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TranslatorClient.supportedLanguages.forEach { lang ->
                                    FilterChip(
                                        selected = selectedLang == lang.code,
                                        onClick = { selectedLang = lang.code },
                                        label = { Text(lang.label, fontSize = 12.sp) }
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
                                            .onFailure { translationError = it.localizedMessage ?: "Übersetzung fehlgeschlagen" }
                                        isTranslating = false
                                    }
                                },
                                enabled = !isTranslating && (!currentMsg.isEncrypted || isDecrypted),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("detail_translate_button")
                            ) {
                                if (isTranslating) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MailisBlue)
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("In gewählte Sprache übersetzen")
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

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        val replySubject = if (currentMsg.subject.startsWith("Re:", ignoreCase = true)) {
                            currentMsg.subject
                        } else {
                            "Re: ${currentMsg.subject}"
                        }
                        onReply(currentMsg.accountId, currentMsg.senderEmail, replySubject)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_reply_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MailisBlue)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Antworten")
                }
            }
        }
    }
}

@Composable
private fun SafeEmailHtmlView(
    html: String,
    allowRemoteImages: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var measuredHeightDp by remember(html, allowRemoteImages) { mutableStateOf(460) }
    val csp = if (allowRemoteImages) {
        "default-src 'none'; img-src https:; style-src 'unsafe-inline';"
    } else {
        "default-src 'none'; style-src 'unsafe-inline';"
    }
    val wrappedHtml = remember(html, csp) {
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
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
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
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val uri = request?.url ?: return true
                        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
                        if (scheme == "http" || scheme == "https" || scheme == "mailto") {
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
                            if (h > 100) {
                                measuredHeightDp = h.coerceIn(220, 2600)
                            }
                        }
                        view?.postDelayed(measureHeight, 200)
                        view?.postDelayed(measureHeight, 800)
                    }
                }
                tag = "$allowRemoteImages:${wrappedHtml.hashCode()}"
                loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.settings.loadsImagesAutomatically = allowRemoteImages
            webView.settings.blockNetworkImage = !allowRemoteImages
            val tagKey = "$allowRemoteImages:${wrappedHtml.hashCode()}"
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
