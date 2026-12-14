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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.MainActivity
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.ObsidianAtmosphere
import com.example.ui.theme.MonoliteTheme
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

class BlockShieldActivity : ComponentActivity() {
    companion object {
        const val EXTRA_BLOCKED_APP_NAME = "extra_blocked_app_name"
        const val EXTRA_BLOCKED_PACKAGE = "extra_blocked_package"
        const val EXTRA_OPEN_FOCUS = "extra_open_focus"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val blockedAppName = intent.getStringExtra(EXTRA_BLOCKED_APP_NAME) ?: "This App"

        setContent {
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
                                .size(86.dp)
                                .clip(CircleShape)
                                .background(ObsidianCard)
                                .border(1.5.dp, PureLumen.copy(alpha = 0.65f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = "App locked",
                                tint = PureLumen,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "FOCUS SHIELD ACTIVE",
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

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(20.dp))
                                .padding(18.dp)
                        ) {
                            Text(
                                text = "Complete a focus session of your choice or finish a task on the Pomodoro page to earn strict 1:1 unlock time (10m focus = max 10m screen time).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverText,
                                textAlign = TextAlign.Center
                            )
                        }

                        Spacer(modifier = Modifier.height(26.dp))

                        MonolitePillButton(
                            text = "Open Pomodoro Focus",
                            filled = true,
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

                        Spacer(modifier = Modifier.height(12.dp))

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
}
