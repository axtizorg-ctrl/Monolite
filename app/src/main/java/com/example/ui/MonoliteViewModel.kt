package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.blocker.MonoliteBlockerService
import com.example.blocker.WebsiteBlockerStatus
import com.example.data.AlarmSoundMode
import com.example.data.AlarmSoundPreference
import com.example.data.BlockedAppEntity
import com.example.data.BlockedDomainEntity
import com.example.data.CycleResetHelper
import com.example.data.DailyEvaluationEntity
import com.example.data.GoalEntity
import com.example.data.HabitEntity
import com.example.data.HabitOccurrenceEntity
import com.example.data.HabitPauseIntervalEntity
import com.example.data.HabitProgressEntryEntity
import com.example.data.HabitScheduleEngine
import com.example.data.HabitScheduleType
import com.example.data.HabitStreakSummary
import com.example.data.HabitTimeSessionEntity
import com.example.data.HabitTimerSnapshot
import com.example.data.HabitTimerStore
import com.example.data.HabitType
import com.example.data.HabitXpMath
import com.example.data.MilestoneRecordEntity
import com.example.data.MissedTaskEntity
import com.example.data.MoneyAllocationEntity
import com.example.data.MoneyBudgetEntity
import com.example.data.MonoliteClock
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.SystemMonoliteClock
import com.example.data.MonthEndReviewEntity
import com.example.data.OemCompatibilityGuidance
import com.example.data.OemCompatibilityHelper
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.PomodoroPresetEntity
import com.example.data.PomodoroSessionEntity
import com.example.data.PomodoroTimerStore
import com.example.data.RoutineEntity
import com.example.data.RoutineFolderEntity
import com.example.data.RoutineScheduleHelper
import com.example.data.ScreenAllowanceSnapshot
import com.example.data.ScreenAllowanceStore
import com.example.data.ScreenExchangeMode
import com.example.data.StreakCalculator
import com.example.data.TaskEntity
import com.example.data.WeeklyDayRecordEntity
import com.example.data.WhiteNoisePlayer
import com.example.data.WhiteNoiseProfile
import com.example.data.WhiteNoiseUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Converts each task's XP into an exact percentage portion of 100%
 * (e.g. totalXp = 500, taskXp = 50 -> (50 / 500) * 100 = 10.0%)
 * and sums the completed task portions.
 */
object RingPortionCalculator {
    fun taskPortionPercent(taskXp: Int, totalXp: Int): Float =
        taskPortionPercent(taskXp, totalXp.toLong())

    fun taskPortionPercent(taskXp: Int, totalXp: Long): Float {
        if (totalXp <= 0L || taskXp <= 0) return 0f
        return ((taskXp.toDouble() / totalXp.toDouble()) * 100.0).toFloat()
    }

    fun safePositiveIntSum(values: Iterable<Int>): Int {
        var total = 0L
        for (v in values) {
            if (v > 0) {
                total = (total + v.toLong()).coerceAtMost(Int.MAX_VALUE.toLong())
            }
        }
        return total.toInt()
    }

    fun completedPercentSum(tasks: List<TaskEntity>): Float {
        var totalXp = 0L
        for (task in tasks) {
            if (task.xp > 0) {
                totalXp += task.xp.toLong()
            }
        }
        if (totalXp <= 0L) return 0f
        return tasks
            .filter { it.isCompleted }
            .sumOf { taskPortionPercent(it.xp, totalXp).toDouble() }
            .toFloat()
            .coerceIn(0f, 100f)
    }

    fun formatPercentLabel(percent: Float): String {
        val rounded = (percent * 10f).roundToInt() / 10f
        return if (abs(rounded - rounded.toInt()) < 0.05f) {
            "${rounded.toInt()}%"
        } else {
            "${rounded}%"
        }
    }
}

data class RoutineProgress(
    val routine: RoutineEntity,
    val tasks: List<TaskEntity>,
    val earnedXp: Int,
    val totalXp: Int,
    val completionFraction: Float,
    val completionPercent: Int,
    val completionPercentFormatted: String,
    val completedCount: Int,
    val folderName: String? = null,
    val scheduleSummary: String = "Every day",
    val isScheduledToday: Boolean = true
)

data class RoutineFolderGroupUi(
    val folder: RoutineFolderEntity?, // null represents Unscheduled / Ungrouped routines
    val routines: List<RoutineProgress>,
    val isScheduledToday: Boolean = true,
    val scheduleSummary: String = "Every day"
) {
    val groupKey: String
        get() = folder?.id?.let { "folder_$it" } ?: "ungrouped"
}

data class XpBottleState(
    val earnedXpToday: Int,
    val totalPlannedXpToday: Int,
    val fillFraction: Float,
    val completionPercent: Int,
    val completedTasksCount: Int,
    val totalTasksCount: Int,
    val rankTitle: String,
    val rankVerdict: String
)

data class WeeklyDayUi(
    val dayIndex: Int,
    val shortLabel: String,
    val xpGained: Int,
    val tasksCompleted: Int,
    val focusSeconds: Long = 0L,
    val isToday: Boolean
)

data class RoutineStreakUi(
    val routineId: Long,
    val title: String,
    val completedTasks: Int,
    val totalTasks: Int,
    val completionPercent: Int,
    val isCompletedToday: Boolean
)

data class StreakUiState(
    val weekKey: String = CycleResetHelper.currentWeekKey(),
    val days: List<WeeklyDayUi> = emptyList(),
    val totalWeeklyXp: Int = 0,
    val totalWeeklyTasks: Int = 0,
    val totalWeeklyFocusSeconds: Long = 0L,
    val activeDaysCount: Int = 0,
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val totalSuccessfulDays: Int = 0,
    val missedTasks: List<MissedTaskEntity> = emptyList(),
    val habitStreaks: List<HabitStreakSummary> = emptyList(),
    val routineStreaks: List<RoutineStreakUi> = emptyList()
)

data class HabitCardItemUi(
    val habit: HabitEntity,
    val todayOccurrence: HabitOccurrenceEntity?,
    val actualToday: Double,
    val expectedToday: Double,
    val earnedXpToday: Int,
    val maxXpToday: Int,
    val progressFraction: Float,
    val isCompletedToday: Boolean,
    val isScheduledToday: Boolean,
    val hasMissedRecent: Boolean,
    val missedDateKey: String?,
    val nextScheduledDateKey: String?,
    val scheduleSummary: String,
    val streak: HabitStreakSummary
)

data class HabitsUiState(
    val todayItems: List<HabitCardItemUi> = emptyList(),
    val upcomingItems: List<HabitCardItemUi> = emptyList(),
    val missedItems: List<HabitCardItemUi> = emptyList(),
    val allActiveItems: List<HabitCardItemUi> = emptyList(),
    val pausedItems: List<HabitCardItemUi> = emptyList(),
    val archivedItems: List<HabitCardItemUi> = emptyList(),
    val allItemsById: Map<Long, HabitCardItemUi> = emptyMap(),
    val allOccurrencesByHabitId: Map<Long, List<HabitOccurrenceEntity>> = emptyMap(),
    val pauseIntervalsByHabitId: Map<Long, List<HabitPauseIntervalEntity>> = emptyMap(),
    val todayCompletedCount: Int = 0,
    val todayScheduledCount: Int = 0,
    val todayHabitXpEarned: Int = 0,
    val todayHabitXpTarget: Int = 0,
    val totalHistoricalHabitXp: Int = 0,
    val activeTimerHabitId: Long? = null,
    val activeTimerIsRunning: Boolean = false,
    val activeTimerElapsedSeconds: Long = 0L
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val iconBitmap: ImageBitmap? = null,
    val isBlocked: Boolean = false
)

data class PomodoroUiState(
    val targetMinutes: Int = 25,
    val restMinutes: Int = 5,
    val presetName: String = "Classic",
    val remainingSeconds: Long = 25 * 60L,
    val elapsedSeconds: Long = 0L,
    val isRunning: Boolean = false,
    val isBreakPhase: Boolean = false,
    val usedBlockedAppDuringBreak: Boolean = false,
    val linkedTaskId: Long? = null,
    val linkedTaskTitle: String? = null,
    val linkedTaskSource: String? = null
) {
    val totalTargetSeconds: Long
        get() = (if (isBreakPhase) restMinutes else targetMinutes) * 60L

    val progressFraction: Float
        get() = if (totalTargetSeconds > 0L) {
            ((totalTargetSeconds - remainingSeconds).toFloat() / totalTargetSeconds.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

data class FocusBlockerUiState(
    val pomodoro: PomodoroUiState = PomodoroUiState(),
    val presets: List<PomodoroPresetEntity> = emptyList(),
    val allowance: ScreenAllowanceSnapshot = ScreenAllowanceSnapshot(),
    val blockedApps: List<BlockedAppEntity> = emptyList(),
    val blockedDomains: List<BlockedDomainEntity> = emptyList(),
    val websiteBlockerStatus: WebsiteBlockerStatus = WebsiteBlockerStatus(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val pomodoroSessions: List<PomodoroSessionEntity> = emptyList(),
    val isAccessibilityEnabled: Boolean = false,
    val isLoadingApps: Boolean = true,
    val whiteNoise: WhiteNoiseUiState = WhiteNoiseUiState(),
    val oemGuidance: OemCompatibilityGuidance = OemCompatibilityGuidance(),
    val alarmSound: AlarmSoundPreference = AlarmSoundPreference(),
    val isAlarmRinging: Boolean = false,
    val isAlarmPreviewPlaying: Boolean = false,
    val canUseFullScreenAlarm: Boolean = true,
    val canScheduleExactAlarms: Boolean = true
)

data class XpPulseEvent(
    val xpDelta: Int,
    val label: String,
    val timestamp: Long = SystemMonoliteClock.nowMillis()
)

data class MoneyUiState(
    val totalAmount: Double = 0.0,
    val currencySymbol: String = "$",
    val allocations: List<MoneyAllocationEntity> = emptyList()
) {
    val safeTotalDecimal: BigDecimal
        get() = com.example.data.MoneyMath.toSafeDecimal(totalAmount)
    val allocatedTotalDecimal: BigDecimal
        get() = allocations.fold(BigDecimal.ZERO) { acc, item ->
            acc.add(com.example.data.MoneyMath.toSafeDecimal(item.amount))
        }.stripTrailingZeros()
    val allocatedTotal: Double get() = allocatedTotalDecimal.toDouble()
    val remainingAmountDecimal: BigDecimal
        get() = safeTotalDecimal.subtract(allocatedTotalDecimal).stripTrailingZeros()
    val remainingAmount: Double get() = remainingAmountDecimal.toDouble()
    val isOverAllocated: Boolean
        get() = safeTotalDecimal > BigDecimal.ZERO && allocatedTotalDecimal > safeTotalDecimal
}

data class GoalsUiState(
    val weeklyGoals: List<GoalEntity> = emptyList(),
    val monthlyGoals: List<GoalEntity> = emptyList(),
    val milestones: List<MilestoneRecordEntity> = emptyList(),
    val monthEndReviews: List<MonthEndReviewEntity> = emptyList(),
    val currentWeekKey: String = CycleResetHelper.currentWeekKey(),
    val currentMonthKey: String = CycleResetHelper.currentMonthKey()
)

data class MonoliteUiState(
    val isLoading: Boolean = true,
    val routineFolders: List<RoutineFolderEntity> = emptyList(),
    val todayRoutineGroups: List<RoutineFolderGroupUi> = emptyList(),
    val allRoutineGroups: List<RoutineFolderGroupUi> = emptyList(),
    val routines: List<RoutineProgress> = emptyList(),
    val normalTasks: List<TaskEntity> = emptyList(),
    val normalTasksEarnedXp: Int = 0,
    val normalTasksTotalXp: Int = 0,
    val normalTasksFraction: Float = 0f,
    val normalTasksPercent: Int = 0,
    val normalTasksPercentFormatted: String = "0%",
    val habits: HabitsUiState = HabitsUiState(),
    val bottle: XpBottleState = XpBottleState(
        earnedXpToday = 0,
        totalPlannedXpToday = 0,
        fillFraction = 0f,
        completionPercent = 0,
        completedTasksCount = 0,
        totalTasksCount = 0,
        rankTitle = "DORMANT",
        rankVerdict = "Complete a task to pour XP into the bottle."
    ),
    val dailyEvaluations: List<DailyEvaluationEntity> = emptyList(),
    val streak: StreakUiState = StreakUiState(),
    val focusBlocker: FocusBlockerUiState = FocusBlockerUiState(),
    val money: MoneyUiState = MoneyUiState(),
    val goals: GoalsUiState = GoalsUiState(),
    val todayDateKey: String = CycleResetHelper.currentDayKey()
)

fun rankForPercent(percent: Int, hasTasks: Boolean): Pair<String, String> {
    if (!hasTasks || percent == 0) {
        return "DORMANT" to "Zero XP poured yet. Begin with one deliberate action."
    }
    return when {
        percent >= 90 -> "MONOLITH" to "Unbroken discipline. You carved the whole structure."
        percent >= 70 -> "APEX" to "High-velocity execution with commanding momentum."
        percent >= 45 -> "MOMENTUM" to "Solid output. Push past the midpoint to lock the day."
        else -> "SPARK" to "Ignition achieved. Keep stacking deliberate wins."
    }
}

class MonoliteViewModel(application: Application) : AndroidViewModel(application) {
    private val appDatabase = MonoliteDatabase.getInstance(application)
    private val repository = MonoliteRepository(
        context = application,
        dao = appDatabase.monoliteDao(),
        database = appDatabase
    )
    private val allowanceStore = ScreenAllowanceStore.getInstance(application)
    private val timerStore = PomodoroTimerStore.getInstance(application)
    private val habitTimerStore = HabitTimerStore.getInstance(application)
    private val whiteNoisePlayer = WhiteNoisePlayer.getInstance(application)
    internal var clock: MonoliteClock = SystemMonoliteClock

    private val _xpPulse = MutableStateFlow<XpPulseEvent?>(null)
    val xpPulse: StateFlow<XpPulseEvent?> = _xpPulse.asStateFlow()

    private val _activeMilestoneCelebration = MutableStateFlow<MilestoneRecordEntity?>(null)
    val activeMilestoneCelebration: StateFlow<MilestoneRecordEntity?> = _activeMilestoneCelebration.asStateFlow()

    private val _activeMonthEndFailOverlay = MutableStateFlow<MonthEndReviewEntity?>(null)
    val activeMonthEndFailOverlay: StateFlow<MonthEndReviewEntity?> = _activeMonthEndFailOverlay.asStateFlow()

    private val _pomodoroState = MutableStateFlow(timerStore.readSnapshot().uiState)
    private val _habitTimerState = MutableStateFlow(HabitTimerSnapshot())
    private val _rawInstalledApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(true)
    private val initialA11yEnabled = MonoliteBlockerService.isAccessibilityServiceEnabled(application)
    private val _isAccessibilityEnabled = MutableStateFlow(initialA11yEnabled)
    private val _canUseFullScreenAlarm = MutableStateFlow(PomodoroAlertNotifier.canUseFullScreenIntentCompat(application))
    private val _canScheduleExactAlarms = MutableStateFlow(PomodoroAlertNotifier.canScheduleExactAlarmsCompat(application))
    private val _oemGuidance = MutableStateFlow(
        OemCompatibilityHelper.buildGuidance(application, initialA11yEnabled)
    )
    private val appIconCache = object : LruCache<String, ImageBitmap>(64) {}

    private var timerJob: Job? = null
    private var habitTimerJob: Job? = null
    private var habitRolloverFlushJob: Job? = null
    private var autoResetRetryJob: Job? = null
    @Volatile
    private var isUiActive: Boolean = true
    private val habitRolloverFlushMutex = Mutex()
    private val habitRolloverScheduler = SingleFlightRolloverScheduler()
    private val autoResetRetryState = AutoResetRetryState()
    private val habitTimerMutex = Mutex()
    private val habitTimerOpToken = AtomicLong(0L)
    private val isManualCompleteInFlight = AtomicBoolean(false)
    private val _currentDayKey = MutableStateFlow(CycleResetHelper.currentDayKey(clock.nowMillis()))
    private val _currentWeekKey = MutableStateFlow(CycleResetHelper.currentWeekKey(clock.nowMillis()))
    private val _currentMonthKey = MutableStateFlow(CycleResetHelper.currentMonthKey(clock.nowMillis()))

    private val dateKeysFlow = combine(
        _currentDayKey,
        _currentWeekKey,
        _currentMonthKey
    ) { dayKey, weekKey, monthKey ->
        Triple(dayKey, weekKey, monthKey)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val weeklyPairFlow = _currentWeekKey.flatMapLatest { weekKey ->
        combine(
            repository.observeWeeklyRecords(weekKey),
            repository.observeMissedTasks(weekKey),
            ::Pair
        )
    }

    private val routineCoreFlow = combine(
        repository.routineFolders,
        repository.routines,
        repository.allTasks
    ) { folders, routines, allTasks ->
        Triple(folders, routines, allTasks)
    }

    private val baseDataFlow = combine(
        routineCoreFlow,
        repository.dailyEvaluations,
        weeklyPairFlow,
        repository.allWeeklyRecords
    ) { (folders, routines, allTasks), evaluations, (weeklyRecords, missedTasks), allHistoricalRecords ->
        BaseSnapshot(folders, routines, allTasks, evaluations, weeklyRecords, missedTasks, allHistoricalRecords)
    }

    private val moneyGoalsFlow = combine(
        repository.moneyBudget,
        repository.moneyAllocations,
        repository.allGoals,
        repository.milestoneRecords,
        repository.monthEndReviews
    ) { budget, allocations, allGoals, milestones, monthEndReviews ->
        MoneyGoalsSnapshot(budget, allocations, allGoals, milestones, monthEndReviews)
    }

    private val websiteBlockerFlow = combine(
        repository.blockedDomains,
        MonoliteBlockerService.websiteBlockerStatus,
        _isAccessibilityEnabled
    ) { domains, serviceStatus, a11yEnabled ->
        WebsiteBlockerSnapshot(
            domains = domains,
            status = serviceStatus.copy(
                isAccessibilityEnabled = a11yEnabled,
                activeRuleCount = domains.count { it.isEnabled }
            )
        )
    }

    private val habitsDataFlow = combine(
        repository.allHabits,
        repository.allHabitOccurrences,
        repository.allHabitPauseIntervals,
        _habitTimerState
    ) { habits, occurrences, pauseIntervals, timerSnap ->
        HabitsRawSnapshot(habits, occurrences, pauseIntervals, timerSnap)
    }

    private val alarmSettingsFlow = combine(
        PomodoroAlertNotifier.soundPreference,
        PomodoroAlertNotifier.isAlarmRinging,
        PomodoroAlertNotifier.isPreviewPlaying,
        _canUseFullScreenAlarm,
        _canScheduleExactAlarms
    ) { pref, ringing, previewing, fullScreenAllowed, exactAllowed ->
        AlarmStatusSnapshot(pref, ringing, previewing, fullScreenAllowed, exactAllowed)
    }

    private val focusDataFlow = combine(
        _pomodoroState,
        repository.pomodoroPresets,
        allowanceStore.state,
        repository.blockedApps,
        _rawInstalledApps,
        repository.pomodoroSessions,
        _isAccessibilityEnabled,
        _isLoadingApps,
        whiteNoisePlayer.state,
        _oemGuidance,
        websiteBlockerFlow,
        alarmSettingsFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val pom = values[0] as PomodoroUiState
        @Suppress("UNCHECKED_CAST")
        val presets = values[1] as List<PomodoroPresetEntity>
        val allowance = values[2] as ScreenAllowanceSnapshot
        @Suppress("UNCHECKED_CAST")
        val blocked = values[3] as List<BlockedAppEntity>
        @Suppress("UNCHECKED_CAST")
        val rawApps = values[4] as List<InstalledAppInfo>
        @Suppress("UNCHECKED_CAST")
        val sessions = values[5] as List<PomodoroSessionEntity>
        val a11yEnabled = values[6] as Boolean
        val loadingApps = values[7] as Boolean
        val whiteNoise = values[8] as WhiteNoiseUiState
        val guidance = values[9] as OemCompatibilityGuidance
        val webBlocker = values[10] as WebsiteBlockerSnapshot
        val alarmStatus = values[11] as AlarmStatusSnapshot

        val blockedSet = blocked.map { it.packageName }.toSet()
        val mergedApps = rawApps.map { it.copy(isBlocked = blockedSet.contains(it.packageName)) }
            .sortedWith(compareByDescending<InstalledAppInfo> { it.isBlocked }.thenBy { it.appName.lowercase() })

        FocusBlockerUiState(
            pomodoro = pom,
            presets = presets,
            allowance = allowance,
            blockedApps = blocked,
            blockedDomains = webBlocker.domains,
            websiteBlockerStatus = webBlocker.status,
            installedApps = mergedApps,
            pomodoroSessions = sessions,
            isAccessibilityEnabled = a11yEnabled,
            isLoadingApps = loadingApps,
            whiteNoise = whiteNoise,
            oemGuidance = guidance,
            alarmSound = alarmStatus.soundPref,
            isAlarmRinging = alarmStatus.isAlarmRinging,
            isAlarmPreviewPlaying = alarmStatus.isPreviewPlaying,
            canUseFullScreenAlarm = alarmStatus.canUseFullScreenAlarm,
            canScheduleExactAlarms = alarmStatus.canScheduleExactAlarms
        )
    }

    val uiState: StateFlow<MonoliteUiState> = combine(
        baseDataFlow,
        focusDataFlow,
        moneyGoalsFlow,
        habitsDataFlow,
        dateKeysFlow
    ) { base, focusState, moneyGoals, habitsRaw, (todayDateKey, currentWeek, currentMonth) ->
        val folders = base.routineFolders
        val foldersById = folders.associateBy { it.id }
        val routines = base.routines
        val allTasks = base.allTasks
        val evaluations = base.dailyEvaluations
        val weeklyRecords = base.weeklyRecords
        val missedTasks = base.missedTasks
        val tasksByRoutine = allTasks.groupBy { it.routineId }
        val todayIndex = CycleResetHelper.dayOfWeekIndexForDateKey(todayDateKey)

        val routineProgressList = routines.map { routine ->
            val rTasks = tasksByRoutine[routine.id].orEmpty()
            val totalXp = RingPortionCalculator.safePositiveIntSum(rTasks.map { it.xp })
            val earnedXp = RingPortionCalculator.safePositiveIntSum(rTasks.filter { it.isCompleted }.map { it.xp })
            val percentSum = RingPortionCalculator.completedPercentSum(rTasks)
            val fraction = (percentSum / 100f).coerceIn(0f, 1f)
            val folder = routine.folderId?.let { foldersById[it] }
            val scheduledToday = RoutineScheduleHelper.isRoutineScheduledOnDay(routine, folder, todayIndex)
            RoutineProgress(
                routine = routine,
                tasks = rTasks,
                earnedXp = earnedXp,
                totalXp = totalXp,
                completionFraction = fraction,
                completionPercent = percentSum.roundToInt(),
                completionPercentFormatted = RingPortionCalculator.formatPercentLabel(percentSum),
                completedCount = rTasks.count { it.isCompleted },
                folderName = folder?.name,
                scheduleSummary = RoutineScheduleHelper.formatDaysSummary(routine.weekdaysMask),
                isScheduledToday = scheduledToday
            )
        }

        val todayRoutineGroups = buildList {
            val todayUngrouped = routineProgressList.filter {
                (it.routine.folderId == null || !foldersById.containsKey(it.routine.folderId)) && it.isScheduledToday
            }
            if (todayUngrouped.isNotEmpty()) {
                add(
                    RoutineFolderGroupUi(
                        folder = null,
                        routines = todayUngrouped,
                        isScheduledToday = true,
                        scheduleSummary = "Every day"
                    )
                )
            }
            folders.forEach { folder ->
                val folderScheduled = RoutineScheduleHelper.isMaskScheduledOnDay(folder.weekdaysMask, todayIndex)
                if (folderScheduled) {
                    val children = routineProgressList.filter { it.routine.folderId == folder.id && it.isScheduledToday }
                    if (children.isNotEmpty()) {
                        add(
                            RoutineFolderGroupUi(
                                folder = folder,
                                routines = children,
                                isScheduledToday = true,
                                scheduleSummary = RoutineScheduleHelper.formatDaysSummary(folder.weekdaysMask)
                            )
                        )
                    }
                }
            }
        }

        val allRoutineGroups = buildList {
            val allUngrouped = routineProgressList.filter { it.routine.folderId == null || !foldersById.containsKey(it.routine.folderId) }
            if (allUngrouped.isNotEmpty()) {
                add(
                    RoutineFolderGroupUi(
                        folder = null,
                        routines = allUngrouped,
                        isScheduledToday = true,
                        scheduleSummary = "Every day"
                    )
                )
            }
            folders.forEach { folder ->
                val folderScheduled = RoutineScheduleHelper.isMaskScheduledOnDay(folder.weekdaysMask, todayIndex)
                val children = routineProgressList.filter { it.routine.folderId == folder.id }
                add(
                    RoutineFolderGroupUi(
                        folder = folder,
                        routines = children,
                        isScheduledToday = folderScheduled,
                        scheduleSummary = RoutineScheduleHelper.formatDaysSummary(folder.weekdaysMask)
                    )
                )
            }
        }

        val normalTasks = tasksByRoutine[null].orEmpty()
        val normalTotalXp = RingPortionCalculator.safePositiveIntSum(normalTasks.map { it.xp })
        val normalEarnedXp = RingPortionCalculator.safePositiveIntSum(normalTasks.filter { it.isCompleted }.map { it.xp })
        val normalPercentSum = RingPortionCalculator.completedPercentSum(normalTasks)
        val normalFraction = (normalPercentSum / 100f).coerceIn(0f, 1f)

        // XP Bottle reflects today's scheduled Routines (plus any task completed today) + Normal Tasks
        val scheduledRoutineIdsToday = routineProgressList
            .filter { it.isScheduledToday || it.completedCount > 0 }
            .map { it.routine.id }
            .toSet()
        val todayBottleTasks = allTasks.filter { it.routineId == null || scheduledRoutineIdsToday.contains(it.routineId) }
        val totalPlannedToday = RingPortionCalculator.safePositiveIntSum(todayBottleTasks.map { it.xp })
        val earnedToday = RingPortionCalculator.safePositiveIntSum(todayBottleTasks.filter { it.isCompleted }.map { it.xp })
        val bottlePercentSum = RingPortionCalculator.completedPercentSum(todayBottleTasks)
        val bottleFraction = (bottlePercentSum / 100f).coerceIn(0f, 1f)
        val bottlePercent = bottlePercentSum.roundToInt()
        val (rank, verdict) = rankForPercent(bottlePercent, todayBottleTasks.isNotEmpty())

        val dayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val recordsByDay = weeklyRecords.associateBy { it.dayOfWeekIndex }

        val focusDoneToday = allTasks.count { it.isCompleted }

        val weeklyDays = (0..6).map { idx ->
            val record = recordsByDay[idx]
            val xp = if (idx == todayIndex) maxOf(earnedToday, record?.xpGained ?: 0) else (record?.xpGained ?: 0)
            val tasksDone = if (idx == todayIndex) maxOf(focusDoneToday, record?.tasksCompleted ?: 0) else (record?.tasksCompleted ?: 0)
            val focusSec = record?.focusSeconds ?: 0L
            WeeklyDayUi(
                dayIndex = idx,
                shortLabel = dayLabels[idx],
                xpGained = xp,
                tasksCompleted = tasksDone,
                focusSeconds = focusSec,
                isToday = idx == todayIndex
            )
        }

        // Dedicated Habits State computation
        val occByHabit = habitsRaw.allOccurrences.groupBy { it.habitId }
        val pauseIntervalsByHabit = habitsRaw.allPauseIntervals.groupBy { it.habitId }
        val habitTimer = habitsRaw.timerSnap
        val habitCards = habitsRaw.habits.map { habit ->
            val occList = occByHabit[habit.id].orEmpty()
            val pauseList = pauseIntervalsByHabit[habit.id].orEmpty()
            val occByDate = occList.associateBy { it.dateKey }
            val todayOcc = occByDate[todayDateKey]
            val expectedToday = todayOcc?.expectedValueSnapshot ?: habit.expectedValue
            val maxXpToday = todayOcc?.maxXpSnapshot ?: habit.maxXp
            val actualToday = todayOcc?.actualValue ?: 0.0
            val earnedHabitXp = todayOcc?.earnedXp ?: HabitXpMath.computeEarnedXp(actualToday, expectedToday, maxXpToday)
            val isCompletedToday = todayOcc?.isCompleted ?: HabitXpMath.isTargetCompleted(actualToday, expectedToday)
            val progressFrac = HabitXpMath.completionFraction(actualToday, expectedToday)
            val isScheduledToday = HabitScheduleEngine.isScheduledOn(habit, todayDateKey)
            val missedDate = HabitScheduleEngine.hasMissedPriorScheduledDay(
                habit = habit,
                occurrencesByDate = occByDate,
                todayDateKey = todayDateKey,
                pauseIntervals = pauseList
            )
            val nextDate = HabitScheduleEngine.nextScheduledDateKey(habit, todayDateKey)
            val streakSummary = StreakCalculator.computeScheduledHabitStreak(
                habit = habit,
                occurrences = occList,
                todayDateKey = todayDateKey,
                pauseIntervals = pauseList
            )

            HabitCardItemUi(
                habit = habit,
                todayOccurrence = todayOcc,
                actualToday = actualToday,
                expectedToday = expectedToday,
                earnedXpToday = earnedHabitXp,
                maxXpToday = maxXpToday,
                progressFraction = progressFrac,
                isCompletedToday = isCompletedToday,
                isScheduledToday = isScheduledToday,
                hasMissedRecent = missedDate != null,
                missedDateKey = missedDate,
                nextScheduledDateKey = nextDate,
                scheduleSummary = HabitScheduleEngine.formatScheduleSummary(habit),
                streak = streakSummary
            )
        }

        val todayHabits = habitCards.filter {
            !it.habit.isArchived && !it.habit.isPaused && (it.isScheduledToday || it.actualToday > 0.0)
        }
        val upcomingHabits = habitCards.filter {
            !it.habit.isArchived && !it.habit.isPaused && !it.isScheduledToday && it.nextScheduledDateKey != null
        }
        val missedHabits = habitCards.filter {
            !it.habit.isArchived && !it.habit.isPaused && it.hasMissedRecent
        }
        val allActiveHabits = habitCards.filter { !it.habit.isArchived && !it.habit.isPaused }
        val pausedHabits = habitCards.filter { !it.habit.isArchived && it.habit.isPaused }
        val archivedHabits = habitCards.filter { it.habit.isArchived }

        val habitsState = HabitsUiState(
            todayItems = todayHabits,
            upcomingItems = upcomingHabits,
            missedItems = missedHabits,
            allActiveItems = allActiveHabits,
            pausedItems = pausedHabits,
            archivedItems = archivedHabits,
            allItemsById = habitCards.associateBy { it.habit.id },
            allOccurrencesByHabitId = occByHabit,
            pauseIntervalsByHabitId = pauseIntervalsByHabit,
            todayCompletedCount = todayHabits.count { it.isCompletedToday },
            todayScheduledCount = todayHabits.size,
            todayHabitXpEarned = todayHabits.sumOf { it.earnedXpToday },
            todayHabitXpTarget = todayHabits.sumOf { it.maxXpToday },
            totalHistoricalHabitXp = habitsRaw.allOccurrences.sumOf { it.earnedXp },
            activeTimerHabitId = habitTimer.activeHabitId,
            activeTimerIsRunning = habitTimer.isRunning,
            activeTimerElapsedSeconds = habitTimer.elapsedSeconds
        )

        val multiWeekStreak = StreakCalculator.compute(
            records = base.allHistoricalRecords,
            todayDateKey = todayDateKey
        )

        val routineStreaks = routineProgressList.map { rp ->
            RoutineStreakUi(
                routineId = rp.routine.id,
                title = rp.routine.title,
                completedTasks = rp.completedCount,
                totalTasks = rp.tasks.size,
                completionPercent = rp.completionPercent,
                isCompletedToday = rp.tasks.isNotEmpty() && rp.completedCount >= rp.tasks.size
            )
        }

        val streakState = StreakUiState(
            weekKey = currentWeek,
            days = weeklyDays,
            totalWeeklyXp = RingPortionCalculator.safePositiveIntSum(weeklyDays.map { it.xpGained }),
            totalWeeklyTasks = RingPortionCalculator.safePositiveIntSum(weeklyDays.map { it.tasksCompleted }),
            totalWeeklyFocusSeconds = weeklyDays.sumOf { it.focusSeconds },
            activeDaysCount = weeklyDays.count { it.xpGained > 0 || it.tasksCompleted > 0 || it.focusSeconds > 0L },
            currentStreakDays = multiWeekStreak.currentStreakDays,
            longestStreakDays = multiWeekStreak.longestStreakDays,
            totalSuccessfulDays = multiWeekStreak.totalSuccessfulDays,
            missedTasks = missedTasks,
            habitStreaks = habitCards.map { it.streak },
            routineStreaks = routineStreaks
        )

        val weeklyGoals = moneyGoals.allGoals.filter { it.periodType == "WEEKLY" && it.periodKey == currentWeek }
        val monthlyGoals = moneyGoals.allGoals.filter { it.periodType == "MONTHLY" && it.periodKey == currentMonth }

        MonoliteUiState(
            isLoading = false,
            routineFolders = folders,
            todayRoutineGroups = todayRoutineGroups,
            allRoutineGroups = allRoutineGroups,
            routines = routineProgressList,
            normalTasks = normalTasks,
            normalTasksEarnedXp = normalEarnedXp,
            normalTasksTotalXp = normalTotalXp,
            normalTasksFraction = normalFraction,
            normalTasksPercent = normalPercentSum.roundToInt(),
            normalTasksPercentFormatted = RingPortionCalculator.formatPercentLabel(normalPercentSum),
            habits = habitsState,
            bottle = XpBottleState(
                earnedXpToday = earnedToday,
                totalPlannedXpToday = totalPlannedToday,
                fillFraction = bottleFraction,
                completionPercent = bottlePercent,
                completedTasksCount = todayBottleTasks.count { it.isCompleted },
                totalTasksCount = todayBottleTasks.size,
                rankTitle = rank,
                rankVerdict = verdict
            ),
            dailyEvaluations = evaluations,
            streak = streakState,
            focusBlocker = focusState,
            money = MoneyUiState(
                totalAmount = moneyGoals.budget?.totalAmount ?: 0.0,
                currencySymbol = moneyGoals.budget?.currencySymbol ?: "$",
                allocations = moneyGoals.allocations
            ),
            goals = GoalsUiState(
                weeklyGoals = weeklyGoals,
                monthlyGoals = monthlyGoals,
                milestones = moneyGoals.milestones,
                monthEndReviews = moneyGoals.monthEndReviews,
                currentWeekKey = currentWeek,
                currentMonthKey = currentMonth
            ),
            todayDateKey = todayDateKey
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MonoliteUiState()
    )

    init {
        PomodoroAlertNotifier.ensureChannel(application)
        PomodoroAlertNotifier.getSoundPreference(application)
        viewModelScope.launch {
            runCatching { repository.seedStarterDataIfNeeded() }
                .onFailure { if (it is CancellationException) throw it }
            runCatching { repository.ensureDefaultPomodoroPresetsIfNeeded() }
                .onFailure { if (it is CancellationException) throw it }
            checkAutoResetIfNeeded()
            loadInstalledApps()
            syncTimerFromStore()
            syncHabitTimerFromStore()
        }
        viewModelScope.launch {
            while (isActive) {
                val delayMs = millisUntilNextLocalMidnight() + 250L
                delay(delayMs)
                checkAutoResetIfNeeded()
            }
        }
    }

    private fun millisUntilNextLocalMidnight(nowMillis: Long = clock.nowMillis()): Long {
        val nextMidnight = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return (nextMidnight - nowMillis).coerceAtLeast(1_000L)
    }

    private fun refreshDateKeysFromClock() {
        val nowMillis = clock.nowMillis()
        val latestDayKey = CycleResetHelper.currentDayKey(nowMillis)
        val latestWeekKey = CycleResetHelper.currentWeekKey(nowMillis)
        val latestMonthKey = CycleResetHelper.currentMonthKey(nowMillis)
        if (_currentDayKey.value != latestDayKey) _currentDayKey.value = latestDayKey
        if (_currentWeekKey.value != latestWeekKey) _currentWeekKey.value = latestWeekKey
        if (_currentMonthKey.value != latestMonthKey) _currentMonthKey.value = latestMonthKey
    }

    fun refreshBlockerStatus() {
        val app = getApplication<Application>()
        refreshDateKeysFromClock()
        val a11y = MonoliteBlockerService.isAccessibilityServiceEnabled(app)
        _isAccessibilityEnabled.value = a11y
        _canUseFullScreenAlarm.value = PomodoroAlertNotifier.canUseFullScreenIntentCompat(app)
        _canScheduleExactAlarms.value = PomodoroAlertNotifier.canScheduleExactAlarmsCompat(app)
        PomodoroAlertNotifier.getSoundPreference(app)
        _oemGuidance.value = OemCompatibilityHelper.buildGuidance(app, a11y)
        allowanceStore.refreshState()
        syncTimerFromStore()
        syncHabitTimerFromStore()
        if (_rawInstalledApps.value.isEmpty()) {
            loadInstalledApps()
        }
    }

    /**
     * Battery optimization: pause 1Hz UI-only timer ticker coroutines when MainActivity leaves foreground
     * because authoritative countdowns rely on elapsedRealtime timestamps + AlarmManager.setAlarmClock.
     */
    fun setUiActive(active: Boolean) {
        if (isUiActive == active) return
        isUiActive = active
        if (!active) {
            timerJob?.cancel()
            timerJob = null
            habitTimerJob?.cancel()
            habitTimerJob = null
        } else {
            syncTimerFromStore()
            syncHabitTimerFromStore()
        }
    }

    fun reloadInstalledApps() {
        appIconCache.evictAll()
        loadInstalledApps(forceSpinner = true)
    }

    suspend fun resolveAppIcon(packageName: String): ImageBitmap? {
        appIconCache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            val pm = getApplication<Application>().packageManager
            val bmp = runCatching {
                pm.getApplicationIcon(packageName).toBitmap(width = 72, height = 72).asImageBitmap()
            }.getOrNull()
            if (bmp != null) {
                appIconCache.put(packageName, bmp)
            }
            bmp
        }
    }

    private fun syncTimerFromStore() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
        } else {
            _pomodoroState.value = snap.uiState
            allowanceStore.setFocusSessionActive(snap.uiState.isRunning && !snap.uiState.isBreakPhase)
            if (snap.uiState.isRunning) {
                if (snap.uiState.isBreakPhase) {
                    whiteNoisePlayer.stopIfAutoStartedByFocus()
                }
                if (isUiActive && timerJob?.isActive != true) {
                    startTickerLoop()
                }
            } else {
                timerJob?.cancel()
                whiteNoisePlayer.stopIfAutoStartedByFocus()
            }
        }
    }

    private fun syncHabitTimerFromStore() {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = habitTimerStore.readSnapshot()
            _habitTimerState.value = snap
            flushPendingHabitRollovers()
            withContext(Dispatchers.Main.immediate) {
                if (snap.isRunning && snap.activeHabitId != null) {
                    if (isUiActive && habitTimerJob?.isActive != true) {
                        startHabitTimerTicker()
                    }
                } else {
                    habitTimerJob?.cancel()
                }
            }
        }
    }

    private fun startHabitTimerTicker() {
        if (!isUiActive) return
        habitTimerJob?.cancel()
        habitTimerJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && isUiActive) {
                delay(1_000L)
                val snap = habitTimerStore.readSnapshot()
                _habitTimerState.value = snap
                flushPendingHabitRollovers()
                if (!snap.isRunning || snap.activeHabitId == null) {
                    break
                }
            }
        }
    }

    private fun flushPendingHabitRollovers(force: Boolean = false) {
        val nowElapsed = clock.elapsedRealtimeMillis()
        if (!habitRolloverScheduler.tryAcquire(nowElapsed, force)) return
        habitRolloverFlushJob = viewModelScope.launch(Dispatchers.IO) {
            var remainingPending = true
            try {
                val pendingBefore = habitTimerStore.peekPendingRolloverSessions()
                if (pendingBefore.isEmpty()) {
                    remainingPending = false
                    return@launch
                }
                flushPendingHabitRolloversInternal()
                remainingPending = habitTimerStore.peekPendingRolloverSessions().isNotEmpty()
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.w(TAG, "Pending habit rollover flush failed; will retry with backoff", err)
                remainingPending = true
            } finally {
                habitRolloverScheduler.release(clock.elapsedRealtimeMillis(), remainingPending)
            }
        }
    }

    private suspend fun flushPendingHabitRolloversInternal(): Long = withContext(Dispatchers.IO) {
        var newlyLoggedSeconds = 0L
        habitRolloverFlushMutex.withLock {
            val pending = habitTimerStore.peekPendingRolloverSessions()
            pending.forEach { claimed ->
                val persisted = runCatching {
                    repository.recordHabitTimeSession(
                        habitId = claimed.habitId,
                        durationSeconds = claimed.durationSeconds,
                        source = "TIMER",
                        dateKey = claimed.dateKey,
                        startedAt = claimed.startedAt,
                        endedAt = claimed.endedAt,
                        sessionId = claimed.sessionId
                    )
                }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "Failed to persist habit rollover session ${claimed.sessionId}", err)
                    false
                }
                if (persisted) {
                    habitTimerStore.ackPendingRolloverSessions(setOf(claimed.sessionId))
                    newlyLoggedSeconds += claimed.durationSeconds
                }
            }
        }
        newlyLoggedSeconds
    }

    private fun loadInstalledApps(forceSpinner: Boolean = _rawInstalledApps.value.isEmpty()) {
        viewModelScope.launch {
            if (forceSpinner) {
                _isLoadingApps.value = true
            }
            val apps = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val pm = app.packageManager
                val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolveInfos = runCatching {
                    pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                }.getOrDefault(emptyList())
                resolveInfos
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == app.packageName) return@mapNotNull null
                        val label = runCatching { info.loadLabel(pm).toString() }
                            .getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: pkg
                        InstalledAppInfo(
                            packageName = pkg,
                            appName = label,
                            iconBitmap = appIconCache.get(pkg),
                            isBlocked = false
                        )
                    }
                    .distinctBy { it.packageName }
            }
            _rawInstalledApps.value = apps
            _isLoadingApps.value = false
        }
    }

    fun checkAutoResetIfNeeded() {
        if (!autoResetRetryState.tryAcquire()) return
        viewModelScope.launch {
            var retryDelayMs: Long? = null
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repository.checkAndPerformCycleResets()
                }
                autoResetRetryState.markSuccess()
                autoResetRetryJob?.cancel()
                autoResetRetryJob = null
                refreshDateKeysFromClock()
                if (outcome.didDailyReset) {
                    allowanceStore.refreshState()
                    syncHabitTimerFromStore()
                }
                if (outcome.monthEndFailureReview != null) {
                    _activeMonthEndFailOverlay.value = outcome.monthEndFailureReview
                } else if (outcome.didWeeklyReset) {
                    _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Monday 12:00 AM weekly rollover")
                } else if (outcome.didDailyReset) {
                    _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "12:00 AM reset • Daily history saved")
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                retryDelayMs = autoResetRetryState.recordFailureAndNextDelayMs()
                Log.w(
                    TAG,
                    "Auto-reset check failed (retryDelayMs=$retryDelayMs); preserving existing user progress",
                    err
                )
            } finally {
                autoResetRetryState.release()
            }

            if (retryDelayMs != null) {
                autoResetRetryJob?.cancel()
                autoResetRetryJob = viewModelScope.launch {
                    delay(retryDelayMs)
                    checkAutoResetIfNeeded()
                }
            }
        }
    }

    // --- Dedicated Habits Actions ---

    fun observeHabitProgressEntries(habitId: Long): Flow<List<HabitProgressEntryEntity>> =
        repository.observeHabitProgressEntries(habitId)

    fun observeHabitTimeSessions(habitId: Long): Flow<List<HabitTimeSessionEntity>> =
        repository.observeHabitTimeSessions(habitId)

    fun createHabit(
        title: String,
        description: String,
        habitType: HabitType,
        expectedValue: Double,
        unitLabel: String,
        maxXp: Int,
        scheduleType: HabitScheduleType,
        weekdaysMask: Int,
        intervalDays: Int,
        startDateKey: String,
        endDateKey: String?
    ) {
        if (title.isBlank() || expectedValue <= 0.0 || maxXp <= 0) return
        viewModelScope.launch {
            repository.createHabit(
                title = title,
                description = description,
                habitType = habitType,
                expectedValue = expectedValue,
                unitLabel = unitLabel,
                maxXp = maxXp,
                scheduleType = scheduleType,
                weekdaysMask = weekdaysMask,
                intervalDays = intervalDays,
                startDateKey = startDateKey,
                endDateKey = endDateKey
            )
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Habit created: ${title.trim()}")
        }
    }

    fun updateHabitForwardOnly(
        existing: HabitEntity,
        title: String,
        description: String,
        expectedValue: Double,
        unitLabel: String,
        maxXp: Int,
        scheduleType: HabitScheduleType,
        weekdaysMask: Int,
        intervalDays: Int,
        startDateKey: String,
        endDateKey: String?
    ) {
        if (title.isBlank() || expectedValue <= 0.0 || maxXp <= 0) return
        viewModelScope.launch {
            repository.updateHabitForwardOnly(
                existing = existing,
                title = title,
                description = description,
                expectedValue = expectedValue,
                unitLabel = unitLabel,
                maxXp = maxXp,
                scheduleType = scheduleType,
                weekdaysMask = weekdaysMask,
                intervalDays = intervalDays,
                startDateKey = startDateKey,
                endDateKey = endDateKey
            )
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Habit updated forward-only")
        }
    }

    fun toggleHabitPaused(habit: HabitEntity) {
        viewModelScope.launch {
            val updated = repository.toggleHabitPaused(habit.id) ?: return@launch
            val activeHabitId = withContext(Dispatchers.IO) { habitTimerStore.readSnapshot().activeHabitId }
            if (updated.isPaused && activeHabitId == updated.id) {
                stopAndSaveHabitTimerInternal()
            }
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = if (updated.isPaused) "${updated.title} paused" else "${updated.title} resumed"
            )
        }
    }

    fun toggleHabitArchived(habit: HabitEntity) {
        viewModelScope.launch {
            val updated = repository.toggleHabitArchived(habit.id) ?: return@launch
            val activeHabitId = withContext(Dispatchers.IO) { habitTimerStore.readSnapshot().activeHabitId }
            if (updated.isArchived && activeHabitId == updated.id) {
                stopAndSaveHabitTimerInternal()
            }
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = if (updated.isArchived) "${updated.title} archived • History kept" else "${updated.title} restored"
            )
        }
    }

    fun deleteHabitPreserveHistory(habitId: Long) {
        viewModelScope.launch {
            val activeHabitId = withContext(Dispatchers.IO) { habitTimerStore.readSnapshot().activeHabitId }
            if (activeHabitId == habitId) {
                stopAndSaveHabitTimerInternal()
            }
            repository.deleteHabitPreserveHistory(habitId)
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = "Habit removed • Historical XP & logs kept"
            )
        }
    }

    fun logHabitQuantityDelta(
        habitId: Long,
        deltaValue: Double,
        dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis()),
        note: String = ""
    ) {
        if (abs(deltaValue) < 1e-6) return
        viewModelScope.launch {
            val result = repository.logHabitQuantityProgress(habitId, deltaValue, dateKey, note)
            if (result != null && result.earnedXpDelta > 0) {
                val label = if (result.dateKey == _currentDayKey.value) {
                    "+${result.earnedXpDelta} Habit XP"
                } else {
                    "+${result.earnedXpDelta} Habit XP (${result.dateKey})"
                }
                _xpPulse.value = XpPulseEvent(xpDelta = result.earnedXpDelta, label = label)
            }
        }
    }

    fun setHabitDailyQuantityExact(
        habitId: Long,
        exactValue: Double,
        dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis())
    ) {
        viewModelScope.launch {
            repository.setHabitDailyQuantityExact(habitId, exactValue, dateKey)
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Habit progress updated")
        }
    }

    fun startHabitTimer(habitId: Long) {
        val opToken = habitTimerOpToken.incrementAndGet()
        viewModelScope.launch(Dispatchers.IO) {
            habitTimerMutex.withLock {
                if (habitTimerOpToken.get() != opToken) return@withLock
                val existing = habitTimerStore.readSnapshot()
                if (existing.activeHabitId != null && existing.activeHabitId != habitId && existing.elapsedSeconds > 0L) {
                    habitTimerStore.stopAndQueueSessions()
                    flushPendingHabitRolloversInternal()
                }
                if (habitTimerOpToken.get() != opToken) return@withLock
                val started = habitTimerStore.start(habitId)
                _habitTimerState.value = started
                flushPendingHabitRolloversInternal()
                withContext(Dispatchers.Main.immediate) {
                    if (habitTimerOpToken.get() == opToken) {
                        startHabitTimerTicker()
                    }
                }
            }
        }
    }

    fun pauseHabitTimer() {
        val opToken = habitTimerOpToken.incrementAndGet()
        habitTimerJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            habitTimerMutex.withLock {
                if (habitTimerOpToken.get() != opToken) return@withLock
                _habitTimerState.value = habitTimerStore.pause()
                flushPendingHabitRolloversInternal()
            }
        }
    }

    fun stopAndSaveHabitTimer() {
        habitTimerOpToken.incrementAndGet()
        viewModelScope.launch {
            stopAndSaveHabitTimerInternal()
        }
    }

    private suspend fun stopAndSaveHabitTimerInternal() {
        habitTimerOpToken.incrementAndGet()
        habitTimerJob?.cancel()
        habitTimerMutex.withLock {
            val (queued, latestSnap) = withContext(Dispatchers.IO) {
                val q = habitTimerStore.stopAndQueueSessions()
                q to habitTimerStore.readSnapshot()
            }
            _habitTimerState.value = latestSnap
            val loggedSeconds = flushPendingHabitRolloversInternal()
            val totalForBanner = if (loggedSeconds > 0L) loggedSeconds else queued.sumOf { it.durationSeconds }
            if (loggedSeconds > 0L) {
                _xpPulse.value = XpPulseEvent(
                    xpDelta = 0,
                    label = "Logged ${HabitScheduleEngine.formatDurationBrief(totalForBanner)} to habit"
                )
            } else if (queued.isNotEmpty()) {
                _xpPulse.value = XpPulseEvent(
                    xpDelta = 0,
                    label = "Timer saved safely • Pending sync"
                )
            }
        }
    }

    fun discardHabitTimer() {
        val opToken = habitTimerOpToken.incrementAndGet()
        habitTimerJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            habitTimerMutex.withLock {
                if (habitTimerOpToken.get() != opToken) return@withLock
                _habitTimerState.value = habitTimerStore.discard()
                flushPendingHabitRolloversInternal()
            }
        }
    }

    fun logHabitManualDuration(
        habitId: Long,
        durationSeconds: Long,
        dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis())
    ) {
        if (durationSeconds <= 0L) return
        viewModelScope.launch {
            repository.recordHabitTimeSession(
                habitId = habitId,
                durationSeconds = durationSeconds,
                source = "MANUAL",
                dateKey = dateKey
            )
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = "+${HabitScheduleEngine.formatDurationBrief(durationSeconds)} logged to habit"
            )
        }
    }

    // --- Website Blocker Actions ---

    fun togglePredefinedBlockedDomain(domain: String, displayName: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.togglePredefinedBlockedDomain(domain, displayName, enabled)
        }
    }

    fun addCustomBlockedDomain(rawInput: String, includeSubdomains: Boolean = true): Boolean {
        val normalized = com.example.data.DomainMatcher.normalizeDomainInput(rawInput) ?: return false
        viewModelScope.launch {
            repository.addCustomBlockedDomain(normalized, includeSubdomains)
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Blocked website added: $normalized")
        }
        return true
    }

    fun setBlockedDomainEnabled(rule: BlockedDomainEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.setBlockedDomainEnabled(rule, enabled)
        }
    }

    fun setBlockedDomainIncludeSubdomains(rule: BlockedDomainEntity, includeSubdomains: Boolean) {
        viewModelScope.launch {
            repository.setBlockedDomainIncludeSubdomains(rule, includeSubdomains)
        }
    }

    fun removeBlockedDomain(domain: String) {
        viewModelScope.launch {
            repository.removeBlockedDomain(domain)
        }
    }

    // --- Pomodoro & Blocker Controls ---

    fun selectFocusMinutes(minutes: Int) {
        if (timerStore.readSnapshot().uiState.isRunning) return
        timerStore.selectTargetMinutes(minutes)
        _pomodoroState.value = timerStore.readSnapshot().uiState
    }

    fun selectPomodoroPreset(preset: PomodoroPresetEntity) {
        if (timerStore.readSnapshot().uiState.isRunning) return
        timerStore.selectPreset(preset.focusMinutes, preset.restMinutes, preset.name)
        _pomodoroState.value = timerStore.readSnapshot().uiState
    }

    fun createCustomPomodoroPreset(name: String, focusMinutes: Int, restMinutes: Int) {
        viewModelScope.launch {
            val saved = repository.saveCustomPomodoroPreset(name, focusMinutes, restMinutes)
            if (!timerStore.readSnapshot().uiState.isRunning) {
                timerStore.selectPreset(saved.focusMinutes, saved.restMinutes, saved.name)
                _pomodoroState.value = timerStore.readSnapshot().uiState
            }
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = "Custom Pomo saved (${saved.focusMinutes}m / ${saved.restMinutes}m rest)"
            )
        }
    }

    fun deleteCustomPomodoroPreset(id: Long) {
        viewModelScope.launch {
            repository.deleteCustomPomodoroPreset(id)
        }
    }

    fun selectLinkedTask(task: TaskEntity?, sourceLabel: String?) {
        timerStore.setLinkedTask(task?.id, task?.title, sourceLabel)
        _pomodoroState.value = timerStore.readSnapshot().uiState
    }

    fun togglePomodoroRunning() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
            return
        }
        if (snap.uiState.isRunning) {
            pausePomodoro()
        } else {
            startPomodoro()
        }
    }

    private fun startPomodoro() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
            return
        }
        if (snap.uiState.isRunning) {
            _pomodoroState.value = snap.uiState
            if (timerJob?.isActive != true) startTickerLoop()
            return
        }
        val started = timerStore.start()
        _pomodoroState.value = started
        allowanceStore.setFocusSessionActive(!started.isBreakPhase)
        if (!started.isBreakPhase && whiteNoisePlayer.state.value.autoPlayWithTimer) {
            whiteNoisePlayer.startFromFocusTimer()
        } else if (started.isBreakPhase) {
            whiteNoisePlayer.stopIfAutoStartedByFocus()
        }
        startTickerLoop()
    }

    private fun startTickerLoop() {
        if (!isUiActive) return
        timerJob?.cancel()
        timerJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && isUiActive) {
                delay(1_000L)
                val snap = timerStore.readSnapshot()
                if (snap.hasExpiredJustNow) {
                    withContext(Dispatchers.Main.immediate) {
                        finishPomodoroInterval()
                    }
                    break
                } else if (!snap.uiState.isRunning) {
                    _pomodoroState.value = snap.uiState
                    whiteNoisePlayer.stopIfAutoStartedByFocus()
                    break
                } else {
                    _pomodoroState.value = snap.uiState
                }
            }
        }
    }

    private fun pausePomodoro() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
            return
        }
        timerJob?.cancel()
        _pomodoroState.value = timerStore.pause()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stopIfAutoStartedByFocus()
    }

    fun resetPomodoro() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
            return
        }
        timerJob?.cancel()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stopIfAutoStartedByFocus()
        _pomodoroState.value = timerStore.resetToIdle()
    }

    fun completeTaskViaPomodoro() {
        if (!isManualCompleteInFlight.compareAndSet(false, true)) return
        val snap = timerStore.readSnapshot()
        if (snap.uiState.isBreakPhase || snap.uiState.elapsedSeconds <= 0L) {
            isManualCompleteInFlight.set(false)
            return
        }
        if (snap.hasExpiredJustNow) {
            isManualCompleteInFlight.set(false)
            finishPomodoroInterval()
            return
        }
        val token = snap.completionToken.ifBlank { timerStore.ensureSessionToken() }
        val focused = snap.uiState.elapsedSeconds
        val uiSnap = snap.uiState

        viewModelScope.launch {
            try {
                val sessionTitle = uiSnap.linkedTaskTitle ?: "Deep Focus"
                val grantedSeconds = repository.recordPomodoroSession(
                    taskId = uiSnap.linkedTaskId,
                    sessionTitle = sessionTitle,
                    targetSeconds = uiSnap.targetMinutes * 60L,
                    actualFocusedSeconds = focused,
                    completeTask = uiSnap.linkedTaskId != null,
                    completionToken = token
                )
                timerJob?.cancel()
                withContext(Dispatchers.IO) {
                    timerStore.clearTaskAndResetToIdle()
                }
                allowanceStore.setFocusSessionActive(false)
                whiteNoisePlayer.stop()
                _pomodoroState.value = withContext(Dispatchers.IO) { timerStore.readSnapshot().uiState }
                val bannerMsg = if (uiSnap.linkedTaskId != null) {
                    "Task done • +${formatMinutesOrSeconds(grantedSeconds)} stacked"
                } else {
                    "Focus saved • +${formatMinutesOrSeconds(grantedSeconds)} stacked"
                }
                _xpPulse.value = XpPulseEvent(xpDelta = 0, label = bannerMsg)
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.w(TAG, "Failed to save manual Pomodoro completion; preserving timer state", err)
                _xpPulse.value = XpPulseEvent(
                    xpDelta = 0,
                    label = "Could not save focus session • Please try again"
                )
            } finally {
                isManualCompleteInFlight.set(false)
            }
        }
    }

    fun skipRestToFocus() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
            return
        }
        timerJob?.cancel()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stop()
        _pomodoroState.value = timerStore.resetToIdle()
    }

    private fun finishPomodoroInterval() {
        timerJob?.cancel()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    whiteNoisePlayer.stopBlocking()
                }
                val result = withContext(Dispatchers.IO) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(getApplication())
                }
                if (result != null) {
                    _pomodoroState.value = result.nextUiState
                    _xpPulse.value = if (result.wasBreak) {
                        if (result.skippedBlockedAppsDuringRest && result.grantedSeconds > 0L) {
                            XpPulseEvent(
                                xpDelta = 0,
                                label = "Rest complete • +${formatMinutesOrSeconds(result.grantedSeconds)} stacked for skipping apps!"
                            )
                        } else {
                            XpPulseEvent(xpDelta = 0, label = "Rest finished • Ready to focus")
                        }
                    } else {
                        XpPulseEvent(
                            xpDelta = 0,
                            label = "Focus complete • +${formatMinutesOrSeconds(result.grantedSeconds)} stacked in bank"
                        )
                    }
                } else {
                    _pomodoroState.value = withContext(Dispatchers.IO) { timerStore.readSnapshot().uiState }
                    allowanceStore.refreshState()
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.w(TAG, "Failed to finalize expired Pomodoro interval; timer remains recoverable", err)
                _pomodoroState.value = withContext(Dispatchers.IO) { timerStore.readSnapshot().uiState }
                _xpPulse.value = XpPulseEvent(
                    xpDelta = 0,
                    label = "Timer finished • Save pending, please retry"
                )
            }
        }
    }

    fun selectAlarmSoundMode(mode: AlarmSoundMode) {
        PomodoroAlertNotifier.setSoundMode(getApplication(), mode)
    }

    fun setCustomAlarmSound(uri: String, title: String?) {
        PomodoroAlertNotifier.setCustomAlarmSound(getApplication(), uri, title)
    }

    fun togglePreviewAlarmSound() {
        PomodoroAlertNotifier.previewAlarmSound(getApplication())
    }

    fun acceptActiveAlarm() {
        PomodoroAlertNotifier.acceptAndStopAlarm(getApplication())
    }

    fun toggleWhiteNoiseManual() {
        whiteNoisePlayer.toggleManual()
    }

    fun setWhiteNoiseAutoPlay(enabled: Boolean) {
        whiteNoisePlayer.setAutoPlayWithTimer(enabled)
    }

    fun setWhiteNoiseVolume(volume: Float) {
        whiteNoisePlayer.setVolume(volume)
    }

    fun setWhiteNoiseProfile(profile: WhiteNoiseProfile) {
        whiteNoisePlayer.setProfile(profile)
    }

    override fun onCleared() {
        timerJob?.cancel()
        habitTimerJob?.cancel()
        habitRolloverFlushJob?.cancel()
        autoResetRetryJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val TAG = "MonoliteViewModel"
    }

    /**
     * Prevents every 1-second habit timer tick from spawning another coroutine waiting behind
     * habitRolloverFlushMutex during persistent DB failures (#37).
     */
    internal class SingleFlightRolloverScheduler(
        private val baseBackoffMs: Long = 1_000L,
        private val maxBackoffMs: Long = 60_000L
    ) {
        private val lock = Any()
        private var inFlight = false
        var consecutiveFailures: Int = 0
            private set
        var nextAllowedAtElapsedMs: Long = 0L
            private set

        fun tryAcquire(nowElapsedMs: Long, force: Boolean = false): Boolean {
            synchronized(lock) {
                if (inFlight) return false
                if (!force && nowElapsedMs < nextAllowedAtElapsedMs) return false
                inFlight = true
                return true
            }
        }

        fun release(nowElapsedMs: Long, hasRemainingPending: Boolean) {
            synchronized(lock) {
                inFlight = false
                if (hasRemainingPending) {
                    consecutiveFailures += 1
                    val shift = (consecutiveFailures - 1).coerceAtMost(10)
                    val backoffMs = (baseBackoffMs * (1L shl shift)).coerceAtMost(maxBackoffMs)
                    nextAllowedAtElapsedMs = nowElapsedMs + backoffMs
                } else {
                    consecutiveFailures = 0
                    nextAllowedAtElapsedMs = 0L
                }
            }
        }
    }

    /**
     * Single-flight bounded exponential retry coordinator for automatic cycle resets (#38).
     */
    internal class AutoResetRetryState(
        private val baseDelayMs: Long = 2_000L,
        private val maxDelayMs: Long = 60_000L,
        private val maxRetries: Int = 5
    ) {
        private val lock = Any()
        private var inFlight = false
        var attemptCount: Int = 0
            private set

        fun tryAcquire(): Boolean {
            synchronized(lock) {
                if (inFlight) return false
                inFlight = true
                return true
            }
        }

        fun markSuccess() {
            synchronized(lock) {
                attemptCount = 0
            }
        }

        fun recordFailureAndNextDelayMs(): Long? {
            synchronized(lock) {
                attemptCount += 1
                if (attemptCount > maxRetries) return null
                val shift = (attemptCount - 1).coerceAtMost(8)
                return (baseDelayMs * (1L shl shift)).coerceAtMost(maxDelayMs)
            }
        }

        fun release() {
            synchronized(lock) {
                inFlight = false
            }
        }
    }

    fun toggleBlockedApp(app: InstalledAppInfo, blocked: Boolean) {
        viewModelScope.launch {
            repository.setAppBlocked(app.packageName, app.appName, blocked)
        }
    }

    fun setExchangeMode(mode: ScreenExchangeMode) {
        allowanceStore.setExchangeMode(mode)
    }

    fun setCustomExchangeRatio(focusUnits: Int, appUnits: Int) {
        allowanceStore.setCustomRatio(focusUnits, appUnits)
        val snap = allowanceStore.readSnapshot()
        _xpPulse.value = XpPulseEvent(
            xpDelta = 0,
            label = "Ratio set to ${snap.ratioSummaryLabel}"
        )
    }

    fun spendStackedScreenMinutes(minutes: Int) {
        if (minutes <= 0) return
        val spent = allowanceStore.spendFromBank(minutes * 60L)
        if (spent > 0L) {
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = "Activated ${formatMinutesOrSeconds(spent)} from stacked bank"
            )
        }
    }

    fun spendStackedScreenSeconds(seconds: Long) {
        if (seconds <= 0L) return
        val spent = allowanceStore.spendFromBank(seconds)
        if (spent > 0L) {
            _xpPulse.value = XpPulseEvent(
                xpDelta = 0,
                label = "Activated ${formatMinutesOrSeconds(spent)} from stacked bank"
            )
        }
    }

    fun returnActivePassToBank() {
        allowanceStore.returnActivePassToBank()
        _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Apps & sites locked • Unused time returned")
    }

    fun lockBlockedAppsNow() {
        allowanceStore.returnActivePassToBank()
        _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Apps & sites locked • Unused pass returned")
    }

    private fun formatMinutesOrSeconds(seconds: Long): String {
        val mins = seconds / 60L
        return if (mins >= 1L) "${mins}m" else "${seconds}s"
    }

    // --- Routines & Folders ---

    fun createRoutineFolder(
        name: String,
        weekdaysMask: Int = RoutineScheduleHelper.EVERY_DAY_MASK,
        onCreated: (Long) -> Unit = {}
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repository.createRoutineFolder(name, weekdaysMask)
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Folder created: ${name.trim()}")
            onCreated(id)
        }
    }

    fun updateRoutineFolder(
        folder: RoutineFolderEntity,
        name: String,
        weekdaysMask: Int
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.updateRoutineFolder(
                folder.copy(
                    name = name.trim(),
                    weekdaysMask = RoutineScheduleHelper.normalizeMask(weekdaysMask)
                )
            )
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Folder updated: ${name.trim()}")
        }
    }

    fun deleteRoutineFolder(folderId: Long) {
        viewModelScope.launch {
            repository.deleteRoutineFolder(folderId)
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Folder removed • Routines kept")
        }
    }

    fun assignRoutineToFolder(routineId: Long, folderId: Long?) {
        viewModelScope.launch {
            repository.assignRoutineToFolder(routineId, folderId)
        }
    }

    fun createRoutine(
        title: String,
        subtitle: String,
        artKey: String = "mountain",
        folderId: Long? = null,
        weekdaysMask: Int = RoutineScheduleHelper.EVERY_DAY_MASK,
        onCreated: (Long) -> Unit = {}
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val id = repository.createRoutine(title, subtitle, artKey, folderId, weekdaysMask)
            onCreated(id)
        }
    }

    fun updateRoutine(
        routine: RoutineEntity,
        title: String,
        subtitle: String,
        folderId: Long? = routine.folderId,
        weekdaysMask: Int = routine.weekdaysMask
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.updateRoutine(
                routine.copy(
                    title = title.trim(),
                    subtitle = subtitle.trim(),
                    folderId = folderId,
                    weekdaysMask = RoutineScheduleHelper.normalizeMask(weekdaysMask)
                )
            )
        }
    }

    fun deleteRoutine(routine: RoutineEntity) {
        viewModelScope.launch {
            repository.deleteRoutine(routine)
        }
    }

    fun uploadRoutinePhoto(routineId: Long, uri: Uri) {
        viewModelScope.launch {
            repository.setRoutinePhoto(routineId, uri)
        }
    }

    fun removeRoutinePhoto(routine: RoutineEntity) {
        viewModelScope.launch {
            repository.removeRoutinePhoto(routine)
        }
    }

    fun addTask(
        routineId: Long?,
        title: String,
        xp: Int,
        scheduledTime: String = ""
    ) {
        if (title.isBlank() || xp <= 0) return
        viewModelScope.launch {
            repository.addTask(routineId, title, xp, scheduledTime)
        }
    }

    fun updateTask(
        task: TaskEntity,
        title: String,
        xp: Int,
        scheduledTime: String = task.scheduledTime
    ) {
        if (title.isBlank() || xp <= 0) return
        viewModelScope.launch {
            repository.updateTask(
                task.copy(
                    title = title.trim(),
                    xp = xp,
                    scheduledTime = scheduledTime.trim()
                )
            )
        }
    }

    fun toggleTask(task: TaskEntity) {
        viewModelScope.launch {
            val updated = repository.toggleTask(task)
            if (updated?.isCompleted == true) {
                _xpPulse.value = XpPulseEvent(xpDelta = updated.xp, label = "+${updated.xp} XP poured")
            }
        }
    }

    fun clearXpPulse() {
        _xpPulse.value = null
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch {
            repository.deleteTask(taskId)
        }
    }

    fun evaluateDay(note: String, resetCheckboxesAfter: Boolean) {
        viewModelScope.launch {
            repository.evaluateCurrentDayAuthoritative(
                note = note,
                resetCheckboxesAfter = resetCheckboxesAfter
            )
        }
    }

    fun resetDayCheckboxes() {
        viewModelScope.launch {
            repository.resetTasksOnManualDayReset()
        }
    }

    fun deleteEvaluation(evaluationId: Long) {
        viewModelScope.launch {
            repository.deleteEvaluation(evaluationId)
        }
    }

    // --- Money Management Actions ---

    fun saveMoneyBudget(totalAmount: Double, currencySymbol: String) {
        if (!totalAmount.isFinite() || totalAmount < 0.0) return
        val safeTotal = com.example.data.MoneyMath.sanitizeAmount(totalAmount)
        viewModelScope.launch {
            repository.saveMoneyBudget(safeTotal, currencySymbol)
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Total money updated")
        }
    }

    fun addMoneyAllocation(category: String, amount: Double, note: String) {
        val safeAmount = com.example.data.MoneyMath.sanitizeAmount(amount)
        if (category.isBlank() || safeAmount <= 0.0) return
        viewModelScope.launch {
            repository.addMoneyAllocation(category, safeAmount, note)
        }
    }

    fun updateMoneyAllocation(allocation: MoneyAllocationEntity, category: String, amount: Double, note: String) {
        val safeAmount = com.example.data.MoneyMath.sanitizeAmount(amount)
        if (category.isBlank() || safeAmount <= 0.0) return
        viewModelScope.launch {
            repository.updateMoneyAllocation(allocation, category, safeAmount, note)
        }
    }

    fun deleteMoneyAllocation(id: Long) {
        viewModelScope.launch {
            repository.deleteMoneyAllocation(id)
        }
    }

    // --- Weekly & Monthly Goals + Milestones + Month-End Porsche Review ---

    fun addGoal(title: String, periodType: String, targetNote: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.addGoal(title, periodType, targetNote)
        }
    }

    fun updateGoal(goal: GoalEntity, title: String, targetNote: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.updateGoal(goal, title, targetNote)
        }
    }

    fun toggleGoal(goal: GoalEntity) {
        viewModelScope.launch {
            val milestone = repository.toggleGoalCompleted(goal)
            if (milestone != null) {
                _activeMilestoneCelebration.value = milestone
            }
        }
    }

    fun deleteGoal(goalId: Long) {
        viewModelScope.launch {
            repository.deleteGoal(goalId)
        }
    }

    fun deleteMilestoneRecord(id: Long) {
        viewModelScope.launch {
            repository.deleteMilestoneRecord(id)
        }
    }

    fun replayMilestoneCelebration(record: MilestoneRecordEntity) {
        _activeMilestoneCelebration.value = record
    }

    fun dismissMilestoneCelebration() {
        _activeMilestoneCelebration.value = null
    }

    fun replayMonthEndReview(review: MonthEndReviewEntity) {
        _activeMonthEndFailOverlay.value = review
    }

    fun triggerManualMonthEndCheck() {
        val goalsState = uiState.value.goals
        val monthly = goalsState.monthlyGoals
        if (monthly.isEmpty()) {
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Add monthly goals first")
            return
        }
        val failed = monthly.filter { !it.isCompleted }
        if (failed.isEmpty()) {
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "All monthly goals accomplished!")
            return
        }
        viewModelScope.launch {
            val review = repository.recordManualMonthEndReview(
                monthKey = goalsState.currentMonthKey,
                completedCount = monthly.size - failed.size,
                totalCount = monthly.size,
                failedTitlesSummary = failed.joinToString(", ") { it.title }
            )
            _activeMonthEndFailOverlay.value = review
        }
    }

    fun dismissMonthEndFailOverlay() {
        _activeMonthEndFailOverlay.value = null
    }
}

private data class BaseSnapshot(
    val routineFolders: List<RoutineFolderEntity>,
    val routines: List<RoutineEntity>,
    val allTasks: List<TaskEntity>,
    val dailyEvaluations: List<DailyEvaluationEntity>,
    val weeklyRecords: List<WeeklyDayRecordEntity>,
    val missedTasks: List<MissedTaskEntity>,
    val allHistoricalRecords: List<WeeklyDayRecordEntity>
)

private data class MoneyGoalsSnapshot(
    val budget: MoneyBudgetEntity?,
    val allocations: List<MoneyAllocationEntity>,
    val allGoals: List<GoalEntity>,
    val milestones: List<MilestoneRecordEntity>,
    val monthEndReviews: List<MonthEndReviewEntity>
)

private data class WebsiteBlockerSnapshot(
    val domains: List<BlockedDomainEntity>,
    val status: WebsiteBlockerStatus
)

private data class HabitsRawSnapshot(
    val habits: List<HabitEntity>,
    val allOccurrences: List<HabitOccurrenceEntity>,
    val allPauseIntervals: List<HabitPauseIntervalEntity>,
    val timerSnap: HabitTimerSnapshot
)

private data class AlarmStatusSnapshot(
    val soundPref: AlarmSoundPreference,
    val isAlarmRinging: Boolean,
    val isPreviewPlaying: Boolean,
    val canUseFullScreenAlarm: Boolean,
    val canScheduleExactAlarms: Boolean
)
