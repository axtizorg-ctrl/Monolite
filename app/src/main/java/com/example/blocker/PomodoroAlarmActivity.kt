package com.example.blocker

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.R
import com.example.data.PomodoroAlarmPayload
import com.example.data.PomodoroAlertNotifier
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.ObsidianAtmosphere
import com.example.ui.components.formatCompactDuration
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MonoliteTheme
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen monochrome lock-screen alarm clock displayed when a Pomodoro interval ends.
 * Turns the screen on and shows over keyguard cleanly; accepting stops both alarm and ambient noise.
 */
class PomodoroAlarmActivity : ComponentActivity() {

    private var resolvedPayloadState by mutableStateOf<PomodoroAlarmPayload?>(null)
    private var observedRingingTrue = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindowFlags()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        resolvedPayloadState = PomodoroAlertNotifier.resolveAlarmPayload(this, intent)
        observedRingingTrue = PomodoroAlertNotifier.isAlarmRinging.value

        setContent {
            val livePayload by PomodoroAlertNotifier.activeAlarmPayload.collectAsStateWithLifecycle()
            val isRinging by PomodoroAlertNotifier.isAlarmRinging.collectAsStateWithLifecycle()
            val displayPayload = livePayload ?: resolvedPayloadState

            LaunchedEffect(isRinging, livePayload, resolvedPayloadState) {
                if (isRinging) {
                    observedRingingTrue = true
                }
                val dismissedAfterRinging = observedRingingTrue && !isRinging && livePayload == null
                val missingEverything = !isRinging && displayPayload == null
                if (dismissedAfterRinging || missingEverything) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    finish()
                }
            }

            BackHandler {
                // Keep lock-screen alarm visible until explicitly accepted.
            }

            MonoliteTheme {
                val active = displayPayload
                if (active != null) {
                    PomodoroLockScreenAlarmContent(
                        payload = active,
                        onAccept = { acceptAndClose(openFocus = false) },
                        onAcceptAndOpenFocus = { acceptAndClose(openFocus = true) }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureLockScreenWindowFlags()
        resolvedPayloadState = PomodoroAlertNotifier.resolveAlarmPayload(this, intent)
        if (PomodoroAlertNotifier.isAlarmRinging.value) {
            observedRingingTrue = true
        }
    }

    private fun configureLockScreenWindowFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun acceptAndClose(openFocus: Boolean) {
        PomodoroAlertNotifier.acceptAndStopAlarm(this)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (openFocus) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val km = getSystemService(KEYGUARD_SERVICE) as? KeyguardManager
                km?.requestDismissKeyguard(this, null)
            }
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS, true)
            }
            runCatching { startActivity(launch) }
        }
        finish()
    }
}

@Composable
internal fun PomodoroLockScreenAlarmContent(
    payload: PomodoroAlarmPayload,
    onAccept: () -> Unit,
    onAcceptAndOpenFocus: () -> Unit
) {
    var clockWallMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockWallMs = System.currentTimeMillis()
            val millisIntoMinute = clockWallMs % 60_000L
            delay((60_000L - millisIntoMinute).coerceAtLeast(1_000L))
        }
    }

    val formattedTime = remember(clockWallMs / 60_000L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(clockWallMs))
    }
    val formattedDate = remember(clockWallMs / 60_000L) {
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(clockWallMs))
    }

    val pulseTransition = rememberInfiniteTransition(label = "alarm_ring_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        ObsidianAtmosphere()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = formattedDate.uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    letterSpacing = 2.sp
                ),
                color = MutedAsh
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = formattedTime,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontFamily = MonoFontFamily,
                    fontSize = 60.sp,
                    fontWeight = FontWeight.Light
                ),
                color = PureLumen,
                modifier = Modifier.testTag("alarm_clock_time")
            )

            Spacer(modifier = Modifier.height(24.dp))

            Box(
                modifier = Modifier.size(124.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .scale(pulseScale)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .border(1.5.dp, PureLumen, CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(ObsidianCard)
                        .border(1.5.dp, PureLumen.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Alarm,
                        contentDescription = "Pomodoro alarm ringing",
                        tint = PureLumen,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = if (payload.isBreakFinished) {
                    stringResource(R.string.alarm_rest_complete)
                } else {
                    stringResource(R.string.alarm_focus_complete)
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    letterSpacing = 1.8.sp
                ),
                color = MutedAsh
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = payload.completedTitle,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PureLumen,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("alarm_completed_title")
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = payload.body,
                style = MaterialTheme.typography.bodyMedium,
                color = SilverText,
                textAlign = TextAlign.Center
            )

            if (payload.grantedSeconds > 0L) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, PureLumen.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "+${formatCompactDuration(payload.grantedSeconds)} STACKED",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = PureLumen
                    )
                }
            }

            if (payload.noiseWasStopped) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.VolumeOff,
                        contentDescription = null,
                        tint = SilverText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.alarm_noise_stopped),
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverText
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            MonolitePillButton(
                text = stringResource(R.string.alarm_accept),
                filled = true,
                onClick = onAccept,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("alarm_accept_button")
            )

            Spacer(modifier = Modifier.height(10.dp))

            MonolitePillButton(
                text = stringResource(R.string.alarm_accept_and_open),
                filled = false,
                onClick = onAcceptAndOpenFocus,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("alarm_open_focus_button")
            )
        }
    }
}
