package com.deepy.pet_flutter.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.widget.LinearLayout
import android.widget.TextView
import com.deepy.pet_flutter.pet.Tail

/**
 * 气泡：dsh-go 的 BubbleView（OverlayViews.kt）去掉对话/问一句后的版本。
 * 雾蓝渐变卡片 + 高光 + 发丝边 + 柔和投影，尾巴与卡片并成一条轮廓，按尾巴方向朝宠物弹出。
 * 文字 14.5sp 常规字重，最多 [MAX_LINES] 行，超出省略。
 */
@SuppressLint("ViewConstructor")
class PetOverlayBubble(context: Context) : LinearLayout(context) {
    private val palette = OverlayPalette.of(context)
    private val bg = BubbleBackground(
        palette,
        radius = context.dp(16f).toFloat(),
        tailW = context.dp(14f).toFloat(),
        tailH = context.dp(7f).toFloat(),
        strokeW = context.dp(1f).coerceAtLeast(1).toFloat(),
        shade = context.dp(SHADE_DP).toFloat(),
    )
    private val padH = context.dp(14f)
    private val padV = context.dp(9f)
    private val text = TextView(context).apply {
        textSize = 14.5f
        setTextColor(palette.ink)
        typeface = Typeface.DEFAULT
        setLineSpacing(0f, 1.2f)
        maxLines = MAX_LINES
        ellipsize = TextUtils.TruncateAt.END
    }

    /** One line fits in 240 dp. */
    val maxBubbleWidth: Int get() = context.dp(240f)

    /** How far the tail reaches out of the card. */
    val tailPx: Int get() = bg.tailH.toInt()

    /** The room round the card for its shadow, on every side: the window is this much larger. */
    val shadePx: Int get() = bg.shade.toInt()

    init {
        orientation = VERTICAL
        background = bg
        addView(text, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setTail(0, Tail.DOWN)
    }

    fun bind(value: String) {
        text.text = value
        contentDescription = value
    }

    /**
     * Points the tail [tail]wards, [at] px along that edge of the card; the card grows by [tailPx]
     * on that side, the window by [shadePx] more on every side.
     */
    fun setTail(at: Int, tail: Tail) {
        bg.tailAt = at.toFloat()
        bg.tail = tail
        val t = tailPx
        val s = shadePx
        setPadding(
            s + padH + (if (tail == Tail.LEFT) t else 0), s + padV + (if (tail == Tail.UP) t else 0),
            s + padH + (if (tail == Tail.RIGHT) t else 0), s + padV + (if (tail == Tail.DOWN) t else 0),
        )
        invalidate()
    }

    /** The card's size, the tail and the shadow left out, within [maxBubbleWidth] whichever side the tail is on. */
    fun measureCard(): Pair<Int, Int> {
        val tail = bg.tail ?: Tail.DOWN
        val side = tail == Tail.LEFT || tail == Tail.RIGHT
        val s = 2 * shadePx
        measure(
            MeasureSpec.makeMeasureSpec(maxBubbleWidth + s + if (side) tailPx else 0, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return when (tail) {
            Tail.DOWN, Tail.UP -> measuredWidth - s to measuredHeight - s - tailPx
            Tail.LEFT, Tail.RIGHT -> measuredWidth - s - tailPx to measuredHeight - s
        }
    }

    companion object {
        /** The bubble's shadow falls this far round it. */
        const val SHADE_DP = 8f

        private const val MAX_LINES = 6
    }
}
