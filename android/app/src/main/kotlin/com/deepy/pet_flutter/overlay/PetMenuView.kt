package com.deepy.pet_flutter.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import com.deepy.pet_flutter.ui.Ui

/**
 * The long-press menu: a compact rounded list with vector icons. The pet forwards its pointer
 * stream while held so a press-slide-release picks a row; releasing in place keeps the menu open
 * for a later tap, and a touch outside closes it without a full-screen interceptor.
 */
class PetMenuView(
    context: Context,
    private val rows: List<MenuRow>,
    private val onChosen: (Int) -> Unit,
    private val onOutside: () -> Unit,
) : LinearLayout(context) {
    data class MenuRow(val label: String, val key: String, @DrawableRes val icon: Int)

    private val palette = Ui.palette(context)
    private val density = resources.displayMetrics.density
    private var highlighted = -1
    private val rowViews = ArrayList<View>()
    private val rowTexts = ArrayList<TextView>()
    private val rowIcons = ArrayList<ImageView>()

    init {
        orientation = VERTICAL
        val pad = (6f * density).toInt()
        setPadding(pad, pad, pad, pad)
        background = Ui.rounded(context, palette.surface, 18f, palette.hairline, 1f)
        elevation = 6f * density
        isClickable = true

        rows.forEachIndexed { i, row ->
            val item = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (48f * density).toInt()
                setPadding((12f * density).toInt(), 0, (16f * density).toInt(), 0)
                isClickable = true
                isFocusable = true
                contentDescription = row.label
                setOnClickListener {
                    highlight(i)
                    onChosen(i)
                }
            }
            val icon = ImageView(context).apply {
                setImageResource(row.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            item.addView(icon, LayoutParams((20f * density).toInt(), (20f * density).toInt()))
            val text = TextView(context).apply {
                text = row.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                includeFontPadding = false
                isSingleLine = true
            }
            item.addView(text, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = (12f * density).toInt()
            })
            item.minimumWidth = WIDTH_DP.dp()
            val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (i == 0) 0 else (2f * density).toInt()
            }
            addView(item, lp)
            rowViews += item
            rowTexts += text
            rowIcons += icon
        }
        paint()
    }

    private fun Int.dp(): Int = (this * density).toInt()

    private fun paint() {
        rowViews.forEachIndexed { i, view ->
            val on = i == highlighted
            view.background = if (on) Ui.rounded(context, palette.accentSoft, 12f) else null
            rowTexts[i].setTextColor(if (on) palette.accent else palette.ink)
            rowTexts[i].setTypeface(Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL))
            rowIcons[i].setColorFilter(if (on) palette.accent else palette.muted, PorterDuff.Mode.SRC_IN)
        }
    }

    private fun highlight(index: Int) {
        if (highlighted == index) return
        highlighted = index
        paint()
        if (index >= 0) hapticTick()
    }

    private fun hapticTick() {
        runCatching {
            val enabled = Settings.System.getInt(
                context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1,
            ) != 0
            if (enabled) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /** Highlights the row under a screen point while the finger is still down on the pet. */
    fun selectAt(rawX: Int, rawY: Int) {
        highlight(indexAt(rawX, rawY))
    }

    /** Release: in place (no row) keeps the menu open (highlight cleared); a cancel never chooses. */
    fun endPointer(rawX: Int, rawY: Int, cancelled: Boolean) {
        val i = if (cancelled) -1 else indexAt(rawX, rawY)
        if (i >= 0) {
            highlight(i)
            onChosen(i)
        } else {
            highlight(-1)
        }
    }

    private fun indexAt(rawX: Int, rawY: Int): Int {
        val loc = IntArray(2)
        rowViews.forEachIndexed { i, view ->
            view.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX < loc[0] + view.width && rawY >= loc[1] && rawY < loc[1] + view.height) {
                return i
            }
        }
        return -1
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_OUTSIDE) {
            onOutside()
            return true
        }
        return super.onTouchEvent(event)
    }

    companion object {
        const val WIDTH_DP = 186
    }
}
