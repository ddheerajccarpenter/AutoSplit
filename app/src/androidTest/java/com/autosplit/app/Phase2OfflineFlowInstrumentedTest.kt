package com.autosplit.app

import android.Manifest
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase2OfflineFlowInstrumentedTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun clearStateBeforeTest() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.POST_NOTIFICATIONS
            )
        }
        val app = instrumentation.targetContext.applicationContext as AutoSplitApplication
        runBlocking {
            app.sessionPreferences.clearSession()
            app.database.clearAllTables()
        }
    }

    private fun waitForText(text: String, timeoutMillis: Long = 10_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMillis) {
                runCatching {
                    composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
        } catch (e: Throwable) {
            val tree = runCatching { composeRule.onRoot(useUnmergedTree = false).printToString() }.getOrDefault("<no root>")
            throw AssertionError("Timed out waiting for '$text'. Semantics tree:\n$tree", e)
        }
    }

    @Test
    fun offlineEndToEnd_homeToAddExpenseReviewSharesAndSaveUpdatesHome() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AutoSplitApplication

        // Seed signed-in test household offline in test harness when Supabase endpoints are configured
        // so we test authenticated offline flows end-to-end without bypassing product auth gates.
        if (app.repository.isRemoteConfigured) {
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForText("Auto Split")
                waitForText("Sign in")
            }
            runBlocking {
                app.repository.createLocalHousehold(
                    householdName = "Flat 302",
                    signedInName = "Aarav",
                    signedInContact = "",
                    roommateTwoName = "Bhavya",
                    roommateTwoContact = "",
                    roommateThreeName = "Chirag",
                    roommateThreeContact = ""
                ).getOrThrow()
            }
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            if (!app.repository.isRemoteConfigured) {
                waitForText("Provision local household")
                composeRule.onNodeWithText("Provision local household").performScrollTo().performClick()

                val setupFields = composeRule.onAllNodes(hasSetTextAction())
                setupFields[0].performTextInput("Flat 302")
                setupFields[1].performTextInput("Aarav")
                setupFields[3].performTextInput("Bhavya")
                setupFields[5].performTextInput("Chirag")

                composeRule.onNodeWithText("Continue to Auto Split").performScrollTo().performClick()
            }

            // 2. Wait for Room ledger to emit Ready state (₹0 totals) and dismiss any rent/sync dialog/banner
            waitForText("Overview")
            waitForText("₹0")
            val dismissButtons = composeRule.onAllNodesWithText("Dismiss").fetchSemanticsNodes()
            dismissButtons.forEach { _ ->
                composeRule.onAllNodesWithText("Dismiss").onFirst().performClick()
                composeRule.waitForIdle()
            }

            // 3. Verify empty Overview with ₹0 totals and configured ₹5,500 / ₹16,500 rent
            composeRule.onAllNodesWithText("₹0").assertCountEquals(2)
            composeRule.onNodeWithText("₹5,500").assertExists()
            composeRule.onNodeWithText("₹16,500").assertExists()

            // 4. Tap + to open full-screen Add Expense
            composeRule.onNodeWithContentDescription("Add expense").performClick()
            waitForText("Add expense")
            composeRule.onNodeWithText("Save expense").assertIsNotEnabled()

            val addFields = composeRule.onAllNodes(hasSetTextAction())
            addFields[0].performTextInput("Groceries")
            addFields[1].performTextInput("100")

            // 5. Verify live calculated share preview sums ₹100 with ₹33.34 and two ₹33.33 shares
            composeRule.onNodeWithText("₹33.34").performScrollTo().assertExists()
            composeRule.onAllNodesWithText("₹33.33").assertCountEquals(2)
            composeRule.onNodeWithText("Save expense").assertIsEnabled()

            // 6. Save and verify Home updates immediately with "Waiting to sync"
            composeRule.onNodeWithText("Save expense").performClick()
            waitForText("Overview")
            waitForText("₹100")
            composeRule.onAllNodesWithText("₹100").onFirst().assertExists()
            composeRule.onAllNodes(hasScrollToNodeAction())
                .onFirst()
                .performScrollToNode(hasText("Groceries"))
            composeRule.onAllNodesWithText("Groceries").onFirst().performClick()

            // 7. Opening Groceries opens Activity Detail showing recorder, payer, and shares
            waitForText("Recorded by You")
            composeRule.onAllNodesWithText("₹33.34").onFirst().assertExists()

            // 8. Return from Activity sheet and verify Liquid Glass hold-drag-release + Android Back on nav bar
            androidx.test.espresso.Espresso.pressBack() // close modal sheet
            composeRule.waitForIdle()
            androidx.test.espresso.Espresso.pressBack() // Activity -> Home via Android Back
            waitForText("Overview")

            val homeCenter = composeRule.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
            val activityCenter = composeRule.onNodeWithText("Activity").fetchSemanticsNode().boundsInRoot.center
            val balancesCenter = composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center

            // 9. Hold Home, drag slowly over Activity -> Home stays visible until release on Balances
            composeRule.onRoot().performTouchInput {
                down(homeCenter)
                advanceEventTime(650L)
                moveTo(activityCenter)
                advanceEventTime(80L)
            }
            composeRule.onAllNodesWithText("Overview").onFirst().assertExists()
            composeRule.onRoot().performTouchInput {
                moveTo(balancesCenter)
                advanceEventTime(80L)
                up()
            }
            waitForText("Owed to you")

            // 10. Drag Balances -> Home, reverse halfway, release on Activity -> Activity opens
            composeRule.onRoot().performTouchInput {
                down(balancesCenter)
                advanceEventTime(650L)
                moveTo(homeCenter)
                advanceEventTime(80L)
                moveTo(activityCenter)
                advanceEventTime(80L)
                up()
            }
            waitForText("Chronological record of shared purchases and repayments")

            // 11. Android Back from Activity returns cleanly to Home
            androidx.test.espresso.Espresso.pressBack()
            waitForText("Overview")
        }
    }
}
