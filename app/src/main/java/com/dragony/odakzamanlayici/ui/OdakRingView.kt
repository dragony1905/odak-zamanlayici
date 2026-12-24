package com.dragony.odakzamanlayici.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Matrix
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.dragony.odakzamanlayici.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The timer ring: a thin recessed track, a gradient progress arc with round ends and a glowing
 * knob at its tip, and the time left in the middle with a small label above and below.
 * It never fills the screen: the size follows the width it gets, capped at 300dp.
 */
class OdakRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val stroke = context.odakDpf(12f)
    private val maxSize = context.odakDp(300)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        setShadowLayer(context.odakDpf(4f), 0f, context.odakDpf(1f), 0x40000000)
    }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.odakFont(R.font.inter_semibold)
        isFakeBoldText = false
    }
    private val topPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.odakFont(R.font.inter_semibold)
        letterSpacing = 0.14f
    }
    private val bottomPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.odakFont(R.font.inter_medium)
    }

    private val oval = RectF()
    private val shaderMatrix = Matrix()

    private var colorA = context.odakColor(R.attr.odak_accent, Color.BLUE)
    private var colorB = context.odakColor(R.attr.odak_accent2, colorA)

    /** 0..1, how much of the phase has passed. */
    private var shown = 0f
    private var animator: ValueAnimator? = null

    var timeText: String = "25:00"
        set(v) { if (field != v) { field = v; invalidate() } }
    var topText: String = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    var bottomText: String = ""
        set(v) { if (field != v) { field = v; invalidate() } }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // needed for the knob's shadow
        trackPaint.color = context.odakColor(R.attr.odak_trackFill, 0x14000000)
        timePaint.color = context.odakColor(R.attr.odak_textPrimary, Color.BLACK)
        topPaint.color = colorA
        bottomPaint.color = context.odakColor(R.attr.odak_textMuted, Color.GRAY)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** Arc colors (start, end). Focus uses the accent, breaks a calm green. */
    fun setColors(a: Int, b: Int) {
        if (a == colorA && b == colorB) return
        colorA = a
        colorB = b
        topPaint.color = a
        buildShader()
        invalidate()
    }

    /** Sets the progress; a jump larger than 2% (start, skip, reset) is animated. */
    fun setProgress(p: Float) {
        val target = p.coerceIn(0f, 1f)
        val jump = kotlin.math.abs(target - shown) > 0.02f
        animator?.cancel()
        if (jump && isAttachedToWindow) {
            animator = ValueAnimator.ofFloat(shown, target).apply {
                duration = 520L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            shown = target
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val size = min(if (w > 0) w else maxSize, maxSize)
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val inset = stroke / 2f + context.odakDpf(8f)
        oval.set(inset, inset, w - inset, h - inset)
        timePaint.textSize = w * 0.2f
        topPaint.textSize = w * 0.045f
        bottomPaint.textSize = w * 0.05f
        buildShader()
    }

    private fun buildShader() {
        if (width == 0) return
        val cx = width / 2f
        val cy = height / 2f
        val sg = SweepGradient(cx, cy, intArrayOf(colorA, colorB, colorA), floatArrayOf(0f, 0.75f, 1f))
        shaderMatrix.reset()
        shaderMatrix.setRotate(-90f, cx, cy)
        sg.setLocalMatrix(shaderMatrix)
        arcPaint.shader = sg
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawArc(oval, 0f, 360f, false, trackPaint)

        // Remaining time shrinks clockwise from the top: draw what is left
        val left = 1f - shown
        if (left > 0.001f) {
            val sweep = 360f * left
            canvas.drawArc(oval, -90f + 360f * shown, sweep, false, arcPaint)
        }

        // Knob where the remaining arc starts
        val angle = Math.toRadians((-90f + 360f * shown).toDouble())
        val r = oval.width() / 2f
        val kx = cx + (r * cos(angle)).toFloat()
        val ky = cy + (r * sin(angle)).toFloat()
        glowPaint.color = odakAlpha(colorA, 0.25f)
        canvas.drawCircle(kx, ky, stroke * 1.05f, glowPaint)
        canvas.drawCircle(kx, ky, stroke * 0.62f, knobPaint)

        // Texts
        val timeY = cy - (timePaint.descent() + timePaint.ascent()) / 2f
        canvas.drawText(timeText, cx, timeY, timePaint)
        if (topText.isNotEmpty()) {
            // Digits are about 0.73 of the text size tall: the label sits a little above them
            canvas.drawText(topText.uppercase(), cx, timeY - timePaint.textSize * 0.73f - context.odakDpf(12f), topPaint)
        }
        if (bottomText.isNotEmpty()) {
            canvas.drawText(bottomText, cx, timeY + timePaint.descent() + bottomPaint.textSize * 1.4f, bottomPaint)
        }
        contentDescription = listOf(topText, timeText, bottomText).filter { it.isNotBlank() }.joinToString(", ")
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
