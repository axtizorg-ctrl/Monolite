package com.example

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.MonoliteDnsVpnService
import com.example.data.BootAndTimeSyncReceiver
import com.example.data.MonoliteClock
import com.example.data.PhotoStorage
import com.example.data.PomodoroAlarmScheduler
import com.example.data.PomodoroCompletionReceiver
import com.example.data.WhiteNoisePlayer
import com.example.ui.components.isReadableRoutinePhotoFile
import com.example.ui.components.sanitizeDecimalInput
import com.example.ui.screens.computeSpendSliderSeconds
import com.example.ui.screens.hitTestDonutSliceIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LowSeverityAuditFixesTest {

    @Test
    fun l3_evictStaleTcpSessions_prunesEvenBelow32AndEnforcesMaxCap() {
        val sessions = ConcurrentHashMap<String, MonoliteDnsVpnService.TcpDnsSession>()
        sessions["stale_1"] = MonoliteDnsVpnService.TcpDnsSession(
            clientNextSeq = 1L,
            serverSeq = 1L,
            lastTouchedElapsedMs = 1_000L
        )
        sessions["fresh_1"] = MonoliteDnsVpnService.TcpDnsSession(
            clientNextSeq = 1L,
            serverSeq = 1L,
            lastTouchedElapsedMs = 15_000L
        )

        val removedIdle = MonoliteDnsVpnService.evictStaleTcpSessionsFromMap(
            sessions = sessions,
            nowElapsedMs = 20_000L,
            idleTimeoutMs = 10_000L,
            maxSessions = 256
        )
        assertEquals(1, removedIdle)
        assertFalse(sessions.containsKey("stale_1"))
        assertTrue(sessions.containsKey("fresh_1"))

        sessions.clear()
        for (i in 1..5) {
            sessions["s_$i"] = MonoliteDnsVpnService.TcpDnsSession(
                clientNextSeq = 1L,
                serverSeq = 1L,
                lastTouchedElapsedMs = 10_000L + i * 100L
            )
        }
        val removedExcess = MonoliteDnsVpnService.evictStaleTcpSessionsFromMap(
            sessions = sessions,
            nowElapsedMs = 11_000L,
            idleTimeoutMs = 60_000L,
            maxSessions = 3
        )
        assertEquals(2, removedExcess)
        assertEquals(3, sessions.size)
        assertFalse(sessions.containsKey("s_1"))
        assertFalse(sessions.containsKey("s_2"))
        assertTrue(sessions.containsKey("s_5"))
    }

    @Test
    fun l5_whiteNoisePlayer_failsClosedWhenAudioFocusDenied() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        shadowOf(audioManager).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        val player = WhiteNoisePlayer(context)
        try {
            player.start()
            assertFalse("WhiteNoisePlayer must not play when audio focus is denied", player.state.value.isPlaying)
        } finally {
            player.release()
        }
    }

    @Test
    fun l6_backupAndDataExtractionRules_matchAndOmitTransientTimerPrefs() {
        val projectRoot = resolveProjectRoot()
        val backupXml = File(projectRoot, "app/src/main/res/xml/backup_rules.xml").readText()
        val extractionXml = File(projectRoot, "app/src/main/res/xml/data_extraction_rules.xml").readText()

        val includeRegex = Regex("""<include\s+domain="([^"]+)"\s+path="([^"]+)"\s*/>""")
        val backupIncludes = includeRegex.findAll(backupXml)
            .map { "${it.groupValues[1]}:${it.groupValues[2]}" }
            .toList()

        val cloudBlock = Regex("""<cloud-backup>([\s\S]*?)</cloud-backup>""").find(extractionXml)?.groupValues?.get(1).orEmpty()
        val transferBlock = Regex("""<device-transfer>([\s\S]*?)</device-transfer>""").find(extractionXml)?.groupValues?.get(1).orEmpty()

        val cloudIncludes = includeRegex.findAll(cloudBlock)
            .map { "${it.groupValues[1]}:${it.groupValues[2]}" }
            .toList()
        val transferIncludes = includeRegex.findAll(transferBlock)
            .map { "${it.groupValues[1]}:${it.groupValues[2]}" }
            .toList()

        assertTrue(backupIncludes.isNotEmpty())
        assertEquals(backupIncludes, cloudIncludes)
        assertEquals(backupIncludes, transferIncludes)
        assertFalse(backupXml.contains("monolite_pomodoro_prefs.xml"))
        assertFalse(backupXml.contains("monolite_habit_timer_prefs.xml"))
        assertFalse(extractionXml.contains("monolite_pomodoro_prefs.xml"))
        assertFalse(extractionXml.contains("monolite_habit_timer_prefs.xml"))
    }

    @Test
    fun l9_sanitizeDecimalInput_allowsSingleDecimalAndEnforcesMaxLength() {
        assertEquals("12.57", sanitizeDecimalInput("12.5.7"))
        assertEquals("42.0", sanitizeDecimalInput("4a2..b0c"))
        assertEquals(".59", sanitizeDecimalInput(".5.9"))
        assertEquals("12345678", sanitizeDecimalInput("1234567890"))
        assertEquals("99", sanitizeDecimalInput("-99"))
        assertEquals("", sanitizeDecimalInput("abc---"))
    }

    @Test
    fun l16_hitTestDonutSliceIndex_mapsAnglesAndIgnoresHoleAndUnallocated() {
        // 2 slices totaling 50% of totalBase (slice 0: 0°..90°, slice 1: 90°..180°, unallocated: 180°..360°)
        val slices = listOf(25.0, 25.0)
        val total = 100.0
        val size = 200f

        // Top-right (45° from 12 o'clock, radius ~75) -> slice 0
        assertEquals(0, hitTestDonutSliceIndex(153f, 47f, size, size, slices, total))
        // Bottom-right (135° from 12 o'clock, radius ~75) -> slice 1
        assertEquals(1, hitTestDonutSliceIndex(153f, 153f, size, size, slices, total))
        // Left side (270° from 12 o'clock, unallocated) -> null
        assertNull(hitTestDonutSliceIndex(25f, 100f, size, size, slices, total))
        // Center hole -> null
        assertNull(hitTestDonutSliceIndex(100f, 100f, size, size, slices, total))
        // Outside ring -> null
        assertNull(hitTestDonutSliceIndex(250f, 100f, size, size, slices, total))
    }

    @Test
    fun l18_computeSpendSliderSeconds_snapsMinutesAndPreservesRemainderAtMax() {
        val banked = 345L // 5m 45s
        assertEquals(60L, computeSpendSliderSeconds(60f, banked))
        assertEquals(120L, computeSpendSliderSeconds(118f, banked))
        assertEquals(180L, computeSpendSliderSeconds(205f, banked))
        assertEquals(345L, computeSpendSliderSeconds(345f, banked))
        assertEquals(345L, computeSpendSliderSeconds(320f, banked))
        assertEquals(45L, computeSpendSliderSeconds(10f, 45L))
        assertEquals(0L, computeSpendSliderSeconds(Float.NaN, banked))
        assertEquals(0L, computeSpendSliderSeconds(120f, 0L))
    }

    @Test
    fun l22_pomodoroAlarmScheduler_usesInjectedClockElapsedRealtime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fakeClock = object : MonoliteClock {
            override fun nowMillis(): Long = 1_700_000_000_000L
            override fun elapsedRealtimeMillis(): Long = 50_000L
        }

        PomodoroAlarmScheduler.schedule(context, remainingSeconds = 120L, clock = fakeClock)
        val scheduled = shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(170_000L, scheduled?.triggerAtTime)
        PomodoroAlarmScheduler.cancel(context)
    }

    @Test
    fun l23_photoStorage_handlesTransposeAndTransverse_andReceiversIgnoreUnknownActions() {
        val transpose = PhotoStorage.buildExifTransformMatrix(
            orientation = ExifInterface.ORIENTATION_TRANSPOSE,
            width = 400,
            height = 300,
            maxDimension = 1024
        )
        val transverse = PhotoStorage.buildExifTransformMatrix(
            orientation = ExifInterface.ORIENTATION_TRANSVERSE,
            width = 400,
            height = 300,
            maxDimension = 1024
        )
        val normal = PhotoStorage.buildExifTransformMatrix(
            orientation = ExifInterface.ORIENTATION_NORMAL,
            width = 400,
            height = 300,
            maxDimension = 1024
        )

        assertTrue(normal.isIdentity)
        assertFalse(transpose.isIdentity)
        assertFalse(transverse.isIdentity)

        val pTranspose = floatArrayOf(1f, 0f)
        transpose.mapPoints(pTranspose)
        val pTransverse = floatArrayOf(1f, 0f)
        transverse.mapPoints(pTransverse)
        // TRANSPOSE rotates 90° then flips X -> (1,0) maps to (0,1); TRANSVERSE rotates 270° then flips X -> (0,-1).
        assertEquals(0f, pTranspose[0], 0.001f)
        assertEquals(1f, pTranspose[1], 0.001f)
        assertEquals(0f, pTransverse[0], 0.001f)
        assertEquals(-1f, pTransverse[1], 0.001f)

        val context = ApplicationProvider.getApplicationContext<Context>()
        // Receivers should safely no-op on null or unexpected actions.
        BootAndTimeSyncReceiver().onReceive(context, null)
        BootAndTimeSyncReceiver().onReceive(context, Intent("com.example.UNEXPECTED_ACTION"))
        PomodoroCompletionReceiver().onReceive(context, null)
        PomodoroCompletionReceiver().onReceive(context, Intent("com.example.UNEXPECTED_ACTION"))
    }

    @Test
    fun l24_isReadableRoutinePhotoFile_rejectsMissingDirectoryAndEmptyFiles() {
        val tempDir = java.nio.file.Files.createTempDirectory("monolite_photo_test").toFile()
        try {
            val missing = File(tempDir, "missing.jpg")
            val empty = File(tempDir, "empty.jpg").apply { createNewFile() }
            val valid = File(tempDir, "valid.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) }

            assertFalse(isReadableRoutinePhotoFile(null))
            assertFalse(isReadableRoutinePhotoFile("   "))
            assertFalse(isReadableRoutinePhotoFile(missing.absolutePath))
            assertFalse(isReadableRoutinePhotoFile(tempDir.absolutePath))
            assertFalse(isReadableRoutinePhotoFile(empty.absolutePath))
            assertTrue(isReadableRoutinePhotoFile(valid.absolutePath))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun l26_githubActionsWorkflow_runsUnitTestsBeforePackaging() {
        val projectRoot = resolveProjectRoot()
        val workflow = File(projectRoot, ".github/workflows/build-monolite.yml").readText()
        val testIndex = workflow.indexOf(":app:testDebugUnitTest")
        val releaseIndex = workflow.indexOf(":app:assembleRelease")
        val debugIndex = workflow.indexOf(":app:assembleDebug")

        assertTrue("Workflow must invoke :app:testDebugUnitTest", testIndex > 0)
        assertTrue("Workflow must run tests before :app:assembleRelease", releaseIndex > testIndex)
        assertTrue("Workflow must run tests before :app:assembleDebug", debugIndex > testIndex)
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").exists()) return dir
            dir = dir.parentFile
        }
        return File(".")
    }
}
