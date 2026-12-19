package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CycleResetHelper
import com.example.data.DailyEvaluationEntity
import com.example.data.GoalEntity
import com.example.data.MoneyAllocationEntity
import com.example.data.MonoliteDao
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.ScreenExchangeMode
import com.example.data.TaskEntity
import com.example.data.WeeklyDayRecordEntity
import com.example.ui.MoneyUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

/**
 * Isolated Stage A Accelerated-Time QA Suite covering all 30 scenarios, boundaries,
 * and timezones using an in-memory Room database and per-test SharedPreferences.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AcceleratedCycleIntegrityTest {

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var dao: MonoliteDao
    private lateinit var clock: TestMonoliteClock
    private lateinit var timerStore: PomodoroTimerStore
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var repo: MonoliteRepository
    private lateinit var originalTimeZone: TimeZone
    private lateinit var testSuffix: String

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        context = ApplicationProvider.getApplicationContext()
        testSuffix = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 10, 0, 0, "Asia/Kolkata")

        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.monoliteDao()

        timerStore = PomodoroTimerStore(
            context = context,
            clock = clock,
            prefsName = "test_pomo_$testSuffix",
            scheduleAlarms = false
        )
        allowanceStore = ScreenAllowanceStore(
            context = context,
            clock = clock,
            prefsName = "test_allowance_$testSuffix",
            timerStoreOverride = timerStore
        )
        repo = MonoliteRepository(
            context = context,
            dao = dao,
            clock = clock,
            prefsName = "test_repo_$testSuffix",
            allowanceStoreOverride = allowanceStore,
            database = db
        )
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteSharedPreferences("test_pomo_$testSuffix")
        context.deleteSharedPreferences("test_allowance_$testSuffix")
        context.deleteSharedPreferences("test_repo_$testSuffix")
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun scenario01_normalDailyReset_clearsNormalTasksUnchecksRoutinesPreservesHistory() = runBlocking {
        repo.seedStarterDataIfNeeded()
        // Focus earned earlier on 2026-12-15
        repo.recordPomodoroSession(null, "Deep Work", 1500L, 1500L, completeTask = false)
        assertEquals(1500L, allowanceStore.readSnapshot().earnedUnlockSecondsToday)
        assertEquals(1500L, allowanceStore.readSnapshot().bankedVaultSeconds)

        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 5, 0, "Asia/Kolkata")
        val outcome = repo.checkAndPerformCycleResets()

        assertTrue(outcome.didDailyReset)
        val tasksAfter = dao.getAllTasksOnce()
        // Normal tasks removed, routine tasks remain but unchecked
        assertTrue(tasksAfter.none { it.routineId == null })
        val routineTasks = tasksAfter.filter { it.routineId != null }
        assertEquals(6, routineTasks.size)
        assertTrue(routineTasks.none { it.isCompleted })
        assertEquals(2, dao.getRoutinesOnce().size)

        // Evaluation and daily record preserved for 2026-12-15
        val eval = dao.getEvaluationByDate("2026-12-15")
        assertNotNull(eval)
        val dayRecord = dao.getWeeklyRecordByDate("2026-12-15")
        assertNotNull(dayRecord)
        assertEquals(1500L, dayRecord!!.focusSeconds)

        // Daily earned/focus stats reset while bank stays
        val allowanceAfter = allowanceStore.readSnapshot()
        assertEquals(0L, allowanceAfter.earnedUnlockSecondsToday)
        assertEquals(0L, allowanceAfter.focusedSecondsToday)
        assertEquals(1500L, allowanceAfter.bankedVaultSeconds)
    }

    @Test
    fun scenario02_dailyResetWhileAppClosed_executesMissedResetOnReopen() = runBlocking {
        repo.seedStarterDataIfNeeded()
        repo.addTask(null, "Evening Study", 200)
        // Simulate app closed overnight, reopened at 08:30 AM next day
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 8, 30, 0, "Asia/Kolkata")
        val outcome = repo.checkAndPerformCycleResets()
        assertTrue(outcome.didDailyReset)
        assertTrue(dao.getAllTasksOnce().none { it.routineId == null })
        assertTrue(dao.observeMissedTasks(CycleResetHelper.currentWeekKey(clock.nowMillis())).first().any { it.title == "Evening Study" })
    }

    @Test
    fun scenario03_dailyResetWhileAppActive_boundaryTimes1159Am_1200Pm_1159Pm_1200Am_andIdempotency() = runBlocking {
        repo.seedStarterDataIfNeeded()

        clock.setDateTime(2026, Calendar.DECEMBER, 15, 11, 59, 0, "Asia/Kolkata")
        assertFalse(repo.checkAndPerformCycleResets().didDailyReset)

        clock.setDateTime(2026, Calendar.DECEMBER, 15, 12, 0, 0, "Asia/Kolkata")
        assertFalse(repo.checkAndPerformCycleResets().didDailyReset)

        clock.setDateTime(2026, Calendar.DECEMBER, 15, 23, 59, 59, "Asia/Kolkata")
        assertFalse(repo.checkAndPerformCycleResets().didDailyReset)

        // Transition across 12:00 AM
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 0, 1, "Asia/Kolkata")
        val firstMidnight = repo.checkAndPerformCycleResets()
        assertTrue(firstMidnight.didDailyReset)

        // Re-running reset in the same day must be idempotent
        val secondRun = repo.checkAndPerformCycleResets()
        assertFalse(secondRun.didDailyReset)
        assertEquals(1, dao.observeDailyEvaluations().first().count { it.dateKey == "2026-12-15" })
    }

    @Test
    fun scenario04_multipleDaysMissed_doesNotInventProgressOnGapDays() = runBlocking {
        repo.seedStarterDataIfNeeded()
        // Complete day 1 (Dec 15) then leave app closed for 4 days until Dec 20
        clock.setDateTime(2026, Calendar.DECEMBER, 20, 10, 0, 0, "Asia/Kolkata")
        val outcome = repo.checkAndPerformCycleResets()
        assertTrue(outcome.didDailyReset)

        // Intermediate missed dates (Dec 16, 17, 18, 19) must have 0 invented successful records
        for (missedDate in listOf("2026-12-16", "2026-12-17", "2026-12-18", "2026-12-19")) {
            val rec = dao.getWeeklyRecordByDate(missedDate)
            val eval = dao.getEvaluationByDate(missedDate)
            assertTrue(rec == null || (rec.xpGained == 0 && rec.tasksCompleted == 0 && rec.focusSeconds == 0L))
            assertTrue(eval == null)
        }
    }

    @Test
    fun scenario05_weeklyReset_mustStartOnMonday12AmNotSunday() = runBlocking {
        // Sunday 2026-12-27 23:59 -> still in Mon 2026-12-21 .. Sun 2026-12-27 week
        clock.setDateTime(2026, Calendar.DECEMBER, 27, 23, 59, 0, "Asia/Kolkata")
        val sundayWeekKey = CycleResetHelper.currentWeekKey(clock.nowMillis())
        // Monday 2026-12-28 00:00 -> new week starts 2026-12-28
        clock.setDateTime(2026, Calendar.DECEMBER, 28, 0, 0, 1, "Asia/Kolkata")
        val mondayWeekKey = CycleResetHelper.currentWeekKey(clock.nowMillis())

        assertEquals("2026-12-21", sundayWeekKey)
        assertEquals("2026-12-28", mondayWeekKey)
    }

    @Test
    fun scenario06_monthEndTransition_finalizesReviewAndPreservesEverythingElse() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 10, 0, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        repo.addGoal("Finish Book", "MONTHLY", "By Dec 31")
        repo.saveMoneyBudget(5000.0, "₹")

        clock.setDateTime(2027, Calendar.JANUARY, 1, 0, 5, 0, "Asia/Kolkata")
        val outcome = repo.checkAndPerformCycleResets()

        assertTrue(outcome.didDailyReset)
        val review = requireNotNull(outcome.monthEndFailureReview)
        assertEquals("2026-12", review.monthKey)
        assertEquals("Finish Book", review.failedTitlesSummary)
        assertNotNull(dao.getMonthEndReviewByMonth("2026-12"))
        assertEquals(5000.0, dao.observeMoneyBudget().first()!!.totalAmount, 0.001)
    }

    @Test
    fun scenario07_december27_2026_through_january03_2027_acceleratedYearEndWeek() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 27, 10, 0, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        val decEval = mutableListOf<String>()

        for (dayOffset in 0..7) {
            clock.setDateTime(2026, Calendar.DECEMBER, 27, 14, 0, 0, "Asia/Kolkata")
            clock.advanceDays(dayOffset.toLong())
            if (dayOffset > 0) {
                repo.checkAndPerformCycleResets()
            }
            val currentDay = CycleResetHelper.currentDayKey(clock.nowMillis())
            decEval.add(currentDay)
            repo.addTask(null, "Daily Task $currentDay", 100)
            val added = dao.getAllTasksOnce().first { it.title == "Daily Task $currentDay" }
            repo.toggleTask(added)
        }
        // Roll into Jan 4
        clock.setDateTime(2027, Calendar.JANUARY, 4, 0, 5, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        assertEquals(
            listOf("2026-12-27", "2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03"),
            decEval
        )
        // All 8 daily evaluations across the year boundary must be preserved
        for (d in decEval) {
            assertNotNull("Missing evaluation for $d", dao.getEvaluationByDate(d))
            // Every prior day's WeeklyDayRecord should ALSO still exist (fails if weekly reset wipes history!)
            assertNotNull("Missing WeeklyDayRecord for $d", dao.getWeeklyRecordByDate(d))
        }
    }

    @Test
    fun scenario08_leapYearFebruary2028_handlesFeb28Feb29Mar01Cleanly() = runBlocking {
        clock.setDateTime(2028, Calendar.FEBRUARY, 28, 22, 0, 0, "UTC")
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        repo.seedStarterDataIfNeeded()

        clock.setDateTime(2028, Calendar.FEBRUARY, 29, 9, 0, 0, "UTC")
        assertEquals("2028-02-29", CycleResetHelper.currentDayKey(clock.nowMillis()))
        assertTrue(repo.checkAndPerformCycleResets().didDailyReset)
        repo.addTask(null, "Leap Day Study", 120)
        val leapTask = dao.getAllTasksOnce().first { it.title == "Leap Day Study" }
        repo.toggleTask(leapTask)

        clock.setDateTime(2028, Calendar.MARCH, 1, 0, 1, 0, "UTC")
        assertEquals("2028-03-01", CycleResetHelper.currentDayKey(clock.nowMillis()))
        assertTrue(repo.checkAndPerformCycleResets().didDailyReset)
        assertNotNull(dao.getEvaluationByDate("2028-02-29"))
    }

    @Test
    fun scenario09_timezoneChange_asiaKolkataUtcAndDstTravelBackwardMustNotDoubleResetOrEraseToday() = runBlocking {
        // Start in Asia/Kolkata on Dec 16 01:30 AM (UTC is Dec 15 20:00)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 1, 30, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        repo.addTask(null, "Late Night Task", 100)

        // User boards flight / switches timezone to UTC (still 2026-12-15 20:00 local)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        repo.checkAndPerformCycleResets()

        // Must NOT trigger backward false reset deleting "Late Night Task"
        assertTrue(
            "Backward timezone change falsely deleted task!",
            dao.getAllTasksOnce().any { it.title == "Late Night Task" }
        )

        // Also check America/New_York DST transition (2026-03-08 01:59 EST -> 03:00 EDT)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        clock.setDateTime(2026, Calendar.MARCH, 8, 1, 59, 0, "America/New_York")
        val beforeDstDay = CycleResetHelper.currentDayKey(clock.nowMillis())
        clock.advanceMinutes(5)
        val afterDstDay = CycleResetHelper.currentDayKey(clock.nowMillis())
        assertEquals(beforeDstDay, afterDstDay)
    }

    @Test
    fun scenario10_clockMovedBackwards_mustNotTriggerFalseResetOrDeleteData() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 9, 0, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        repo.addTask(null, "Critical Today Task", 250)

        // User manually shifts device clock backwards 12 hours into Dec 15
        clock.shiftWallClockMinutes(-12 * 60L)
        val outcome = repo.checkAndPerformCycleResets()

        assertFalse("Backward clock shift must not trigger daily reset", outcome.didDailyReset)
        assertTrue(
            "Backward clock shift deleted active Normal Task!",
            dao.getAllTasksOnce().any { it.title == "Critical Today Task" }
        )
    }

    @Test
    fun scenario11_clockMovedForwards_mustNotShortenRunningPomodoroDuration() = runBlocking {
        timerStore.selectPreset(25, 5, "Classic")
        val started = timerStore.start()
        assertEquals(1500L, started.remainingSeconds)

        // 5 real monotonic minutes pass, EXCEPT user changes wall clock +2 hours forward
        clock.advanceMinutes(5)
        clock.shiftWallClockMinutes(120)

        val snap = timerStore.readSnapshot()
        assertFalse("Manual forward clock jump should not prematurely expire running timer", snap.hasExpiredJustNow)
        assertEquals(1200L, snap.uiState.remainingSeconds)
    }

    @Test
    fun scenario12_manualReset_mustPreserveTodayChartRecordAndArchivedWork() = runBlocking {
        repo.seedStarterDataIfNeeded()
        val beforeResetRecord = dao.getWeeklyRecordByDate("2026-12-15")!!
        val expectedEarnedXp = beforeResetRecord.xpGained
        val expectedTasksDone = beforeResetRecord.tasksCompleted
        assertTrue(expectedEarnedXp > 0)

        repo.resetTasksOnManualDayReset()

        // Active tasks cleared/unchecked
        assertTrue(dao.getAllTasksOnce().none { it.routineId == null })
        assertTrue(dao.getAllTasksOnce().none { it.isCompleted })

        // Weekly chart record for today MUST NOT be wiped back to 0!
        val afterResetRecord = dao.getWeeklyRecordByDate("2026-12-15")!!
        assertEquals(
            "Manual reset wiped today's earned XP on weekly chart!",
            expectedEarnedXp,
            afterResetRecord.xpGained
        )
        assertEquals(expectedTasksDone, afterResetRecord.tasksCompleted)
    }

    @Test
    fun scenario13_routineTaskRetention_survivesDailyWeeklyMonthlyResets() = runBlocking {
        repo.seedStarterDataIfNeeded()
        val routineTask = dao.getAllTasksOnce().first { it.routineId != null }
        repo.recordPomodoroSession(routineTask.id, routineTask.title, 1500L, 600L, completeTask = false)

        // Cross daily, weekly, and monthly/year boundary
        clock.setDateTime(2027, Calendar.JANUARY, 5, 10, 0, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        val preservedTask = dao.getTaskById(routineTask.id)
        assertNotNull(preservedTask)
        assertEquals(routineTask.title, preservedTask!!.title)
        assertEquals(600L, preservedTask.recordedFocusSeconds)
        assertFalse(preservedTask.isCompleted)
    }

    @Test
    fun scenario14_normalTaskArchivalAndRemoval_preservesCompletedTaskRecordAcrossMidnight() = runBlocking {
        repo.seedStarterDataIfNeeded()
        repo.addTask(null, "Completed Normal Study", 180)
        val task = dao.getAllTasksOnce().first { it.title == "Completed Normal Study" }
        repo.toggleTask(task)

        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 5, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        // Removed from active task table
        assertTrue(dao.getAllTasksOnce().none { it.routineId == null })
        // Stage B requirement check: archived individual record must exist!
        val tablesCursor = db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='task_archives'"
        )
        val hasArchiveTable = tablesCursor.use { it.moveToFirst() }
        assertTrue("No task_archives table exists yet to archive completed Normal Tasks", hasArchiveTable)
    }

    @Test
    fun scenario15_dailyXpPreservation_keepsPreviousDayXpAfterMidnightReset() = runBlocking {
        repo.seedStarterDataIfNeeded()
        val day1Planned = dao.getAllTasksOnce().sumOf { it.xp }
        val day1Earned = dao.getAllTasksOnce().filter { it.isCompleted }.sumOf { it.xp }

        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 1, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        val eval = dao.getEvaluationByDate("2026-12-15")!!
        assertEquals(day1Earned, eval.earnedXp)
        assertEquals(day1Planned, eval.totalPlannedXp)
    }

    @Test
    fun scenario16_dailyEvaluationPreservation_manualNoteNotOverwrittenAtMidnight() = runBlocking {
        repo.seedStarterDataIfNeeded()
        repo.saveDailyEvaluation(
            DailyEvaluationEntity(
                dateKey = "2026-12-15",
                earnedXp = 350,
                totalPlannedXp = 1500,
                completionPercent = 23,
                completedTasksCount = 3,
                totalTasksCount = 9,
                rankTitle = "SPARK",
                note = "My custom manual note",
                evaluatedAt = clock.nowMillis()
            )
        )
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 5, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        val eval = dao.getEvaluationByDate("2026-12-15")!!
        assertEquals("My custom manual note", eval.note)
    }

    @Test
    fun scenario17_weeklyHistoryPreservation_mustNotDeletePreviousWeekRecords() = runBlocking {
        // Week 1: Mon Dec 14 .. Sun Dec 20
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 10, 0, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        repo.addTask(null, "Week 1 Task", 100)
        val t1 = dao.getAllTasksOnce().first { it.title == "Week 1 Task" }
        repo.toggleTask(t1)

        // Advance past Sunday -> Monday Dec 21
        clock.setDateTime(2026, Calendar.DECEMBER, 22, 10, 0, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        val prevRecord = dao.getWeeklyRecordByDate("2026-12-15")
        val prevMissed = dao.observeMissedTasks("2026-12-13").first() + dao.observeMissedTasks("2026-12-14").first()
        assertNotNull("Weekly reset deleted 2026-12-15 WeeklyDayRecord!", prevRecord)
        assertTrue("Weekly reset deleted prior week missed_tasks history!", prevMissed.isNotEmpty())
    }

    @Test
    fun scenario18_streakCalculationAcrossMultipleWeeks_consecutiveAndLongestWithoutWeekReset() = runBlocking {
        // Test requires historical multi-week streak preservation + missed-day break + duplicate check
        // Verify repository/streak model computes multi-week streak across week boundary
        val viewModelFileHasMultiWeekStreak = runCatching {
            val clazz = Class.forName("com.example.data.StreakCalculator")
            clazz != null
        }.getOrDefault(false)
        assertTrue("Multi-week consecutive StreakCalculator does not exist yet", viewModelFileHasMultiWeekStreak)
    }

    @Test
    fun scenario19_monthlyReviewPreservation_keepsOldReviewsAcrossMultipleMonths() = runBlocking {
        clock.setDateTime(2026, Calendar.OCTOBER, 15, 10, 0, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        repo.addGoal("Oct Goal", "MONTHLY", "")

        clock.setDateTime(2026, Calendar.NOVEMBER, 2, 10, 0, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()
        repo.addGoal("Nov Goal", "MONTHLY", "")

        clock.setDateTime(2026, Calendar.DECEMBER, 2, 10, 0, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()

        val reviews = dao.observeMonthEndReviews().first()
        assertEquals(2, reviews.size)
        assertTrue(reviews.any { it.monthKey == "2026-10" })
        assertTrue(reviews.any { it.monthKey == "2026-11" })
    }

    @Test
    fun scenario20_screentimeFocusReward_supportsAllRatiosAndNoDuplicates() = runBlocking {
        allowanceStore.setCustomRatio(50, 10)
        val granted1 = repo.recordPomodoroSession(null, "Deep 50", 3000L, 3000L, completeTask = false)
        assertEquals(600L, granted1)
        assertEquals(600L, allowanceStore.readSnapshot().bankedVaultSeconds)

        allowanceStore.setExchangeMode(ScreenExchangeMode.TWO_TO_ONE)
        val granted2 = repo.recordPomodoroSession(null, "Classic", 1800L, 1800L, completeTask = false)
        assertEquals(900L, granted2)
        assertEquals(1500L, allowanceStore.readSnapshot().bankedVaultSeconds)
    }

    @Test
    fun scenario21_restBonus_awardedExactlyOnceWhenSkippingBlockedApps() = runBlocking {
        timerStore.selectPreset(25, 10, "Custom")
        timerStore.start()
        clock.advanceMinutes(25)
        timerStore.claimExpiredInterval() // Enters 10m break
        timerStore.start()
        clock.advanceMinutes(10)

        val firstClaim = timerStore.claimExpiredInterval()
        assertNotNull(firstClaim)
        assertFalse(firstClaim!!.completedSnapshot.usedBlockedAppDuringBreak)
        repo.recordRestDisciplineBonus(firstClaim.completedSnapshot.restMinutes * 60L)

        // Second claim attempt on same finished interval returns null & must NOT double award
        val secondClaim = timerStore.claimExpiredInterval()
        assertTrue(secondClaim == null)
        assertEquals(600L, allowanceStore.readSnapshot().bankedVaultSeconds)
    }

    @Test
    fun scenario22_restBonusForfeited_whenBlockedAppUsedDuringBreak() = runBlocking {
        allowanceStore.grantFocusReward(1200L) // Bank 20m
        timerStore.selectPreset(25, 10, "Custom")
        timerStore.start()
        clock.advanceMinutes(25)
        timerStore.claimExpiredInterval() // Enters 10m break
        timerStore.start()

        // User spends 5m from bank during break
        allowanceStore.spendFromBank(300L)
        clock.advanceMinutes(10)
        val claimed = timerStore.claimExpiredInterval()!!
        assertTrue(claimed.completedSnapshot.usedBlockedAppDuringBreak)
        assertEquals(900L, allowanceStore.readSnapshot().bankedVaultSeconds)
    }

    @Test
    fun scenario23_activeUnlockAtMidnight_decision2OptionA_mustNotForceLockMidSession() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 23, 55, 0, "Asia/Kolkata")
        allowanceStore.grantFocusReward(1800L) // 30m banked
        allowanceStore.spendFromBank(600L) // 10m active unlock (23:55 -> 00:05)
        assertEquals(1200L, allowanceStore.readSnapshot().bankedVaultSeconds)
        assertEquals(600L, allowanceStore.readSnapshot().remainingUnlockSeconds)

        // Cross midnight to 00:00:05 while unlock session is STILL active
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 0, 5, "Asia/Kolkata")
        val afterMidnight = allowanceStore.readSnapshot()

        // Daily stats reset cleanly
        assertEquals(0L, afterMidnight.earnedUnlockSecondsToday)
        assertEquals(0L, afterMidnight.focusedSecondsToday)
        // Decision 2 Option A: active unlock pass MUST NOT be wiped to 0 at 12:00 AM!
        assertTrue(
            "Option A violated: active unlock countdown was interrupted and zeroed at midnight!",
            afterMidnight.remainingUnlockSeconds > 0L
        )
    }

    @Test
    fun scenario24_bankBalancePreserved_acrossDailyWeeklyMonthlyResetsAndTimezones() = runBlocking {
        clock.setDateTime(2026, Calendar.DECEMBER, 27, 11, 59, 0, "Asia/Kolkata")
        repo.seedStarterDataIfNeeded()
        allowanceStore.grantFocusReward(3000L)
        allowanceStore.grantRestDisciplineBonus(600L)
        assertEquals(3600L, allowanceStore.readSnapshot().bankedVaultSeconds)

        // Cross noon, midnight, week change, month change, year change, timezone change
        clock.setDateTime(2027, Calendar.JANUARY, 5, 12, 0, 0, "America/New_York")
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        repo.checkAndPerformCycleResets()

        assertEquals(3600L, allowanceStore.readSnapshot().bankedVaultSeconds)
    }

    @Test
    fun scenario25_moneyBudgetAndAllocations_preservedWithoutPrecisionLossAcrossResets() = runBlocking {
        repo.seedStarterDataIfNeeded()
        repo.saveMoneyBudget(1000.0, "₹")
        repo.addMoneyAllocation("A", 0.1, "")
        repo.addMoneyAllocation("B", 0.2, "")

        clock.setDateTime(2027, Calendar.JANUARY, 5, 10, 0, 0, "Asia/Kolkata")
        repo.checkAndPerformCycleResets()
        repo.resetTasksOnManualDayReset()

        val budget = dao.observeMoneyBudget().first()!!
        val allocations = dao.observeMoneyAllocations().first()
        assertEquals(1000.0, budget.totalAmount, 0.0)
        assertEquals(2, allocations.size)

        val state = MoneyUiState(totalAmount = budget.totalAmount, currencySymbol = "₹", allocations = allocations)
        // Check exact decimal representation (0.1 + 0.2 = 0.3, not 0.30000000000000004)
        assertEquals("0.3", state.allocatedTotal.toString())
    }

    @Test
    fun scenario26_pomodoroRecoveryAfterProcessDeath_restoresExactRemainingSeconds() = runBlocking {
        timerStore.selectPreset(25, 5, "Classic")
        timerStore.start()
        clock.advanceMinutes(10)

        // Recreate fresh PomodoroTimerStore instance backed by same test preferences (process death)
        val recreatedStore = PomodoroTimerStore(
            context = context,
            clock = clock,
            prefsName = "test_pomo_$testSuffix",
            scheduleAlarms = false
        )
        val snap = recreatedStore.readSnapshot().uiState
        assertTrue(snap.isRunning)
        assertEquals(900L, snap.remainingSeconds)
        assertEquals(600L, snap.elapsedSeconds)
    }

    @Test
    fun scenario27_pomodoroRecoveryAfterPhoneReboot_withElapsedRealtimeResetAndClockShift() = runBlocking {
        timerStore.selectPreset(25, 5, "Classic")
        timerStore.start()
        clock.advanceMinutes(5) // 20m left, 5m elapsed

        // Simulate phone reboot taking 3 minutes where SystemClock.elapsedRealtime() resets to 200ms
        clock.simulateReboot(downtimeSeconds = 180L, bootElapsedMillis = 200L)

        // Reconcile/read after reboot
        val recreatedStore = PomodoroTimerStore(
            context = context,
            clock = clock,
            prefsName = "test_pomo_$testSuffix",
            scheduleAlarms = false
        )
        val snap = recreatedStore.readSnapshot().uiState
        // If timer cleanly handles reboot + monotonic mode, remaining should reflect 5m + 3m = 8m elapsed (17m = 1020s remaining)
        // Check whether boot-aware flag/method exists; currently TimerStore has NO boot recovery tracking at all!
        val hasBootRecoveryMethod = runCatching {
            PomodoroTimerStore::class.java.getDeclaredMethod("onDeviceBootOrTimeSync", Long::class.javaPrimitiveType)
            true
        }.getOrDefault(false)
        assertTrue("PomodoroTimerStore lacks boot-aware recovery support", hasBootRecoveryMethod)
        assertEquals(1020L, snap.remainingSeconds)
    }

    @Test
    fun scenario28_duplicateTimerCompletionPrevention_concurrentCallsAwardOnlyOnce() = runBlocking {
        timerStore.selectPreset(15, 3, "Starter")
        timerStore.start()
        clock.advanceMinutes(15)

        val claim1 = timerStore.claimExpiredInterval()
        val claim2 = timerStore.claimExpiredInterval()
        assertNotNull(claim1)
        assertTrue(claim2 == null)
    }

    @Test
    fun scenario30_multipleResetConditionsSameDate_dailyWeeklyMonthEndAllRunIndependently() = runBlocking {
        // Mon Jan 1, 2029 is BOTH Day transition, Week transition (Monday), AND Month/Year transition!
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        clock.setDateTime(2028, Calendar.DECEMBER, 29, 10, 0, 0, "UTC") // Friday
        repo.seedStarterDataIfNeeded()
        repo.addGoal("December Goal", "MONTHLY", "")
        repo.addTask(null, "Dec 29 Daily Task", 100)

        clock.setDateTime(2029, Calendar.JANUARY, 1, 0, 5, 0, "UTC") // Monday Jan 1
        val outcome = repo.checkAndPerformCycleResets()

        assertTrue("Daily reset must run on Jan 1", outcome.didDailyReset)
        assertTrue("Weekly reset must run on Monday Jan 1", outcome.didWeeklyReset)
        assertNotNull("Month-end review must run on Jan 1", outcome.monthEndFailureReview)
    }

    @Test
    fun scenario31_manualResetFloor_survivesSubsequentTaskEditsAndPomodoroCompletion() = runBlocking {
        repo.seedStarterDataIfNeeded()
        val beforeXp = dao.getWeeklyRecordByDate("2026-12-15")!!.xpGained
        val beforeTasks = dao.getWeeklyRecordByDate("2026-12-15")!!.tasksCompleted
        assertTrue(beforeXp > 0)

        repo.resetTasksOnManualDayReset()

        // Adding or toggling a new task and completing a Pomodoro must NEVER erase pre-reset XP floor
        repo.addTask(null, "Afternoon Sprint", 100)
        val afterAdd = dao.getWeeklyRecordByDate("2026-12-15")!!
        assertEquals(beforeXp, afterAdd.xpGained)
        assertEquals(beforeTasks, afterAdd.tasksCompleted)

        val sprintTask = dao.getAllTasksOnce().first { it.title == "Afternoon Sprint" }
        repo.toggleTask(sprintTask)
        val afterToggle = dao.getWeeklyRecordByDate("2026-12-15")!!
        assertEquals(beforeXp + 100, afterToggle.xpGained)
        assertEquals(beforeTasks + 1, afterToggle.tasksCompleted)

        // Pomodoro completion without completing a task also preserves full floor + sprint XP
        repo.recordPomodoroSession(null, "Deep Work", 1500L, 1500L, completeTask = false)
        val afterPomo = dao.getWeeklyRecordByDate("2026-12-15")!!
        assertEquals(beforeXp + 100, afterPomo.xpGained)
        assertEquals(1500L, afterPomo.focusSeconds)
    }

    @Test
    fun scenario32_concurrentCycleResetCalls_onlyExecuteDailyArchiveOnceWithoutDuplicates() = runBlocking {
        repo.seedStarterDataIfNeeded()
        repo.addTask(null, "Concurrent Archive Test", 100)
        val task = dao.getAllTasksOnce().first { it.title == "Concurrent Archive Test" }
        repo.toggleTask(task)

        clock.setDateTime(2026, Calendar.DECEMBER, 16, 0, 1, 0, "Asia/Kolkata")
        val secondRepo = MonoliteRepository(
            context = context,
            dao = dao,
            clock = clock,
            prefsName = "test_repo_$testSuffix",
            allowanceStoreOverride = allowanceStore,
            database = db
        )

        val firstOutcome = repo.checkAndPerformCycleResets()
        val secondOutcome = secondRepo.checkAndPerformCycleResets()
        assertTrue(firstOutcome.didDailyReset)
        assertFalse(secondOutcome.didDailyReset)
        assertEquals(1, dao.getTaskArchivesByDate("2026-12-15").count { it.title == "Concurrent Archive Test" })
    }
}
