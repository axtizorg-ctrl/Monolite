package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.MonoliteUiState
import com.example.ui.RoutineProgress
import com.example.ui.components.MiniRoutineRing
import com.example.ui.components.MonolitePillButton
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
fun RoutinesScreen(
    uiState: MonoliteUiState,
    onOpenRoutine: (Long) -> Unit,
    onCreateRoutineClick: () -> Unit,
    onOpenBottle: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                // Top Brand Header inspired by the reference editorial bar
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

                    // Live XP Bottle status pill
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
                            text = "${uiState.bottle.earnedXpToday} XP • ${uiState.bottle.completionPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = PureLumen
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                // Layered grey-to-white display header echoing reference image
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
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (uiState.routines.isEmpty() && !uiState.isLoading) {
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
                        Text(
                            text = stringResource(R.string.no_routines_yet),
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Create a routine, upload a monochrome cover photo, and assign XP to each task.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        MonolitePillButton(
                            text = stringResource(R.string.new_routine),
                            filled = true,
                            onClick = onCreateRoutineClick
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = uiState.routines,
                    key = { _, item -> item.routine.id }
                ) { index, progress ->
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn() + slideInVertically { (index + 1) * 20 }
                    ) {
                        RoutineOverviewCard(
                            progress = progress,
                            onClick = { onOpenRoutine(progress.routine.id) }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onCreateRoutineClick,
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
}

@Composable
private fun RoutineOverviewCard(
    progress: RoutineProgress,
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
                        text = progress.routine.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${progress.earnedXp}/${progress.totalXp} XP",
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverText
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = "${progress.completedCount}/${progress.tasks.size} tasks",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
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
