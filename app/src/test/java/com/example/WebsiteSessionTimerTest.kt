package com.example.blocker

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.TestMonoliteClock
import com.example.data.BlockedDomainEntity
import com.example.data.DomainMatcher
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebsiteSessionTimerTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var clock: TestMonoliteClock
    private lateinit var timerStore: PomodoroTimerStore
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var suffix: String

    private val ytRule = BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, includeSubdomains = true)
    private val mYtUrl = DomainMatcher.extractHttpUrl("https://m.youtube.com/watch?v=abc")!!
    private val ytUrl = DomainMatcher.extractHttpUrl("https://youtube.com/shorts/123")!!
    private val safeUrl = DomainMatcher.extractHttpUrl("https://en.wikipedia.org/wiki/Focus")!!

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        suffix = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 20, 10, 0, 0, "UTC")
        timerStore = PomodoroTimerStore(context, clock, "wst_pomo_$suffix", scheduleAlarms = false)
        allowanceStore = ScreenAllowanceStore(context, clock, "wst_allow_$suffix", timerStore)
    }

    @After
    fun tearDown() {
        context.deleteSharedPreferences("wst_pomo_$suffix")
        context.deleteSharedPreferences("wst_allow_$suffix")
    }

    @Test
    fun oneSecondTimer_countsDownOnBlockedSiteAndReblocksImmediatelyAtZero() {
        val controller = WebsiteSessionTimerController()
        allowanceStore.grantFocusReward(60L)
        allowanceStore.spendFromBank(3L)
        controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")

        // Tick 1 (on m.youtube.com) -> 2s left
        clock.advanceSeconds(1)
        val t1 = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", mYtUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(t1 is WebsiteTimerTickAction.TickConsumeOneSecond)
        assertEquals("youtube.com", (t1 as WebsiteTimerTickAction.TickConsumeOneSecond).matchedDomain)
        assertEquals(2L, allowanceStore.consumeSharedScreenSecondIfNeeded())

        // Tick 2 (navigated to youtube.com/shorts) -> 1s left
        clock.advanceSeconds(1)
        val t2 = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", ytUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(t2 is WebsiteTimerTickAction.TickConsumeOneSecond)
        assertEquals(1L, allowanceStore.consumeSharedScreenSecondIfNeeded())

        // Tick 3 -> hits 0s
        clock.advanceSeconds(1)
        val t3 = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", mYtUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(t3 is WebsiteTimerTickAction.TickConsumeOneSecond)
        assertEquals(0L, allowanceStore.consumeSharedScreenSecondIfNeeded())

        // Next 1-second check while STILL on m.youtube.com -> must re-block immediately!
        clock.advanceSeconds(1)
        val reblock = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", mYtUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(reblock is WebsiteTimerTickAction.ReblockNow)
        assertEquals("youtube.com", (reblock as WebsiteTimerTickAction.ReblockNow).matchedDomain)
        assertEquals("com.android.chrome", reblock.browserPackage)
    }

    @Test
    fun oneSecondTimer_pausesWhenLeavingSiteOrBrowserAndResumesOnReturn() {
        val controller = WebsiteSessionTimerController()
        allowanceStore.grantFocusReward(60L)
        allowanceStore.spendFromBank(10L)
        controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")

        // Leave m.youtube.com -> safe Wikipedia page => timer PAUSES, 0 seconds consumed
        val pauseSafe = controller.onTick(
            BrowserSiteSnapshot.UrlVisible("com.android.chrome", safeUrl),
            listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(pauseSafe is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_SAFE_SITE, (pauseSafe as WebsiteTimerTickAction.Pause).state)
        assertTrue(controller.isTimerPaused())
        assertEquals(10L, allowanceStore.readSnapshot().remainingUnlockSeconds)

        // New Tab / blank page => timer stays PAUSED
        val pauseNewTab = controller.onTick(
            BrowserSiteSnapshot.NoUrlInBrowser("com.android.chrome"),
            listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(pauseNewTab is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_NEW_TAB_OR_UNKNOWN, (pauseNewTab as WebsiteTimerTickAction.Pause).state)

        // Opening Monolite itself => PAUSED
        val pauseOwn = controller.onTick(
            BrowserSiteSnapshot.OwnAppForeground,
            listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(pauseOwn is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_OWN_APP, (pauseOwn as WebsiteTimerTickAction.Pause).state)

        // Leaving browser for another app => PAUSED
        val pauseOther = controller.onTick(
            BrowserSiteSnapshot.OtherApp("com.whatsapp"),
            listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(pauseOther is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_LEFT_BROWSER, (pauseOther as WebsiteTimerTickAction.Pause).state)

        // Screen locked/off => PAUSED
        val pauseLocked = controller.onTick(
            BrowserSiteSnapshot.DeviceLockedOrOff,
            listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(pauseLocked is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_DEVICE_LOCKED, (pauseLocked as WebsiteTimerTickAction.Pause).state)

        // Return to m.youtube.com => timer RESUMES immediately!
        val resume = controller.onTick(
            BrowserSiteSnapshot.UrlVisible("com.android.chrome", mYtUrl),
            listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(resume is WebsiteTimerTickAction.TickConsumeOneSecond)
        assertFalse(controller.isTimerPaused())
    }

    @Test
    fun oneSecondTimer_keepsCountingDuringFullscreenHiddenUrlBarAndPausesWhenScheduleEnds() {
        var scheduleActive = true
        val controller = WebsiteSessionTimerController(
            scheduleActivePredicate = { _, _ -> scheduleActive }
        )
        controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")

        // Scrolled down / fullscreen YouTube keeps URL in hidden url_bar -> timer MUST keep counting
        val fullscreenTick = controller.onTick(
            BrowserSiteSnapshot.UrlHiddenButPresent("com.android.chrome", mYtUrl),
            listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(fullscreenTick is WebsiteTimerTickAction.TickConsumeOneSecond)

        // Schedule ends -> timer pauses cleanly
        scheduleActive = false
        val schedOff = controller.onTick(
            BrowserSiteSnapshot.UrlVisible("com.android.chrome", mYtUrl),
            listOf(ytRule),
            canOpenBlockedNow = false,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(schedOff is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_SAFE_SITE, (schedOff as WebsiteTimerTickAction.Pause).state)
    }

    @Test
    fun oneSecondTimer_reblocksRepeatedVisitsToMYouTubeAndYouTubeWithoutDuplicateBlindness() {
        val controller = WebsiteSessionTimerController()
        // No pass left (0s) — user keeps searching/reopening m.youtube.com and youtube.com
        val first = controller.onTick(
            BrowserSiteSnapshot.UrlVisible("com.android.chrome", mYtUrl),
            listOf(ytRule),
            canOpenBlockedNow = false,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(first is WebsiteTimerTickAction.ReblockNow)

        val second = controller.onTick(
            BrowserSiteSnapshot.UrlVisible("com.android.chrome", ytUrl),
            listOf(ytRule),
            canOpenBlockedNow = false,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(second is WebsiteTimerTickAction.ReblockNow)
    }

    @Test
    fun blockShieldActivity_websiteShieldShowsCloseSiteAndReturnHomeActions() {
        val intent = Intent(context, BlockShieldActivity::class.java).apply {
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, "youtube.com")
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, "youtube.com")
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, true)
            putExtra(BlockShieldActivity.EXTRA_BROWSER_PACKAGE, "com.android.chrome")
        }
        ActivityScenario.launch<BlockShieldActivity>(intent).use {
            composeRule.onNodeWithTag("shield_close_target_button").assertIsDisplayed()
            composeRule.onNodeWithText("Close site (youtube.com)").assertIsDisplayed()
            composeRule.onNodeWithTag("shield_open_focus_button").assertIsDisplayed()
            composeRule.onNodeWithTag("shield_return_home_button").assertIsDisplayed()
        }
    }

    @Test
    fun blockShieldActivity_appShieldShowsCloseAppWithoutDuplicateReturnHome() {
        val intent = Intent(context, BlockShieldActivity::class.java).apply {
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, "Instagram")
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, "com.instagram.android")
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, false)
        }
        ActivityScenario.launch<BlockShieldActivity>(intent).use {
            composeRule.onNodeWithTag("shield_close_target_button").assertIsDisplayed()
            composeRule.onNodeWithText("Close Instagram").assertIsDisplayed()
            composeRule.onNodeWithTag("shield_open_focus_button").assertIsDisplayed()
            composeRule.onNodeWithTag("shield_return_home_button").assertDoesNotExist()
        }
    }
}
