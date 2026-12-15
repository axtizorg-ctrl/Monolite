package com.example.blocker

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        blockedAppNameState = intent.getStringExtra(EXTRA_BLOCKED_APP_NAME) ?: "This App"
        val allowanceStore = ScreenAllowanceStore.getInstance(this)
        syncPomodoroAndAllowance(allowanceStore)

        setContent {
            val allowance by allowanceStore.state.collectAsStateWithLifecycle()
            val blockedAppName = blockedAppNameState
            val bankedMins = (allowance.bankedVaultSeconds / 60L).toInt()
            var selectedSpendMins by remember(bankedMins) {
                mutableIntStateOf(if (bankedMins > 0) bankedMins.coerceAtMost(10) else 0)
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
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(CircleShape)
                                .background(ObsidianCard)
                                .border(1.5.dp, PureLumen.copy(alpha = 0.65f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = "App locked",
                                tint = PureLumen,
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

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

                        if (!allowance.isFocusSessionActive && allowance.bankedVaultSeconds > 0L) {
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
                                        text = formatCompactDuration(allowance.bankedVaultSeconds),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = PureLumen
                                    )
                                }

                                if (bankedMins >= 1) {
                                    Text(
                                        text = "Choose how much stacked time to spend on $blockedAppName (unspent minutes stay banked):",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverText
                                    )

                                    val quickOptions = listOf(5, 10, 15, 30).filter { it <= bankedMins }
                                    if (quickOptions.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            quickOptions.forEach { mins ->
                                                val sel = selectedSpendMins == mins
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
                                                        .clickable { selectedSpendMins = mins }
                                                        .padding(vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${mins}m",
                                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                                        color = if (sel) ObsidianVoid else PureLumen
                                                    )
                                                }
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
                                            )
                                        )
                                    }

                                    MonolitePillButton(
                                        text = "Spend ${selectedSpendMins.coerceAtLeast(1)}m on $blockedAppName",
                                        filled = true,
                                        onClick = {
                                            val secs = selectedSpendMins.coerceAtLeast(1) * 60L
                                            allowanceStore.spendFromBank(secs)
                                            finish()
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    MonolitePillButton(
                                        text = "Spend ${allowance.bankedVaultSeconds}s on $blockedAppName",
                                        filled = true,
                                        onClick = {
                                            allowanceStore.spendFromBank(allowance.bankedVaultSeconds)
                                            finish()
                                        },
                                        modifier = Modifier.fillMaxWidth()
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
                                        "Complete a focus sprint on the Pomodoro page to stack distracting-app minutes (1:1 ratio: 60m focus = 60m banked)."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverText,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        MonolitePillButton(
                            text = "Open Pomodoro Focus",
                            filled = allowance.bankedVaultSeconds <= 0L || allowance.isFocusSessionActive,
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
                            onClick = {
                                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                                    addCategory(Intent.CATEGORY_HOME)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                startActivity(homeIntent)
                                finish()
                            },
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
        syncPomodoroAndAllowance(ScreenAllowanceStore.getInstance(this))
    }

    override fun onResume() {
        super.onResume()
        syncPomodoroAndAllowance(ScreenAllowanceStore.getInstance(this))
    }

    private fun syncPomodoroAndAllowance(allowanceStore: ScreenAllowanceStore) {
        lifecycleScope.launch {
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@BlockShieldActivity)
            allowanceStore.refreshState()
            if (allowanceStore.canOpenBlockedAppNow()) {
                finish()
            }
        }
    }
}
