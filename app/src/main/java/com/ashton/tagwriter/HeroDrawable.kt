package com.ashton.tagwriter

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** The cranberry panel at the top of the home screen, with a big sticker peeking in at the corner. */
class HeroDrawable(private val context: Context) : Drawable() {
    private val dp = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.brand) }
    private val clip = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        clip.reset()
        clip.addRoundRect(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            28 * dp, 28 * dp, Path.Direction.CW
        )
        canvas.drawPath(clip, fill)
        canvas.save()
        canvas.clipPath(clip)
        Sticker.draw(
            canvas, b.right - 22 * dp, b.top + 26 * dp, 62 * dp,
            context.getColor(R.color.gold), context.getColor(R.color.gold_deep)
        )
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
