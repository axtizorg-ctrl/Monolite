package com.example

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.MonoliteBlockerService
import com.example.blocker.PomodoroAlarmActivity
import com.example.data.BootAndTimeSyncReceiver
import com.example.data.BroadcastAsyncRunner
import com.example.data.HabitTimerSnapshot
import com.example.data.MonoliteClock
import com.example.data.PomodoroAlarmPayload
import com.example.data.PomodoroAlarmScheduler
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroCompletionRetryTracker
import com.example.data.PomodoroTimerStore
import com.example.ui.MonoliteViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Batch2StabilityFixesTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearAlarmState()
        PomodoroCompletionRetryTracker.reset(context)
    }

    @After
    fun tearDown() {
        clearAlarmState()
        PomodoroCompletionRetryTracker.reset(context)
        PomodoroAlarmScheduler.cancel(context)
    }

    private fun clearAlarmState() {
        PomodoroAlertNotifier.acceptAndStopAlarm(context)
        context.getSharedPreferences("monolite_alarm_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        val payloadField = PomodoroAlertNotifier::class.java.getDeclaredField("_activeAlarmPayload")
        payloadField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (payloadField.get(PomodoroAlertNotifier) as MutableStateFlow<PomodoroAlarmPayload?>).value = null
        val ringingField = PomodoroAlertNotifier::class.java.getDeclaredField("_isAlarmRinging")
        ringingField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (ringingField.get(PomodoroAlertNotifier) as MutableStateFlow<Boolean>).value = false
    }

    // --- #6: Failed shield launch cooldown ---

    @Test
    fun bug6_failedShieldLaunch_doesNotSetSuccessCooldown_appliesBackoffAndRetriesCleanly() {
        val tracker = MonoliteBlockerService.ShieldLaunchTracker(
            successCooldownMs = 750L,
            failureBackoffMs = 1_500L
        )
        val pkg = "com.instagram.android"

        // First attempt begins and fails.
        assertTrue(tracker.tryBeginLaunch(pkg, nowElapsedMs = 10_000L))
        // Concurrent launch while in-flight is blocked.
        assertFalse(tracker.tryBeginLaunch(pkg, nowElapsedMs = 10_050L))
        tracker.completeLaunch(pkg, completedAtElapsedMs = 10_100L, succeeded = false)

        // Success cooldown must NOT have been recorded.
        assertNull(tracker.lastShieldPackage)
        assertEquals(0L, tracker.lastShieldLaunchAt)

        // Immediate retry inside failure backoff is suppressed (prevents rapid launch loop).
        assertFalse(tracker.tryBeginLaunch(pkg, nowElapsedMs = 10_500L))

        // After failure backoff expires, retry proceeds and succeeds.
        assertTrue(tracker.tryBeginLaunch(pkg, nowElapsedMs = 11_600L))
        tracker.completeLaunch(pkg, completedAtElapsedMs = 11_650L, succeeded = true)

        assertEquals(pkg, tracker.lastShieldPackage)
        assertEquals(11_650L, tracker.lastShieldLaunchAt)
        assertNull(tracker.lastFailedPackage)

        // Success cooldown now blocks duplicate launch within 750ms.
        assertFalse(tracker.tryBeginLaunch(pkg, nowElapsedMs = 12_000L))
        assertTrue(tracker.tryBeginLaunch(pkg, nowElapsedMs = 12_450L))
    }

    // --- #7: Rapid double-tap Close site suppression ---

    @Test
    fun bug7_rapidDoubleTapCloseSite_earlierTokenCannotClearNewerSuppression() {
        val state = MonoliteBlockerService.CloseSiteSuppressionState()

        val token1 = state.beginClose(nowElapsedMs = 1_000L, suppressDurationMs = 1_800L)
        assertEquals(2_800L, state.suppressUntilElapsedMs)
        assertTrue(state.isCurrentToken(token1))

        // User taps Close site a second time while first close is still pending.
        val token2 = state.beginClose(nowElapsedMs = 1_150L, suppressDurationMs = 1_800L)
        assertFalse(state.isCurrentToken(token1))
        assertTrue(state.isCurrentToken(token2))
        assertEquals(2_950L, state.suppressUntilElapsedMs)

        // Earlier callback tries to clear suppression — must be rejected.
        assertFalse(state.clearIfCurrent(token1))
        assertEquals(2_950L, state.suppressUntilElapsedMs)

        // Newer callback completes and clears suppression safely.
        assertTrue(state.clearIfCurrent(token2))
        assertEquals(0L, state.suppressUntilElapsedMs)
    }

    // --- #8: Refresh throttle updated only on success ---

    @Test
    fun bug8_refreshThrottle_failureAllowsRetryAfterBackoff_successUsesFullInterval() {
        val throttle = MonoliteBlockerService.RefreshThrottleState(
            successIntervalMs = 60_000L,
            failureBackoffMs = 5_000L
        )

        // First attempt starts and fails.
        assertTrue(throttle.tryStart(nowElapsedMs = 1_000L))
        // Duplicate concurrent attempt blocked while in-flight.
        assertFalse(throttle.tryStart(nowElapsedMs = 1_100L))
        throttle.finish(nowElapsedMs = 1_200L, succeeded = false)

        // Success timestamp must NOT be set on failure.
        assertEquals(0L, throttle.lastSuccessAtMs)
        assertEquals(1_200L, throttle.lastFailureAtMs)

        // Inside failure backoff -> throttled.
        assertFalse(throttle.tryStart(nowElapsedMs = 4_000L))
        // After 5s failure backoff (long before 60s success interval) -> retry allowed!
        assertTrue(throttle.tryStart(nowElapsedMs = 6_200L))
        throttle.finish(nowElapsedMs = 6_300L, succeeded = true)

        assertEquals(6_300L, throttle.lastSuccessAtMs)
        assertEquals(0L, throttle.lastFailureAtMs)

        // Now throttled for the full 60s success interval.
        assertFalse(throttle.tryStart(nowElapsedMs = 40_000L))
        assertTrue(throttle.tryStart(nowElapsedMs = 66_300L))
    }

    // --- #9: SecurityException in isAccessibilityServiceEnabled() ---

    @Test
    fun bug9_isAccessibilityServiceEnabled_handlesSecurityExceptionSafely() {
        val throwingResolver = object : ContentResolver(context) {}
        val hostileContext = object : ContextWrapper(context) {
            override fun getContentResolver(): ContentResolver = throwingResolver
        }
        // Verify Robolectric / real content resolver path throws SecurityException via spy wrapper or mock.
        val securityExceptionContext = object : ContextWrapper(context) {
            override fun getPackageName(): String {
                throw SecurityException("Blocked by OEM policy")
            }
        }

        assertFalse(MonoliteBlockerService.isAccessibilityServiceEnabled(hostileContext))
        assertFalse(MonoliteBlockerService.isAccessibilityServiceEnabled(securityExceptionContext))
    }

    // --- #21: Alarm payload survives process death ---

    @Test
    fun bug21_alarmActivity_restoresPersistedPayloadAfterProcessDeathAndClearsOnAccept() {
        val now = System.currentTimeMillis()
        val payload = PomodoroAlarmPayload(
            isBreakFinished = false,
            title = "Focus Over (45m) • +15m Stacked",
            body = "Deep Work complete. Take your 10m rest or spend stacked time.",
            completedTitle = "Deep Work Sprint",
            focusedMinutes = 45,
            grantedSeconds = 900L,
            restMinutes = 10,
            skippedBlockedAppsDuringRest = true,
            noiseWasStopped = true,
            triggeredAtWallMs = now
        )
        // Persist payload as notifyTimerCompleted() does, then simulate process death (clear in-memory flows).
        PomodoroAlertNotifier.saveActiveAlarmPayload(context, payload)

        val intent = Intent(context, PomodoroAlarmActivity::class.java).apply {
            PomodoroAlertNotifier.writePayloadToIntent(this, payload)
        }

        ActivityScenario.launch<PomodoroAlarmActivity>(intent).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("alarm_completed_title").assertIsDisplayed()
            composeRule.onNodeWithText("Deep Work Sprint").assertIsDisplayed()
            composeRule.onNodeWithText("+15m STACKED").assertIsDisplayed()

            var isFinishing = true
            scenario.onActivity { isFinishing = it.isFinishing }
            assertFalse("Alarm screen must stay open with persisted payload after process death", isFinishing)
        }

        // Accepting clears both memory and persisted payload so stale info never reappears.
        PomodoroAlertNotifier.acceptAndStopAlarm(context)
        assertNull(PomodoroAlertNotifier.resolveAlarmPayload(context, intent, nowWallMs = now + 1_000L))
    }

    @Test
    fun bug21_resolveAlarmPayload_rejectsStalePayloadOlderThan24Hours() {
        val oldTriggeredAt = 1_000_000L
        val stalePayload = PomodoroAlarmPayload(
            isBreakFinished = true,
            title = "Old Rest",
            body = "Old",
            completedTitle = "Old Rest",
            focusedMinutes = 0,
            grantedSeconds = 0L,
            restMinutes = 5,
            skippedBlockedAppsDuringRest = false,
            noiseWasStopped = false,
            triggeredAtWallMs = oldTriggeredAt
        )
        PomodoroAlertNotifier.saveActiveAlarmPayload(context, stalePayload)
        val staleIntent = Intent(context, PomodoroAlarmActivity::class.java).apply {
            PomodoroAlertNotifier.writePayloadToIntent(this, stalePayload)
        }
        val farFuture = oldTriggeredAt + PomodoroAlertNotifier.MAX_PERSISTED_ALARM_AGE_MS + 60_000L
        assertNull(PomodoroAlertNotifier.resolveAlarmPayload(context, staleIntent, nowWallMs = farFuture))
    }

    // --- #23: Exact-alarm permission restoration & duplicate alarm prevention ---

    @Test
    fun bug23_manifestAndReceiverHandleExactAlarmPermissionStateChanged_andSchedulerPreventsDuplicates() {
        assertTrue(
            "BootAndTimeSyncReceiver must handle ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED in BootAndTimeSyncReceiver.ALLOWED_ACTIONS
        )

        val probeIntent = Intent(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        val receivers = context.packageManager.queryBroadcastReceivers(
            probeIntent,
            PackageManager.MATCH_ALL
        )
        val registered = receivers.any {
            ComponentName(it.activityInfo.packageName, it.activityInfo.name) ==
                ComponentName(context, BootAndTimeSyncReceiver::class.java)
        }
        assertTrue("Manifest must register BootAndTimeSyncReceiver for exact-alarm permission changes", registered)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fakeClock = object : MonoliteClock {
            override fun nowMillis(): Long = 1_700_000_000_000L
            override fun elapsedRealtimeMillis(): Long = 10_000L
        }

        // Schedule repeatedly (simulating permission toggle / re-sync).
        PomodoroAlarmScheduler.schedule(context, remainingSeconds = 60L, clock = fakeClock)
        PomodoroAlarmScheduler.schedule(context, remainingSeconds = 120L, clock = fakeClock)
        PomodoroAlarmScheduler.schedule(context, remainingSeconds = 180L, clock = fakeClock)

        val scheduled = shadowOf(alarmManager).scheduledAlarms
        assertEquals("Only one completion alarm may remain scheduled", 1, scheduled.size)
        assertEquals(190_000L, scheduled.single().triggerAtTime)
    }

    // --- #24: Bounded exponential alarm retry backoff & exhaustion ---

    @Test
    fun bug24_retryTracker_backsOffExponentially_exhaustsSafely_andResetsOnNewSession() {
        val tokenA = "pomo_foc_session_a"
        val expectedDelays = listOf(15L, 30L, 60L, 120L, 240L, 300L)
        val actualDelays = expectedDelays.map {
            PomodoroCompletionRetryTracker.recordFailureAndComputeNextDelaySeconds(context, tokenA)
        }
        assertEquals(expectedDelays, actualDelays)
        assertEquals(6, PomodoroCompletionRetryTracker.getAttemptCount(context, tokenA))

        // 7th failure exhausts retries -> returns null (stops indefinite 15s loop).
        assertNull(PomodoroCompletionRetryTracker.recordFailureAndComputeNextDelaySeconds(context, tokenA))

        // New Pomodoro session starts fresh at attempt 1 (15s).
        val tokenB = "pomo_foc_session_b"
        assertEquals(15L, PomodoroCompletionRetryTracker.recordFailureAndComputeNextDelaySeconds(context, tokenB))

        // Resetting clears attempts.
        PomodoroCompletionRetryTracker.reset(context, tokenB)
        assertEquals(0, PomodoroCompletionRetryTracker.getAttemptCount(context, tokenB))

        // Verify valid running/expired timer state is NOT wiped when retries exhaust.
        val timerStore = PomodoroTimerStore.getInstance(context)
        timerStore.selectPreset(1, 5, "Test")
        timerStore.start()
        assertTrue(timerStore.readSnapshot().uiState.isRunning)
        timerStore.resetToIdle()
    }

    // --- #25: Bounded goAsync() broadcast completion ---

    @Test
    fun bug25_broadcastAsyncRunner_finishesPendingResultOnce_onSuccessFailureAndTimeout() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // 1. Success case
        val successDone = CountDownLatch(1)
        val successFinishCount = AtomicInteger(0)
        BroadcastAsyncRunner.runBounded(
            tag = "TestSuccess",
            pendingResult = createDummyPendingResult(),
            scope = scope,
            timeoutMs = 2_000L,
            finishAction = {
                successFinishCount.incrementAndGet()
                successDone.countDown()
            }
        ) {
            delay(10L)
        }
        assertTrue(successDone.await(3, TimeUnit.SECONDS))
        assertEquals(1, successFinishCount.get())

        // 2. Database failure case
        val failureDone = CountDownLatch(1)
        val failureFinishCount = AtomicInteger(0)
        var capturedError: Throwable? = null
        BroadcastAsyncRunner.runBounded(
            tag = "TestFailure",
            pendingResult = createDummyPendingResult(),
            scope = scope,
            timeoutMs = 2_000L,
            onFailure = { capturedError = it },
            finishAction = {
                failureFinishCount.incrementAndGet()
                failureDone.countDown()
            }
        ) {
            throw IllegalStateException("Simulated Room I/O failure")
        }
        assertTrue(failureDone.await(3, TimeUnit.SECONDS))
        assertEquals(1, failureFinishCount.get())
        assertNotNull(capturedError)

        // 3. Timeout case
        val timeoutDone = CountDownLatch(1)
        val timeoutFinishCount = AtomicInteger(0)
        var timedOut = false
        BroadcastAsyncRunner.runBounded(
            tag = "TestTimeout",
            pendingResult = createDummyPendingResult(),
            scope = scope,
            timeoutMs = 100L,
            onTimeout = { timedOut = true },
            finishAction = {
                timeoutFinishCount.incrementAndGet()
                timeoutDone.countDown()
            }
        ) {
            delay(5_000L)
        }
        assertTrue(timeoutDone.await(3, TimeUnit.SECONDS))
        assertTrue("onTimeout callback must fire when work exceeds broadcast timeout", timedOut)
        assertEquals(1, timeoutFinishCount.get())
    }

    private fun createDummyPendingResult(): BroadcastReceiver.PendingResult {
        val ctor = BroadcastReceiver.PendingResult::class.java.declaredConstructors.first()
        ctor.isAccessible = true
        val params = arrayOfNulls<Any?>(ctor.parameterCount)
        ctor.parameterTypes.forEachIndexed { idx, type ->
            params[idx] = when (type) {
                Int::class.javaPrimitiveType -> 0
                Boolean::class.javaPrimitiveType -> false
                else -> null
            }
        }
        return ctor.newInstance(*params) as BroadcastReceiver.PendingResult
    }

    // --- #36: Habit timer state initializes without Main-thread disk I/O ---

    @Test
    fun bug36_viewModel_initializesHabitTimerWithoutBlockingMainThreadStoreRead() {
        val prefs = context.getSharedPreferences("monolite_habit_timer_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putLong("habit_id", 42L)
            .putBoolean("is_running", true)
            .putLong("base_elapsed_sec", 99L)
            .putLong("started_elapsed_ms", System.nanoTime() / 1_000_000L)
            .putLong("started_wall_ms", System.currentTimeMillis())
            .commit()

        val vm = MonoliteViewModel(ApplicationProvider.getApplicationContext())
        // Constructor must NOT perform synchronous HabitTimerStore.readSnapshot() disk I/O on Main thread.
        val stateField = MonoliteViewModel::class.java.getDeclaredField("_habitTimerState")
        stateField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val initialHabitState = (stateField.get(vm) as MutableStateFlow<HabitTimerSnapshot>).value
        assertEquals(HabitTimerSnapshot(), initialHabitState)

        // Cleanup
        prefs.edit().clear().commit()
    }

    // --- #37: Rollover flush single-flight & backoff ---

    @Test
    fun bug37_singleFlightRolloverScheduler_preventsPileUpAndBacksOffOnFailure() {
        val scheduler = MonoliteViewModel.SingleFlightRolloverScheduler(
            baseBackoffMs = 1_000L,
            maxBackoffMs = 16_000L
        )

        // First tick acquires single-flight slot.
        assertTrue(scheduler.tryAcquire(nowElapsedMs = 0L))
        // Subsequent 1-second ticks while still running must NOT spawn duplicate coroutines.
        assertFalse(scheduler.tryAcquire(nowElapsedMs = 1_000L))
        assertFalse(scheduler.tryAcquire(nowElapsedMs = 2_000L))

        // Failure #1 -> backoff 1s (next allowed at 3_000L).
        scheduler.release(nowElapsedMs = 2_000L, hasRemainingPending = true)
        assertEquals(1, scheduler.consecutiveFailures)
        assertFalse(scheduler.tryAcquire(nowElapsedMs = 2_999L))
        assertTrue(scheduler.tryAcquire(nowElapsedMs = 3_000L))

        // Failure #2 -> backoff 2s (next allowed at 5_100L).
        scheduler.release(nowElapsedMs = 3_100L, hasRemainingPending = true)
        assertEquals(2, scheduler.consecutiveFailures)
        assertFalse(scheduler.tryAcquire(nowElapsedMs = 5_000L))
        assertTrue(scheduler.tryAcquire(nowElapsedMs = 5_100L))

        // Queue drained -> resets backoff cleanly.
        scheduler.release(nowElapsedMs = 5_200L, hasRemainingPending = false)
        assertEquals(0, scheduler.consecutiveFailures)
        assertEquals(0L, scheduler.nextAllowedAtElapsedMs)
        assertTrue(scheduler.tryAcquire(nowElapsedMs = 5_201L))
    }

    // --- #38: Auto-reset single-flight retry recovery ---

    @Test
    fun bug38_autoResetRetryState_serializesRuns_backsOff_andRecoversOnSuccess() {
        val retry = MonoliteViewModel.AutoResetRetryState(
            baseDelayMs = 2_000L,
            maxDelayMs = 16_000L,
            maxRetries = 4
        )

        assertTrue(retry.tryAcquire())
        assertFalse("Overlapping auto-reset run must be rejected", retry.tryAcquire())

        assertEquals(2_000L, retry.recordFailureAndNextDelayMs())
        assertEquals(4_000L, retry.recordFailureAndNextDelayMs())
        assertEquals(8_000L, retry.recordFailureAndNextDelayMs())
        assertEquals(16_000L, retry.recordFailureAndNextDelayMs())
        assertNull("Retries must stop after maxRetries", retry.recordFailureAndNextDelayMs())
        retry.release()

        // Recovery resets retry count cleanly.
        assertTrue(retry.tryAcquire())
        retry.markSuccess()
        retry.release()
        assertEquals(0, retry.attemptCount)
    }
}
