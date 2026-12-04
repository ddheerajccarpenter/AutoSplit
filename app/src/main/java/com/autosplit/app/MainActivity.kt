package com.autosplit.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autosplit.app.navigation.AutoSplitAppRoot
import com.autosplit.app.ui.AutoSplitViewModel
import com.autosplit.app.ui.theme.AutoSplitTheme

class MainActivity : ComponentActivity() {

    private var addExpenseShortcutCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeShortcutIntent(intent)

        val app = application as AutoSplitApplication
        setContent {
            val autoSplitViewModel: AutoSplitViewModel = viewModel(
                factory = AutoSplitViewModel.Factory(
                    repository = app.repository,
                    appUpdateManager = app.appUpdateManager,
                    realtimeClient = app.realtimeClient
                )
            )
            val session by autoSplitViewModel.sessionState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()

            LaunchedEffect(session != null) {
                if (session != null && session?.darkThemeOverride == null) {
                    autoSplitViewModel.initializeThemeIfUnset(systemDark)
                }
            }

            val darkTheme = session?.darkThemeOverride ?: systemDark

            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            AutoSplitTheme(darkTheme = darkTheme) {
                AutoSplitAppRoot(
                    repository = app.repository,
                    viewModel = autoSplitViewModel,
                    shortcutAddExpenseTrigger = addExpenseShortcutCounter
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShortcutIntent(intent)
    }

    private fun consumeShortcutIntent(intent: Intent?) {
        if (intent?.action == ACTION_ADD_EXPENSE) {
            addExpenseShortcutCounter++
            intent.action = null
        }
    }

    companion object {
        const val ACTION_ADD_EXPENSE = "com.autosplit.app.ACTION_ADD_EXPENSE"
    }
}
