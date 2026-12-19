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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.DailyEvaluationEntity
import com.example.ui.MonoliteUiState
import com.example.ui.components.AnimatedXpBottle
import com.example.ui.components.EvaluateDayDialog
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.styledNumbers
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

@Composable
fun BottleScreen(
    uiState: MonoliteUiState,
    onEvaluateDay: (note: String, resetCheckboxes: Boolean) -> Unit,
    onResetCheckboxes: () -> Unit,
    onDeleteEvaluation: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showEvaluateDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var pendingDeleteEvaluation by remember { mutableStateOf<DailyEvaluationEntity?>(null) }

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
                    Column {
                        Text(
                            text = styledNumbers("XP BOTTLE • ${uiState.todayDateKey}"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Daily Evaluation",
                            style = MaterialTheme.typography.headlineMedium,
                            color = PureLumen
                        )
                    }

                    Row(
                        modifier = Modifier
                            .testTag("auto_reset_schedule_pill")
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = "Auto reset schedule",
                            tint = PureLumen,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = styledNumbers("Resets 12 AM"),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText
                        )
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(26.dp))
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        val bWidth = minOf(maxWidth * 0.56f, 178.dp).coerceAtLeast(126.dp)
                        val bHeight = bWidth * 1.52f
                        AnimatedXpBottle(
                            fillFraction = uiState.bottle.fillFraction,
                            earnedXp = uiState.bottle.earnedXpToday,
                            totalXp = uiState.bottle.totalPlannedXpToday,
                            bottleWidth = bWidth,
                            bottleHeight = bHeight
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianVoid)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "RANK: ${uiState.bottle.rankTitle}",
                            style = MaterialTheme.typography.labelMedium,
                            color = PureLumen
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = uiState.bottle.rankVerdict,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MonolitePillButton(
                            text = stringResource(R.string.evaluate_day),
                            filled = true,
                            onClick = { showEvaluateDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("evaluate_day_button")
                        )
                        MonolitePillButton(
                            text = "Reset Day",
                            filled = false,
                            onClick = { showResetConfirmDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("reset_day_button")
                        )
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
                        text = "DAILY LOG",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = styledNumbers("${uiState.dailyEvaluations.size} entries"),
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverText
                    )
                }
            }

            if (uiState.dailyEvaluations.isEmpty()) {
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
                            text = stringResource(R.string.no_evaluations_yet),
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap Evaluate Day above to seal today's XP bottle into your history.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                    }
                }
            } else {
                items(
                    items = uiState.dailyEvaluations,
                    key = { it.id }
                ) { entry ->
                    DailyEvaluationCard(
                        entry = entry,
                        onDelete = { pendingDeleteEvaluation = entry }
                    )
                }
            }
        }
    }

    if (showEvaluateDialog) {
        EvaluateDayDialog(
            dateKey = uiState.todayDateKey,
            bottle = uiState.bottle,
            onDismiss = { showEvaluateDialog = false },
            onConfirm = { note, resetAfter ->
                onEvaluateDay(note, resetAfter)
                showEvaluateDialog = false
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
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
                    text = "Reset Today's Tasks?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "This clears today's standalone Daily Tasks and unchecks Routine tasks. Logged evaluations and weekly streaks stay saved.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            },
            confirmButton = {
                MonolitePillButton(
                    text = "Reset Day",
                    filled = true,
                    onClick = {
                        showResetConfirmDialog = false
                        onResetCheckboxes()
                    },
                    modifier = Modifier.testTag("confirm_reset_day_button")
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }

    pendingDeleteEvaluation?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEvaluation = null },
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
                    text = "Delete Evaluation?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Permanently remove the evaluation entry for ${target.dateKey} (${target.rankTitle})?",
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
                        pendingDeleteEvaluation = null
                        onDeleteEvaluation(target.id)
                    },
                    modifier = Modifier.testTag("confirm_delete_evaluation_button")
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteEvaluation = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }
}

@Composable
private fun DailyEvaluationCard(
    entry: DailyEvaluationEntity,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = styledNumbers(entry.dateKey),
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = entry.rankTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = PureLumen
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${entry.completionPercent}%",
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                        color = PureLumen
                    )
                    Text(
                        text = styledNumbers("${entry.earnedXp}/${entry.totalPlannedXp} XP"),
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverText
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("evaluation_delete_button_${entry.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete evaluation",
                        tint = MutedAsh,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (entry.note.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = entry.note,
                style = MaterialTheme.typography.bodyMedium,
                color = SilverText
            )
        }
    }
}
