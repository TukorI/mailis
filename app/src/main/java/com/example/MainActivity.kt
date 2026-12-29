package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.EmailViewModel
import com.example.ui.screens.*
import com.example.ui.theme.IOSBlue
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private val viewModel: EmailViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val isDarkMode by viewModel.isDarkMode.collectAsState()
            val useDarkTheme = isDarkMode || isSystemInDarkTheme()

            MyApplicationTheme(darkTheme = useDarkTheme) {
                val navController = rememberNavController()
                val accounts by viewModel.accounts.collectAsState(initial = emptyList())

                var isInitialized by remember { mutableStateOf(false) }

                LaunchedEffect(accounts) {
                    isInitialized = true
                }

                if (!isInitialized) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = IOSBlue)
                    }
                } else {
                    val startDestination = if (accounts.isEmpty()) "setup" else "inbox"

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
                                    onNavigateToSettings = { navController.navigate("settings/${activeAccount.id}") }
                                )
                            }
                        }

                        composable("inbox/{accountId}") { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull() ?: accounts.firstOrNull()?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
                            if (account != null) {
                                InboxScreen(
                                    account = account,
                                    viewModel = viewModel,
                                    onNavigateToCompose = { navController.navigate("compose/${account.id}") },
                                    onNavigateToMessage = { msgId -> navController.navigate("detail/$msgId") },
                                    onNavigateToPgp = { navController.navigate("pgp") },
                                    onNavigateToSettings = { navController.navigate("settings/${account.id}") }
                                )
                            }
                        }

                        composable("compose/{accountId}") { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull() ?: accounts.firstOrNull()?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
                            if (account != null) {
                                ComposeScreen(
                                    account = account,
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
                                onReply = { recipient, subject ->
                                    val accId = accounts.firstOrNull()?.id ?: 0L
                                    navController.navigate("compose/$accId")
                                }
                            )
                        }

                        composable("pgp") {
                            PgpKeyringScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable("settings/{accountId}") { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId")?.toLongOrNull() ?: accounts.firstOrNull()?.id ?: 0L
                            val account = accounts.find { it.id == accountId } ?: accounts.firstOrNull()
                            if (account != null) {
                                SettingsScreen(
                                    account = account,
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
