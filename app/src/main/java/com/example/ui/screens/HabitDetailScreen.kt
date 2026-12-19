package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.HabitEntity
import com.example.data.HabitOccurrenceEntity
import com.example.data.HabitOccurrenceStatus
import com.example.data.HabitPauseIntervalEntity
import com.example.data.HabitProgressEntryEntity
import com.example.data.HabitScheduleEngine
import com.example.data.HabitScheduleType
import com.example.data.HabitTimeSessionEntity
import com.example.data.HabitType
import com.example.ui.HabitCardItemUi
import com.example.ui.components.ConfirmHabitDeleteDialog
import com.example.ui.components.HabitAnalyticsPoint
import com.example.ui.components.HabitEditorDialog
import com.example.ui.components.HabitExpectedVsActualChart
import com.example.ui.components.HabitXpTrendChart
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.formatCompactDuration
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

private enum class HabitAnalyticsRange(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly")
}

@Composable
fun HabitDetailScreen(
    item: HabitCardItemUi?,
    occurrences: List<HabitOccurrenceEntity>,
    progressEntries: List<HabitProgressEntryEntity>,
    timeSessions: List<HabitTimeSessionEntity>,
    todayDateKey: String,
    onBack: () -> Unit,
    onUpdateForwardOnly: (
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
    ) -> Unit,
    onTogglePaused: (HabitEntity) -> Unit,
    onToggleArchived: (HabitEntity) -> Unit,
    onDeletePreserveHistory: (Long) -> Unit,
    modifier: Modifier = Modifier,
    pauseIntervals: List<HabitPauseIntervalEntity> = emptyList()
) {
    if (item == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MonolitePillButton(text = "Back to Habits", onClick = onBack)
        }
        return
    }

    val habit = item.habit
    val isTime = habit.habitType == HabitType.TIME.storageValue
    var selectedRange by rememberSaveable { mutableStateOf(HabitAnalyticsRange.DAILY) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val analyticsPoints = remember(habit, occurrences, pauseIntervals, todayDateKey, selectedRange) {
        buildHabitAnalyticsPoints(habit, occurrences, pauseIntervals, todayDateKey, selectedRange)
    }

    val calendarCells = remember(habit, occurrences, pauseIntervals, todayDateKey) {
        buildRecentCalendarCells(habit, occurrences, pauseIntervals, todayDateKey, daysCount = 21)
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Responsive header bar: prevents title clipping on compact phones while keeping 48dp action targets
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            val compactHeader = maxWidth < 500.dp
            if (compactHeader) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("habit_detail_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Habits",
                                tint = PureLumen
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = habit.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = PureLumen,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.scheduleSummary} • Max ${habit.maxXp} H-XP/day",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(14.dp))
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showEditDialog = true },
                            modifier = Modifier.testTag("habit_edit_button")
                        ) {
                            Icon(imageVector = Icons.Outlined.Edit, contentDescription = "Edit habit", tint = SilverText)
                        }
                        IconButton(
                            onClick = { onTogglePaused(habit) },
                            modifier = Modifier.testTag("habit_pause_button")
                        ) {
                            Icon(
                                imageVector = if (habit.isPaused) Icons.Outlined.PlayCircle else Icons.Outlined.PauseCircle,
                                contentDescription = if (habit.isPaused) "Resume habit" else "Pause habit",
                                tint = if (habit.isPaused) PureLumen else SilverText
                            )
                        }
                        IconButton(
                            onClick = { onToggleArchived(habit) },
                            modifier = Modifier.testTag("habit_archive_button")
                        ) {
                            Icon(
                                imageVector = if (habit.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                contentDescription = if (habit.isArchived) "Restore habit" else "Archive habit",
                                tint = SilverText
                            )
                        }
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("habit_delete_button")
                        ) {
                            Icon(imageVector = Icons.Outlined.DeleteOutline, contentDescription = "Delete habit", tint = MutedAsh)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("habit_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Habits",
                            tint = PureLumen
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = habit.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = PureLumen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${item.scheduleSummary} • Max ${habit.maxXp} H-XP/day",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.testTag("habit_edit_button")
                    ) {
                        Icon(imageVector = Icons.Outlined.Edit, contentDescription = "Edit habit", tint = SilverText)
                    }
                    IconButton(
                        onClick = { onTogglePaused(habit) },
                        modifier = Modifier.testTag("habit_pause_button")
                    ) {
                        Icon(
                            imageVector = if (habit.isPaused) Icons.Outlined.PlayCircle else Icons.Outlined.PauseCircle,
                            contentDescription = if (habit.isPaused) "Resume habit" else "Pause habit",
                            tint = if (habit.isPaused) PureLumen else SilverText
                        )
                    }
                    IconButton(
                        onClick = { onToggleArchived(habit) },
                        modifier = Modifier.testTag("habit_archive_button")
                    ) {
                        Icon(
                            imageVector = if (habit.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                            contentDescription = if (habit.isArchived) "Restore habit" else "Archive habit",
                            tint = SilverText
                        )
                    }
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("habit_delete_button")
                    ) {
                        Icon(imageVector = Icons.Outlined.DeleteOutline, contentDescription = "Delete habit", tint = MutedAsh)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (habit.description.isNotBlank()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(16.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = habit.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SilverText
                        )
                    }
                }
            }

            // Metrics strip (100% completion streak rule)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    HabitMetricCol("STREAK", "${item.streak.currentStreak}d")
                    HabitMetricCol("BEST", "${item.streak.longestStreak}d")
                    HabitMetricCol("RATE", "${item.streak.completionPercent}%")
                    HabitMetricCol("H-XP TOTAL", "${item.streak.totalEarnedXp}")
                }
            }

            // Analytics Timeframe Switcher (Daily / Weekly / Monthly)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HabitAnalyticsRange.entries.forEach { range ->
                        val selected = selectedRange == range
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("habit_analytics_${range.name.lowercase()}")
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) PureLumen else ObsidianCard)
                                .clickable { selectedRange = range },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = range.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) ObsidianVoid else SilverText
                            )
                        }
                    }
                }
            }

            // Expected vs Actual Chart
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "EXPECTED VS ACTUAL (${selectedRange.label.uppercase()})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    HabitExpectedVsActualChart(
                        points = analyticsPoints,
                        isTimeHabit = isTime,
                        unitLabel = habit.unitLabel
                    )
                }
            }

            // Habit XP Trend Chart
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "HABIT XP EARNED OVER TIME",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    HabitXpTrendChart(points = analyticsPoints)
                }
            }

            // Last 21 days consistency matrix
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "21-DAY SCHEDULE LEDGER",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Text(
                            text = "${item.streak.completedOccurrences}/${item.streak.scheduledOccurrences} scheduled done",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = SilverText
                        )
                    }

                    calendarCells.chunked(7).forEach { weekRow ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            weekRow.forEach { cell ->
                                val bg = when (cell.status) {
                                    HabitOccurrenceStatus.COMPLETED -> PureLumen
                                    HabitOccurrenceStatus.PARTIAL -> ObsidianElevated
                                    HabitOccurrenceStatus.MISSED -> ObsidianVoid
                                    else -> ObsidianVoid.copy(alpha = 0.45f)
                                }
                                val borderColor = when (cell.status) {
                                    HabitOccurrenceStatus.COMPLETED -> PureLumen
                                    HabitOccurrenceStatus.PARTIAL -> PureLumen.copy(alpha = 0.65f)
                                    HabitOccurrenceStatus.MISSED -> SilverText.copy(alpha = 0.35f)
                                    else -> ObsidianBorderSubtle
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = cell.shortDay,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = MonoFontFamily,
                                            fontSize = 10.sp
                                        ),
                                        color = if (cell.status == HabitOccurrenceStatus.COMPLETED) ObsidianVoid else PureLumen
                                    )
                                    Text(
                                        text = when (cell.status) {
                                            HabitOccurrenceStatus.COMPLETED -> "100%"
                                            HabitOccurrenceStatus.PARTIAL -> "PART"
                                            HabitOccurrenceStatus.MISSED -> "MISS"
                                            HabitOccurrenceStatus.PENDING_TODAY -> "DUE"
                                            HabitOccurrenceStatus.PAUSED -> "PAUS"
                                            else -> "REST"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (cell.status == HabitOccurrenceStatus.COMPLETED) ObsidianVoid else MutedAsh,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Recent Activity Logs
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isTime) "RECENT TIME SESSIONS" else "RECENT QUANTITY LOGS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    if (isTime) {
                        if (timeSessions.isEmpty()) {
                            Text("No timer or manual sessions logged yet.", style = MaterialTheme.typography.bodySmall, color = MutedAsh)
                        } else {
                            timeSessions.take(8).forEach { s ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${s.dateKey} • ${s.source}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverText
                                    )
                                    Text(
                                        text = formatCompactDuration(s.durationSeconds),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        color = PureLumen
                                    )
                                }
                            }
                        }
                    } else {
                        if (progressEntries.isEmpty()) {
                            Text("No quantity entries logged yet.", style = MaterialTheme.typography.bodySmall, color = MutedAsh)
                        } else {
                            progressEntries.take(8).forEach { e ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (e.note.isNotBlank()) "${e.dateKey} • ${e.note}" else e.dateKey,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverText
                                    )
                                    val prefix = if (e.deltaValue >= 0.0) "+" else ""
                                    Text(
                                        text = "$prefix${HabitScheduleEngine.formatValueWithUnit(e.deltaValue, habit.habitType, habit.unitLabel)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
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

    if (showEditDialog) {
        HabitEditorDialog(
            existingHabit = habit,
            onDismiss = { showEditDialog = false },
            onConfirm = { title, desc, _, expected, unit, maxXp, sched, mask, interval, start, end ->
                onUpdateForwardOnly(habit, title, desc, expected, unit, maxXp, sched, mask, interval, start, end)
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm) {
        ConfirmHabitDeleteDialog(
            habitTitle = habit.title,
            onDismiss = { showDeleteConfirm = false },
            onArchiveInstead = {
                showDeleteConfirm = false
                if (!habit.isArchived) onToggleArchived(habit)
                onBack()
            },
            onConfirmDeletePreserveHistory = {
                showDeleteConfirm = false
                onDeletePreserveHistory(habit.id)
                onBack()
            }
        )
    }
}

@Composable
private fun HabitMetricCol(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MutedAsh)
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
            color = PureLumen
        )
    }
}

internal data class CalendarDayCell(
    val dateKey: String,
    val shortDay: String,
    val status: HabitOccurrenceStatus
)

internal fun buildRecentCalendarCells(
    habit: HabitEntity,
    occurrences: List<HabitOccurrenceEntity>,
    pauseIntervals: List<HabitPauseIntervalEntity> = emptyList(),
    todayDateKey: String,
    daysCount: Int
): List<CalendarDayCell> {
    val occByDate = occurrences.associateBy { it.dateKey }
    val todayDay = HabitScheduleEngine.toDayNumber(todayDateKey) ?: return emptyList()
    return ((todayDay - (daysCount - 1))..todayDay).map { dayNum ->
        val key = HabitScheduleEngine.fromDayNumber(dayNum)
        val occ = occByDate[key]
        val wasSched = HabitScheduleEngine.wasOriginallyScheduledOn(habit, key, pauseIntervals)
        val matchesRule = HabitScheduleEngine.matchesRuleWithinBounds(habit, key)
        val isPausedOnDay = HabitScheduleEngine.isDateInPauseInterval(habit, pauseIntervals, key)
        val status = when {
            occ?.isCompleted == true -> HabitOccurrenceStatus.COMPLETED
            occ != null && occ.actualValue > 0.0 -> HabitOccurrenceStatus.PARTIAL
            matchesRule && isPausedOnDay -> HabitOccurrenceStatus.PAUSED
            !wasSched -> HabitOccurrenceStatus.UNSCHEDULED
            key == todayDateKey -> HabitOccurrenceStatus.PENDING_TODAY
            dayNum < todayDay -> HabitOccurrenceStatus.MISSED
            else -> HabitOccurrenceStatus.UNSCHEDULED
        }
        CalendarDayCell(
            dateKey = key,
            shortDay = key.takeLast(2),
            status = status
        )
    }
}

private fun buildHabitAnalyticsPoints(
    habit: HabitEntity,
    occurrences: List<HabitOccurrenceEntity>,
    pauseIntervals: List<HabitPauseIntervalEntity>,
    todayDateKey: String,
    range: HabitAnalyticsRange
): List<HabitAnalyticsPoint> {
    val occByDate = occurrences.associateBy { it.dateKey }
    val todayDay = HabitScheduleEngine.toDayNumber(todayDateKey) ?: return emptyList()

    return when (range) {
        HabitAnalyticsRange.DAILY -> {
            (6 downTo 0).map { offset ->
                val day = todayDay - offset
                val key = HabitScheduleEngine.fromDayNumber(day)
                val occ = occByDate[key]
                val expected = when {
                    occ != null -> occ.expectedValueSnapshot
                    HabitScheduleEngine.wasOriginallyScheduledOn(habit, key, pauseIntervals) -> habit.expectedValue
                    else -> 0.0
                }
                val maxXp = occ?.maxXpSnapshot ?: if (expected > 0.0) habit.maxXp else 0
                HabitAnalyticsPoint(
                    label = key.takeLast(5),
                    actualValue = occ?.actualValue ?: 0.0,
                    expectedValue = expected,
                    earnedXp = occ?.earnedXp ?: 0,
                    maxXp = maxXp,
                    isCurrent = offset == 0
                )
            }
        }
        HabitAnalyticsRange.WEEKLY -> {
            (3 downTo 0).map { weekOffset ->
                val endDay = todayDay - weekOffset * 7L
                val startDay = endDay - 6L
                var sumActual = 0.0
                var sumExpected = 0.0
                var sumEarnedXp = 0
                var sumMaxXp = 0
                for (d in startDay..endDay) {
                    val key = HabitScheduleEngine.fromDayNumber(d)
                    val occ = occByDate[key]
                    if (occ != null) {
                        sumActual += occ.actualValue
                        sumExpected += occ.expectedValueSnapshot
                        sumEarnedXp += occ.earnedXp
                        sumMaxXp += occ.maxXpSnapshot
                    } else if (HabitScheduleEngine.wasOriginallyScheduledOn(habit, key, pauseIntervals)) {
                        sumExpected += habit.expectedValue
                        sumMaxXp += habit.maxXp
                    }
                }
                HabitAnalyticsPoint(
                    label = if (weekOffset == 0) "This Wk" else "-${weekOffset}w",
                    actualValue = sumActual,
                    expectedValue = sumExpected,
                    earnedXp = sumEarnedXp,
                    maxXp = sumMaxXp,
                    isCurrent = weekOffset == 0
                )
            }
        }
        HabitAnalyticsRange.MONTHLY -> {
            (2 downTo 0).map { monthOffset ->
                val endDay = todayDay - monthOffset * 30L
                val startDay = endDay - 29L
                var sumActual = 0.0
                var sumExpected = 0.0
                var sumEarnedXp = 0
                var sumMaxXp = 0
                for (d in startDay..endDay) {
                    val key = HabitScheduleEngine.fromDayNumber(d)
                    val occ = occByDate[key]
                    if (occ != null) {
                        sumActual += occ.actualValue
                        sumExpected += occ.expectedValueSnapshot
                        sumEarnedXp += occ.earnedXp
                        sumMaxXp += occ.maxXpSnapshot
                    } else if (HabitScheduleEngine.wasOriginallyScheduledOn(habit, key, pauseIntervals)) {
                        sumExpected += habit.expectedValue
                        sumMaxXp += habit.maxXp
                    }
                }
                HabitAnalyticsPoint(
                    label = if (monthOffset == 0) "30d Now" else "-${monthOffset * 30}d",
                    actualValue = sumActual,
                    expectedValue = sumExpected,
                    earnedXp = sumEarnedXp,
                    maxXp = sumMaxXp,
                    isCurrent = monthOffset == 0
                )
            }
        }
    }
}
