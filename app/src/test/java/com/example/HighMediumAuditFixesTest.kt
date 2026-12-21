package com.example

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CycleResetHelper
import com.example.data.DailyEvaluationEntity
import com.example.data.GoalEntity
import com.example.data.HabitScheduleType
import com.example.data.HabitTimerStore
import com.example.data.HabitType
import com.example.data.MilestoneRecordEntity
import com.example.data.MoneyAllocationEntity
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.TaskEntity
import com.example.ui.GoalsUiState
import com.example.ui.MoneyUiState
import com.example.ui.MonoliteMainBottomBar
import com.example.ui.MonoliteRoutes
import com.example.ui.MonoliteUiState
import com.example.ui.components.TaskChecklistCard
import com.example.ui.screens.BottleScreen
import com.example.ui.screens.MoneyScreen
import com.example.ui.screens.NormalTasksScreen
import com.example.ui.theme.MonoliteTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HighMediumAuditFixesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var clock: TestMonoliteClock
    private lateinit var prefsName: String
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var repo: MonoliteRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val id = UUID.randomUUID().toString()
        prefsName = "test_prefs_$id"
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 18, 12, 0, 0)
        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        allowanceStore = ScreenAllowanceStore(context, clock = clock, prefsName = "test_allow_$id")
        repo = MonoliteRepository(
            context = context,
            dao = db.monoliteDao(),
            clock = clock,
            prefsName = prefsName,
            allowanceStoreOverride = allowanceStore,
            database = db
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- H1: Reset markers & manual reset floor stored in Room transaction ---

    @Test
    fun h1_cycleResetAndManualFloor_persistAtomicallyInRoomAppState() = runBlocking {
        repo.addTask(routineId = null, title = "Deep Work", xp = 200)
        val task = db.monoliteDao().getAllTasksOnce().single()
        repo.toggleTask(task)

        repo.resetTasksOnManualDayReset()

        val dao = db.monoliteDao()
        assertEquals(CycleResetHelper.currentDayKey(clock.nowMillis()), dao.getAppStateValue("manual_reset_floor_date"))
        assertEquals("200", dao.getAppStateValue("manual_reset_floor_xp"))
        assertEquals("1", dao.getAppStateValue("manual_reset_floor_tasks"))
        assertTrue(dao.getAllTasksOnce().isEmpty())
    }

    // --- H2: Durable habit rollover queue + sessionId idempotency ---

    @Test
    fun h2_habitTimerRolloverQueue_retainsUntilAckedAndDeduplicatesSessionId() = runBlocking {
        val store = HabitTimerStore(context, clock = clock, prefsName = "habit_timer_${UUID.randomUUID()}")
        val habitId = repo.createHabit(
            title = "Coding",
            description = "",
            habitType = HabitType.TIME,
            expectedValue = 3600.0,
            unitLabel = "min",
            maxXp = 100,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-01",
            endDateKey = null
        )

        store.start(habitId)
        clock.advanceMinutes(15)
        val queued = store.stopAndQueueSessions()
        assertEquals(1, queued.size)
        assertTrue(queued[0].sessionId.isNotBlank())

        // Unacked peek must preserve the pending session across reads (simulated DB failure / crash)
        val peek1 = store.peekPendingRolloverSessions()
        val peek2 = store.peekPendingRolloverSessions()
        assertEquals(1, peek1.size)
        assertEquals(peek1[0].sessionId, peek2[0].sessionId)

        // Persisting the same sessionId twice must only insert one DB session row
        assertTrue(
            repo.recordHabitTimeSession(
                habitId = queued[0].habitId,
                durationSeconds = queued[0].durationSeconds,
                source = "TIMER",
                dateKey = queued[0].dateKey,
                startedAt = queued[0].startedAt,
                endedAt = queued[0].endedAt,
                sessionId = queued[0].sessionId
            )
        )
        assertTrue(
            repo.recordHabitTimeSession(
                habitId = queued[0].habitId,
                durationSeconds = queued[0].durationSeconds,
                source = "TIMER",
                dateKey = queued[0].dateKey,
                startedAt = queued[0].startedAt,
                endedAt = queued[0].endedAt,
                sessionId = queued[0].sessionId
            )
        )
        val sessions = db.monoliteDao().observeHabitTimeSessions(habitId).first()
        assertEquals(1, sessions.size)
        assertEquals(900L, sessions[0].durationSeconds)

        // Ack removes strictly the acked session
        store.ackPendingRolloverSessions(setOf(queued[0].sessionId))
        assertTrue(store.peekPendingRolloverSessions().isEmpty())
    }

    // --- H3: Pomodoro expiry guards in pause() and start() ---

    @Test
    fun h3_pomodoroTimerStore_pauseAndStartAtZero_doNotEraseExpiryOrRestartOneSecond() {
        val store = PomodoroTimerStore(context, clock = clock, prefsName = "pomo_${UUID.randomUUID()}")
        store.selectPreset(focusMinutes = 1, restMinutes = 1, presetName = "Sprint")
        store.start()
        clock.advanceSeconds(65)

        val before = store.readSnapshot()
        assertTrue(before.hasExpiredJustNow)
        assertEquals(0L, before.uiState.remainingSeconds)

        // pause() at 00:00 must keep expired state intact
        store.pause()
        val afterPause = store.readSnapshot()
        assertTrue(afterPause.hasExpiredJustNow)
        assertEquals(0L, afterPause.uiState.remainingSeconds)

        // start() at 00:00 must NOT restart a 1-second timer
        val afterStart = store.start()
        assertFalse(afterStart.isRunning)
        assertEquals(0L, afterStart.remainingSeconds)
        assertTrue(store.readSnapshot().hasExpiredJustNow)
    }

    // --- H4: Idempotent Pomodoro / rest rewards & finalize-after-persist ---

    @Test
    fun h4_pomodoroRewards_areIdempotentPerCompletionToken_andSnapshotPersistsUntilFinalize() = runBlocking {
        val store = PomodoroTimerStore(context, clock = clock, prefsName = "pomo_h4_${UUID.randomUUID()}")
        store.selectPreset(focusMinutes = 10, restMinutes = 5, presetName = "Ten")
        store.start()
        val token = store.ensureSessionToken()
        clock.advanceMinutes(10)

        val expired = store.readSnapshot()
        assertTrue(expired.hasExpiredJustNow)
        assertEquals(token, expired.completionToken)

        // Calling recordPomodoroSession twice with the same token only records/rewards once
        val firstGrant = repo.recordPomodoroSession(
            taskId = null,
            sessionTitle = "Focus Block",
            targetSeconds = 600L,
            actualFocusedSeconds = 600L,
            completeTask = false,
            completionToken = token
        )
        val secondGrant = repo.recordPomodoroSession(
            taskId = null,
            sessionTitle = "Focus Block",
            targetSeconds = 600L,
            actualFocusedSeconds = 600L,
            completeTask = false,
            completionToken = token
        )
        assertTrue(firstGrant > 0L)
        assertEquals(0L, secondGrant)
        assertEquals(firstGrant, allowanceStore.readSnapshot().bankedVaultSeconds)
        assertEquals(1, db.monoliteDao().observePomodoroSessions().first().size)

        // Same for rest discipline bonus
        val restFirst = repo.recordRestDisciplineBonus(300L, completionToken = "rest_$token")
        val restSecond = repo.recordRestDisciplineBonus(300L, completionToken = "rest_$token")
        assertEquals(300L, restFirst)
        assertEquals(0L, restSecond)

        // Snapshot remains expired until explicit finalizeExpiredInterval()
        assertTrue(store.readSnapshot().hasExpiredJustNow)
        val next = store.finalizeExpiredInterval(expectedToken = token, wasBreak = false)
        assertTrue(next.isBreakPhase)
        assertFalse(store.readSnapshot().hasExpiredJustNow)
    }

    // --- M2: Multi-day habit midnight rollover splitting ---

    @Test
    fun m2_habitTimerStore_splitsMultiDayDurationAccuratelyAcrossMidnights() {
        val store = HabitTimerStore(context, clock = clock, prefsName = "habit_m2_${UUID.randomUUID()}")
        // End at 2026-12-20 02:00:00 (2h on Dec 20 = 7200s), total 30h = 108000s starting Dec 18 20:00:00
        val endCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 20, 2, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val slices = store.splitDurationAcrossMidnight(
            habitId = 42L,
            initialDateKey = "2026-12-18",
            totalSeconds = 108_000L,
            endedAtMillis = endCal.timeInMillis
        )
        assertEquals(3, slices.size)
        assertEquals("2026-12-18", slices[0].dateKey)
        assertEquals("2026-12-19", slices[1].dateKey)
        assertEquals("2026-12-20", slices[2].dateKey)
        assertEquals(108_000L, slices.sumOf { it.durationSeconds })
        assertEquals(4 * 3600L, slices[0].durationSeconds)
        assertEquals(24 * 3600L, slices[1].durationSeconds)
        assertEquals(2 * 3600L, slices[2].durationSeconds)
    }

    // --- M7: DND gating for sound and vibration ---

    @Test
    fun m7_pomodoroAlertNotifier_respectsRingerAndDndFilters() {
        assertTrue(
            PomodoroAlertNotifier.shouldPlaySound(
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL
            )
        )
        assertFalse(
            PomodoroAlertNotifier.shouldPlaySound(
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_NONE
            )
        )
        assertFalse(
            PomodoroAlertNotifier.shouldPlaySound(
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY
            )
        )
        assertFalse(
            PomodoroAlertNotifier.shouldPlaySound(
                ringerMode = AudioManager.RINGER_MODE_VIBRATE,
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL
            )
        )
        assertTrue(
            PomodoroAlertNotifier.shouldVibrate(
                ringerMode = AudioManager.RINGER_MODE_VIBRATE,
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL
            )
        )
        assertFalse(
            PomodoroAlertNotifier.shouldVibrate(
                ringerMode = AudioManager.RINGER_MODE_NORMAL,
                interruptionFilter = NotificationManager.INTERRUPTION_FILTER_NONE
            )
        )
    }

    // --- M8: Callback invoked outside synchronized lock ---

    @Test
    fun m8_screenAllowanceStore_invokesOnPassBecameLockedOutsideMonitor() {
        allowanceStore.grantRestDisciplineBonus(120L)
        allowanceStore.spendFromBank(120L)

        val callbackRanWithoutDeadlock = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        allowanceStore.setOnPassBecameLockedListener {
            // Re-acquire lock on a DIFFERENT thread; if caller still held synchronized(this), this deadlocks.
            val t = Thread {
                allowanceStore.readSnapshot()
                callbackRanWithoutDeadlock.set(true)
                latch.countDown()
            }
            t.start()
            t.join(2_000L)
        }

        allowanceStore.lockAllImmediately()
        assertTrue("Callback did not run promptly outside lock", latch.await(2, TimeUnit.SECONDS))
        assertTrue("Cross-thread readSnapshot deadlocked inside onPassBecameLocked", callbackRanWithoutDeadlock.get())
    }

    // --- M9: Exact habit quantity XP delta returned inside transaction ---

    @Test
    fun m9_logHabitQuantityProgress_returnsExactCappedDeltaForAnyDate() = runBlocking {
        val habitId = repo.createHabit(
            title = "Read",
            description = "",
            habitType = HabitType.QUANTITY,
            expectedValue = 10.0,
            unitLabel = "pages",
            maxXp = 100,
            scheduleType = HabitScheduleType.DAILY,
            weekdaysMask = 127,
            intervalDays = 1,
            startDateKey = "2026-12-01",
            endDateKey = null
        )

        val r1 = repo.logHabitQuantityProgress(habitId, 4.0, dateKey = "2026-12-17")!!
        assertEquals(0, r1.previousEarnedXp)
        assertEquals(40, r1.newEarnedXp)
        assertEquals(40, r1.earnedXpDelta)

        val r2 = repo.logHabitQuantityProgress(habitId, 10.0, dateKey = "2026-12-17")!!
        assertEquals(40, r2.previousEarnedXp)
        assertEquals(100, r2.newEarnedXp)
        assertEquals(60, r2.earnedXpDelta)

        // Over target awards 0 additional XP
        val r3 = repo.logHabitQuantityProgress(habitId, 5.0, dateKey = "2026-12-17")!!
        assertEquals(100, r3.newEarnedXp)
        assertEquals(0, r3.earnedXpDelta)
    }

    // --- M14: Atomic evaluation + optional checkbox reset ---

    @Test
    fun m14_evaluateDayAndOptionallyReset_persistsEvalAndResetsAtomically() = runBlocking {
        repo.addTask(routineId = null, title = "Write Spec", xp = 120)
        val task = db.monoliteDao().getAllTasksOnce().single()
        repo.toggleTask(task)

        val eval = DailyEvaluationEntity(
            dateKey = CycleResetHelper.currentDayKey(clock.nowMillis()),
            earnedXp = 120,
            totalPlannedXp = 120,
            completionPercent = 100,
            completedTasksCount = 1,
            totalTasksCount = 1,
            rankTitle = "MONOLITH",
            note = "Clean day",
            evaluatedAt = clock.nowMillis()
        )
        repo.evaluateDayAndOptionallyReset(eval, resetCheckboxesAfter = true)

        assertEquals("Clean day", db.monoliteDao().getEvaluationByDate(eval.dateKey)?.note)
        assertTrue(db.monoliteDao().getAllTasksOnce().isEmpty())
    }

    // --- M13: Bottom bar 4 pinned + More popup touch targets >= 48dp ---

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun m13_mainBottomBar_allSevenTabsHaveAtLeast48dpTouchTargets() {
        val dockTags = listOf(
            "nav_tab_routines",
            "nav_tab_tasks",
            "nav_tab_habits",
            "nav_tab_focus",
            "nav_tab_more"
        )
        val moreTags = listOf(
            "nav_tab_money",
            "nav_tab_bottle",
            "nav_tab_streak"
        )
        composeRule.setContent {
            MonoliteTheme {
                MonoliteMainBottomBar(
                    currentRoute = MonoliteRoutes.ROUTINES,
                    onNavigate = {}
                )
            }
        }
        composeRule.waitForIdle()
        dockTags.forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().touchBoundsInRoot
            with(composeRule.density) {
                assertTrue(
                    "Tab $tag width ${bounds.width.toDp()} < 48.dp",
                    bounds.width.toDp() >= 47.9.dp
                )
                assertTrue(
                    "Tab $tag height ${bounds.height.toDp()} < 48.dp",
                    bounds.height.toDp() >= 47.9.dp
                )
            }
        }

        // Open dynamic More popup and assert remaining tabs also meet >= 48.dp
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitForIdle()
        moreTags.forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().touchBoundsInRoot
            with(composeRule.density) {
                assertTrue(
                    "More tab $tag width ${bounds.width.toDp()} < 48.dp",
                    bounds.width.toDp() >= 47.9.dp
                )
                assertTrue(
                    "More tab $tag height ${bounds.height.toDp()} < 48.dp",
                    bounds.height.toDp() >= 47.9.dp
                )
            }
        }
    }

    // --- M18: Delete confirmations for Tasks, Evaluations, Allocations, Goals & Milestones ---

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun m18_taskChecklistCard_requiresConfirmationBeforeDeleting() {
        val deleted = AtomicInteger(0)
        val task = TaskEntity(id = 99L, routineId = null, title = "Study Math", xp = 50)
        composeRule.setContent {
            MonoliteTheme {
                TaskChecklistCard(
                    task = task,
                    totalGroupXp = 50,
                    onToggle = {},
                    onEdit = {},
                    onDelete = { deleted.incrementAndGet() }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_delete_button_99").performClick()
        composeRule.waitForIdle()
        assertEquals(0, deleted.get())
        composeRule.onNodeWithTag("confirm_delete_task_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, deleted.get())
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun m18_bottleScreen_evaluationDeleteRequiresConfirmation() {
        val deleted = AtomicInteger(0)
        val state = MonoliteUiState(
            isLoading = false,
            dailyEvaluations = listOf(
                DailyEvaluationEntity(
                    id = 5L,
                    dateKey = "2026-12-18",
                    earnedXp = 100,
                    totalPlannedXp = 100,
                    completionPercent = 100,
                    completedTasksCount = 1,
                    totalTasksCount = 1,
                    rankTitle = "MONOLITH",
                    note = "Solid",
                    evaluatedAt = 1L
                )
            ),
            todayDateKey = "2026-12-18"
        )
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    BottleScreen(
                        uiState = state,
                        onEvaluateDay = { _, _ -> },
                        onResetCheckboxes = {},
                        onDeleteEvaluation = { deleted.incrementAndGet() }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("evaluation_delete_button_5"))
        composeRule.onNodeWithTag("evaluation_delete_button_5").performClick()
        composeRule.waitForIdle()
        assertEquals(0, deleted.get())
        composeRule.onNodeWithTag("confirm_delete_evaluation_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, deleted.get())
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun m18_moneyScreen_allocationDeleteRequiresConfirmation() {
        val deleted = AtomicInteger(0)
        val state = MonoliteUiState(
            isLoading = false,
            money = MoneyUiState(
                totalAmount = 1000.0,
                currencySymbol = "$",
                allocations = listOf(
                    MoneyAllocationEntity(id = 7L, category = "Savings", amount = 500.0, note = "Vault")
                )
            )
        )
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MoneyScreen(
                        uiState = state,
                        onSaveBudget = { _, _ -> },
                        onAddAllocation = { _, _, _ -> },
                        onUpdateAllocation = { _, _, _, _ -> },
                        onDeleteAllocation = { deleted.incrementAndGet() }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("allocation_delete_button_7"))
        composeRule.onNodeWithTag("allocation_delete_button_7").performClick()
        composeRule.waitForIdle()
        assertEquals(0, deleted.get())
        composeRule.onNodeWithTag("confirm_delete_allocation_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, deleted.get())
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun m18_normalTasksScreen_goalAndMilestoneDeleteRequireConfirmation() {
        val deletedGoals = AtomicInteger(0)
        val deletedMilestones = AtomicInteger(0)
        val state = MonoliteUiState(
            isLoading = false,
            goals = GoalsUiState(
                weeklyGoals = listOf(
                    GoalEntity(
                        id = 11L,
                        title = "Ship Feature",
                        periodType = "WEEKLY",
                        periodKey = "2026-12-14",
                        targetNote = "Done",
                        isCompleted = false
                    )
                ),
                milestones = listOf(
                    MilestoneRecordEntity(
                        id = 13L,
                        goalId = 11L,
                        goalTitle = "First Release",
                        periodType = "WEEKLY",
                        periodKey = "2026-12-07",
                        achievedAt = 1L
                    )
                ),
                currentWeekKey = "2026-12-14",
                currentMonthKey = "2026-12"
            )
        )
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    NormalTasksScreen(
                        uiState = state,
                        onAddTask = { _, _ -> },
                        onUpdateTask = { _, _, _ -> },
                        onToggleTask = {},
                        onDeleteTask = {},
                        onAddGoal = { _, _, _ -> },
                        onUpdateGoal = { _, _, _ -> },
                        onToggleGoal = {},
                        onDeleteGoal = { deletedGoals.incrementAndGet() },
                        onReplayMilestone = {},
                        onDeleteMilestone = { deletedMilestones.incrementAndGet() },
                        onTriggerMonthEndCheck = {},
                        onReplayMonthEndReview = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tasks_tab_weekly").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("goal_delete_button_11").performClick()
        composeRule.waitForIdle()
        assertEquals(0, deletedGoals.get())
        composeRule.onNodeWithTag("confirm_delete_goal_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, deletedGoals.get())

        composeRule.onNodeWithTag("tasks_tab_milestones").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("milestone_delete_button_13").performClick()
        composeRule.waitForIdle()
        assertEquals(0, deletedMilestones.get())
        composeRule.onNodeWithTag("confirm_delete_milestone_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, deletedMilestones.get())
    }
}
