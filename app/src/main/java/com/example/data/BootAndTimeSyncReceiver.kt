package com.example.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restores active Pomodoro timer alarms, reconciles expired intervals, updates exact/inexact
 * scheduling when alarm permission changes, and checks cycle rollovers after device reboot,
 * manual time/timezone changes, or app updates.
 */
class BootAndTimeSyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val isPermissionChange = action == ACTION_EXACT_ALARM_PERMISSION_CHANGED

        BroadcastAsyncRunner.runBounded(
            tag = TAG,
            pendingResult = pendingResult,
            timeoutMs = BroadcastAsyncRunner.DEFAULT_BROADCAST_TIMEOUT_MS
        ) {
            val timerStore = PomodoroTimerStore.getInstance(appContext)
            timerStore.onDeviceBootOrTimeSync()
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(appContext)

            if (!isPermissionChange) {
                val db = MonoliteDatabase.getInstance(appContext)
                val repo = MonoliteRepository(
                    context = appContext,
                    dao = db.monoliteDao(),
                    database = db
                )
                repo.checkAndPerformCycleResets()
            }
        }
    }

    companion object {
        private const val TAG = "BootAndTimeSyncRcvr"
        private const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        internal val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_EXACT_ALARM_PERMISSION_CHANGED
        )
    }
}
