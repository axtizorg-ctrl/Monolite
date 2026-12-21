package com.example.blocker

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.ScreenAllowanceStore
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.ObsidianAtmosphere
import com.example.ui.components.formatCompactDuration
import com.example.ui.screens.computeSpendSliderSeconds
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MonoliteTheme
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class BlockShieldActivity : ComponentActivity() {
    companion object {
        const val EXTRA_BLOCKED_APP_NAME = "extra_blocked_app_name"
        const val EXTRA_BLOCKED_PACKAGE = "extra_blocked_package"
        const val EXTRA_OPEN_FOCUS = "extra_open_focus"
        const val EXTRA_IS_WEBSITE = "extra_is_website"
        const val EXTRA_BROWSER_PACKAGE = "extra_browser_package"
    }

    private var blockedAppNameState by mutableStateOf("This App")
    private var blockedPackageState by mutableStateOf<String?>(null)
    private var isWebsiteState by mutableStateOf(false)
    private var browserPackageState by mutableStateOf<String?>(null)
    private val spendInFlight = AtomicBoolean(false)
    private var isSpendingState by mutableStateOf(false)
    private var spendErrorState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        blockedAppNameState = intent.getStringExtra(EXTRA_BLOCKED_APP_NAME) ?: "This App"
        blockedPackageState = intent.getStringExtra(EXTRA_BLOCKED_PACKAGE)
        isWebsiteState = intent.getBooleanExtra(EXTRA_IS_WEBSITE, false)
        browserPackageState = intent.getStringExtra(EXTRA_BROWSER_PACKAGE)
        val allowanceStore = ScreenAllowanceStore.getInstance(this)
        allowanceStore.refreshState()
        syncPomodoroAndAllowance(allowanceStore)

        setContent {
            val allowance by allowanceStore.state.collectAsStateWithLifecycle()
            val blockedAppName = blockedAppNameState
            val bankedSeconds = allowance.bankedVaultSeconds.coerceAtLeast(0L)
            val bankedMins = (bankedSeconds / 60L).toInt()
            val hasRemainderSeconds = (bankedSeconds % 60L) > 0L

            var selectedSpendSecs by remember(bankedSeconds) {
                mutableLongStateOf(
                    when {
                        bankedSeconds <= 0L -> 0L
                        bankedMins > 0 -> (bankedMins.coerceAtMost(5) * 60L).coerceAtMost(bankedSeconds)
                        else -> bankedSeconds
                    }
                )
            }

            LaunchedEffect(bankedSeconds) {
                selectedSpendSecs = when {
                    bankedSeconds <= 0L -> 0L
                    selectedSpendSecs in 1L..bankedSeconds -> selectedSpendSecs
                    bankedMins > 0 -> (bankedMins.coerceAtMost(5) * 60L).coerceAtMost(bankedSeconds)
                    else -> bankedSeconds
                }
            }

            BackHandler {
                closeBlockedTarget()
            }

            MonoliteTheme {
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
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(ObsidianCard)
                                .border(1.5.dp, PureLumen.copy(alpha = 0.65f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = "App locked",
                                tint = PureLumen,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Text(
                            text = if (isWebsiteState) "WEBSITE SHIELD" else "ASCENT GATE SHIELD",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "$blockedAppName is locked",
                            style = MaterialTheme.typography.headlineMedium,
                            color = PureLumen,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        val spendError = spendErrorState
                        if (spendError != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, PureLumen.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("shield_spend_error_banner")
                            ) {
                                Text(
                                    text = spendError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PureLumen,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        if (!allowance.isFocusSessionActive && bankedSeconds > 0L) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, PureLumen.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "STACKED SCREENTIME BANK",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedAsh
                                    )
                                    Text(
                                        text = formatCompactDuration(bankedSeconds),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = PureLumen
                                    )
                                }

                                if (bankedMins >= 1) {
                                    Text(
                                        text = "Select how much stacked time to spend on $blockedAppName:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverText
                                    )

                                    val quickOptionsSecs = remember(bankedSeconds) {
                                        val presets = if (bankedMins <= 4 && !hasRemainderSeconds) {
                                            (1..bankedMins).map { it * 60L }
                                        } else {
                                            listOf(1, 5, 10, 15, 30)
                                                .map { it * 60L }
                                                .filter { it < bankedSeconds }
                                                .takeLast(3) + bankedSeconds
                                        }
                                        presets.distinct()
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        quickOptionsSecs.forEach { optionSecs ->
                                            val sel = selectedSpendSecs == optionSecs
                                            val isAll = optionSecs == bankedSeconds
                                            val chipLabel = when {
                                                isAll && hasRemainderSeconds -> "All (${formatCompactDuration(bankedSeconds)})"
                                                isAll && bankedMins > 4 -> "All (${bankedMins}m)"
                                                else -> "${(optionSecs / 60L).toInt()}m"
                                            }
                                            val chipTag = if (isAll && hasRemainderSeconds) {
                                                "shield_quick_all"
                                            } else {
                                                "shield_quick_min_${(optionSecs / 60L).toInt()}"
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(if (isAll && hasRemainderSeconds) 1.35f else 1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag(chipTag)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (sel) PureLumen else ObsidianCard)
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (sel) PureLumen else ObsidianBorder,
                                                        shape = RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { selectedSpendSecs = optionSecs }
                                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = chipLabel,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                                    color = if (sel) ObsidianVoid else PureLumen,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    if (bankedMins > 1) {
                                        val sliderValueSeconds = selectedSpendSecs.coerceIn(60L, bankedSeconds)
                                        val sliderSteps = if (bankedMins in 2..120 && !hasRemainderSeconds) bankedMins - 2 else 0
                                        Slider(
                                            value = sliderValueSeconds.toFloat(),
                                            onValueChange = { raw ->
                                                selectedSpendSecs = computeSpendSliderSeconds(raw, bankedSeconds)
                                            },
                                            valueRange = 60f..bankedSeconds.toFloat(),
                                            steps = sliderSteps,
                                            colors = SliderDefaults.colors(
                                                thumbColor = PureLumen,
                                                activeTrackColor = PureLumen,
                                                inactiveTrackColor = ObsidianBorder
                                            ),
                                            modifier = Modifier.testTag("shield_minutes_slider")
                                        )
                                    }

                                    val safeSpendSecs = selectedSpendSecs.coerceIn(1L, bankedSeconds)
                                    val remainingAfterSecs = (bankedSeconds - safeSpendSecs).coerceAtLeast(0L)
                                    Text(
                                        text = "Spending ${formatCompactDuration(safeSpendSecs)} • ${formatCompactDuration(remainingAfterSecs)} stays stacked",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = MutedAsh
                                    )

                                    MonolitePillButton(
                                        text = if (isSpendingState) {
                                            "Unlocking $blockedAppName..."
                                        } else {
                                            "Spend ${formatCompactDuration(safeSpendSecs)} on $blockedAppName"
                                        },
                                        filled = true,
                                        enabled = !isSpendingState,
                                        onClick = {
                                            attemptSpendFromBank(allowanceStore, safeSpendSecs)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("shield_spend_confirm_button")
                                    )
                                } else {
                                    Text(
                                        text = "Select how many stacked seconds to spend on $blockedAppName:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverText
                                    )

                                    val secOptions = remember(bankedSeconds) {
                                        (listOf(15L, 30L).filter { it < bankedSeconds } + bankedSeconds).distinct()
                                    }

                                    if (secOptions.size > 1) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            secOptions.forEach { secs ->
                                                val sel = selectedSpendSecs == secs
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(if (sel) PureLumen else ObsidianCard)
                                                        .border(
                                                            width = 1.dp,
                                                            color = if (sel) PureLumen else ObsidianBorder,
                                                            shape = RoundedCornerShape(12.dp)
                                                        )
                                                        .clickable { selectedSpendSecs = secs }
                                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${secs}s",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                                        color = if (sel) ObsidianVoid else PureLumen
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (bankedSeconds > 5L) {
                                        Slider(
                                            value = selectedSpendSecs.coerceIn(1L, bankedSeconds).toFloat(),
                                            onValueChange = { selectedSpendSecs = it.roundToInt().toLong().coerceIn(1L, bankedSeconds) },
                                            valueRange = 1f..bankedSeconds.toFloat(),
                                            colors = SliderDefaults.colors(
                                                thumbColor = PureLumen,
                                                activeTrackColor = PureLumen,
                                                inactiveTrackColor = ObsidianBorder
                                            )
                                        )
                                    }

                                    val chosenSecs = selectedSpendSecs.coerceIn(1L, bankedSeconds)
                                    MonolitePillButton(
                                        text = if (isSpendingState) {
                                            "Unlocking $blockedAppName..."
                                        } else {
                                            "Spend ${chosenSecs}s on $blockedAppName"
                                        },
                                        filled = true,
                                        enabled = !isSpendingState,
                                        onClick = {
                                            attemptSpendFromBank(allowanceStore, chosenSecs)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("shield_spend_seconds_button")
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(20.dp))
                                    .padding(18.dp)
                            ) {
                                Text(
                                    text = if (allowance.isFocusSessionActive) {
                                        "Focus session active — distracting apps stay strictly locked until your focus timer ends."
                                    } else {
                                        "No stacked screentime left. Complete a focus sprint on the Pomodoro page to earn time (${allowance.ratioSummaryLabel})."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverText,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        MonolitePillButton(
                            text = "Open Pomodoro Focus",
                            filled = bankedSeconds <= 0L || allowance.isFocusSessionActive,
                            onClick = {
                                val launch = Intent(this@BlockShieldActivity, MainActivity::class.java).apply {
                                    addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    )
                                    putExtra(EXTRA_OPEN_FOCUS, true)
                                }
                                runCatching { startActivity(launch) }
                                    .onFailure { err ->
                                        Log.w("BlockShieldActivity", "Failed to open MainActivity focus screen", err)
                                    }
                                finish()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shield_open_focus_button")
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        MonolitePillButton(
                            text = if (isWebsiteState) "Close site ($blockedAppName)" else "Close $blockedAppName",
                            filled = false,
                            onClick = { closeBlockedTarget() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shield_close_target_button")
                        )

                        if (isWebsiteState) {
                            Spacer(modifier = Modifier.height(10.dp))

                            MonolitePillButton(
                                text = "Return Home",
                                filled = false,
                                onClick = { goHomeAndFinish(removeTask = true) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("shield_return_home_button")
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        blockedAppNameState = intent.getStringExtra(EXTRA_BLOCKED_APP_NAME) ?: "This App"
        blockedPackageState = intent.getStringExtra(EXTRA_BLOCKED_PACKAGE)
        isWebsiteState = intent.getBooleanExtra(EXTRA_IS_WEBSITE, false)
        browserPackageState = intent.getStringExtra(EXTRA_BROWSER_PACKAGE)
        spendInFlight.set(false)
        isSpendingState = false
        spendErrorState = null
        val store = ScreenAllowanceStore.getInstance(this)
        store.refreshState()
        syncPomodoroAndAllowance(store)
    }

    override fun onResume() {
        super.onResume()
        syncPomodoroAndAllowance(ScreenAllowanceStore.getInstance(this))
    }

    private fun closeBlockedTarget() {
        if (isWebsiteState) {
            val handled = MonoliteBlockerService.closeBlockedWebsiteAndLeaveTab(
                domain = blockedPackageState,
                browserPackage = browserPackageState
            )
            if (handled) {
                finishAndRemoveTask()
                return
            }
        }
        goHomeAndFinish(removeTask = true)
    }

    private fun goHomeAndFinish(removeTask: Boolean = false) {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(homeIntent) }
            .onFailure { err ->
                Log.w("BlockShieldActivity", "Failed to launch home screen intent", err)
            }
        if (removeTask) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    internal fun attemptSpendFromBank(allowanceStore: ScreenAllowanceStore, requestedSeconds: Long): Boolean {
        if (!spendInFlight.compareAndSet(false, true)) {
            return false
        }
        isSpendingState = true
        spendErrorState = null

        val spent = runCatching {
            allowanceStore.spendFromBank(requestedSeconds)
        }.getOrElse {
            0L
        }

        if (spent > 0L) {
            if (isWebsiteState) {
                blockedPackageState?.let { allowanceStore.recordBlockedWebsiteAccess(it) }
                MonoliteBlockerService.markWebsiteUnlockedTemporarily(
                    blockedPackageState,
                    browserPackageState
                )
            } else {
                MonoliteBlockerService.markAppUnlockedInForeground(blockedPackageState)
            }
            finish()
            return true
        }

        // Spend failed or was rejected (e.g., focus mode started, bank emptied, or storage write failed).
        // Release the guard and surface a clear message instead of silently closing the shield.
        val latest = allowanceStore.refreshState()
        spendErrorState = when {
            latest.isFocusSessionActive ->
                "Focus session is active — apps stay locked until your timer ends."
            latest.bankedVaultSeconds <= 0L ->
                "No stacked screentime remaining to spend."
            else ->
                "Could not spend screentime right now. Please try again."
        }
        isSpendingState = false
        spendInFlight.set(false)
        return false
    }

    private fun syncPomodoroAndAllowance(allowanceStore: ScreenAllowanceStore) {
        lifecycleScope.launch {
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@BlockShieldActivity)
            allowanceStore.refreshState()
            if (allowanceStore.canOpenBlockedAppNow()) {
                if (isWebsiteState) {
                    blockedPackageState?.let { allowanceStore.recordBlockedWebsiteAccess(it) }
                    MonoliteBlockerService.markWebsiteUnlockedTemporarily(
                        blockedPackageState,
                        browserPackageState
                    )
                } else {
                    MonoliteBlockerService.markAppUnlockedInForeground(blockedPackageState)
                }
                finish()
            }
        }
    }
}
