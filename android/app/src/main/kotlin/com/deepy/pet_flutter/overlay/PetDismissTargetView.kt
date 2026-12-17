package com.deepy.pet_flutter.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.deepy.pet_flutter.ui.Ui

/** The "drop here to hide until tomorrow" target shown at the bottom while dragging. */
class PetDismissTargetView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val palette = Ui.palette(context)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * density
    }

    var armed: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = 22f * density
        if (armed) {
            bgPaint.color = palette.danger
            ringPaint.color = withAlpha(palette.bg, 0.55f)
            crossPaint.color = palette.bg
        } else {
            bgPaint.color = withAlpha(palette.ink, 0.86f)
            ringPaint.color = withAlpha(palette.surface, 0.70f)
            crossPaint.color = palette.surface
        }
        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        val d = if (armed) 9f * density else 7.5f * density
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, crossPaint)
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, crossPaint)
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((Color.alpha(color) * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}
