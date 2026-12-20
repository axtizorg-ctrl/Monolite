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
                if (live.isRunning && live.remainingSeconds > 0L) {
                    PomodoroAlarmScheduler.schedule(appContext, live.remainingSeconds)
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

            // Guarantee brown/white noise stops cleanly BEFORE ringing the alarm.
            WhiteNoisePlayer.getInstance(appContext).stopBlocking()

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
    private const val REQUEST_CODE_SHOW_INFO = 4108

    fun schedule(
        context: Context,
        remainingSeconds: Long,
        clock: MonoliteClock = SystemMonoliteClock
    ) {
        if (remainingSeconds <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(appContext) ?: return
        val durationMs = remainingSeconds * 1000L
        val triggerAtElapsed = clock.elapsedRealtimeMillis() + durationMs
        val triggerAtWall = clock.nowMillis() + durationMs

        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                val showIntent = PendingIntent.getActivity(
                    appContext,
                    REQUEST_CODE_SHOW_INFO,
                    Intent(appContext, com.example.MainActivity::class.java).apply {
                        putExtra(com.example.blocker.BlockShieldActivity.EXTRA_OPEN_FOCUS, true)
                    },
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAtWall, showIntent),
                    pendingIntent
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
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
        val wakeLock = runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Monolite:PomodoroAlarm")?.apply {
                setReferenceCounted(false)
                acquire(30_000L)
            }
        }.getOrNull()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                PomodoroCompletionCoordinator.completeExpiredIfNeeded(
                    context = appContext,
                    awaitAlertAudio = true
                )
            } catch (err: Throwable) {
                Log.e("PomodoroCompletionRcvr", "Completion failed; scheduling retry alarm", err)
                val snap = runCatching { PomodoroTimerStore.getInstance(appContext).readSnapshot() }.getOrNull()
                if (snap != null && (snap.hasExpiredJustNow || snap.uiState.isRunning)) {
                    val delaySec = snap.uiState.remainingSeconds.coerceAtLeast(15L)
                    PomodoroAlarmScheduler.schedule(appContext, delaySec)
                }
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                pendingResult.finish()
            }
        }
    }
}

