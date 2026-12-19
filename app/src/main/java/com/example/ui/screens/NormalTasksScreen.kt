package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.GoalEntity
import com.example.data.MilestoneRecordEntity
import com.example.data.MonthEndReviewEntity
import com.example.data.TaskEntity
import com.example.ui.MonoliteUiState
import com.example.ui.components.LuminousProgressRing
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.TaskChecklistCard
import com.example.ui.components.TaskEditorDialog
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TasksSectionTab(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    MILESTONES("Milestones")
}

@Composable
fun NormalTasksScreen(
    uiState: MonoliteUiState,
    onAddTask: (String, Int) -> Unit,
    onUpdateTask: (TaskEntity, String, Int) -> Unit,
    onToggleTask: (TaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onAddGoal: (title: String, periodType: String, targetNote: String) -> Unit,
    onUpdateGoal: (GoalEntity, title: String, targetNote: String) -> Unit,
    onToggleGoal: (GoalEntity) -> Unit,
    onDeleteGoal: (Long) -> Unit,
    onReplayMilestone: (MilestoneRecordEntity) -> Unit,
    onDeleteMilestone: (Long) -> Unit,
    onTriggerMonthEndCheck: () -> Unit,
    onReplayMonthEndReview: (MonthEndReviewEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var activeTab by rememberSaveable { mutableStateOf(TasksSectionTab.DAILY) }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var addingGoalPeriod by remember { mutableStateOf<String?>(null) }
    var editingGoal by remember { mutableStateOf<GoalEntity?>(null) }
    var pendingDeleteGoal by remember { mutableStateOf<GoalEntity?>(null) }
    var pendingDeleteMilestone by remember { mutableStateOf<MilestoneRecordEntity?>(null) }

    val completedCount = uiState.normalTasks.count { it.isCompleted }
    val milestoneCount = uiState.goals.milestones.size

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top bar with persistent visible Milestone pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = when (activeTab) {
                            TasksSectionTab.DAILY -> "NORMAL TASKS"
                            TasksSectionTab.WEEKLY -> "WEEKLY OBJECTIVES"
                            TasksSectionTab.MONTHLY -> "MONTHLY OBJECTIVES"
                            TasksSectionTab.MILESTONES -> "PORSCHE MILESTONE TRACK"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = when (activeTab) {
                            TasksSectionTab.DAILY -> "Daily Precision"
                            TasksSectionTab.WEEKLY -> "Weekly Goals"
                            TasksSectionTab.MONTHLY -> "Monthly Goals"
                            TasksSectionTab.MILESTONES -> "Milestones"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureLumen
                    )
                }

                // Always-visible Milestone counter pill
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (activeTab == TasksSectionTab.MILESTONES) PureLumen else ObsidianElevated
                        )
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                        .clickable { activeTab = TasksSectionTab.MILESTONES }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("milestone_counter_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.EmojiEvents,
                        contentDescription = "Milestones track",
                        tint = if (activeTab == TasksSectionTab.MILESTONES) ObsidianVoid else PureLumen,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "$milestoneCount",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                        color = if (activeTab == TasksSectionTab.MILESTONES) ObsidianVoid else PureLumen
                    )
                }
            }

            // Clean separated segmented switcher keeping Daily uncrowded
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TasksSectionTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) PureLumen else ObsidianCard)
                            .clickable { activeTab = tab }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                            .testTag("tasks_tab_${tab.name.lowercase(Locale.US)}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            color = if (selected) ObsidianVoid else SilverText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (activeTab) {
                TasksSectionTab.DAILY -> {
                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val isWide = maxWidth >= 560.dp
                        val compactRingSize = minOf(maxWidth * 0.56f, 210.dp).coerceAtLeast(150.dp)
                        val wideRingSize = minOf(maxHeight * 0.78f, maxWidth * 0.42f, 276.dp).coerceAtLeast(150.dp)

                        if (isWide) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    LuminousProgressRing(
                                        tasks = uiState.normalTasks,
                                        earnedXp = uiState.normalTasksEarnedXp,
                                        totalXp = uiState.normalTasksTotalXp,
                                        completedTasksCount = completedCount,
                                        totalTasksCount = uiState.normalTasks.size,
                                        ringSize = wideRingSize,
                                        ringStrokeWidth = 14.dp,
                                        showPhoto = false
                                    )
                                }

                                NormalTasksChecklistColumn(
                                    tasks = uiState.normalTasks,
                                    totalXp = uiState.normalTasksTotalXp,
                                    onToggleTask = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleTask(it)
                                    },
                                    onEditTask = { editingTask = it },
                                    onDeleteTask = onDeleteTask,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                LuminousProgressRing(
                                    tasks = uiState.normalTasks,
                                    earnedXp = uiState.normalTasksEarnedXp,
                                    totalXp = uiState.normalTasksTotalXp,
                                    completedTasksCount = completedCount,
                                    totalTasksCount = uiState.normalTasks.size,
                                    ringSize = compactRingSize,
                                    ringStrokeWidth = 12.dp,
                                    showPhoto = false
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                NormalTasksChecklistColumn(
                                    tasks = uiState.normalTasks,
                                    totalXp = uiState.normalTasksTotalXp,
                                    onToggleTask = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleTask(it)
                                    },
                                    onEditTask = { editingTask = it },
                                    onDeleteTask = onDeleteTask,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                )
                            }
                        }
                    }
                }

                TasksSectionTab.WEEKLY -> {
                    GoalsSectionList(
                        periodType = "WEEKLY",
                        periodKey = uiState.goals.currentWeekKey,
                        subtitle = "Complete even one weekly goal to unlock the drifting Porsche Milestone.",
                        goals = uiState.goals.weeklyGoals,
                        onToggleGoal = { goal ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleGoal(goal)
                        },
                        onEditGoal = { editingGoal = it },
                        onDeleteGoal = { pendingDeleteGoal = it },
                        onTriggerMonthEndCheck = null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    )
                }

                TasksSectionTab.MONTHLY -> {
                    GoalsSectionList(
                        periodType = "MONTHLY",
                        periodKey = uiState.goals.currentMonthKey,
                        subtitle = "Accomplish monthly goals before the month ends — unfinished goals trigger the month-end review.",
                        goals = uiState.goals.monthlyGoals,
                        onToggleGoal = { goal ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleGoal(goal)
                        },
                        onEditGoal = { editingGoal = it },
                        onDeleteGoal = { pendingDeleteGoal = it },
                        onTriggerMonthEndCheck = onTriggerMonthEndCheck,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    )
                }

                TasksSectionTab.MILESTONES -> {
                    MilestonesTrackList(
                        milestones = uiState.goals.milestones,
                        monthEndReviews = uiState.goals.monthEndReviews,
                        onReplayMilestone = onReplayMilestone,
                        onDeleteMilestone = { pendingDeleteMilestone = it },
                        onReplayMonthEndReview = onReplayMonthEndReview,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    )
                }
            }
        }

        if (activeTab != TasksSectionTab.MILESTONES) {
            FloatingActionButton(
                onClick = {
                    when (activeTab) {
                        TasksSectionTab.DAILY -> showAddTaskDialog = true
                        TasksSectionTab.WEEKLY -> addingGoalPeriod = "WEEKLY"
                        TasksSectionTab.MONTHLY -> addingGoalPeriod = "MONTHLY"
                        TasksSectionTab.MILESTONES -> Unit
                    }
                },
                containerColor = PureLumen,
                contentColor = ObsidianVoid,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp)
                    .testTag("add_normal_task_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                    Text(
                        text = when (activeTab) {
                            TasksSectionTab.DAILY -> stringResource(R.string.new_task)
                            TasksSectionTab.WEEKLY -> "Add Weekly Goal"
                            TasksSectionTab.MONTHLY -> "Add Monthly Goal"
                            TasksSectionTab.MILESTONES -> ""
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }

    if (showAddTaskDialog) {
        TaskEditorDialog(
            onDismiss = { showAddTaskDialog = false },
            onConfirm = { title, xp, _ ->
                onAddTask(title, xp)
                showAddTaskDialog = false
            }
        )
    }

    editingTask?.let { task ->
        TaskEditorDialog(
            existingTask = task,
            onDismiss = { editingTask = null },
            onConfirm = { title, xp, _ ->
                onUpdateTask(task, title, xp)
                editingTask = null
            }
        )
    }

    addingGoalPeriod?.let { period ->
        GoalEditorDialog(
            periodType = period,
            onDismiss = { addingGoalPeriod = null },
            onConfirm = { title, note ->
                onAddGoal(title, period, note)
                addingGoalPeriod = null
            }
        )
    }

    editingGoal?.let { target ->
        GoalEditorDialog(
            periodType = target.periodType,
            existingGoal = target,
            onDismiss = { editingGoal = null },
            onConfirm = { title, note ->
                onUpdateGoal(target, title, note)
                editingGoal = null
            }
        )
    }

    pendingDeleteGoal?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGoal = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp),
            containerColor = ObsidianCard,
            titleContentColor = PureLumen,
            textContentColor = SilverText,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "Delete Goal?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Permanently remove \"${target.title}\"?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            },
            confirmButton = {
                MonolitePillButton(
                    text = "Delete",
                    filled = true,
                    onClick = {
                        pendingDeleteGoal = null
                        onDeleteGoal(target.id)
                    },
                    modifier = Modifier.testTag("confirm_delete_goal_button")
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteGoal = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }

    pendingDeleteMilestone?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMilestone = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp),
            containerColor = ObsidianCard,
            titleContentColor = PureLumen,
            textContentColor = SilverText,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "Delete Milestone?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Permanently remove milestone record \"${target.goalTitle}\"?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            },
            confirmButton = {
                MonolitePillButton(
                    text = "Delete",
                    filled = true,
                    onClick = {
                        pendingDeleteMilestone = null
                        onDeleteMilestone(target.id)
                    },
                    modifier = Modifier.testTag("confirm_delete_milestone_button")
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteMilestone = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }
}

@Composable
private fun NormalTasksChecklistColumn(
    tasks: List<TaskEntity>,
    totalXp: Int,
    onToggleTask: (TaskEntity) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (tasks.isEmpty()) {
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
                        text = stringResource(R.string.no_tasks_yet),
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Add standalone tasks with custom XP values to power this ring.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh
                    )
                }
            }
        } else {
            items(
                items = tasks,
                key = { it.id }
            ) { task ->
                TaskChecklistCard(
                    task = task,
                    totalGroupXp = totalXp,
                    onToggle = { onToggleTask(task) },
                    onEdit = { onEditTask(task) },
                    onDelete = { onDeleteTask(task.id) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

@Composable
private fun GoalsSectionList(
    periodType: String,
    periodKey: String,
    subtitle: String,
    goals: List<GoalEntity>,
    onToggleGoal: (GoalEntity) -> Unit,
    onEditGoal: (GoalEntity) -> Unit,
    onDeleteGoal: (GoalEntity) -> Unit,
    onTriggerMonthEndCheck: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val doneCount = goals.count { it.isCompleted }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 6.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = styledNumbers(if (periodType == "WEEKLY") "WEEK • $periodKey" else "MONTH • $periodKey"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Text(
                            text = styledNumbers("$doneCount / ${goals.size} accomplished"),
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen
                        )
                    }
                    if (onTriggerMonthEndCheck != null) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                                .clickable(onClick = onTriggerMonthEndCheck)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("month_end_check_button")
                        ) {
                            Text(
                                text = "Month-End Check",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText
                )
            }
        }

        if (goals.isEmpty()) {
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
                        text = if (periodType == "WEEKLY") "No weekly goals yet" else "No monthly goals yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap the button below to add your first ${periodType.lowercase(Locale.US)} target.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh
                    )
                }
            }
        } else {
            items(items = goals, key = { it.id }) { goal ->
                GoalItemCard(
                    goal = goal,
                    onToggle = { onToggleGoal(goal) },
                    onEdit = { onEditGoal(goal) },
                    onDelete = { onDeleteGoal(goal) }
                )
            }
        }
    }
}

@Composable
private fun GoalItemCard(
    goal: GoalEntity,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (goal.isCompleted) ObsidianElevated else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (goal.isCompleted) PureLumen.copy(alpha = 0.55f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .testTag("goal_card_${goal.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (goal.isCompleted) PureLumen else ObsidianVoid)
                .border(
                    width = 1.5.dp,
                    color = if (goal.isCompleted) PureLumen else ObsidianBorder,
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (goal.isCompleted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Goal completed",
                    tint = ObsidianVoid,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = goal.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    textDecoration = if (goal.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                ),
                color = if (goal.isCompleted) SilverText else PureLumen
            )
            if (goal.targetNote.isNotBlank()) {
                Text(
                    text = goal.targetNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedAsh,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (goal.isCompleted) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "MILESTONE UNLOCKED",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = PureLumen
                )
            }
        }

        IconButton(onClick = onEdit) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "Edit goal",
                tint = SilverText,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier.testTag("goal_delete_button_${goal.id}")
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "Delete goal",
                tint = MutedAsh,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MilestonesTrackList(
    milestones: List<MilestoneRecordEntity>,
    monthEndReviews: List<MonthEndReviewEntity>,
    onReplayMilestone: (MilestoneRecordEntity) -> Unit,
    onDeleteMilestone: (MilestoneRecordEntity) -> Unit,
    onReplayMonthEndReview: (MonthEndReviewEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 6.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (milestones.isEmpty()) {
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
                        text = "No milestones recorded yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Complete even one Weekly or Monthly goal to unlock and save your first Porsche Drift Milestone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh
                    )
                }
            }
        } else {
            items(items = milestones, key = { it.id }) { record ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                        .clickable { onReplayMilestone(record) }
                        .padding(12.dp)
                        .testTag("milestone_record_${record.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_porsche_drift_1797246452156),
                        contentDescription = "Porsche milestone thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 84.dp, height = 56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "MILESTONE • ${record.periodType}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SilverText
                        )
                        Text(
                            text = record.goalTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = dateFormat.format(Date(record.achievedAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                    }
                    IconButton(onClick = { onReplayMilestone(record) }) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Replay milestone animation",
                            tint = PureLumen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { onDeleteMilestone(record) },
                        modifier = Modifier.testTag("milestone_delete_button_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete milestone record",
                            tint = MutedAsh,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (monthEndReviews.isNotEmpty()) {
            item {
                Text(
                    text = "MONTH-END ACCOUNTABILITY LOG",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(items = monthEndReviews, key = { "review_${it.id}" }) { review ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(16.dp))
                        .clickable { onReplayMonthEndReview(review) }
                        .padding(14.dp)
                        .testTag("month_end_review_${review.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${review.monthKey} • good job??",
                                style = MaterialTheme.typography.titleSmall,
                                color = PureLumen
                            )
                            Text(
                                text = styledNumbers("${review.completedCount}/${review.totalCount} done"),
                                style = MaterialTheme.typography.labelMedium,
                                color = SilverText
                            )
                        }
                        if (review.failedTitlesSummary.isNotBlank()) {
                            Text(
                                text = "Missed: ${review.failedTitlesSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedAsh
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(onClick = { onReplayMonthEndReview(review) }) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Replay month-end review",
                            tint = PureLumen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalEditorDialog(
    periodType: String,
    existingGoal: GoalEntity? = null,
    onDismiss: () -> Unit,
    onConfirm: (title: String, note: String) -> Unit
) {
    val draftKey = existingGoal?.id ?: -1L
    var title by rememberSaveable(draftKey, periodType) { mutableStateOf(existingGoal?.title ?: "") }
    var note by rememberSaveable(draftKey, periodType) { mutableStateOf(existingGoal?.targetNote ?: "") }
    val valid = title.isNotBlank()

    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = PureLumen,
        unfocusedTextColor = PureLumen,
        focusedBorderColor = PureLumen,
        unfocusedBorderColor = ObsidianBorder,
        focusedLabelColor = PureLumen,
        unfocusedLabelColor = SilverText,
        cursorColor = PureLumen,
        focusedContainerColor = ObsidianVoid,
        unfocusedContainerColor = ObsidianVoid
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = when {
                    existingGoal != null && periodType == "WEEKLY" -> "Edit Weekly Goal"
                    existingGoal != null -> "Edit Monthly Goal"
                    periodType == "WEEKLY" -> "Add Weekly Goal"
                    else -> "Add Monthly Goal"
                },
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Goal Title") },
                    placeholder = {
                        Text(
                            if (periodType == "WEEKLY") "e.g. Ship 3 builds this week"
                            else "e.g. Save $1,000 or finish course"
                        )
                    },
                    singleLine = true,
                    colors = colors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("goal_title_input")
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Success Criteria (Optional)") },
                    placeholder = { Text("What counts as done?") },
                    singleLine = true,
                    colors = colors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (existingGoal == null) "Add Goal" else "Save",
                filled = valid,
                onClick = {
                    if (valid) {
                        onConfirm(title.trim(), note.trim())
                    }
                },
                modifier = Modifier.testTag("confirm_goal_button")
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = SilverText)
            }
        }
    )
}
