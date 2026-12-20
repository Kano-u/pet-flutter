package com.deepy.pet_flutter.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import io.flutter.FlutterInjector
import io.flutter.embedding.android.FlutterView
import io.flutter.embedding.android.TransparencyMode
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineGroup
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlin.math.roundToInt

/**
 * 桌宠消息悬浮窗宿主：一个独立 FlutterEngine 跑 Dart 的 `overlayMain`，
 * 用可调大小的透明 FlutterView 窗口渲染纯文字气泡与 dsh-ui 卡片。
 * 位置、可见性、TTL 和触摸规则由 [PetOverlayEngine] 决定，这里只负责
 * 窗口管理与 Dart↔原生的通道。
 */
internal class PetVisualHost(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onVisualReady()
        fun onVisualSize(id: String, kind: String, w: Float, h: Float, tailPx: Float, shadePx: Float)
        fun onVisualReply(id: String, text: String)
        fun onVisualFocus(id: String?, focused: Boolean)
    }

    data class ShowRequest(
        val id: String,
        val kind: String,
        val text: String?,
        val source: String?,
        val interactive: Boolean,
        val maxWidthDp: Float,
        val maxHeightDp: Float,
    )

    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private var engine: FlutterEngine? = null
    private var view: FlutterView? = null
    private var params: WindowManager.LayoutParams? = null
    private var channel: MethodChannel? = null
    private var attached = false
    private var currentId: String? = null
    private var currentKind: String? = null
    private var currentInteractive = false
    private var focusRequested = false
    private var pendingShow: ShowRequest? = null

    val isReady: Boolean get() = ready
    private var ready = false

    /** Starts the secondary engine and an invisible 1×1 window so the first message is fast. */
    fun start() {
        if (engine != null) return
        try {
            val loader = FlutterInjector.instance().flutterLoader()
            loader.startInitialization(context.applicationContext)
            loader.ensureInitializationComplete(context.applicationContext, null)
            val entrypoint = DartExecutor.DartEntrypoint(loader.findAppBundlePath(), "overlayMain")
            val options = FlutterEngineGroup.Options(context)
                .setDartEntrypoint(entrypoint)
                // Auto-register plugins before the Dart entrypoint runs (shared_preferences
                // is read immediately by overlay_main to match the app's appearance).
                .setAutomaticallyRegisterPlugins(true)
            val group = FlutterEngineGroup(context)
            val engine = group.createAndRunEngine(options)
            val view = FlutterView(context, TransparencyMode.transparent).apply {
                setBackgroundColor(Color.TRANSPARENT)
                isFocusable = true
                isFocusableInTouchMode = true
            }
            view.attachToFlutterEngine(engine)
            val channel = MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
            channel.setMethodCallHandler { call, result -> onDartCall(call, result) }
            val p = baseParams(1, 1).apply { alpha = 0f }
            attachWindow(view, p, WARMUP_X, WARMUP_Y, 1, 1)
            this.engine = engine
            this.view = view
            this.channel = channel
            this.params = p
        } catch (e: Throwable) {
            runCatching { engine?.destroy() }
            engine = null
            view = null
            channel = null
            params = null
            ready = false
            android.util.Log.w("PetVisual", "overlay FlutterEngine unavailable", e)
        }
    }

    fun show(req: ShowRequest) {
        if (engine == null) start()
        if (!ready) {
            pendingShow = req
            return
        }
        currentId = req.id
        currentKind = req.kind
        currentInteractive = req.interactive
        focusRequested = false
        // Measure in a loose, invisible window first: the Dart host reports the natural size.
        val initW = (req.maxWidthDp * density).roundToInt().coerceAtLeast(1)
        val initH = (req.maxHeightDp * density).roundToInt().coerceAtLeast(1)
        updateWindow(0, 0, initW, initH, alpha = 0f, touchable = false, focusable = false)
        invoke(
            "show",
            mapOf(
                "id" to req.id,
                "kind" to req.kind,
                "text" to req.text,
                "source" to req.source,
                "interactive" to req.interactive,
                "maxWidth" to req.maxWidthDp.toDouble(),
                "maxHeight" to req.maxHeightDp.toDouble(),
            ),
        )
    }

    fun place(id: String, x: Int, y: Int, width: Int, height: Int, tail: String? = null, tailAtPx: Int = 0) {
        if (id != currentId) return
        val touchable = currentKind == "view"
        updateWindow(x, y, width, height, alpha = 1f, touchable = touchable, focusable = touchable && focusRequested)
        if (currentKind == "text") {
            invoke("placement", mapOf("id" to id, "tail" to (tail ?: "down"), "tailAt" to (tailAtPx / density.toDouble())))
        }
    }

    /** Updates only flags (focus / IME) without touching geometry. */
    fun setFocusable(id: String?, focused: Boolean) {
        if (id != null && id != currentId) return
        focusRequested = focused
        val p = params ?: return
        val touchable = currentKind == "view"
        val next = flagsFor(touchable = touchable, focusable = focused)
        if (p.flags != next) {
            p.flags = next
            p.softInputMode = if (focused) {
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            } else {
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
            }
            runCatching { wm.updateViewLayout(view ?: return, p) }
            if (focused) {
                view?.requestFocus()
            } else {
                view?.clearFocus()
            }
        }
    }

    fun clear(id: String? = null) {
        if (id != null && id != currentId) return
        val had = currentId != null
        pendingShow = null
        currentId = null
        currentKind = null
        currentInteractive = false
        focusRequested = false
        invoke("clear", if (id != null) mapOf("id" to id) else null)
        if (had) updateWindow(WARMUP_X, WARMUP_Y, 1, 1, alpha = 0f, touchable = false, focusable = false)
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        currentId = null
        pendingShow = null
        channel?.setMethodCallHandler(null)
        channel = null
        val v = view
        view = null
        params = null
        if (v != null) {
            runCatching { v.detachFromFlutterEngine() }
            if (attached) runCatching { wm.removeView(v) }
        }
        attached = false
        engine?.let { runCatching { it.destroy() } }
        engine = null
        ready = false
    }

    private fun onDartCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "ready" -> {
                ready = true
                listener.onVisualReady()
                pendingShow?.let {
                    pendingShow = null
                    show(it)
                }
                result.success(true)
            }
            "size" -> {
                val id = call.argument<String>("id") ?: return result.success(null)
                if (id != currentId) return result.success(null)
                val kind = call.argument<String>("kind") ?: return result.success(null)
                val w = (call.argument<Number>("w")?.toFloat()) ?: return result.success(null)
                val h = (call.argument<Number>("h")?.toFloat()) ?: return result.success(null)
                val tail = call.argument<Number>("tailPx")?.toFloat() ?: 0f
                val shade = call.argument<Number>("shadePx")?.toFloat() ?: 0f
                listener.onVisualSize(id, kind, w, h, tail, shade)
                result.success(null)
            }
            "reply" -> {
                val id = call.argument<String>("id") ?: return result.success(false)
                val text = call.argument<String>("text") ?: return result.success(false)
                if (id == currentId) listener.onVisualReply(id, text)
                result.success(true)
            }
            "focus" -> {
                val id = call.argument<String>("id")
                val focused = call.argument<Boolean>("focused") == true
                listener.onVisualFocus(id, focused)
                setFocusable(id, focused)
                result.success(null)
            }
            else -> result.notImplemented()
        }
    }

    private fun invoke(method: String, args: Any?) {
        val ch = channel ?: return
        try {
            ch.invokeMethod(method, args)
        } catch (_: Throwable) {
        }
    }

    private fun attachWindow(v: FlutterView, p: WindowManager.LayoutParams, x: Int, y: Int, w: Int, h: Int) {
        p.x = x
        p.y = y
        p.width = w
        p.height = h
        val failure = runCatching { wm.addView(v, p) }.exceptionOrNull()
        attached = failure == null
        if (failure != null) android.util.Log.w("PetVisual", "overlay bubble window add failed", failure)
    }

    private fun updateWindow(x: Int, y: Int, w: Int, h: Int, alpha: Float, touchable: Boolean, focusable: Boolean) {
        val v = view ?: return
        val p = params ?: return
        val allowFocus = touchable && focusable
        p.x = x
        p.y = y
        p.width = w.coerceAtLeast(1)
        p.height = h.coerceAtLeast(1)
        p.flags = flagsFor(touchable, allowFocus)
        p.alpha = alpha
        p.softInputMode = if (allowFocus) {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
        }
        if (attached) runCatching { wm.updateViewLayout(v, p) }
    }

    private fun flagsFor(touchable: Boolean, focusable: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        return flags
    }

    private fun baseParams(w: Int, h: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w,
            h,
            overlayType(),
            flagsFor(touchable = false, focusable = false),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setCanPlayMoveAnimation(false)
            alpha = 0f
        }

    @Suppress("DEPRECATION")
    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    companion object {
        private const val CHANNEL = "deepy/pet_visual"
        private const val WARMUP_X = -100
        private const val WARMUP_Y = -100
    }
}
