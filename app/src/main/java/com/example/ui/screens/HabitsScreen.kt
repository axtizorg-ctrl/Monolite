package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.HabitEntity
import com.example.data.HabitScheduleEngine
import com.example.data.HabitScheduleType
import com.example.data.HabitType
import com.example.data.HabitXpMath
import com.example.ui.HabitCardItemUi
import com.example.ui.MonoliteUiState
import com.example.ui.components.HabitEditorDialog
import com.example.ui.components.LogManualDurationDialog
import com.example.ui.components.LogQuantityHabitDialog
import com.example.ui.components.formatCompactDuration
import com.example.ui.components.styledNumbers
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

private enum class HabitsFilterTab(val label: String) {
    TODAY("Today"),
    UPCOMING("Upcoming"),
    MISSED("Missed"),
    ALL_ACTIVE("All Active"),
    ARCHIVED("Archived")
}

@Composable
fun HabitsScreen(
    uiState: MonoliteUiState,
    onOpenHabitDetail: (Long) -> Unit,
    onCreateHabit: (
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
    ) -> Unit,
    onLogQuantityDelta: (habitId: Long, delta: Double) -> Unit,
    onSetQuantityExact: (habitId: Long, exactValue: Double) -> Unit,
    onStartTimer: (habitId: Long) -> Unit,
    onPauseTimer: () -> Unit,
    onStopAndSaveTimer: () -> Unit,
    onDiscardTimer: () -> Unit,
    onLogManualDuration: (habitId: Long, durationSeconds: Long) -> Unit,
    onTogglePaused: (HabitEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val habitsState = uiState.habits
    var activeFilter by rememberSaveable { mutableStateOf(HabitsFilterTab.TODAY) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var quantityDialogTarget by remember { mutableStateOf<HabitCardItemUi?>(null) }
    var manualTimeDialogTarget by remember { mutableStateOf<HabitCardItemUi?>(null) }

    val displayedItems = remember(habitsState, activeFilter) {
        when (activeFilter) {
            HabitsFilterTab.TODAY -> habitsState.todayItems
            HabitsFilterTab.UPCOMING -> habitsState.upcomingItems
            HabitsFilterTab.MISSED -> habitsState.missedItems
            HabitsFilterTab.ALL_ACTIVE -> habitsState.allActiveItems + habitsState.pausedItems
            HabitsFilterTab.ARCHIVED -> habitsState.archivedItems
        }
    }

    val activeTimerHabit = habitsState.activeTimerHabitId?.let { habitsState.allItemsById[it] }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // Header + Separate Habit XP Counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = styledNumbers("DEDICATED HABITS • ${uiState.todayDateKey}"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Habit Ledger",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureLumen
                    )
                }

                val activeTimerDeltaXp = remember(
                    activeTimerHabit,
                    habitsState.activeTimerElapsedSeconds
                ) {
                    val activeItem = activeTimerHabit ?: return@remember 0
                    if (activeItem.habit.habitType != HabitType.TIME.storageValue) return@remember 0
                    val liveActual = activeItem.actualToday + habitsState.activeTimerElapsedSeconds.toDouble()
                    val liveXp = HabitXpMath.computeEarnedXp(
                        liveActual,
                        activeItem.expectedToday,
                        activeItem.maxXpToday
                    )
                    (liveXp - activeItem.earnedXpToday).coerceAtLeast(0)
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("habit_separate_xp_badge")
                ) {
                    Text(
                        text = styledNumbers("+${habitsState.todayHabitXpEarned}/${habitsState.todayHabitXpTarget} H-XP"),
                        style = MaterialTheme.typography.labelLarge,
                        color = PureLumen,
                        maxLines = 1
                    )
                    Text(
                        text = styledNumbers(
                            if (activeTimerDeltaXp > 0) {
                                "+$activeTimerDeltaXp live • saved"
                            } else {
                                "Separate from Bottle"
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (activeTimerDeltaXp > 0) SilverText else MutedAsh,
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Today Overview Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "TODAY'S HABITS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = styledNumbers("${habitsState.todayCompletedCount} of ${habitsState.todayScheduledCount} targets hit"),
                        style = MaterialTheme.typography.titleSmall,
                        color = PureLumen
                    )
                }
                Text(
                    text = styledNumbers("${habitsState.totalHistoricalHabitXp} total H-XP"),
                    style = MaterialTheme.typography.labelMedium,
                    color = SilverText
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Active Time Habit Banner if running or paused stopwatch exists
            if (habitsState.activeTimerHabitId != null) {
                ActiveHabitStopwatchBanner(
                    habitTitle = activeTimerHabit?.habit?.title ?: "Timed Habit",
                    isRunning = habitsState.activeTimerIsRunning,
                    elapsedSeconds = habitsState.activeTimerElapsedSeconds,
                    onResume = { habitsState.activeTimerHabitId.let(onStartTimer) },
                    onPause = onPauseTimer,
                    onStopAndSave = onStopAndSaveTimer,
                    onDiscard = onDiscardTimer
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Filter Pills: Today (Default) | Upcoming | Missed | All Active | Archived
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HabitsFilterTab.entries.forEach { tab ->
                    val selected = activeFilter == tab
                    val count = when (tab) {
                        HabitsFilterTab.TODAY -> habitsState.todayItems.size
                        HabitsFilterTab.UPCOMING -> habitsState.upcomingItems.size
                        HabitsFilterTab.MISSED -> habitsState.missedItems.size
                        HabitsFilterTab.ALL_ACTIVE -> habitsState.allActiveItems.size + habitsState.pausedItems.size
                        HabitsFilterTab.ARCHIVED -> habitsState.archivedItems.size
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("habits_filter_${tab.name.lowercase()}")
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) PureLumen else ObsidianCard)
                            .border(
                                width = 1.dp,
                                color = if (selected) PureLumen else ObsidianBorder,
                                shape = RoundedCornerShape(50)
                            )
                            .clickable { activeFilter = tab }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = styledNumbers("${tab.label} ($count)"),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) ObsidianVoid else SilverText,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (displayedItems.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Loop,
                                contentDescription = null,
                                tint = SilverText,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = when (activeFilter) {
                                    HabitsFilterTab.TODAY -> "No habits scheduled for today"
                                    HabitsFilterTab.UPCOMING -> "No upcoming off-today habits"
                                    HabitsFilterTab.MISSED -> "Zero missed scheduled habits"
                                    HabitsFilterTab.ALL_ACTIVE -> "No active habits yet"
                                    HabitsFilterTab.ARCHIVED -> "No archived habits"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = PureLumen
                            )
                            Text(
                                text = when (activeFilter) {
                                    HabitsFilterTab.TODAY -> "Create a recurring Quantity or Timed habit here so it always lives in one permanent place regardless of routine changes."
                                    HabitsFilterTab.UPCOMING -> "Habits scheduled on future days appear here so you never forget an alternating or weekday habit."
                                    HabitsFilterTab.MISSED -> "All recent scheduled habit targets are up to date."
                                    HabitsFilterTab.ALL_ACTIVE -> "Tap + New Habit below to build your first recurring habit."
                                    HabitsFilterTab.ARCHIVED -> "Archived habits preserve their full history and XP analytics here."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedAsh
                            )
                        }
                    }
                } else {
                    items(displayedItems, key = { it.habit.id }) { item ->
                        HabitListCard(
                            item = item,
                            activeFilter = activeFilter,
                            activeTimerHabitId = habitsState.activeTimerHabitId,
                            activeTimerIsRunning = habitsState.activeTimerIsRunning,
                            activeTimerElapsedSeconds = habitsState.activeTimerElapsedSeconds,
                            onOpenDetail = { onOpenHabitDetail(item.habit.id) },
                            onPlusOne = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onLogQuantityDelta(item.habit.id, 1.0)
                            },
                            onOpenCustomQuantityLog = { quantityDialogTarget = item },
                            onStartTimer = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartTimer(item.habit.id)
                            },
                            onPauseTimer = onPauseTimer,
                            onStopAndSaveTimer = onStopAndSaveTimer,
                            onOpenManualDuration = { manualTimeDialogTarget = item },
                            onResumeHabit = { onTogglePaused(item.habit) }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateDialog = true },
            containerColor = PureLumen,
            contentColor = ObsidianVoid,
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
                .testTag("add_habit_fab")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = "Create new habit")
                Text(text = "New Habit", style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    if (showCreateDialog) {
        HabitEditorDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, desc, type, expected, unit, maxXp, sched, mask, interval, start, end ->
                onCreateHabit(title, desc, type, expected, unit, maxXp, sched, mask, interval, start, end)
                showCreateDialog = false
            }
        )
    }

    quantityDialogTarget?.let { target ->
        LogQuantityHabitDialog(
            habitTitle = target.habit.title,
            currentTotal = target.actualToday,
            targetValue = target.expectedToday,
            unitLabel = target.habit.unitLabel,
            onDismiss = { quantityDialogTarget = null },
            onAddDelta = { delta ->
                onLogQuantityDelta(target.habit.id, delta)
                quantityDialogTarget = null
            },
            onSetExactTotal = { exact ->
                onSetQuantityExact(target.habit.id, exact)
                quantityDialogTarget = null
            }
        )
    }

    manualTimeDialogTarget?.let { target ->
        LogManualDurationDialog(
            habitTitle = target.habit.title,
            onDismiss = { manualTimeDialogTarget = null },
            onConfirmSeconds = { secs ->
                onLogManualDuration(target.habit.id, secs)
                manualTimeDialogTarget = null
            }
        )
    }
}

@Composable
private fun ActiveHabitStopwatchBanner(
    habitTitle: String,
    isRunning: Boolean,
    elapsedSeconds: Long,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onStopAndSave: () -> Unit,
    onDiscard: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_habit_stopwatch_banner")
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianElevated)
            .border(1.dp, PureLumen.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRunning) "HABIT TIMER RUNNING" else "HABIT TIMER PAUSED",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Text(
                    text = habitTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = PureLumen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = formatCompactDuration(elapsedSeconds),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = PureLumen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .clickable(onClick = if (isRunning) onPause else onResume)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isRunning) "Pause habit timer" else "Resume habit timer",
                        tint = PureLumen,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isRunning) "Pause" else "Resume",
                        style = MaterialTheme.typography.labelMedium,
                        color = PureLumen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1.15f)
                    .heightIn(min = 48.dp)
                    .testTag("habit_timer_save_button")
                    .clip(RoundedCornerShape(50))
                    .background(PureLumen)
                    .clickable(onClick = onStopAndSave)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = "Save session",
                        tint = ObsidianVoid,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.labelMedium,
                        color = ObsidianVoid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .clickable(onClick = onDiscard)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Discard",
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedAsh,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HabitListCard(
    item: HabitCardItemUi,
    activeFilter: HabitsFilterTab,
    activeTimerHabitId: Long?,
    activeTimerIsRunning: Boolean,
    activeTimerElapsedSeconds: Long,
    onOpenDetail: () -> Unit,
    onPlusOne: () -> Unit,
    onOpenCustomQuantityLog: () -> Unit,
    onStartTimer: () -> Unit,
    onPauseTimer: () -> Unit,
    onStopAndSaveTimer: () -> Unit,
    onOpenManualDuration: () -> Unit,
    onResumeHabit: () -> Unit
) {
    val habit = item.habit
    val isTime = habit.habitType == HabitType.TIME.storageValue
    val isThisTimerActive = activeTimerHabitId == habit.id
    val displayActualToday = if (isTime && isThisTimerActive) {
        item.actualToday + activeTimerElapsedSeconds.toDouble()
    } else {
        item.actualToday
    }
    val displayCompletedToday = if (isTime && isThisTimerActive && item.expectedToday > 0.0) {
        item.isCompletedToday || HabitXpMath.isTargetCompleted(displayActualToday, item.expectedToday)
    } else {
        item.isCompletedToday
    }
    val displayEarnedXpToday = if (isTime && isThisTimerActive) {
        maxOf(
            item.earnedXpToday,
            HabitXpMath.computeEarnedXp(displayActualToday, item.expectedToday, item.maxXpToday)
        )
    } else {
        item.earnedXpToday
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_card_${habit.id}")
            .clip(RoundedCornerShape(20.dp))
            .background(if (displayCompletedToday) ObsidianElevated else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (displayCompletedToday) PureLumen.copy(alpha = 0.55f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onOpenDetail)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (displayCompletedToday) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(PureLumen),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Target completed",
                                tint = ObsidianVoid,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Text(
                        text = habit.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = buildString {
                        append(item.scheduleSummary)
                        if (habit.isPaused) append(" • Paused")
                        if (habit.isArchived) append(" • Archived")
                        if (activeFilter == HabitsFilterTab.UPCOMING && item.nextScheduledDateKey != null) {
                            append(" • Next ${item.nextScheduledDateKey}")
                        }
                        if (activeFilter == HabitsFilterTab.MISSED && item.missedDateKey != null) {
                            append(" • Missed ${item.missedDateKey}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianVoid)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.LocalFireDepartment,
                    contentDescription = "Habit streak",
                    tint = if (item.streak.currentStreak > 0) PureLumen else MutedAsh,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "${item.streak.currentStreak}d",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = if (item.streak.currentStreak > 0) PureLumen else SilverText
                )
            }
        }

        // Progress readout + bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val actualTxt = HabitScheduleEngine.formatValueWithUnit(displayActualToday, habit.habitType, habit.unitLabel)
            val targetTxt = HabitScheduleEngine.formatValueWithUnit(item.expectedToday, habit.habitType, habit.unitLabel)
            Text(
                text = styledNumbers("$actualTxt / $targetTxt"),
                style = MaterialTheme.typography.bodyMedium,
                color = PureLumen
            )
            Text(
                text = styledNumbers("+${displayEarnedXpToday}/${item.maxXpToday} H-XP"),
                style = MaterialTheme.typography.labelMedium,
                color = SilverText
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(ObsidianVoid)
        ) {
            val fill = if (item.expectedToday > 0.0) {
                (displayActualToday / item.expectedToday).toFloat().coerceIn(0f, 1f)
            } else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth(fill)
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PureLumen)
            )
        }

        // Action row (min 48.dp touch targets)
        if (!habit.isArchived) {
            if (habit.isPaused) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                        .clickable(onClick = onResumeHabit),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Resume Habit",
                        style = MaterialTheme.typography.labelMedium,
                        color = PureLumen
                    )
                }
            } else if (!isTime) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("habit_plus_one_${habit.id}")
                            .clip(RoundedCornerShape(12.dp))
                            .background(PureLumen)
                            .clickable(onClick = onPlusOne),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+1 ${habit.unitLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObsidianVoid,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("habit_log_custom_${habit.id}")
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianElevated)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenCustomQuantityLog),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Log Amount",
                            style = MaterialTheme.typography.labelMedium,
                            color = PureLumen
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isThisTimerActive) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("habit_timer_btn_${habit.id}")
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                                .clickable(onClick = if (activeTimerIsRunning) onPauseTimer else onStartTimer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (activeTimerIsRunning) "Pause" else "Resume",
                                style = MaterialTheme.typography.labelMedium,
                                color = PureLumen
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("habit_timer_save_${habit.id}")
                                .clip(RoundedCornerShape(12.dp))
                                .background(PureLumen)
                                .clickable(onClick = onStopAndSaveTimer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Save Time",
                                style = MaterialTheme.typography.labelMedium,
                                color = ObsidianVoid
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("habit_timer_btn_${habit.id}")
                                .clip(RoundedCornerShape(12.dp))
                            .background(PureLumen)
                            .clickable(onClick = onStartTimer),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Start habit timer",
                                    tint = ObsidianVoid,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Start Timer",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ObsidianVoid
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("habit_manual_time_btn_${habit.id}")
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenManualDuration),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AccessTime,
                                    contentDescription = "Log manual time",
                                    tint = PureLumen,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Add Manual",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PureLumen
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
