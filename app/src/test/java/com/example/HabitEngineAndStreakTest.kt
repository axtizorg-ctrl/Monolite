package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.HabitScheduleEngine
import com.example.data.HabitScheduleType
import com.example.data.HabitTimerStore
import com.example.data.HabitType
import com.example.data.HabitXpMath
import com.example.data.MonoliteDao
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.StreakCalculator
import kotlinx.coroutines.flow.first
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
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HabitEngineAndStreakTest {

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var dao: MonoliteDao
    private lateinit var clock: TestMonoliteClock
    private lateinit var timerStore: PomodoroTimerStore
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var habitTimerStore: HabitTimerStore
    private lateinit var repo: MonoliteRepository
    private lateinit var originalTz: TimeZone
    private lateinit var suffix: String

    @Before
    fun setUp() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        context = ApplicationProvider.getApplicationContext()
        suffix = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 14, 9, 0, 0, "Asia/Kolkata") // Monday

        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.monoliteDao()

        timerStore = PomodoroTimerStore(context, clock, "habit_pomo_$suffix", scheduleAlarms = false)
        allowanceStore = ScreenAllowanceStore(context, clock, "habit_allow_$suffix", timerStore)
        habitTimerStore = HabitTimerStore(context, clock, "habit_timer_$suffix")
        repo = MonoliteRepository(context, dao, clock, "habit_repo_$suffix", allowanceStore, database = db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteSharedPreferences("habit_pomo_$suffix")
        context.deleteSharedPreferences("habit_allow_$suffix")
        context.deleteSharedPreferences("habit_timer_$suffix")
        context.deleteSharedPreferences("habit_repo_$suffix")
        TimeZone.setDefault(originalTz)
    }

    @Test
    fun recurrenceEngine_handlesDailyWeekdaysIntervalAndDateBounds() = runBlocking {
        // Mon/Wed/Fri = bits 0, 2, 4 = 1 + 4 + 16 = 21
        val mwfId = repo.createHabit(
            title = "Strength Workout",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 3.0,
            unitLabel = "sets",
            maxXp = 60,
            scheduleType = HabitScheduleType.WEEKDAYS,
            weekdaysMask = 21,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = "2026-12-20"
        )
        val mwf = dao.getHabitById(mwfId)!!

        assertTrue(HabitScheduleEngine.isScheduledOn(mwf, "2026-12-14")) // Mon
        assertFalse(HabitScheduleEngine.isScheduledOn(mwf, "2026-12-15")) // Tue
        assertTrue(HabitScheduleEngine.isScheduledOn(mwf, "2026-12-16")) // Wed
        assertFalse(HabitScheduleEngine.isScheduledOn(mwf, "2026-12-17")) // Thu
        assertTrue(HabitScheduleEngine.isScheduledOn(mwf, "2026-12-18")) // Fri
        assertFalse(HabitScheduleEngine.isScheduledOn(mwf, "2026-12-21")) // After endDateKey

        val intervalId = repo.createHabit(
            title = "Deep Clean",
            description = "",
            habitType = HabitType.TIME,
            expectedValue = 1800.0,
            unitLabel = "sec",
            maxXp = 50,
            scheduleType = HabitScheduleType.INTERVAL,
            weekdaysMask = 127,
            intervalDays = 3,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        val intervalHabit = dao.getHabitById(intervalId)!!
        assertTrue(HabitScheduleEngine.isScheduledOn(intervalHabit, "2026-12-14"))
        assertFalse(HabitScheduleEngine.isScheduledOn(intervalHabit, "2026-12-15"))
        assertFalse(HabitScheduleEngine.isScheduledOn(intervalHabit, "2026-12-16"))
        assertTrue(HabitScheduleEngine.isScheduledOn(intervalHabit, "2026-12-17"))
        assertEquals("2026-12-17", HabitScheduleEngine.nextScheduledDateKey(intervalHabit, "2026-12-14"))
    }

    @Test
    fun proportionalHabitXp_recomputesDeterministicallyWithoutDuplicatesOrXpBottleContamination() = runBlocking {
        repo.seedStarterDataIfNeeded()
        val beforeBottleFocusXp = dao.getWeeklyRecordByDate("2026-12-14")?.xpGained ?: 0

        val habitId = repo.createHabit(
            title = "Read Technical Paper",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 20.0,
            unitLabel = "pages",
            maxXp = 100,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )

        repo.logHabitQuantityProgress(habitId, 5.0, "2026-12-14")
        var occ = dao.getHabitOccurrence(habitId, "2026-12-14")!!
        assertEquals(25, occ.earnedXp)
        assertFalse(occ.isCompleted)

        repo.logHabitQuantityProgress(habitId, 5.0, "2026-12-14")
        occ = dao.getHabitOccurrence(habitId, "2026-12-14")!!
        assertEquals(10.0, occ.actualValue, 0.001)
        assertEquals(50, occ.earnedXp)
        assertFalse(occ.isCompleted)

        // Adjusting exact back to 5 pages then up to 25 pages never duplicates XP beyond maxXp=100
        repo.setHabitDailyQuantityExact(habitId, 5.0, "2026-12-14")
        assertEquals(25, dao.getHabitOccurrence(habitId, "2026-12-14")!!.earnedXp)

        repo.setHabitDailyQuantityExact(habitId, 25.0, "2026-12-14")
        occ = dao.getHabitOccurrence(habitId, "2026-12-14")!!
        assertEquals(100, occ.earnedXp)
        assertTrue(occ.isCompleted)

        // XP Bottle / Focus XP must remain strictly isolated from Habit XP
        val afterBottleFocusXp = dao.getWeeklyRecordByDate("2026-12-14")?.xpGained ?: 0
        assertEquals(beforeBottleFocusXp, afterBottleFocusXp)
    }

    @Test
    fun forwardOnlyEdit_preservesPastOccurrencesWhileUpdatingFutureTarget() = runBlocking {
        val habitId = repo.createHabit(
            title = "Hydration",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 2000.0,
            unitLabel = "ml",
            maxXp = 40,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        repo.logHabitQuantityProgress(habitId, 2000.0, "2026-12-14")
        val day1Snapshot = dao.getHabitOccurrence(habitId, "2026-12-14")!!
        assertEquals(40, day1Snapshot.earnedXp)
        assertTrue(day1Snapshot.isCompleted)

        // Advance to next day and edit target forward-only from 2000ml/40XP -> 3000ml/90XP
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 9, 0, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        val habitBeforeEdit = dao.getHabitById(habitId)!!
        repo.logHabitQuantityProgress(habitId, 1500.0, "2026-12-15")
        repo.updateHabitForwardOnly(
            existing = dao.getHabitById(habitId)!!,
            title = "Deep Hydration",
            description = habitBeforeEdit.description,
            expectedValue = 3000.0,
            unitLabel = "ml",
            maxXp = 90,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )

        // Day 1 (past) remains completely untouched!
        val day1After = dao.getHabitOccurrence(habitId, "2026-12-14")!!
        assertEquals("Hydration", day1After.habitTitleSnapshot)
        assertEquals(2000.0, day1After.expectedValueSnapshot, 0.001)
        assertEquals(40, day1After.earnedXp)
        assertTrue(day1After.isCompleted)

        // Day 2 (today) updates forward-only: 1500 / 3000 * 90 = 45 XP
        val day2After = dao.getHabitOccurrence(habitId, "2026-12-15")!!
        assertEquals("Deep Hydration", day2After.habitTitleSnapshot)
        assertEquals(3000.0, day2After.expectedValueSnapshot, 0.001)
        assertEquals(45, day2After.earnedXp)
        assertFalse(day2After.isCompleted)
    }

    @Test
    fun safeDeleteAndArchive_preserveHistoricalOccurrencesProgressEntriesAndTimeSessions() = runBlocking {
        val qtyId = repo.createHabit(
            title = "Journal",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 1.0,
            unitLabel = "entry",
            maxXp = 30,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        repo.logHabitQuantityProgress(qtyId, 1.0, "2026-12-14", "Evening reflection")

        val timeId = repo.createHabit(
            title = "Meditation",
            description = "",
            habitType = HabitType.TIME,
            expectedValue = 600.0,
            unitLabel = "sec",
            maxXp = 50,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        repo.recordHabitTimeSession(timeId, 600L, "TIMER", "2026-12-14")

        // Soft delete both habits
        repo.deleteHabitPreserveHistory(qtyId)
        repo.deleteHabitPreserveHistory(timeId)

        // Hidden from active UI list...
        assertTrue(dao.getNonDeletedHabitsOnce().isEmpty())
        // ...yet ALL historical records & XP survive cleanly!
        assertEquals(1, dao.getHabitOccurrencesOnce(qtyId).size)
        assertEquals(30, dao.getHabitOccurrencesOnce(qtyId)[0].earnedXp)
        assertEquals(1, dao.observeHabitProgressEntries(qtyId).first().size)

        assertEquals(1, dao.getHabitOccurrencesOnce(timeId).size)
        assertEquals(50, dao.getHabitOccurrencesOnce(timeId)[0].earnedXp)
        assertEquals(1, dao.observeHabitTimeSessions(timeId).first().size)
    }

    @Test
    fun habitStreakCalculator_requires100PercentCompletionAndSkipsUnscheduledOrPausedDays() = runBlocking {
        // Mon/Wed/Fri = mask 21
        val habitId = repo.createHabit(
            title = "Algorithm Practice",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 2.0,
            unitLabel = "problems",
            maxXp = 80,
            scheduleType = HabitScheduleType.WEEKDAYS,
            weekdaysMask = 21,
            intervalDays = 1,
            startDateKey = "2026-12-14", // Mon
            endDateKey = null
        )
        // Mon Dec 14: 100% done (2/2)
        repo.logHabitQuantityProgress(habitId, 2.0, "2026-12-14")
        // Tue Dec 15: unscheduled -> must NOT break streak
        // Wed Dec 16: 100% done (2/2)
        repo.logHabitQuantityProgress(habitId, 2.0, "2026-12-16")
        // Thu Dec 17: unscheduled -> must NOT break streak
        // Fri Dec 18: scheduled, 100% done (2/2) -> streak = 3!
        repo.logHabitQuantityProgress(habitId, 2.0, "2026-12-18")

        val habit = dao.getHabitById(habitId)!!
        val streakAfter3 = StreakCalculator.computeScheduledHabitStreak(
            habit = habit,
            occurrences = dao.getHabitOccurrencesOnce(habitId),
            todayDateKey = "2026-12-18"
        )
        assertEquals(3, streakAfter3.currentStreak)
        assertEquals(3, streakAfter3.longestStreak)
        assertEquals(100, streakAfter3.completionPercent)

        // Mon Dec 21: only 50% (1/2 -> not completed) -> streak resets to 0!
        repo.logHabitQuantityProgress(habitId, 1.0, "2026-12-21")
        // Wed Dec 23 (today, pending): evaluated on Dec 23 -> Mon was partial, so currentStreak = 0, longestStreak = 3
        val streakAfterMiss = StreakCalculator.computeScheduledHabitStreak(
            habit = habit,
            occurrences = dao.getHabitOccurrencesOnce(habitId),
            todayDateKey = "2026-12-23"
        )
        assertEquals(0, streakAfterMiss.currentStreak)
        assertEquals(3, streakAfterMiss.longestStreak)
    }

    @Test
    fun habitTimerStore_persistsMonotonicStopwatchAcrossPauseAndReboot() = runBlocking {
        val id = repo.createHabit(
            title = "Piano Practice",
            description = "",
            habitType = HabitType.TIME,
            expectedValue = 1200.0,
            unitLabel = "sec",
            maxXp = 40,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )

        habitTimerStore.start(id, "2026-12-14")
        clock.advanceMinutes(5) // 300s
        val paused = habitTimerStore.pause()
        assertFalse(paused.isRunning)
        assertEquals(300L, paused.elapsedSeconds)

        // Resume and simulate device reboot with 120s downtime
        habitTimerStore.start(id, "2026-12-14")
        clock.advanceMinutes(3) // +180s -> 480s
        clock.simulateReboot(downtimeSeconds = 120L, bootElapsedMillis = 500L)

        val recreated = HabitTimerStore(context, clock, "habit_timer_$suffix")
        val afterReboot = recreated.readSnapshot()
        assertTrue(afterReboot.isRunning)
        assertEquals(600L, afterReboot.elapsedSeconds)

        val claimed = recreated.stopAndClaimSession()
        assertNotNull(claimed)
        assertEquals(600L, claimed!!.durationSeconds)
        repo.recordHabitTimeSession(
            habitId = claimed.habitId,
            durationSeconds = claimed.durationSeconds,
            source = "TIMER",
            dateKey = claimed.dateKey,
            startedAt = claimed.startedAt,
            endedAt = claimed.endedAt
        )

        val occ = dao.getHabitOccurrence(id, "2026-12-14")!!
        assertEquals(600.0, occ.actualValue, 0.001)
        assertEquals(20, occ.earnedXp)
        assertFalse(occ.isCompleted)
        assertNull(recreated.readSnapshot().activeHabitId)
    }

    @Test
    fun pauseResume_preservesClosedPauseIntervalsAcrossSubsequentStreakCalculation() = runBlocking {
        val id = repo.createHabit(
            title = "Daily Mobility",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 1.0,
            unitLabel = "session",
            maxXp = 50,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        // Mon Dec 14 & Tue Dec 15 completed
        repo.logHabitQuantityProgress(id, 1.0, "2026-12-14")
        repo.logHabitQuantityProgress(id, 1.0, "2026-12-15")

        // Pause on Wed Dec 16 (without completing Wed/Thu)
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 10, 0, 0, "Asia/Kolkata")
        repo.setHabitPaused(dao.getHabitById(id)!!, true)

        // Resume on Fri Dec 18 and complete Fri Dec 18
        clock.setDateTime(2026, Calendar.DECEMBER, 18, 9, 0, 0, "Asia/Kolkata")
        repo.setHabitPaused(dao.getHabitById(id)!!, false)
        repo.logHabitQuantityProgress(id, 1.0, "2026-12-18")

        val summary = StreakCalculator.computeScheduledHabitStreak(
            habit = dao.getHabitById(id)!!,
            occurrences = dao.getHabitOccurrencesOnce(id),
            todayDateKey = "2026-12-18",
            pauseIntervals = dao.getHabitPauseIntervalsOnce(id)
        )
        // Wed & Thu were in the closed pause interval -> streak stays continuous at 3!
        assertEquals(3, summary.currentStreak)
        assertEquals(3, summary.longestStreak)
    }

    @Test
    fun boundaryDayCompletionAndPreStartHistoricalOccurrences_preservedAcrossPauseArchiveDeleteAndStartEdit() = runBlocking {
        val id = repo.createHabit(
            title = "Writing",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 500.0,
            unitLabel = "words",
            maxXp = 50,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        repo.logHabitQuantityProgress(id, 500.0, "2026-12-14")
        repo.logHabitQuantityProgress(id, 500.0, "2026-12-15")

        // Move startDateKey forward to Dec 15 (Dec 14 is now before startDateKey), then pause/archive on Dec 15 AFTER completing Dec 15
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 18, 0, 0, "Asia/Kolkata")
        repo.updateHabitForwardOnly(
            existing = dao.getHabitById(id)!!,
            title = "Writing",
            description = "",
            expectedValue = 500.0,
            unitLabel = "words",
            maxXp = 50,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-15",
            endDateKey = null
        )
        repo.setHabitPaused(dao.getHabitById(id)!!, true)

        val summary = StreakCalculator.computeScheduledHabitStreak(
            habit = dao.getHabitById(id)!!,
            occurrences = dao.getHabitOccurrencesOnce(id),
            todayDateKey = "2026-12-15",
            pauseIntervals = dao.getHabitPauseIntervalsOnce(id)
        )
        assertEquals(2, summary.completedOccurrences)
        assertEquals(2, summary.currentStreak)
        assertEquals(2, summary.longestStreak)
    }

    @Test
    fun habitTimerStore_pausedOvernightAndResumedNextDay_attributesSecondsToCorrectDates() = runBlocking {
        val id = repo.createHabit(
            title = "Deep Reading",
            description = "",
            habitType = HabitType.TIME,
            expectedValue = 600.0,
            unitLabel = "sec",
            maxXp = 40,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        clock.setDateTime(2026, Calendar.DECEMBER, 14, 23, 50, 0, "Asia/Kolkata")
        habitTimerStore.start(id, "2026-12-14")
        clock.advanceSeconds(120) // 120s on Dec 14
        habitTimerStore.pause()

        // Resume on Dec 15 morning
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 8, 0, 0, "Asia/Kolkata")
        val resumed = habitTimerStore.start(id, "2026-12-15")
        assertEquals("2026-12-15", resumed.dateKey)
        clock.advanceSeconds(180) // 180s on Dec 15

        val sessions = habitTimerStore.stopAndClaimSessions()
        assertEquals(2, sessions.size)
        assertEquals("2026-12-14", sessions[0].dateKey)
        assertEquals(120L, sessions[0].durationSeconds)
        assertEquals("2026-12-15", sessions[1].dateKey)
        assertEquals(180L, sessions[1].durationSeconds)
    }
}
