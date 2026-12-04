package com.autosplit.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.ui.AutoSplitViewModel
import com.autosplit.app.ui.activity.ActivityScreen
import com.autosplit.app.ui.addexpense.AddExpenseScreen
import com.autosplit.app.ui.balances.BalancesScreen
import com.autosplit.app.ui.home.HomeScreen
import com.autosplit.app.ui.onboarding.OnboardingScreen
import com.autosplit.app.ui.theme.AutoSplitSpacing

private const val ROUTE_ADD_EXPENSE = "add_expense"

@Composable
fun AutoSplitAppRoot(
    repository: AutoSplitRepository,
    viewModel: AutoSplitViewModel
) {
    val session by viewModel.sessionState.collectAsStateWithLifecycle()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        when (val currentSession = session) {
            null -> {
                // Waiting for DataStore initial read; render quiet neutral background
                Box(modifier = Modifier.fillMaxSize())
            }

            else -> {
                if (!currentSession.isAuthenticated) {
                    OnboardingScreen(repository = repository)
                } else {
                    AuthenticatedShell(viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedShell(viewModel: AutoSplitViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: TopLevelDestination.HOME.route

    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val selectedPeriod by viewModel.selectedPeriod.collectAsStateWithLifecycle()
    val syncBannerState by viewModel.syncBannerState.collectAsStateWithLifecycle()
    val activityState by viewModel.activityState.collectAsStateWithLifecycle()
    val balancesState by viewModel.balancesState.collectAsStateWithLifecycle()
    val ledgerState by viewModel.ledgerState.collectAsStateWithLifecycle()

    val selectedDestination = TopLevelDestination.entries.firstOrNull { it.route == currentRoute }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.HOME.route,
            modifier = Modifier.fillMaxSize()
        ) {
            composable(TopLevelDestination.HOME.route) {
                HomeScreen(
                    homeState = homeState,
                    selectedPeriod = selectedPeriod,
                    syncBannerState = syncBannerState,
                    onSelectPeriod = viewModel::selectPeriod,
                    onRetry = viewModel::retrySyncOrLoad,
                    onDismissSyncBanner = viewModel::dismissSyncBanner
                )
            }
            composable(TopLevelDestination.ACTIVITY.route) {
                ActivityScreen(
                    activityState = activityState,
                    onRetry = viewModel::retrySyncOrLoad
                )
            }
            composable(TopLevelDestination.BALANCES.route) {
                BalancesScreen(
                    balancesState = balancesState,
                    onRetry = viewModel::retrySyncOrLoad,
                    onRecordConfirmedDirectRepayment = viewModel::recordConfirmedDirectRepayment,
                    onStartCashfreeSettlement = viewModel::startCashfreeSettlement
                )
            }
            composable(ROUTE_ADD_EXPENSE) {
                AddExpenseScreen(
                    ledgerState = ledgerState,
                    onBack = { navController.popBackStack() },
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSaveExpense = viewModel::saveExpense,
                    onSaved = { navController.popBackStack() }
                )
            }
        }

        if (selectedDestination != null) {
            // Floating + button placed clearly above the floating bottom navigation bar
            FloatingAddExpenseButton(
                onClick = {
                    if (currentRoute != ROUTE_ADD_EXPENSE) {
                        navController.navigate(ROUTE_ADD_EXPENSE)
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(
                        end = AutoSplitSpacing.ScreenHorizontal,
                        bottom = AutoSplitSpacing.FloatingBarHeight +
                            AutoSplitSpacing.FloatingBarBottomMargin +
                            14.dp
                    )
            )

            FloatingBottomNavigationBar(
                selectedDestination = selectedDestination,
                onSelectDestination = { destination ->
                    if (destination.route != currentRoute) {
                        navController.navigate(destination.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
