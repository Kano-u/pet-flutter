package com.deepy.pet_flutter.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import com.deepy.pet_flutter.pet.Tail
import com.deepy.pet_flutter.ui.Ui
import kotlin.math.ceil

/**
 * A plain speech bubble: rounded card in the shared surface colour, a small tail pointing at the
 * pet's body, 14sp text wrapping to a few lines if needed. Drawn transparently over the overlay.
 */
class PetOverlayBubble(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val palette = Ui.palette(context)
    private val padH = 12f * density
    private val padV = 8f * density
    private val radius = 15f * density
    private val tailW = 14f * density
    private val tailH = TAIL_HEIGHT_DP * density

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tailStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private var layout: StaticLayout? = null
    private var cardW = 0
    private var cardH = 0
    private var tail = Tail.DOWN
    private var tailAt = 0

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Measures the card for [text]; returns its width and height in px (without the tail). */
    fun measureContent(text: String, maxCardWidth: Int): Pair<Int, Int> {
        val maxText = (maxCardWidth - 2f * padH).coerceAtLeast(24f * density)
        val natural = ceil(textPaint.measureText(text)).toInt().coerceAtLeast(1)
        val textW = minOf(maxText.toInt(), natural)
        layout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, textW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.12f)
            .build()
        cardW = (layout!!.width + 2f * padH).toInt()
        cardH = (layout!!.height + 2f * padV).toInt()
        return cardW to cardH
    }

    fun bind(tail: Tail, tailAt: Int, cardW: Int, cardH: Int) {
        this.tail = tail
        this.tailAt = tailAt
        this.cardW = cardW
        this.cardH = cardH
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val fill = palette.surface
        val stroke = palette.hairline
        cardPaint.color = fill
        tailPaint.color = fill
        strokePaint.color = stroke
        tailStroke.color = stroke
        textPaint.color = palette.ink

        val (cx, cy) = when (tail) {
            Tail.DOWN -> 0f to 0f
            Tail.UP -> 0f to tailH
            Tail.RIGHT -> 0f to 0f
            Tail.LEFT -> tailH to 0f
        }
        val card = RectF(cx, cy, cx + cardW, cy + cardH)
        canvas.drawRoundRect(card, radius, radius, cardPaint)
        canvas.drawRoundRect(card, radius, radius, strokePaint)

        val path = Path()
        when (tail) {
            Tail.DOWN -> {
                val x = cx + tailAt.coerceIn(tailW.toInt(), (cardW - tailW).toInt())
                path.moveTo(x - tailW / 2f, cy + cardH - 1f)
                path.lineTo(x + tailW / 2f, cy + cardH - 1f)
                path.lineTo(x, cy + cardH + tailH)
            }
            Tail.UP -> {
                val x = cx + tailAt.coerceIn(tailW.toInt(), (cardW - tailW).toInt())
                path.moveTo(x - tailW / 2f, cy + 1f)
                path.lineTo(x + tailW / 2f, cy + 1f)
                path.lineTo(x, cy - tailH)
            }
            Tail.RIGHT -> {
                val y = cy + tailAt.coerceIn(tailW.toInt(), (cardH - tailW).toInt())
                path.moveTo(cx + cardW - 1f, y - tailW / 2f)
                path.lineTo(cx + cardW - 1f, y + tailW / 2f)
                path.lineTo(cx + cardW + tailH, y)
            }
            Tail.LEFT -> {
                val y = cy + tailAt.coerceIn(tailW.toInt(), (cardH - tailW).toInt())
                path.moveTo(cx + 1f, y - tailW / 2f)
                path.lineTo(cx + 1f, y + tailW / 2f)
                path.lineTo(cx - tailH, y)
            }
        }
        path.close()
        canvas.drawPath(path, tailPaint)
        canvas.drawPath(path, tailStroke)

        canvas.save()
        canvas.translate(cx + padH, cy + padV)
        l.draw(canvas)
        canvas.restore()

        // A little erase along the card edge under the tail base merges card and tail.
        if (tail == Tail.RIGHT || tail == Tail.LEFT) {
            val x = if (tail == Tail.RIGHT) cx + cardW - 1f else cx + 1f
            val y = cy + tailAt.coerceIn(tailW.toInt(), (cardH - tailW).toInt())
            canvas.drawLine(x, y - tailW / 2f + 1f, x, y + tailW / 2f - 1f, tailPaint)
        } else {
            val y = if (tail == Tail.DOWN) cy + cardH - 1f else cy + 1f
            val x = cx + tailAt.coerceIn(tailW.toInt(), (cardW - tailW).toInt())
            canvas.drawLine(x - tailW / 2f + 1f, y, x + tailW / 2f - 1f, y, tailPaint)
        }
    }

    companion object {
        const val TAIL_HEIGHT_DP = 8
    }
}
