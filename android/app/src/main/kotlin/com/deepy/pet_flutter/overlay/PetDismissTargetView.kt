package com.deepy.pet_flutter.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * 拖拽时的「×」隐藏目标，取自 dsh-go 的 DismissTargetView（OverlayViews.kt）：
 * 雾蓝圆盘 + 发丝描边 + 墨色叉；悬到上面时放大 1.2 倍（缩放由引擎驱动）。
 */
class PetDismissTargetView(context: Context) : View(context) {
    private val palette = OverlayPalette.of(context)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.fill; style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.stroke; style = Paint.Style.STROKE; strokeWidth = context.dp(1f).coerceAtLeast(1).toFloat()
    }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.ink; style = Paint.Style.STROKE; strokeWidth = context.dp(2f).toFloat(); strokeCap = Paint.Cap.ROUND
    }

    /** Whether the pet is over the target; drives the armed look (engine scales it). */
    var armed = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val c = width / 2f
        val r = c / 1.2f - ring.strokeWidth
        if (armed) {
            disc.color = palette.accent
            ring.color = palette.accent
            cross.color = palette.onAccent
        } else {
            disc.color = palette.fill
            ring.color = palette.stroke
            cross.color = palette.ink
        }
        canvas.drawCircle(c, c, r, disc)
        canvas.drawCircle(c, c, r, ring)
        val a = r * 0.36f
        canvas.drawLine(c - a, c - a, c + a, c + a, cross)
        canvas.drawLine(c - a, c + a, c + a, c - a, cross)
    }
}
