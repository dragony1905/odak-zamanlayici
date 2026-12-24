package com.dragony.odakzamanlayici.data

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Which part of the cycle the timer is in. */
enum class OdakPhase(val id: String) {
    FOCUS("focus"), SHORT_BREAK("short"), LONG_BREAK("long");

    companion object {
        fun of(id: String?): OdakPhase = values().firstOrNull { it.id == id } ?: FOCUS
    }
}

/** Idle = not started (full time left), running = counting down to [OdakSnapshot.endAt], paused. */
enum class OdakRunState(val id: String) {
    IDLE("idle"), RUNNING("running"), PAUSED("paused");

    companion object {
        fun of(id: String?): OdakRunState = values().firstOrNull { it.id == id } ?: IDLE
    }
}

/** Minutes for one preset. [rounds] = focus sessions before the long break. */
data class OdakDurations(val focusMin: Int, val shortMin: Int, val longMin: Int, val rounds: Int) {
    fun minutesOf(phase: OdakPhase): Int = when (phase) {
        OdakPhase.FOCUS -> focusMin
        OdakPhase.SHORT_BREAK -> shortMin
        OdakPhase.LONG_BREAK -> longMin
    }

    fun millisOf(phase: OdakPhase): Long = minutesOf(phase) * 60_000L
}

/** Everything the timer screen and the notification need, read in one go. */
data class OdakSnapshot(
    val phase: OdakPhase,
    val state: OdakRunState,
    /** Wall-clock end of the running phase (System.currentTimeMillis based); 0 when not running. */
    val endAt: Long,
    /** Time left when idle or paused. */
    val remainingMs: Long,
    /** Length of the current phase. */
    val totalMs: Long,
    /** Focus sessions finished in the current round, 0..rounds. */
    val cycleIndex: Int,
    val durations: OdakDurations,
    val task: String,
) {
    fun remainingAt(now: Long): Long = when (state) {
        OdakRunState.RUNNING -> (endAt - now).coerceAtLeast(0L)
        else -> remainingMs
    }
}

/**
 * All of Odak's data, on the phone only (SharedPreferences "odak_prefs" and "odak_stats").
 * Timer state is stored as timestamps, so it survives the screen closing and the process dying.
 */
object OdakStore {

    const val PRESET_POMODORO = "pomodoro"
    const val PRESET_DEEP = "deep"
    const val PRESET_CUSTOM = "custom"
    val presets = listOf(PRESET_POMODORO, PRESET_DEEP, PRESET_CUSTOM)

    val POMODORO = OdakDurations(25, 5, 15, 4)
    val DEEP = OdakDurations(50, 10, 30, 3)

    const val CUSTOM_FOCUS_MIN = 1
    const val CUSTOM_FOCUS_MAX = 180
    const val CUSTOM_BREAK_MIN = 1
    const val CUSTOM_BREAK_MAX = 60
    const val CUSTOM_LONG_MIN = 5
    const val CUSTOM_LONG_MAX = 90
    const val CUSTOM_ROUNDS_MIN = 2
    const val CUSTOM_ROUNDS_MAX = 8

    private const val PREFS = "odak_prefs"
    private const val STATS = "odak_stats"

    private const val K_PRESET = "preset"
    private const val K_C_FOCUS = "custom_focus"
    private const val K_C_SHORT = "custom_short"
    private const val K_C_LONG = "custom_long"
    private const val K_C_ROUNDS = "custom_rounds"
    private const val K_PHASE = "phase"
    private const val K_STATE = "state"
    private const val K_END_AT = "end_at"
    private const val K_REMAINING = "remaining"
    private const val K_TOTAL = "total"
    private const val K_CYCLE = "cycle"
    private const val K_TASK = "task"
    private const val K_AUTO = "auto_start"
    private const val K_SCREEN = "keep_screen_on"
    private const val K_ASKED_NOTIF = "asked_notif"

    private val DAY: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE // yyyyMMdd

    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun stats(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(STATS, Context.MODE_PRIVATE)

    /* ---------------- Settings ---------------- */

    fun preset(ctx: Context): String =
        prefs(ctx).getString(K_PRESET, PRESET_POMODORO)?.takeIf { it in presets } ?: PRESET_POMODORO

    fun setPreset(ctx: Context, v: String) = prefs(ctx).edit().putString(K_PRESET, v).apply()

    fun customDurations(ctx: Context): OdakDurations {
        val p = prefs(ctx)
        return OdakDurations(
            p.getInt(K_C_FOCUS, 30).coerceIn(CUSTOM_FOCUS_MIN, CUSTOM_FOCUS_MAX),
            p.getInt(K_C_SHORT, 5).coerceIn(CUSTOM_BREAK_MIN, CUSTOM_BREAK_MAX),
            p.getInt(K_C_LONG, 20).coerceIn(CUSTOM_LONG_MIN, CUSTOM_LONG_MAX),
            p.getInt(K_C_ROUNDS, 4).coerceIn(CUSTOM_ROUNDS_MIN, CUSTOM_ROUNDS_MAX),
        )
    }

    fun setCustomDurations(ctx: Context, d: OdakDurations) {
        prefs(ctx).edit()
            .putInt(K_C_FOCUS, d.focusMin)
            .putInt(K_C_SHORT, d.shortMin)
            .putInt(K_C_LONG, d.longMin)
            .putInt(K_C_ROUNDS, d.rounds)
            .apply()
    }

    fun durations(ctx: Context): OdakDurations = when (preset(ctx)) {
        PRESET_DEEP -> DEEP
        PRESET_CUSTOM -> customDurations(ctx)
        else -> POMODORO
    }

    fun autoStart(ctx: Context): Boolean = prefs(ctx).getBoolean(K_AUTO, false)
    fun setAutoStart(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(K_AUTO, v).apply()

    fun keepScreenOn(ctx: Context): Boolean = prefs(ctx).getBoolean(K_SCREEN, false)
    fun setKeepScreenOn(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(K_SCREEN, v).apply()

    fun task(ctx: Context): String = prefs(ctx).getString(K_TASK, "") ?: ""
    fun setTask(ctx: Context, v: String) = prefs(ctx).edit().putString(K_TASK, v.take(80)).apply()

    fun askedNotificationPermission(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ASKED_NOTIF, false)
    fun setAskedNotificationPermission(ctx: Context) = prefs(ctx).edit().putBoolean(K_ASKED_NOTIF, true).apply()

    /* ---------------- Timer state ---------------- */

    fun snapshot(ctx: Context): OdakSnapshot {
        val p = prefs(ctx)
        val d = durations(ctx)
        val phase = OdakPhase.of(p.getString(K_PHASE, null))
        val state = OdakRunState.of(p.getString(K_STATE, null))
        val defTotal = d.millisOf(phase)
        val total = p.getLong(K_TOTAL, defTotal).takeIf { it > 0L } ?: defTotal
        return OdakSnapshot(
            phase = phase,
            state = state,
            endAt = p.getLong(K_END_AT, 0L),
            remainingMs = p.getLong(K_REMAINING, total).coerceIn(0L, total),
            totalMs = total,
            cycleIndex = p.getInt(K_CYCLE, 0).coerceIn(0, d.rounds),
            durations = d,
            task = p.getString(K_TASK, "") ?: "",
        )
    }

    fun saveTimer(
        ctx: Context,
        phase: OdakPhase,
        state: OdakRunState,
        endAt: Long,
        remainingMs: Long,
        totalMs: Long,
        cycleIndex: Int,
    ) {
        prefs(ctx).edit()
            .putString(K_PHASE, phase.id)
            .putString(K_STATE, state.id)
            .putLong(K_END_AT, endAt)
            .putLong(K_REMAINING, remainingMs)
            .putLong(K_TOTAL, totalMs)
            .putInt(K_CYCLE, cycleIndex)
            .apply()
    }

    /* ---------------- Stats ---------------- */

    fun dayKey(date: LocalDate): String = date.format(DAY)

    /** Adds focus time (and optionally one completed session) to [date]. */
    fun addFocus(ctx: Context, date: LocalDate, seconds: Long, completedSession: Boolean) {
        if (seconds <= 0L && !completedSession) return
        val s = stats(ctx)
        val key = dayKey(date)
        val e = s.edit()
        if (seconds > 0L) e.putLong("s_$key", s.getLong("s_$key", 0L) + seconds)
        if (completedSession) {
            e.putInt("n_$key", s.getInt("n_$key", 0) + 1)
            e.putInt("total_sessions", s.getInt("total_sessions", 0) + 1)
        }
        e.apply()
    }

    fun focusSeconds(ctx: Context, date: LocalDate): Long = stats(ctx).getLong("s_${dayKey(date)}", 0L)

    fun sessions(ctx: Context, date: LocalDate): Int = stats(ctx).getInt("n_${dayKey(date)}", 0)

    /** Focus minutes for the last [days] days, oldest first, today last. */
    fun lastDaysMinutes(ctx: Context, days: Int = 7, today: LocalDate = LocalDate.now()): List<Pair<LocalDate, Int>> =
        (days - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            d to (focusSeconds(ctx, d) / 60L).toInt()
        }

    /**
     * Days in a row with at least one completed focus session. A streak still counts today
     * before the first session of the day (it then ends yesterday).
     */
    fun streak(ctx: Context, today: LocalDate = LocalDate.now()): Int {
        var day = if (sessions(ctx, today) > 0) today else today.minusDays(1)
        var count = 0
        while (sessions(ctx, day) > 0 && count < 3650) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    /** Deletes all focus history (minutes, sessions, streak). Settings and the timer stay. */
    fun clearStats(ctx: Context) = stats(ctx).edit().clear().apply()

    /** Total completed focus sessions since the app was installed (or the stats were cleared). */
    fun totalSessions(ctx: Context): Int = stats(ctx).getInt("total_sessions", 0)
}
