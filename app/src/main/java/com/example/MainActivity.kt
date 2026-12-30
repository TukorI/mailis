package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.EmailViewModel
import com.example.ui.screens.AccountSetupScreen
import com.example.ui.screens.ComposeScreen
import com.example.ui.screens.InboxScreen
import com.example.ui.screens.MessageDetailScreen
import com.example.ui.screens.PgpKeyringScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TemplatesScreen
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MyApplicationTheme
import com.example.util.MicrosoftOAuthManager
import com.example.util.NotificationHelper

class MainActivity : ComponentActivity() {
    private val viewModel: EmailViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (MicrosoftOAuthManager.isOAuthRedirect(data)) {
            // Clear immediately so configuration changes cannot replay the authorization code.
            intent.data = null
            viewModel.handleOAuthRedirect(data)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannel(this)
        handleOAuthIntent(intent)
        val initialMessageId = intent?.getLongExtra(NotificationHelper.EXTRA_MESSAGE_ID, -1L) ?: -1L

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val accounts by viewModel.accounts.collectAsStateWithLifecycle()
            val accountsLoaded by viewModel.accountsLoaded.collectAsStateWithLifecycle()
            val useDarkTheme = settings.isDarkMode
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !useDarkTheme
                    controller.isAppearanceLightNavigationBars = !useDarkTheme
                }
            }

            MyApplicationTheme(darkTheme = useDarkTheme) {
                if (!accountsLoaded) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MailisBlue)
                    }
                } else {
                    val navController = rememberNavController()
                    val startDestination = if (accounts.isEmpty()) "setup" else "inbox"

                    var handledNotification by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(initialMessageId, accountsLoaded) {
                        if (!handledNotification && initialMessageId > 0L && accounts.isNotEmpty()) {
                            handledNotification = true
                            navController.navigate("detail/$initialMessageId")
                        }
                    }

                    NavHost(navController = navController, startDestination = startDestination) {
                        composable("setup") {
                            AccountSetupScreen(
                                viewModel = viewModel,
                                onAccountAdded = { accountId ->
                                    navController.navigate("inbox/$accountId") {
                                        popUpTo("setup") { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable("inbox") {
                            val activeAccount = accounts.firstOrNull()
                            if (activeAccount != null) {
                                InboxScreen(
                                    account = activeAccount,
                                    viewModel = viewModel,
                                    onNavigateToCompose = { navController.navigate("compose/${activeAccount.id}") },
                                    onNavigateToMessage = { msgId -> navController.navigate("detail/$msgId") },
                                    onNavigateToPgp = { navController.navigate("pgp") },
                                    onNavigateToSettings = { navController.navigate("settings/${activeAccount.id}") },
                                    onNavigateToTemplates = { navController.navigate("templates") },
                                    onSwitchAccount = { id ->
                                        navController.navigate("inbox/$id") { launchSingleTop = true }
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
                                ?: accounts.firstOrNull()?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
                            if (account != null) {
                                InboxScreen(
                                    account = account,
                                    viewModel = viewModel,
                                    onNavigateToCompose = { navController.navigate("compose/${account.id}") },
                                    onNavigateToMessage = { msgId -> navController.navigate("detail/$msgId") },
                                    onNavigateToPgp = { navController.navigate("pgp") },
                                    onNavigateToSettings = { navController.navigate("settings/${account.id}") },
                                    onNavigateToTemplates = { navController.navigate("templates") },
                                    onSwitchAccount = { id ->
                                        navController.navigate("inbox/$id") { launchSingleTop = true }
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
                            route = "compose/{accountId}?to={to}&subject={subject}",
                            arguments = listOf(
                                navArgument("accountId") { type = NavType.StringType },
                                navArgument("to") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("subject") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                }
                            )
                        ) { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull()
                                ?: accounts.firstOrNull()?.id ?: 0L
                            val to = backStackEntry.arguments?.getString("to").orEmpty()
                            val subject = backStackEntry.arguments?.getString("subject").orEmpty()
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
                            if (account != null) {
                                ComposeScreen(
                                    account = account,
                                    initialRecipient = to,
                                    initialSubject = subject,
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
                                onReply = { msgAccountId, recipient, subject ->
                                    val accId = accounts.find { it.id == msgAccountId }?.id
                                        ?: accounts.firstOrNull()?.id ?: 0L
                                    val encodedTo = Uri.encode(recipient)
                                    val encodedSubject = Uri.encode(subject)
                                    navController.navigate("compose/$accId?to=$encodedTo&subject=$encodedSubject")
                                }
                            )
                        }

                        composable("pgp") {
                            PgpKeyringScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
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
                                ?: accounts.firstOrNull()?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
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
}
