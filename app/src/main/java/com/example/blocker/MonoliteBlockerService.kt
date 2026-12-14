package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import com.example.data.MonoliteDatabase
import com.example.data.ScreenAllowanceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonoliteBlockerService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var blockedApps: Map<String, String> = emptyMap()
    @Volatile
    private var currentForegroundPackage: String? = null
    private var monitorJob: Job? = null
    private var lastShieldLaunchAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        val dao = MonoliteDatabase.getInstance(this).monoliteDao()
        serviceScope.launch {
            dao.observeBlockedApps().collect { list ->
                blockedApps = list.associate { it.packageName to it.appName }
            }
        }
        startForegroundUsageTicker()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return

        // Never intercept Monolite itself or core Android system UI
        if (pkg == packageName || pkg == "com.android.systemui") {
            currentForegroundPackage = pkg
            return
        }

        currentForegroundPackage = pkg
        if (blockedApps.containsKey(pkg)) {
            val allowance = ScreenAllowanceStore.getInstance(this)
            if (!allowance.canOpenBlockedAppNow()) {
                launchShield(pkg, blockedApps[pkg] ?: pkg)
            }
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundUsageTicker() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                val pkg = currentForegroundPackage ?: continue
                if (!blockedApps.containsKey(pkg)) continue

                val allowance = ScreenAllowanceStore.getInstance(this@MonoliteBlockerService)
                if (!allowance.canOpenBlockedAppNow()) {
                    launchShield(pkg, blockedApps[pkg] ?: pkg)
                } else {
                    val remainingAfterTick = allowance.consumeBlockedScreenSeconds(1L)
                    if (remainingAfterTick <= 0L) {
                        launchShield(pkg, blockedApps[pkg] ?: pkg)
                    }
                }
            }
        }
    }

    private fun launchShield(blockedPkg: String, blockedName: String) {
        val now = System.currentTimeMillis()
        if (now - lastShieldLaunchAt < 1200L) return
        lastShieldLaunchAt = now

        val intent = Intent(this, BlockShieldActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, blockedName)
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, blockedPkg)
        }
        startActivity(intent)
    }

    companion object {
        fun isAccessibilityServiceEnabled(context: Context): Boolean {
            val expectedComponent = ComponentName(context, MonoliteBlockerService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expectedComponent) {
                    return true
                }
            }
            return false
        }
    }
}
