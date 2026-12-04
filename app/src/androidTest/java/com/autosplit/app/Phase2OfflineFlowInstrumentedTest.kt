package com.autosplit.app

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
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
    fun offlineEndToEnd_dayDefault_backRoutes_themeSwitch_and_deleteLifecycle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AutoSplitApplication

        // Seed signed-in test household offline in test harness when Supabase endpoints are configured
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

            // 1. Fresh launch selects Day, displays Today + zero totals, and removes Monthly rent card from Home
            waitForText("Overview")
            waitForText("₹0")
            val dismissButtons = composeRule.onAllNodesWithText("Dismiss").fetchSemanticsNodes()
            dismissButtons.forEach { _ ->
                composeRule.onAllNodesWithText("Dismiss").onFirst().performClick()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithText("Day").assertIsSelected()
            composeRule.onAllNodesWithText("₹0").assertCountEquals(2)
            composeRule.onNodeWithText("Monthly rent").assertDoesNotExist()
            composeRule.onNodeWithText("Your rent").assertDoesNotExist()

            // Switch intentionally to Week before adding an expense -> returning must keep Week selected
            composeRule.onNodeWithText("Week").performClick()
            composeRule.onNodeWithText("Week").assertIsSelected()

            // 2. Tap + to open full-screen Add Expense
            composeRule.onNodeWithContentDescription("Add expense").performClick()
            waitForText("Add expense")
            composeRule.onNodeWithText("Save expense").assertIsNotEnabled()

            val addFields = composeRule.onAllNodes(hasSetTextAction())
            addFields[0].performTextInput("Groceries")
            addFields[1].performTextInput("100")

            composeRule.onNodeWithText("₹33.34").performScrollTo().assertExists()
            composeRule.onAllNodesWithText("₹33.33").assertCountEquals(2)
            composeRule.onNodeWithText("Save expense").assertIsEnabled()

            composeRule.onNodeWithText("Save expense").performClick()
            waitForText("Overview")
            composeRule.onNodeWithText("Week").assertIsSelected()
            waitForText("₹100")

            // 3. Home -> Purchase details -> Edit -> unsaved guard Keep editing / Discard -> Details -> Home (still Week!)
            composeRule.onAllNodes(hasScrollToNodeAction())
                .onFirst()
                .performScrollToNode(hasText("Groceries"))
            composeRule.onAllNodesWithText("Groceries").onFirst().performClick()
            waitForText("Purchase details")
            composeRule.onAllNodesWithText("₹33.34").onFirst().assertExists()

            composeRule.onNodeWithText("Edit purchase").performScrollTo().performClick()
            waitForText("Edit expense")
            composeRule.onAllNodes(hasSetTextAction())[0].performTextInput(" extra")
            androidx.test.espresso.Espresso.pressBack()
            waitForText("Discard changes?")
            composeRule.onNodeWithText("Keep editing").performClick()
            composeRule.onNodeWithText("Groceries extra").assertExists()

            androidx.test.espresso.Espresso.pressBack()
            waitForText("Discard changes?")
            composeRule.onNodeWithText("Discard").performClick()
            waitForText("Purchase details")
            composeRule.onNodeWithText("Groceries").assertExists()

            androidx.test.espresso.Espresso.pressBack()
            waitForText("Overview")
            composeRule.onNodeWithText("Week").assertIsSelected()

            // 4. Liquid Glass hold-drag-release across tabs
            val homeCenter = composeRule.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
            val activityCenter = composeRule.onNodeWithText("Activity").fetchSemanticsNode().boundsInRoot.center
            val balancesCenter = composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center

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

            // 5. Activity -> Filter -> Purchase details -> Edit -> Back returns to Details -> Back preserves filter on Activity
            composeRule.onNodeWithText("Purchases").performClick()
            composeRule.onNodeWithText("Purchases").assertIsSelected()
            composeRule.onAllNodesWithText("Groceries").onFirst().performClick()
            waitForText("Purchase details")
            composeRule.onNodeWithText("Edit purchase").performScrollTo().performClick()
            waitForText("Edit expense")
            androidx.test.espresso.Espresso.pressBack()
            waitForText("Purchase details")
            androidx.test.espresso.Espresso.pressBack()
            waitForText("Chronological record of shared purchases and repayments")
            composeRule.onNodeWithText("Purchases").assertIsSelected()

            // 6. Direct Edit from Activity list -> Edit -> Delete purchase skips Details and returns to Activity
            composeRule.onNodeWithContentDescription("Edit Groceries").performClick()
            waitForText("Edit expense")
            composeRule.onNodeWithContentDescription("Delete purchase").performClick()
            waitForText("Delete purchase?")
            composeRule.onAllNodesWithText("Delete").onLast().performClick()
            waitForText("Chronological record of shared purchases and repayments")
            waitForText("No matching activity")

            // 7. Return to Home and verify ₹0 after deletion, plus Account Dark mode + Monthly rent access
            androidx.test.espresso.Espresso.pressBack()
            waitForText("Overview")
            composeRule.onAllNodesWithText("₹0").assertCountEquals(2)

            composeRule.onNodeWithContentDescription("Account and payment details").performClick()
            waitForText("Appearance")
            composeRule.onNodeWithText("Dark").performScrollTo().performClick()
            composeRule.onNodeWithText("Dark").assertIsSelected()
            composeRule.onNodeWithText("Monthly rent").performScrollTo().assertExists()
            androidx.test.espresso.Espresso.pressBack()
            waitForText("Overview")
        }

        // 8. Opening Add Expense launcher shortcut Intent goes straight to Add expense even on fresh launch
        val shortcutIntent = Intent(instrumentation.targetContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_ADD_EXPENSE
        }
        ActivityScenario.launch<MainActivity>(shortcutIntent).use {
            waitForText("Add expense")
        }
    }
}
