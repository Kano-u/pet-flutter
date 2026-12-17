package com.deepy.pet_flutter.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.deepy.pet_flutter.R

/**
 * 悬浮窗引擎（气泡 / 菜单 / 拖拽隐藏目标）用的语义色与圆角绘制助手。
 * 取自 D:\2\pet 的 ui/UiKit.kt，只保留引擎用到的部分（palette / dp / rounded）。
 */
data class Palette(
    val night: Boolean,
    val bg: Int,
    val surface: Int,
    val ink: Int,
    val muted: Int,
    val faint: Int,
    val hairline: Int,
    val accent: Int,
    val onAccent: Int,
    val accentSoft: Int,
    val perch: Int,
    val track: Int,
    val thumbOff: Int,
    val danger: Int,
    val dangerSoft: Int,
)

object Ui {
    fun palette(context: Context): Palette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        fun c(id: Int) = ContextCompat.getColor(context, id)
        return Palette(
            night = night,
            bg = c(R.color.page_bg),
            surface = c(R.color.surface),
            ink = c(R.color.ink),
            muted = c(R.color.ink_muted),
            faint = c(R.color.ink_faint),
            hairline = c(R.color.divider),
            accent = c(R.color.primary),
            onAccent = c(R.color.on_primary),
            accentSoft = c(R.color.primary_container),
            perch = c(R.color.perch),
            track = c(R.color.track),
            thumbOff = c(R.color.thumb_off),
            danger = c(R.color.danger),
            dangerSoft = c(R.color.danger_container),
        )
    }

    fun dp(context: Context, value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
            .toInt().let { if (it == 0 && value > 0f) 1 else it }

    fun rounded(context: Context, fill: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(context, radiusDp).toFloat()
            if (stroke != null) setStroke(dp(context, strokeDp).coerceAtLeast(1), stroke)
        }
}
