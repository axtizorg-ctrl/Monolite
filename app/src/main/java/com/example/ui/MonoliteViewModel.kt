package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.blocker.MonoliteBlockerService
import com.example.data.BlockedAppEntity
import com.example.data.CycleResetHelper
import com.example.data.DailyEvaluationEntity
import com.example.data.GoalEntity
import com.example.data.MilestoneRecordEntity
import com.example.data.MissedTaskEntity
import com.example.data.MoneyAllocationEntity
import com.example.data.MoneyBudgetEntity
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.MonthEndReviewEntity
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.PomodoroPresetEntity
import com.example.data.PomodoroSessionEntity
import com.example.data.PomodoroTimerStore
import com.example.data.RoutineEntity
import com.example.data.ScreenAllowanceSnapshot
import com.example.data.ScreenAllowanceStore
import com.example.data.ScreenExchangeMode
import com.example.data.TaskEntity
import com.example.data.WeeklyDayRecordEntity
import com.example.data.WhiteNoisePlayer
import com.example.data.WhiteNoiseProfile
import com.example.data.WhiteNoiseUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Converts each task's XP into an exact percentage portion of 100%
 * (e.g. totalXp = 500, taskXp = 50 -> (50 / 500) * 100 = 10.0%)
 * and sums the completed task portions.
 */
object RingPortionCalculator {
    fun taskPortionPercent(taskXp: Int, totalXp: Int): Float {
        if (totalXp <= 0 || taskXp <= 0) return 0f
        return (taskXp.toFloat() / totalXp.toFloat()) * 100f
    }

    fun completedPercentSum(tasks: List<TaskEntity>): Float {
        val totalXp = tasks.sumOf { it.xp }
        if (totalXp <= 0) return 0f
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
    val completedCount: Int
)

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
    val personalTasksCompleted: Int = 0,
    val personalXpGained: Int = 0,
    val isToday: Boolean
)

data class StreakUiState(
    val weekKey: String = CycleResetHelper.currentWeekKey(),
    val days: List<WeeklyDayUi> = emptyList(),
    val totalWeeklyXp: Int = 0,
    val totalWeeklyTasks: Int = 0,
    val totalWeeklyFocusSeconds: Long = 0L,
    val totalWeeklyPersonalTasks: Int = 0,
    val totalWeeklyPersonalXp: Int = 0,
    val activeDaysCount: Int = 0,
    val missedTasks: List<MissedTaskEntity> = emptyList(),
    val hasAnyPersonalTasks: Boolean = false
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val iconBitmap: ImageBitmap?,
    val isBlocked: Boolean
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
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val pomodoroSessions: List<PomodoroSessionEntity> = emptyList(),
    val isAccessibilityEnabled: Boolean = false,
    val isLoadingApps: Boolean = true,
    val whiteNoise: WhiteNoiseUiState = WhiteNoiseUiState()
)

data class XpPulseEvent(
    val xpDelta: Int,
    val label: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class MoneyUiState(
    val totalAmount: Double = 0.0,
    val currencySymbol: String = "$",
    val allocations: List<MoneyAllocationEntity> = emptyList()
) {
    val allocatedTotal: Double get() = allocations.sumOf { it.amount }
    val remainingAmount: Double get() = totalAmount - allocatedTotal
    val isOverAllocated: Boolean get() = totalAmount > 0.0 && allocatedTotal > totalAmount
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
    val routines: List<RoutineProgress> = emptyList(),
    val normalTasks: List<TaskEntity> = emptyList(),
    val normalTasksEarnedXp: Int = 0,
    val normalTasksTotalXp: Int = 0,
    val normalTasksFraction: Float = 0f,
    val normalTasksPercent: Int = 0,
    val normalTasksPercentFormatted: String = "0%",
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
    private val repository = MonoliteRepository(
        context = application,
        dao = MonoliteDatabase.getInstance(application).monoliteDao()
    )
    private val allowanceStore = ScreenAllowanceStore.getInstance(application)
    private val timerStore = PomodoroTimerStore.getInstance(application)
    private val whiteNoisePlayer = WhiteNoisePlayer(application)

    private val _xpPulse = MutableStateFlow<XpPulseEvent?>(null)
    val xpPulse: StateFlow<XpPulseEvent?> = _xpPulse.asStateFlow()

    private val _activeMilestoneCelebration = MutableStateFlow<MilestoneRecordEntity?>(null)
    val activeMilestoneCelebration: StateFlow<MilestoneRecordEntity?> = _activeMilestoneCelebration.asStateFlow()

    private val _activeMonthEndFailOverlay = MutableStateFlow<MonthEndReviewEntity?>(null)
    val activeMonthEndFailOverlay: StateFlow<MonthEndReviewEntity?> = _activeMonthEndFailOverlay.asStateFlow()

    private val _pomodoroState = MutableStateFlow(timerStore.readSnapshot().uiState)
    private val _rawInstalledApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(true)
    private val _isAccessibilityEnabled = MutableStateFlow(
        MonoliteBlockerService.isAccessibilityServiceEnabled(application)
    )

    private var timerJob: Job? = null
    private val _currentWeekKey = MutableStateFlow(CycleResetHelper.currentWeekKey())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val weeklyPairFlow = _currentWeekKey.flatMapLatest { weekKey ->
        combine(
            repository.observeWeeklyRecords(weekKey),
            repository.observeMissedTasks(weekKey),
            ::Pair
        )
    }

    private val baseDataFlow = combine(
        repository.routines,
        repository.allTasks,
        repository.dailyEvaluations,
        weeklyPairFlow
    ) { routines, allTasks, evaluations, (weeklyRecords, missedTasks) ->
        BaseSnapshot(routines, allTasks, evaluations, weeklyRecords, missedTasks)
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

    private val focusDataFlow = combine(
        _pomodoroState,
        repository.pomodoroPresets,
        allowanceStore.state,
        repository.blockedApps,
        _rawInstalledApps,
        repository.pomodoroSessions,
        _isAccessibilityEnabled,
        _isLoadingApps,
        whiteNoisePlayer.state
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

        val blockedSet = blocked.map { it.packageName }.toSet()
        val mergedApps = rawApps.map { it.copy(isBlocked = blockedSet.contains(it.packageName)) }
            .sortedWith(compareByDescending<InstalledAppInfo> { it.isBlocked }.thenBy { it.appName.lowercase() })

        FocusBlockerUiState(
            pomodoro = pom,
            presets = presets,
            allowance = allowance,
            blockedApps = blocked,
            installedApps = mergedApps,
            pomodoroSessions = sessions,
            isAccessibilityEnabled = a11yEnabled,
            isLoadingApps = loadingApps,
            whiteNoise = whiteNoise
        )
    }

    val uiState: StateFlow<MonoliteUiState> = combine(
        baseDataFlow,
        focusDataFlow,
        moneyGoalsFlow
    ) { base, focusState, moneyGoals ->
        val routines = base.routines
        val allTasks = base.allTasks
        val evaluations = base.dailyEvaluations
        val weeklyRecords = base.weeklyRecords
        val missedTasks = base.missedTasks
        val tasksByRoutine = allTasks.groupBy { it.routineId }

        val routineProgressList = routines.map { routine ->
            val rTasks = tasksByRoutine[routine.id].orEmpty()
            val totalXp = rTasks.sumOf { it.xp }
            val earnedXp = rTasks.filter { it.isCompleted }.sumOf { it.xp }
            val percentSum = RingPortionCalculator.completedPercentSum(rTasks)
            val fraction = (percentSum / 100f).coerceIn(0f, 1f)
            RoutineProgress(
                routine = routine,
                tasks = rTasks,
                earnedXp = earnedXp,
                totalXp = totalXp,
                completionFraction = fraction,
                completionPercent = percentSum.roundToInt(),
                completionPercentFormatted = RingPortionCalculator.formatPercentLabel(percentSum),
                completedCount = rTasks.count { it.isCompleted }
            )
        }

        val normalTasks = tasksByRoutine[null].orEmpty()
        val normalTotalXp = normalTasks.sumOf { it.xp }
        val normalEarnedXp = normalTasks.filter { it.isCompleted }.sumOf { it.xp }
        val normalPercentSum = RingPortionCalculator.completedPercentSum(normalTasks)
        val normalFraction = (normalPercentSum / 100f).coerceIn(0f, 1f)

        val focusTasks = allTasks.filter { !it.excludeFromFocusCharts }
        val personalTasks = allTasks.filter { it.excludeFromFocusCharts }

        val totalPlannedToday = focusTasks.sumOf { it.xp }
        val earnedToday = focusTasks.filter { it.isCompleted }.sumOf { it.xp }
        val bottlePercentSum = RingPortionCalculator.completedPercentSum(focusTasks)
        val bottleFraction = (bottlePercentSum / 100f).coerceIn(0f, 1f)
        val bottlePercent = bottlePercentSum.roundToInt()
        val (rank, verdict) = rankForPercent(bottlePercent, focusTasks.isNotEmpty())

        val dayLabels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val todayIndex = CycleResetHelper.dayOfWeekIndex()
        val recordsByDay = weeklyRecords.associateBy { it.dayOfWeekIndex }

        val weeklyDays = (0..6).map { idx ->
            val record = recordsByDay[idx]
            val xp = if (idx == todayIndex) earnedToday else (record?.xpGained ?: 0)
            val tasksDone = if (idx == todayIndex) focusTasks.count { it.isCompleted } else (record?.tasksCompleted ?: 0)
            val focusSec = record?.focusSeconds ?: 0L
            val personalDone = if (idx == todayIndex) personalTasks.count { it.isCompleted } else (record?.personalTasksCompleted ?: 0)
            val personalXp = if (idx == todayIndex) personalTasks.filter { it.isCompleted }.sumOf { it.xp } else (record?.personalXpGained ?: 0)
            WeeklyDayUi(
                dayIndex = idx,
                shortLabel = dayLabels[idx],
                xpGained = xp,
                tasksCompleted = tasksDone,
                focusSeconds = focusSec,
                personalTasksCompleted = personalDone,
                personalXpGained = personalXp,
                isToday = idx == todayIndex
            )
        }

        val streakState = StreakUiState(
            weekKey = CycleResetHelper.currentWeekKey(),
            days = weeklyDays,
            totalWeeklyXp = weeklyDays.sumOf { it.xpGained },
            totalWeeklyTasks = weeklyDays.sumOf { it.tasksCompleted },
            totalWeeklyFocusSeconds = weeklyDays.sumOf { it.focusSeconds },
            totalWeeklyPersonalTasks = weeklyDays.sumOf { it.personalTasksCompleted },
            totalWeeklyPersonalXp = weeklyDays.sumOf { it.personalXpGained },
            activeDaysCount = weeklyDays.count { it.xpGained > 0 || it.tasksCompleted > 0 || it.focusSeconds > 0L },
            missedTasks = missedTasks,
            hasAnyPersonalTasks = personalTasks.isNotEmpty() || weeklyDays.any { it.personalTasksCompleted > 0 || it.personalXpGained > 0 }
        )

        val currentWeek = CycleResetHelper.currentWeekKey()
        val currentMonth = CycleResetHelper.currentMonthKey()
        val weeklyGoals = moneyGoals.allGoals.filter { it.periodType == "WEEKLY" && it.periodKey == currentWeek }
        val monthlyGoals = moneyGoals.allGoals.filter { it.periodType == "MONTHLY" && it.periodKey == currentMonth }

        MonoliteUiState(
            isLoading = false,
            routines = routineProgressList,
            normalTasks = normalTasks,
            normalTasksEarnedXp = normalEarnedXp,
            normalTasksTotalXp = normalTotalXp,
            normalTasksFraction = normalFraction,
            normalTasksPercent = normalPercentSum.roundToInt(),
            normalTasksPercentFormatted = RingPortionCalculator.formatPercentLabel(normalPercentSum),
            bottle = XpBottleState(
                earnedXpToday = earnedToday,
                totalPlannedXpToday = totalPlannedToday,
                fillFraction = bottleFraction,
                completionPercent = bottlePercent,
                completedTasksCount = focusTasks.count { it.isCompleted },
                totalTasksCount = focusTasks.size,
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
            todayDateKey = CycleResetHelper.currentDayKey()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MonoliteUiState()
    )

    init {
        PomodoroAlertNotifier.ensureChannel(application)
        viewModelScope.launch {
            repository.seedStarterDataIfNeeded()
            repository.ensureDefaultPomodoroPresetsIfNeeded()
            checkAutoResetIfNeeded()
            loadInstalledApps()
            syncTimerFromStore()
        }
        viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                checkAutoResetIfNeeded()
            }
        }
    }

    fun refreshBlockerStatus() {
        _isAccessibilityEnabled.value = MonoliteBlockerService.isAccessibilityServiceEnabled(getApplication())
        allowanceStore.refreshState()
        syncTimerFromStore()
        if (_rawInstalledApps.value.isEmpty()) {
            loadInstalledApps()
        }
    }

    fun reloadInstalledApps() {
        loadInstalledApps(forceSpinner = true)
    }

    private fun syncTimerFromStore() {
        val snap = timerStore.readSnapshot()
        if (snap.hasExpiredJustNow) {
            finishPomodoroInterval()
        } else {
            _pomodoroState.value = snap.uiState
            allowanceStore.setFocusSessionActive(snap.uiState.isRunning && !snap.uiState.isBreakPhase)
            if (snap.uiState.isRunning) {
                if (timerJob?.isActive != true) {
                    startTickerLoop()
                }
            } else {
                timerJob?.cancel()
            }
        }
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
                val resolveInfos = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                resolveInfos
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == app.packageName) return@mapNotNull null
                        val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                        val iconBitmap = runCatching {
                            info.loadIcon(pm)?.toBitmap(width = 96, height = 96)?.asImageBitmap()
                        }.getOrNull()
                        InstalledAppInfo(
                            packageName = pkg,
                            appName = label,
                            iconBitmap = iconBitmap,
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
        viewModelScope.launch {
            val outcome = repository.checkAndPerformCycleResets()
            val latestWeekKey = CycleResetHelper.currentWeekKey()
            if (_currentWeekKey.value != latestWeekKey) {
                _currentWeekKey.value = latestWeekKey
            }
            if (outcome.monthEndFailureReview != null) {
                _activeMonthEndFailOverlay.value = outcome.monthEndFailureReview
            } else if (outcome.didWeeklyReset) {
                _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Sunday 12:00 AM weekly reset")
            } else if (outcome.didDailyReset) {
                allowanceStore.lockAllImmediately()
                _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "12:00 AM reset • Normal tasks cleared")
            }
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
        val current = timerStore.readSnapshot().uiState
        if (current.isRunning) {
            pausePomodoro()
        } else {
            startPomodoro()
        }
    }

    private fun startPomodoro() {
        val snap = timerStore.readSnapshot()
        if (snap.uiState.isRunning) {
            _pomodoroState.value = snap.uiState
            if (timerJob?.isActive != true) startTickerLoop()
            return
        }
        val started = timerStore.start()
        _pomodoroState.value = started
        allowanceStore.setFocusSessionActive(!started.isBreakPhase)
        if (!started.isBreakPhase && whiteNoisePlayer.state.value.autoPlayWithTimer) {
            whiteNoisePlayer.start()
        }
        startTickerLoop()
    }

    private fun startTickerLoop() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val snap = timerStore.readSnapshot()
                if (snap.hasExpiredJustNow) {
                    finishPomodoroInterval()
                    break
                } else if (!snap.uiState.isRunning) {
                    _pomodoroState.value = snap.uiState
                    break
                } else {
                    _pomodoroState.value = snap.uiState
                }
            }
        }
    }

    private fun pausePomodoro() {
        timerJob?.cancel()
        _pomodoroState.value = timerStore.pause()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stop()
    }

    fun resetPomodoro() {
        timerJob?.cancel()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stop()
        _pomodoroState.value = timerStore.resetToIdle()
    }

    fun completeTaskViaPomodoro() {
        val snap = timerStore.readSnapshot().uiState
        val focused = snap.elapsedSeconds.coerceAtLeast(1L)
        timerJob?.cancel()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stop()
        _pomodoroState.value = timerStore.clearTaskAndResetToIdle()

        viewModelScope.launch {
            val sessionTitle = snap.linkedTaskTitle ?: "Deep Focus"
            val grantedSeconds = repository.recordPomodoroSession(
                taskId = snap.linkedTaskId,
                sessionTitle = sessionTitle,
                targetSeconds = snap.targetMinutes * 60L,
                actualFocusedSeconds = focused,
                completeTask = snap.linkedTaskId != null
            )
            val bannerMsg = if (snap.linkedTaskId != null) {
                "Task done • +${formatMinutesOrSeconds(grantedSeconds)} stacked"
            } else {
                "Focus saved • +${formatMinutesOrSeconds(grantedSeconds)} stacked"
            }
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = bannerMsg)
        }
    }

    fun skipRestToFocus() {
        timerJob?.cancel()
        allowanceStore.setFocusSessionActive(false)
        whiteNoisePlayer.stop()
        _pomodoroState.value = timerStore.resetToIdle()
    }

    private fun finishPomodoroInterval() {
        timerJob?.cancel()
        whiteNoisePlayer.stop()
        viewModelScope.launch {
            val result = PomodoroCompletionCoordinator.completeExpiredIfNeeded(getApplication())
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
                _pomodoroState.value = timerStore.readSnapshot().uiState
                allowanceStore.refreshState()
            }
        }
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
        whiteNoisePlayer.release()
        super.onCleared()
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
        _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Apps locked • Unused time returned to bank")
    }

    fun lockBlockedAppsNow() {
        allowanceStore.returnActivePassToBank()
        _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Apps locked • Unused pass returned to bank")
    }

    private fun formatMinutesOrSeconds(seconds: Long): String {
        val mins = seconds / 60L
        return if (mins >= 1L) "${mins}m" else "${seconds}s"
    }

    // --- Routines & Tasks ---

    fun createRoutine(title: String, subtitle: String, artKey: String = "mountain", onCreated: (Long) -> Unit = {}) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val id = repository.createRoutine(title, subtitle, artKey)
            onCreated(id)
        }
    }

    fun updateRoutine(routine: RoutineEntity, title: String, subtitle: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.updateRoutine(routine.copy(title = title.trim(), subtitle = subtitle.trim()))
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
        scheduledTime: String = "",
        excludeFromFocusCharts: Boolean = false
    ) {
        if (title.isBlank() || xp <= 0) return
        viewModelScope.launch {
            repository.addTask(routineId, title, xp, scheduledTime, excludeFromFocusCharts)
        }
    }

    fun updateTask(
        task: TaskEntity,
        title: String,
        xp: Int,
        scheduledTime: String = task.scheduledTime,
        excludeFromFocusCharts: Boolean = task.excludeFromFocusCharts
    ) {
        if (title.isBlank() || xp <= 0) return
        viewModelScope.launch {
            repository.updateTask(
                task.copy(
                    title = title.trim(),
                    xp = xp,
                    scheduledTime = scheduledTime.trim(),
                    excludeFromFocusCharts = excludeFromFocusCharts
                )
            )
        }
    }

    fun toggleTask(task: TaskEntity) {
        viewModelScope.launch {
            repository.toggleTask(task)
            if (!task.isCompleted) {
                _xpPulse.value = XpPulseEvent(xpDelta = task.xp, label = "+${task.xp} XP poured")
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
        val current = uiState.value
        viewModelScope.launch {
            repository.saveDailyEvaluation(
                DailyEvaluationEntity(
                    dateKey = current.todayDateKey,
                    earnedXp = current.bottle.earnedXpToday,
                    totalPlannedXp = current.bottle.totalPlannedXpToday,
                    completionPercent = current.bottle.completionPercent,
                    completedTasksCount = current.bottle.completedTasksCount,
                    totalTasksCount = current.bottle.totalTasksCount,
                    rankTitle = current.bottle.rankTitle,
                    note = note.trim(),
                    evaluatedAt = System.currentTimeMillis()
                )
            )
            if (resetCheckboxesAfter) {
                repository.resetTasksOnManualDayReset()
            }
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
        viewModelScope.launch {
            repository.saveMoneyBudget(totalAmount, currencySymbol)
            _xpPulse.value = XpPulseEvent(xpDelta = 0, label = "Total money updated")
        }
    }

    fun addMoneyAllocation(category: String, amount: Double, note: String) {
        if (category.isBlank() || amount <= 0.0) return
        viewModelScope.launch {
            repository.addMoneyAllocation(category, amount, note)
        }
    }

    fun updateMoneyAllocation(allocation: MoneyAllocationEntity, category: String, amount: Double, note: String) {
        if (category.isBlank() || amount <= 0.0) return
        viewModelScope.launch {
            repository.updateMoneyAllocation(allocation, category, amount, note)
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
    val routines: List<RoutineEntity>,
    val allTasks: List<TaskEntity>,
    val dailyEvaluations: List<DailyEvaluationEntity>,
    val weeklyRecords: List<WeeklyDayRecordEntity>,
    val missedTasks: List<MissedTaskEntity>
)

private data class MoneyGoalsSnapshot(
    val budget: MoneyBudgetEntity?,
    val allocations: List<MoneyAllocationEntity>,
    val allGoals: List<GoalEntity>,
    val milestones: List<MilestoneRecordEntity>,
    val monthEndReviews: List<MonthEndReviewEntity>
)
