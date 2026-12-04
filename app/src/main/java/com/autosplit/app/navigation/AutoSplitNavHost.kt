package com.autosplit.app.navigation

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.autosplit.app.core.motion.RememberForegroundShakeDetector
import com.autosplit.app.core.motion.rememberReducedMotionEnabled
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.ui.AutoSplitViewModel
import com.autosplit.app.ui.account.AccountScreen
import com.autosplit.app.ui.activity.ActivityScreen
import com.autosplit.app.ui.activity.PurchaseDetailScreen
import com.autosplit.app.ui.addexpense.AddExpenseScreen
import com.autosplit.app.ui.balances.BalancesScreen
import com.autosplit.app.ui.home.HomeScreen
import com.autosplit.app.ui.onboarding.OnboardingScreen
import com.autosplit.app.ui.theme.AutoSplitSpacing

private const val ROUTE_ADD_EXPENSE = "add_expense?focusAmount={focusAmount}"
private const val ROUTE_EDIT_EXPENSE = "edit_expense/{expenseId}"
private const val ROUTE_PURCHASE_DETAIL = "purchase_detail/{expenseId}"
private const val ROUTE_ACCOUNT = "account"

@Composable
fun AutoSplitAppRoot(
    repository: AutoSplitRepository,
    viewModel: AutoSplitViewModel,
    shortcutAddExpenseTrigger: Int = 0
) {
    val session by viewModel.sessionState.collectAsStateWithLifecycle()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        when (val currentSession = session) {
            null -> {
                // Waiting for DataStore initial read; prevents flashing login screen on launch
                Box(modifier = Modifier.fillMaxSize())
            }

            else -> {
                if (!currentSession.isAuthenticated) {
                    OnboardingScreen(repository = repository)
                } else {
                    AuthenticatedShell(
                        viewModel = viewModel,
                        shortcutAddExpenseTrigger = shortcutAddExpenseTrigger
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedShell(
    viewModel: AutoSplitViewModel,
    shortcutAddExpenseTrigger: Int = 0
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: TopLevelDestination.HOME.route
    val reducedMotion = rememberReducedMotionEnabled()
    val haptic = LocalHapticFeedback.current

    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val selectedPeriod by viewModel.selectedPeriod.collectAsStateWithLifecycle()
    val periodOffset by viewModel.periodOffset.collectAsStateWithLifecycle()
    val syncBannerState by viewModel.syncBannerState.collectAsStateWithLifecycle()
    val activityState by viewModel.activityState.collectAsStateWithLifecycle()
    val balancesState by viewModel.balancesState.collectAsStateWithLifecycle()
    val ledgerState by viewModel.ledgerState.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()

    var shakePulseTrigger by remember { mutableIntStateOf(0) }
    var lastHandledShortcutTrigger by remember { mutableIntStateOf(0) }

    // NavController is the single source of truth for the active top-level destination
    val selectedDestination = TopLevelDestination.entries.firstOrNull {
        currentRoute == it.route
    }

    fun popBackOnce() {
        val currentState = navController.currentBackStackEntry?.lifecycle?.currentState
        if (currentState == null || currentState.isAtLeast(Lifecycle.State.STARTED)) {
            navController.popBackStack()
        }
    }

    fun popPastDeletedExpense(expenseId: String) {
        val poppedDetail = navController.popBackStack(
            route = "purchase_detail/$expenseId",
            inclusive = true
        )
        if (!poppedDetail) {
            popBackOnce()
        }
    }

    LaunchedEffect(shortcutAddExpenseTrigger) {
        if (shortcutAddExpenseTrigger > lastHandledShortcutTrigger) {
            lastHandledShortcutTrigger = shortcutAddExpenseTrigger
            if (!currentRoute.startsWith("add_expense") && !currentRoute.startsWith("edit_expense")) {
                navController.navigate("add_expense?focusAmount=false") {
                    launchSingleTop = true
                }
            }
        }
    }

    // Hardware shake shortcut opens one blank Add Expense form while visible; preserves open drafts
    RememberForegroundShakeDetector(
        enabled = session?.shakeToAddEnabled ?: true,
        onShake = {
            if (!currentRoute.startsWith("add_expense") && !currentRoute.startsWith("edit_expense")) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                shakePulseTrigger++
                navController.navigate("add_expense?focusAmount=true") {
                    launchSingleTop = true
                }
            }
        }
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, currentRoute) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (currentRoute == TopLevelDestination.HOME.route) {
                        viewModel.refreshHomeForCurrentPeriod()
                    } else if (currentRoute == TopLevelDestination.ACTIVITY.route ||
                        currentRoute == TopLevelDestination.BALANCES.route ||
                        currentRoute == ROUTE_ACCOUNT
                    ) {
                        viewModel.retrySyncOrLoad()
                    }
                    viewModel.startRealtimeSync()
                }
                Lifecycle.Event.ON_STOP -> {
                    viewModel.stopRealtimeSync()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose { viewModel.stopRealtimeSync() }
    }

    val context = LocalContext.current
    DisposableEffect(context) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                viewModel.retrySyncOrLoad()
                viewModel.startRealtimeSync()
            }
        }
        if (cm != null) {
            runCatching {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, callback)
            }
        }
        onDispose {
            if (cm != null) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }

    val slideSpring = spring<IntOffset>(
        dampingRatio = 0.80f,
        stiffness = Spring.StiffnessMediumLow
    )
    val scaleSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMediumLow
    )

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.HOME.route,
            enterTransition = {
                if (reducedMotion) EnterTransition.None
                else slideInHorizontally(animationSpec = slideSpring) { it / 6 } +
                    scaleIn(animationSpec = scaleSpring, initialScale = 0.97f)
            },
            exitTransition = {
                if (reducedMotion) ExitTransition.None
                else slideOutHorizontally(animationSpec = slideSpring) { -it / 8 } +
                    scaleOut(animationSpec = scaleSpring, targetScale = 0.98f)
            },
            popEnterTransition = {
                if (reducedMotion) EnterTransition.None
                else slideInHorizontally(animationSpec = slideSpring) { -it / 8 } +
                    scaleIn(animationSpec = scaleSpring, initialScale = 0.98f)
            },
            popExitTransition = {
                if (reducedMotion) ExitTransition.None
                else slideOutHorizontally(animationSpec = slideSpring) { it / 6 } +
                    scaleOut(animationSpec = scaleSpring, targetScale = 0.97f)
            },
            modifier = Modifier.fillMaxSize()
        ) {
            composable(
                route = TopLevelDestination.HOME.route,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None }
            ) {
                HomeScreen(
                    homeState = homeState,
                    selectedPeriod = selectedPeriod,
                    periodOffset = periodOffset,
                    syncBannerState = syncBannerState,
                    onSelectPeriod = viewModel::selectPeriod,
                    onShiftPeriod = viewModel::shiftPeriodOffset,
                    onRetry = viewModel::refreshHomeForCurrentPeriod,
                    onDismissSyncBanner = viewModel::dismissSyncBanner,
                    onSignInAgain = viewModel::signOut,
                    onOpenAccount = { navController.navigate(ROUTE_ACCOUNT) },
                    onOpenExpenseDetail = { expenseId ->
                        navController.navigate("purchase_detail/$expenseId")
                    }
                )
            }

            composable(
                route = TopLevelDestination.ACTIVITY.route,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None }
            ) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                ActivityScreen(
                    activityState = activityState,
                    syncBannerState = syncBannerState,
                    onRetry = viewModel::retrySyncOrLoad,
                    onDismissSyncBanner = viewModel::dismissSyncBanner,
                    onSignInAgain = viewModel::signOut,
                    onOpenExpenseDetail = { expenseId ->
                        navController.navigate("purchase_detail/$expenseId")
                    },
                    onEditExpense = { editId ->
                        navController.navigate("edit_expense/$editId")
                    },
                    onConfirmSettlementReceipt = viewModel::confirmSettlementReceipt
                )
            }

            composable(
                route = TopLevelDestination.BALANCES.route,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None }
            ) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                BalancesScreen(
                    balancesState = balancesState,
                    onRetry = viewModel::retrySyncOrLoad,
                    onReportUpiSettlementPaid = viewModel::reportUpiSettlementPaid,
                    onConfirmSettlementReceipt = viewModel::confirmSettlementReceipt,
                    onStartCashfreeSettlement = viewModel::startCashfreeSettlement
                )
            }

            composable(
                route = ROUTE_PURCHASE_DETAIL,
                arguments = listOf(navArgument("expenseId") { type = NavType.StringType })
            ) { entry ->
                val expenseId = entry.arguments?.getString("expenseId").orEmpty()
                PurchaseDetailScreen(
                    ledgerState = ledgerState,
                    expenseId = expenseId,
                    onBack = ::popBackOnce,
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onEditExpense = { editId ->
                        navController.navigate("edit_expense/$editId")
                    },
                    onDeleteExpense = viewModel::deleteExpense,
                    onDeleted = ::popBackOnce,
                    onRetryFailedExpense = viewModel::retryFailedExpense,
                    onDiscardFailedExpense = viewModel::discardFailedExpense
                )
            }

            composable(
                route = ROUTE_ADD_EXPENSE,
                arguments = listOf(
                    navArgument("focusAmount") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                ),
                enterTransition = {
                    if (reducedMotion) EnterTransition.None
                    else slideInVertically(animationSpec = slideSpring) { it } +
                        scaleIn(animationSpec = scaleSpring, initialScale = 0.92f)
                },
                popExitTransition = {
                    if (reducedMotion) ExitTransition.None
                    else slideOutVertically(animationSpec = slideSpring) { it } +
                        scaleOut(animationSpec = scaleSpring, targetScale = 0.92f)
                }
            ) { entry ->
                val focusAmount = entry.arguments?.getBoolean("focusAmount") ?: false
                AddExpenseScreen(
                    ledgerState = ledgerState,
                    editingExpenseId = null,
                    focusAmountOnEntry = focusAmount,
                    shakePulseTrigger = shakePulseTrigger,
                    onBack = ::popBackOnce,
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSaveExpense = viewModel::saveExpense,
                    onSaved = ::popBackOnce
                )
            }

            composable(
                route = ROUTE_EDIT_EXPENSE,
                arguments = listOf(navArgument("expenseId") { type = NavType.StringType })
            ) { entry ->
                val expenseId = entry.arguments?.getString("expenseId").orEmpty()
                AddExpenseScreen(
                    ledgerState = ledgerState,
                    editingExpenseId = expenseId,
                    onBack = ::popBackOnce,
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSaveExpense = viewModel::saveExpense,
                    onEditExpense = viewModel::editExpense,
                    onDeleteExpense = viewModel::deleteExpense,
                    onSaved = ::popBackOnce,
                    onDeleted = { popPastDeletedExpense(expenseId) }
                )
            }

            composable(ROUTE_ACCOUNT) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                AccountScreen(
                    ledgerState = ledgerState,
                    session = session,
                    updateCheckState = updateCheckState,
                    onBack = ::popBackOnce,
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSavePaymentDetails = viewModel::updateMyPaymentDetails,
                    onToggleRentReminders = viewModel::setRentRemindersEnabled,
                    onToggleShakeToAdd = viewModel::setShakeToAddEnabled,
                    onSelectDarkTheme = viewModel::setDarkTheme,
                    onMarkMyRentPaid = viewModel::markMyRentPaid,
                    onChangePassword = viewModel::changePassword,
                    onCheckForUpdate = viewModel::checkForUpdate,
                    onDownloadAndInstallUpdate = viewModel::downloadAndInstallUpdate,
                    onSignOut = viewModel::signOut
                )
            }
        }

        if (selectedDestination != null) {
            FloatingAddExpenseButton(
                onClick = {
                    navController.navigate("add_expense?focusAmount=false") {
                        launchSingleTop = true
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
                    if (destination != selectedDestination) {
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
