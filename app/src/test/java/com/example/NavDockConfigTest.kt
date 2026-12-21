package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.MonoliteMainBottomBar
import com.example.ui.MonoliteRoutes
import com.example.ui.NavDockConfig
import com.example.ui.NavDockPreferences
import com.example.ui.theme.MonoliteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
class NavDockConfigTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun config_normalize_deduplicatesAndFillsToFourPinned() {
        val normalized = NavDockConfig.normalize(
            listOf(MonoliteRoutes.MONEY, MonoliteRoutes.MONEY, "unknown", MonoliteRoutes.STREAK)
        )
        assertEquals(
            listOf(
                MonoliteRoutes.MONEY,
                MonoliteRoutes.STREAK,
                MonoliteRoutes.ROUTINES,
                MonoliteRoutes.TASKS
            ),
            normalized
        )
    }

    @Test
    fun config_swapAndMove_updatesPinnedAndMorePartitions() {
        val initial = NavDockConfig.resetToDefault()
        assertEquals(4, initial.pinnedRoutes.size)
        assertEquals(3, initial.moreRoutes.size)

        val swapped = initial.swapPinnedWithMore(MonoliteRoutes.HABITS, MonoliteRoutes.MONEY)
        assertTrue(swapped.isRoutePinned(MonoliteRoutes.MONEY))
        assertFalse(swapped.isRoutePinned(MonoliteRoutes.HABITS))
        assertTrue(MonoliteRoutes.HABITS in swapped.moreRoutes)
        assertEquals(MonoliteRoutes.MONEY, swapped.pinnedRoutes[2])

        val moved = swapped.movePinned(MonoliteRoutes.MONEY, -1)
        assertEquals(MonoliteRoutes.MONEY, moved.pinnedRoutes[1])
        assertEquals(MonoliteRoutes.TASKS, moved.pinnedRoutes[2])
    }

    @Test
    fun preferences_persistsAndRestoresCustomDockLayout() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val prefs = NavDockPreferences(context, prefsName = "test_nav_dock_prefs")
        prefs.clear()

        assertEquals(NavDockConfig.DEFAULT_PINNED_ROUTES, prefs.load().pinnedRoutes)

        val custom = NavDockConfig.resetToDefault()
            .swapPinnedWithMore(MonoliteRoutes.FOCUS, MonoliteRoutes.BOTTLE)
            .movePinned(MonoliteRoutes.BOTTLE, -1)
        prefs.save(custom)

        val reloaded = prefs.load()
        assertEquals(custom.pinnedRoutes, reloaded.pinnedRoutes)
        assertEquals(custom.moreRoutes, reloaded.moreRoutes)

        prefs.clear()
    }

    @Test
    fun bottomBar_moreSlotMorphsToActiveHiddenTabAndPopupCustomizesDock() {
        var config by mutableStateOf(NavDockConfig.resetToDefault())
        var activeRoute by mutableStateOf(MonoliteRoutes.MONEY)
        val navigated = mutableListOf<String>()

        composeRule.setContent {
            MonoliteTheme {
                MonoliteMainBottomBar(
                    currentRoute = activeRoute,
                    onNavigate = {
                        navigated.add(it)
                        activeRoute = it
                    },
                    dockConfig = config,
                    onUpdateDockConfig = { config = it }
                )
            }
        }
        composeRule.waitForIdle()

        // While viewing hidden tab MONEY, the dynamic 5th slot displays "Money"
        composeRule.onNodeWithTag("nav_tab_more").assertIsDisplayed()
        composeRule.onNodeWithText("Money").assertIsDisplayed()

        // Open More popup -> Customize -> swap Habits with Money
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_more_popup_window").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_more_customize_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_studio_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_studio_pinned_${MonoliteRoutes.HABITS}").performClick()
        composeRule.onNodeWithTag("nav_studio_more_${MonoliteRoutes.MONEY}").performClick()
        composeRule.waitForIdle()

        assertTrue(config.isRoutePinned(MonoliteRoutes.MONEY))
        assertTrue(MonoliteRoutes.HABITS in config.moreRoutes)

        composeRule.onNodeWithTag("nav_studio_done_button").performClick()
        composeRule.waitForIdle()

        // Money is now directly pinned on the dock bar
        composeRule.onNodeWithTag("nav_tab_money").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_money").performClick()
        assertTrue(navigated.contains(MonoliteRoutes.MONEY))
    }
}
