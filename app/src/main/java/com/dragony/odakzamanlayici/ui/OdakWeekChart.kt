package com.dragony.odakzamanlayici.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.dragony.odakzamanlayici.R
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Seven rounded bars for the last seven days, today on the right in the accent gradient,
 * other days in a softer tint. The highest day and today show their minutes on top.
 */
class OdakWeekChart @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var days: List<Pair<LocalDate, Int>> = emptyList()
    private var grow = 1f
    private var animator: ValueAnimator? = null

    private val accent = context.odakColor(R.attr.odak_accent, Color.BLUE)
    private val accent2 = context.odakColor(R.attr.odak_accent2, accent)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.odakColor(R.attr.odak_trackFill, 0x14000000)
    }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = context.odakDpf(12f)
        typeface = context.odakFont(R.font.inter_medium)
        color = context.odakColor(R.attr.odak_textMuted, Color.GRAY)
    }
    private val todayLabelPaint = TextPaint(labelPaint).apply {
        typeface = context.odakFont(R.font.inter_semibold)
        color = context.odakColor(R.attr.odak_textPrimary, Color.BLACK)
    }
    private val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = context.odakDpf(11f)
        typeface = context.odakFont(R.font.inter_semibold)
        color = context.odakColor(R.attr.odak_textPrimary, Color.BLACK)
    }
    private val rect = RectF()

    fun setData(list: List<Pair<LocalDate, Int>>, animate: Boolean) {
        val changed = list != days
        days = list
        if (animate && changed && isAttachedToWindow) {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 700L
                interpolator = DecelerateInterpolator(1.8f)
                addUpdateListener { grow = it.animatedValue as Float; invalidate() }
                start()
            }
        } else if (changed) {
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.odakDp(150))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty()) return
        val locale: Locale = resources.configuration.locales[0]
        val n = days.size
        val labelH = context.odakDpf(22f)
        val valueH = context.odakDpf(18f)
        val top = valueH
        val bottom = height - labelH
        val slot = width.toFloat() / n
        val barW = (slot * 0.46f).coerceAtMost(context.odakDpf(26f))
        val max = (days.maxOf { it.second }).coerceAtLeast(1)
        val maxIndex = days.indexOfFirst { it.second == max }
        val radius = barW / 2f
        val full = bottom - top

        days.forEachIndexed { i, (date, minutes) ->
            val cx = slot * i + slot / 2f
            val isToday = i == n - 1
            rect.set(cx - barW / 2f, top, cx + barW / 2f, bottom)
            canvas.drawRoundRect(rect, radius, radius, emptyPaint)
            if (minutes > 0) {
                val h = (full * minutes / max * grow).coerceAtLeast(barW)
                rect.set(cx - barW / 2f, bottom - h, cx + barW / 2f, bottom)
                barPaint.shader = if (isToday) {
                    LinearGradient(0f, rect.top, 0f, rect.bottom, accent2, accent, Shader.TileMode.CLAMP)
                } else null
                if (!isToday) barPaint.color = odakAlpha(accent, 0.38f)
                canvas.drawRoundRect(rect, radius, radius, barPaint)
                if (isToday || i == maxIndex) {
                    canvas.drawText(minutes.toString(), cx, rect.top - context.odakDpf(5f), valuePaint)
                }
            }
            val name = date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
            canvas.drawText(name, cx, height - context.odakDpf(5f), if (isToday) todayLabelPaint else labelPaint)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
