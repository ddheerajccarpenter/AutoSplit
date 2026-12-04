package com.autosplit.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.autosplit.app.ui.theme.AutoSplitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FloatingNavigationBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun lensMath_rubberBandNearestIndexBoundsAndSquashWorkAccurately() {
        // Inside bounds stays unmodified
        assertEquals(120f, rubberBandDrag(120f, 0f, 300f, 20f), 0.01f)
        // Overshoot is resisted progressively below givePx
        val leftOvershoot = rubberBandDrag(-50f, 0f, 300f, 20f)
        assertTrue(leftOvershoot < 0f && leftOvershoot > -20f)
        val rightOvershoot = rubberBandDrag(360f, 0f, 300f, 20f)
        assertTrue(rightOvershoot > 300f && rightOvershoot < 320f)

        // Nearest tab index clamping
        assertEquals(0, nearestDestinationIndex(-10f, 100f, 3))
        assertEquals(0, nearestDestinationIndex(40f, 100f, 3))
        assertEquals(1, nearestDestinationIndex(60f, 100f, 3))
        assertEquals(2, nearestDestinationIndex(190f, 100f, 3))
        assertEquals(2, nearestDestinationIndex(340f, 100f, 3))

        // Inside/outside release forgiveness bounds
        assertTrue(isReleaseInsideBarBounds(150f, 30f, 300f, 64f, 32f, 44f))
        assertFalse(isReleaseInsideBarBounds(150f, -80f, 300f, 64f, 32f, 44f))
        assertFalse(isReleaseInsideBarBounds(-60f, 30f, 300f, 64f, 32f, 44f))

        // Directional stretch rises monotonically with speed and settles cleanly at 0
        assertEquals(0f, computeDirectionalSquash(0f), 0.0001f)
        val slow = computeDirectionalSquash(300f)
        val fast = computeDirectionalSquash(1800f)
        assertTrue(slow > 0f && fast > slow && fast <= 0.14f)
    }

    @Test
    fun holdHome_dragAcrossActivityToBalances_previewsWithoutSwitchingThenNavigatesOnce() {
        val navigations = mutableListOf<TopLevelDestination>()
        var current by mutableStateOf(TopLevelDestination.HOME)

        composeRule.setContent {
            AutoSplitTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    Text(text = "${current.label} screen", modifier = Modifier.align(Alignment.TopCenter))
                    FloatingBottomNavigationBar(
                        selectedDestination = current,
                        onSelectDestination = { next ->
                            navigations.add(next)
                            current = next
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }

        val homeBounds = composeRule.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot
        val activityBounds = composeRule.onNodeWithText("Activity").fetchSemanticsNode().boundsInRoot
        val balancesBounds = composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot

        // Hold Home, pass Balances, reverse to Activity, then release without lifting.
        val offCenterHome = Offset(homeBounds.left + homeBounds.width * 0.25f, homeBounds.center.y)
        composeRule.onRoot().performTouchInput {
            down(offCenterHome)
            advanceEventTime(650L)
            moveTo(Offset(balancesBounds.center.x, balancesBounds.center.y))
            advanceEventTime(80L)
            moveTo(Offset(activityBounds.center.x, activityBounds.center.y))
            advanceEventTime(80L)
        }
        // Home remains the current page until the continuous drag is released.
        assertTrue("The page must not change while the lens is being dragged", navigations.isEmpty())
        composeRule.onNodeWithText("Home screen").assertExists()

        composeRule.onRoot().performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(listOf(TopLevelDestination.ACTIVITY), navigations)
        composeRule.onNodeWithText("Activity screen").assertExists()
    }

    @Test
    fun dragBalancesTowardHome_reverseHalfway_releaseOnActivityOpensActivity() {
        val navigations = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            AutoSplitTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    FloatingBottomNavigationBar(
                        selectedDestination = TopLevelDestination.BALANCES,
                        onSelectDestination = { navigations.add(it) },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }

        val homeCenter = composeRule.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
        val activityCenter = composeRule.onNodeWithText("Activity").fetchSemanticsNode().boundsInRoot.center
        val balancesCenter = composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center

        composeRule.onRoot().performTouchInput {
            down(balancesCenter)
            advanceEventTime(650L)
            moveTo(homeCenter)
            advanceEventTime(60L)
            moveTo(activityCenter)
            advanceEventTime(60L)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(TopLevelDestination.ACTIVITY), navigations)
    }

    @Test
    fun releaseOnSameTab_orOutsideBar_leavesCurrentTabUnchanged_andQuickTapAndTalkBackWork() {
        val navigations = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            AutoSplitTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    FloatingBottomNavigationBar(
                        selectedDestination = TopLevelDestination.HOME,
                        onSelectDestination = { navigations.add(it) },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }

        val homeCenter = composeRule.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
        val balancesCenter = composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center

        // Hold and release on same tab
        composeRule.onRoot().performTouchInput {
            down(homeCenter)
            advanceEventTime(650L)
            up()
        }
        assertTrue(navigations.isEmpty())

        // Drag far outside the bar vertically and release -> canceled, no navigation
        composeRule.onRoot().performTouchInput {
            down(homeCenter)
            advanceEventTime(650L)
            moveTo(Offset(balancesCenter.x, balancesCenter.y - 400f))
            advanceEventTime(60L)
            up()
        }
        assertTrue(navigations.isEmpty())

        // Quick tap on Activity -> immediate navigation
        composeRule.onNodeWithText("Activity").performClick()
        assertEquals(listOf(TopLevelDestination.ACTIVITY), navigations)

        // TalkBack merged tab semantics (selected + role + OnClick on single accessible node)
        composeRule.onNodeWithText("Home").assertIsSelected()
        composeRule.onNodeWithText("Balances").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(TopLevelDestination.ACTIVITY, TopLevelDestination.BALANCES), navigations)
    }
}
