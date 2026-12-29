package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.EmailViewModel
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.IOSSecondaryLabel
import kotlinx.coroutines.launch

@Composable
fun AccountSetupScreen(viewModel: EmailViewModel, onAccountAdded: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var selectedProvider by remember { mutableStateOf("Gmail") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var imapHost by remember { mutableStateOf("imap.gmail.com") }
    var smtpHost by remember { mutableStateOf("smtp.gmail.com") }
    var signature by remember { mutableStateOf("--\nGesendet mit Mailis (100% Open Source)") }
    var isLoading by remember { mutableStateOf(false) }

    val providers = listOf(
        Triple("Gmail", "imap.gmail.com", "smtp.gmail.com"),
        Triple("Outlook", "outlook.office365.com", "smtp.office365.com"),
        Triple("GMX", "imap.gmx.net", "mail.gmx.net"),
        Triple("Web.de", "imap.web.de", "smtp.web.de"),
        Triple("iCloud", "imap.mail.me.com", "smtp.mail.me.com"),
        Triple("Benutzerdefiniert", "imap.example.com", "smtp.example.com")
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(32.dp))
        
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = "Sicherheit",
            tint = IOSBlue,
            modifier = Modifier.size(56.dp)
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Text(
            text = "Konto hinzufügen",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
        
        Text(
            text = "100% Open Source • Kein Tracking • Voll verschlüsselt",
            style = MaterialTheme.typography.bodyMedium,
            color = IOSSecondaryLabel
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "E-Mail-Anbieter wählen",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))

        providers.forEach { provider ->
            val isSelected = selectedProvider == provider.first
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable {
                        selectedProvider = provider.first
                        imapHost = provider.second
                        smtpHost = provider.third
                        if (email.isEmpty()) {
                            email = when (provider.first) {
                                "Gmail" -> "name@gmail.com"
                                "Outlook" -> "name@outlook.com"
                                "GMX" -> "name@gmx.de"
                                "Web.de" -> "name@web.de"
                                "iCloud" -> "name@icloud.com"
                                else -> "name@example.com"
                            }
                        }
                    },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isSelected) IOSBlue.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant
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
                        text = provider.first,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) IOSBlue else MaterialTheme.colorScheme.onSurface
                    )
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Ausgewählt", tint = IOSBlue)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("E-Mail-Adresse") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Passwort / App-Passwort") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = signature,
            onValueChange = { signature = it },
            label = { Text("Eigene E-Mail-Signatur") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            maxLines = 3
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = {
                if (email.isNotBlank()) {
                    isLoading = true
                    scope.launch {
                        val id = viewModel.addAccount(
                            providerName = selectedProvider,
                            email = email,
                            password = password,
                            imapHost = imapHost,
                            imapPort = 993,
                            smtpHost = smtpHost,
                            smtpPort = 465,
                            signature = signature
                        )
                        isLoading = false
                        onAccountAdded(id)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IOSBlue),
            enabled = !isLoading && email.isNotBlank()
        ) {
            if (isLoading) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
            } else {
                Text("Konto verbinden & Verschlüsselung einrichten", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
