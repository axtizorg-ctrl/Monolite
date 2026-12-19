package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.TaskEntity
import com.example.ui.RingPortionCalculator
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LuminousProgressRing(
    tasks: List<TaskEntity>,
    earnedXp: Int,
    totalXp: Int,
    completedTasksCount: Int,
    totalTasksCount: Int,
    modifier: Modifier = Modifier,
    ringSize: Dp = 286.dp,
    ringStrokeWidth: Dp = 15.dp,
    showPhoto: Boolean = false,
    photoPath: String? = null,
    defaultArtKey: String = "mountain",
    onPhotoClick: (() -> Unit)? = null,
    animationTriggerKey: Any? = null
) {
    // First convert each task's XP into its exact percentage portion of 100%
    val taskPortions = remember(tasks, totalXp) {
        if (totalXp <= 0) emptyList()
        else tasks.map { task ->
            val pct = RingPortionCalculator.taskPortionPercent(task.xp, totalXp)
            Triple(task, pct / 100f, pct)
        }
    }

    val targetPercentSum = remember(tasks, totalXp) {
        RingPortionCalculator.completedPercentSum(tasks)
    }
    val clampedTarget = (targetPercentSum / 100f).coerceIn(0f, 1f)

    // Smooth arc fill animation summing each task's calculated portion
    val animatedFraction by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = tween(durationMillis = 950, easing = FastOutSlowInEasing),
        label = "ring_arc_fraction"
    )

    val animatedPercentLabel = RingPortionCalculator.formatPercentLabel(animatedFraction * 100f)

    // Pulse when progress changes after initial mount rather than bouncing unnecessarily on screen entry
    val expansionScale = remember { Animatable(1f) }
    val haloBoost = remember { Animatable(0f) }
    var hasMounted by remember { mutableStateOf(false) }
    var previousTarget by remember { mutableFloatStateOf(clampedTarget) }

    LaunchedEffect(clampedTarget, animationTriggerKey) {
        if (!hasMounted) {
            hasMounted = true
            previousTarget = clampedTarget
            return@LaunchedEffect
        }
        val increased = clampedTarget > previousTarget
        previousTarget = clampedTarget
        if (!increased && animationTriggerKey == null) return@LaunchedEffect
        expansionScale.snapTo(0.965f)
        expansionScale.animateTo(
            targetValue = 1.05f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
        )
        expansionScale.animateTo(
            targetValue = 1.0f,
            animationSpec = spring(
                dampingRatio = 0.56f,
                stiffness = Spring.StiffnessLow
            )
        )
    }

    var haloMounted by remember { mutableStateOf(false) }
    LaunchedEffect(clampedTarget) {
        if (!haloMounted) {
            haloMounted = true
            return@LaunchedEffect
        }
        haloBoost.snapTo(1f)
        haloBoost.animateTo(0f, animationSpec = tween(durationMillis = 1000))
    }

    val infiniteTransition = rememberInfiniteTransition(label = "ring_ambient")
    val ambientPulse by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.20f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ambient_glow"
    )
    val orbitalRotation = if (!showPhoto) {
        val rot by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orbital_ticks"
        )
        rot
    } else {
        0f
    }

    val bwMatrix = remember {
        ColorMatrix().apply { setToSaturation(0f) }
    }

    val innerDiameter = ringSize - (ringStrokeWidth * 2.55f)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(ringSize)
                .graphicsLayer {
                    scaleX = expansionScale.value
                    scaleY = expansionScale.value
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = ringStrokeWidth.toPx()
                val ringRadius = (size.minDimension / 2f) - strokePx * 1.1f
                val center = Offset(size.width / 2f, size.height / 2f)
                val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
                val arcSize = Size(ringRadius * 2f, ringRadius * 2f)

                // Soft atmospheric radial aura behind the ring
                val auraAlpha = (ambientPulse + haloBoost.value * 0.16f).coerceIn(0f, 0.45f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            PureLumen.copy(alpha = auraAlpha),
                            PureLumen.copy(alpha = auraAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.56f
                    ),
                    radius = size.minDimension * 0.56f,
                    center = center
                )

                // Dark obsidian bezel ring track (the signature black ring)
                drawCircle(
                    color = Color(0xFF0A0A0E),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = strokePx)
                )

                // Metallic outer and inner rim hairlines framing the black ring
                drawCircle(
                    color = Color(0xFF3A3A46).copy(alpha = 0.72f),
                    radius = ringRadius + strokePx * 0.52f,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF24242D).copy(alpha = 0.85f),
                    radius = ringRadius - strokePx * 0.52f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Subtle rotating orbital notches when no photo is shown
                if (!showPhoto) {
                    val tickRadiusOuter = ringRadius - strokePx * 0.95f
                    val tickRadiusInner = tickRadiusOuter - 6.dp.toPx()
                    for (i in 0 until 24) {
                        val angleDeg = i * 15f + orbitalRotation
                        val rad = angleDeg * (PI / 180.0)
                        val start = Offset(
                            x = center.x + (tickRadiusInner * cos(rad)).toFloat(),
                            y = center.y + (tickRadiusInner * sin(rad)).toFloat()
                        )
                        val end = Offset(
                            x = center.x + (tickRadiusOuter * cos(rad)).toFloat(),
                            y = center.y + (tickRadiusOuter * sin(rad)).toFloat()
                        )
                        drawLine(
                            color = PureLumen.copy(alpha = if (i % 6 == 0) 0.25f else 0.09f),
                            start = start,
                            end = end,
                            strokeWidth = if (i % 6 == 0) 1.5.dp.toPx() else 0.9.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                // Partition the 100% ring into each task's proportional portion!
                // First order completed slices clockwise from 12 o'clock, then remaining slices on the dark bezel
                val orderedPortions = taskPortions.sortedByDescending { it.first.isCompleted }
                val gapDeg = if (orderedPortions.size > 1) 2.2f else 0f
                var boundaryCursor = -90f

                // Draw segment divider ticks around the dark bezel for all task portions
                if (orderedPortions.size > 1) {
                    orderedPortions.forEach { (_, portionFraction, _) ->
                        val sliceSweep = 360f * portionFraction
                        val rad = boundaryCursor * (PI / 180.0)
                        val innerR = ringRadius - strokePx * 0.45f
                        val outerR = ringRadius + strokePx * 0.45f
                        drawLine(
                            color = Color(0xFF3E3E4B).copy(alpha = 0.75f),
                            start = Offset(
                                center.x + (innerR * cos(rad)).toFloat(),
                                center.y + (innerR * sin(rad)).toFloat()
                            ),
                            end = Offset(
                                center.x + (outerR * cos(rad)).toFloat(),
                                center.y + (outerR * sin(rad)).toFloat()
                            ),
                            strokeWidth = 1.4.dp.toPx()
                        )
                        boundaryCursor += sliceSweep
                    }
                }

                // Now render each completed task's proportional slice up to animatedFraction * 360f
                val maxAnimatedSweep = 360f * animatedFraction
                if (maxAnimatedSweep > 0.4f && orderedPortions.isNotEmpty()) {
                    var arcCursor = 0f
                    orderedPortions.forEach { (task, portionFraction, _) ->
                        if (task.isCompleted && arcCursor < maxAnimatedSweep) {
                            val fullSlice = 360f * portionFraction
                            val visibleSlice = minOf(fullSlice, maxAnimatedSweep - arcCursor)
                            val drawSweep = visibleSlice - gapDeg
                            if (drawSweep > 0.25f) {
                                val startDeg = -90f + arcCursor + (gapDeg * 0.5f)

                                // Wide bloom pass
                                drawArc(
                                    color = PureLumen.copy(alpha = 0.14f + haloBoost.value * 0.14f),
                                    startAngle = startDeg,
                                    sweepAngle = drawSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx * 1.95f, cap = StrokeCap.Round)
                                )
                                // Mid bloom pass
                                drawArc(
                                    color = PureLumen.copy(alpha = 0.34f + haloBoost.value * 0.16f),
                                    startAngle = startDeg,
                                    sweepAngle = drawSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx * 1.22f, cap = StrokeCap.Round)
                                )
                                // Core crisp luminous white portion slice
                                drawArc(
                                    color = PureLumen,
                                    startAngle = startDeg,
                                    sweepAngle = drawSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx * 0.66f, cap = StrokeCap.Round)
                                )
                            }

                            arcCursor += visibleSlice
                        }
                    }

                    // Smooth receding tail arc when a task is unchecked so progress visually drains back cleanly
                    val recedingTailSweep = maxAnimatedSweep - arcCursor
                    if (recedingTailSweep > 0.25f) {
                        val tailStartDeg = -90f + arcCursor + (gapDeg * 0.5f)
                        val tailDrawSweep = (recedingTailSweep - gapDeg * 0.5f).coerceAtLeast(0.25f)
                        drawArc(
                            color = PureLumen.copy(alpha = 0.16f),
                            startAngle = tailStartDeg,
                            sweepAngle = tailDrawSweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx * 1.2f, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = PureLumen.copy(alpha = 0.58f),
                            startAngle = tailStartDeg,
                            sweepAngle = tailDrawSweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx * 0.58f, cap = StrokeCap.Round)
                        )
                    }

                    // Leading luminous spark stays attached to the actual rendered arc tip
                    val renderedTipSweep = if (recedingTailSweep > 0.25f) maxAnimatedSweep else arcCursor
                    if (renderedTipSweep > 0.4f) {
                        val headAngleRad = (-90f + renderedTipSweep) * (PI / 180.0)
                        val headCenter = Offset(
                            x = center.x + (ringRadius * cos(headAngleRad)).toFloat(),
                            y = center.y + (ringRadius * sin(headAngleRad)).toFloat()
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    PureLumen.copy(alpha = 0.95f),
                                    PureLumen.copy(alpha = 0.28f),
                                    Color.Transparent
                                ),
                                center = headCenter,
                                radius = strokePx * 1.3f
                            ),
                            radius = strokePx * 1.3f,
                            center = headCenter
                        )
                    }
                }
            }

            if (showPhoto) {
                Box(
                    modifier = Modifier
                        .size(innerDiameter)
                        .clip(CircleShape)
                        .background(ObsidianVoid)
                        .then(
                            if (onPhotoClick != null) {
                                Modifier
                                    .testTag("routine_photo_circle")
                                    .clickable(onClick = onPhotoClick)
                            } else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val customFile = remember(photoPath) {
                        photoPath?.takeIf { isReadableRoutinePhotoFile(it) }?.let { File(it) }
                    }
                    if (customFile != null) {
                        val context = LocalContext.current
                        val request = remember(customFile.path, customFile.lastModified()) {
                            ImageRequest.Builder(context)
                                .data(customFile)
                                .size(640)
                                .crossfade(true)
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = "Routine photo",
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(bwMatrix),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        val defaultRes = if (defaultArtKey == "monolith") {
                            R.drawable.img_default_monolith_1797178016346
                        } else {
                            R.drawable.img_default_mountain_1797177998818
                        }
                        Image(
                            painter = painterResource(id = defaultRes),
                            contentDescription = "Routine monochrome artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Transparent,
                                        ObsidianVoid.copy(alpha = 0.84f)
                                    )
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = animatedPercentLabel,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontSize = 28.sp
                            ),
                            color = PureLumen
                        )
                        Text(
                            text = "$earnedXp / $totalXp XP",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(innerDiameter)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF121218),
                                    ObsidianVoid
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "COMPLETION",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = animatedPercentLabel,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontFamily = MonoFontFamily,
                                fontSize = 48.sp
                            ),
                            color = PureLumen
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "$earnedXp / $totalXp XP",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverText
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$completedTasksCount of $totalTasksCount tasks",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                    }
                }
            }
        }

        if (showPhoto && onPhotoClick != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("upload_photo_button")
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .clickable(onClick = onPhotoClick)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AddAPhoto,
                    contentDescription = null,
                    tint = PureLumen,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (photoPath != null) {
                        stringResource(R.string.change_photo)
                    } else {
                        stringResource(R.string.upload_photo)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = PureLumen
                )
            }
        }
    }
}

@Composable
fun MiniRoutineRing(
    progressFraction: Float,
    photoPath: String?,
    defaultArtKey: String,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp
) {
    val animatedFraction by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "mini_ring"
    )
    val bwMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 4.5.dp.toPx()
            val radius = (this.size.minDimension / 2f) - strokePx * 0.7f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val topLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2f, radius * 2f)

            drawCircle(
                color = Color(0xFF181820),
                radius = radius,
                center = center,
                style = Stroke(width = strokePx)
            )
            val sweep = 360f * animatedFraction
            if (sweep > 0.5f) {
                drawArc(
                    color = PureLumen.copy(alpha = 0.25f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx * 1.5f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = PureLumen,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx * 0.8f, cap = StrokeCap.Round)
                )
            }
        }

        Box(
            modifier = Modifier
                .size(size - 13.dp)
                .clip(CircleShape)
                .background(ObsidianVoid)
        ) {
            val customFile = remember(photoPath) {
                photoPath?.takeIf { isReadableRoutinePhotoFile(it) }?.let { File(it) }
            }
            if (customFile != null) {
                val context = LocalContext.current
                val request = remember(customFile.path, customFile.lastModified()) {
                    ImageRequest.Builder(context)
                        .data(customFile)
                        .size(200)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = ColorFilter.colorMatrix(bwMatrix),
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val defaultRes = if (defaultArtKey == "monolith") {
                    R.drawable.img_default_monolith_1797178016346
                } else {
                    R.drawable.img_default_mountain_1797177998818
                }
                Image(
                    painter = painterResource(id = defaultRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

internal fun isReadableRoutinePhotoFile(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    return runCatching {
        val file = File(path)
        file.isFile && file.length() > 0L
    }.getOrDefault(false)
}
