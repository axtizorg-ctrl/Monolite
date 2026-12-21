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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Batch1StabilityFixesTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var clock: TestMonoliteClock
    private lateinit var timerStore: PomodoroTimerStore
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var suffix: String

    private val ytRule = BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, includeSubdomains = true)
    private val ytUrl = DomainMatcher.extractHttpUrl("https://m.youtube.com/watch?v=abc")!!
    private val safeUrl = DomainMatcher.extractHttpUrl("https://en.wikipedia.org/wiki/Focus")!!

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        suffix = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 20, 10, 0, 0, "UTC")
        timerStore = PomodoroTimerStore(context, clock, "b1_pomo_$suffix", scheduleAlarms = false)
        allowanceStore = ScreenAllowanceStore(context, clock, "b1_allow_$suffix", timerStore)
        resetSingletonAllowanceStore()
    }

    @After
    fun tearDown() {
        resetSingletonAllowanceStore()
        context.deleteSharedPreferences("b1_pomo_$suffix")
        context.deleteSharedPreferences("b1_allow_$suffix")
    }

    private fun clearStorePrefs(store: ScreenAllowanceStore) {
        val prefsField = ScreenAllowanceStore::class.java.getDeclaredField("prefs")
        prefsField.isAccessible = true
        val prefs = prefsField.get(store) as android.content.SharedPreferences
        prefs.edit().clear().commit()
        store.refreshState()
    }

    private fun resetSingletonAllowanceStore() {
        val instanceField = ScreenAllowanceStore::class.java.getDeclaredField("INSTANCE")
        instanceField.isAccessible = true
        val existing = instanceField.get(null) as? ScreenAllowanceStore
        if (existing != null) {
            clearStorePrefs(existing)
            existing.setFocusSessionActive(false)
            existing.refreshState()
            instanceField.set(null, null)
        }
        context.getSharedPreferences("monolite_allowance_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    // --- #1: Safe-site timer burn ---

    @Test
    fun bug1_safeSite_followedByTransientOverlay_consumesZeroAndClearsTrackedDomain() {
        val controller = WebsiteSessionTimerController()
        allowanceStore.grantFocusReward(120L)
        val unlocked = allowanceStore.spendFromBank(30L)
        assertEquals(30L, unlocked)

        // User starts on a blocked website.
        controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")
        assertEquals("youtube.com", controller.getTrackedBlockedDomain())

        // User switches to a safe website (Wikipedia).
        val onSafe = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", safeUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(onSafe is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_SAFE_SITE, (onSafe as WebsiteTimerTickAction.Pause).state)
        assertEquals("youtube.com", onSafe.reasonDomain)
        assertNull(controller.getTrackedBlockedDomain())
        assertTrue(controller.isTimerPaused())

        // Keyboard / permission dialog appears over the safe website.
        val duringOverlay = controller.onTick(
            snapshot = BrowserSiteSnapshot.TransientOverlay,
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue("Overlay over safe site must not tick allowance", duringOverlay is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_SAFE_SITE, (duringOverlay as WebsiteTimerTickAction.Pause).state)
        assertNull(controller.getTrackedBlockedDomain())

        // Keyboard dismisses back to the safe website.
        val backOnSafe = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", safeUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = allowanceStore.canOpenBlockedAppNow(),
            nowWallMs = clock.nowMillis()
        )
        assertTrue(backOnSafe is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_SAFE_SITE, (backOnSafe as WebsiteTimerTickAction.Pause).state)
        assertEquals(30L, allowanceStore.readSnapshot().remainingUnlockSeconds)
    }

    @Test
    fun bug1_newTab_otherApp_andDeviceLock_followedByTransientOverlay_neverBurnAllowance() {
        val scenarios = listOf(
            BrowserSiteSnapshot.NoUrlInBrowser("com.android.chrome") to WebsitePresenceState.PAUSED_NEW_TAB_OR_UNKNOWN,
            BrowserSiteSnapshot.OtherApp("com.android.settings") to WebsitePresenceState.PAUSED_LEFT_BROWSER,
            BrowserSiteSnapshot.DeviceLockedOrOff to WebsitePresenceState.PAUSED_DEVICE_LOCKED
        )

        scenarios.forEach { (awaySnapshot, expectedState) ->
            val controller = WebsiteSessionTimerController()
            controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")

            val awayAction = controller.onTick(
                snapshot = awaySnapshot,
                enabledRules = listOf(ytRule),
                canOpenBlockedNow = true,
                nowWallMs = clock.nowMillis()
            )
            assertTrue(awayAction is WebsiteTimerTickAction.Pause)
            assertEquals(expectedState, (awayAction as WebsiteTimerTickAction.Pause).state)
            assertNull("Stale blocked domain must be cleared on $awaySnapshot", controller.getTrackedBlockedDomain())

            val overlayAction = controller.onTick(
                snapshot = BrowserSiteSnapshot.TransientOverlay,
                enabledRules = listOf(ytRule),
                canOpenBlockedNow = true,
                nowWallMs = clock.nowMillis()
            )
            assertTrue("Overlay after $awaySnapshot must not consume seconds", overlayAction is WebsiteTimerTickAction.Pause)
            assertEquals(expectedState, (overlayAction as WebsiteTimerTickAction.Pause).state)
        }
    }

    @Test
    fun bug1_ownAppForeground_followedByTransientOverlay_staysPaused() {
        val controller = WebsiteSessionTimerController()
        controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")

        val inOwnApp = controller.onTick(
            snapshot = BrowserSiteSnapshot.OwnAppForeground,
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(inOwnApp is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_OWN_APP, (inOwnApp as WebsiteTimerTickAction.Pause).state)

        val overlayInOwnApp = controller.onTick(
            snapshot = BrowserSiteSnapshot.TransientOverlay,
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(overlayInOwnApp is WebsiteTimerTickAction.Pause)
        assertEquals(WebsitePresenceState.PAUSED_OWN_APP, (overlayInOwnApp as WebsiteTimerTickAction.Pause).state)
    }

    @Test
    fun bug1_activeBlockedSite_transientOverlay_continuesTickingNormally() {
        val controller = WebsiteSessionTimerController()
        controller.onWebsiteSessionStarted("com.android.chrome", "youtube.com")

        val onBlocked = controller.onTick(
            snapshot = BrowserSiteSnapshot.UrlVisible("com.android.chrome", ytUrl),
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(onBlocked is WebsiteTimerTickAction.TickConsumeOneSecond)

        // Typing into YouTube search bar (IME overlay) while actively on youtube.com keeps ticking.
        val duringIme = controller.onTick(
            snapshot = BrowserSiteSnapshot.TransientOverlay,
            enabledRules = listOf(ytRule),
            canOpenBlockedNow = true,
            nowWallMs = clock.nowMillis()
        )
        assertTrue(duringIme is WebsiteTimerTickAction.TickConsumeOneSecond)
        assertEquals("youtube.com", (duringIme as WebsiteTimerTickAction.TickConsumeOneSecond).matchedDomain)
    }

    // --- #2: Website blocking foreground race ---

    @Test
    fun bug2_shouldLaunchWebsiteShield_rejectsSwitchedForegroundLockedSuppressedOrUnlocked() {
        // Happy path: browser is still in foreground, unlocked screen, no suppression, no pass.
        assertTrue(
            MonoliteBlockerService.shouldLaunchWebsiteShield(
                expectedBrowserPkg = "com.android.chrome",
                currentForegroundPkg = "com.android.chrome",
                isDeviceAwakeAndUnlocked = true,
                suppressUntilElapsedMs = 1_000L,
                nowElapsedMs = 1_000L,
                canOpenBlockedNow = false
            )
        )

        // Race: user switched to another app while awaiting evaluationMutex.
        assertFalse(
            MonoliteBlockerService.shouldLaunchWebsiteShield(
                expectedBrowserPkg = "com.android.chrome",
                currentForegroundPkg = "com.google.android.gm",
                isDeviceAwakeAndUnlocked = true,
                suppressUntilElapsedMs = 0L,
                nowElapsedMs = 2_000L,
                canOpenBlockedNow = false
            )
        )

        // Race: foreground package unknown/null.
        assertFalse(
            MonoliteBlockerService.shouldLaunchWebsiteShield(
                expectedBrowserPkg = "com.android.chrome",
                currentForegroundPkg = null,
                isDeviceAwakeAndUnlocked = true,
                suppressUntilElapsedMs = 0L,
                nowElapsedMs = 2_000L,
                canOpenBlockedNow = false
            )
        )

        // Device locked/screen off.
        assertFalse(
            MonoliteBlockerService.shouldLaunchWebsiteShield(
                expectedBrowserPkg = "com.android.chrome",
                currentForegroundPkg = "com.android.chrome",
                isDeviceAwakeAndUnlocked = false,
                suppressUntilElapsedMs = 0L,
                nowElapsedMs = 2_000L,
                canOpenBlockedNow = false
            )
        )

        // Inside close-site suppression window.
        assertFalse(
            MonoliteBlockerService.shouldLaunchWebsiteShield(
                expectedBrowserPkg = "com.android.chrome",
                currentForegroundPkg = "com.android.chrome",
                isDeviceAwakeAndUnlocked = true,
                suppressUntilElapsedMs = 5_000L,
                nowElapsedMs = 4_999L,
                canOpenBlockedNow = false
            )
        )

        // Active pass became available while awaiting lock.
        assertFalse(
            MonoliteBlockerService.shouldLaunchWebsiteShield(
                expectedBrowserPkg = "com.android.chrome",
                currentForegroundPkg = "com.android.chrome",
                isDeviceAwakeAndUnlocked = true,
                suppressUntilElapsedMs = 0L,
                nowElapsedMs = 2_000L,
                canOpenBlockedNow = true
            )
        )
    }

    // --- #3: App blocking foreground race ---

    @Test
    fun bug3_shouldLaunchAppShield_rejectsSwitchedAppRemovedRuleUnlockedOrLockedScreen() {
        assertTrue(
            MonoliteBlockerService.shouldLaunchAppShield(
                blockedPkg = "com.instagram.android",
                currentForegroundPkg = "com.instagram.android",
                isBlockedRuleActive = true,
                canOpenBlockedNow = false,
                isDeviceAwakeAndUnlocked = true
            )
        )

        // Race: user left blocked app while async Pomodoro expiry completion ran.
        assertFalse(
            MonoliteBlockerService.shouldLaunchAppShield(
                blockedPkg = "com.instagram.android",
                currentForegroundPkg = "com.android.settings",
                isBlockedRuleActive = true,
                canOpenBlockedNow = false,
                isDeviceAwakeAndUnlocked = true
            )
        )

        // Rule removed while async completion ran.
        assertFalse(
            MonoliteBlockerService.shouldLaunchAppShield(
                blockedPkg = "com.instagram.android",
                currentForegroundPkg = "com.instagram.android",
                isBlockedRuleActive = false,
                canOpenBlockedNow = false,
                isDeviceAwakeAndUnlocked = true
            )
        )

        // Active pass granted before shield launched.
        assertFalse(
            MonoliteBlockerService.shouldLaunchAppShield(
                blockedPkg = "com.instagram.android",
                currentForegroundPkg = "com.instagram.android",
                isBlockedRuleActive = true,
                canOpenBlockedNow = true,
                isDeviceAwakeAndUnlocked = true
            )
        )

        // Screen turned off / locked.
        assertFalse(
            MonoliteBlockerService.shouldLaunchAppShield(
                blockedPkg = "com.instagram.android",
                currentForegroundPkg = "com.instagram.android",
                isBlockedRuleActive = true,
                canOpenBlockedNow = false,
                isDeviceAwakeAndUnlocked = false
            )
        )
    }

    // --- #4 & #5: Blocked-app / blocked-domain observer death recovery ---

    @Test
    fun bug4_and_bug5_observeWithRecovery_retriesWithExponentialBackoffAndResetsAfterEmission() = runBlocking {
        val invocation = AtomicInteger(0)
        val recordedErrors = mutableListOf<Triple<String, Long, Int>>()

        val collected = MonoliteBlockerService.observeWithRecovery(
            tag = "test_rules",
            baseDelayMs = 10L,
            maxDelayMs = 40L,
            flowProvider = {
                flow {
                    when (invocation.incrementAndGet()) {
                        1 -> throw IllegalStateException("transient db failure 1")
                        2 -> throw IllegalStateException("transient db failure 2")
                        3 -> {
                            emit(listOf("youtube.com"))
                            throw IllegalStateException("transient db failure 3")
                        }
                        else -> emit(listOf("youtube.com", "reddit.com"))
                    }
                }
            },
            onError = { err, backoffMs, attempt ->
                recordedErrors.add(Triple(err.message.orEmpty(), backoffMs, attempt))
            }
        ).take(2).toList()

        assertEquals(
            listOf(listOf("youtube.com"), listOf("youtube.com", "reddit.com")),
            collected
        )
        assertEquals(
            listOf(
                Triple("transient db failure 1", 10L, 1),
                Triple("transient db failure 2", 20L, 2),
                // Attempt counter and backoff reset after successful emission.
                Triple("transient db failure 3", 10L, 1)
            ),
            recordedErrors
        )
    }

    @Test
    fun bug4_and_bug5_observeWithRecovery_propagatesCancellationImmediately() = runBlocking {
        val errorCalls = AtomicInteger(0)
        var cancelled = false

        try {
            MonoliteBlockerService.observeWithRecovery(
                tag = "cancel_test",
                baseDelayMs = 50L,
                maxDelayMs = 200L,
                flowProvider = {
                    flow<List<String>> {
                        throw CancellationException("scope cancelled")
                    }
                },
                onError = { _, _, _ -> errorCalls.incrementAndGet() }
            ).toList()
        } catch (_: CancellationException) {
            cancelled = true
        }

        assertTrue("CancellationException must propagate immediately", cancelled)
        assertEquals("Cancellation must never be retried or logged as DB failure", 0, errorCalls.get())
    }

    // --- #13: Atomic double-tap spend guard & failed spend feedback ---

    @Test
    fun bug13_rapidDoubleTap_spendsOnlyOnceAtomically() {
        val store = ScreenAllowanceStore.getInstance(context)
        store.grantFocusReward(120L)
        assertEquals(120L, store.readSnapshot().bankedVaultSeconds)

        val intent = Intent(context, BlockShieldActivity::class.java).apply {
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, "YouTube")
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, "com.google.android.youtube")
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, false)
        }

        ActivityScenario.launch<BlockShieldActivity>(intent).use { scenario ->
            var firstResult = false
            var secondResult = false
            var isFinishing = false

            scenario.onActivity { activity ->
                firstResult = activity.attemptSpendFromBank(store, 60L)
                secondResult = activity.attemptSpendFromBank(store, 60L)
                isFinishing = activity.isFinishing
            }

            assertTrue("First spend should succeed", firstResult)
            assertFalse("Second rapid spend must be blocked by atomic guard", secondResult)
            assertTrue("Activity should finish after successful spend", isFinishing)
            assertEquals(60L, store.readSnapshot().bankedVaultSeconds)
            assertEquals(60L, store.readSnapshot().remainingUnlockSeconds)
        }
    }

    @Test
    fun bug13_concurrentDoubleSpend_allowsAtMostOneSpend() {
        val store = ScreenAllowanceStore.getInstance(context)
        store.grantFocusReward(120L)
        val executor = Executors.newFixedThreadPool(2)
        val ready = CountDownLatch(2)
        val go = CountDownLatch(1)
        val successes = AtomicInteger(0)

        try {
            val intent = Intent(context, BlockShieldActivity::class.java).apply {
                putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, "Instagram")
                putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, "com.instagram.android")
                putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, false)
            }

            ActivityScenario.launch<BlockShieldActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val f1 = executor.submit {
                        ready.countDown()
                        go.await(2, TimeUnit.SECONDS)
                        if (activity.attemptSpendFromBank(store, 60L)) successes.incrementAndGet()
                    }
                    val f2 = executor.submit {
                        ready.countDown()
                        go.await(2, TimeUnit.SECONDS)
                        if (activity.attemptSpendFromBank(store, 60L)) successes.incrementAndGet()
                    }
                    assertTrue(ready.await(2, TimeUnit.SECONDS))
                    go.countDown()
                    f1.get(2, TimeUnit.SECONDS)
                    f2.get(2, TimeUnit.SECONDS)
                }

                assertEquals("Exactly one concurrent spend must succeed", 1, successes.get())
                assertEquals(60L, store.readSnapshot().bankedVaultSeconds)
                assertEquals(60L, store.readSnapshot().remainingUnlockSeconds)
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun bug13_failedSpend_whenBankEmpty_staysOpenAndShowsErrorBannerAndReleasesGuard() {
        val store = ScreenAllowanceStore.getInstance(context)
        store.grantFocusReward(60L)

        val intent = Intent(context, BlockShieldActivity::class.java).apply {
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, "YouTube")
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, "com.google.android.youtube")
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, false)
        }

        ActivityScenario.launch<BlockShieldActivity>(intent).use { scenario ->
            // Drain the bank right before the spend runs.
            clearStorePrefs(store)

            var failedResult = true
            var isFinishing = true
            scenario.onActivity { activity ->
                failedResult = activity.attemptSpendFromBank(store, 60L)
                isFinishing = activity.isFinishing
            }

            assertFalse("Spend from empty bank must fail", failedResult)
            assertFalse("Shield must NOT silently close on failed spend", isFinishing)

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("shield_spend_error_banner").assertIsDisplayed()
            composeRule.onNodeWithText("No stacked screentime remaining to spend.").assertIsDisplayed()

            // Verify guard was released so a valid spend succeeds after time is earned again.
            store.grantFocusReward(60L)
            var retryResult = false
            scenario.onActivity { activity ->
                retryResult = activity.attemptSpendFromBank(store, 30L)
            }
            assertTrue("Guard must be released after failed spend", retryResult)
            assertEquals(30L, store.readSnapshot().remainingUnlockSeconds)
        }
    }

    @Test
    fun bug13_failedSpend_whenFocusSessionActive_showsFocusLockedMessageAndStaysOpen() {
        val store = ScreenAllowanceStore.getInstance(context)
        store.grantFocusReward(120L)

        val intent = Intent(context, BlockShieldActivity::class.java).apply {
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, "Reddit")
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, "com.reddit.frontpage")
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, false)
        }

        ActivityScenario.launch<BlockShieldActivity>(intent).use { scenario ->
            store.setFocusSessionActive(true)

            var failedResult = true
            var isFinishing = true
            scenario.onActivity { activity ->
                failedResult = activity.attemptSpendFromBank(store, 60L)
                isFinishing = activity.isFinishing
            }

            assertFalse(failedResult)
            assertFalse(isFinishing)

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("shield_spend_error_banner").assertIsDisplayed()
            composeRule.onNodeWithText("Focus session is active — apps stay locked until your timer ends.")
                .assertIsDisplayed()
            assertEquals(120L, store.readSnapshot().bankedVaultSeconds)
        }
    }
}
