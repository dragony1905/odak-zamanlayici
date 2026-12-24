package com.dragony.odakzamanlayici.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dragony.odakzamanlayici.data.OdakPhase
import com.dragony.odakzamanlayici.data.OdakRunState
import com.dragony.odakzamanlayici.data.OdakSnapshot
import com.dragony.odakzamanlayici.data.OdakStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The focus timer's state machine. No service runs in the background: the end of a running phase
 * is a timestamp in prefs, the notification shows a system-drawn countdown (Chronometer), and an
 * alarm at the end time wakes [OdakReceiver], which finishes the phase and moves to the next one.
 * Anything that looks at the timer first calls [reconcile] so that a late or missed alarm is
 * caught up from the stored timestamps.
 */
object OdakTimer {

    /**
     * When true, the end alarm is exact if the app may already set exact alarms (always below
     * Android 12; on 12+ only when AlarmManager.canScheduleExactAlarms() says so). Odak itself
     * declares no exact-alarm permission. When false, or when not allowed, the alarm is the
     * inexact setAndAllowWhileIdle, which the system may deliver a little late.
     */
    private const val USE_EXACT_WHEN_ALLOWED = true

    /** An alarm or a screen tick this close to the end counts as the end. */
    private const val END_TOLERANCE_MS = 1_500L

    private const val REQ_ALARM = 7401

    private val lock = Any()

    /** Current state, caught up first. [notify] posts the "time is up" notification if a phase ended. */
    fun current(ctx: Context, notify: Boolean = false): OdakSnapshot {
        reconcile(ctx, notify)
        return OdakStore.snapshot(ctx)
    }

    /**
     * Finishes every phase whose end time has passed. With auto start on and the phone off for a
     * long time, more than one phase may have passed; each later phase starts where the previous
     * one ended. Returns true if anything changed.
     */
    fun reconcile(ctx: Context, notify: Boolean): Boolean = synchronized(lock) {
        val now = System.currentTimeMillis()
        var changed = false
        var guard = 0
        var lastEnded: OdakPhase? = null
        var snap = OdakStore.snapshot(ctx)
        while (snap.state == OdakRunState.RUNNING && now + END_TOLERANCE_MS >= snap.endAt && guard < 24) {
            lastEnded = snap.phase
            finishPhase(ctx, snap, snap.endAt, completed = true)
            changed = true
            guard++
            snap = OdakStore.snapshot(ctx)
        }
        if (changed) {
            afterChange(ctx)
            if (notify && lastEnded != null) OdakNotifier.postTimeUp(ctx, lastEnded, OdakStore.snapshot(ctx))
        }
        changed
    }

    /** Starts from idle, or resumes from paused. */
    fun start(ctx: Context) = synchronized(lock) {
        reconcile(ctx, notify = false)
        val s = OdakStore.snapshot(ctx)
        if (s.state == OdakRunState.RUNNING) return@synchronized
        val remaining = if (s.remainingMs > 0L) s.remainingMs else s.totalMs
        val now = System.currentTimeMillis()
        OdakStore.saveTimer(ctx, s.phase, OdakRunState.RUNNING, now + remaining, remaining, s.totalMs, s.cycleIndex)
        OdakNotifier.cancelTimeUp(ctx)
        afterChange(ctx)
    }

    fun pause(ctx: Context) = synchronized(lock) {
        reconcile(ctx, notify = true)
        val s = OdakStore.snapshot(ctx)
        if (s.state != OdakRunState.RUNNING) return@synchronized
        val left = s.remainingAt(System.currentTimeMillis())
        OdakStore.saveTimer(ctx, s.phase, OdakRunState.PAUSED, 0L, left, s.totalMs, s.cycleIndex)
        afterChange(ctx)
    }

    /**
     * Resets the current phase to its full length. If it was already untouched, the whole round
     * starts over (back to the first focus session). Returns true when the round was reset.
     */
    fun reset(ctx: Context): Boolean = synchronized(lock) {
        reconcile(ctx, notify = false)
        val s = OdakStore.snapshot(ctx)
        val now = System.currentTimeMillis()
        val untouched = s.state == OdakRunState.IDLE && s.remainingMs >= s.totalMs
        creditFocus(ctx, s, now)
        val roundReset: Boolean
        if (untouched && (s.phase != OdakPhase.FOCUS || s.cycleIndex != 0)) {
            val total = s.durations.millisOf(OdakPhase.FOCUS)
            OdakStore.saveTimer(ctx, OdakPhase.FOCUS, OdakRunState.IDLE, 0L, total, total, 0)
            roundReset = true
        } else {
            val total = s.durations.millisOf(s.phase)
            OdakStore.saveTimer(ctx, s.phase, OdakRunState.IDLE, 0L, total, total, s.cycleIndex)
            roundReset = false
        }
        OdakNotifier.cancelTimeUp(ctx)
        afterChange(ctx)
        roundReset
    }

    /** Ends the current phase now and moves on. A running timer keeps running into the next phase. */
    fun skip(ctx: Context) = synchronized(lock) {
        if (reconcile(ctx, notify = true)) return@synchronized
        val s = OdakStore.snapshot(ctx)
        val now = System.currentTimeMillis()
        val keepRunning = s.state == OdakRunState.RUNNING
        creditFocus(ctx, s, now)
        val (next, cycle) = nextOf(s)
        val total = s.durations.millisOf(next)
        if (keepRunning) {
            OdakStore.saveTimer(ctx, next, OdakRunState.RUNNING, now + total, total, total, cycle)
        } else {
            OdakStore.saveTimer(ctx, next, OdakRunState.IDLE, 0L, total, total, cycle)
        }
        OdakNotifier.cancelTimeUp(ctx)
        afterChange(ctx)
    }

    /**
     * Called after the preset or the custom minutes changed. Only allowed while idle: the round
     * starts over with the new lengths.
     */
    fun onDurationsChanged(ctx: Context, restartRound: Boolean) = synchronized(lock) {
        val s = OdakStore.snapshot(ctx)
        if (s.state != OdakRunState.IDLE) return@synchronized
        if (restartRound) {
            val total = s.durations.millisOf(OdakPhase.FOCUS)
            OdakStore.saveTimer(ctx, OdakPhase.FOCUS, OdakRunState.IDLE, 0L, total, total, 0)
        } else {
            val total = s.durations.millisOf(s.phase)
            OdakStore.saveTimer(ctx, s.phase, OdakRunState.IDLE, 0L, total, total, s.cycleIndex.coerceAtMost(s.durations.rounds))
        }
        afterChange(ctx)
    }

    /** App start: catch up, put the alarm back (it is lost after a reboot) and refresh the notification. */
    fun restore(ctx: Context) {
        reconcile(ctx, notify = false)
        afterChange(ctx)
    }

    /* ---------------- Internals ---------------- */

    /** The phase after [s] and the round position that goes with it. */
    private fun nextOf(s: OdakSnapshot): Pair<OdakPhase, Int> = when (s.phase) {
        OdakPhase.FOCUS -> {
            val done = (s.cycleIndex + 1).coerceAtMost(s.durations.rounds)
            if (done >= s.durations.rounds) OdakPhase.LONG_BREAK to done else OdakPhase.SHORT_BREAK to done
        }
        OdakPhase.SHORT_BREAK -> OdakPhase.FOCUS to s.cycleIndex
        OdakPhase.LONG_BREAK -> OdakPhase.FOCUS to 0
    }

    /** Ends [s] at [endedAt]. A focus phase that ran to the end counts as a completed session. */
    private fun finishPhase(ctx: Context, s: OdakSnapshot, endedAt: Long, completed: Boolean) {
        if (s.phase == OdakPhase.FOCUS) {
            OdakStore.addFocus(ctx, dateOf(endedAt), s.totalMs / 1000L, completedSession = completed)
        }
        val (next, cycle) = nextOf(s)
        val total = s.durations.millisOf(next)
        if (OdakStore.autoStart(ctx)) {
            OdakStore.saveTimer(ctx, next, OdakRunState.RUNNING, endedAt + total, total, total, cycle)
        } else {
            OdakStore.saveTimer(ctx, next, OdakRunState.IDLE, 0L, total, total, cycle)
        }
    }

    /** Adds the focus time already spent in [s] (on reset or skip) to today's minutes. */
    private fun creditFocus(ctx: Context, s: OdakSnapshot, now: Long) {
        if (s.phase != OdakPhase.FOCUS) return
        val spent = (s.totalMs - s.remainingAt(now)).coerceAtLeast(0L)
        if (spent >= 1_000L) OdakStore.addFocus(ctx, dateOf(now), spent / 1000L, completedSession = false)
    }

    private fun dateOf(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Alarm and notification follow the stored state. */
    private fun afterChange(ctx: Context) {
        val s = OdakStore.snapshot(ctx)
        if (s.state == OdakRunState.RUNNING) scheduleEnd(ctx, s.endAt) else cancelEnd(ctx)
        OdakNotifier.showOngoing(ctx, s)
    }

    private fun alarmIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, OdakReceiver::class.java).setAction(OdakReceiver.ACTION_END)
        return PendingIntent.getBroadcast(
            ctx, REQ_ALARM, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun scheduleEnd(ctx: Context, endAt: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(ctx)
        val exactAllowed = USE_EXACT_WHEN_ALLOWED &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms())
        try {
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
        }
    }

    private fun cancelEnd(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(alarmIntent(ctx))
    }
}
