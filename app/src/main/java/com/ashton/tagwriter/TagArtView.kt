package com.ashton.tagwriter

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The picture on the writing screen: the back of the phone, and the sticker held against it.
 * READY pulses where the phone's antenna is, WORKING pulses faster, SUCCESS turns the sticker
 * into a tick, and ERROR holds still. With animations turned off in Android's settings it's a
 * still picture that says the same thing.
 */
class TagArtView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    enum class State { READY, WORKING, SUCCESS, ERROR }

    /** Where the antenna is on the phone's back, as fractions from its top left. */
    var antennaX = 0.5f
    var antennaY = 0.36f

    var state = State.READY
        set(value) {
            val changed = field != value
            field = value
            if (changed || animator == null) restart()
        }

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = Path()
    private val part = Path()
    private var animator: ValueAnimator? = null
    private var t = 0f

    private fun restart() {
        animator?.cancel()
        animator = null
        t = if (state == State.SUCCESS) 1f else 0f
        invalidate()
        if (!isAttachedToWindow || !isShown || state == State.ERROR || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            interpolator = LinearInterpolator()
            when (state) {
                State.READY -> { duration = 2400; repeatCount = ValueAnimator.INFINITE }
                State.WORKING -> { duration = 900; repeatCount = ValueAnimator.INFINITE }
                else -> duration = 650
            }
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        // Only run while it can be seen, so an idle app doesn't keep redrawing.
        if (isVisible) restart() else { animator?.cancel(); animator = null }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val h = height - 16 * dp
        val w = min(h * 0.5f, width * 0.6f)
        val left = (width - w) / 2
        val top = 8 * dp
        val r = w * 0.17f

        // The back of a phone.
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(R.color.art_phone)
        c.drawRoundRect(left, top, left + w, top + h, r, r, paint)
        paint.color = context.getColor(R.color.art_phone_edge)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * dp
        c.drawRoundRect(left, top, left + w, top + h, r, r, paint)
        // Camera bar.
        paint.style = Paint.Style.FILL
        val barTop = top + h * 0.085f
        val barH = h * 0.105f
        c.drawRoundRect(left + w * 0.09f, barTop, left + w * 0.91f, barTop + barH, barH / 2, barH / 2, paint)
        paint.color = context.getColor(R.color.art_lens)
        for (i in 0..1) c.drawCircle(left + w * (0.24f + 0.2f * i), barTop + barH / 2, barH * 0.33f, paint)

        val s = w * 0.27f
        // Keep the whole sticker below the camera bar and on the phone.
        val x = left + w * antennaX.coerceIn(0.3f, 0.7f)
        val y = (top + h * antennaY).coerceIn(barTop + barH + s * 1.1f, top + h - s * 1.3f)
        val gold = context.getColor(R.color.gold)

        if (state == State.READY || state == State.WORKING) {
            paint.style = Paint.Style.STROKE
            paint.color = gold
            paint.strokeWidth = 2.5f * dp
            val animated = animator != null
            for (i in 0..2) {
                val p = if (animated) (t + i / 3f) % 1f else (i + 1) / 4f
                paint.alpha = ((1 - p) * 190).toInt()
                c.drawCircle(x, y, s * (1 + p * 1.25f), paint)
            }
            paint.alpha = 255
        }
        when (state) {
            State.SUCCESS -> {
                val pop = 1f + 0.16f * sin(PI * min(1f, t * 1.4f)).toFloat()
                paint.style = Paint.Style.STROKE
                paint.color = gold
                paint.strokeWidth = 3 * dp
                paint.alpha = ((1 - t) * 220).toInt()
                c.drawCircle(x, y, s * (1.1f + t * 1.5f), paint)
                paint.alpha = 255
                val sr = s * 1.2f * pop
                Sticker.draw(c, x, y, sr, gold, context.getColor(R.color.gold_deep), waves = false)
                tick.reset()
                tick.moveTo(x - sr * 0.4f, y + sr * 0.02f)
                tick.lineTo(x - sr * 0.1f, y + sr * 0.32f)
                tick.lineTo(x + sr * 0.42f, y - sr * 0.3f)
                val m = PathMeasure(tick, false)
                part.reset()
                m.getSegment(0f, m.length * ((t - 0.25f) / 0.6f).coerceIn(0f, 1f), part, true)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeWidth = sr * 0.17f
                paint.color = context.getColor(R.color.art_lens)
                c.drawPath(part, paint)
            }
            State.ERROR -> Sticker.drawEmpty(c, x, y, s * 1.1f, gold)
            else -> {
                // The sticker drifts in to touch the phone, and back out.
                val lift = if (animator != null && state == State.READY) sin(2 * PI * t).toFloat() else 0f
                Sticker.draw(c, x, y, s * (1f + 0.05f * lift), gold, context.getColor(R.color.gold_deep))
            }
        }
    }
}
