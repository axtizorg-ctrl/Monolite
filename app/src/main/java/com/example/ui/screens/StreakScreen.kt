package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.MissedTaskEntity
import com.example.ui.MonoliteUiState
import com.example.ui.components.WeeklyFocusHoursSmoothCurveChart
import com.example.ui.components.WeeklyXpSmoothCurveChart
import com.example.ui.components.formatCompactDuration
import com.example.ui.components.formatFocusHoursLabel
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

@Composable
fun StreakScreen(
    uiState: MonoliteUiState,
    modifier: Modifier = Modifier
) {
    val streak = uiState.streak

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = styledNumbers("WEEK OF ${streak.weekKey}"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Weekly Streak",
                            style = MaterialTheme.typography.headlineMedium,
                            color = PureLumen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = PureLumen,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Resets Mon 12 AM",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            item {
                val fontScale = LocalDensity.current.fontScale
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val useTwoByTwo = maxWidth < 380.dp || fontScale > 1.25f
                    val streakCard: @Composable (Modifier) -> Unit = { m ->
                        Column(modifier = m, horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = if (streak.currentStreakDays > 0) PureLumen else MutedAsh,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "${streak.currentStreakDays}d",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                    color = if (streak.currentStreakDays > 0) PureLumen else SilverText,
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = styledNumbers("BEST ${streak.longestStreakDays}d"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val focusHoursCard: @Composable (Modifier) -> Unit = { m ->
                        Column(modifier = m, horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Timer,
                                    contentDescription = null,
                                    tint = PureLumen,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = formatFocusHoursLabel(streak.totalWeeklyFocusSeconds),
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                    color = PureLumen,
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "FOCUS HRS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val xpCard: @Composable (Modifier) -> Unit = { m ->
                        Column(modifier = m, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${streak.totalWeeklyXp}",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                color = PureLumen,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "FOCUS XP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val doneCard: @Composable (Modifier) -> Unit = { m ->
                        Column(modifier = m, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${streak.totalWeeklyTasks}",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                color = PureLumen,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "DONE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (useTwoByTwo) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                streakCard(Modifier.weight(1f))
                                focusHoursCard(Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth()) {
                                xpCard(Modifier.weight(1f))
                                doneCard(Modifier.weight(1f))
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
                                .padding(horizontal = 10.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            streakCard(Modifier.weight(1f))
                            focusHoursCard(Modifier.weight(1f))
                            xpCard(Modifier.weight(1f))
                            doneCard(Modifier.weight(1f))
                        }
                    }
                }
            }

            item {
                // Weekly Focus Hours Curve Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("weekly_focus_hours_card")
                        .clip(RoundedCornerShape(24.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(24.dp))
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "WEEKLY FOCUS HOURS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Text(
                            text = if (streak.totalWeeklyFocusSeconds > 0L) {
                                "${formatCompactDuration(streak.totalWeeklyFocusSeconds)} total"
                            } else {
                                "Mon – Sun"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    WeeklyFocusHoursSmoothCurveChart(days = streak.days)
                }
            }

            item {
                // Smooth Weekly Focus & Study XP Curve Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("weekly_focus_xp_card")
                        .clip(RoundedCornerShape(24.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(24.dp))
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "WEEKLY FOCUS & STUDY XP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Text(
                            text = "Mon – Sun",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    WeeklyXpSmoothCurveChart(days = streak.days)
                }
            }

            item {
                // Dedicated Habit Streaks Card (100% scheduled target required per day)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("habit_streaks_card")
                        .clip(RoundedCornerShape(24.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Loop,
                                contentDescription = "Habit streaks",
                                tint = PureLumen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "HABIT STREAKS",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen
                            )
                        }
                        Text(
                            text = "100% target / scheduled day",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                    }

                    if (streak.habitStreaks.isEmpty()) {
                        Text(
                            text = "No habits yet. Create habits in the Habits tab to track per-habit streaks alongside your overall daily streak.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverText
                        )
                    } else {
                        streak.habitStreaks.forEach { hs ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = hs.habitTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PureLumen,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val dayUnit = if (hs.scheduledOccurrences == 1) "day" else "days"
                                    Text(
                                        text = styledNumbers("${hs.completionPercent}% rate • ${hs.completedOccurrences}/${hs.scheduledOccurrences} $dayUnit"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedAsh
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${hs.currentStreak}d",
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                        color = PureLumen
                                    )
                                    Text(
                                        text = styledNumbers("Best ${hs.longestStreak}d"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SilverText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                // Routine Completion Progress Summary
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("routine_streaks_card")
                        .clip(RoundedCornerShape(24.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.TaskAlt,
                                contentDescription = "Routine progress",
                                tint = PureLumen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "ROUTINE PROGRESS TODAY",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen
                            )
                        }
                        Text(
                            text = styledNumbers("${streak.routineStreaks.count { it.isCompletedToday }}/${streak.routineStreaks.size} complete"),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText
                        )
                    }

                    if (streak.routineStreaks.isEmpty()) {
                        Text(
                            text = "No active routines.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverText
                        )
                    } else {
                        streak.routineStreaks.forEach { rs ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rs.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PureLumen,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = styledNumbers("${rs.completedTasks}/${rs.totalTasks} tasks • ${rs.completionPercent}%"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedAsh
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (rs.isCompletedToday) PureLumen else ObsidianCard)
                                        .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (rs.isCompletedToday) "Done" else "${rs.completionPercent}%",
                                        style = if (rs.isCompletedToday) {
                                            MaterialTheme.typography.labelSmall
                                        } else {
                                            MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily)
                                        },
                                        color = if (rs.isCompletedToday) ObsidianVoid else SilverText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MISSED FOCUS TASKS THIS WEEK",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = styledNumbers("${streak.missedTasks.size} missed"),
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverText
                    )
                }
            }

            if (streak.missedTasks.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No missed focus tasks this week",
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Uncompleted Focus & Study tasks captured at the 12:00 AM daily reset appear here until Monday 12:00 AM.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                    }
                }
            } else {
                items(
                    items = streak.missedTasks,
                    key = { it.id }
                ) { missed ->
                    MissedTaskCard(missed = missed)
                }
            }
        }
    }
}

@Composable
private fun MissedTaskCard(missed: MissedTaskEntity) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianElevated)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Missed",
                    tint = SilverText,
                    modifier = Modifier.size(15.dp)
                )
            }
            Column {
                Text(
                    text = missed.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = PureLumen
                )
                Text(
                    text = "${missed.sourceLabel} • ${missed.dateKey}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedAsh
                )
            }
        }

        Text(
            text = "${missed.xp} XP",
            style = MaterialTheme.typography.labelMedium,
            color = SilverText
        )
    }
}
