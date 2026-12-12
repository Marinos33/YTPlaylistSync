package com.marinos33.ytplaylistsync.ui.playlist

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View

/**
 * Background of a playlist: the color of its cover, which a stronger tone fills as the sync goes on.
 * The fill starts after the cover, [coverWidth] pixels from the start, as it would be hidden behind it.
 */
class SleeveDrawable(private val cornerRadius: Float, private val coverWidth: Int = 0) : Drawable() {
    private val base = Paint()
    private val fill = Paint()
    private var fraction = 0f
    private var animator: ValueAnimator? = null

    fun setColors(baseColor: Int, fillColor: Int) {
        base.color = baseColor
        fill.color = fillColor
        invalidateSelf()
    }

    fun setProgress(target: Float, animate: Boolean) {
        animator?.cancel()
        // only ever fills up, going back means that something else is displayed
        if (animate && target > fraction) {
            animator = ValueAnimator.ofFloat(fraction, target).setDuration(400).apply {
                addUpdateListener {
                    fraction = it.animatedValue as Float
                    invalidateSelf()
                }
                start()
            }
        } else {
            fraction = target
            invalidateSelf()
        }
    }

    override fun draw(canvas: Canvas) {
        val area = bounds
        canvas.drawRect(area, base)
        if (fraction == 0f) return
        val width = coverWidth + (area.width() - coverWidth) * fraction
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            canvas.drawRect(area.right - width, area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat(), fill)
        } else {
            canvas.drawRect(area.left.toFloat(), area.top.toFloat(), area.left + width, area.bottom.toFloat(), fill)
        }
    }

    // the view clips itself to it, cover included
    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, cornerRadius)

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
