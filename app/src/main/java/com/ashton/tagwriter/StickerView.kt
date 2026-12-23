package com.ashton.tagwriter

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Draws the gold NFC sticker, shared by the list, the header and the writing screen. */
object Sticker {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(c: Canvas, x: Float, y: Float, r: Float, gold: Int, ink: Int, waves: Boolean = true) {
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        paint.color = gold
        c.drawCircle(x, y, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ink
        paint.strokeWidth = r * 0.05f
        paint.alpha = 90
        c.drawCircle(x, y, r * 0.84f, paint)
        paint.alpha = 255
        if (!waves) return
        paint.strokeWidth = r * 0.12f
        val left = x - r * 0.34f
        for (i in 1..3) {
            val a = r * 0.24f * i
            c.drawArc(left - a, y - a, left + a, y + a, -42f, 84f, false, paint)
        }
    }

    /** An empty, dashed place where a sticker still has to go. */
    fun drawEmpty(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = r * 0.12f
        paint.strokeCap = Paint.Cap.ROUND
        val dash = (2 * Math.PI * r * 0.9 / 24).toFloat()
        paint.pathEffect = DashPathEffect(floatArrayOf(dash, dash), 0f)
        c.drawCircle(x, y, r * 0.9f, paint)
        paint.pathEffect = null
    }
}

/** A keepsake's sticker in a list: gold once written, a dashed outline while it's missing. */
class StickerView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var filled = false
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        if (filled) Sticker.draw(canvas, width / 2f, height / 2f, r, context.getColor(R.color.gold), context.getColor(R.color.gold_deep))
        else Sticker.drawEmpty(canvas, width / 2f, height / 2f, r, context.getColor(R.color.ring_empty))
    }
}
