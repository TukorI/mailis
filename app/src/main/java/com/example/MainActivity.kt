package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.ThemeMode
import com.example.sync.MailNotificationHelper
import com.example.ui.EmailViewModel
import com.example.ui.PendingComposeData
import com.example.ui.components.BiometricLockOverlay
import com.example.ui.screens.AccountSetupScreen
import com.example.ui.screens.ComposeScreen
import com.example.ui.screens.InboxScreen
import com.example.ui.screens.MessageDetailScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TemplatesScreen
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisTheme
import com.example.util.MicrosoftOAuthManager
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class MainActivity : FragmentActivity() {
    private val viewModel: EmailViewModel by viewModels()

    private val pendingMailtoCompose = MutableStateFlow<PendingComposeData?>(null)
    private val pendingNotificationMessageId = MutableStateFlow<Long?>(null)

    private var isUnlocked by mutableStateOf(false)
    private var lockError by mutableStateOf<String?>(null)
    private var backgroundedAtMs: Long = 0L
    private var receivedOAuthRedirectInCurrentLaunch = false
    private var biometricPromptInFlight = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val data = intent.data
        if (data != null && MicrosoftOAuthManager.isOAuthRedirect(data)) {
            receivedOAuthRedirectInCurrentLaunch = true
            intent.data = null
            viewModel.handleOAuthRedirect(data)
            return
        }
        if (data != null && data.scheme.equals("mailto", ignoreCase = true)) {
            val parsed = parseMailtoUri(data)
            intent.data = null
            if (parsed != null) {
                pendingMailtoCompose.value = parsed
            }
            return
        }
        val openMsgId = intent.getLongExtra(MailNotificationHelper.EXTRA_OPEN_MESSAGE_ID, -1L)
        if (openMsgId > 0L) {
            intent.removeExtra(MailNotificationHelper.EXTRA_OPEN_MESSAGE_ID)
            pendingNotificationMessageId.value = openMsgId
        }
    }

    override fun onStop() {
        super.onStop()
        backgroundedAtMs = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        val elapsed = System.currentTimeMillis() - backgroundedAtMs
        if (backgroundedAtMs > 0L && elapsed > LOCK_GRACE_MS && viewModel.settings.value.appLockEnabled) {
            isUnlocked = false
            lockError = null
        }
    }

    override fun onResume() {
        super.onResume()
        if (!receivedOAuthRedirectInCurrentLaunch) {
            // If user closed the external browser tab without completing Microsoft OAuth, unblock UI.
            viewModel.cancelPendingOAuth()
        }
        receivedOAuthRedirectInCurrentLaunch = false
    }

    private fun promptBiometricUnlock() {
        if (biometricPromptInFlight) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val manager = BiometricManager.from(this)
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            // Device has no biometric/PIN lock configured: never permanently lock user out.
            isUnlocked = true
            lockError = null
            return
        }
        biometricPromptInFlight = true
        lockError = null
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricPromptInFlight = false
                    isUnlocked = true
                    lockError = null
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    biometricPromptInFlight = false
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        lockError = errString.toString()
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.lock_prompt_title))
            .setSubtitle(getString(R.string.lock_prompt_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val accounts by viewModel.accounts.collectAsStateWithLifecycle()
            val accountsLoaded by viewModel.accountsLoaded.collectAsStateWithLifecycle()
            val mailtoRequest by pendingMailtoCompose.collectAsStateWithLifecycle()
            val notifMessageId by pendingNotificationMessageId.collectAsStateWithLifecycle()

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Dynamically toggle screenshot & task-switcher protection
            LaunchedEffect(settings.screenshotProtectionEnabled) {
                if (settings.screenshotProtectionEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            val needsUnlock = settings.appLockEnabled && !isUnlocked
            LaunchedEffect(needsUnlock) {
                if (needsUnlock) {
                    promptBiometricUnlock()
                }
            }

            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !useDarkTheme
                    controller.isAppearanceLightNavigationBars = !useDarkTheme
                }
            }

            MailisTheme(darkTheme = useDarkTheme) {
                if (needsUnlock) {
                    BiometricLockOverlay(
                        onUnlockRequest = { promptBiometricUnlock() },
                        errorText = lockError
                    )
                } else if (!accountsLoaded) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MailisBlue)
                    }
                } else {
                    val navController = rememberNavController()
                    val preferredAccount = remember(accounts, settings.activeAccountId) {
                        accounts.find { it.id == settings.activeAccountId } ?: accounts.firstOrNull()
                    }
                    val startDestination = if (accounts.isEmpty()) "setup" else "inbox"

                    LaunchedEffect(mailtoRequest, preferredAccount?.id) {
                        val req = mailtoRequest ?: return@LaunchedEffect
                        val acc = preferredAccount ?: return@LaunchedEffect
                        pendingMailtoCompose.value = null
                        viewModel.setPendingComposeData(req)
                        navController.navigate("compose/${acc.id}")
                    }

                    LaunchedEffect(notifMessageId, accounts.isNotEmpty()) {
                        val msgId = notifMessageId ?: return@LaunchedEffect
                        if (accounts.isEmpty()) return@LaunchedEffect
                        pendingNotificationMessageId.value = null
                        navController.navigate("detail/$msgId")
                    }

                    NavHost(navController = navController, startDestination = startDestination) {
                        composable("setup") {
                            val hasAccounts = accounts.isNotEmpty()
                            AccountSetupScreen(
                                viewModel = viewModel,
                                onAccountAdded = { accountId ->
                                    viewModel.setActiveAccountId(accountId)
                                    navController.navigate("inbox/$accountId") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                },
                                onBack = if (hasAccounts) {
                                    { navController.popBackStack() }
                                } else null
                            )
                        }

                        composable("inbox") {
                            val activeAccount = preferredAccount
                            if (activeAccount != null) {
                                InboxScreen(
                                    account = activeAccount,
                                    viewModel = viewModel,
                                    onNavigateToCompose = { navController.navigate("compose/${activeAccount.id}") },
                                    onOpenDraft = { accId, draftId ->
                                        navController.navigate("compose/$accId?draftId=$draftId")
                                    },
                                    onNavigateToMessage = { msgId -> navController.navigate("detail/$msgId") },
                                    onNavigateToSettings = { navController.navigate("settings/${activeAccount.id}") },
                                    onNavigateToTemplates = { navController.navigate("templates") },
                                    onSwitchAccount = { id ->
                                        viewModel.setActiveAccountId(id)
                                        navController.navigate("inbox/$id") {
                                            popUpTo(0) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    },
                                    onNavigateToAddAccount = { navController.navigate("setup") }
                                )
                            } else {
                                LaunchedEffect(Unit) {
                                    navController.navigate("setup") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable("inbox/{accountId}") { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull()
                                ?: preferredAccount?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: preferredAccount
                            if (account != null) {
                                InboxScreen(
                                    account = account,
                                    viewModel = viewModel,
                                    onNavigateToCompose = { navController.navigate("compose/${account.id}") },
                                    onOpenDraft = { accId, draftId ->
                                        navController.navigate("compose/$accId?draftId=$draftId")
                                    },
                                    onNavigateToMessage = { msgId -> navController.navigate("detail/$msgId") },
                                    onNavigateToSettings = { navController.navigate("settings/${account.id}") },
                                    onNavigateToTemplates = { navController.navigate("templates") },
                                    onSwitchAccount = { id ->
                                        viewModel.setActiveAccountId(id)
                                        navController.navigate("inbox/$id") {
                                            popUpTo(0) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    },
                                    onNavigateToAddAccount = { navController.navigate("setup") }
                                )
                            } else {
                                LaunchedEffect(Unit) {
                                    navController.navigate("setup") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable(
                            route = "compose/{accountId}?draftId={draftId}",
                            arguments = listOf(
                                navArgument("accountId") { type = NavType.StringType },
                                navArgument("draftId") {
                                    type = NavType.LongType
                                    defaultValue = -1L
                                }
                            )
                        ) { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull()
                                ?: preferredAccount?.id ?: 0L
                            val draftId = backStackEntry.arguments?.getLong("draftId") ?: -1L
                            val initialCompose = remember(backStackEntry.id) {
                                viewModel.consumePendingComposeData() ?: PendingComposeData()
                            }
                            val account = accounts.find { it.id == accountId } ?: preferredAccount
                            if (account != null) {
                                ComposeScreen(
                                    account = account,
                                    draftId = draftId,
                                    initialCompose = initialCompose,
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() },
                                    onEmailSent = { navController.popBackStack() }
                                )
                            }
                        }

                        composable("detail/{messageId}") { backStackEntry ->
                            val messageId = backStackEntry.arguments?.getString("messageId")?.toLongOrNull() ?: 0L
                            MessageDetailScreen(
                                messageId = messageId,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                                onCompose = { msgAccountId, composeData ->
                                    val accId = accounts.find { it.id == msgAccountId }?.id
                                        ?: preferredAccount?.id ?: 0L
                                    viewModel.setPendingComposeData(composeData)
                                    navController.navigate("compose/$accId")
                                }
                            )
                        }

                        composable("templates") {
                            TemplatesScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable("settings/{accountId}") { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull()
                                ?: preferredAccount?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: preferredAccount
                            if (account != null) {
                                SettingsScreen(
                                    account = account,
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() },
                                    onNavigateToTemplates = { navController.navigate("templates") },
                                    onNavigateToAddAccount = { navController.navigate("setup") }
                                )
                            } else {
                                LaunchedEffect(Unit) {
                                    navController.navigate("setup") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val LOCK_GRACE_MS = 30_000L

        internal fun parseMailtoUri(uri: Uri): PendingComposeData? {
            if (!uri.scheme.equals("mailto", ignoreCase = true)) return null
            val ssp = uri.schemeSpecificPart.orEmpty()
            val toRaw = ssp.substringBefore("?").trim()
            val queryPart = if (ssp.contains("?")) ssp.substringAfter("?") else ""
            val params = mutableMapOf<String, String>()
            if (queryPart.isNotBlank()) {
                queryPart.split("&").forEach { pair ->
                    val eq = pair.indexOf('=')
                    if (eq > 0) {
                        val key = decodeQueryValue(pair.substring(0, eq)).lowercase()
                        val value = decodeQueryValue(pair.substring(eq + 1))
                        params[key] = value
                    }
                }
            }
            val combinedTo = listOf(decodeQueryValue(toRaw), params["to"].orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(", ")
            return PendingComposeData(
                recipient = combinedTo,
                cc = params["cc"].orEmpty(),
                bcc = params["bcc"].orEmpty(),
                subject = params["subject"].orEmpty(),
                body = params["body"].orEmpty()
            )
        }

        private fun decodeQueryValue(raw: String): String {
            return runCatching {
                URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
            }.getOrDefault(raw)
        }
    }
}
