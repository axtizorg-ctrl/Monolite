package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun AnimatedXpBottle(
    fillFraction: Float,
    earnedXp: Int,
    totalXp: Int,
    modifier: Modifier = Modifier,
    bottleWidth: Dp = 178.dp,
    bottleHeight: Dp = 270.dp
) {
    val clamped = fillFraction.coerceIn(0f, 1f)
    val animatedFill by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
        label = "bottle_fill"
    )

    val bottleScale = remember { Animatable(1f) }
    var lastObservedXp by remember { mutableIntStateOf(earnedXp) }
    LaunchedEffect(earnedXp) {
        if (earnedXp == lastObservedXp) return@LaunchedEffect
        lastObservedXp = earnedXp
        bottleScale.snapTo(0.97f)
        bottleScale.animateTo(
            targetValue = 1.035f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
        )
        bottleScale.animateTo(
            targetValue = 1.0f,
            animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessLow)
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "bottle_waves")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing)
        ),
        label = "wave_phase_1"
    )
    val bubbleDrift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing)
        ),
        label = "bubble_drift"
    )

    Box(
        modifier = modifier
            .size(width = bottleWidth, height = bottleHeight)
            .graphicsLayer {
                scaleX = bottleScale.value
                scaleY = bottleScale.value
            },
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height

                    // Bottle architectural silhouette
                    val neckLeft = w * 0.36f
                    val neckRight = w * 0.64f
                    val neckTop = h * 0.05f
                    val neckBottom = h * 0.17f
                    val bodyLeft = w * 0.14f
                    val bodyRight = w * 0.86f
                    val shoulderBottom = h * 0.27f
                    val bodyBottom = h * 0.94f
                    val cornerRadius = w * 0.10f

                    val bottlePath = Path().apply {
                        moveTo(neckLeft, neckTop)
                        lineTo(neckRight, neckTop)
                        lineTo(neckRight, neckBottom)
                        cubicTo(
                            neckRight, h * 0.21f,
                            bodyRight, h * 0.21f,
                            bodyRight, shoulderBottom
                        )
                        lineTo(bodyRight, bodyBottom - cornerRadius)
                        quadraticTo(bodyRight, bodyBottom, bodyRight - cornerRadius, bodyBottom)
                        lineTo(bodyLeft + cornerRadius, bodyBottom)
                        quadraticTo(bodyLeft, bodyBottom, bodyLeft, bodyBottom - cornerRadius)
                        lineTo(bodyLeft, shoulderBottom)
                        cubicTo(
                            bodyLeft, h * 0.21f,
                            neckLeft, h * 0.21f,
                            neckLeft, neckBottom
                        )
                        close()
                    }

                    val glassFillBrush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0E0E14),
                            Color(0xFF07070A)
                        )
                    )
                    val highlightBrush = Brush.verticalGradient(
                        colors = listOf(
                            PureLumen.copy(alpha = 0.22f),
                            PureLumen.copy(alpha = 0.04f)
                        )
                    )
                    val capRect = RoundRect(
                        rect = Rect(
                            left = neckLeft - 5.dp.toPx(),
                            top = neckTop - 5.dp.toPx(),
                            right = neckRight + 5.dp.toPx(),
                            bottom = neckTop + 7.dp.toPx()
                        ),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                    val capPath = Path().apply { addRoundRect(capRect) }
                    val capStroke = Stroke(width = 1.2.dp.toPx())
                    val bottleStroke = Stroke(width = 1.8.dp.toPx())
                    val crestStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    val tickStrokeWidth = 1.2.dp.toPx()
                    val highlightTopLeft = Offset(bodyLeft + 10.dp.toPx(), shoulderBottom + 10.dp.toPx())
                    val highlightSize = androidx.compose.ui.geometry.Size(5.dp.toPx(), bodyBottom - shoulderBottom - 26.dp.toPx())
                    val highlightCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    val tickMarks = floatArrayOf(0.25f, 0.50f, 0.75f)
                    val tickStartX = bodyRight - 14.dp.toPx()
                    val tickEndX = bodyRight - 3.dp.toPx()
                    val bubbleSeeds = arrayOf(0.28f to 0.0f, 0.48f to 0.33f, 0.65f to 0.67f, 0.38f to 0.82f)
                    val backWave = Path()
                    val frontWave = Path()
                    val crestPath = Path()
                    val liquidTopExtraPx = 18.dp.toPx()
                    val minWaveAmpPx = 2.dp.toPx()
                    val normalWaveAmpPx = 6.dp.toPx()
                    val bubbleDriftAmpPx = 4.dp.toPx()
                    val bubbleMinClearPx = 8.dp.toPx()
                    val haloCenter = Offset(w * 0.5f, h * 0.58f)
                    val haloRadius = w * 0.85f
                    val backWaveColor = PureLumen.copy(alpha = 0.22f)
                    val liquidColors = listOf(
                        PureLumen.copy(alpha = 0.94f),
                        Color(0xFFD5D5DF).copy(alpha = 0.82f),
                        Color(0xFF5D5D6A).copy(alpha = 0.75f)
                    )
                    val capFillColor = Color(0xFF1B1B24)
                    val capBorderColor = PureLumen.copy(alpha = 0.65f)
                    val bottleBorderColor = PureLumen.copy(alpha = 0.55f)
                    val tickColor = PureLumen.copy(alpha = 0.35f)
                    val bubbleBaseColor = Color(0xFF0A0A0E)

                    onDrawBehind {
                        // Soft atmospheric halo behind bottle
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    PureLumen.copy(alpha = 0.08f + animatedFill * 0.10f),
                                    Color.Transparent
                                ),
                                center = haloCenter,
                                radius = haloRadius
                            ),
                            radius = haloRadius,
                            center = haloCenter
                        )

                        // Dark interior obsidian glass fill
                        drawPath(
                            path = bottlePath,
                            brush = glassFillBrush
                        )

                        // Liquid clipped inside the bottle interior
                        if (animatedFill > 0.005f) {
                            clipPath(bottlePath) {
                                val liquidTopBase = bodyBottom - (bodyBottom - shoulderBottom + liquidTopExtraPx) * animatedFill
                                val waveAmplitude = if (animatedFill >= 0.99f) minWaveAmpPx else normalWaveAmpPx

                                // Secondary back wave
                                backWave.reset()
                                backWave.moveTo(0f, h)
                                backWave.lineTo(0f, liquidTopBase)
                                val backSteps = 36
                                for (i in 0..backSteps) {
                                    val x = (i.toFloat() / backSteps) * w
                                    val y = liquidTopBase + sin(wavePhase * -1f + (i * 0.32f) + 1.2f) * (waveAmplitude * 0.7f)
                                    backWave.lineTo(x, y)
                                }
                                backWave.lineTo(w, h)
                                backWave.close()
                                drawPath(
                                    path = backWave,
                                    color = backWaveColor
                                )

                                // Primary luminous monochrome liquid & crest line
                                frontWave.reset()
                                crestPath.reset()
                                frontWave.moveTo(0f, h)
                                frontWave.lineTo(0f, liquidTopBase)
                                val frontSteps = 40
                                for (i in 0..frontSteps) {
                                    val x = (i.toFloat() / frontSteps) * w
                                    val y = liquidTopBase + sin(wavePhase + (i * 0.35f)) * waveAmplitude
                                    frontWave.lineTo(x, y)
                                    if (i == 0) crestPath.moveTo(x, y) else crestPath.lineTo(x, y)
                                }
                                frontWave.lineTo(w, h)
                                frontWave.close()
                                drawPath(
                                    path = frontWave,
                                    brush = Brush.verticalGradient(
                                        colors = liquidColors,
                                        startY = liquidTopBase,
                                        endY = bodyBottom
                                    )
                                )

                                // Bright meniscus crest line
                                drawPath(
                                    path = crestPath,
                                    color = PureLumen,
                                    style = crestStroke
                                )

                                // Rising micro-bubbles inside the XP liquid
                                val liquidHeight = (bodyBottom - liquidTopBase).coerceAtLeast(1f)
                                for (idx in bubbleSeeds.indices) {
                                    val (xFrac, offset) = bubbleSeeds[idx]
                                    val t = (bubbleDrift + offset) % 1f
                                    val bx = w * xFrac + sin((t * 4 * PI).toFloat() + idx) * bubbleDriftAmpPx
                                    val by = bodyBottom - (t * liquidHeight * 0.88f)
                                    if (by > liquidTopBase + bubbleMinClearPx) {
                                        drawCircle(
                                            color = bubbleBaseColor.copy(alpha = 0.25f * (1f - t)),
                                            radius = (2.5f + (idx % 2) * 1.4f).dp.toPx(),
                                            center = Offset(bx, by)
                                        )
                                    }
                                }
                            }
                        }

                        // Glass highlight strip on left wall
                        drawRoundRect(
                            brush = highlightBrush,
                            topLeft = highlightTopLeft,
                            size = highlightSize,
                            cornerRadius = highlightCorner
                        )

                        // Measurement tick marks along the right wall (25%, 50%, 75%)
                        for (mark in tickMarks) {
                            val y = bodyBottom - (bodyBottom - shoulderBottom) * mark
                            drawLine(
                                color = tickColor,
                                start = Offset(tickStartX, y),
                                end = Offset(tickEndX, y),
                                strokeWidth = tickStrokeWidth,
                                cap = StrokeCap.Round
                            )
                        }

                        // Bottle rim cap & crisp obsidian glass border
                        drawPath(path = capPath, color = capFillColor)
                        drawPath(
                            path = capPath,
                            color = capBorderColor,
                            style = capStroke
                        )

                        drawPath(
                            path = bottlePath,
                            color = bottleBorderColor,
                            style = bottleStroke
                        )
                    }
                }
        )

        // Floating glass readout inside subtle dark scrim pill for consistent contrast over moving waves
        Box(
            modifier = Modifier
                .padding(top = 22.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianVoid.copy(alpha = 0.74f))
                .border(1.dp, PureLumen.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val pct = (animatedFill * 100f).roundToInt()
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = MonoFontFamily,
                        fontSize = 30.sp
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
    }
}
