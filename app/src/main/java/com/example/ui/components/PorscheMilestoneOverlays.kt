package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MilestoneRecordEntity
import com.example.data.MonthEndReviewEntity
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

@Composable
fun PorscheMilestoneDriftOverlay(
    milestone: MilestoneRecordEntity,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }

    val driftProgress = remember(milestone.id, milestone.achievedAt) { Animatable(0f) }
    val streakProgress = remember(milestone.id, milestone.achievedAt) { Animatable(0f) }
    val badgeAlpha = remember(milestone.id, milestone.achievedAt) { Animatable(0f) }

    LaunchedEffect(milestone.id, milestone.achievedAt) {
        driftProgress.snapTo(0f)
        streakProgress.snapTo(0f)
        badgeAlpha.snapTo(0f)

        driftProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1250, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(milestone.id, milestone.achievedAt) {
        streakProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1600, easing = LinearEasing)
        )
    }

    LaunchedEffect(milestone.id, milestone.achievedAt) {
        badgeAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 700, delayMillis = 360, easing = FastOutSlowInEasing)
        )
    }

    val p = driftProgress.value
    val s = streakProgress.value
    val textReveal = badgeAlpha.value

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040406))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        // Horizontal motion speed streaks + asphalt vignette
        Canvas(modifier = Modifier.fillMaxSize()) {
            val streakWidths = listOf(0.28f, 0.45f, 0.32f, 0.52f, 0.24f, 0.38f)
            val yFactors = listOf(0.22f, 0.34f, 0.48f, 0.56f, 0.67f, 0.78f)
            streakWidths.forEachIndexed { idx, wFrac ->
                val y = size.height * yFactors[idx]
                val lineLen = size.width * wFrac
                val travel = (s * 1.4f + idx * 0.17f) % 1.4f
                val startX = size.width - travel * (size.width + lineLen)
                drawLine(
                    color = PureLumen.copy(alpha = 0.08f + (idx % 3) * 0.04f),
                    start = Offset(startX, y),
                    end = Offset(startX + lineLen, y),
                    strokeWidth = if (idx % 2 == 0) 2.5f else 1.5f
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = "${milestone.periodType} GOAL ACCOMPLISHED",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 2.6.sp
                ),
                color = SilverText,
                modifier = Modifier.alpha(textReveal)
            )

            // Cinematic Porsche drift frame with "MILESTONE" emblazoned across the middle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(ObsidianCard)
                    .border(1.dp, PureLumen.copy(alpha = 0.28f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_porsche_drift_1797246452156),
                    contentDescription = "Porsche drifting milestone",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Slides from right with counter-steer drift roll settling to level
                            translationX = (1f - p) * 280f
                            rotationZ = (1f - p) * -4.5f
                            val zoom = 0.94f + 0.08f * p
                            scaleX = zoom
                            scaleY = zoom
                            alpha = (p * 1.35f).coerceIn(0f, 1f)
                        }
                )

                // Dark band gradient in center so MILESTONE stays super legible right in between
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.62f),
                                    Color.Black.copy(alpha = 0.25f)
                                )
                            )
                        )
                )

                // Expanding letter-spaced MILESTONE emblem in the middle
                val spacing = 14f - 6f * textReveal
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .graphicsLayer {
                            val pop = 0.85f + 0.15f * textReveal
                            scaleX = pop
                            scaleY = pop
                            alpha = textReveal
                        }
                ) {
                    Text(
                        text = "MILESTONE",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = spacing.sp
                        ),
                        color = PureLumen,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = milestone.periodKey,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoFontFamily,
                            letterSpacing = 2.sp
                        ),
                        color = PureLumen.copy(alpha = 0.82f)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(textReveal)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = milestone.goalTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = PureLumen,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Saved permanently to your Milestones track.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedAsh,
                    textAlign = TextAlign.Center
                )
            }

            Box(
                modifier = Modifier
                    .alpha(textReveal)
                    .clip(RoundedCornerShape(50))
                    .background(PureLumen)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 32.dp, vertical = 14.dp)
                    .testTag("dismiss_milestone_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Continue",
                    style = MaterialTheme.typography.labelLarge,
                    color = ObsidianVoid
                )
            }
        }
    }
}

@Composable
fun PorscheMonthEndFailOverlay(
    review: MonthEndReviewEntity,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }

    val animProgress = remember(review.id, review.createdAt) { Animatable(0f) }

    LaunchedEffect(review.id, review.createdAt) {
        animProgress.snapTo(0f)
        animProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1950, easing = FastOutSlowInEasing)
        )
    }

    val p = animProgress.value
    // Starts deeply zoomed into the Porsche (2.05x) and pulls back to 0.94x to frame the dark sky
    val currentScale = 2.05f - (1.11f * p)
    val questionReveal = ((p - 0.66f) / 0.34f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040406))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = "END OF MONTH REVIEW • ${review.monthKey}",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.2.sp),
                color = MutedAsh,
                modifier = Modifier.alpha(questionReveal)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF060609))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_porsche_still_1797246455807),
                    contentDescription = "Porsche month-end review",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = currentScale
                            scaleY = currentScale
                            translationY = (1f - p) * 40f + 22f * p
                        }
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.72f * questionReveal),
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.45f)
                                )
                            )
                        )
                )

                // Revealed from zoom-out in the upper negative space above the Porsche
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 22.dp, start = 16.dp, end = 16.dp)
                        .graphicsLayer {
                            alpha = questionReveal
                            translationY = (1f - questionReveal) * -18f
                        },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "good job??",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        ),
                        color = PureLumen,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(questionReveal)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Monthly Target Missed",
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen
                    )
                    Text(
                        text = "${review.completedCount} / ${review.totalCount} done",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                        color = SilverText
                    )
                }
                if (review.failedTitlesSummary.isNotBlank()) {
                    Text(
                        text = "Unfinished: ${review.failedTitlesSummary}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            }

            Box(
                modifier = Modifier
                    .alpha(questionReveal)
                    .clip(RoundedCornerShape(50))
                    .background(PureLumen)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 32.dp, vertical = 14.dp)
                    .testTag("dismiss_month_end_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Lock In Next Month",
                    style = MaterialTheme.typography.labelLarge,
                    color = ObsidianVoid
                )
            }
        }
    }
}
