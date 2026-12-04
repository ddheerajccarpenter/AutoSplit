package com.autosplit.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.model.*
import com.autosplit.app.navigation.FloatingBottomNavigationBar
import com.autosplit.app.navigation.TopLevelDestination
import com.autosplit.app.ui.ActivityUiData
import com.autosplit.app.ui.HomeUiData
import com.autosplit.app.ui.activity.ActivityScreen
import com.autosplit.app.ui.addexpense.AddExpenseScreen
import com.autosplit.app.ui.home.HomeScreen
import com.autosplit.app.ui.theme.AutoSplitTheme
import com.autosplit.app.ui.theme.LocalExpressiveMotionEnabled
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Exercises production screens in isolation, without opening a database or a network session. */
@RunWith(AndroidJUnit4::class)
class HouseholdTouchTest {
    @get:Rule val ui = createComposeRule()

    private val purchase = hasClickAction() and hasText("Paid by ", substring = true)

    @Test fun lightTheme() = checkHousehold(dark = false)
    @Test fun darkTheme() = checkHousehold(dark = true)

    private fun checkHousehold(dark: Boolean) {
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

        val member = Member("m1", "h1", "Member One", "", 0, true)
        val members = mapOf(member.id to member)
        val homeData = HomeUiData(
            HouseholdConfig("h1", "Room 4B"), member, members,
            PeriodOverview(expense.amountPaise, 33300L, listOf(expense), "Today"),
            MonthlyRentStatus("h1", "m1", "2026-12", RentPaymentStatus.UNPAID, 550000L), 0
        )
        var opens = 0
        val switches = mutableListOf<TopLevelDestination>()
        ui.setContent {
            AutoSplitTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalExpressiveMotionEnabled provides true) {
                    val selected = remember { mutableStateOf(TopLevelDestination.HOME) }
                    Box(Modifier.fillMaxSize()) {
                        when (selected.value) {
                            TopLevelDestination.HOME -> HomeScreen(
                                LoadState.Ready(homeData), SpendingPeriod.DAY, 0, SyncBannerState.Idle,
                                {}, {}, {}, {}, onOpenExpenseDetail = { opens++ }
                            )
                            TopLevelDestination.ACTIVITY -> ActivityScreen(
                                LoadState.Ready(ActivityUiData("h1", "m1", membersById = members, entries = listOf(ActivityEntry.Purchase(expense)))),
                                onRetry = {}, onOpenExpenseDetail = { opens++ }
                            )
                            TopLevelDestination.BALANCES -> Unit
                        }
                        FloatingBottomNavigationBar(selected.value, {
                            switches.add(it)
                            selected.value = it
                        }, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        val row = ui.onAllNodes(purchase).onFirst().performScrollTo()
        checkSurface(row)
        row.performTouchInput {
            down(center)
            moveTo(center - Offset(0f, height * 0.35f), 80)
            moveTo(center - Offset(0f, height * 0.45f), 80)
            up()
        }
        ui.onNodeWithText("Home").assertIsSelected()

        assertEquals("A vertical drag cancelled the click", 0, opens)
        val home = ui.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
        val activity = ui.onNodeWithText("Activity").fetchSemanticsNode().boundsInRoot.center
        val balances = ui.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center
        ui.onRoot().performTouchInput {
            down(home)
            moveTo(balances)
        }
        ui.onNodeWithText("Home").assertIsSelected()
        ui.onRoot().performTouchInput { moveTo(activity) }
        ui.onNodeWithText("Home").assertIsSelected()
        ui.onRoot().performTouchInput { up() }
        assertEquals(listOf(TopLevelDestination.ACTIVITY), switches)
        ui.onNodeWithContentDescription("Refresh activity").assertExists()
        ui.waitUntil(10_000) { ui.onAllNodes(purchase).fetchSemanticsNodes().isNotEmpty() }
        checkSurface(ui.onAllNodes(purchase).onFirst().performScrollTo())
        ui.onNodeWithText("Home").performClick()
    }

    private fun checkSurface(row: SemanticsNodeInteraction) {
        val bounds = row.fetchSemanticsNode().boundsInRoot
        val rest = row.captureToImage().asAndroidBitmap()
        row.performTouchInput { down(Offset(width * 0.12f, centerY)) }
        val left = row.captureToImage().asAndroidBitmap()
        row.performTouchInput { moveTo(Offset(width * 0.88f, centerY), 120) }
        val right = row.captureToImage().asAndroidBitmap()
        
        val dir = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        android.util.Log.i("TouchProbe", "size=${left.width}x${left.height} bounds=$bounds identical=${rest.sameAs(left)}/${rest.sameAs(right)}, dir=$dir")
        if (dir != null) listOf("rest" to rest,"left" to left,"right" to right).forEach { (name, frame) ->
            java.io.File(dir, "$name.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        assertEquals(bounds, row.fetchSemanticsNode().boundsInRoot)
        // Inside the bottom padding the only changing ink is the directional shading.
        fun change(image: Bitmap, fraction: Float): Int {
            val x = (image.width * fraction).toInt()
            val y = (image.height * 0.91f).toInt()
            return abs(Color.red(image.getPixel(x, y)) - Color.red(rest.getPixel(x, y)))
        }
        android.util.Log.i("TouchProbe", "delta=${change(left, 0.15f)},${change(left, 0.85f)} / ${change(right, 0.15f)},${change(right, 0.85f)}")
        assertTrue("Left contact shades the left side", change(left, 0.15f) > change(left, 0.85f))
        assertTrue("Moving right reverses the shading", change(right, 0.85f) > change(right, 0.15f))
        assertTrue("Held contact stays still", right.sameAs(row.captureToImage().asAndroidBitmap()))
        row.performTouchInput { cancel() }
        ui.waitForIdle()
        assertTrue("Cancellation restores every pixel", rest.sameAs(row.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun bumpPopNavigationBar_previewsBumpOnHoldDragAndRestoresCleanlyOnCancel() {
        val switches = mutableListOf<TopLevelDestination>()
        ui.setContent {
            AutoSplitTheme(darkTheme = false) {
                CompositionLocalProvider(LocalExpressiveMotionEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        FloatingBottomNavigationBar(
                            selectedDestination = TopLevelDestination.HOME,
                            onSelectDestination = { switches.add(it) },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }
        ui.waitForIdle()

        val rootRest = ui.onRoot().captureToImage().asAndroidBitmap()
        val home = ui.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
        val balances = ui.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center

        // Hold Home and drag to Balances: visual pixels must change to preview Balances bump-pop
        // without committing navigation until release.
        ui.onRoot().performTouchInput {
            down(home)
            advanceEventTime(300L)
            moveTo(balances)
            advanceEventTime(200L)
        }
        ui.waitForIdle()
        assertTrue("Must not navigate during drag preview", switches.isEmpty())
        val previewBmp = ui.onRoot().captureToImage().asAndroidBitmap()
        assertFalse("Bump-pop preview must visibly update the navigation bar", rootRest.sameAs(previewBmp))

        // Cancel gesture and settle: bar must return cleanly to committed Home resting pixels
        ui.onRoot().performTouchInput { cancel() }
        ui.waitForIdle()
        assertTrue("Canceled drag must not navigate", switches.isEmpty())
        val restoredBmp = ui.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("Cancel must restore resting navigation pill", rootRest.sameAs(restoredBmp))
    }

    @Test
    fun addExpenseSaveButton_staysAboveSystemNavigationBarInsets() {
        val m1 = Member("m1", "h1", "Member One", "", 0, isSignedInUser = true)
        val snap = HouseholdLedgerSnapshot(
            household = HouseholdConfig("h1", "Room 4B"),
            members = listOf(m1),
            signedInMember = m1,
            expenses = emptyList(),
            repayments = emptyList(),
            currentMonthRentStatus = MonthlyRentStatus("h1", "m1", "2026-12", RentPaymentStatus.UNPAID, 550_000L)
        )
        var navBarBottomPx = 0
        var rootHeightPx = 0

        ui.setContent {
            val density = LocalDensity.current
            navBarBottomPx = WindowInsets.navigationBars.getBottom(density)
            AutoSplitTheme {
                Box(Modifier.fillMaxSize()) {
                    AddExpenseScreen(
                        ledgerState = LoadState.Ready(snap),
                        onBack = {},
                        onRetryLoad = {},
                        onSaveExpense = { _, _, _, _, _, _, _, _ -> Result.success(true) },
                        onSaved = {}
                    )
                }
            }
        }
        ui.waitForIdle()

        rootHeightPx = ui.onRoot().fetchSemanticsNode().boundsInRoot.height.toInt()
        val saveBounds = ui.onNodeWithText("Save expense").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Save button bottom (${saveBounds.bottom}) must sit above nav inset (${rootHeightPx - navBarBottomPx})",
            saveBounds.bottom <= (rootHeightPx - navBarBottomPx).toFloat() + 1f
        )
    }
}
