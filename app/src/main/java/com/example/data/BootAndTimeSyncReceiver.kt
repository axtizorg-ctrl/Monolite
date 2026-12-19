package com.example.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Restores active Pomodoro timer alarms, reconciles expired intervals, and checks cycle rollovers
 * after device reboot, manual time/timezone changes, or app updates.
 */
class BootAndTimeSyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val timerStore = PomodoroTimerStore.getInstance(appContext)
                timerStore.onDeviceBootOrTimeSync()
                PomodoroCompletionCoordinator.completeExpiredIfNeeded(appContext)

                val db = MonoliteDatabase.getInstance(appContext)
                val repo = MonoliteRepository(
                    context = appContext,
                    dao = db.monoliteDao(),
                    database = db
                )
                repo.checkAndPerformCycleResets()
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
