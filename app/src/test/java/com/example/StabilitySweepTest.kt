package com.example

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.example.data.OemCompatibilityHelper
import com.example.data.PhotoStorage
import com.example.data.PomodoroAlertNotifier
import com.example.data.WhiteNoisePlayer
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StabilitySweepTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun whiteNoiseStopBlocking_onMainLooper_doesNotBlockOrHang() {
        val player = WhiteNoisePlayer(context)
        try {
            val activeJob: CompletableJob = Job()
            val playJobField = WhiteNoisePlayer::class.java.getDeclaredField("playJob")
            playJobField.isAccessible = true
            playJobField.set(player, activeJob)

            val startNs = System.nanoTime()
            player.stopBlocking(timeoutMs = 5_000L)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

            assertTrue("stopBlocking() must cancel the active job", activeJob.isCancelled)
            assertTrue(
                "stopBlocking() on Main looper must return immediately without runBlocking (took ${elapsedMs}ms)",
                elapsedMs < 1_000L
            )
            assertFalse(player.state.value.isPlaying)
        } finally {
            player.release()
        }
    }

    @Test
    fun oemCompatibilityHelper_openBatterySettings_attemptsDirectLaunchAndFallsBackToAppInfo() {
        val attemptedActions = mutableListOf<String?>()
        val hostileContext = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent?) {
                attemptedActions.add(intent?.action)
                if (intent?.action == Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) {
                    throw ActivityNotFoundException("OEM removed battery list screen")
                }
            }
        }

        OemCompatibilityHelper.openBatterySettingsSafely(hostileContext)

        assertEquals(
            listOf(
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            ),
            attemptedActions
        )
    }

    @Test
    fun oemCompatibilityHelper_openAccessibilitySettings_attemptsDirectLaunchAndFallsBackToAppInfo() {
        val attemptedActions = mutableListOf<String?>()
        val hostileContext = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent?) {
                attemptedActions.add(intent?.action)
                if (intent?.action == Settings.ACTION_ACCESSIBILITY_SETTINGS) {
                    throw SecurityException("Restricted by OEM policy")
                }
            }
        }

        OemCompatibilityHelper.openAccessibilitySettingsSafely(hostileContext)

        assertEquals(
            listOf(
                Settings.ACTION_ACCESSIBILITY_SETTINGS,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            ),
            attemptedActions
        )
    }

    @Test
    fun oemCompatibilityHelper_openAppInfoSettings_swallowsStartActivityFailure() {
        val hostileContext = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No settings app")
            }
        }

        // Should never throw
        OemCompatibilityHelper.openAppInfoSettingsSafely(hostileContext)
    }

    @Test
    fun pomodoroAlertNotifier_ensureChannel_handlesHostileNotificationServiceSafely() {
        val hostileContext = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.NOTIFICATION_SERVICE) {
                    throw RuntimeException("DeadSystemException / OEM Binder error")
                }
                return super.getSystemService(name)
            }
        }

        // Must never crash startup when NotificationManager throws
        PomodoroAlertNotifier.ensureChannel(hostileContext)
    }

    @Test
    fun photoStorage_saveRoutinePhoto_missingFileUriReturnsNullWithoutCrashing() = runBlocking {
        val missingFile = java.io.File(context.cacheDir, "definitely_missing_photo.jpg")
        val missingUri = Uri.fromFile(missingFile)
        val saved = PhotoStorage.saveRoutinePhoto(
            context = context,
            routineId = 999L,
            sourceUri = missingUri
        )
        assertNull(saved)
    }

    @Test
    fun photoStorage_saveRoutinePhoto_writeFailureReturnsNullWithoutCrashing() = runBlocking {
        // Robolectric's ShadowBitmapFactory decodes a synthetic bitmap for content:// URIs,
        // exercising the decoded -> finalBitmap -> finally recycle path when writing fails.
        val blockerFile = java.io.File(context.cacheDir, "files_dir_blocker").apply {
            parentFile?.mkdirs()
            writeText("not a directory")
        }
        val failingFilesDirContext = object : ContextWrapper(context) {
            override fun getFilesDir(): java.io.File = blockerFile
        }
        val saved = PhotoStorage.saveRoutinePhoto(
            context = failingFilesDirContext,
            routineId = 1000L,
            sourceUri = Uri.parse("content://com.example.test/fake_photo.jpg")
        )
        blockerFile.delete()
        assertNull(saved)
    }

    @Test
    fun websiteBlockingEngine_skippedLaunch_rollsBackCountAndAllowsImmediateRetry() {
        var elapsed = 10_000L
        val fakeClock = object : com.example.data.MonoliteClock {
            override fun nowMillis(): Long = 1_700_000_000_000L + elapsed
            override fun elapsedRealtimeMillis(): Long = elapsed
        }
        val engine = com.example.blocker.WebsiteBlockingEngine(
            ownPackageName = "com.example",
            clock = fakeClock
        )
        engine.updateRules(
            listOf(
                com.example.data.BlockedDomainEntity(
                    domain = "youtube.com",
                    displayName = "YouTube",
                    isEnabled = true,
                    includeSubdomains = true,
                    isPredefined = true,
                    addedAt = 1L
                )
            )
        )
        val url = com.example.data.DomainMatcher.extractHttpUrl("https://m.youtube.com/watch?v=123")!!
        val extraction = com.example.blocker.BrowserUrlExtractionResult.Found(url, "https://m.youtube.com/watch?v=123", "url_bar")

        val first = engine.evaluate("com.android.chrome", extraction, canOpenBlockedNow = false)
        assertTrue(first is com.example.blocker.WebsiteEvaluationResult.Block)
        assertEquals(1, engine.getBlockedCountToday())

        engine.onShieldLaunchOutcome("youtube.com", launched = false, wasSkippedBeforeLaunch = true)
        assertEquals(0, engine.getBlockedCountToday())

        // Immediate retry should NOT be suppressed after a skipped launch
        elapsed += 100L
        val retry = engine.evaluate("com.android.chrome", extraction, canOpenBlockedNow = false)
        assertTrue(retry is com.example.blocker.WebsiteEvaluationResult.Block)
        assertEquals(1, engine.getBlockedCountToday())
    }

    @Test
    fun websiteBlockingEngine_failedLaunch_rollsBackCountAndEnforcesFailureBackoff() {
        var elapsed = 20_000L
        val fakeClock = object : com.example.data.MonoliteClock {
            override fun nowMillis(): Long = 1_700_000_000_000L + elapsed
            override fun elapsedRealtimeMillis(): Long = elapsed
        }
        val engine = com.example.blocker.WebsiteBlockingEngine(
            ownPackageName = "com.example",
            clock = fakeClock,
            shieldCooldownMs = 1_200L
        )
        engine.updateRules(
            listOf(
                com.example.data.BlockedDomainEntity(
                    domain = "reddit.com",
                    displayName = "Reddit",
                    isEnabled = true,
                    includeSubdomains = true,
                    isPredefined = true,
                    addedAt = 1L
                )
            )
        )
        val url = com.example.data.DomainMatcher.extractHttpUrl("https://reddit.com/r/android")!!
        val extraction = com.example.blocker.BrowserUrlExtractionResult.Found(url, "https://reddit.com/r/android", "url_bar")

        val first = engine.evaluate("com.android.chrome", extraction, canOpenBlockedNow = false)
        assertTrue(first is com.example.blocker.WebsiteEvaluationResult.Block)
        assertEquals(1, engine.getBlockedCountToday())

        engine.onShieldLaunchOutcome("reddit.com", launched = false, wasSkippedBeforeLaunch = false, failureBackoffMs = 1_500L)
        assertEquals(0, engine.getBlockedCountToday())

        // Rapid retry within backoff window should be suppressed to prevent crash/launch loops
        elapsed += 200L
        val suppressed = engine.evaluate("com.android.chrome", extraction, canOpenBlockedNow = false)
        assertTrue(suppressed is com.example.blocker.WebsiteEvaluationResult.Allow)

        // Once backoff elapses, blocking resumes cleanly
        elapsed += 1_500L
        val retry = engine.evaluate("com.android.chrome", extraction, canOpenBlockedNow = false)
        assertTrue(retry is com.example.blocker.WebsiteEvaluationResult.Block)
        assertEquals(1, engine.getBlockedCountToday())
    }

    @Test
    fun pomodoroAlarmScheduler_and_alertNotifier_handleHostileSystemServicesSafely() {
        val hostileContext = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.ALARM_SERVICE || name == Context.NOTIFICATION_SERVICE) {
                    throw SecurityException("OEM Binder failure for $name")
                }
                return super.getSystemService(name)
            }
            override fun getApplicationContext(): Context = this
        }

        // None of these may throw
        com.example.data.PomodoroAlarmScheduler.schedule(hostileContext, 60L)
        com.example.data.PomodoroAlarmScheduler.cancel(hostileContext)
        assertFalse(PomodoroAlertNotifier.canUseFullScreenIntentCompat(hostileContext))
        assertFalse(PomodoroAlertNotifier.canScheduleExactAlarmsCompat(hostileContext))
    }

    @Test
    fun screenAllowanceStore_grantFocusReward_ignoresNegativeFocusedSeconds() {
        val store = com.example.data.ScreenAllowanceStore(
            context = context,
            prefsName = "test_allowance_neg_guard_${System.nanoTime()}"
        )
        assertEquals(300L, store.grantFocusReward(300L))
        assertEquals(300L, store.readSnapshot().focusedSecondsToday)

        assertEquals(0L, store.grantFocusReward(-120L))
        assertEquals(0L, store.grantFocusReward(0L))
        assertEquals(300L, store.readSnapshot().focusedSecondsToday)
    }

    @Test
    fun monoliteRepository_evaluateCurrentDayAuthoritative_saturatesHugeXpWithoutOverflow() = runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.MonoliteDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val dao = db.monoliteDao()
            val repo = com.example.data.MonoliteRepository(
                context = context,
                dao = dao,
                prefsName = "test_xp_overflow_${System.nanoTime()}",
                database = db
            )
            dao.insertTask(
                com.example.data.TaskEntity(
                    title = "Huge A",
                    xp = 1_500_000_000,
                    isCompleted = true
                )
            )
            dao.insertTask(
                com.example.data.TaskEntity(
                    title = "Huge B",
                    xp = 1_500_000_000,
                    isCompleted = true
                )
            )

            repo.evaluateCurrentDayAuthoritative(note = "Overflow check", resetCheckboxesAfter = false)
            val eval = dao.getAllEvaluationsOnce().single()
            assertEquals(Int.MAX_VALUE, eval.earnedXp)
            assertEquals(Int.MAX_VALUE, eval.totalPlannedXp)
            assertTrue(eval.completionPercent in 0..100)
        } finally {
            db.close()
        }
    }

    @Test
    fun monoliteRepository_setRoutinePhoto_deletesOrphanFileWhenRoutineMissing() = runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.MonoliteDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val repo = com.example.data.MonoliteRepository(
                context = context,
                dao = db.monoliteDao(),
                prefsName = "test_orphan_photo_${System.nanoTime()}",
                database = db
            )
            val photosDir = java.io.File(context.filesDir, "routine_photos")
            photosDir.mkdirs()
            val beforeFiles = photosDir.listFiles()?.map { it.name }?.toSet().orEmpty()

            val result = repo.setRoutinePhoto(
                routineId = 987654L,
                uri = Uri.parse("content://com.example.test/fake_orphan_check.jpg")
            )
            assertNull(result)

            val afterFiles = photosDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            assertEquals("Orphaned photo file must be deleted when routine does not exist", beforeFiles, afterFiles)
        } finally {
            db.close()
        }
    }

    @Test
    fun ringPortionCalculator_saturatesAndComputesExactFractionWithHugeXp() {
        val hugeA = com.example.data.TaskEntity(title = "A", xp = 1_500_000_000, isCompleted = true)
        val hugeB = com.example.data.TaskEntity(title = "B", xp = 1_500_000_000, isCompleted = false)
        val hugeBDone = hugeB.copy(isCompleted = true)

        assertEquals(
            Int.MAX_VALUE,
            com.example.ui.RingPortionCalculator.safePositiveIntSum(listOf(hugeA.xp, hugeB.xp))
        )
        assertEquals(
            50f,
            com.example.ui.RingPortionCalculator.completedPercentSum(listOf(hugeA, hugeB)),
            0.01f
        )
        assertEquals(
            100f,
            com.example.ui.RingPortionCalculator.completedPercentSum(listOf(hugeA, hugeBDone)),
            0.01f
        )
    }

    @Test
    fun accessibilityDisclosureStrings_matchForegroundAndAddressBarBehavior() {
        val body = context.getString(R.string.accessibility_disclosure_body).lowercase()
        val inline = context.getString(R.string.accessibility_inline_disclosure).lowercase()
        val serviceDesc = context.getString(R.string.accessibility_service_description).lowercase()

        assertTrue("Disclosure dialog must mention foreground apps", body.contains("foreground"))
        assertTrue("Disclosure dialog must mention address bar", body.contains("address bar"))
        assertTrue("Disclosure dialog must mention offline behavior", body.contains("offline"))
        assertTrue("Disclosure dialog must not contain format specifiers", !body.contains("%"))
        assertTrue("Inline disclosure must mention address bar", inline.contains("address bar"))
        assertTrue("Service description must mention address bar", serviceDesc.contains("address bar"))
    }

    @Test
    fun pomodoroAlertNotifier_recoveryNotification_handlesMissingPermissionSafely() {
        val app = context as android.app.Application
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        shadowApp.denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        com.example.data.PomodoroAlertNotifier.notifyCompletionNeedsManualRecovery(context)
        assertTrue("No exception thrown when POST_NOTIFICATIONS is denied", true)
    }

    @Test
    fun bootAndTimeSyncReceiver_ignoresUnknownActionsAndAcceptsExactAlarmChange() {
        assertTrue(
            com.example.data.BootAndTimeSyncReceiver.ALLOWED_ACTIONS.contains(
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
            )
        )
        val receiver = com.example.data.BootAndTimeSyncReceiver()
        receiver.onReceive(context, null)
        receiver.onReceive(context, android.content.Intent("com.example.UNKNOWN_ACTION"))
    }
}

