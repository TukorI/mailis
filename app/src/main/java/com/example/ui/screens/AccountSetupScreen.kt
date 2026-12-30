package com.example.ui.screens

import android.util.Patterns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.EmailViewModel
import com.example.ui.OAuthUiState
import com.example.ui.PendingAccountSetup
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.ui.theme.MailisSwitch
import com.example.util.UrlValidator
import kotlinx.coroutines.launch

private data class MailProviderPreset(
    val name: String,
    val imapHost: String,
    val imapPort: Int = 993,
    val smtpHost: String,
    val smtpPort: Int
)

@Composable
fun AccountSetupScreen(viewModel: EmailViewModel, onAccountAdded: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val oauthState by viewModel.oauthState.collectAsStateWithLifecycle()
    val providers = remember {
        listOf(
            MailProviderPreset("Outlook", "outlook.office365.com", 993, "smtp.office365.com", 587),
            MailProviderPreset("GMX", "imap.gmx.net", 993, "mail.gmx.net", 465),
            MailProviderPreset("Gmail", "imap.gmail.com", 993, "smtp.gmail.com", 465),
            MailProviderPreset("iCloud", "imap.mail.me.com", 993, "smtp.mail.me.com", 587),
            MailProviderPreset("mailbox.org", "imap.mailbox.org", 993, "smtp.mailbox.org", 465),
            MailProviderPreset("Posteo", "posteo.de", 993, "posteo.de", 465),
            MailProviderPreset("Benutzerdefiniert", "", 993, "", 465)
        )
    }

    var selectedProvider by remember { mutableStateOf(providers.first()) }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var imapHost by remember { mutableStateOf(providers.first().imapHost) }
    var imapPortText by remember { mutableStateOf(providers.first().imapPort.toString()) }
    var smtpHost by remember { mutableStateOf(providers.first().smtpHost) }
    var smtpPortText by remember { mutableStateOf(providers.first().smtpPort.toString()) }
    var signature by remember { mutableStateOf("--\nGesendet mit Mailis") }
    var signatureEnabled by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var showLocalFallback by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(oauthState) {
        when (val st = oauthState) {
            is OAuthUiState.Completed -> {
                viewModel.clearOAuthState()
                onAccountAdded(st.accountId)
            }
            is OAuthUiState.Error -> {
                formError = st.message
                showLocalFallback = true
                viewModel.clearOAuthState()
            }
            else -> Unit
        }
    }

    fun submitAccount(skipAuth: Boolean) {
        val trimmedEmail = email.trim()
        val imapCheck = UrlValidator.validatePublicHost(imapHost)
        val smtpCheck = UrlValidator.validatePublicHost(smtpHost)
        val parsedImapPort = imapPortText.trim().toIntOrNull()
        val parsedSmtpPort = smtpPortText.trim().toIntOrNull()
        when {
            !Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches() -> {
                formError = "Bitte eine gültige E-Mail-Adresse eingeben."
                return
            }
            imapCheck.isFailure -> {
                formError = "IMAP-Server ungültig: ${imapCheck.exceptionOrNull()?.localizedMessage}"
                return
            }
            parsedImapPort == null || parsedImapPort !in 1..65535 -> {
                formError = "Bitte einen gültigen IMAP-Port eingeben (Standard: 993)."
                return
            }
            smtpCheck.isFailure -> {
                formError = "SMTP-Server ungültig: ${smtpCheck.exceptionOrNull()?.localizedMessage}"
                return
            }
            parsedSmtpPort == null || parsedSmtpPort !in 1..65535 -> {
                formError = "Bitte einen gültigen SMTP-Port eingeben (z. B. 465 oder 587)."
                return
            }
            !skipAuth && password.isBlank() -> {
                formError = "Bitte dein Passwort (oder App-Passwort) eingeben, damit Mailis sich wirklich anmelden kann."
                showLocalFallback = true
                return
            }
        }

        formError = null
        isLoading = true
        val pw = password
        scope.launch {
            val result = viewModel.addAccount(
                providerName = selectedProvider.name,
                displayName = displayName,
                email = trimmedEmail,
                password = if (skipAuth) "" else pw,
                imapHost = imapCheck.getOrThrow(),
                imapPort = parsedImapPort,
                smtpHost = smtpCheck.getOrThrow(),
                smtpPort = parsedSmtpPort,
                signature = signature,
                signatureEnabled = signatureEnabled,
                skipAuth = skipAuth
            )
            isLoading = false
            result.onSuccess { id ->
                password = ""
                onAccountAdded(id)
            }.onFailure { err ->
                formError = err.localizedMessage ?: "Anmeldung beim IMAP-Server fehlgeschlagen."
                showLocalFallback = true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        Icon(
            imageVector = Icons.Default.Mail,
            contentDescription = "Mailis",
            tint = MailisBlue,
            modifier = Modifier.size(52.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Konto hinzufügen",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )

        Text(
            text = "Echte IMAP-Anmeldung über TLS",
            style = MaterialTheme.typography.bodyMedium,
            color = MailisSecondaryLabel
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "E-Mail-Anbieter wählen",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))

        providers.forEach { provider ->
            val isSelected = selectedProvider.name == provider.name
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable {
                        selectedProvider = provider
                        imapHost = provider.imapHost
                        imapPortText = provider.imapPort.toString()
                        smtpHost = provider.smtpHost
                        smtpPortText = provider.smtpPort.toString()
                        formError = null
                        showLocalFallback = false
                    },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isSelected) MailisBlue.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = provider.name,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) MailisBlue else MaterialTheme.colorScheme.onSurface
                    )
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Ausgewählt", tint = MailisBlue)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Anzeigename (oben links sichtbar)") },
            placeholder = { Text("z. B. Max Mustermann") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("setup_display_name_input"),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = email,
            onValueChange = {
                email = it
                formError = null
            },
            label = { Text("E-Mail-Adresse") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("setup_email_input"),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )

        if (selectedProvider.name != "Outlook") {
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    formError = null
                },
                label = {
                    Text(
                        if (selectedProvider.name == "Gmail" || selectedProvider.name == "iCloud") {
                            "App-Passwort"
                        } else {
                            "Passwort / App-Passwort"
                        }
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                supportingText = {
                    Text(
                        if (selectedProvider.name == "Gmail" || selectedProvider.name == "iCloud") {
                            "App-Passwort erforderlich — wird geschützt im Android Keystore gespeichert."
                        } else {
                            "Geschützt im Android Keystore gespeichert."
                        }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_password_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
        }

        if (selectedProvider.name == "Benutzerdefiniert") {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = imapHost,
                    onValueChange = { imapHost = it },
                    label = { Text("IMAP-Server") },
                    placeholder = { Text("z. B. imap.mailbox.org") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("setup_imap_host_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = imapPortText,
                    onValueChange = { imapPortText = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Port") },
                    modifier = Modifier
                        .width(92.dp)
                        .testTag("setup_imap_port_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = smtpHost,
                    onValueChange = { smtpHost = it },
                    label = { Text("SMTP-Server") },
                    placeholder = { Text("z. B. smtp.mailbox.org") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("setup_smtp_host_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = smtpPortText,
                    onValueChange = { smtpPortText = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Port") },
                    modifier = Modifier
                        .width(92.dp)
                        .testTag("setup_smtp_port_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Signatur anhängen", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            MailisSwitch(
                checked = signatureEnabled,
                onCheckedChange = { signatureEnabled = it },
                modifier = Modifier.testTag("setup_signature_toggle")
            )
        }

        if (signatureEnabled) {
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = signature,
                onValueChange = { signature = it },
                label = { Text("E-Mail-Signatur") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_signature_input"),
                shape = RoundedCornerShape(12.dp),
                maxLines = 3
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        if (formError != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MailisRed.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    text = formError!!,
                    color = MailisRed,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        val isOAuthBusy = oauthState is OAuthUiState.WaitingForBrowser || oauthState is OAuthUiState.Exchanging
        if (selectedProvider.name == "Outlook") {
            Button(
                onClick = {
                    formError = null
                    viewModel.startMicrosoftOAuth(
                        context = context,
                        loginHint = email.trim().ifBlank { null },
                        targetAccountId = null,
                        setup = PendingAccountSetup(
                            providerName = selectedProvider.name,
                            displayName = displayName,
                            email = email.trim(),
                            imapHost = imapHost.trim(),
                            imapPort = imapPortText.trim().toIntOrNull() ?: 993,
                            smtpHost = smtpHost.trim(),
                            smtpPort = smtpPortText.trim().toIntOrNull() ?: 587,
                            signature = signature,
                            signatureEnabled = signatureEnabled
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("setup_microsoft_oauth_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MailisBlue),
                enabled = !isOAuthBusy && !isLoading
            ) {
                if (isOAuthBusy) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (oauthState is OAuthUiState.Exchanging) "Token wird geprüft…" else "Warte auf Browser…",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Text("Mit Microsoft anmelden (OAuth2)", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Button(
                onClick = { submitAccount(skipAuth = false) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("setup_submit_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MailisBlue),
                enabled = !isLoading && email.isNotBlank()
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Prüfe Anmeldung…", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text("Anmelden & Konto verbinden", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (showLocalFallback && !isLoading && !isOAuthBusy) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = { submitAccount(skipAuth = true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("setup_local_only_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Ohne Anmeldung nur lokal speichern", fontSize = 14.sp, color = MailisSecondaryLabel)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
