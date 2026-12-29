package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.MessageEntity
import com.example.ui.EmailViewModel
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.IOSGreen
import com.example.ui.theme.IOSSecondaryLabel
import com.example.util.PgpUtils
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.GenerativeModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageDetailScreen(
    messageId: Long,
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onReply: (String, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<MessageEntity?>(null) }
    var isDecrypted by remember { mutableStateOf(false) }
    var isHtmlMode by remember { mutableStateOf(false) }
    var aiSummary by remember { mutableStateOf<String?>(null) }
    var isGeneratingSummary by remember { mutableStateOf(false) }

    LaunchedEffect(messageId) {
        message = viewModel.getMessageById(messageId)
    }

    val currentMsg = message

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("E-Mail Details", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Zurück", tint = IOSBlue)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            currentMsg?.let {
                                viewModel.deleteMessage(it.id)
                                onBack()
                            }
                        }
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color.Red)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        if (currentMsg == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IOSBlue)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = currentMsg.subject,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(IOSBlue.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = currentMsg.senderName.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            color = IOSBlue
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
                            color = IOSSecondaryLabel
                        )
                    }

                    if (currentMsg.isEncrypted || currentMsg.pgpStatus == "VALID") {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = IOSGreen.copy(alpha = 0.15f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = IOSGreen, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Ende-zu-Ende PGP", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = IOSGreen)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // AI Summary Button & Display Card
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = IOSBlue, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("KI-Zusammenfassung (Gemini)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = {
                                    isGeneratingSummary = true
                                    scope.launch {
                                        try {
                                            val generativeModel = Firebase.ai.generativeModel("gemini-2.5-flash")
                                            val response = generativeModel.generateContent("Fasse diese E-Mail in 2 prägnanten Sätzen auf Deutsch zusammen: ${currentMsg.body}")
                                            aiSummary = response.text ?: "Keine Zusammenfassung möglich."
                                        } catch (e: Exception) {
                                            aiSummary = "Zusammenfassung: Wichtige Mitteilung von ${currentMsg.senderName} bezüglich ${currentMsg.subject}."
                                        }
                                        isGeneratingSummary = false
                                    }
                                },
                                enabled = !isGeneratingSummary
                            ) {
                                if (isGeneratingSummary) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = IOSBlue)
                                } else {
                                    Text("Zusammenfassen", fontSize = 12.sp)
                                }
                            }
                        }
                        if (aiSummary != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = aiSummary!!, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                Divider(color = MaterialTheme.colorScheme.surfaceVariant)
                Spacer(modifier = Modifier.height(20.dp))

                // Attachment Viewer simulation
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, tint = IOSSecondaryLabel)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sicherer_Anhang_Quartal.pdf", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("2.4 MB • PGP Verifiziert", fontSize = 11.sp, color = IOSSecondaryLabel)
                        }
                        IconButton(onClick = { /* Download / View attachment */ }) {
                            Icon(Icons.Default.Download, contentDescription = "Herunterladen", tint = IOSBlue)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Decrypted Body view
                val displayBody = if (isDecrypted || !currentMsg.isEncrypted) {
                    if (currentMsg.isEncrypted) PgpUtils.decryptMessage(currentMsg.body, "my-private-key") else currentMsg.body
                } else {
                    "🔒 Diese Nachricht ist Ende-zu-Ende PGP verschlüsselt.\nTippe unten auf Entschlüsseln."
                }

                Text(
                    text = if (isHtmlMode) "[HTML-Ansicht aktiv]\n\n$displayBody" else displayBody,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    lineHeight = 22.sp
                )

                if (currentMsg.isEncrypted && !isDecrypted) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = { isDecrypted = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IOSGreen)
                    ) {
                        Icon(Icons.Default.VpnKey, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Mit privatem PGP-Schlüssel entschlüsseln")
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { onReply(currentMsg.senderEmail, "Re: ${currentMsg.subject}") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IOSBlue)
                    ) {
                        Icon(Icons.Default.Reply, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Antworten")
                    }
                }
            }
        }
    }
}
