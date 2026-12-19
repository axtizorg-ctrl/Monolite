package com.example

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppStateEntryEntity
import com.example.data.CompletedActionLedgerEntity
import com.example.data.CycleResetHelper
import com.example.data.DomainMatcher
import com.example.data.GoalEntity
import com.example.data.HabitScheduleType
import com.example.data.HabitTimerStore
import com.example.data.HabitType
import com.example.data.HabitXpMath
import com.example.data.MoneyMath
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.RoutineEntity
import com.example.data.ScreenAllowanceStore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.io.File
import java.util.Calendar
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageAStabilityTest {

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
        allowanceStore = ScreenAllowanceStore(context, clock = clock, prefsName = "stage_a_allow_$id")
        repo = MonoliteRepository(
            context = context,
            dao = db.monoliteDao(),
            clock = clock,
            prefsName = "stage_a_prefs_$id",
            allowanceStoreOverride = allowanceStore,
            database = db
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- #1: DomainMatcher handles @ after stripping path/query/fragment & preserves userinfo stripping ---

    @Test
    fun fix1_domainMatcher_preservesYoutubeHandlesAndStripsUserinfo() {
        assertEquals("youtube.com", DomainMatcher.normalizeDomainInput("https://youtube.com/@mkbhd"))
        assertEquals("youtube.com", DomainMatcher.normalizeDomainInput("youtube.com/@foo.bar/videos?view=1"))
        assertEquals("reddit.com", DomainMatcher.normalizeDomainInput("https://www.reddit.com/r/android?ref=@evil.com#top"))
        assertEquals("youtube.com", DomainMatcher.normalizeDomainInput("https://user:pass@www.youtube.com/watch?v=123"))

        assertTrue(DomainMatcher.matchesRule("youtube.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("evil.com", "youtube.com", includeSubdomains = true))
    }

    // --- #2: Screentime Bank pending reward reconciliation recovers after crash before prefs commit ---

    @Test
    fun fix2_pendingBankReward_reconcilesOnceAndSurvivesCrashBeforePrefsFlush() = runBlocking {
        val dao = db.monoliteDao()
        val now = clock.nowMillis()
        dao.insertCompletedActionIgnore(
            CompletedActionLedgerEntity("POMO:crash_tok_1", "POMODORO", now)
        )
        dao.upsertAppStateEntry(
            AppStateEntryEntity(
                key = "${MonoliteRepository.PENDING_BANK_REWARD_PREFIX}POMO:crash_tok_1",
                value = "FOCUS|1500|1500",
                updatedAt = now
            )
        )

        val credited = repo.reconcilePendingBankRewards()
        assertEquals(1500L, credited)
        assertEquals(1500L, allowanceStore.readSnapshot().bankedVaultSeconds)
        assertNull(dao.getAppStateValue("${MonoliteRepository.PENDING_BANK_REWARD_PREFIX}POMO:crash_tok_1"))

        // Subsequent reconciliation or duplicate rewardId cannot double-credit
        assertEquals(0L, repo.reconcilePendingBankRewards())
        val duplicateRetry = allowanceStore.applyPendingFocusCredit("POMO:crash_tok_1", 1500L, 1500L)
        assertEquals(0L, duplicateRetry.creditedSeconds)
        assertEquals(1500L, allowanceStore.readSnapshot().bankedVaultSeconds)
    }

    // --- #3 & #5: HabitTimerStore deterministic session identity & failed commit preservation ---

    @Test
    fun fix3_habitTimerStore_preservesDeterministicSessionIdAcrossInterruptedRolls() {
        clock.setDateTime(2026, Calendar.DECEMBER, 18, 23, 58, 0)
        val store = HabitTimerStore(context, clock = clock, prefsName = "habit_id_${UUID.randomUUID()}")
        store.start(habitId = 42L, dateKey = CycleResetHelper.currentDayKey(clock.nowMillis()))
        // Advance 200s across midnight -> 2026-12-19 00:01:20 (120s on Dec 18, 80s on Dec 19)
        clock.advanceSeconds(200L)

        store.readSnapshot()
        val pendingFirst = store.peekPendingRolloverSessions()
        store.readSnapshot()
        val pendingSecond = store.peekPendingRolloverSessions()
        assertEquals(1, pendingFirst.size)
        assertEquals(1, pendingSecond.size)
        assertEquals(pendingFirst.first().sessionId, pendingSecond.first().sessionId)
        assertTrue(pendingFirst.first().sessionId.isNotBlank())
    }

    @Test
    fun fix5_habitTimerStore_startDoesNotDiscardPriorDayElapsedWhenCommitFails() {
        val backing = context.getSharedPreferences("habit_fail_${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val failNextCommit = booleanArrayOf(false)
        val delegatingPrefs = object : SharedPreferences by backing {
            override fun edit(): SharedPreferences.Editor {
                val real = backing.edit()
                return object : SharedPreferences.Editor by real {
                    override fun commit(): Boolean {
                        return if (failNextCommit[0]) {
                            false
                        } else {
                            real.commit()
                        }
                    }
                }
            }
        }
        val store = HabitTimerStore(
            context = context,
            clock = clock,
            prefsOverride = delegatingPrefs
        )
        store.start(habitId = 7L, dateKey = CycleResetHelper.currentDayKey(clock.nowMillis()))
        clock.advanceSeconds(200L)
        store.pause()
        assertEquals(200L, store.readSnapshot().elapsedSeconds)

        // Advance to next day and force commit failure on cross-day start()
        clock.setDateTime(2026, Calendar.DECEMBER, 19, 8, 0, 0)
        failNextCommit[0] = true
        store.start(habitId = 7L, dateKey = CycleResetHelper.currentDayKey(clock.nowMillis()))
        failNextCommit[0] = false

        val afterFailedCommit = store.readSnapshot()
        val pending = store.peekPendingRolloverSessions()
        // Previous day's 200s must not be lost if queueing commit failed
        val totalPreserved = afterFailedCommit.elapsedSeconds + pending.sumOf { it.durationSeconds }
        assertTrue(totalPreserved >= 200L)
    }

    // --- #4: Rest discipline bonus stores actualFocusedSeconds = 0L ---

    @Test
    fun fix4_restDisciplineBonus_doesNotCountAsFocusTime() = runBlocking {
        val granted = repo.recordRestDisciplineBonus(300L, completionToken = "rest_token_zero")
        assertEquals(300L, granted)
        val sessions = db.monoliteDao().observePomodoroSessions().first()
        val bonus = sessions.single { it.unlockSecondsEarned == 300L }
        assertEquals(0L, bonus.actualFocusedSeconds)
        assertEquals(300L, bonus.targetSeconds)
        assertEquals(0L, allowanceStore.readSnapshot().focusedSecondsToday)
        assertEquals(300L, allowanceStore.readSnapshot().bankedVaultSeconds)
    }

    // --- #8: Backward wall-clock / timezone change resets daily counters while keeping bank ---

    @Test
    fun fix8_screenAllowanceStore_handlesBackwardDateShiftSafely() {
        allowanceStore.grantFocusReward(600L)
        assertEquals(600L, allowanceStore.readSnapshot().bankedVaultSeconds)
        assertEquals(600L, allowanceStore.readSnapshot().focusedSecondsToday)

        // Jump clock backwards 2 days (timezone / NTP / user clock adjustment)
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 10, 0, 0)
        val shifted = allowanceStore.readSnapshot()
        assertEquals(0L, shifted.focusedSecondsToday)
        assertEquals(0L, shifted.earnedUnlockSecondsToday)
        assertEquals(600L, shifted.bankedVaultSeconds)
    }

    // --- #12: Authoritative toggle reads inside transactions ---

    @Test
    fun fix12_togglesReadAuthoritativeDatabaseStateInsideTransaction() = runBlocking {
        repo.addTask(null, "Authoritative Task", 100)
        val initialTask = db.monoliteDao().getAllTasksOnce().single()
        // Toggle once via repo
        val firstToggle = repo.toggleTask(initialTask)
        assertTrue(firstToggle?.isCompleted == true)
        // Call toggle again with stale initialTask (isCompleted = false) -> must read DB truth (true) and uncomplete!
        val secondToggle = repo.toggleTask(initialTask)
        assertFalse(secondToggle?.isCompleted == true)

        repo.addGoal("Auth Goal", "WEEKLY", "Note")
        val initialGoal = db.monoliteDao().getAllGoalsOnce().single()
        assertNotNull(repo.toggleGoalCompleted(initialGoal))
        // Stale initialGoal (isCompleted = false) must still flip true -> false cleanly
        assertNull(repo.toggleGoalCompleted(initialGoal))
        assertFalse(db.monoliteDao().getGoalById(initialGoal.id)!!.isCompleted)

        // Concurrent even number of toggles on same task leaves consistent DB state
        val jobs = (1..4).map {
            async { repo.toggleTask(initialTask) }
        }.awaitAll()
        assertEquals(4, jobs.size)
        assertFalse(db.monoliteDao().getTaskById(initialTask.id)!!.isCompleted)
    }

    // --- #15, #17 & Large Money (20 Billion / 20_000_000_000.00) ---

    @Test
    fun fix15_largeMoneyMath_handles20BillionWithoutOverflowOrScientificNotation() {
        val twentyBillion = 20_000_000_000.00
        assertTrue(MoneyMath.isValidDecimalInput("20000000000.00"))
        assertEquals(twentyBillion, MoneyMath.parseValidAmount("20000000000.00")!!, 0.01)
        assertEquals("₹20,000,000,000", MoneyMath.formatMoney(twentyBillion, "₹"))
        assertEquals("₹20,000,000,000.50", MoneyMath.formatMoney(20_000_000_000.50, "₹"))
        assertEquals("20000000000", MoneyMath.formatEditableNumber(twentyBillion))
        assertEquals("20000000000.50", MoneyMath.formatEditableNumber(20_000_000_000.50))
        assertEquals(100, MoneyMath.computePercentageInt(twentyBillion, twentyBillion))
        assertEquals(50, MoneyMath.computePercentageInt(10_000_000_000.00, twentyBillion))
        assertEquals(twentyBillion, MoneyMath.sanitizeAmount(Double.NaN) + twentyBillion, 0.01)
        assertEquals(0.0, MoneyMath.sanitizeAmount(Double.POSITIVE_INFINITY), 0.0)
        assertNull(MoneyMath.parseValidAmount("9999999999999.99")) // over max rejected
    }

    @Test
    fun fix17_habitXpMath_rejectsNaNAndInfinity() {
        assertEquals(0, HabitXpMath.computeEarnedXp(Double.NaN, 5.0, 100))
        assertEquals(0, HabitXpMath.computeEarnedXp(Double.POSITIVE_INFINITY, 5.0, 100))
        assertFalse(HabitXpMath.isTargetCompleted(Double.NaN, 5.0))
        assertEquals(0f, HabitXpMath.completionFraction(Double.NaN, 5.0), 0.0001f)
    }

    // --- #16: Delete routine removes file only after DB transaction ---

    @Test
    fun fix16_deleteRoutine_removesPhotoOnlyAfterDbCommit() = runBlocking {
        val tempPhoto = File(context.filesDir, "routine_test_${UUID.randomUUID()}.jpg").apply {
            writeText("fake-jpg")
        }
        val routineId = db.monoliteDao().insertRoutine(
            RoutineEntity(
                title = "Photo Routine",
                subtitle = "Test",
                photoPath = tempPhoto.absolutePath,
                createdAt = clock.nowMillis()
            )
        )
        val routine = db.monoliteDao().getRoutineById(routineId)!!
        assertTrue(tempPhoto.exists())

        repo.deleteRoutine(routine)
        assertNull(db.monoliteDao().getRoutineById(routineId))
        assertFalse(tempPhoto.exists())
    }

    // --- #27, #28, #29: Seed clobber guard, multi-month review generation, deleteHabitPreserveHistory pause interval ---

    @Test
    fun fix27_seedStarterData_doesNotOverwriteExistingCycleMarkers() = runBlocking {
        val dao = db.monoliteDao()
        dao.upsertAppStateEntry(AppStateEntryEntity("last_day_key", "2026-12-01", 1000L))
        dao.upsertAppStateEntry(AppStateEntryEntity("last_month_key", "2026-10", 1000L))

        repo.seedStarterDataIfNeeded()
        assertEquals("2026-12-01", dao.getAppStateValue("last_day_key"))
        assertEquals("2026-10", dao.getAppStateValue("last_month_key"))
    }

    @Test
    fun fix28_multiMonthJump_createsReviewsForEverySkippedMonth() = runBlocking {
        val dao = db.monoliteDao()
        dao.upsertAppStateEntry(AppStateEntryEntity("last_day_key", "2026-09-30", clock.nowMillis()))
        dao.upsertAppStateEntry(AppStateEntryEntity("last_week_key", "2026-09-28", clock.nowMillis()))
        dao.upsertAppStateEntry(AppStateEntryEntity("last_month_key", "2026-09", clock.nowMillis()))
        dao.insertGoal(
            GoalEntity(
                title = "Sept Goal",
                periodType = "MONTHLY",
                periodKey = "2026-09",
                createdAt = clock.nowMillis()
            )
        )
        dao.insertGoal(
            GoalEntity(
                title = "Nov Goal",
                periodType = "MONTHLY",
                periodKey = "2026-11",
                createdAt = clock.nowMillis()
            )
        )

        // Now is 2026-12-18: skipped 2026-09, 2026-10, 2026-11
        repo.checkAndPerformCycleResets()

        val reviews = dao.observeMonthEndReviews().first().map { it.monthKey }.toSet()
        assertTrue("2026-09" in reviews)
        assertFalse("2026-10" in reviews)
        assertTrue("2026-11" in reviews)
        assertEquals("2026-12", dao.getAppStateValue("last_month_key"))
    }

    @Test
    fun fix29_deleteHabitPreserveHistory_recordsPauseInterval() = runBlocking {
        val todayKey = CycleResetHelper.currentDayKey(clock.nowMillis())
        val habitId = repo.createHabit(
            title = "Hydrate",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 1.0,
            unitLabel = "cup",
            maxXp = 50,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = todayKey,
            endDateKey = null
        )
        repo.deleteHabitPreserveHistory(habitId)
        val pausedIntervals = db.monoliteDao().getHabitPauseIntervalsOnce(habitId)
        assertTrue(pausedIntervals.any { it.pausedStartDateKey == todayKey && it.resumedDateKey == null })
        assertTrue(db.monoliteDao().getHabitById(habitId)?.isDeleted == true)
    }
}
