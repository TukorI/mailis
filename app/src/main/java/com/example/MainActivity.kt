package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.example.data.ThemeMode
import com.example.ui.EmailViewModel
import com.example.ui.screens.AccountSetupScreen
import com.example.ui.screens.ComposeScreen
import com.example.ui.screens.InboxScreen
import com.example.ui.screens.MessageDetailScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TemplatesScreen
import com.example.ui.theme.MailisBlue
import com.example.ui.theme.MailisTheme
import com.example.util.MicrosoftOAuthManager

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
        handleOAuthIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val accounts by viewModel.accounts.collectAsStateWithLifecycle()
            val accountsLoaded by viewModel.accountsLoaded.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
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
                if (!accountsLoaded) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MailisBlue)
                    }
                } else {
                    val navController = rememberNavController()
                    val startDestination = if (accounts.isEmpty()) "setup" else "inbox"

                    NavHost(navController = navController, startDestination = startDestination) {
                        composable("setup") {
                            val hasAccounts = accounts.isNotEmpty()
                            AccountSetupScreen(
                                viewModel = viewModel,
                                onAccountAdded = { accountId ->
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
                            val activeAccount = accounts.firstOrNull()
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
                                ?: accounts.firstOrNull()?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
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
                            route = "compose/{accountId}?draftId={draftId}&to={to}&subject={subject}",
                            arguments = listOf(
                                navArgument("accountId") { type = NavType.StringType },
                                navArgument("draftId") {
                                    type = NavType.LongType
                                    defaultValue = -1L
                                },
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
                            val draftId = backStackEntry.arguments?.getLong("draftId") ?: -1L
                            val to = backStackEntry.arguments?.getString("to").orEmpty()
                            val subject = backStackEntry.arguments?.getString("subject").orEmpty()
                            val initialReplyBody = remember(draftId, to, subject) {
                                viewModel.consumePendingReplyBody().orEmpty()
                            }
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
                            if (account != null) {
                                ComposeScreen(
                                    account = account,
                                    draftId = draftId,
                                    initialRecipient = to,
                                    initialSubject = subject,
                                    initialBody = initialReplyBody,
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
                                onReply = { msgAccountId, recipient, subject, quotedBody ->
                                    val accId = accounts.find { it.id == msgAccountId }?.id
                                        ?: accounts.firstOrNull()?.id ?: 0L
                                    viewModel.setPendingReplyBody(quotedBody)
                                    val encodedTo = Uri.encode(recipient)
                                    val encodedSubject = Uri.encode(subject)
                                    navController.navigate("compose/$accId?to=$encodedTo&subject=$encodedSubject")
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
