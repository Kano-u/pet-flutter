package com.deepy.pet_flutter.overlay

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import com.petterp.floatingx.core.FxControl
import com.petterp.floatingx.core.config.FxContent
import io.flutter.FlutterInjector
import io.flutter.embedding.android.FlutterView
import io.flutter.embedding.android.TransparencyMode
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineGroup
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * 桌宠消息悬浮窗宿主：一个独立 FlutterEngine 跑 Dart 的 `overlayMain`，
 * 用可调大小的透明 FlutterView 窗口渲染纯文字气泡与 dsh-ui 卡片。
 * 窗口由 FloatingX 的 SystemHost 承载；位置、可见性、TTL 和触摸规则仍由
 * [PetOverlayEngine] 决定，这里只负责窗口内容尺寸、透明度/焦点属性与通道。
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
        fun onVisualDismiss(id: String)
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
    private val density = context.resources.displayMetrics.density
    private var engine: FlutterEngine? = null
    private var view: FlutterView? = null
    private var control: FxControl? = null
    private var props: FxWindowPropsFeature? = null
    @Volatile
    private var channel: MethodChannel? = null
    private var currentId: String? = null
    private var currentKind: String? = null
    private var currentInteractive = false
    private var focusRequested = false
    private var pendingShow: ShowRequest? = null

    /** Position/size the native side wants; revealed after FlutterView finishes laying out at a new size. */
    private var targetX = WARMUP_X
    private var targetY = WARMUP_Y
    private var lastX = WARMUP_X
    private var lastY = WARMUP_Y
    private var revealPending = false

    val isReady: Boolean get() = ready
    @Volatile
    private var ready = false

    /** Starts the secondary engine and an invisible 1×1 FloatingX window so the first message is fast. */
    fun start() {
        if (engine != null) return
        var newEngine: FlutterEngine? = null
        var newView: FlutterView? = null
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
            newEngine = engine
            val view = FlutterView(context, TransparencyMode.transparent).apply {
                setBackgroundColor(Color.TRANSPARENT)
                isFocusable = true
                isFocusableInTouchMode = true
                layoutParams = FrameLayout.LayoutParams(1, 1)
            }
            newView = view
            view.attachToFlutterEngine(engine)
            val channel = MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
            channel.setMethodCallHandler { call, result -> onDartCall(call, result) }

            val feature = FxWindowPropsFeature().apply {
                alpha = 0f
                touchable = false
                focusable = false
            }
            feature.onSizeChanged = { onContentLaidOut() }
            val ctrl = installSystemWindow(
                FX_TAG_BUBBLE,
                context,
                FxContent.view(view),
                feature,
                passiveSystemGesture(),
            )
            if (ctrl == null || !feature.attached) {
                runCatching { ctrl?.cancel() }
                feature.onSizeChanged = null
                throw IllegalStateException("overlay bubble window add failed")
            }
            feature.apply()
            this.engine = engine
            this.view = view
            this.channel = channel
            this.props = feature
            this.control = ctrl
            targetX = WARMUP_X
            targetY = WARMUP_Y
            lastX = WARMUP_X
            lastY = WARMUP_Y
            runCatching { ctrl.moveTo(WARMUP_X.toFloat(), WARMUP_Y.toFloat(), false) }
            runCatching { ctrl.show() }
        } catch (e: Throwable) {
            runCatching { newView?.detachFromFlutterEngine() }
            runCatching { newEngine?.destroy() }
            engine = null
            view = null
            channel = null
            control = null
            props = null
            ready = false
            android.util.Log.w("PetVisual", "overlay FlutterEngine unavailable", e)
        }
    }

    /**
     * Asks the Dart renderer (the real parser) whether [source] is a drawable view.
     * Returns null when it parses (or when the engine is not ready yet: the caller
     * stays optimistic) or the issue text ("path：message") when it does not.
     *
     * Safe to call from an MCP worker thread: the reply is delivered on the platform
     * thread and the caller waits here, never blocking the main thread.
     */
    fun validate(source: String, timeoutMs: Long = 1_500L): String? {
        if (!ready) return null
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val latch = CountDownLatch(1)
        val problem = AtomicReference<String?>()
        val failed = AtomicBoolean(false)
        // Start the channel call on the main thread (Flutter's platform messenger expects it)
        // and wait here on the caller's worker thread; the reply comes back on main too.
        val posted = main.post {
            val ch = channel
            if (ch == null) {
                latch.countDown()
                return@post
            }
            try {
                ch.invokeMethod(
                    "validate",
                    mapOf("source" to source),
                    object : MethodChannel.Result {
                        override fun success(result: Any?) {
                            problem.set(result as? String)
                            latch.countDown()
                        }

                        override fun error(errorCode: String, errorMessage: String?, errorDetails: Any?) {
                            failed.set(true)
                            latch.countDown()
                        }

                        override fun notImplemented() {
                            failed.set(true)
                            latch.countDown()
                        }
                    },
                )
            } catch (_: Throwable) {
                failed.set(true)
                latch.countDown()
            }
        }
        if (!posted) return null
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            android.util.Log.w("PetVisual", "validate timed out after ${timeoutMs}ms")
            return null
        }
        return if (failed.get()) null else problem.get()
    }

    fun show(req: ShowRequest) {
        if (engine == null) start()
        if (control == null) return
        if (!ready) {
            pendingShow = req
            return
        }
        currentId = req.id
        currentKind = req.kind
        currentInteractive = req.interactive
        focusRequested = false
        revealPending = false
        // Measure in a loose, invisible window first: the Dart host reports the natural size.
        val initW = (req.maxWidthDp * density).roundToInt().coerceAtLeast(1)
        val initH = (req.maxHeightDp * density).roundToInt().coerceAtLeast(1)
        targetX = 0
        targetY = 0
        applyWindow(alpha = 0f, touchable = false, focusable = false)
        moveToTarget(force = true)
        setContentSize(initW, initH, reveal = false)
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
        targetX = x
        targetY = y
        // Plain speech bubbles take touches too (tap to dismiss): besides being nicer,
        // some ROMs dim non-touchable overlay windows, which made the bubble see-through.
        setContentSize(width.coerceAtLeast(1), height.coerceAtLeast(1), reveal = true)
        if (currentKind == "text") {
            invoke("placement", mapOf("id" to id, "tail" to (tail ?: "down"), "tailAt" to (tailAtPx / density.toDouble())))
        }
    }

    /** Updates only flags (focus / IME) without touching geometry. */
    fun setFocusable(id: String?, focused: Boolean) {
        if (id != null && id != currentId) return
        if (currentId == null) return
        focusRequested = focused
        val allow = currentKind == "view" && focused && !revealPending
        val f = props ?: return
        if (f.focusable == allow) return
        f.focusable = allow
        f.softInputMode = if (allow) FX_SOFT_INPUT_FOCUSED else FX_SOFT_INPUT_NONE
        f.apply()
        if (allow) view?.requestFocus() else view?.clearFocus()
    }

    fun clear(id: String? = null) {
        if (id != null && id != currentId) return
        pendingShow = null
        currentId = null
        currentKind = null
        currentInteractive = false
        focusRequested = false
        revealPending = false
        invoke("clear", if (id != null) mapOf("id" to id) else null)
        targetX = WARMUP_X
        targetY = WARMUP_Y
        applyWindow(alpha = 0f, touchable = false, focusable = false)
        moveToTarget(force = true)
        setContentSize(1, 1, reveal = false)
        view?.clearFocus()
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        currentId = null
        pendingShow = null
        revealPending = false
        channel?.setMethodCallHandler(null)
        channel = null
        val c = control
        val f = props
        val v = view
        control = null
        props = null
        view = null
        f?.onSizeChanged = null
        f?.onAttachState = null
        runCatching { c?.cancel() }
        if (v != null) runCatching { v.detachFromFlutterEngine() }
        engine?.let { runCatching { it.destroy() } }
        engine = null
        ready = false
    }

    private fun onDartCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "ready" -> {
                ready = true
                // 独立引擎没有 Activity 生命周期：默认停在 detached，SchedulerBinding.framesEnabled=false，
                // 后台时点击选项/回复后的 setState 不会出帧，界面要等下一次原生重排才刷新。告诉它已恢复。
                engine?.lifecycleChannel?.appIsResumed()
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
            "dismiss" -> {
                val id = call.argument<String>("id")
                if (id != null && id == currentId) listener.onVisualDismiss(id)
                result.success(true)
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

    private fun moveToTarget(force: Boolean) {
        val c = control ?: return
        if (!force && targetX == lastX && targetY == lastY) return
        lastX = targetX
        lastY = targetY
        runCatching { c.moveTo(targetX.toFloat(), targetY.toFloat(), false) }
    }

    private fun applyWindow(alpha: Float, touchable: Boolean, focusable: Boolean) {
        val f = props ?: return
        f.alpha = alpha
        f.touchable = touchable
        f.focusable = focusable
        f.softInputMode = if (focusable) FX_SOFT_INPUT_FOCUSED else FX_SOFT_INPUT_NONE
        f.apply()
    }

    /**
     * Resizes the FlutterView. With [reveal], the window stays invisible until the new size has
     * actually been laid out (see [onContentLaidOut]), so a card never flashes at the stale size/pos.
     */
    private fun setContentSize(w: Int, h: Int, reveal: Boolean) {
        val v = view ?: return
        val lp = v.layoutParams
        val next = (lp as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(w, h)
        val changed = next.width != w || next.height != h
        if (changed) {
            next.width = w
            next.height = h
            v.layoutParams = next
            v.requestLayout()
        }
        if (!reveal) {
            revealPending = false
            return
        }
        if (!changed && v.width == w && v.height == h) {
            revealPending = false
            moveToTarget(force = true)
            applyWindow(
                alpha = 1f,
                touchable = true,
                focusable = currentKind == "view" && focusRequested,
            )
        } else {
            revealPending = true
            applyWindow(alpha = 0f, touchable = false, focusable = false)
        }
    }

    /**
     * FlutterView finished a layout pass (FloatingX reports the new content size): after an anchor
     * relayout, put the window back on the exact top-left we computed and reveal it if pending.
     */
    private fun onContentLaidOut() {
        val v = view ?: return
        if (v.width <= 0 || v.height <= 0) return
        lastX = targetX
        lastY = targetY
        runCatching { control?.moveTo(targetX.toFloat(), targetY.toFloat(), false) }
        if (revealPending) {
            revealPending = false
            applyWindow(
                alpha = 1f,
                touchable = true,
                focusable = currentKind == "view" && focusRequested,
            )
        }
    }

    companion object {
        private const val CHANNEL = "deepy/pet_visual"
        private const val WARMUP_X = -100
        private const val WARMUP_Y = -100
    }
}
