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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.autosplit.app.ui.addexpense.AddExpenseScreen
import com.autosplit.app.ui.balances.BalancesScreen
import com.autosplit.app.ui.home.HomeScreen
import com.autosplit.app.ui.onboarding.OnboardingScreen
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ROUTE_MAIN_PAGER = "main_pager"
private const val ROUTE_ADD_EXPENSE = "add_expense?focusAmount={focusAmount}"
private const val ROUTE_EDIT_EXPENSE = "edit_expense/{expenseId}"
private const val ROUTE_ACCOUNT = "account"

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
                // Waiting for DataStore initial read; prevents flashing login screen on launch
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
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_MAIN_PAGER
    val scope = rememberCoroutineScope()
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

    val pagerState = rememberPagerState(
        initialPage = TopLevelDestination.HOME.ordinal,
        pageCount = { TopLevelDestination.entries.size }
    )
    var selectedActivityExpenseId by remember { mutableStateOf<String?>(null) }
    var shakePulseTrigger by remember { mutableIntStateOf(0) }

    val onMainPager = currentRoute == ROUTE_MAIN_PAGER
    val selectedDestination = TopLevelDestination.entries.getOrElse(pagerState.currentPage) {
        TopLevelDestination.HOME
    }

    // Hardware shake shortcut to jump straight to Amount (₹), controllable in Settings
    RememberForegroundShakeDetector(
        enabled = session?.shakeToAddEnabled ?: true,
        onShake = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            shakePulseTrigger++
            if (!currentRoute.startsWith("add_expense")) {
                navController.navigate("add_expense?focusAmount=true") {
                    launchSingleTop = true
                }
            }
        }
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.retrySyncOrLoad()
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
            viewModel.stopRealtimeSync()
        }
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
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMediumLow
    )
    val scaleSpring = spring<Float>(
        dampingRatio = 0.76f,
        stiffness = Spring.StiffnessMediumLow
    )

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = ROUTE_MAIN_PAGER,
            enterTransition = {
                if (reducedMotion) EnterTransition.None
                else slideInHorizontally(animationSpec = slideSpring) { it / 2 } +
                    scaleIn(animationSpec = scaleSpring, initialScale = 0.94f)
            },
            exitTransition = {
                if (reducedMotion) ExitTransition.None
                else slideOutHorizontally(animationSpec = slideSpring) { -it / 4 } +
                    scaleOut(animationSpec = scaleSpring, targetScale = 0.96f)
            },
            popEnterTransition = {
                if (reducedMotion) EnterTransition.None
                else slideInHorizontally(animationSpec = slideSpring) { -it / 4 } +
                    scaleIn(animationSpec = scaleSpring, initialScale = 0.96f)
            },
            popExitTransition = {
                if (reducedMotion) ExitTransition.None
                else slideOutHorizontally(animationSpec = slideSpring) { it / 2 } +
                    scaleOut(animationSpec = scaleSpring, targetScale = 0.94f)
            },
            modifier = Modifier.fillMaxSize()
        ) {
            composable(ROUTE_MAIN_PAGER) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (TopLevelDestination.entries[page]) {
                        TopLevelDestination.HOME -> HomeScreen(
                            homeState = homeState,
                            selectedPeriod = selectedPeriod,
                            periodOffset = periodOffset,
                            syncBannerState = syncBannerState,
                            onSelectPeriod = viewModel::selectPeriod,
                            onShiftPeriod = viewModel::shiftPeriodOffset,
                            onRetry = viewModel::retrySyncOrLoad,
                            onDismissSyncBanner = viewModel::dismissSyncBanner,
                            onSignInAgain = viewModel::signOut,
                            onMarkMyRentPaid = viewModel::markMyRentPaid,
                            onDismissRentPopup = viewModel::dismissRentPopupForMonth,
                            onOpenAccount = { navController.navigate(ROUTE_ACCOUNT) },
                            onOpenExpenseDetail = { expenseId ->
                                selectedActivityExpenseId = expenseId
                                scope.launch(Dispatchers.Main.immediate) {
                                    pagerState.animateScrollToPage(
                                        page = TopLevelDestination.ACTIVITY.ordinal,
                                        animationSpec = spring(
                                            dampingRatio = 0.80f,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                            }
                        )

                        TopLevelDestination.ACTIVITY -> ActivityScreen(
                            activityState = activityState,
                            initialSelectedExpenseId = selectedActivityExpenseId,
                            syncBannerState = syncBannerState,
                            onRetry = viewModel::retrySyncOrLoad,
                            onDismissSyncBanner = viewModel::dismissSyncBanner,
                            onSignInAgain = viewModel::signOut,
                            onRetryFailedExpense = viewModel::retryFailedExpense,
                            onDiscardFailedExpense = viewModel::discardFailedExpense,
                            onEditExpense = { editId ->
                                navController.navigate("edit_expense/$editId")
                            },
                            onConfirmSettlementReceipt = viewModel::confirmSettlementReceipt
                        )

                        TopLevelDestination.BALANCES -> BalancesScreen(
                            balancesState = balancesState,
                            onRetry = viewModel::retrySyncOrLoad,
                            onReportUpiSettlementPaid = viewModel::reportUpiSettlementPaid,
                            onConfirmSettlementReceipt = viewModel::confirmSettlementReceipt,
                            onStartCashfreeSettlement = viewModel::startCashfreeSettlement
                        )
                    }
                }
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
                    onBack = { navController.popBackStack() },
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSaveExpense = viewModel::saveExpense,
                    onSaved = { navController.popBackStack() }
                )
            }

            composable(
                route = ROUTE_EDIT_EXPENSE,
                arguments = listOf(navArgument("expenseId") { type = NavType.StringType })
            ) { entry ->
                val expenseId = entry.arguments?.getString("expenseId")
                AddExpenseScreen(
                    ledgerState = ledgerState,
                    editingExpenseId = expenseId,
                    onBack = { navController.popBackStack() },
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSaveExpense = viewModel::saveExpense,
                    onEditExpense = viewModel::editExpense,
                    onSaved = { navController.popBackStack() }
                )
            }

            composable(ROUTE_ACCOUNT) {
                AccountScreen(
                    ledgerState = ledgerState,
                    session = session,
                    updateCheckState = updateCheckState,
                    onBack = { navController.popBackStack() },
                    onRetryLoad = viewModel::retrySyncOrLoad,
                    onSavePaymentDetails = viewModel::updateMyPaymentDetails,
                    onToggleRentReminders = viewModel::setRentRemindersEnabled,
                    onToggleShakeToAdd = viewModel::setShakeToAddEnabled,
                    onChangePassword = viewModel::changePassword,
                    onCheckForUpdate = viewModel::checkForUpdate,
                    onDownloadAndInstallUpdate = viewModel::downloadAndInstallUpdate,
                    onSignOut = viewModel::signOut
                )
            }
        }

        if (onMainPager) {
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
                pageOffset = pagerState.currentPage + pagerState.currentPageOffsetFraction,
                onSelectDestination = { destination ->
                    if (destination == TopLevelDestination.ACTIVITY && pagerState.currentPage != destination.ordinal) {
                        selectedActivityExpenseId = null
                    }
                    scope.launch(Dispatchers.Main.immediate) {
                        pagerState.animateScrollToPage(
                            page = destination.ordinal,
                            animationSpec = spring(
                                dampingRatio = 0.80f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
