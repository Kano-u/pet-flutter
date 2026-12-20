package com.deepy.pet_flutter.overlay

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue

/**
 * 悬浮窗的「雾蓝」配色与卡片绘制，取自 dsh-go 的 OverlayViews.kt（OverlayPalette / BubbleBackground）。
 * bubble / 长按菜单 / 拖拽隐藏目标共用同一套色板，明暗跟随系统。
 */
internal class OverlayPalette(
    val fill: Int, val stroke: Int, val ink: Int, val muted: Int, val pressed: Int,
    val accent: Int, val onAccent: Int, val tonal: Int, val onTonal: Int, val danger: Int,
    val surfaceTop: Int, val surfaceBottom: Int, val rim: Int, val hairline: Int, val shadow: Int, val field: Int,
) {
    companion object {
        private val light = OverlayPalette(
            fill = 0xFFFBFCFF.toInt(), stroke = 0xFFDCE0E8.toInt(), ink = 0xFF1E232E.toInt(),
            muted = 0xFF646974.toInt(), pressed = 0xFFE7EBF4.toInt(),
            accent = 0xFF4B67B4.toInt(), onAccent = 0xFFFFFFFF.toInt(), tonal = 0xFFDEE8FF.toInt(), onTonal = 0xFF213262.toInt(),
            danger = 0xFFB3261E.toInt(),
            surfaceTop = 0xFFFDFDFF.toInt(), surfaceBottom = 0xFFF5F7FC.toInt(), rim = 0xE6FFFFFF.toInt(),
            hairline = 0x1F0B152D, shadow = 0x330B152D, field = 0xFFEBEEF5.toInt(),
        )
        private val dark = OverlayPalette(
            fill = 0xFF232730.toInt(), stroke = 0xFF343841.toInt(), ink = 0xFFE6E9F0.toInt(),
            muted = 0xFF9A9EA9.toInt(), pressed = 0xFF2D323C.toInt(),
            accent = 0xFF97B1F0.toInt(), onAccent = 0xFF121C34.toInt(), tonal = 0xFF2E3C5F.toInt(), onTonal = 0xFFD8E1F6.toInt(),
            danger = 0xFFFFB4AB.toInt(),
            surfaceTop = 0xFF2C313C.toInt(), surfaceBottom = 0xFF262A34.toInt(), rim = 0x24FFFFFF,
            hairline = 0x1AFFFFFF, shadow = 0x8C000000.toInt(), field = 0xFF383D49.toInt(),
        )

        fun of(context: Context): OverlayPalette =
            if (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) dark else light
    }
}

internal fun Context.dp(v: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
