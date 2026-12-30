package com.example.ui.screens

import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.EmailViewModel
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.util.KeyLookupResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PgpKeyringScreen(
    viewModel: EmailViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keys by viewModel.pgpKeys.collectAsStateWithLifecycle()

    var showCreateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showKeyserverDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }

    var keyNameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var publicKeyInput by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf<String?>(null) }

    var lookupEmail by remember { mutableStateOf("") }
    var lookupLoading by remember { mutableStateOf(false) }
    var lookupError by remember { mutableStateOf<String?>(null) }
    var lookupResult by remember { mutableStateOf<KeyLookupResult?>(null) }

    var backupPassphrase by remember { mutableStateOf("") }
    var pendingBackupText by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pgp-keys")
    ) { uri ->
        val content = pendingBackupText ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Datei konnte nicht geöffnet werden.")
            }
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    statusMessage = "Verschlüsseltes Backup erfolgreich gespeichert."
                    statusIsError = false
                } else {
                    statusMessage = result.exceptionOrNull()?.localizedMessage ?: "Export fehlgeschlagen."
                    statusIsError = true
                }
                pendingBackupText = null
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val maxBytes = 2 * 1024 * 1024
            val readResult = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val read = stream.read(buf)
                        if (read <= 0) break
                        total += read
                        require(total <= maxBytes) { "Backup-Datei überschreitet das 2-MB-Limit." }
                        out.write(buf, 0, read)
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                } ?: error("Backup-Datei konnte nicht geöffnet werden.")
            }
            withContext(Dispatchers.Main) {
                readResult.onSuccess { text ->
                    if (text.isNotBlank()) {
                        pendingBackupText = text
                        backupPassphrase = ""
                        showRestoreDialog = true
                    } else {
                        statusMessage = "Backup-Datei ist leer."
                        statusIsError = true
                    }
                }.onFailure { err ->
                    statusMessage = err.localizedMessage ?: "Backup-Datei konnte nicht gelesen werden."
                    statusIsError = true
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PGP Schlüsselring", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("pgp_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück", tint = MailisBlue)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            lookupError = null
                            lookupResult = null
                            showKeyserverDialog = true
                        },
                        modifier = Modifier.testTag("pgp_keyserver_button")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = "Keyserver / WKD", tint = MailisBlue)
                    }
                    IconButton(
                        onClick = {
                            keyNameInput = ""
                            emailInput = ""
                            publicKeyInput = ""
                            dialogError = null
                            showImportDialog = true
                        },
                        modifier = Modifier.testTag("pgp_import_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "Schlüssel importieren", tint = MailisBlue)
                    }
                    IconButton(
                        onClick = {
                            keyNameInput = ""
                            emailInput = ""
                            dialogError = null
                            showCreateDialog = true
                        },
                        modifier = Modifier.testTag("pgp_create_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Schlüssel erstellen", tint = MailisBlue)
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Backup & Restore Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        backupPassphrase = ""
                        showExportDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pgp_backup_export_button"),
                    shape = RoundedCornerShape(10.dp),
                    enabled = keys.isNotEmpty()
                ) {
                    Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Backup (.asc)", fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pgp_backup_import_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restore (.asc)", fontSize = 13.sp)
                }
            }

            if (statusMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = (if (statusIsError) MailisRed else MailisGreen).copy(alpha = 0.14f)
                ) {
                    Text(
                        text = statusMessage!!,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        fontSize = 13.sp,
                        color = if (statusIsError) MailisRed else MailisGreen
                    )
                }
            }

            Text(
                text = "OpenPGP Schlüsselring (AES-256-GCM geschützt im Android Keystore)",
                fontSize = 12.sp,
                color = MailisSecondaryLabel
            )

            if (keys.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Keine PGP-Schlüssel vorhanden.", color = MailisSecondaryLabel)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(keys, key = { it.id }) { key ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.VpnKey, contentDescription = null, tint = if (key.isPrivate) MailisGreen else MailisBlue)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(key.keyName, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                    IconButton(
                                        onClick = { scope.launch { viewModel.deleteKey(key.id) } }
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Schlüssel löschen", tint = MailisRed.copy(alpha = 0.8f))
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = (if (key.isPrivate) MailisGreen else MailisBlue).copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            if (key.isPrivate) "Privat & Öffentlich" else "Öffentlich",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontSize = 11.sp,
                                            color = if (key.isPrivate) MailisGreen else MailisBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MailisOrange.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            key.source,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontSize = 11.sp,
                                            color = MailisOrange,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("E-Mail: ${key.email}", fontSize = 13.sp, color = MailisSecondaryLabel)
                                if (!key.fingerprint.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Fingerprint: ${key.fingerprint.take(24)}…",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                keyNameInput = ""
                emailInput = ""
                dialogError = null
            },
            title = { Text("Neuen PGP-Schlüssel generieren") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = keyNameInput,
                        onValueChange = {
                            keyNameInput = it
                            dialogError = null
                        },
                        label = { Text("Name / Kennung") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = {
                            emailInput = it
                            dialogError = null
                        },
                        label = { Text("E-Mail-Adresse") },
                        singleLine = true
                    )
                    if (dialogError != null) {
                        Text(dialogError!!, fontSize = 12.sp, color = MailisRed)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmedEmail = emailInput.trim()
                    when {
                        keyNameInput.isBlank() -> dialogError = "Bitte einen Namen eingeben."
                        !Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches() ->
                            dialogError = "Bitte eine gültige E-Mail-Adresse eingeben."
                        else -> scope.launch {
                            viewModel.generateNewPgpKey(keyNameInput, trimmedEmail)
                            showCreateDialog = false
                            keyNameInput = ""
                            emailInput = ""
                            dialogError = null
                        }
                    }
                }) { Text("Generieren", color = MailisBlue) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreateDialog = false
                    keyNameInput = ""
                    emailInput = ""
                    dialogError = null
                }) { Text("Abbrechen") }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = {
                showImportDialog = false
                keyNameInput = ""
                emailInput = ""
                publicKeyInput = ""
                dialogError = null
            },
            title = { Text("PGP-Schlüssel importieren") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Fügen Sie einen öffentlichen PGP-Schlüsselblock ein.",
                        fontSize = 13.sp,
                        color = MailisSecondaryLabel
                    )
                    OutlinedTextField(
                        value = keyNameInput,
                        onValueChange = {
                            keyNameInput = it
                            dialogError = null
                        },
                        label = { Text("Kontakt Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = {
                            emailInput = it
                            dialogError = null
                        },
                        label = { Text("Kontakt E-Mail") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = publicKeyInput,
                        onValueChange = {
                            publicKeyInput = it
                            dialogError = null
                        },
                        label = { Text("-----BEGIN PGP PUBLIC KEY BLOCK-----") },
                        maxLines = 4
                    )
                    if (dialogError != null) {
                        Text(dialogError!!, fontSize = 12.sp, color = MailisRed)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmedEmail = emailInput.trim()
                    val trimmedKey = publicKeyInput.trim()
                    when {
                        keyNameInput.isBlank() -> dialogError = "Bitte einen Kontaktnamen eingeben."
                        !Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches() ->
                            dialogError = "Bitte eine gültige E-Mail-Adresse eingeben."
                        !trimmedKey.contains("-----BEGIN PGP PUBLIC KEY BLOCK-----") ||
                            !trimmedKey.contains("-----END PGP PUBLIC KEY BLOCK-----") ->
                            dialogError = "Ungültiger PGP-Public-Key-Block (Header/Footer fehlt)."
                        else -> scope.launch {
                            viewModel.importPgpKey(keyNameInput, trimmedEmail, trimmedKey, source = "IMPORTED")
                            showImportDialog = false
                            keyNameInput = ""
                            emailInput = ""
                            publicKeyInput = ""
                            dialogError = null
                        }
                    }
                }) { Text("Importieren", color = MailisBlue) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportDialog = false
                    keyNameInput = ""
                    emailInput = ""
                    publicKeyInput = ""
                    dialogError = null
                }) { Text("Abbrechen") }
            }
        )
    }

    if (showKeyserverDialog) {
        AlertDialog(
            onDismissRequest = { showKeyserverDialog = false },
            title = { Text("Keyserver & WKD Suche") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Sucht automatisch auf keys.openpgp.org und per Web Key Directory (WKD) der Domain.",
                        fontSize = 12.sp,
                        color = MailisSecondaryLabel
                    )
                    OutlinedTextField(
                        value = lookupEmail,
                        onValueChange = { lookupEmail = it },
                        label = { Text("E-Mail-Adresse") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            lookupLoading = true
                            lookupError = null
                            lookupResult = null
                            scope.launch {
                                viewModel.lookupKeyOnServer(lookupEmail)
                                    .onSuccess { lookupResult = it }
                                    .onFailure { lookupError = it.localizedMessage ?: "Suche fehlgeschlagen" }
                                lookupLoading = false
                            }
                        },
                        enabled = !lookupLoading && Patterns.EMAIL_ADDRESS.matcher(lookupEmail.trim()).matches(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (lookupLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text("Schlüssel abrufen")
                    }
                    if (lookupError != null) {
                        Text(lookupError!!, fontSize = 12.sp, color = MailisRed)
                    }
                    if (lookupResult != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MailisGreen.copy(alpha = 0.14f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Gefunden via ${lookupResult!!.source}", color = MailisGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text(lookupResult!!.fingerprint.take(24) + "…", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (lookupResult != null) {
                    TextButton(onClick = {
                        val res = lookupResult!!
                        scope.launch {
                            viewModel.importPgpKey(
                                name = res.email.substringBefore("@"),
                                email = res.email,
                                publicKey = res.armoredPublicKey,
                                source = res.source,
                                fingerprint = res.fingerprint
                            )
                            statusMessage = "Schlüssel für ${res.email} via ${res.source} importiert."
                            statusIsError = false
                            showKeyserverDialog = false
                        }
                    }) { Text("Importieren", color = MailisBlue) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeyserverDialog = false }) { Text("Schließen") }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = {
                backupPassphrase = ""
                showExportDialog = false
            },
            title = { Text("Verschlüsseltes Schlüssel-Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Schlüsselring wird mit PBKDF2-SHA256 & AES-256-GCM verschlüsselt als .asc gespeichert.",
                        fontSize = 12.sp,
                        color = MailisSecondaryLabel
                    )
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text("Backup-Passwort (mind. 6 Zeichen)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = backupPassphrase.length >= 6,
                    onClick = {
                        val pw = backupPassphrase
                        backupPassphrase = ""
                        scope.launch {
                            viewModel.exportEncryptedBackup(pw)
                                .onSuccess { armored ->
                                    pendingBackupText = armored
                                    showExportDialog = false
                                    exportLauncher.launch("mailis-pgp-backup.asc")
                                }
                                .onFailure { err ->
                                    statusMessage = err.localizedMessage ?: "Export fehlgeschlagen."
                                    statusIsError = true
                                    showExportDialog = false
                                }
                        }
                    }
                ) { Text("Exportieren", color = MailisBlue) }
            },
            dismissButton = {
                TextButton(onClick = {
                    backupPassphrase = ""
                    showExportDialog = false
                }) { Text("Abbrechen") }
            }
        )
    }

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = {
                backupPassphrase = ""
                pendingBackupText = null
                showRestoreDialog = false
            },
            title = { Text("Backup entschlüsseln") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Geben Sie das Passwort der .asc-Backup-Datei ein, um die Schlüssel wiederherzustellen.",
                        fontSize = 12.sp,
                        color = MailisSecondaryLabel
                    )
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text("Backup-Passwort") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = backupPassphrase.isNotBlank() && pendingBackupText != null,
                    onClick = {
                        val raw = pendingBackupText ?: return@TextButton
                        val pw = backupPassphrase
                        backupPassphrase = ""
                        scope.launch {
                            viewModel.importEncryptedBackup(raw, pw)
                                .onSuccess { count ->
                                    statusMessage = if (count > 0) {
                                        "$count PGP-Schlüssel erfolgreich wiederhergestellt."
                                    } else {
                                        "Alle Schlüssel im Backup sind bereits vorhanden."
                                    }
                                    statusIsError = false
                                }
                                .onFailure {
                                    statusMessage = "Falsches Passwort oder ungültiges Backup-Format."
                                    statusIsError = true
                                }
                            pendingBackupText = null
                            showRestoreDialog = false
                        }
                    }
                ) { Text("Wiederherstellen", color = MailisBlue) }
            },
            dismissButton = {
                TextButton(onClick = {
                    backupPassphrase = ""
                    pendingBackupText = null
                    showRestoreDialog = false
                }) { Text("Abbrechen") }
            }
        )
    }
}
