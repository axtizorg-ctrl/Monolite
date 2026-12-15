package com.example.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.ui.PomodoroUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PomodoroCompletionResult(
    val wasBreak: Boolean,
    val nextUiState: PomodoroUiState,
    val grantedSeconds: Long
)

object PomodoroCompletionCoordinator {
    private val completionMutex = Mutex()

    suspend fun completeExpiredIfNeeded(context: Context): PomodoroCompletionResult? =
        completionMutex.withLock {
            val appContext = context.applicationContext
            val timerStore = PomodoroTimerStore.getInstance(appContext)
            val allowanceStore = ScreenAllowanceStore.getInstance(appContext)

            val claimed = timerStore.claimExpiredInterval()
            if (claimed == null) {
                val live = timerStore.readSnapshot().uiState
                if (!live.isRunning || live.isBreakPhase) {
                    if (allowanceStore.readSnapshot().isFocusSessionActive) {
                        allowanceStore.setFocusSessionActive(false)
                    }
                }
                return@withLock null
            }

            allowanceStore.setFocusSessionActive(false)
            PomodoroAlarmScheduler.cancel(appContext)

            if (claimed.completedSnapshot.isBreakPhase) {
                return@withLock PomodoroCompletionResult(
                    wasBreak = true,
                    nextUiState = claimed.nextUiState,
                    grantedSeconds = 0L
                )
            }

            val completed = claimed.completedSnapshot
            val focusedSeconds = completed.elapsedSeconds.coerceAtLeast(completed.targetMinutes * 60L)
            val repo = MonoliteRepository(
                context = appContext,
                dao = MonoliteDatabase.getInstance(appContext).monoliteDao()
            )
            val grantedSeconds = repo.recordPomodoroSession(
                taskId = completed.linkedTaskId,
                sessionTitle = completed.linkedTaskTitle
                    ?: "${completed.presetName} (${completed.targetMinutes}m)",
                targetSeconds = completed.targetMinutes * 60L,
                actualFocusedSeconds = focusedSeconds,
                completeTask = completed.linkedTaskId != null
            )

            PomodoroCompletionResult(
                wasBreak = false,
                nextUiState = claimed.nextUiState,
                grantedSeconds = grantedSeconds
            )
        }
}

object PomodoroAlarmScheduler {
    private const val REQUEST_CODE_COMPLETION = 4107

    fun schedule(context: Context, remainingSeconds: Long) {
        if (remainingSeconds <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(appContext) ?: return
        val triggerAtMillis = System.currentTimeMillis() + (remainingSeconds * 1000L)

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        }.onFailure { err ->
            Log.w("PomodoroAlarmScheduler", "Unable to schedule completion alarm", err)
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(appContext, noCreate = true) ?: return
        runCatching {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun buildPendingIntent(context: Context, noCreate: Boolean = false): PendingIntent? {
        val intent = Intent(context, PomodoroCompletionReceiver::class.java).apply {
            action = PomodoroCompletionReceiver.ACTION_POMODORO_COMPLETE
        }
        val baseFlags = if (noCreate) PendingIntent.FLAG_NO_CREATE else PendingIntent.FLAG_UPDATE_CURRENT
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            baseFlags or PendingIntent.FLAG_IMMUTABLE
        } else {
            baseFlags
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE_COMPLETION, intent, flags)
    }
}

class PomodoroCompletionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_POMODORO_COMPLETE = "com.example.action.POMODORO_COMPLETE"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                PomodoroCompletionCoordinator.completeExpiredIfNeeded(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
