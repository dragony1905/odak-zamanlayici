package com.dragony.odakzamanlayici.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.dragony.odakzamanlayici.R
import com.dragony.odakzamanlayici.data.OdakDurations
import com.dragony.odakzamanlayici.data.OdakPhase
import com.dragony.odakzamanlayici.data.OdakPrefs
import com.dragony.odakzamanlayici.data.OdakRunState
import com.dragony.odakzamanlayici.data.OdakSnapshot
import com.dragony.odakzamanlayici.data.OdakStore
import com.dragony.odakzamanlayici.timer.OdakNotifier
import com.dragony.odakzamanlayici.timer.OdakTimer
import java.time.LocalDate
import java.util.Date

/** The timer screen: preset, ring, controls, Do Not Disturb tip and the focus statistics. */
class MainActivity : OdakBaseActivity() {

    private lateinit var ring: OdakRingView
    private lateinit var preset: OdakSegmentedControl
    private lateinit var customBox: LinearLayout
    private lateinit var dots: LinearLayout
    private lateinit var roundText: TextView
    private lateinit var task: EditText
    private lateinit var taskClear: ImageView
    private lateinit var primary: LinearLayout
    private lateinit var primaryIcon: ImageView
    private lateinit var primaryText: TextView
    private lateinit var reset: ImageView
    private lateinit var skip: ImageView
    private lateinit var dnd: View
    private lateinit var notifBanner: View
    private lateinit var statsRow: LinearLayout
    private lateinit var weekTotal: TextView
    private lateinit var week: OdakWeekChart

    private val statValues = arrayOfNulls<TextView>(3)
    private val steppers = mutableListOf<Stepper>()

    private val handler = Handler(Looper.getMainLooper())
    private var resumed = false
    private var lastState: OdakRunState? = null
    private var lastPhase: OdakPhase? = null
    private var lastStatsKey = ""

    private val tick = object : Runnable {
        override fun run() {
            render(fromTick = true)
            if (resumed) handler.postDelayed(this, 250L)
        }
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        render(fromTick = false)
    }

    private val presetIds = OdakStore.presets

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.odak_activity_main)

        val root = findViewById<View>(R.id.odak_main_root)
        val content = findViewById<View>(R.id.odak_main_content)
        val basePadBottom = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            content.updatePadding(
                left = bars.left + odakDp(20),
                top = bars.top,
                right = bars.right + odakDp(20),
                bottom = maxOf(bars.bottom, ime.bottom) + basePadBottom,
            )
            insets
        }

        ring = findViewById(R.id.odak_main_ring)
        preset = findViewById(R.id.odak_main_preset)
        customBox = findViewById(R.id.odak_main_custom)
        dots = findViewById(R.id.odak_main_dots)
        roundText = findViewById(R.id.odak_main_round)
        task = findViewById(R.id.odak_main_task)
        taskClear = findViewById(R.id.odak_main_task_clear)
        primary = findViewById(R.id.odak_main_primary)
        primaryIcon = findViewById(R.id.odak_main_primary_icon)
        primaryText = findViewById(R.id.odak_main_primary_text)
        reset = findViewById(R.id.odak_main_reset)
        skip = findViewById(R.id.odak_main_skip)
        dnd = findViewById(R.id.odak_main_dnd)
        notifBanner = findViewById(R.id.odak_main_notif)
        statsRow = findViewById(R.id.odak_main_stats)
        weekTotal = findViewById(R.id.odak_main_week_total)
        week = findViewById(R.id.odak_main_week)

        styleSurfaces()
        setupHeader()
        setupPreset()
        setupCustom()
        setupTask()
        setupControls()
        setupDnd()
        setupStats()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        OdakTimer.reconcile(applicationContext, notify = false)
        dnd.visibility = if (OdakPrefs.dndTipHidden(this)) View.GONE else View.VISIBLE
        lastStatsKey = ""
        render(fromTick = false)
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 250L)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(tick)
        super.onPause()
    }

    /* ---------------- Setup ---------------- */

    private fun styleSurfaces() {
        findViewById<View>(R.id.odak_main_timer_card).background = OdakGlass.card(this, 30f)
        findViewById<View>(R.id.odak_main_week_card).background = OdakGlass.card(this, 24f)
        customBox.background = OdakGlass.card(this, 22f)
        dnd.background = OdakGlass.card(this, 22f)
        notifBanner.background = OdakGlass.card(this, 22f)
        findViewById<View>(R.id.odak_main_task_box).background = OdakGlass.pill(this)
        findViewById<View>(R.id.odak_main_dnd_icon).background = OdakGlass.iconTile(this, odakColor(R.attr.odak_accent))
        listOf(reset, skip).forEach { it.background = OdakGlass.circle(this); it.odakPressSpring(0.9f) }
        primary.background = OdakGlass.accentPill(this)
        primary.odakPressSpring(0.95f)
        listOf(R.id.odak_main_dnd_open, R.id.odak_main_notif_allow).forEach {
            findViewById<View>(it).apply { background = OdakGlass.accentPill(this@MainActivity); odakPressSpring() }
        }
        findViewById<View>(R.id.odak_main_dnd_hide).apply { background = OdakGlass.pill(this@MainActivity); odakPressSpring() }
    }

    private fun setupHeader() {
        findViewById<View>(R.id.odak_main_settings).apply {
            background = OdakGlass.circle(this@MainActivity)
            odakPressSpring(0.9f)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        findViewById<View>(R.id.odak_main_notif_allow).setOnClickListener { requestNotifications(force = true) }
    }

    private fun setupPreset() {
        preset.setSegments(
            listOf(
                getString(R.string.odak_preset_pomodoro),
                getString(R.string.odak_preset_deep),
                getString(R.string.odak_preset_custom),
            )
        )
        preset.setSelectedIndex(presetIds.indexOf(OdakStore.preset(this)).coerceAtLeast(0))
        preset.setOnSegmentSelectedListener { i ->
            val s = OdakTimer.current(applicationContext)
            if (!isUntouched(s)) {
                preset.setSelectedIndex(presetIds.indexOf(OdakStore.preset(this)).coerceAtLeast(0), animate = true)
                toast(R.string.odak_preset_locked)
                return@setOnSegmentSelectedListener
            }
            OdakStore.setPreset(this, presetIds[i])
            OdakTimer.onDurationsChanged(applicationContext, restartRound = true)
            refreshCustom()
            render(fromTick = false)
        }
    }

    private fun setupCustom() {
        customBox.addView(TextView(this).apply {
            setTextAppearance(R.style.Odak_Text_Section)
            text = getString(R.string.odak_custom_title)
            setPadding(0, odakDp(6), 0, odakDp(4))
        })
        steppers += Stepper(R.string.odak_custom_focus, OdakStore.CUSTOM_FOCUS_MIN, OdakStore.CUSTOM_FOCUS_MAX, 5, R.string.odak_unit_min) { d, v -> d.copy(focusMin = v) }
        steppers += Stepper(R.string.odak_custom_break, OdakStore.CUSTOM_BREAK_MIN, OdakStore.CUSTOM_BREAK_MAX, 1, R.string.odak_unit_min) { d, v -> d.copy(shortMin = v) }
        steppers += Stepper(R.string.odak_custom_long, OdakStore.CUSTOM_LONG_MIN, OdakStore.CUSTOM_LONG_MAX, 5, R.string.odak_unit_min) { d, v -> d.copy(longMin = v) }
        steppers += Stepper(R.string.odak_custom_rounds, OdakStore.CUSTOM_ROUNDS_MIN, OdakStore.CUSTOM_ROUNDS_MAX, 1, R.string.odak_unit_x) { d, v -> d.copy(rounds = v) }
        steppers.forEach { customBox.addView(it.view) }
        refreshCustom()
    }

    private fun refreshCustom() {
        val custom = OdakStore.preset(this) == OdakStore.PRESET_CUSTOM
        customBox.visibility = if (custom) View.VISIBLE else View.GONE
        val d = OdakStore.customDurations(this)
        steppers[0].show(d.focusMin)
        steppers[1].show(d.shortMin)
        steppers[2].show(d.longMin)
        steppers[3].show(d.rounds)
    }

    private fun setupTask() {
        task.setText(OdakStore.task(this))
        taskClear.visibility = if (task.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        task.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                OdakStore.setTask(this@MainActivity, s?.toString().orEmpty())
                taskClear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                val snap = OdakStore.snapshot(this@MainActivity)
                if (snap.state != OdakRunState.IDLE) OdakNotifier.showOngoing(applicationContext, snap)
            }
        })
        task.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                v.clearFocus()
                getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }
        taskClear.setOnClickListener { task.setText("") }
    }

    private fun setupControls() {
        primary.setOnClickListener {
            val s = OdakTimer.current(applicationContext, notify = true)
            if (s.state == OdakRunState.RUNNING) {
                OdakTimer.pause(applicationContext)
            } else {
                requestNotifications(force = false)
                OdakTimer.start(applicationContext)
            }
            haptic(primary)
            render(fromTick = false)
        }
        reset.setOnClickListener {
            if (OdakTimer.reset(applicationContext)) toast(R.string.odak_reset_round)
            haptic(reset)
            render(fromTick = false)
        }
        skip.setOnClickListener {
            OdakTimer.skip(applicationContext)
            haptic(skip)
            render(fromTick = false)
        }
    }

    private fun setupDnd() {
        findViewById<View>(R.id.odak_main_dnd_open).setOnClickListener {
            openFirst(
                Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS),
                Intent(Settings.ACTION_SOUND_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
        }
        findViewById<View>(R.id.odak_main_dnd_hide).setOnClickListener {
            OdakPrefs.setDndTipHidden(this, true)
            dnd.animate().alpha(0f).setDuration(200L).withEndAction {
                dnd.visibility = View.GONE
                dnd.alpha = 1f
            }.start()
        }
    }

    private fun setupStats() {
        val accent = odakColor(R.attr.odak_accent)
        val items = listOf(
            R.drawable.odak_ic_clock to R.string.odak_stat_minutes,
            R.drawable.odak_ic_check to R.string.odak_stat_sessions,
            R.drawable.odak_ic_flame to R.string.odak_stat_streak,
        )
        items.forEachIndexed { i, (icon, label) ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = OdakGlass.card(this@MainActivity, 22f)
                setPadding(odakDp(14), odakDp(14), odakDp(14), odakDp(14))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = odakDp(10)
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                isFocusable = true
            }
            tile.addView(ImageView(this).apply {
                setImageResource(icon)
                setColorFilter(accent)
                background = OdakGlass.iconTile(this@MainActivity, accent, 10f)
                setPadding(odakDp(6), odakDp(6), odakDp(6), odakDp(6))
                layoutParams = LinearLayout.LayoutParams(odakDp(30), odakDp(30))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            val value = TextView(this).apply {
                setTextAppearance(R.style.Odak_Text_Counter)
                setPadding(0, odakDp(12), 0, 0)
                text = "0"
            }
            statValues[i] = value
            tile.addView(value)
            tile.addView(TextView(this).apply {
                setTextAppearance(R.style.Odak_Text_Muted)
                text = getString(label)
                setPadding(0, odakDp(2), 0, 0)
                maxLines = 1
            })
            statsRow.addView(tile)
        }
    }

    /* ---------------- Rendering ---------------- */

    private fun render(fromTick: Boolean) {
        val ctx = applicationContext
        val s = OdakTimer.current(ctx, notify = true)
        val now = System.currentTimeMillis()
        val left = s.remainingAt(now)
        val progress = if (s.totalMs > 0) 1f - left.toFloat() / s.totalMs else 0f

        // Ring
        val focus = s.phase == OdakPhase.FOCUS
        if (focus) {
            ring.setColors(odakColor(R.attr.odak_accent), odakColor(R.attr.odak_accent2))
        } else {
            ring.setColors(0xFF10B981.toInt(), 0xFF22D3EE.toInt())
        }
        ring.timeText = OdakNotifier.formatClock(left)
        ring.topText = getString(
            when (s.phase) {
                OdakPhase.FOCUS -> R.string.odak_phase_focus
                OdakPhase.SHORT_BREAK -> R.string.odak_phase_short
                OdakPhase.LONG_BREAK -> R.string.odak_phase_long
            }
        )
        ring.bottomText = when (s.state) {
            OdakRunState.RUNNING -> getString(R.string.odak_state_until, android.text.format.DateFormat.getTimeFormat(this).format(Date(s.endAt)))
            OdakRunState.PAUSED -> getString(R.string.odak_state_paused)
            OdakRunState.IDLE -> getString(R.string.odak_state_ready)
        }
        ring.setProgress(progress)

        // Controls and round info only change with the state
        if (!fromTick || s.state != lastState || s.phase != lastPhase) {
            renderControls(s)
            renderRound(s)
            preset.setSelectedIndex(presetIds.indexOf(OdakStore.preset(this)).coerceAtLeast(0))
            refreshCustom()
            steppers.forEach { it.setEnabled(isUntouched(s)) }
            val keep = s.state == OdakRunState.RUNNING && OdakStore.keepScreenOn(this)
            if (keep) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            notifBanner.visibility =
                if (Build.VERSION.SDK_INT >= 33 && !OdakNotifier.canPost(this)) View.VISIBLE else View.GONE
            lastState = s.state
            lastPhase = s.phase
        }
        renderStats()
    }

    private fun renderControls(s: OdakSnapshot) {
        when (s.state) {
            OdakRunState.RUNNING -> {
                primaryIcon.setImageResource(R.drawable.odak_ic_pause)
                primaryText.setText(R.string.odak_pause)
            }
            OdakRunState.PAUSED -> {
                primaryIcon.setImageResource(R.drawable.odak_ic_play)
                primaryText.setText(R.string.odak_resume)
            }
            OdakRunState.IDLE -> {
                primaryIcon.setImageResource(R.drawable.odak_ic_play)
                primaryText.setText(R.string.odak_start)
            }
        }
        primary.contentDescription = primaryText.text
    }

    private fun renderRound(s: OdakSnapshot) {
        val rounds = s.durations.rounds
        val done = s.cycleIndex.coerceIn(0, rounds)
        val accent = odakColor(R.attr.odak_accent)
        val track = odakColor(R.attr.odak_trackFill)
        if (dots.childCount != rounds) {
            dots.removeAllViews()
            repeat(rounds) {
                dots.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(odakDp(9), odakDp(9)).apply {
                        marginStart = odakDp(4); marginEnd = odakDp(4)
                    }
                })
            }
        }
        for (i in 0 until rounds) {
            val current = s.phase == OdakPhase.FOCUS && i == done
            val dot = dots.getChildAt(i)
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                when {
                    i < done -> setColor(accent)
                    current -> { setColor(odakAlpha(accent, 0.18f)); setStroke(odakDp(2), accent) }
                    else -> setColor(track)
                }
            }
            val size = if (current) odakDp(11) else odakDp(9)
            (dot.layoutParams as LinearLayout.LayoutParams).apply { width = size; height = size }
            dot.requestLayout()
        }
        dots.contentDescription = getString(R.string.odak_round_dots_desc, done, rounds)
        roundText.text = when (s.phase) {
            OdakPhase.LONG_BREAK -> getString(R.string.odak_round_on_long)
            OdakPhase.FOCUS -> getString(R.string.odak_round_progress, (done + 1).coerceAtMost(rounds), rounds)
            OdakPhase.SHORT_BREAK -> getString(R.string.odak_round_long_break, s.durations.longMin, rounds)
        }
    }

    private fun renderStats() {
        val today = LocalDate.now()
        val minutes = (OdakStore.focusSeconds(this, today) / 60L).toInt()
        val sessions = OdakStore.sessions(this, today)
        val streak = OdakStore.streak(this, today)
        val key = "$today/$minutes/$sessions/$streak"
        if (key == lastStatsKey) return
        val first = lastStatsKey.isEmpty()
        lastStatsKey = key

        statValues[0]?.text = minutes.toString()
        statValues[1]?.text = sessions.toString()
        statValues[2]?.text = streak.toString()
        listOf(R.string.odak_stat_minutes, R.string.odak_stat_sessions, R.string.odak_stat_streak)
            .forEachIndexed { i, label ->
                (statValues[i]?.parent as? View)?.contentDescription = "${statValues[i]?.text} ${getString(label)}"
            }

        val days = OdakStore.lastDaysMinutes(this, 7, today)
        week.setData(days, animate = first)
        val total = days.sumOf { it.second }
        weekTotal.text = getString(R.string.odak_week_total, formatMinutes(total))
        week.contentDescription = getString(
            R.string.odak_chart_desc,
            days.joinToString(", ") { formatMinutes(it.second) },
        )
    }

    /* ---------------- Helpers ---------------- */

    /** Idle with the full phase left: lengths and preset may change. */
    private fun isUntouched(s: OdakSnapshot): Boolean =
        s.state == OdakRunState.IDLE && s.remainingMs >= s.totalMs

    private fun formatMinutes(min: Int): String =
        if (min >= 60) getString(R.string.odak_hours_minutes, min / 60, min % 60)
        else getString(R.string.odak_minutes_only, min)

    private fun requestNotifications(force: Boolean) {
        if (Build.VERSION.SDK_INT < 33) {
            if (force) openNotificationSettings()
            return
        }
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (force) openNotificationSettings()
            return
        }
        if (force || !OdakStore.askedNotificationPermission(this)) {
            if (OdakStore.askedNotificationPermission(this) &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                // Asked before and the system won't show the dialog again: open the settings page
                openNotificationSettings()
            } else {
                OdakStore.setAskedNotificationPermission(this)
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun openNotificationSettings() {
        openFirst(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)),
        )
    }

    private fun openFirst(vararg intents: Intent) {
        for (i in intents) {
            try {
                startActivity(i)
                return
            } catch (e: ActivityNotFoundException) {
                // try the next one
            } catch (e: SecurityException) {
                // try the next one
            }
        }
    }

    private fun haptic(v: View) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    /**
     * One row of the custom lengths card: label on the left, then a round glass minus, the value
     * and a round glass plus. Long steps above [bigStepFrom] move by [step].
     */
    private inner class Stepper(
        private val labelRes: Int,
        private val min: Int,
        private val max: Int,
        private val step: Int,
        private val unitRes: Int,
        private val apply: (OdakDurations, Int) -> OdakDurations,
    ) {
        private var value = min
        private val valueText: TextView
        private val minus: ImageView
        private val plus: ImageView
        val view: LinearLayout = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = odakDp(52)
        }

        init {
            view.addView(TextView(this@MainActivity).apply {
                setTextAppearance(R.style.Odak_Text_Body)
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            minus = roundButton(R.drawable.odak_ic_minus_line, R.string.odak_stepper_minus) { change(-1) }
            valueText = TextView(this@MainActivity).apply {
                setTextAppearance(R.style.Odak_Text_Title)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(odakDp(72), LinearLayout.LayoutParams.WRAP_CONTENT)
                fontFeatureSettings = "tnum"
            }
            plus = roundButton(R.drawable.odak_ic_plus_line, R.string.odak_stepper_plus) { change(+1) }
            view.addView(minus)
            view.addView(valueText)
            view.addView(plus)
        }

        private fun roundButton(icon: Int, desc: Int, onTap: () -> Unit): ImageView =
            ImageView(this@MainActivity).apply {
                setImageResource(icon)
                setColorFilter(odakColor(R.attr.odak_textPrimary))
                background = OdakGlass.circle(this@MainActivity)
                setPadding(odakDp(9), odakDp(9), odakDp(9), odakDp(9))
                layoutParams = LinearLayout.LayoutParams(odakDp(36), odakDp(36))
                contentDescription = "${getString(desc)}, ${getString(labelRes)}"
                isClickable = true
                isFocusable = true
                odakPressSpring(0.88f)
                setOnClickListener { onTap() }
            }

        private fun change(dir: Int) {
            val s = OdakTimer.current(applicationContext)
            if (!isUntouched(s)) {
                toast(R.string.odak_preset_locked)
                return
            }
            // Small values move by 1 so short breaks stay precise; larger ones by [step]
            val by = if (step > 1 && (value > step || (dir > 0 && value >= step))) step else 1
            val next = if (dir > 0 && by > 1 && value % by != 0) ((value / by) + 1) * by
            else if (dir < 0 && by > 1 && value % by != 0) (value / by) * by
            else value + dir * by
            val v = next.coerceIn(min, max)
            if (v == value) return
            show(v)
            OdakStore.setCustomDurations(this@MainActivity, apply(OdakStore.customDurations(this@MainActivity), v))
            OdakTimer.onDurationsChanged(applicationContext, restartRound = false)
            render(fromTick = false)
        }

        fun show(v: Int) {
            value = v
            valueText.text = "$v ${getString(unitRes)}"
            view.contentDescription = getString(R.string.odak_stepper_desc, getString(labelRes), valueText.text)
        }

        fun setEnabled(enabled: Boolean) {
            val a = if (enabled) 1f else 0.4f
            minus.alpha = a
            plus.alpha = a
        }
    }
}
