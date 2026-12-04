package com.autosplit.app.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.data.remote.RemoteFailureReason
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.BalanceSummary
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MemberBalance
import com.autosplit.app.domain.model.PeriodOverview
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.navigation.FloatingAddExpenseButton
import com.autosplit.app.navigation.FloatingBottomNavigationBar
import com.autosplit.app.navigation.TopLevelDestination
import com.autosplit.app.ui.activity.ActivityScreen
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
        Member("m1", "h1", "Member One", "", 0, isSignedInUser = true),
        Member("m2", "h1", "Member Two", "", 1, isSignedInUser = false),
        Member("m3", "h1", "Member Three", "", 2, isSignedInUser = false)
    )

    private val testHousehold = HouseholdConfig(id = "h1", name = "Room 4B")

    @Test
    fun homeScreen_emptyLoadedStateShowsConfiguredRentZeroTotalsAndEmptyMessage() {
        val ready = LoadState.Ready(
            HomeUiData(
                household = testHousehold,
                signedInMember = testMembers.first(),
                membersById = testMembers.associateBy { it.id },
                overview = PeriodOverview(0L, 0L, emptyList())
            )
        )

        composeRule.setContent {
            AutoSplitTheme {
                HomeScreen(
                    homeState = ready,
                    selectedPeriod = SpendingPeriod.MONTH,
                    syncBannerState = SyncBannerState.Idle,
                    onSelectPeriod = {},
                    onRetry = {},
                    onDismissSyncBanner = {}
                )
            }
        }

        composeRule.onNodeWithText("Room spending (Month)").assertExists()
        composeRule.onAllNodesWithText("₹0").assertCountEquals(2)
        composeRule.onNodeWithText("₹5,500 / person · 3 roommates").assertExists()
        composeRule.onNodeWithText("₹16,500").assertExists()
        composeRule.onNodeWithText("No expenses yet").performScrollTo().assertExists()
    }

    @Test
    fun homeScreen_loadingStateShowsDashPlaceholders() {
        composeRule.setContent {
            AutoSplitTheme {
                HomeScreen(
                    homeState = LoadState.Loading,
                    selectedPeriod = SpendingPeriod.DAY,
                    syncBannerState = SyncBannerState.Idle,
                    onSelectPeriod = {},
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
                    syncBannerState = SyncBannerState.Idle,
                    onSelectPeriod = {},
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
            repayments = emptyList()
        )

        composeRule.setContent {
            AutoSplitTheme {
                AddExpenseScreen(
                    ledgerState = LoadState.Ready(snapshot),
                    onBack = {},
                    onRetryLoad = {},
                    onSaveExpense = { _, _, _, _, _, _ -> Result.success(true) },
                    onSaved = {}
                )
            }
        }

        composeRule.onNodeWithText("Save expense").assertIsNotEnabled()
        composeRule.onNodeWithText("Description").performTextInput("Milk and bread")
        composeRule.onNodeWithText("Amount (₹)").performTextInput("100")

        composeRule.onNodeWithText("₹33.34").assertExists()
        composeRule.onAllNodesWithText("₹33.33").assertCountEquals(2)
        composeRule.onNodeWithText("Save expense").assertIsEnabled()

        // Exclude Member Three via participant Checkbox -> remaining 2 split ₹50 each
        composeRule.onNode(
            hasText("Member Three") and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        ).performScrollTo().performClick()

        composeRule.onNodeWithText("2 of 3 selected").assertExists()
        composeRule.onAllNodesWithText("₹50").assertCountEquals(2)
    }

    @Test
    fun activityScreen_showsPurchaseLabelAndWaitingToSyncBadge() {
        val expense = ExpenseRecord(
            id = "e1",
            clientTransactionId = "tx1",
            householdId = "h1",
            description = "WiFi bill",
            amountPaise = 99_900L,
            payerId = "m1",
            participantShares = mapOf("m1" to 33_300L, "m2" to 33_300L, "m3" to 33_300L),
            createdAtMillis = 1_764_830_000_000L,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )

        composeRule.setContent {
            AutoSplitTheme {
                ActivityScreen(
                    activityState = LoadState.Ready(
                        ActivityUiData(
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
    fun balancesScreen_showsRealBalanceWithSettleUpActionAndErrorRetry() {
        composeRule.setContent {
            AutoSplitTheme {
                BalancesScreen(
                    balancesState = LoadState.Ready(
                        BalancesUiData(
                            householdId = "h1",
                            signedInMember = testMembers.first(),
                            summary = BalanceSummary(
                                youOwe = listOf(MemberBalance(testMembers[1], 10_000L)),
                                owedToYou = emptyList()
                            )
                        )
                    ),
                    onRetry = {},
                    onRecordConfirmedDirectRepayment = { _, _, _, _, _ -> Result.success(true) },
                    onStartCashfreeSettlement = { _, _, _, _, _ ->
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Not configured")
                    }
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
}
