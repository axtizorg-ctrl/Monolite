package com.example.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.ui.PomodoroUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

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
            PomodoroCompletionRetryTracker.reset(appContext, token)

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
        val durationMs = remainingSeconds * 1000L
        val triggerAtElapsed = clock.elapsedRealtimeMillis() + durationMs
        val triggerAtWall = clock.nowMillis() + durationMs

        runCatching {
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return@runCatching
            val pendingIntent = buildPendingIntent(appContext) ?: return@runCatching
            // Cancel any prior alarm registered under the same request code so exact<->inexact
            // permission transitions never leave duplicate alarms pending (#23).
            buildPendingIntent(appContext, noCreate = true)?.let { existing ->
                alarmManager.cancel(existing)
            }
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
        runCatching {
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return@runCatching
            val pendingIntent = buildPendingIntent(appContext, noCreate = true) ?: return@runCatching
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }.onFailure { err ->
            Log.w("PomodoroAlarmScheduler", "Unable to cancel completion alarm", err)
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

/**
 * Bounded exponential-backoff tracker persisted across process deaths so repeated DB/disk failures
 * never spin in an indefinite 15-second alarm loop and never wipe a valid timer (#24).
 */
internal object PomodoroCompletionRetryTracker {
    private const val PREFS_NAME = "monolite_pomodoro_retry_prefs"
    private const val KEY_RETRY_TOKEN = "retry_session_token"
    private const val KEY_RETRY_ATTEMPT = "retry_attempt_count"
    internal const val MAX_RETRY_ATTEMPTS = 6
    internal const val BASE_RETRY_DELAY_SECONDS = 15L
    internal const val MAX_RETRY_DELAY_SECONDS = 300L

    internal fun computeBackoffDelaySeconds(attemptNumber: Int): Long? {
        if (attemptNumber <= 0 || attemptNumber > MAX_RETRY_ATTEMPTS) return null
        val shift = (attemptNumber - 1).coerceAtMost(8)
        return (BASE_RETRY_DELAY_SECONDS * (1L shl shift)).coerceAtMost(MAX_RETRY_DELAY_SECONDS)
    }

    @Synchronized
    fun recordFailureAndComputeNextDelaySeconds(
        context: Context,
        sessionToken: String
    ): Long? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedToken = prefs.getString(KEY_RETRY_TOKEN, null)
        val nextAttempt = if (storedToken == sessionToken) {
            prefs.getInt(KEY_RETRY_ATTEMPT, 0) + 1
        } else {
            1
        }
        prefs.edit()
            .putString(KEY_RETRY_TOKEN, sessionToken)
            .putInt(KEY_RETRY_ATTEMPT, nextAttempt)
            .commit()
        return computeBackoffDelaySeconds(nextAttempt)
    }

    @Synchronized
    fun getAttemptCount(context: Context, sessionToken: String): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return if (prefs.getString(KEY_RETRY_TOKEN, null) == sessionToken) {
            prefs.getInt(KEY_RETRY_ATTEMPT, 0)
        } else {
            0
        }
    }

    @Synchronized
    fun reset(context: Context, sessionToken: String? = null) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (sessionToken != null) {
            val storedToken = prefs.getString(KEY_RETRY_TOKEN, null)
            if (storedToken != null && storedToken != sessionToken) return
        }
        prefs.edit()
            .remove(KEY_RETRY_TOKEN)
            .remove(KEY_RETRY_ATTEMPT)
            .commit()
    }
}

/**
 * Runs asynchronous BroadcastReceiver work under a strict timeout inside Android's ~10s window
 * while guaranteeing PendingResult.finish() is called exactly once and errors never crash the receiver (#25).
 */
internal object BroadcastAsyncRunner {
    internal const val DEFAULT_BROADCAST_TIMEOUT_MS = 8_500L

    fun runBounded(
        tag: String,
        pendingResult: BroadcastReceiver.PendingResult,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        timeoutMs: Long = DEFAULT_BROADCAST_TIMEOUT_MS,
        wakeLock: android.os.PowerManager.WakeLock? = null,
        onTimeout: (() -> Unit)? = null,
        onFailure: ((Throwable) -> Unit)? = null,
        finishAction: () -> Unit = { pendingResult.finish() },
        block: suspend () -> Unit
    ) {
        val finished = AtomicBoolean(false)
        fun completePendingResult() {
            if (finished.compareAndSet(false, true)) {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                runCatching {
                    finishAction()
                }
            }
        }

        scope.launch {
            try {
                val completed = withTimeoutOrNull(timeoutMs) {
                    block()
                    true
                }
                if (completed != true) {
                    Log.w(tag, "Broadcast work timed out after ${timeoutMs}ms; releasing pendingResult safely")
                    runCatching { onTimeout?.invoke() }
                }
            } catch (err: CancellationException) {
                Log.w(tag, "Broadcast work cancelled before completion", err)
                runCatching { onFailure?.invoke(err) }
            } catch (err: Throwable) {
                Log.e(tag, "Broadcast work failed safely", err)
                runCatching { onFailure?.invoke(err) }
            } finally {
                completePendingResult()
            }
        }
    }
}

class PomodoroCompletionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_POMODORO_COMPLETE = "com.example.action.POMODORO_COMPLETE"
        private const val TAG = "PomodoroCompletionRcvr"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_POMODORO_COMPLETE) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val wakeLock = runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Monolite:PomodoroAlarm")?.apply {
                setReferenceCounted(false)
                acquire(10_000L)
            }
        }.getOrNull()

        BroadcastAsyncRunner.runBounded(
            tag = TAG,
            pendingResult = pendingResult,
            timeoutMs = BroadcastAsyncRunner.DEFAULT_BROADCAST_TIMEOUT_MS,
            wakeLock = wakeLock,
            onTimeout = { scheduleBoundedRetry(appContext, "completion timed out") },
            onFailure = { err -> scheduleBoundedRetry(appContext, "completion failed: ${err.message}") }
        ) {
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(
                context = appContext,
                awaitAlertAudio = true
            )
            // Ensure retry state is cleared when completion succeeds or no expired timer remains.
            val snap = runCatching { PomodoroTimerStore.getInstance(appContext).readSnapshot() }.getOrNull()
            if (snap == null || (!snap.hasExpiredJustNow && !snap.uiState.isRunning)) {
                PomodoroCompletionRetryTracker.reset(appContext)
            }
        }
    }

    internal fun scheduleBoundedRetry(appContext: Context, reason: String) {
        val snap = runCatching { PomodoroTimerStore.getInstance(appContext).readSnapshot() }.getOrNull() ?: return
        if (!snap.hasExpiredJustNow && !snap.uiState.isRunning) {
            PomodoroCompletionRetryTracker.reset(appContext)
            return
        }
        val token = snap.completionToken.ifBlank { "pomo_active_fallback" }
        val nextDelaySeconds = PomodoroCompletionRetryTracker.recordFailureAndComputeNextDelaySeconds(
            context = appContext,
            sessionToken = token
        )
        if (nextDelaySeconds == null) {
            Log.e(
                TAG,
                "Exhausted ${PomodoroCompletionRetryTracker.MAX_RETRY_ATTEMPTS} completion retries ($reason). " +
                    "Preserving timer state for recovery when the user opens Monolite."
            )
            PomodoroAlertNotifier.notifyCompletionNeedsManualRecovery(appContext)
            return
        }
        val effectiveDelay = if (snap.hasExpiredJustNow) {
            nextDelaySeconds
        } else {
            snap.uiState.remainingSeconds.coerceAtLeast(nextDelaySeconds)
        }
        Log.w(TAG, "Scheduling bounded Pomodoro retry in ${effectiveDelay}s ($reason)")
        PomodoroAlarmScheduler.schedule(appContext, effectiveDelay)
    }
}

