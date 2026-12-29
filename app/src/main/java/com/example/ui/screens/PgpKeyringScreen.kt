package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.EmailViewModel
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.IOSGreen
import com.example.ui.theme.IOSSecondaryLabel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PgpKeyringScreen(
    viewModel: EmailViewModel,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val keys by viewModel.pgpKeys.collectAsStateWithLifecycle(initialValue = emptyList())
    var showDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var keyNameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var publicKeyInput by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PGP Schlüsselring", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Zurück", tint = IOSBlue)
                    }
                },
                actions = {
                    IconButton(onClick = { showImportDialog = true }) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "Schlüssel importieren / QR", tint = IOSBlue)
                    }
                    IconButton(onClick = { showDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Schlüssel erstellen", tint = IOSBlue)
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
        ) {
            Text(
                text = "Ende-zu-Ende Verschlüsselung mit OpenPGP",
                fontSize = 13.sp,
                color = IOSSecondaryLabel
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (keys.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Keine PGP Schlüssel vorhanden.", color = IOSSecondaryLabel)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(keys) { key ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.VpnKey, contentDescription = null, tint = IOSGreen)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(key.keyName, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (key.isPrivate) IOSGreen.copy(alpha = 0.15f) else IOSBlue.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            if (key.isPrivate) "Privat & Öffentlich" else "Nur Öffentlich",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontSize = 11.sp,
                                            color = if (key.isPrivate) IOSGreen else IOSBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("E-Mail: ${key.email}", fontSize = 13.sp, color = IOSSecondaryLabel)
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = key.publicKey.take(80) + "...",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Neuen PGP Schlüssel generieren") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = keyNameInput,
                        onValueChange = { keyNameInput = it },
                        label = { Text("Name / Kennung") }
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("E-Mail-Adresse") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (keyNameInput.isNotBlank() && emailInput.isNotBlank()) {
                        scope.launch {
                            viewModel.generateNewPgpKey(keyNameInput, emailInput)
                            showDialog = false
                            keyNameInput = ""
                            emailInput = ""
                        }
                    }
                }) {
                    Text("Generieren")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Abbrechen")
                }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("PGP Schlüssel importieren / QR") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fügen Sie einen öffentlichen PGP-Schlüssel ein oder scannen Sie den QR-Code des Absenders.", fontSize = 13.sp, color = IOSSecondaryLabel)
                    OutlinedTextField(
                        value = keyNameInput,
                        onValueChange = { keyNameInput = it },
                        label = { Text("Kontakt Name") }
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("Kontakt E-Mail") }
                    )
                    OutlinedTextField(
                        value = publicKeyInput,
                        onValueChange = { publicKeyInput = it },
                        label = { Text("-----BEGIN PGP PUBLIC KEY BLOCK-----") },
                        maxLines = 4
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (keyNameInput.isNotBlank() && emailInput.isNotBlank() && publicKeyInput.isNotBlank()) {
                        scope.launch {
                            viewModel.importPgpKey(keyNameInput, emailInput, publicKeyInput)
                            showImportDialog = false
                            keyNameInput = ""
                            emailInput = ""
                            publicKeyInput = ""
                        }
                    }
                }) {
                    Text("Importieren")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Abbrechen")
                }
            }
        )
    }
}
