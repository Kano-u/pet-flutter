package com.deepy.pet_flutter.overlay

import android.content.Context
import android.view.MotionEvent
import android.view.WindowManager
import com.petterp.floatingx.core.FloatingX
import com.petterp.floatingx.core.FxControl
import com.petterp.floatingx.core.config.FxContent
import com.petterp.floatingx.core.feature.FxFeature
import com.petterp.floatingx.core.feature.FxFeatureScope
import com.petterp.floatingx.core.gesture.FxDrag
import com.petterp.floatingx.core.gesture.FxGesture
import com.petterp.floatingx.core.layout.FxSize
import com.petterp.floatingx.system.container.FxWindowContainer
import com.petterp.floatingx.system.permission.FxPermissionStrategy
import com.petterp.floatingx.system.systemHost

/** FloatingX 全局浮窗 tag：一个进程内每个悬浮窗组件各占一个。 */
internal const val FX_TAG_PET = "pet"
internal const val FX_TAG_MENU = "pet-menu"
internal const val FX_TAG_DISMISS = "pet-dismiss"
internal const val FX_TAG_BUBBLE = "pet-bubble"

/**
 * 系统浮窗的窗口属性特性：FloatingX 负责宿主的挂载/摘除与内容尺寸变化，
 * 这里补上业务需要的窗口级开关（透明度、触摸穿透、可聚焦 / 输入法）。
 *
 * 内容尺寸变化时先广播 [onSizeChanged]，调用方可以在这一拍里把窗口重新摆到
 * 期望的精确坐标（FloatingX 的锚点定位会按新尺寸保持贴边，宠物画格/气泡测量
 * 需要的是「静止原点不动」）。
 */
internal class FxWindowPropsFeature : FxFeature {
    var alpha: Float = 1f
    var touchable: Boolean = true
    var focusable: Boolean = false
    var softInputMode: Int = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
    var extraFlags: Int = 0
    var onSizeChanged: (() -> Unit)? = null
    var onAttachState: ((Boolean) -> Unit)? = null
    /** FLAG_WATCH_OUTSIDE_TOUCH 的 ACTION_OUTSIDE 由容器根 View 收到，转给窗口内容处理。 */
    var onOutsideTouch: (() -> Unit)? = null

    var attached: Boolean = false
        private set

    private var scope: FxFeatureScope? = null

    val container: FxWindowContainer? get() = scope?.container as? FxWindowContainer

    override fun onAttach(scope: FxFeatureScope) {
        this.scope = scope
        val c = scope.container as? FxWindowContainer
        attached = c?.isAttachedToWm == true
        onAttachState?.invoke(attached)
        c?.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                onOutsideTouch?.invoke()
                true
            } else {
                false
            }
        }
        apply()
    }

    override fun onDetach() {
        (scope?.container as? FxWindowContainer)?.setOnTouchListener(null)
        attached = false
        scope = null
    }

    override fun onContentSizeChanged(size: FxSize) {
        onSizeChanged?.invoke()
    }

    /** 把 [alpha] / [touchable] / [focusable] / [softInputMode] 写进窗口 LayoutParams 并刷新。 */
    fun apply() {
        val c = container ?: return
        val p = c.windowParams
        p.alpha = alpha
        p.flags = flagsFor(touchable, focusable)
        p.softInputMode = softInputMode
        if (c.isAttachedToWm) {
            runCatching {
                val wm = c.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                wm.updateViewLayout(c, p)
            }
        }
    }

    private fun flagsFor(touchable: Boolean, focusable: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            extraFlags
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        return flags
    }
}

/**
 * 安装一个基于 FloatingX SystemHost 的系统浮窗。
 *
 * - 权限由 [PetOverlayEngine] / 授权页统一管理，这里用 Skip 策略直接挂窗口，
 *   挂载失败（权限被撤销等）会体现在 [FxWindowPropsFeature.attached] 为 false。
 * - 关闭 safeArea 并允许四边 overflow：坐标由调用方按自己的安全区和宠物几何算出，
 *   需要支持贴边半隐 / 越界测试 / 离屏预热（-100, -100）。
 * - 关闭 FloatingX 自带手势（点击/长按/拖动）与内置动画：宠物的触摸语义、拖拽隐藏
 *   目标和菜单动画都有自己的实现，FloatingX 只接管窗口生命周期与锚点布局。
 */
internal fun installSystemWindow(
    tag: String,
    context: Context,
    content: FxContent,
    feature: FxWindowPropsFeature,
    gesture: FxGesture,
    extraFlags: Int = 0,
): FxControl? {
    feature.extraFlags = extraFlags
    val appContext = context.applicationContext
    return runCatching {
        FloatingX.install(tag) {
            content(content)
            safeArea = false
            overflow(top = true, bottom = true, left = true, right = true)
            gesture(gesture)
            addFeature(feature)
            systemHost(appContext) {
                permission(FxPermissionStrategy.Skip)
                layoutParams { lp ->
                    if (extraFlags != 0) lp.flags = lp.flags or extraFlags
                }
            }
        }
    }.getOrNull()
}

/** 关闭键盘焦点时用的窗口软键盘模式。 */
internal const val FX_SOFT_INPUT_NONE = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
internal const val FX_SOFT_INPUT_FOCUSED =
    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE

/**
 * 内容自己处理触摸（宠物 / 菜单 / FlutterView）：FloatingX 不抢点击、长按和拖动，
 * 但窗口仍然可触摸，事件照常落到内容 View 上。
 */
internal fun passiveSystemGesture(): FxGesture =
    FxGesture(click = false, longPress = false, drag = FxDrag.DISABLED, touchable = true)
