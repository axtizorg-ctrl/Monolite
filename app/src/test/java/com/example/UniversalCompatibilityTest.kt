package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.MonoliteBlockerService
import com.example.data.BootAndTimeSyncReceiver
import com.example.data.OemCompatibilityHelper
import com.example.data.OemFamily
import com.example.data.PhotoStorage
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroTimerStore
import com.example.data.StreakCalculator
import com.example.data.WeeklyDayRecordEntity
import com.example.data.WhiteNoisePlayer
import com.example.data.WhiteNoiseProfile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * Automated Universal Android Device & OS Compatibility verification (API 24..36, 13+ OEMs,
 * multi-OEM blocker packages, reboot/time-sync timer recovery, EXIF photo downsampling, audio lifecycle).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalCompatibilityTest {

    private lateinit var context: Context
    private val tempFiles = mutableListOf<File>()
    private val tempPrefNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
        tempPrefNames.forEach { context.deleteSharedPreferences(it) }
        tempPrefNames.clear()
        context.deleteDatabase("monolite.db")
        context.deleteSharedPreferences("monolite_noise_prefs")
    }

    @Test
    @Config(sdk = [24, 33, 36])
    fun notificationChannelAndPermissionCompat_succeedsAcrossApi24To36() {
        PomodoroAlertNotifier.ensureChannel(context)
        // Below API 33, POST_NOTIFICATIONS is implicitly granted at install time
        if (android.os.Build.VERSION.SDK_INT < 33) {
            assertTrue(PomodoroAlertNotifier.hasNotificationPermission(context))
        } else {
            // In un-granted Robolectric default state on API 33+, gracefully reports false without throwing
            assertFalse(PomodoroAlertNotifier.hasNotificationPermission(context))
        }
        // Calling notifyTimerCompleted even without permission triggers no crash
        PomodoroAlertNotifier.notifyTimerCompleted(
            context = context,
            isBreakFinished = false,
            completedTitle = "Deep Work",
            focusedMinutes = 25,
            grantedSeconds = 1500L,
            restMinutes = 5,
            skippedBlockedAppsDuringRest = false
        )
    }

    @Test
    fun oemCompatibilityHelper_detectsAll13MajorOemsAndTailorsGuidance() {
        val matrix = listOf(
            Triple("Google", "Pixel 9", OemFamily.PIXEL_STOCK),
            Triple("samsung", "Galaxy S24", OemFamily.SAMSUNG),
            Triple("Xiaomi", "Xiaomi 14", OemFamily.XIAOMI_HYPEROS),
            Triple("Xiaomi", "Redmi Note 13", OemFamily.XIAOMI_HYPEROS),
            Triple("Xiaomi", "POCO X6", OemFamily.XIAOMI_HYPEROS),
            Triple("OnePlus", "OnePlus 12", OemFamily.ONEPLUS),
            Triple("OPPO", "Reno 11", OemFamily.OPPO_REALME),
            Triple("realme", "realme GT", OemFamily.OPPO_REALME),
            Triple("vivo", "V30", OemFamily.VIVO_IQOO),
            Triple("vivo", "iQOO 12", OemFamily.VIVO_IQOO),
            Triple("motorola", "Edge 50", OemFamily.MOTOROLA),
            Triple("Nothing", "Phone (2)", OemFamily.NOTHING),
            Triple("INFINIX", "Infinix HOT 40i", OemFamily.TRANSSION),
            Triple("TECNO", "Spark 20", OemFamily.TRANSSION)
        )

        matrix.forEach { (manufacturer, brand, expectedFamily) ->
            val detected = OemCompatibilityHelper.detectOemFamily(manufacturer, brand)
            assertEquals("Failed OEM match for $manufacturer / $brand", expectedFamily, detected)

            val guidanceApi34 = OemCompatibilityHelper.guidanceFor(
                manufacturer = manufacturer,
                brand = brand,
                sdkInt = 34,
                isAccessibilityEnabled = false,
                isIgnoringBatteryOptimizations = false,
                hasNotificationPermission = false
            )
            assertTrue(guidanceApi34.needsRestrictedSettingsNote)
            assertTrue(guidanceApi34.steps.isNotEmpty())
            assertTrue(guidanceApi34.steps.any { it.contains("Restricted setting") })

            val guidanceApi26 = OemCompatibilityHelper.guidanceFor(
                manufacturer = manufacturer,
                brand = brand,
                sdkInt = 26,
                isAccessibilityEnabled = false,
                isIgnoringBatteryOptimizations = false,
                hasNotificationPermission = true
            )
            assertFalse(guidanceApi26.needsRestrictedSettingsNote)
        }
    }

    @Test
    fun oemSettingsHelpers_doNotThrowWhenActivitiesMissing() {
        OemCompatibilityHelper.openAccessibilitySettingsSafely(context)
        OemCompatibilityHelper.openBatterySettingsSafely(context)
        OemCompatibilityHelper.openAppInfoSettingsSafely(context)
    }

    @Test
    fun blockerService_transientAllowlistCoversMajorOemOverlays() {
        val pkgs = MonoliteBlockerService.DEFAULT_TRANSIENT_PACKAGES
        assertTrue(pkgs.contains("com.android.systemui"))
        assertTrue(pkgs.contains("com.samsung.android.permissioncontroller"))
        assertTrue(pkgs.contains("com.miui.securitycenter"))
        assertTrue(pkgs.contains("com.oplus.safecenter"))
        assertTrue(pkgs.contains("com.coloros.safecenter"))
        assertTrue(pkgs.contains("com.vivo.permissionmanager"))
        assertTrue(pkgs.contains("com.motorola.gamemode"))
        assertTrue(pkgs.contains("com.transsion.permissioncontroller"))

        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
        assertFalse(MonoliteBlockerService.isAccessibilityServiceEnabled(context))
    }

    @Test
    fun bootAndTimeSyncReceiver_ignoresUnknownActionsAndHandlesRebootSafely() {
        val receiver = BootAndTimeSyncReceiver()
        // Unknown or null actions return safely without touching anything
        receiver.onReceive(context, null)
        receiver.onReceive(context, Intent("com.example.UNKNOWN_ACTION"))

        val prefName = "test_boot_sync_${UUID.randomUUID()}".also { tempPrefNames.add(it) }
        val clock = TestMonoliteClock()
        val store = PomodoroTimerStore(context = context, clock = clock, prefsName = prefName, scheduleAlarms = false)
        store.selectPreset(30, 5, "Focus 30")
        store.start()
        clock.advanceMinutes(10) // 20m remaining

        // Simulate device reboot with 120s power-off downtime and reset elapsedRealtime
        clock.simulateReboot(downtimeSeconds = 120L, bootElapsedMillis = 150L)
        val snap = store.onDeviceBootOrTimeSync()
        assertTrue(snap.uiState.isRunning)
        assertFalse(snap.hasExpiredJustNow)
        assertEquals(1080L, snap.uiState.remainingSeconds) // 30m - 10m - 2m = 18m
    }

    @Test
    fun photoStorage_computesPowerOfTwoSampleSizeAndSurvivesInvalidUris() = runBlocking {
        assertEquals(1, PhotoStorage.computeInSampleSize(800, 600, 1024))
        assertEquals(2, PhotoStorage.computeInSampleSize(4000, 3000, 1024))
        assertEquals(4, PhotoStorage.computeInSampleSize(8000, 6000, 1024))

        val missing = PhotoStorage.saveRoutinePhoto(
            context = context,
            routineId = 99L,
            sourceUri = Uri.parse("file:///nonexistent_${UUID.randomUUID()}.jpg")
        )
        assertNull(missing)

        // Create an oversized 2048x1024 temp PNG on disk and verify downsampling + cleanup succeeds
        val srcFile = File(context.cacheDir, "oversized_${UUID.randomUUID()}.png").also { tempFiles.add(it) }
        val bmp = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
        srcFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val savedPath = PhotoStorage.saveRoutinePhoto(
            context = context,
            routineId = 77L,
            sourceUri = Uri.fromFile(srcFile)
        )
        assertNotNull(savedPath)
        val savedFile = File(savedPath!!).also { tempFiles.add(it) }
        assertTrue(savedFile.exists() && savedFile.length() > 0L)
        PhotoStorage.deleteRoutinePhoto(savedPath)
        assertFalse(savedFile.exists())
    }

    @Test
    @Config(sdk = [24, 36])
    fun whiteNoisePlayer_generatesBoundedLoopsAndSafelyTransitionsLifecycle() {
        val soft = WhiteNoisePlayer.buildSeamlessLoopBuffer(22050, WhiteNoiseProfile.SOFT_WHITE, seconds = 1)
        val brown = WhiteNoisePlayer.buildSeamlessLoopBuffer(22050, WhiteNoiseProfile.DEEP_BROWN, seconds = 1)
        assertEquals(22050, soft.size)
        assertEquals(22050, brown.size)

        val player = WhiteNoisePlayer(context)
        player.setVolume(0.6f)
        player.setProfile(WhiteNoiseProfile.DEEP_BROWN)
        player.start()
        player.stop()
        player.release()
        assertFalse(player.state.value.isPlaying)
    }

    @Test
    fun streakCalculator_tracksMultiWeekRunsAndBreaksCorrectly() {
        val records = listOf(
            // Streak 1: 4 days (Dec 10..13)
            WeeklyDayRecordEntity(dateKey = "2026-12-10", weekKey = "2026-12-07", dayOfWeekIndex = 3, xpGained = 50, tasksCompleted = 1),
            WeeklyDayRecordEntity(dateKey = "2026-12-11", weekKey = "2026-12-07", dayOfWeekIndex = 4, xpGained = 0, tasksCompleted = 0, focusSeconds = 600),
            WeeklyDayRecordEntity(dateKey = "2026-12-12", weekKey = "2026-12-07", dayOfWeekIndex = 5, xpGained = 100, tasksCompleted = 2),
            WeeklyDayRecordEntity(dateKey = "2026-12-13", weekKey = "2026-12-07", dayOfWeekIndex = 6, xpGained = 75, tasksCompleted = 1),
            // Gap on Dec 14..28
            // Active streak 2 crossing year boundary (Dec 29 .. Jan 2 = 5 days)
            WeeklyDayRecordEntity(dateKey = "2026-12-29", weekKey = "2026-12-28", dayOfWeekIndex = 1, xpGained = 50, tasksCompleted = 1),
            WeeklyDayRecordEntity(dateKey = "2026-12-30", weekKey = "2026-12-28", dayOfWeekIndex = 2, xpGained = 50, tasksCompleted = 1),
            WeeklyDayRecordEntity(dateKey = "2026-12-31", weekKey = "2026-12-28", dayOfWeekIndex = 3, xpGained = 50, tasksCompleted = 1),
            WeeklyDayRecordEntity(dateKey = "2027-01-01", weekKey = "2026-12-28", dayOfWeekIndex = 4, xpGained = 50, tasksCompleted = 1),
            WeeklyDayRecordEntity(dateKey = "2027-01-02", weekKey = "2026-12-28", dayOfWeekIndex = 5, xpGained = 50, tasksCompleted = 1)
        )

        val summaryActive = StreakCalculator.compute(records, todayDateKey = "2027-01-02")
        assertEquals(5, summaryActive.currentStreakDays)
        assertEquals(5, summaryActive.longestStreakDays)
        assertEquals(9, summaryActive.totalSuccessfulDays)

        val summaryBroken = StreakCalculator.compute(records, todayDateKey = "2027-01-05")
        assertEquals(0, summaryBroken.currentStreakDays)
        assertEquals(5, summaryBroken.longestStreakDays)
    }
}
