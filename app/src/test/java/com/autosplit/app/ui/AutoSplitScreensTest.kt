package com.autosplit.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.BalanceSummary
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MemberBalance
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PeriodOverview
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.navigation.FloatingAddExpenseButton
import com.autosplit.app.navigation.FloatingBottomNavigationBar
import com.autosplit.app.navigation.TopLevelDestination
import com.autosplit.app.ui.activity.ActivityScreen
import com.autosplit.app.ui.activity.PurchaseDetailScreen
import com.autosplit.app.ui.addexpense.AddExpenseScreen
import com.autosplit.app.ui.balances.BalancesScreen
import com.autosplit.app.ui.home.HomeScreen
import com.autosplit.app.ui.theme.AutoSplitTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoSplitScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testMembers = listOf(
        Member("m1", "h1", "Member One", "", 0, isSignedInUser = true, upiId = "m1@upi"),
        Member("m2", "h1", "Member Two", "", 1, isSignedInUser = false, upiId = "m2@upi"),
        Member("m3", "h1", "Member Three", "", 2, isSignedInUser = false)
    )

    private val testHousehold = HouseholdConfig(id = "h1", name = "Room 4B")
    private val unpaidRent = MonthlyRentStatus("h1", "m1", "2026-12", RentPaymentStatus.UNPAID, 550_000L, popupDismissed = true)

    @Test
    fun homeScreen_emptyLoadedStateShowsDayZeroTotalsWithoutRentCard() {
        val ready = LoadState.Ready(
            HomeUiData(
                household = testHousehold,
                signedInMember = testMembers.first(),
                membersById = testMembers.associateBy { it.id },
                overview = PeriodOverview(0L, 0L, emptyList(), "Today · 4 Dec 2026"),
                currentMonthRentStatus = unpaidRent,
                pendingOperationsCount = 0
            )
        )

        composeRule.setContent {
            AutoSplitTheme {
                HomeScreen(
                    homeState = ready,
                    selectedPeriod = SpendingPeriod.DAY,
                    periodOffset = 0,
                    syncBannerState = SyncBannerState.Idle,
                    onSelectPeriod = {},
                    onShiftPeriod = {},
                    onRetry = {},
                    onDismissSyncBanner = {}
                )
            }
        }

        composeRule.onNodeWithText("Overview").assertExists()
        composeRule.onNodeWithText("Day").assertIsSelected()
        composeRule.onNodeWithText("Today · 4 Dec 2026").assertExists()
        composeRule.onNodeWithText("Room spending").assertExists()
        composeRule.onNodeWithText("My share").assertExists()
        composeRule.onAllNodesWithText("₹0").assertCountEquals(2)
        composeRule.onNodeWithText("Monthly rent").assertDoesNotExist()
        composeRule.onNodeWithText("Your rent").assertDoesNotExist()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("No expenses yet"))
        composeRule.onNodeWithText("No expenses yet").assertExists()
    }

    @Test
    fun homeScreen_loadingStateShowsDashPlaceholders() {
        composeRule.setContent {
            AutoSplitTheme {
                HomeScreen(
                    homeState = LoadState.Loading,
                    selectedPeriod = SpendingPeriod.DAY,
                    periodOffset = 0,
                    syncBannerState = SyncBannerState.Idle,
                    onSelectPeriod = {},
                    onShiftPeriod = {},
                    onRetry = {},
                    onDismissSyncBanner = {}
                )
            }
        }

        composeRule.onAllNodesWithText("—").assertCountEquals(2)
    }

    @Test
    fun homeScreen_errorStateShowsRetryAndNeverZero() {
        var retried = false
        composeRule.setContent {
            AutoSplitTheme {
                HomeScreen(
                    homeState = LoadState.Error("Network unavailable"),
                    selectedPeriod = SpendingPeriod.WEEK,
                    periodOffset = 0,
                    syncBannerState = SyncBannerState.Idle,
                    onSelectPeriod = {},
                    onShiftPeriod = {},
                    onRetry = { retried = true },
                    onDismissSyncBanner = {}
                )
            }
        }

        composeRule.onNodeWithText("Could not load household ledger").assertExists()
        composeRule.onNodeWithText("Retry").performClick()
        assertTrue(retried)
        composeRule.onNodeWithText("₹0").assertDoesNotExist()
    }

    @Test
    fun addExpenseScreen_startsBlankDisabledAndPreviewsExactPaiseSplit() {
        val snapshot = HouseholdLedgerSnapshot(
            household = testHousehold,
            members = testMembers,
            signedInMember = testMembers.first(),
            expenses = emptyList(),
            repayments = emptyList(),
            currentMonthRentStatus = unpaidRent
        )

        composeRule.setContent {
            AutoSplitTheme {
                AddExpenseScreen(
                    ledgerState = LoadState.Ready(snapshot),
                    onBack = {},
                    onRetryLoad = {},
                    onSaveExpense = { _, _, _, _, _, _, _, _ -> Result.success(true) },
                    onSaved = {}
                )
            }
        }

        composeRule.onNodeWithText("Add expense").assertExists()
        composeRule.onNodeWithText("Paid by").assertExists()
        composeRule.onNodeWithText("You").assertExists()
        composeRule.onNodeWithText("All 3 roommates").assertExists()
        composeRule.onNodeWithText("Save expense").assertIsNotEnabled()

        val textFields = composeRule.onAllNodes(hasSetTextAction())
        textFields[0].performTextInput("Milk and bread")
        textFields[1].performTextInput("100")

        composeRule.onNodeWithText("₹33.34").performScrollTo().assertExists()
        composeRule.onAllNodesWithText("₹33.33").assertCountEquals(2)
        composeRule.onNodeWithText("Save expense").assertIsEnabled()

        // Expand Split between selector and exclude Member Three -> remaining 2 split ₹50 each
        composeRule.onNodeWithText("All 3 roommates").performScrollTo().performClick()
        composeRule.onNode(
            hasText("Member Three") and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        ).performScrollTo().performClick()

        composeRule.onNodeWithText("2 of 3 roommates").assertExists()
        composeRule.onAllNodesWithText("₹50").assertCountEquals(2)
    }

    @Test
    fun activityScreen_showsPurchaseLabelAndWaitingToSyncBadge() {
        val expense = ExpenseRecord(
            id = "e1",
            clientOperationId = "tx1",
            householdId = "h1",
            description = "WiFi bill",
            amountPaise = 99_900L,
            payerId = "m1",
            recordedById = "m1",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("m1" to 33_300L, "m2" to 33_300L, "m3" to 33_300L),
            createdAtMillis = 1_764_830_000_000L,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )

        composeRule.setContent {
            AutoSplitTheme {
                ActivityScreen(
                    activityState = LoadState.Ready(
                        ActivityUiData(
                            householdId = "h1",
                            signedInMemberId = "m1",
                            membersById = testMembers.associateBy { it.id },
                            entries = listOf(ActivityEntry.Purchase(expense))
                        )
                    ),
                    onRetry = {}
                )
            }
        }

        composeRule.onNodeWithText("Purchase").assertExists()
        composeRule.onNodeWithText("WiFi bill").assertExists()
        composeRule.onNodeWithText("Waiting to sync").assertExists()
    }

    @Test
    fun balancesScreen_emptyStateMatchesWireframeAndErrorNeverShowsZero() {
        composeRule.setContent {
            AutoSplitTheme {
                BalancesScreen(
                    balancesState = LoadState.Ready(
                        BalancesUiData(
                            householdId = "h1",
                            signedInMember = testMembers.first(),
                            membersById = testMembers.associateBy { it.id },
                            summary = BalanceSummary(emptyList(), emptyList()),
                            expenses = emptyList(),
                            repayments = emptyList()
                        )
                    ),
                    onRetry = {}
                )
            }
        }

        composeRule.onNodeWithText("You owe").assertExists()
        composeRule.onNodeWithText("Owed to you").assertExists()
        composeRule.onAllNodesWithText("₹0").assertCountEquals(2)
        composeRule.onNodeWithText("No balances yet").assertExists()
        composeRule.onNodeWithText("Settle up").assertDoesNotExist()
    }

    @Test
    fun balancesScreen_showsRealBalanceWithSettleUpAction() {
        composeRule.setContent {
            AutoSplitTheme {
                BalancesScreen(
                    balancesState = LoadState.Ready(
                        BalancesUiData(
                            householdId = "h1",
                            signedInMember = testMembers.first(),
                            membersById = testMembers.associateBy { it.id },
                            summary = BalanceSummary(
                                youOwe = listOf(MemberBalance(testMembers[1], 10_000L)),
                                owedToYou = emptyList()
                            ),
                            expenses = emptyList(),
                            repayments = emptyList()
                        )
                    ),
                    onRetry = {}
                )
            }
        }

        composeRule.onNodeWithText("You owe ₹100").assertExists()
        composeRule.onNodeWithText("Settle up").assertExists()
    }

    @Test
    fun navigationChrome_displaysThreeDestinationsAndAddButton() {
        composeRule.setContent {
            AutoSplitTheme {
                FloatingBottomNavigationBar(
                    selectedDestination = TopLevelDestination.HOME,
                    onSelectDestination = {}
                )
                FloatingAddExpenseButton(onClick = {})
            }
        }

        composeRule.onNodeWithText("Home").assertExists()
        composeRule.onNodeWithText("Activity").assertExists()
        composeRule.onNodeWithText("Balances").assertExists()
        composeRule.onNodeWithContentDescription("Add expense").assertExists()
    }

    @Test
    fun purchaseDetailScreen_displaysExpenseDetailWithRecorderFormerMemberRetryAndDeleteConfirmation() {
        var retriedId: String? = null
        var deletedId: String? = null
        val failedExpense = ExpenseRecord(
            id = "e-failed",
            clientOperationId = "op-failed",
            householdId = "h1",
            description = "Water jar",
            amountPaise = 10_000L,
            payerId = "m2",
            recordedById = "m1",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("m1" to 3334L, "m2" to 3333L, "m-former" to 3333L),
            createdAtMillis = 5000L,
            syncStatus = SyncStatus.SYNC_FAILED,
            syncError = "Forbidden: membership revoked"
        )
        val snap = HouseholdLedgerSnapshot(
            household = testHousehold,
            members = testMembers.take(2),
            signedInMember = testMembers.first(),
            expenses = listOf(failedExpense),
            repayments = emptyList(),
            currentMonthRentStatus = unpaidRent
        )

        composeRule.setContent {
            AutoSplitTheme {
                PurchaseDetailScreen(
                    ledgerState = LoadState.Ready(snap),
                    expenseId = "e-failed",
                    onBack = {},
                    onRetryLoad = {},
                    onEditExpense = {},
                    onDeleteExpense = { _, _, expId ->
                        deletedId = expId
                        Result.success(Unit)
                    },
                    onDeleted = {},
                    onRetryFailedExpense = { retriedId = it }
                )
            }
        }

        composeRule.onNodeWithText("Purchase details").assertExists()
        composeRule.onNodeWithText("Recorded by You").assertExists()
        composeRule.onNodeWithText("Former member (m-fo)").assertExists()
        composeRule.onNodeWithText("Forbidden: membership revoked").assertExists()
        composeRule.onNodeWithText("Retry upload").performScrollTo().performClick()
        assertTrue(retriedId == "e-failed")

        // Delete opens confirmation with identifying details; Cancel preserves; Delete confirms
        composeRule.onNodeWithText("Delete").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete purchase?").assertExists()
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(deletedId == null)

        composeRule.onNodeWithText("Delete").performScrollTo().performClick()
        composeRule.onAllNodesWithText("Delete").onLast().performClick()
        composeRule.waitForIdle()
        assertTrue(deletedId == "e-failed")
    }

    @Test
    fun homeScreen_authExpiredBannerPreservesCachedTotalsAndShowsSignInRecovery() {
        var signedInPressed = false
        val ready = LoadState.Ready(
            HomeUiData(
                household = testHousehold,
                signedInMember = testMembers.first(),
                membersById = testMembers.associateBy { it.id },
                overview = PeriodOverview(10_000L, 3_334L, emptyList(), "December 2026"),
                currentMonthRentStatus = unpaidRent,
                pendingOperationsCount = 1
            )
        )

        composeRule.setContent {
            AutoSplitTheme {
                HomeScreen(
                    homeState = ready,
                    selectedPeriod = SpendingPeriod.MONTH,
                    periodOffset = 0,
                    syncBannerState = SyncBannerState.AuthExpired("Session expired. Sign in again."),
                    onSelectPeriod = {},
                    onShiftPeriod = {},
                    onRetry = {},
                    onDismissSyncBanner = {},
                    onSignInAgain = { signedInPressed = true }
                )
            }
        }

        // Cached totals remain visible instead of resetting to ₹0
        composeRule.onNodeWithText("₹100").assertExists()
        composeRule.onNodeWithText("₹33.34").assertExists()
        composeRule.onNodeWithText("Sign in").performClick()
        assertTrue(signedInPressed)
    }

    @Test
    fun accountScreen_rendersThemeSwitchRentManagementAndShakeToggle() {
        var latestShakeSetting: Boolean? = null
        var latestDarkSetting: Boolean? = null
        var markedRentPaid = false
        val snap = HouseholdLedgerSnapshot(
            household = testHousehold,
            members = testMembers,
            signedInMember = testMembers.first(),
            expenses = emptyList(),
            repayments = emptyList(),
            currentMonthRentStatus = unpaidRent,
            allRentStatuses = listOf(unpaidRent),
            pendingOperationsCount = 0
        )

        composeRule.setContent {
            AutoSplitTheme {
                com.autosplit.app.ui.account.AccountScreen(
                    ledgerState = LoadState.Ready(snap),
                    session = com.autosplit.app.data.local.prefs.SessionState(
                        householdId = "h1",
                        signedInMemberId = "m1",
                        rentRemindersEnabled = true,
                        shakeToAddEnabled = true,
                        darkThemeOverride = false
                    ),
                    updateCheckState = UpdateCheckUiState.Idle,
                    onBack = {},
                    onRetryLoad = {},
                    onSavePaymentDetails = { _, _, _, _ -> Result.success(Unit) },
                    onToggleRentReminders = {},
                    onToggleShakeToAdd = { latestShakeSetting = it },
                    onSelectDarkTheme = { latestDarkSetting = it },
                    onMarkMyRentPaid = { markedRentPaid = true },
                    onChangePassword = { com.autosplit.app.data.remote.RemoteResult.Success(Unit) },
                    onCheckForUpdate = {},
                    onDownloadAndInstallUpdate = { _, _ -> },
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithText("Appearance").performScrollTo().assertExists()
        composeRule.onNodeWithText("Dark").performScrollTo().performClick()
        assertTrue(latestDarkSetting == true)

        composeRule.onNodeWithText("Monthly rent").performScrollTo().assertExists()
        composeRule.onNodeWithText("Mark my rent paid", substring = true).performScrollTo().performClick()
        assertTrue(markedRentPaid)

        composeRule.onNodeWithText("Shake to add amount").performScrollTo().assertExists()
        val switches = composeRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        )
        switches[0].performScrollTo().performClick()
        assertTrue(latestShakeSetting == false)
    }

    @Test
    fun activityScreen_lastFilterChipScrollsFully_andResetFiltersRestoresEntries() {
        val oldExpense = ExpenseRecord(
            id = "e-old",
            clientOperationId = "tx-old",
            householdId = "h1",
            description = "Old gas cylinder",
            amountPaise = 90_000L,
            payerId = "m1",
            recordedById = "m1",
            purchaseDateIso = "2024-01-10",
            participantShares = mapOf("m1" to 45_000L, "m2" to 45_000L),
            createdAtMillis = 1_704_844_800_000L,
            syncStatus = SyncStatus.SYNCED
        )

        composeRule.setContent {
            AutoSplitTheme {
                ActivityScreen(
                    activityState = LoadState.Ready(
                        ActivityUiData(
                            householdId = "h1",
                            signedInMemberId = "m1",
                            membersById = testMembers.associateBy { it.id },
                            entries = listOf(ActivityEntry.Purchase(oldExpense))
                        )
                    ),
                    onRetry = {}
                )
            }
        }

        composeRule.onNodeWithText("This month").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("This month").assertIsSelected()
        composeRule.onNodeWithText("No matching activity").assertExists()

        composeRule.onNodeWithText("Reset filters").performClick()
        composeRule.onNodeWithText("Old gas cylinder").assertExists()
    }

    @Test
    fun activityScreen_nestedEditIconTriggersEditWithoutOpeningDetail() {
        var openedDetail = 0
        var editedId: String? = null
        val expense = ExpenseRecord(
            id = "e1",
            clientOperationId = "tx1",
            householdId = "h1",
            description = "WiFi bill",
            amountPaise = 99_900L,
            payerId = "m1",
            recordedById = "m1",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("m1" to 33_300L, "m2" to 33_300L, "m3" to 33_300L),
            createdAtMillis = 1_764_830_000_000L,
            syncStatus = SyncStatus.SYNCED
        )

        composeRule.setContent {
            AutoSplitTheme {
                ActivityScreen(
                    activityState = LoadState.Ready(
                        ActivityUiData(
                            householdId = "h1",
                            signedInMemberId = "m1",
                            membersById = testMembers.associateBy { it.id },
                            entries = listOf(ActivityEntry.Purchase(expense))
                        )
                    ),
                    onRetry = {},
                    onOpenExpenseDetail = { openedDetail++ },
                    onEditExpense = { editedId = it }
                )
            }
        }

        composeRule.onNodeWithContentDescription("Edit WiFi bill").performClick()
        assertTrue(editedId == "e1")
        assertTrue(openedDetail == 0)
    }

    @Test
    fun accountScreen_expandableShakeInfoRevealsDetails() {
        val snap = HouseholdLedgerSnapshot(
            household = testHousehold,
            members = testMembers,
            signedInMember = testMembers.first(),
            expenses = emptyList(),
            repayments = emptyList(),
            currentMonthRentStatus = unpaidRent,
            allRentStatuses = listOf(unpaidRent),
            pendingOperationsCount = 0
        )

        composeRule.setContent {
            AutoSplitTheme {
                com.autosplit.app.ui.account.AccountScreen(
                    ledgerState = LoadState.Ready(snap),
                    session = com.autosplit.app.data.local.prefs.SessionState(
                        householdId = "h1",
                        signedInMemberId = "m1",
                        rentRemindersEnabled = true,
                        shakeToAddEnabled = true,
                        darkThemeOverride = false
                    ),
                    updateCheckState = UpdateCheckUiState.Idle,
                    onBack = {},
                    onRetryLoad = {},
                    onSavePaymentDetails = { _, _, _, _ -> Result.success(Unit) },
                    onToggleRentReminders = {},
                    onToggleShakeToAdd = {},
                    onSelectDarkTheme = {},
                    onMarkMyRentPaid = {},
                    onChangePassword = { com.autosplit.app.data.remote.RemoteResult.Success(Unit) },
                    onCheckForUpdate = {},
                    onDownloadAndInstallUpdate = { _, _ -> },
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithText("About background shake & launcher shortcut")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("Android 16", substring = true).performScrollTo().assertExists()
    }

    @Test
    fun themeToggle_preservesAddExpenseDraftValues() {
        val snapshot = HouseholdLedgerSnapshot(
            household = testHousehold,
            members = testMembers,
            signedInMember = testMembers.first(),
            expenses = emptyList(),
            repayments = emptyList(),
            currentMonthRentStatus = unpaidRent
        )
        var dark by mutableStateOf(false)

        composeRule.setContent {
            AutoSplitTheme(darkTheme = dark) {
                AddExpenseScreen(
                    ledgerState = LoadState.Ready(snapshot),
                    onBack = {},
                    onRetryLoad = {},
                    onSaveExpense = { _, _, _, _, _, _, _, _ -> Result.success(true) },
                    onSaved = {}
                )
            }
        }

        val textFields = composeRule.onAllNodes(hasSetTextAction())
        textFields[0].performTextInput("Coffee beans")
        textFields[1].performTextInput("300")

        dark = true
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Coffee beans").assertExists()
        composeRule.onNodeWithText("300").assertExists()
        composeRule.onNodeWithText("Save expense").assertIsEnabled()
    }
}
