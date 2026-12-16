package com.example.blocker

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.ScreenAllowanceStore
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.ObsidianAtmosphere
import com.example.ui.components.formatCompactDuration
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
import kotlin.math.roundToInt

class BlockShieldActivity : ComponentActivity() {
    companion object {
        const val EXTRA_BLOCKED_APP_NAME = "extra_blocked_app_name"
        const val EXTRA_BLOCKED_PACKAGE = "extra_blocked_package"
        const val EXTRA_OPEN_FOCUS = "extra_open_focus"
    }

    private var blockedAppNameState by mutableStateOf("This App")
    private var blockedPackageState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        blockedAppNameState = intent.getStringExtra(EXTRA_BLOCKED_APP_NAME) ?: "This App"
        blockedPackageState = intent.getStringExtra(EXTRA_BLOCKED_PACKAGE)
        val allowanceStore = ScreenAllowanceStore.getInstance(this)
        allowanceStore.refreshState()
        syncPomodoroAndAllowance(allowanceStore)

        setContent {
            val allowance by allowanceStore.state.collectAsStateWithLifecycle()
            val blockedAppName = blockedAppNameState
            val bankedSeconds = allowance.bankedVaultSeconds.coerceAtLeast(0L)
            val bankedMins = (bankedSeconds / 60L).toInt()

            var selectedSpendMins by remember(bankedMins) {
                mutableIntStateOf(if (bankedMins > 0) bankedMins.coerceAtMost(5) else 0)
            }
            var selectedSpendSecs by remember(bankedSeconds) {
                mutableLongStateOf(if (bankedMins == 0 && bankedSeconds > 0L) bankedSeconds else 0L)
            }

            LaunchedEffect(bankedMins) {
                selectedSpendMins = if (bankedMins > 0) {
                    selectedSpendMins.takeIf { it in 1..bankedMins } ?: bankedMins.coerceAtMost(5)
                } else {
                    0
                }
            }

            LaunchedEffect(bankedSeconds) {
                if (bankedMins == 0 && bankedSeconds > 0L) {
                    selectedSpendSecs = selectedSpendSecs.takeIf { it in 1L..bankedSeconds } ?: bankedSeconds
                }
            }

            BackHandler {
                goHomeAndFinish()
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
                            .systemBarsPadding()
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
                            text = "ASCENT GATE SHIELD",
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

                                    val quickOptions = remember(bankedMins) {
                                        if (bankedMins <= 4) {
                                            (1..bankedMins).toList()
                                        } else {
                                            (listOf(1, 5, 10, 15, 30)
                                                .filter { it < bankedMins }
                                                .takeLast(3) + bankedMins).distinct()
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        quickOptions.forEach { mins ->
                                            val sel = selectedSpendMins == mins
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("shield_quick_min_$mins")
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (sel) PureLumen else ObsidianCard)
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (sel) PureLumen else ObsidianBorder,
                                                        shape = RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { selectedSpendMins = mins }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = if (mins == bankedMins && bankedMins > 4) "All (${mins}m)" else "${mins}m",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                                    color = if (sel) ObsidianVoid else PureLumen
                                                )
                                            }
                                        }
                                    }

                                    if (bankedMins > 1) {
                                        Slider(
                                            value = selectedSpendMins.coerceIn(1, bankedMins).toFloat(),
                                            onValueChange = { selectedSpendMins = it.roundToInt().coerceIn(1, bankedMins) },
                                            valueRange = 1f..bankedMins.toFloat(),
                                            colors = SliderDefaults.colors(
                                                thumbColor = PureLumen,
                                                activeTrackColor = PureLumen,
                                                inactiveTrackColor = ObsidianBorder
                                            ),
                                            modifier = Modifier.testTag("shield_minutes_slider")
                                        )
                                    }

                                    val activeChoiceMins = selectedSpendMins.coerceIn(1, bankedMins)
                                    val remainingAfter = (bankedMins - activeChoiceMins).coerceAtLeast(0)
                                    Text(
                                        text = "Spending ${activeChoiceMins}m • ${remainingAfter}m stays stacked",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = MutedAsh
                                    )

                                    MonolitePillButton(
                                        text = "Spend ${activeChoiceMins}m on $blockedAppName",
                                        filled = true,
                                        onClick = {
                                            val secsToSpend = if (activeChoiceMins >= bankedMins) {
                                                bankedSeconds
                                            } else {
                                                activeChoiceMins * 60L
                                            }
                                            val spent = allowanceStore.spendFromBank(secsToSpend)
                                            if (spent > 0L) {
                                                MonoliteBlockerService.markAppUnlockedInForeground(blockedPackageState)
                                            }
                                            finish()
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
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(if (sel) PureLumen else ObsidianCard)
                                                        .border(
                                                            width = 1.dp,
                                                            color = if (sel) PureLumen else ObsidianBorder,
                                                            shape = RoundedCornerShape(12.dp)
                                                        )
                                                        .clickable { selectedSpendSecs = secs }
                                                        .padding(vertical = 10.dp),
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
                                        text = "Spend ${chosenSecs}s on $blockedAppName",
                                        filled = true,
                                        onClick = {
                                            val spent = allowanceStore.spendFromBank(chosenSecs)
                                            if (spent > 0L) {
                                                MonoliteBlockerService.markAppUnlockedInForeground(blockedPackageState)
                                            }
                                            finish()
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
                                        "No stacked screentime left. Complete a focus sprint on the Pomodoro page to earn time (${allowance.exchangeMode.label})."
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
                                startActivity(launch)
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        MonolitePillButton(
                            text = "Return Home",
                            filled = false,
                            onClick = { goHomeAndFinish() },
                            modifier = Modifier.fillMaxWidth()
                        )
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
        val store = ScreenAllowanceStore.getInstance(this)
        store.refreshState()
        syncPomodoroAndAllowance(store)
    }

    override fun onResume() {
        super.onResume()
        syncPomodoroAndAllowance(ScreenAllowanceStore.getInstance(this))
    }

    private fun goHomeAndFinish() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }

    private fun syncPomodoroAndAllowance(allowanceStore: ScreenAllowanceStore) {
        lifecycleScope.launch {
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@BlockShieldActivity)
            allowanceStore.refreshState()
            if (allowanceStore.canOpenBlockedAppNow()) {
                MonoliteBlockerService.markAppUnlockedInForeground(blockedPackageState)
                finish()
            }
        }
    }
}
