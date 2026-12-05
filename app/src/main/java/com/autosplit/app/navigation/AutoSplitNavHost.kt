package com.autosplit.app.navigation

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.autosplit.app.SharedCapturePayload
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.RememberForegroundShakeDetector
import com.autosplit.app.core.motion.rememberReducedMotionEnabled
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.ui.AutoSplitViewModel
import com.autosplit.app.ui.account.AccountScreen
import com.autosplit.app.ui.activity.ActivityScreen
import com.autosplit.app.ui.activity.PurchaseDetailScreen
import com.autosplit.app.ui.addexpense.AddExpenseScreen
import com.autosplit.app.ui.balances.BalancesScreen
import com.autosplit.app.ui.bills.BillsScreen
import com.autosplit.app.ui.capture.ImportsScreen
import com.autosplit.app.ui.home.HomeScreen
import com.autosplit.app.ui.onboarding.OnboardingScreen
import com.autosplit.app.ui.theme.AutoSplitSpacing

private const val ROUTE_ADD_EXPENSE = "add_expense?focusAmount={focusAmount}"
private const val ROUTE_EDIT_EXPENSE = "edit_expense/{expenseId}"
private const val ROUTE_PURCHASE_DETAIL = "purchase_detail/{expenseId}"
private const val ROUTE_ACCOUNT = "account"
private const val ROUTE_BILLS = "bills"
private const val ROUTE_IMPORTS = "imports"

private fun topLevelIndex(route: String?): Int? {
    return TopLevelDestination.entries.firstOrNull { it.route == route }?.ordinal
}

@Composable
fun AutoSplitAppRoot(
    repository: AutoSplitRepository,
    viewModel: AutoSplitViewModel,
    shortcutAddExpenseTrigger: Int = 0,
    sharedCapturePayload: SharedCapturePayload? = null,
    onConsumeSharedPayload: () -> Unit = {}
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
                        shortcutAddExpenseTrigger = shortcutAddExpenseTrigger,
                        sharedCapturePayload = sharedCapturePayload,
                        onConsumeSharedPayload = onConsumeSharedPayload
                    )
                }
            }
        }
    }
}

/**
 * Ensures every navigation destination owns an opaque clipped surface so outgoing and incoming
 * screens never visually bleed or mix text during transitions or predictive back gestures.
 */
@Composable
private fun ScreenDestinationFrame(
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds(),
        color = MaterialTheme.colorScheme.background
    ) {
        content()
    }
}

@Composable
private fun AuthenticatedShell(
    viewModel: AutoSplitViewModel,
    shortcutAddExpenseTrigger: Int = 0,
    sharedCapturePayload: SharedCapturePayload? = null,
    onConsumeSharedPayload: () -> Unit = {}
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
    val privateInbox by viewModel.privateInboxState.collectAsStateWithLifecycle()
    val automationRules by viewModel.automationRulesState.collectAsStateWithLifecycle()

    var pendingDraftForExpense by remember { mutableStateOf<ImportedDraftRecord?>(null) }
    var pendingSharedTextForAdd by remember { mutableStateOf<String?>(null) }
    var pendingSharedImageForAdd by remember { mutableStateOf<Uri?>(null) }
    var pendingFileUriForImports by remember { mutableStateOf<Uri?>(null) }
    var pendingSharedTextForImports by remember { mutableStateOf<String?>(null) }

    var shakePulseTrigger by remember { mutableIntStateOf(0) }
    var lastHandledShortcutTrigger by remember { mutableIntStateOf(0) }

    // NavController is the single source of truth for the active top-level destination
    val selectedDestination = TopLevelDestination.entries.firstOrNull {
        currentRoute == it.route
    }
    var lastTopLevelDestination by remember { mutableStateOf(TopLevelDestination.HOME) }
    if (selectedDestination != null) {
        lastTopLevelDestination = selectedDestination
    }

    fun popBackOnce() {
        val currentState = navController.currentBackStackEntry?.lifecycle?.currentState
        if (navController.previousBackStackEntry != null &&
            (currentState == null || currentState.isAtLeast(Lifecycle.State.STARTED))
        ) {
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

    LaunchedEffect(sharedCapturePayload?.id) {
        val payload = sharedCapturePayload ?: return@LaunchedEffect
        val mime = payload.mimeType.orEmpty().lowercase()
        val uriStr = payload.streamUri?.toString().orEmpty().lowercase()
        val isDocumentForImports = mime.contains("pdf") || mime.contains("csv") || mime.contains("html") ||
            uriStr.endsWith(".pdf") || uriStr.endsWith(".csv") || uriStr.endsWith(".html")
        if (isDocumentForImports) {
            pendingFileUriForImports = payload.streamUri
            pendingSharedTextForImports = payload.text
            navController.navigate(ROUTE_IMPORTS) { launchSingleTop = true }
        } else {
            pendingSharedTextForAdd = payload.text
            pendingSharedImageForAdd = payload.streamUri
            navController.navigate("add_expense?focusAmount=false") { launchSingleTop = true }
        }
        onConsumeSharedPayload()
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
                        currentRoute == ROUTE_ACCOUNT ||
                        currentRoute == ROUTE_BILLS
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

    fun topLevelHorizontalEnter(fromIdx: Int, toIdx: Int): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        val dir = if (toIdx >= fromIdx) 1 else -1
        return slideInHorizontally(AutoSplitMotion.screenSlideTween()) { width -> dir * (width / 5) } +
            fadeIn(AutoSplitMotion.contentFadeTween(AutoSplitMotion.SCREEN_TRANSITION_MS))
    }

    fun topLevelHorizontalExit(fromIdx: Int, toIdx: Int): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        val dir = if (toIdx >= fromIdx) 1 else -1
        return slideOutHorizontally(AutoSplitMotion.screenSlideTween()) { width -> -dir * (width / 7) } +
            fadeOut(AutoSplitMotion.contentFadeTween(AutoSplitMotion.SCREEN_TRANSITION_MS - 30))
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.HOME.route,
            enterTransition = {
                val fromTab = topLevelIndex(initialState.destination.route)
                val toTab = topLevelIndex(targetState.destination.route)
                when {
                    reducedMotion -> EnterTransition.None
                    fromTab != null && toTab != null -> topLevelHorizontalEnter(fromTab, toTab)
                    else -> slideInHorizontally(AutoSplitMotion.screenSlideTween()) { it / 5 } +
                        fadeIn(AutoSplitMotion.contentFadeTween())
                }
            },
            exitTransition = {
                val fromTab = topLevelIndex(initialState.destination.route)
                val toTab = topLevelIndex(targetState.destination.route)
                when {
                    reducedMotion -> ExitTransition.None
                    fromTab != null && toTab != null -> topLevelHorizontalExit(fromTab, toTab)
                    else -> slideOutHorizontally(AutoSplitMotion.screenSlideTween()) { -it / 10 } +
                        fadeOut(AutoSplitMotion.contentFadeTween())
                }
            },
            popEnterTransition = {
                val fromTab = topLevelIndex(initialState.destination.route)
                val toTab = topLevelIndex(targetState.destination.route)
                when {
                    reducedMotion -> EnterTransition.None
                    fromTab != null && toTab != null -> topLevelHorizontalEnter(fromTab, toTab)
                    else -> slideInHorizontally(AutoSplitMotion.screenSlideTween()) { -it / 10 } +
                        fadeIn(AutoSplitMotion.contentFadeTween())
                }
            },
            popExitTransition = {
                val fromTab = topLevelIndex(initialState.destination.route)
                val toTab = topLevelIndex(targetState.destination.route)
                when {
                    reducedMotion -> ExitTransition.None
                    fromTab != null && toTab != null -> topLevelHorizontalExit(fromTab, toTab)
                    else -> slideOutHorizontally(AutoSplitMotion.screenSlideTween()) { it / 4 } +
                        fadeOut(AutoSplitMotion.contentFadeTween()) +
                        scaleOut(AutoSplitMotion.screenScaleTween(), targetScale = 0.96f)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        ) {
            composable(route = TopLevelDestination.HOME.route) {
                ScreenDestinationFrame {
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
                        onOpenAccount = {
                            navController.navigate(ROUTE_ACCOUNT) { launchSingleTop = true }
                        },
                        onOpenBills = {
                            navController.navigate(ROUTE_BILLS) { launchSingleTop = true }
                        },
                        onOpenExpenseDetail = { expenseId ->
                            navController.navigate("purchase_detail/$expenseId") { launchSingleTop = true }
                        }
                    )
                }
            }

            composable(route = TopLevelDestination.ACTIVITY.route) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                ScreenDestinationFrame {
                    ActivityScreen(
                        activityState = activityState,
                        syncBannerState = syncBannerState,
                        onRetry = viewModel::retrySyncOrLoad,
                        onDismissSyncBanner = viewModel::dismissSyncBanner,
                        onSignInAgain = viewModel::signOut,
                        onOpenExpenseDetail = { expenseId ->
                            navController.navigate("purchase_detail/$expenseId") { launchSingleTop = true }
                        },
                        onEditExpense = { editId ->
                            navController.navigate("edit_expense/$editId") { launchSingleTop = true }
                        },
                        onConfirmSettlementReceipt = viewModel::confirmSettlementReceipt
                    )
                }
            }

            composable(route = TopLevelDestination.BALANCES.route) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                ScreenDestinationFrame {
                    BalancesScreen(
                        balancesState = balancesState,
                        onRetry = viewModel::retrySyncOrLoad,
                        onReportUpiSettlementPaid = { hId, mId, opId, toId, amt, ref, provider ->
                            viewModel.reportUpiSettlementPaid(hId, mId, opId, toId, amt, ref, provider)
                        },
                        onConfirmSettlementReceipt = viewModel::confirmSettlementReceipt,
                        onStartCashfreeSettlement = viewModel::startCashfreeSettlement,
                        onOpenExpenseDetail = { expenseId ->
                            navController.navigate("purchase_detail/$expenseId") { launchSingleTop = true }
                        }
                    )
                }
            }

            composable(
                route = ROUTE_PURCHASE_DETAIL,
                arguments = listOf(navArgument("expenseId") { type = NavType.StringType })
            ) { entry ->
                val expenseId = entry.arguments?.getString("expenseId").orEmpty()
                ScreenDestinationFrame {
                    PurchaseDetailScreen(
                        ledgerState = ledgerState,
                        expenseId = expenseId,
                        onBack = ::popBackOnce,
                        onRetryLoad = viewModel::retrySyncOrLoad,
                        onEditExpense = { editId ->
                            navController.navigate("edit_expense/$editId") { launchSingleTop = true }
                        },
                        onDeleteExpense = viewModel::deleteExpense,
                        onDeleted = ::popBackOnce,
                        onRetryFailedExpense = viewModel::retryFailedExpense,
                        onDiscardFailedExpense = viewModel::discardFailedExpense
                    )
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
                // Scale + fade keeps the bottom Save CTA safely above the Android system gesture area
                // throughout the entire transition instead of translating through navigation bars.
                enterTransition = {
                    if (reducedMotion) EnterTransition.None
                    else fadeIn(AutoSplitMotion.contentFadeTween(210)) +
                        scaleIn(AutoSplitMotion.screenScaleTween(), initialScale = 0.96f)
                },
                exitTransition = {
                    if (reducedMotion) ExitTransition.None
                    else fadeOut(AutoSplitMotion.contentFadeTween(180))
                },
                popEnterTransition = {
                    if (reducedMotion) EnterTransition.None
                    else fadeIn(AutoSplitMotion.contentFadeTween(210))
                },
                popExitTransition = {
                    if (reducedMotion) ExitTransition.None
                    else fadeOut(AutoSplitMotion.contentFadeTween(190)) +
                        scaleOut(AutoSplitMotion.screenScaleTween(), targetScale = 0.96f)
                }
            ) { entry ->
                val focusAmount = entry.arguments?.getBoolean("focusAmount") ?: false
                ScreenDestinationFrame {
                    AddExpenseScreen(
                        ledgerState = ledgerState,
                        editingExpenseId = null,
                        focusAmountOnEntry = focusAmount,
                        shakePulseTrigger = shakePulseTrigger,
                        onBack = ::popBackOnce,
                        onRetryLoad = viewModel::retrySyncOrLoad,
                        onSaveExpense = { hId, mId, opId, desc, amt, pId, date, parts ->
                            viewModel.saveExpense(hId, mId, opId, desc, amt, pId, date, parts)
                        },
                        onSaveExpenseDetailed = { hId, mId, opId, desc, amt, pId, date, parts, mode, customShares, payers, details, cat, merch, note, evidenceRefs ->
                            viewModel.saveExpense(
                                householdId = hId,
                                signedInMemberId = mId,
                                clientOperationId = opId,
                                description = desc,
                                amountPaise = amt,
                                payerId = pId,
                                purchaseDateIso = date,
                                orderedParticipantIds = parts,
                                splitMode = mode,
                                customShares = customShares,
                                payerContributions = payers,
                                splitDetails = details,
                                category = cat,
                                merchant = merch,
                                notes = note,
                                evidenceRefs = evidenceRefs
                            )
                        },
                        onSaveSplitRule = viewModel::saveSplitRule,
                        onDeleteSplitRule = viewModel::deleteSplitRule,
                        initialImportedDraft = pendingDraftForExpense,
                        initialSharedText = pendingSharedTextForAdd,
                        initialSharedImageUri = pendingSharedImageForAdd,
                        onConsumeInitialCapture = {
                            pendingDraftForExpense = null
                            pendingSharedTextForAdd = null
                            pendingSharedImageForAdd = null
                        },
                        onOpenImports = {
                            navController.navigate(ROUTE_IMPORTS) { launchSingleTop = true }
                        },
                        onSaveToPrivateInbox = viewModel::saveImportedDraftToPrivateInbox,
                        onLinkEvidenceToExpense = viewModel::linkEvidenceToExistingExpense,
                        onMarkDraftShared = viewModel::markDraftShared,
                        onReportRepaymentFromCapture = viewModel::reportUpiSettlementPaid,
                        onSaved = ::popBackOnce
                    )
                }
            }

            composable(
                route = ROUTE_EDIT_EXPENSE,
                arguments = listOf(navArgument("expenseId") { type = NavType.StringType })
            ) { entry ->
                val expenseId = entry.arguments?.getString("expenseId").orEmpty()
                ScreenDestinationFrame {
                    AddExpenseScreen(
                        ledgerState = ledgerState,
                        editingExpenseId = expenseId,
                        onBack = ::popBackOnce,
                        onRetryLoad = viewModel::retrySyncOrLoad,
                        onSaveExpense = { hId, mId, opId, desc, amt, pId, date, parts ->
                            viewModel.saveExpense(hId, mId, opId, desc, amt, pId, date, parts)
                        },
                        onEditExpense = { hId, mId, eId, desc, amt, pId, date, parts ->
                            viewModel.editExpense(hId, mId, eId, desc, amt, pId, date, parts)
                        },
                        onEditExpenseDetailed = { hId, mId, eId, desc, amt, pId, date, parts, mode, customShares, payers, details, cat, merch, note ->
                            viewModel.editExpense(
                                householdId = hId,
                                signedInMemberId = mId,
                                expenseId = eId,
                                newDescription = desc,
                                newAmountPaise = amt,
                                newPayerId = pId,
                                newPurchaseDateIso = date,
                                orderedParticipantIds = parts,
                                splitMode = mode,
                                customShares = customShares,
                                payerContributions = payers,
                                splitDetails = details,
                                category = cat,
                                merchant = merch,
                                notes = note
                            )
                        },
                        onSaveSplitRule = viewModel::saveSplitRule,
                        onDeleteSplitRule = viewModel::deleteSplitRule,
                        onDeleteExpense = viewModel::deleteExpense,
                        onSaved = ::popBackOnce,
                        onDeleted = { popPastDeletedExpense(expenseId) }
                    )
                }
            }

            composable(route = ROUTE_ACCOUNT) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                ScreenDestinationFrame {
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
                        onOpenBills = {
                            navController.navigate(ROUTE_BILLS) { launchSingleTop = true }
                        },
                        onOpenImports = {
                            navController.navigate(ROUTE_IMPORTS) { launchSingleTop = true }
                        },
                        onChangePassword = viewModel::changePassword,
                        onCheckForUpdate = viewModel::checkForUpdate,
                        onDownloadAndInstallUpdate = viewModel::downloadAndInstallUpdate,
                        onSignOut = viewModel::signOut
                    )
                }
            }

            composable(route = ROUTE_BILLS) {
                LaunchedEffect(Unit) {
                    viewModel.retrySyncOrLoad()
                }
                ScreenDestinationFrame {
                    BillsScreen(
                        ledgerState = ledgerState,
                        onBack = ::popBackOnce,
                        onRetryLoad = viewModel::retrySyncOrLoad,
                        onMarkMyRentPaid = viewModel::markMyRentPaid
                    )
                }
            }

            composable(route = ROUTE_IMPORTS) {
                ScreenDestinationFrame {
                    ImportsScreen(
                        ledgerState = ledgerState,
                        privateInbox = privateInbox,
                        automationRules = automationRules,
                        initialFileUri = pendingFileUriForImports,
                        initialSharedText = pendingSharedTextForImports,
                        onConsumeInitialPayload = {
                            pendingFileUriForImports = null
                            pendingSharedTextForImports = null
                        },
                        onBack = ::popBackOnce,
                        onPromoteDraftToExpense = { draft ->
                            pendingDraftForExpense = draft
                            navController.navigate("add_expense?focusAmount=false") { launchSingleTop = true }
                        },
                        onSaveStatementRows = viewModel::saveStatementRowsToPrivateInbox,
                        onSaveSingleDraft = viewModel::saveImportedDraftToPrivateInbox,
                        onLinkEvidenceToExpense = viewModel::linkEvidenceToExistingExpense,
                        onDismissDraft = viewModel::dismissImportedDraft,
                        onSaveAutomationRule = viewModel::saveAutomationRule,
                        onToggleAutomationRule = viewModel::toggleAutomationRule,
                        onUndoAutomationRule = viewModel::undoAutomationRule,
                        onDeleteAutomationRule = viewModel::deleteAutomationRule
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = selectedDestination != null,
            enter = if (reducedMotion) EnterTransition.None else {
                fadeIn(AutoSplitMotion.contentFadeTween(180)) +
                    scaleIn(AutoSplitMotion.screenScaleTween(), initialScale = 0.95f)
            },
            exit = if (reducedMotion) ExitTransition.None else {
                fadeOut(AutoSplitMotion.contentFadeTween(140)) +
                    scaleOut(AutoSplitMotion.screenScaleTween(), targetScale = 0.95f)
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
        ) {
            FloatingAddExpenseButton(
                onClick = {
                    navController.navigate("add_expense?focusAmount=false") {
                        launchSingleTop = true
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = selectedDestination != null,
            enter = if (reducedMotion) EnterTransition.None else {
                fadeIn(AutoSplitMotion.contentFadeTween(180)) +
                    scaleIn(AutoSplitMotion.screenScaleTween(), initialScale = 0.96f)
            },
            exit = if (reducedMotion) ExitTransition.None else {
                fadeOut(AutoSplitMotion.contentFadeTween(140)) +
                    scaleOut(AutoSplitMotion.screenScaleTween(), targetScale = 0.96f)
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingBottomNavigationBar(
                selectedDestination = selectedDestination ?: lastTopLevelDestination,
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
                }
            )
        }
    }
}
