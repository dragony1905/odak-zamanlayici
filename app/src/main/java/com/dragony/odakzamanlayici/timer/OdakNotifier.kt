package com.dragony.odakzamanlayici.timer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dragony.odakzamanlayici.data.OdakPrefs
import com.dragony.odakzamanlayici.R
import com.dragony.odakzamanlayici.data.OdakPhase
import com.dragony.odakzamanlayici.data.OdakRunState
import com.dragony.odakzamanlayici.data.OdakSnapshot
import com.dragony.odakzamanlayici.ui.MainActivity
import java.util.Date

/**
 * Odak's two notifications: the quiet ongoing countdown (drawn by the system with a Chronometer,
 * so nothing has to run to keep it ticking) and the "time is up" alert with a gentle vibration.
 * Both use the tag "odak" so their ids never clash with another module's notifications.
 */
object OdakNotifier {

    const val CH_TIMER = "odak_timer"
    const val CH_DONE = "odak_done"

    private const val TAG = "odak"
    private const val ID_ONGOING = 1
    private const val ID_DONE = 2

    private const val REQ_OPEN = 7410
    private const val REQ_PAUSE = 7411
    private const val REQ_START = 7412
    private const val REQ_SKIP = 7413
    private const val REQ_RESET = 7414
    private const val REQ_START_NEXT = 7415

    /** Short, soft double buzz */
    private val VIBRATION = longArrayOf(0L, 160L, 140L, 160L)

    fun createChannels(base: Context) {
        val ctx = OdakPrefs.localized(base)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val timer = NotificationChannel(
            CH_TIMER, ctx.getString(R.string.odak_channel_timer), NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = ctx.getString(R.string.odak_channel_timer_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }
        val done = NotificationChannel(
            CH_DONE, ctx.getString(R.string.odak_channel_done), NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = ctx.getString(R.string.odak_channel_done_desc)
            enableVibration(true)
            vibrationPattern = VIBRATION
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannels(listOf(timer, done))
    }

    /** False when the user hasn't allowed notifications (Android 13+) or turned them off. */
    fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    /** Running: live countdown with Pause / Skip. Paused: time left with Resume / Reset. Idle: removed. */
    fun showOngoing(base: Context, s: OdakSnapshot) {
        val ctx = OdakPrefs.localized(base)
        val nm = NotificationManagerCompat.from(ctx)
        if (s.state == OdakRunState.IDLE) {
            nm.cancel(TAG, ID_ONGOING)
            return
        }
        if (!canPost(ctx)) return
        createChannels(ctx)

        val phaseName = ctx.getString(
            when (s.phase) {
                OdakPhase.FOCUS -> R.string.odak_notif_running_focus
                OdakPhase.SHORT_BREAK -> R.string.odak_notif_running_short
                OdakPhase.LONG_BREAK -> R.string.odak_notif_running_long
            }
        )
        val title = if (s.phase == OdakPhase.FOCUS && s.task.isNotBlank()) {
            ctx.getString(R.string.odak_notif_with_task, phaseName, s.task.trim())
        } else phaseName

        val b = NotificationCompat.Builder(ctx, CH_TIMER)
            .setSmallIcon(R.drawable.odak_ic_stat_timer)
            .setColor(accentColor(ctx))
            .setContentTitle(title)
            .setContentIntent(openApp(ctx))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory("stopwatch")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (s.state == OdakRunState.RUNNING) {
            b.setOngoing(true)
                .setWhen(s.endAt)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setContentText(ctx.getString(R.string.odak_notif_ends_at, DateFormat.getTimeFormat(ctx).format(Date(s.endAt))))
                .addAction(0, ctx.getString(R.string.odak_pause), action(ctx, OdakReceiver.ACTION_PAUSE, REQ_PAUSE))
                .addAction(0, ctx.getString(R.string.odak_skip), action(ctx, OdakReceiver.ACTION_SKIP, REQ_SKIP))
        } else {
            b.setOngoing(false)
                .setShowWhen(false)
                .setContentText(ctx.getString(R.string.odak_notif_paused, formatClock(s.remainingMs)))
                .addAction(0, ctx.getString(R.string.odak_resume), action(ctx, OdakReceiver.ACTION_START, REQ_START))
                .addAction(0, ctx.getString(R.string.odak_reset), action(ctx, OdakReceiver.ACTION_RESET, REQ_RESET))
        }
        post(ctx, ID_ONGOING, b)
    }

    /** "Time is up" for [ended]; [now] is the state after the phase change. */
    fun postTimeUp(base: Context, ended: OdakPhase, now: OdakSnapshot) {
        val ctx = OdakPrefs.localized(base)
        if (!canPost(ctx)) return
        createChannels(ctx)
        val nextMin = now.durations.minutesOf(now.phase)
        val running = now.state == OdakRunState.RUNNING
        val title = ctx.getString(
            if (ended == OdakPhase.FOCUS) R.string.odak_notif_focus_done else R.string.odak_notif_break_done
        )
        val text = when {
            running && now.phase == OdakPhase.FOCUS -> ctx.getString(R.string.odak_notif_started_focus, nextMin)
            running -> ctx.getString(R.string.odak_notif_started_break, nextMin)
            now.phase == OdakPhase.FOCUS -> ctx.getString(R.string.odak_notif_next_focus, nextMin)
            now.phase == OdakPhase.LONG_BREAK -> ctx.getString(R.string.odak_notif_next_long, nextMin)
            else -> ctx.getString(R.string.odak_notif_next_break, nextMin)
        }
        val b = NotificationCompat.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.odak_ic_stat_timer)
            .setColor(accentColor(ctx))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVibrate(VIBRATION)
            .setDefaults(NotificationCompat.DEFAULT_SOUND)
        if (!running) {
            val label = if (now.phase == OdakPhase.FOCUS) R.string.odak_notif_start_focus else R.string.odak_notif_start_break
            b.addAction(0, ctx.getString(label), action(ctx, OdakReceiver.ACTION_START, REQ_START_NEXT))
        }
        post(ctx, ID_DONE, b)
    }

    fun cancelTimeUp(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(TAG, ID_DONE)
    }

    /** mm:ss, or h:mm:ss for an hour or more. */
    fun formatClock(ms: Long): String {
        val totalSec = (ms + 999L) / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val sec = totalSec % 60L
        return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec)
        else String.format(java.util.Locale.ROOT, "%02d:%02d", m, sec)
    }

    private fun post(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        try {
            NotificationManagerCompat.from(ctx).notify(TAG, id, b.build())
        } catch (e: SecurityException) {
            // Permission was taken away in the meantime; the screen still shows the timer
        }
    }

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            ctx, REQ_OPEN, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun action(ctx: Context, action: String, req: Int): PendingIntent {
        val i = Intent(ctx, OdakReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            ctx, req, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun accentColor(ctx: Context): Int = OdakPrefs.accentColor(ctx)
}
