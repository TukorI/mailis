package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AccountEntity
import com.example.ui.EmailViewModel
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.IOSGreen
import com.example.ui.theme.IOSSecondaryLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    account: AccountEntity,
    viewModel: EmailViewModel,
    onBack: () -> Unit
) {
    val isDarkMode by viewModel.isDarkMode.collectAsState()
    val isBiometricLocked by viewModel.isBiometricLocked.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen & Push", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Zurück", tint = IOSBlue)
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Push Notification Privacy Notice Card (UnifiedPush / Alternative Providers)
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Notifications, contentDescription = null, tint = IOSBlue, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Push-Benachrichtigungen & Datenschutz", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Text(
                        text = "Mailis setzt primär auf datenschutzfreundliche und dezentrale Push-Dienste wie UnifiedPush (z.B. ntfy, NextPush, microG), um Sie völlig unabhängig von Google Play Services zu benachrichtigen.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Google FCM wird optional unterstützt, jedoch werden alternative, Open-Source-Push-Anbieter klar priorisiert, um jegliches Tracking zu verhindern.",
                        fontSize = 12.sp,
                        color = IOSSecondaryLabel
                    )
                }
            }

            // Security & Biometric Lock Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, tint = IOSBlue, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Biometrischer App-Lock", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("App per Fingerabdruck schützen", fontSize = 12.sp, color = IOSSecondaryLabel)
                            }
                        }
                        Switch(
                            checked = isBiometricLocked,
                            onCheckedChange = { viewModel.setBiometricLocked(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = IOSBlue)
                        )
                    }

                    Divider(color = MaterialTheme.colorScheme.surfaceVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DarkMode, contentDescription = null, tint = IOSBlue, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Dunkelmodus erzwingen", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("iOS Cupertino Dark Mode", fontSize = 12.sp, color = IOSSecondaryLabel)
                            }
                        }
                        Switch(
                            checked = isDarkMode,
                            onCheckedChange = { viewModel.toggleDarkMode(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = IOSBlue)
                        )
                    }
                }
            }

            // Open Source & Privacy Guarantee Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Code, contentDescription = null, tint = IOSBlue, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("100% Open Source & Kein Tracking", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Text(
                        text = "Vollständig auditierbarer Code. Keine Werbung, keine Analytik und 100% lokale PGP-Verschlüsselung.",
                        fontSize = 13.sp,
                        color = IOSSecondaryLabel
                    )
                }
            }

            // Current Account details
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Aktives Konto", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Anbieter: ${account.providerName}", fontSize = 14.sp)
                    Text("E-Mail: ${account.email}", fontSize = 14.sp, color = IOSSecondaryLabel)
                    Text("Signatur: ${account.signature}", fontSize = 13.sp, color = IOSSecondaryLabel)
                }
            }
        }
    }
}
