package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CycleResetHelper
import com.example.data.HabitScheduleEngine
import com.example.data.RoutineFolderEntity
import com.example.data.RoutineScheduleHelper
import com.example.ui.MonoliteUiState
import com.example.ui.RoutineFolderGroupUi
import com.example.ui.RoutineProgress
import com.example.ui.components.MiniRoutineRing
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.RoutineFolderEditorDialog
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

private enum class RoutinesSubTab {
    TODAY,
    ALL
}

@Composable
fun RoutinesScreen(
    uiState: MonoliteUiState,
    onOpenRoutine: (Long) -> Unit,
    onCreateRoutineClick: (initialFolderId: Long?) -> Unit,
    onCreateFolder: (name: String, weekdaysMask: Int) -> Unit,
    onUpdateFolder: (RoutineFolderEntity, String, Int) -> Unit,
    onDeleteFolder: (Long) -> Unit,
    onOpenBottle: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSubTab by rememberSaveable { mutableStateOf(RoutinesSubTab.TODAY) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<RoutineFolderEntity?>(null) }
    val collapsedGroupKeys = remember { mutableStateMapOf<String, Boolean>() }

    val displayedGroups = if (activeSubTab == RoutinesSubTab.TODAY) {
        uiState.todayRoutineGroups
    } else {
        uiState.allRoutineGroups
    }

    val todayIndex = remember(uiState.todayDateKey) {
        CycleResetHelper.dayOfWeekIndexForDateKey(uiState.todayDateKey)
    }
    val todayFullName = RoutineScheduleHelper.FULL_DAY_LABELS.getOrElse(todayIndex) { "Today" }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                // Top Brand Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MonoliteLogoMark(modifier = Modifier.size(22.dp))
                        Text(
                            text = "MONOLITE",
                            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 2.sp),
                            color = PureLumen
                        )
                    }

                    // Live XP Bottle status pill (numbers stay in Space Grotesk)
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("header_bottle_pill")
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .clickable(onClick = onOpenBottle)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Science,
                            contentDescription = "XP Bottle",
                            tint = PureLumen,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = styledNumbers("${uiState.bottle.earnedXpToday} XP • ${uiState.bottle.completionPercent}%"),
                            style = MaterialTheme.typography.labelMedium,
                            color = PureLumen
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Column {
                    Text(
                        text = "Focus.",
                        style = MaterialTheme.typography.displayLarge,
                        color = MutedAsh
                    )
                    Text(
                        text = "Execute.",
                        style = MaterialTheme.typography.displayLarge,
                        color = SilverText
                    )
                    Text(
                        text = "Elevate.",
                        style = MaterialTheme.typography.displayLarge,
                        color = PureLumen
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Every completed task pours XP into your daily bottle.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh
                    )
                }
            }

            // Sub-tab switcher (Today vs All Routines) + New Folder button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RoutineSubTabButton(
                            label = stringResource(R.string.routines_tab_today),
                            selected = activeSubTab == RoutinesSubTab.TODAY,
                            onClick = { activeSubTab = RoutinesSubTab.TODAY },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("routines_subtab_today")
                        )
                        RoutineSubTabButton(
                            label = stringResource(R.string.routines_tab_all),
                            selected = activeSubTab == RoutinesSubTab.ALL,
                            onClick = { activeSubTab = RoutinesSubTab.ALL },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("routines_subtab_all")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .testTag("create_folder_button")
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .clickable { showCreateFolderDialog = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = "New Folder",
                            tint = PureLumen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Folder",
                            style = MaterialTheme.typography.labelLarge,
                            color = PureLumen,
                            maxLines = 1
                        )
                    }
                }
            }

            // Compact Monochrome Week Strip when viewing Today
            if (activeSubTab == RoutinesSubTab.TODAY) {
                item {
                    MonoliteWeekHeaderStrip(
                        todayDateKey = uiState.todayDateKey,
                        todayIndex = todayIndex,
                        todayFullName = todayFullName,
                        todayScheduledCount = uiState.todayRoutineGroups.sumOf { it.routines.size }
                    )
                }
            }

            if (uiState.isLoading) {
                // Keep clean while loading initial database state
            } else if (displayedGroups.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(24.dp))
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val noRoutinesAtAll = uiState.routines.isEmpty()
                        Text(
                            text = if (noRoutinesAtAll) {
                                stringResource(R.string.no_routines_yet)
                            } else {
                                "No routines scheduled for $todayFullName"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (noRoutinesAtAll) {
                                "Create a routine, organize it in folders, and assign XP to each task."
                            } else {
                                "Open All Routines to view routines scheduled for other days or update day schedules."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        if (noRoutinesAtAll) {
                            MonolitePillButton(
                                text = stringResource(R.string.new_routine),
                                filled = true,
                                onClick = { onCreateRoutineClick(null) }
                            )
                        } else {
                            MonolitePillButton(
                                text = "View All Routines",
                                filled = true,
                                onClick = { activeSubTab = RoutinesSubTab.ALL },
                                modifier = Modifier.testTag("empty_today_view_all_button")
                            )
                        }
                    }
                }
            } else {
                items(
                    items = displayedGroups,
                    key = { it.groupKey }
                ) { group ->
                    val isExpanded = collapsedGroupKeys[group.groupKey] ?: true
                    RoutineFolderSection(
                        group = group,
                        isAllTab = activeSubTab == RoutinesSubTab.ALL,
                        isExpanded = isExpanded,
                        onToggleExpand = {
                            collapsedGroupKeys[group.groupKey] = !isExpanded
                        },
                        onOpenRoutine = onOpenRoutine,
                        onEditFolder = { folder -> editingFolder = folder },
                        onAddRoutineToFolder = { folderId -> onCreateRoutineClick(folderId) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { onCreateRoutineClick(null) },
            containerColor = PureLumen,
            contentColor = ObsidianVoid,
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
                .testTag("create_routine_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                Text(
                    text = stringResource(R.string.new_routine),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

    if (showCreateFolderDialog) {
        RoutineFolderEditorDialog(
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name, weekdaysMask ->
                onCreateFolder(name, weekdaysMask)
                showCreateFolderDialog = false
            }
        )
    }

    editingFolder?.let { folder ->
        RoutineFolderEditorDialog(
            existingFolder = folder,
            onDismiss = { editingFolder = null },
            onConfirm = { name, weekdaysMask ->
                onUpdateFolder(folder, name, weekdaysMask)
                editingFolder = null
            },
            onDelete = {
                onDeleteFolder(folder.id)
                editingFolder = null
            }
        )
    }
}

@Composable
private fun RoutineSubTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else ObsidianCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) ObsidianVoid else SilverText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MonoliteWeekHeaderStrip(
    todayDateKey: String,
    todayIndex: Int,
    todayFullName: String,
    todayScheduledCount: Int
) {
    val weekStartKey = remember(todayDateKey) { CycleResetHelper.weekKeyForDateKey(todayDateKey) }
    val weekDayNumbers = remember(weekStartKey) {
        val startDay = HabitScheduleEngine.toDayNumber(weekStartKey)
        (0..6).map { offset ->
            val key = startDay?.let { HabitScheduleEngine.fromDayNumber(it + offset) }
            key?.takeLast(2)?.toIntOrNull()?.toString() ?: ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "TODAY • ${todayFullName.uppercase()}",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                    color = SilverText
                )
            }
            Text(
                text = styledNumbers("$todayScheduledCount scheduled"),
                style = MaterialTheme.typography.labelSmall,
                color = MutedAsh
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RoutineScheduleHelper.SINGLE_CHAR_DAY_LABELS.forEachIndexed { idx, letter ->
                val isToday = idx == todayIndex
                val dayNumText = weekDayNumbers.getOrElse(idx) { "" }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = letter,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) PureLumen else MutedAsh
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(if (isToday) PureLumen else ObsidianElevated)
                            .border(
                                width = 1.dp,
                                color = if (isToday) PureLumen else ObsidianBorderSubtle,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = dayNumText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isToday) ObsidianVoid else SilverText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineFolderSection(
    group: RoutineFolderGroupUi,
    isAllTab: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenRoutine: (Long) -> Unit,
    onEditFolder: (RoutineFolderEntity) -> Unit,
    onAddRoutineToFolder: (Long?) -> Unit
) {
    val folderTitle = group.folder?.name ?: stringResource(R.string.ungrouped_routines)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Collapsible folder header matching reference hierarchy in monochrome Obsidian style
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("routine_folder_header_${group.groupKey}")
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianCard.copy(alpha = 0.72f))
                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(16.dp))
                .clickable(onClick = onToggleExpand)
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse folder" else "Expand folder",
                tint = SilverText,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            if (group.folder != null) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = PureLumen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = folderTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianElevated)
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${group.routines.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = SilverText
                        )
                    }
                }

                val showScheduleHint = group.folder != null &&
                    (group.scheduleSummary != "Every day" || (isAllTab && !group.isScheduledToday))
                if (showScheduleHint) {
                    Spacer(modifier = Modifier.height(2.dp))
                    val suffix = if (isAllTab && !group.isScheduledToday) " • Off today" else ""
                    Text(
                        text = "${group.scheduleSummary}$suffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (group.folder != null) {
                IconButton(
                    onClick = { onAddRoutineToFolder(group.folder.id) },
                    modifier = Modifier.testTag("add_to_folder_button_${group.folder.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Add routine to $folderTitle",
                        tint = SilverText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { onEditFolder(group.folder) },
                    modifier = Modifier.testTag("edit_folder_button_${group.folder.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit $folderTitle folder",
                        tint = MutedAsh,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (group.routines.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianCard.copy(alpha = 0.5f))
                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                            .clickable { onAddRoutineToFolder(group.folder?.id) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "No routines in $folderTitle yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                        Text(
                            text = "+ Add",
                            style = MaterialTheme.typography.labelLarge,
                            color = PureLumen
                        )
                    }
                } else {
                    group.routines.forEachIndexed { index, progress ->
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn() + slideInVertically { (index + 1) * 16 }
                        ) {
                            RoutineOverviewCard(
                                progress = progress,
                                showScheduleBadge = isAllTab || progress.scheduleSummary != "Every day",
                                isAllTab = isAllTab,
                                onClick = { onOpenRoutine(progress.routine.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineOverviewCard(
    progress: RoutineProgress,
    showScheduleBadge: Boolean,
    isAllTab: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .testTag("routine_card_${progress.routine.id}")
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniRoutineRing(
                progressFraction = progress.completionFraction,
                photoPath = progress.routine.photoPath,
                defaultArtKey = progress.routine.defaultArtKey,
                size = 66.dp
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = progress.routine.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = PureLumen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (progress.routine.subtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = styledNumbers(progress.routine.subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = styledNumbers("${progress.earnedXp}/${progress.totalXp} XP"),
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverText
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = styledNumbers("${progress.completedCount}/${progress.tasks.size} tasks"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                }
                if (showScheduleBadge) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = progress.scheduleSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverText
                            )
                        }
                        if (isAllTab && !progress.isScheduledToday) {
                            Text(
                                text = "Not today",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${progress.completionPercent}%",
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                    color = PureLumen
                )
                Spacer(modifier = Modifier.height(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Open routine",
                    tint = SilverText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Slim monochrome XP progress track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(ObsidianElevated)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.completionFraction.coerceIn(0f, 1f))
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PureLumen)
            )
        }
    }
}

@Composable
fun MonoliteLogoMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val outer = Path().apply {
            moveTo(w * 0.5f, 0f)
            lineTo(w, h)
            lineTo(w * 0.68f, h)
            lineTo(w * 0.5f, h * 0.52f)
            lineTo(w * 0.32f, h)
            lineTo(0f, h)
            close()
        }
        drawPath(path = outer, color = PureLumen)
    }
}
