package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.blocker.BlockShieldActivity
import com.example.ui.MonoliteApp
import com.example.ui.theme.MonoliteTheme

class MainActivity : ComponentActivity() {
    private var openFocusTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS, false) == true) {
            intent?.removeExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS)
            openFocusTrigger++
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            MonoliteTheme {
                MonoliteApp(openFocusTrigger = openFocusTrigger)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS, false)) {
            intent.removeExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS)
            openFocusTrigger++
        }
        setIntent(intent)
    }
}

