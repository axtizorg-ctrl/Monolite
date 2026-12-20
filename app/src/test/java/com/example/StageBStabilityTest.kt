package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.HabitScheduleType
import com.example.data.HabitType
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageBStabilityTest {

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var clock: TestMonoliteClock
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var repo: MonoliteRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val id = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 18, 12, 0, 0)
        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        allowanceStore = ScreenAllowanceStore(context, clock = clock, prefsName = "stage_b_allow_$id")
        repo = MonoliteRepository(
            context = context,
            dao = db.monoliteDao(),
            clock = clock,
            prefsName = "stage_b_prefs_$id",
            allowanceStoreOverride = allowanceStore,
            database = db
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- #6: PomodoroTimerStore.selectPreset clears session token & persists linked task / break penalty ---

    @Test
    fun fix6_pomodoroTimerStore_selectPresetClearsTokenAndPersistsLinkedTaskAndPenalty() {
        val prefsName = "pomo_fix6_${UUID.randomUUID()}"
        val store1 = PomodoroTimerStore(context, clock = clock, prefsName = prefsName, scheduleAlarms = false)
        store1.start()
        val startedToken = store1.readSnapshot().completionToken
        assertTrue(startedToken.isNotBlank())

        store1.pause()
        store1.selectPreset(focusMinutes = 40, restMinutes = 10, presetName = "Deep")
        val afterPreset = store1.readSnapshot()
        assertEquals("", afterPreset.completionToken)
        assertEquals(40, afterPreset.uiState.targetMinutes)
        assertEquals(10, afterPreset.uiState.restMinutes)

        store1.setLinkedTask(99L, "Ship release", "Normal")
        store1.enterBreakPhase()
        store1.setLinkedTask(99L, "Ship release", "Normal")
        store1.start()
        store1.markBlockedAppUsedDuringBreak()

        // Re-read from a fresh instance backed by the same SharedPreferences
        val store2 = PomodoroTimerStore(context, clock = clock, prefsName = prefsName, scheduleAlarms = false)
        val reloaded = store2.readSnapshot().uiState
        assertEquals(99L, reloaded.linkedTaskId)
        assertEquals("Ship release", reloaded.linkedTaskTitle)
        assertEquals("Normal", reloaded.linkedTaskSource)
        assertTrue(reloaded.usedBlockedAppDuringBreak)
    }

    // --- #11: Expired intervals report hasExpiredJustNow cleanly so reset/skip finishes before reset ---

    @Test
    fun fix11_pomodoroTimerStore_expiredSessionNotLostBeforeFinalization() {
        val prefsName = "pomo_fix11_${UUID.randomUUID()}"
        val store = PomodoroTimerStore(context, clock = clock, prefsName = prefsName, scheduleAlarms = false)
        store.selectPreset(focusMinutes = 1, restMinutes = 5, presetName = "Quick")
        store.start()
        clock.advanceSeconds(65L)

        val snap = store.readSnapshot()
        assertTrue(snap.hasExpiredJustNow)
        assertEquals(0L, snap.uiState.remainingSeconds)
        assertEquals(60L, snap.uiState.elapsedSeconds)

        // Claiming expired interval records full focus duration and enters break cleanly
        val claimed = store.claimExpiredInterval()
        assertNotNull(claimed)
        assertEquals(60L, claimed!!.completedSnapshot.elapsedSeconds)
        assertTrue(claimed.nextUiState.isBreakPhase)
    }

    // --- #12 & #34: Authoritative DB evaluation and toggle behavior ---

    @Test
    fun fix12_and_fix34_authoritativeToggleAndDailyEvaluationReadFromDatabase() = runBlocking {
        val routineId = repo.createRoutine("Morning", "Anchor", "pillar")
        repo.addTask(routineId, "Hydrate", xp = 25)
        val hydrateTask = db.monoliteDao().getAllTasksOnce().single { it.title == "Hydrate" }
        val toggled = repo.toggleTask(hydrateTask)
        assertTrue(toggled?.isCompleted == true)
        val toggledBack = repo.toggleTask(hydrateTask)
        assertFalse(toggledBack?.isCompleted == true)

        // Complete task directly in DB and evaluate authoritatively
        repo.toggleTask(hydrateTask)
        repo.addTask(null, "Deep Work", xp = 75) // uncompleted -> total 100 XP, earned 25 XP -> 25%
        repo.evaluateCurrentDayAuthoritative(note = "Verified DB", resetCheckboxesAfter = true)

        val evaluations = db.monoliteDao().observeDailyEvaluations().first()
        val latest = evaluations.first()
        assertEquals(25, latest.earnedXp)
        assertEquals(100, latest.totalPlannedXp)
        assertEquals(25, latest.completionPercent)
        assertEquals(1, latest.completedTasksCount)
        assertEquals(2, latest.totalTasksCount)
        assertEquals("SPARK", latest.rankTitle)

        // Checkboxes were reset atomically inside same transaction
        val remainingTasks = db.monoliteDao().getAllTasksOnce()
        assertTrue(remainingTasks.all { !it.isCompleted })
    }

    // --- #13: Archiving and restoring a habit preserves streak across archived intervals ---

    @Test
    fun fix13_archivingAndRestoringHabit_preservesStreakAcrossArchivedDays() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 14, 9, 0, 0)
        val habitId = repo.createHabit(
            title = "Read",
            description = "20m",
            habitType = HabitType.QUANTITY,
            expectedValue = 1.0,
            unitLabel = "done",
            maxXp = 20,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 0x7F,
            intervalDays = 1,
            startDateKey = "2026-12-14",
            endDateKey = null
        )
        // Complete Dec 14 and Dec 15
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-14")
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 9, 0, 0)
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-15")

        // Archive on Dec 16 -> should open pause/archive interval so Dec 16..19 aren't missed
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 10, 0, 0)
        val archived = repo.toggleHabitArchived(habitId)
        assertTrue(archived?.isArchived == true)

        // Restore on Dec 20 and complete Dec 20..21
        clock.setDateTime(2026, Calendar.DECEMBER, 20, 8, 0, 0)
        val restored = repo.toggleHabitArchived(habitId)
        assertFalse(restored?.isArchived == true)
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-20")
        clock.setDateTime(2026, Calendar.DECEMBER, 21, 8, 0, 0)
        repo.logHabitQuantityProgress(habitId, 1.0, dateKey = "2026-12-21")

        val habit = db.monoliteDao().getHabitById(habitId)!!
        val occs = db.monoliteDao().getHabitOccurrencesOnce(habitId)
        val pauses = db.monoliteDao().getHabitPauseIntervalsOnce(habitId)
        val summary = StreakCalculator.computeScheduledHabitStreak(
            habit = habit,
            occurrences = occs,
            todayDateKey = "2026-12-21",
            pauseIntervals = pauses
        )
        // Dec 14, Dec 15, Dec 20, Dec 21 = 4 completed scheduled days uninterrupted by Dec 16..19 archive
        assertEquals(4, summary.currentStreak)
        assertEquals(4, summary.longestStreak)
    }

    // --- #26: StreakCalculator bounds scan window to avoid multi-decade loops ---

    @Test
    fun fix26_streakCalculator_handlesVeryOldStartDateFast() {
        val oldHabit = com.example.data.HabitEntity(
            id = 55L,
            title = "Ancient",
            habitType = HabitType.QUANTITY.name,
            expectedValue = 1.0,
            unitLabel = "rep",
            maxXp = 10,
            startDateKey = "1900-01-01",
            scheduleType = HabitScheduleType.DAILY.name,
            weekdaysMask = 0x7F,
            createdAt = 1L
        )
        val startNs = System.nanoTime()
        val streak = StreakCalculator.computeScheduledHabitStreak(
            habit = oldHabit,
            occurrences = emptyList(),
            todayDateKey = "2026-12-18",
            pauseIntervals = emptyList()
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals(0, streak.currentStreak)
        assertTrue("Expected bounded streak scan < 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }
}
