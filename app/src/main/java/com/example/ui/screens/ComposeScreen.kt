package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AccountEntity
import com.example.ui.EmailViewModel
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.IOSGreen
import com.example.ui.theme.IOSSecondaryLabel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposeScreen(
    account: AccountEntity,
    initialRecipient: String = "",
    initialSubject: String = "",
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onEmailSent: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var recipient by remember { mutableStateOf(initialRecipient) }
    var subject by remember { mutableStateOf(initialSubject) }
    var body by remember { mutableStateOf("") }
    var encryptPgp by remember { mutableStateOf(false) }
    var signPgp by remember { mutableStateOf(true) }
    var isSending by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Neue E-Mail", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Abbrechen", tint = IOSBlue)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (recipient.isNotBlank() && subject.isNotBlank()) {
                                isSending = true
                                scope.launch {
                                    viewModel.sendMessage(
                                        accountId = account.id,
                                        recipient = recipient,
                                        subject = subject,
                                        body = body,
                                        signature = account.signature,
                                        encryptPgp = encryptPgp,
                                        signPgp = signPgp
                                    )
                                    isSending = false
                                    onEmailSent()
                                }
                            }
                        },
                        enabled = !isSending && recipient.isNotBlank()
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "Senden", tint = IOSBlue)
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
                onValueChange = { recipient = it },
                label = { Text("An (Empfänger)") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("Betreff") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            // PGP Security options toggles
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
                            Icon(Icons.Default.Lock, contentDescription = null, tint = IOSGreen, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("PGP Ende-zu-Ende Verschlüsselung", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Switch(
                            checked = encryptPgp,
                            onCheckedChange = { encryptPgp = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = IOSGreen)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = IOSBlue, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Mit PGP Schlüssel digital signieren", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Switch(
                            checked = signPgp,
                            onCheckedChange = { signPgp = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = IOSBlue)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Nachricht schreiben...") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                shape = RoundedCornerShape(12.dp)
            )

            // Preview custom signature
            if (account.signature.isNotBlank()) {
                Text(
                    text = "Signatur wird automatisch angehängt:\n${account.signature}",
                    fontSize = 12.sp,
                    color = IOSSecondaryLabel
                )
            }
        }
    }
}
