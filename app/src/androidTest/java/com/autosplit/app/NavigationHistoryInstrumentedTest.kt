package com.autosplit.app

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies real MainActivity navigation history, predictive-back dirty-draft interception,
 * and theme persistence across nested screens on a live Android runtime.
 */
@RunWith(AndroidJUnit4::class)
class NavigationHistoryInstrumentedTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun seedOfflineHousehold() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AutoSplitApplication
        runBlocking {
            app.sessionPreferences.clearSession()
            app.database.clearAllTables()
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

    private fun waitForText(text: String, timeoutMillis: Long = 10_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            runCatching {
                composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
    }

    @Test
    fun activityToDetailToEdit_backStackAndDiscardGuardAndThemeSwitchWork() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Overview")

            // Add one real expense via UI
            composeRule.onNodeWithContentDescription("Add expense").performClick()
            waitForText("Add expense")
            val addFields = composeRule.onAllNodes(hasSetTextAction())
            addFields[0].performTextInput("Dinner")
            addFields[1].performTextInput("300")
            Espresso.closeSoftKeyboard()
            composeRule.onNodeWithText("Save expense").performClick()
            waitForText("Overview")

            // Navigate to Activity -> Purchase details -> Edit expense
            composeRule.onNodeWithText("Activity").performClick()
            waitForText("Chronological record of shared purchases and repayments")
            composeRule.onAllNodesWithText("Dinner").onFirst().performClick()
            waitForText("Purchase details")

            composeRule.onNodeWithText("Edit purchase").performScrollTo().performClick()
            waitForText("Edit expense")

            // Edit description, close IME, press Back -> Discard dialog intercepts
            composeRule.onAllNodes(hasSetTextAction())[0].performTextReplacement("Dinner updated")
            Espresso.closeSoftKeyboard()
            Espresso.pressBack()
            waitForText("Discard changes?")

            composeRule.onNodeWithText("Keep editing").performClick()
            composeRule.onNodeWithText("Dinner updated").assertExists()

            // Discard returns to Purchase details (not Home)
            Espresso.pressBack()
            waitForText("Discard changes?")
            composeRule.onNodeWithText("Discard").performClick()
            waitForText("Purchase details")
            composeRule.onNodeWithText("Dinner").assertExists()

            // Back from Purchase details returns to Activity (not Home)
            Espresso.pressBack()
            waitForText("Chronological record of shared purchases and repayments")
            composeRule.onNode(
                hasText("Activity") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            ).assertIsSelected()

            // Back from Activity returns to Home
            Espresso.pressBack()
            waitForText("Overview")
            composeRule.onNode(
                hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            ).assertIsSelected()

            // Rapid top-level tab switching leaves single clean destination state
            composeRule.onNode(
                hasText("Activity") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            ).performClick()
            composeRule.onNode(
                hasText("Balances") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            ).performClick()
            composeRule.onNode(
                hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            ).performClick()
            waitForText("Overview")
            composeRule.onNode(
                hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            ).assertIsSelected()

            // Open Account & payment, toggle Dark theme, return to Home
            composeRule.onNodeWithContentDescription("Account and payment details").performClick()
            waitForText("Account & payment")
            composeRule.onNodeWithText("Dark").performScrollTo().performClick()
            composeRule.onNodeWithText("Dark").assertIsSelected()
            Espresso.pressBack()
            waitForText("Overview")
        }
    }
}
