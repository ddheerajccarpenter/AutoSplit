package com.autosplit.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autosplit.app.navigation.AutoSplitAppRoot
import com.autosplit.app.ui.AutoSplitViewModel
import com.autosplit.app.ui.theme.AutoSplitTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as AutoSplitApplication
        setContent {
            AutoSplitTheme {
                val autoSplitViewModel: AutoSplitViewModel = viewModel(
                    factory = AutoSplitViewModel.Factory(
                        repository = app.repository,
                        appUpdateManager = app.appUpdateManager,
                        realtimeClient = app.realtimeClient
                    )
                )
                AutoSplitAppRoot(
                    repository = app.repository,
                    viewModel = autoSplitViewModel
                )
            }
        }
    }
}
