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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.autosplit.app.ui.theme.AutoSplitTheme
import org.junit.Assert.assertEquals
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
    fun quickTouchTab_navigatesOnce() {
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

        val balancesCenter =
            composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center
        composeRule.onRoot().performTouchInput {
            down(balancesCenter)
            up()
        }

        assertEquals(listOf(TopLevelDestination.BALANCES), navigations)
    }

    @Test
    fun horizontalDragWithoutHold_homePastBalancesReverseToActivity_commitsOnlyOnRelease() {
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

        val homeCenter = composeRule.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot.center
        val balancesCenter = composeRule.onNodeWithText("Balances").fetchSemanticsNode().boundsInRoot.center
        val activityCenter = composeRule.onNodeWithText("Activity").fetchSemanticsNode().boundsInRoot.center

        composeRule.onRoot().performTouchInput {
            down(homeCenter)
            moveTo(balancesCenter)
            advanceEventTime(80L)
            moveTo(activityCenter)
            advanceEventTime(80L)
        }

        assertTrue("The current page stays open until release", navigations.isEmpty())
        composeRule.onNodeWithText("Home screen").assertExists()

        composeRule.onRoot().performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(listOf(TopLevelDestination.ACTIVITY), navigations)
        composeRule.onNodeWithText("Activity screen").assertExists()
    }

    @Test
    fun holdHome_dragToBalancesThenActivity_previewsWithoutSwitchingThenNavigatesOnce() {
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

    @Test
    fun pointerCancel_restoresCommittedSelectionWithoutNavigating() {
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

        composeRule.onRoot().performTouchInput {
            down(homeCenter)
            moveTo(balancesCenter)
            advanceEventTime(60L)
            cancel()
        }
        composeRule.waitForIdle()

        assertTrue("Canceled gesture must not commit navigation", navigations.isEmpty())
        composeRule.onNodeWithText("Home").assertIsSelected()
    }

    @Test
    fun rapidTapsAcrossAllTabs_commitInOrderWithoutDuplicateState() {
        val navigations = mutableListOf<TopLevelDestination>()
        var current by mutableStateOf(TopLevelDestination.HOME)

        composeRule.setContent {
            AutoSplitTheme {
                Box(modifier = Modifier.fillMaxSize()) {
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

        composeRule.onNodeWithText("Activity").performClick()
        composeRule.onNodeWithText("Balances").performClick()
        composeRule.onNodeWithText("Home").performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf(TopLevelDestination.ACTIVITY, TopLevelDestination.BALANCES, TopLevelDestination.HOME),
            navigations
        )
        composeRule.onNodeWithText("Home").assertIsSelected()
    }
}
