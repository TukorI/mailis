package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AllInbox
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AccountEntity
import com.example.data.SwipeAction
import com.example.data.ThemeMode
import com.example.ui.EmailViewModel
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisGreen
import com.example.ui.theme.MailisOrange
import com.example.ui.theme.MailisRed
import com.example.ui.theme.MailisSecondaryLabel
import com.example.ui.theme.MailisSwitch
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    account: AccountEntity,
    viewModel: EmailViewModel,
    onBack: () -> Unit,
    onNavigateToTemplates: () -> Unit,
    onNavigateToAddAccount: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var displayNameInput by remember(account.id, account.displayName) { mutableStateOf(account.displayName) }
    var signatureEnabledInput by remember(account.id, account.signatureEnabled) { mutableStateOf(account.signatureEnabled) }
    var signatureInput by remember(account.id, account.signature) { mutableStateOf(account.signature) }
    var accountFeedback by remember { mutableStateOf<String?>(null) }

    var translatorInput by remember(settings.translatorEndpoint) { mutableStateOf(settings.translatorEndpoint) }
    var translatorFeedback by remember { mutableStateOf<String?>(null) }
    var translatorIsError by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back), tint = MailisBlue)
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
            // Active Account, Display Name & Signature Toggle Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val providerLabel = if (account.providerName == "Benutzerdefiniert" || account.providerName == "Custom") {
                        stringResource(R.string.setup_provider_custom)
                    } else {
                        account.providerName
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(stringResource(R.string.settings_account_signature), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text("$providerLabel • ${account.email}", fontSize = 12.sp, color = MailisSecondaryLabel)
                        }
                    }

                    OutlinedTextField(
                        value = displayNameInput,
                        onValueChange = {
                            displayNameInput = it
                            accountFeedback = null
                        },
                        label = { Text(stringResource(R.string.settings_display_name)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_display_name_input"),
                        shape = RoundedCornerShape(10.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.setup_signature_toggle), fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text(
                                text = stringResource(
                                    if (signatureEnabledInput) R.string.settings_signature_subtitle_active else R.string.common_disabled
                                ),
                                fontSize = 12.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                        MailisSwitch(
                            checked = signatureEnabledInput,
                            onCheckedChange = { enabled ->
                                signatureEnabledInput = enabled
                                accountFeedback = null
                            },
                            modifier = Modifier.testTag("settings_signature_toggle")
                        )
                    }

                    if (signatureEnabledInput) {
                        OutlinedTextField(
                            value = signatureInput,
                            onValueChange = {
                                signatureInput = it
                                accountFeedback = null
                            },
                            label = { Text(stringResource(R.string.settings_signature_text)) },
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_signature_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }

                    if (accountFeedback != null) {
                        Text(accountFeedback!!, fontSize = 12.sp, color = MailisGreen)
                    }

                    TextButton(
                        onClick = {
                            scope.launch {
                                viewModel.updateAccount(
                                    account.copy(
                                        displayName = displayNameInput.trim(),
                                        signatureEnabled = signatureEnabledInput,
                                        signature = if (signatureEnabledInput) signatureInput else account.signature
                                    )
                                )
                                accountFeedback = context.getString(R.string.settings_changes_saved)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("settings_account_save_button")
                    ) {
                        Text(stringResource(R.string.common_save), color = MailisBlue, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // General & Appearance Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsToggleRow(
                        icon = Icons.Default.AllInbox,
                        title = stringResource(R.string.settings_unified_title),
                        subtitle = stringResource(R.string.settings_unified_subtitle),
                        checked = settings.isUnifiedInbox,
                        onCheckedChange = { viewModel.toggleUnifiedInbox(it) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DarkMode, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(stringResource(R.string.settings_theme_title), fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    label = { Text(stringResource(mode.labelRes), fontSize = 12.sp) },
                                    modifier = Modifier.testTag("settings_theme_chip_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Swipe Actions Customization Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Swipe, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.settings_swipe_title), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Text(stringResource(R.string.settings_swipe_left), fontSize = 12.sp, color = MailisSecondaryLabel)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SwipeAction.entries.forEach { action ->
                            FilterChip(
                                selected = settings.swipeLeftAction == action,
                                onClick = { viewModel.setSwipeLeftAction(action) },
                                label = { Text(stringResource(action.labelRes), fontSize = 12.sp) }
                            )
                        }
                    }
                    Text(stringResource(R.string.settings_swipe_right), fontSize = 12.sp, color = MailisSecondaryLabel)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SwipeAction.entries.forEach { action ->
                            FilterChip(
                                selected = settings.swipeRightAction == action,
                                onClick = { viewModel.setSwipeRightAction(action) },
                                label = { Text(stringResource(action.labelRes), fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }

            // Quick Navigation (Templates & Add Account)
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToTemplates)
                            .padding(16.dp)
                            .testTag("settings_templates_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = MailisBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.settings_manage_templates), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MailisSecondaryLabel)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToAddAccount)
                            .padding(16.dp)
                            .testTag("settings_add_account_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = MailisBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.settings_add_account), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MailisSecondaryLabel)
                    }
                }
            }

            // LibreTranslate Self-Hosted Endpoint
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Translate, contentDescription = null, tint = MailisBlue)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.settings_translator_title), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Text(
                        text = stringResource(R.string.settings_translator_desc),
                        fontSize = 12.sp,
                        color = MailisSecondaryLabel,
                        lineHeight = 16.sp
                    )
                    OutlinedTextField(
                        value = translatorInput,
                        onValueChange = {
                            translatorInput = it
                            translatorFeedback = null
                        },
                        label = { Text(stringResource(R.string.settings_translator_url_label)) },
                        placeholder = { Text(stringResource(R.string.settings_translator_url_placeholder)) },
                        isError = translatorIsError,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    )
                    if (translatorFeedback != null) {
                        Text(
                            text = translatorFeedback!!,
                            fontSize = 12.sp,
                            color = if (translatorIsError) MailisRed else MailisGreen
                        )
                    }
                    TextButton(
                        onClick = {
                            scope.launch {
                                viewModel.setTranslatorEndpoint(translatorInput)
                                    .onSuccess {
                                        translatorFeedback = context.getString(
                                            if (translatorInput.isBlank()) {
                                                R.string.settings_translator_hidden
                                            } else {
                                                R.string.settings_translator_saved
                                            }
                                        )
                                        translatorIsError = false
                                    }
                                    .onFailure { err ->
                                        translatorFeedback = err.localizedMessage ?: context.getString(R.string.settings_translator_invalid)
                                        translatorIsError = true
                                    }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("settings_translator_save_button")
                    ) {
                        Text(stringResource(R.string.common_save), color = MailisBlue)
                    }
                }
            }

            // Voluntary Open-Source Support Card (external browser link, 100% FLOSS)
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://buymeacoffee.com/tukori")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                        }
                        .padding(16.dp)
                        .testTag("settings_support_row"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.LocalCafe,
                            contentDescription = null,
                            tint = MailisOrange,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.settings_support_title),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.settings_support_subtitle),
                                fontSize = 12.sp,
                                color = MailisSecondaryLabel
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        Icons.Default.OpenInNew,
                        contentDescription = stringResource(R.string.settings_support_open_desc),
                        tint = MailisSecondaryLabel,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Remove Account Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDeleteAccountDialog = true }
                        .padding(16.dp)
                        .testTag("settings_delete_account_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MailisRed)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(stringResource(R.string.settings_remove_account), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MailisRed)
                        Text(stringResource(R.string.settings_remove_account_subtitle), fontSize = 12.sp, color = MailisSecondaryLabel)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text(stringResource(R.string.settings_remove_account_dialog_title)) },
            text = {
                Text(stringResource(R.string.settings_remove_account_dialog_body, account.email))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAccountDialog = false
                        scope.launch {
                            viewModel.deleteAccount(account.id)
                            onBack()
                        }
                    }
                ) {
                    Text(stringResource(R.string.common_remove), color = MailisRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(icon, contentDescription = null, tint = MailisBlue, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(subtitle, fontSize = 12.sp, color = MailisSecondaryLabel)
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        MailisSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
