package com.example.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.ui.PomodoroUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class PomodoroCompletionResult(
    val wasBreak: Boolean,
    val nextUiState: PomodoroUiState,
    val grantedSeconds: Long,
    val skippedBlockedAppsDuringRest: Boolean = true
)

object PomodoroCompletionCoordinator {
    private val completionMutex = Mutex()

    suspend fun completeExpiredIfNeeded(
        context: Context,
        awaitAlertAudio: Boolean = false
    ): PomodoroCompletionResult? =
        completionMutex.withLock {
            val appContext = context.applicationContext
            val timerStore = PomodoroTimerStore.getInstance(appContext)
            val allowanceStore = ScreenAllowanceStore.getInstance(appContext)

            // Read expired snapshot WITHOUT clearing it yet so DB/reward failures stay recoverable (H4).
            val liveSnap = timerStore.readSnapshot()
            if (!liveSnap.hasExpiredJustNow) {
                val live = liveSnap.uiState
                if (!live.isRunning || live.isBreakPhase) {
                    if (allowanceStore.readSnapshot().isFocusSessionActive) {
                        allowanceStore.setFocusSessionActive(false)
                    }
                }
                return@withLock null
            }

            val completed = liveSnap.uiState
            val token = liveSnap.completionToken.ifBlank { timerStore.ensureSessionToken() }
            val db = MonoliteDatabase.getInstance(appContext)
            val repo = MonoliteRepository(
                context = appContext,
                dao = db.monoliteDao(),
                database = db
            )

            val grantedSeconds: Long
            val skippedApps: Boolean
            if (completed.isBreakPhase) {
                skippedApps = !completed.usedBlockedAppDuringBreak
                val restSeconds = completed.restMinutes * 60L
                grantedSeconds = if (skippedApps) {
                    repo.recordRestDisciplineBonus(restSeconds, completionToken = token)
                } else {
                    0L
                }
            } else {
                skippedApps = true
                val focusedSeconds = completed.elapsedSeconds.coerceAtLeast(completed.targetMinutes * 60L)
                val sessionTitle = completed.linkedTaskTitle
                    ?: "${completed.presetName} (${completed.targetMinutes}m)"
                grantedSeconds = repo.recordPomodoroSession(
                    taskId = completed.linkedTaskId,
                    sessionTitle = sessionTitle,
                    targetSeconds = completed.targetMinutes * 60L,
                    actualFocusedSeconds = focusedSeconds,
                    completeTask = completed.linkedTaskId != null,
                    completionToken = token
                )
            }

            // Transition timer state & unlock blockers strictly AFTER durable DB/reward commit succeeds.
            val nextState = timerStore.finalizeExpiredInterval(
                expectedToken = token,
                wasBreak = completed.isBreakPhase
            )
            allowanceStore.setFocusSessionActive(false)
            PomodoroAlarmScheduler.cancel(appContext)

            val chimeDone = if (awaitAlertAudio) CompletableDeferred<Unit>() else null
            PomodoroAlertNotifier.notifyTimerCompleted(
                context = appContext,
                isBreakFinished = completed.isBreakPhase,
                completedTitle = if (completed.isBreakPhase) {
                    "${completed.restMinutes}m Rest"
                } else {
                    completed.linkedTaskTitle ?: completed.presetName
                },
                focusedMinutes = if (completed.isBreakPhase) 0 else completed.targetMinutes,
                grantedSeconds = grantedSeconds,
                restMinutes = completed.restMinutes,
                skippedBlockedAppsDuringRest = skippedApps,
                onAudioFinished = { chimeDone?.complete(Unit) }
            )
            if (chimeDone != null) {
                withTimeoutOrNull(2_000L) { chimeDone.await() }
            }

            PomodoroCompletionResult(
                wasBreak = completed.isBreakPhase,
                nextUiState = nextState,
                grantedSeconds = grantedSeconds,
                skippedBlockedAppsDuringRest = skippedApps
            )
        }
}

object PomodoroAlarmScheduler {
    private const val REQUEST_CODE_COMPLETION = 4107

    fun schedule(
        context: Context,
        remainingSeconds: Long,
        clock: MonoliteClock = SystemMonoliteClock
    ) {
        if (remainingSeconds <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(appContext) ?: return
        val triggerAtElapsed = clock.elapsedRealtimeMillis() + (remainingSeconds * 1000L)

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAtElapsed,
                    pendingIntent
                )
            } else {
                alarmManager.set(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAtElapsed,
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
        if (intent?.action != ACTION_POMODORO_COMPLETE) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                PomodoroCompletionCoordinator.completeExpiredIfNeeded(
                    context = appContext,
                    awaitAlertAudio = true
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

