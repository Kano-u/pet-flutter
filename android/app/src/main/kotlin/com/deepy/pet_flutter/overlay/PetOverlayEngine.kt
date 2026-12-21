package com.deepy.pet_flutter.overlay

import android.animation.Animator
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.deepy.pet_flutter.MainActivity
import com.deepy.pet_flutter.Motion
import com.deepy.pet_flutter.R
import com.deepy.pet_flutter.data.PetPrefs
import com.deepy.pet_flutter.pet.Decision
import com.deepy.pet_flutter.pet.Dock
import com.deepy.pet_flutter.pet.DropAim
import com.deepy.pet_flutter.pet.EdgeSnap
import com.deepy.pet_flutter.pet.OverlayMachine
import com.deepy.pet_flutter.pet.PetFrames
import com.deepy.pet_flutter.pet.PetAnimation
import com.deepy.pet_flutter.pet.PetPlayer
import com.deepy.pet_flutter.pet.PetPush
import com.deepy.pet_flutter.pet.PetRuntime
import com.deepy.pet_flutter.pet.PetSprites
import com.deepy.pet_flutter.pet.PetView
import com.deepy.pet_flutter.pet.PetWheelGeometry
import com.deepy.pet_flutter.pet.SafeArea
import com.deepy.pet_flutter.pet.Side
import com.deepy.pet_flutter.pet.Tail
import com.deepy.pet_flutter.pet.TuckRules
import com.deepy.pet_flutter.pet.Visibility
import com.deepy.pet_flutter.pet.WindowPos
import com.petterp.floatingx.core.FxControl
import com.petterp.floatingx.core.config.FxContent
import com.petterp.floatingx.core.gesture.FxDrag
import com.petterp.floatingx.core.gesture.FxGesture
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Owns the floating pet: loads the pack, drives the visibility rules, draws frames,
 * handles gestures, bubbles, the long-press menu and dragging to hide.
 */
class PetOverlayEngine(private val context: Context) {
    companion object {
        const val TUCK_AFTER_MS = 30_000L
        const val LEAN_DEG = 8f
        const val MENU_MS = 8_000L
        const val TARGET_DP = 56f
        const val TARGET_GAP_DP = 28f
        const val BUBBLE_DP = 250f
        const val ROAM_MIN_GAP_MS = 15_000L
        const val ROAM_MAX_GAP_MS = 40_000L
        const val ROAM_IDLE_MS = 10_000L
        const val ROAM_MOVE_MS = 700L
    }

    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = PetPrefs(context)
    private var density = context.resources.displayMetrics.density
    private val random = Random.Default
    private val worker = Executors.newSingleThreadExecutor()

    private val sprites = PetSprites(context) { it }
    private val machine = OverlayMachine()
    private var dock = Dock(Side.RIGHT, 0.72f)

    private var loaded: PetSprites.Loaded? = null
    private var loadedKey: String? = null
    private var packGeneration = 0
    private var player = PetPlayer()
    private var runtime: PetRuntime? = null

    private var started = false
    private var evaluating = false
    private var reevaluate = false
    private var interactive = true
    private var packFailed = false

    private var petView: PetView? = null
    private var petControl: FxControl? = null
    private var petFeature: FxWindowPropsFeature? = null
    /** Last window position handed to FloatingX; used to skip repeated moveTo calls. */
    private var petWindowX = 0
    private var petWindowY = 0
    private var rest = WindowPos(0, 0)
    /** Desired dim state from the latest display decision. */
    private var dimmed = false
    private var dimAnim: ValueAnimator? = null
    /** The window waiting for its first valid frame before the entrance plays. */
    private var entranceView: PetView? = null
    private var entrancePending = false
    private var entranceAnim: ValueAnimator? = null
    private var hostFailed = false
    private var lastCanDraw = false

    private var lastActivityAt = 0L
    private var tucked = false
    private var peeking = false
    private var moveAnim: ValueAnimator? = null
    private var peekWait: Runnable? = null
    private var peekBack: Runnable? = null
    private var tickRunnable: Runnable? = null
    private var autoTuckApplied = false
    private var pressed = false
    private var detaching = false
    private var lastArea: SafeArea? = null
    private var lastStateKey: String? = null
    private var lastReactionKey: String? = null
    private var frameRun: Runnable? = null

    private var dragging = false
    private var dragRestStart = WindowPos(0, 0)
    private var dropRest = WindowPos(0, 0)
    private val dropAim = DropAim()
    private var dragArea: SafeArea? = null
    private var dragDx = 0
    private var dragDy = 0
    private var dragAllowLeft = 0
    private var dragAllowRight = 0
    private var dismissTarget: PetDismissTargetView? = null
    private var dismissControl: FxControl? = null
    private var targetCenter = WindowPos(0, 0)
    @Volatile
    private var visualHost: PetVisualHost? = null
    private val replies = VisualReplies()
    private var bubbleId: String? = null
    private var bubbleText: String? = null
    private var bubbleSource: String? = null
    private var bubbleInteractive = false
    private var bubbleKind: String? = null
    private var bubbleMeasured: BubbleMeasured? = null

    private data class BubbleMeasured(val w: Float, val h: Float, val tailPx: Float, val shadePx: Float)

    private val visualListener = object : PetVisualHost.Listener {
        override fun onVisualReady() {}

        override fun onVisualSize(id: String, kind: String, w: Float, h: Float, tailPx: Float, shadePx: Float) {
            if (id != bubbleId) return
            bubbleMeasured = BubbleMeasured(w, h, tailPx, shadePx)
            placeBubble(id)
        }

        override fun onVisualReply(id: String, text: String) {
            if (id == bubbleId) replies.recordReply(id, text)
        }

        override fun onVisualFocus(id: String?, focused: Boolean) {}

        override fun onVisualDismiss(id: String) {
            if (id != bubbleId) return
            clearBubble("dismissed")
            runtime?.dismissBubble()
            evaluate()
        }
    }

    private var menuView: PetMenuView? = null
    private var menuControl: FxControl? = null
    private var closingMenu: PetMenuView? = null
    private var closingMenuControl: FxControl? = null
    private var menuWait: Runnable? = null
    private var dragHintShown = false

    private val listener = object : PetView.Listener {
        override fun onPressStart() = pressStart()
        override fun onPressEnd() = pressEnd()
        override fun onDragStart() = startDrag()
        override fun onDrag(dx: Int, dy: Int) = dragBy(dx, dy)
        override fun onDragEnd(velocityX: Float) = endDrag(velocityX)
        override fun onDragCancel() = cancelDrag()
        override fun onPoke(leftHalf: Boolean, x: Float, y: Float) = poke(leftHalf)
        override fun onTap(leftHalf: Boolean) = tickle()
        override fun onLongPress(rawX: Float?, rawY: Float?) = openMenu(rawX, rawY)
        override fun onMenuMove(rawX: Float, rawY: Float) {
            menuView?.movePointer(rawX, rawY)
        }
        override fun onMenuEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
            menuView?.endPointer(rawX, rawY, cancelled)
            if (menuView != null) scheduleMenuTimeout()
        }
        override fun onShownChanged(shown: Boolean) {}
        override fun onBlendEnd() {
            main.post { frameTick() }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            main.post { interactive = isScreenInteractive(); evaluate() }
        }
    }

    fun start() {
        if (started) return
        started = true
        runtime = PetRuntime(context, prefs) { p -> main.post { handlePush(p) } }
        dock = Dock(if (prefs.side == "left") Side.LEFT else Side.RIGHT, prefs.yFraction.coerceIn(0f, 1f))
        autoTuckApplied = prefs.autoTuck
        pressed = false
        lastArea = null
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(context, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        val host = PetVisualHost(context, visualListener)
        visualHost = host
        host.start()
        reloadPack()
        evaluate()
    }

    fun refresh(reloadPack: Boolean = false) {
        if (!started) {
            start()
            return
        }
        hostFailed = false
        cancelRoam()
        dock = Dock(if (prefs.side == "left") Side.LEFT else Side.RIGHT, prefs.yFraction.coerceIn(0f, 1f))
        val id = prefs.packId
        val key = "$id|${prefs.sizeKey}|$density"
        if (reloadPack || key != loadedKey) {
            if (reloadPack) loadedKey = null
            runtime?.reloadPack()
            reloadPack(force = reloadPack)
        } else {
            runtime?.refreshPrefs()
        }
        if (prefs.quiet) clearBubble()
        applyAutoTuckChange()
        evaluate()
    }

    /** Turning auto-tuck off cancels tuck/peek and restores the full dock; turning it on starts fresh. */
    private fun applyAutoTuckChange() {
        val autoNow = prefs.autoTuck
        if (autoNow == autoTuckApplied) return
        autoTuckApplied = autoNow
        if (autoNow) {
            lastActivityAt = SystemClock.uptimeMillis()
            return
        }
        val wasOff = tucked || peeking
        cancelPeek()
        tucked = false
        peeking = false
        petView?.lean = 0f
        if (dragging) return
        if (wasOff) {
            cancelMove()
            if (petView != null) {
                animateRest(dockedRest(dock, safeArea()), 200L) { evaluate() }
            }
        }
    }

    /** Display size, cutout or density changed: rebuild positions without saving a transient state. */
    fun onConfigurationChanged() {
        if (!started) return
        val prevArea = lastArea
        val newDensity = context.resources.displayMetrics.density
        val area = safeArea()
        val densityChanged = newDensity != density
        if (!densityChanged && prevArea == area) return
        density = newDensity
        if (dragging) {
            cancelDrag()
        } else {
            cancelRoam()
            cancelMove()
            cancelPeek()
            dismissMenu(false)
            if (tucked && !prefs.autoTuck) {
                tucked = false
                peeking = false
                petView?.lean = 0f
            }
        }
        if (densityChanged) {
            reloadPack()
            return
        }
        val l = loaded
        val v = petView
        if (l != null && v != null) {
            rest = if (tucked) tuckedRest(dock, area) else dockedRest(dock, area, l)
            applyRest()
            bubbleId?.let { if (bubbleMeasured != null) placeBubble(it) }
        }
        evaluate()
    }
    // ---- Agent control (MCP) ---------------------------------------------------------------------

    private fun runningRuntime(): PetRuntime =
        runtime?.takeIf { started } ?: throw IllegalStateException("桌宠未运行")

    private fun visibilityName(v: Visibility): String = when (v) {
        Visibility.SHOWN -> "shown"
        Visibility.HIDDEN -> "hidden"
        Visibility.PAUSED -> "paused"
    }

    fun agentSnapshot(): AgentSnapshot {
        val rt = runningRuntime()
        val now = SystemClock.uptimeMillis()
        val state = rt.agentState(now)
        val decision = machine.peek(now)
        val bubble = rt.currentBubble(now)
        val pack = loaded?.pack
        return AgentSnapshot(
            petName = pack?.name,
            packId = if (pack != null) prefs.packId else null,
            visibility = visibilityName(decision.visibility),
            visibilityReason = decision.why,
            state = state.state,
            tier = state.tier,
            stateExpiresInMs = state.expiresInMs,
            quiet = prefs.quiet,
            bubble = if (prefs.quiet) null else bubble?.let {
                AgentBubbleSnapshot(it.text, it.remaining(now), view = it.source != null)
            },
            lastReply = replies.lastReply()?.let { AgentReplySnapshot(it.cardId, it.text, it.atMs) },
        )
    }

    fun setAgentState(state: String, tier: Int, ttlSeconds: Int?): AgentSnapshot {
        val rt = runningRuntime()
        rt.setAgentState(state, tier, ttlSeconds)
        return agentSnapshot()
    }

    fun sayAgent(text: String, ttlSeconds: Int): AgentSayResult {
        val rt = runningRuntime()
        val now = SystemClock.uptimeMillis()
        if (prefs.quiet) return AgentSayResult(false, "quiet", null, null)
        val decision = machine.peek(now)
        if (decision.visibility != Visibility.SHOWN) {
            val why = "${visibilityName(decision.visibility)}: ${decision.why}"
            return AgentSayResult(false, null, why, null)
        }
        if (!rt.sayAgent(text, ttlSeconds)) {
            return AgentSayResult(false, "quiet", null, null)
        }
        val slot = rt.currentBubble(now)
        return AgentSayResult(true, null, null, slot?.remaining(now))
    }

    fun showView(source: String, ttlSeconds: Int): AgentSayResult {
        val rt = runningRuntime()
        val now = SystemClock.uptimeMillis()
        if (prefs.quiet) return AgentSayResult(false, "quiet", null, null)
        val decision = machine.peek(now)
        if (decision.visibility != Visibility.SHOWN) {
            val why = "${visibilityName(decision.visibility)}: ${decision.why}"
            return AgentSayResult(false, null, why, null)
        }
        if (!rt.showView(source, ttlSeconds)) {
            return AgentSayResult(false, "quiet", null, null)
        }
        val slot = rt.currentBubble(now)
        // Register before the posted publish/evaluate runs so an immediate
        // pet_wait_reply for this card id does not see an unknown card.
        slot?.id?.let { replies.activate(it) }
        return AgentSayResult(true, null, null, slot?.remaining(now), cardId = slot?.id)
    }

    /**
     * Asks the overlay renderer to parse [source] before showing it. May be called
     * from an MCP worker thread; null when the renderer is unavailable/not ready.
     */
    fun validateViewSource(source: String): String? = visualHost?.validate(source)

    /** Blocks the MCP worker (never the main thread) until the user answers or the card goes. */
    fun waitReply(cardId: String?, timeoutSeconds: Int): AgentWaitResult {
        val outcome = replies.wait(cardId, timeoutSeconds.coerceIn(0, 60) * 1000L)
        return AgentWaitResult(outcome.replied, outcome.cardId, outcome.text, outcome.reason)
    }

    fun destroy() {
        started = false
        runtime?.reset()
        runtime = null
        runCatching { context.unregisterReceiver(screenReceiver) }
        main.removeCallbacksAndMessages(null)
        cancelRoam()
        cancelPeek()
        cancelMove()
        detachVisuals()
        replies.shutdown()
        visualHost?.destroy()
        visualHost = null
        bubbleId = null
        bubbleText = null
        bubbleSource = null
        bubbleMeasured = null
        loaded?.release()
        loaded = null
        pressed = false
        dragging = false
        dragArea = null
        worker.shutdownNow()
    }

    // ---- pack loading ----------------------------------------------------------------------------

    private fun reloadPack(force: Boolean = false) {
        val id = prefs.packId
        val sizeKey = prefs.sizeKey
        val key = "$id|$sizeKey|$density"
        if (!force && key == loadedKey) return
        loadedKey = key
        machine.hasPet = false
        val gen = ++packGeneration
        if (id == "none") {
            packFailed = false
            swapLoaded(id, sizeKey, null, gen)
            return
        }
        worker.execute {
            val result = runCatching {
                sprites.load(id, worker) { pack -> pack.screenScale(sizeKey, density) }?.also { it.warmResident() }
            }.getOrNull()
            main.post {
                if (!started || gen != packGeneration) {
                    result?.release()
                    return@post
                }
                swapLoaded(id, sizeKey, result, gen, failed = result == null && id != "none")
            }
        }
    }

    private fun swapLoaded(
        id: String,
        sizeKey: String,
        next: PetSprites.Loaded?,
        gen: Int,
        failed: Boolean = false,
    ) {
        if (gen != packGeneration) {
            next?.release()
            return
        }
        detachVisuals()
        replies.cancelActive()
        // Keep the prewarmed Flutter engine (and its Dart parser) alive across pack
        // changes; just drop whatever bubble was on screen.
        visualHost?.clear()
        bubbleId = null
        bubbleText = null
        bubbleSource = null
        bubbleMeasured = null
        loaded?.release()
        loaded = next
        packFailed = failed
        next?.pack?.reaction("drag")?.let { next.request(it) {} }
        player = PetPlayer()
        lastStateKey = null
        lastReactionKey = null
        machine.hasPet = next != null &&
            id == prefs.packId && sizeKey == prefs.sizeKey
        lastActivityAt = SystemClock.uptimeMillis()
        evaluate()
    }

    // ---- rule evaluation -------------------------------------------------------------------------

    private fun handlePush(push: PetPush) {
        if (!started) return
        val now = SystemClock.uptimeMillis()
        if (push.bubble != null) lastActivityAt = now
        syncMachineClock(now)
        machine.onPush(push, now)
        syncPlayer(now)
        evaluate()
    }

    private fun syncMachineClock(now: Long) {
        val canDraw = Settings.canDrawOverlays(context)
        if (canDraw != lastCanDraw) {
            lastCanDraw = canDraw
            hostFailed = false
        }
        machine.enabled = prefs.enabled
        machine.canHost = canDraw && !hostFailed
        machine.holding = dragging || menuView != null
        val wallRemaining = prefs.hiddenUntil - System.currentTimeMillis()
        machine.snoozedUntil = if (wallRemaining > 0) now + wallRemaining else 0L
        interactive = isScreenInteractive()
        machine.interactive = interactive
    }

    private fun evaluate() {
        if (!started) return
        if (evaluating) {
            reevaluate = true
            return
        }
        evaluating = true
        try {
            val now = SystemClock.uptimeMillis()
            syncMachineClock(now)
            val decision = machine.decide(now)
            if (roaming && (decision.visibility != Visibility.SHOWN || decision.bubble != null ||
                    menuView != null || !animationsOn())) cancelRoam()
            when (decision.visibility) {
                Visibility.HIDDEN, Visibility.PAUSED -> detachVisuals()
                Visibility.SHOWN -> show(decision, now)
            }
            PetOverlayService.updateNotification(context, packFailed)
            scheduleNext(decision, now)
            scheduleRoam(decision, now)
        } finally {
            evaluating = false
            if (reevaluate) {
                reevaluate = false
                main.post { evaluate() }
            }
        }
    }

    private fun show(decision: Decision, now: Long) {
        if (petView == null) attachPet(now)
        if (petView == null) return
        syncPlayer(now)
        setDimmed(decision.dimmed)
        syncBubble(decision.bubble)
        updateTuck(now, decision)
        frameTick()
    }

    private fun scheduleNext(decision: Decision, now: Long) {
        tickRunnable?.let { main.removeCallbacks(it) }
        tickRunnable = null
        val times = ArrayList<Long>()
        decision.wakeAt?.let { times += it }
        val canIdle = TuckRules.canIdleTuck(
            prefs.autoTuck, decision.visibility == Visibility.SHOWN, machine.last?.calm == true,
            pressed, dragging, menuView != null, decision.bubble != null, tucked,
        )
        TuckRules.nextWake(canIdle, lastActivityAt, now)?.let { times += it }
        val next = times.minOrNull() ?: return
        val r = Runnable { evaluate() }
        tickRunnable = r
        main.postDelayed(r, (next - now).coerceAtLeast(0))
    }

    // ---- player ----------------------------------------------------------------------------------

    private val easing get() = Motion.EASE

    /** Motion follows both the pack's reduce-motion flag and the system animator scale. */
    private fun animationsOn(): Boolean =
        machine.last?.reduceMotion != true && ValueAnimator.areAnimatorsEnabled()

    private fun syncPlayer(now: Long) {
        val l = loaded ?: return
        val p = machine.last ?: return
        val pack = l.pack
        val primary = pack.primary(p.state, p.tier)
        val calmPool = if (p.calm) pack.idlePool else null
        val key = "${p.packId}|${p.state}|${p.tier}|${p.calm}|${p.quiet}"
        if (key != lastStateKey) {
            lastStateKey = key
            player.setState(primary, calmPool, pack.bonusOf(p.state, p.tier), now, pack::playMsOf)
        }
        val reaction = p.reaction
        if (reaction != lastReactionKey) {
            lastReactionKey = reaction
            if (reaction == null) {
                player.endReaction()
            } else {
                val anim = pack.reaction(reaction)
                    ?: (if (p.reactionLoop) pack.reaction("drag") else pack.reaction("tapLeft"))
                    ?: primary
                player.react(anim, p.reactionLoop, now)
            }
        }
        if (roaming) roamAnimation()?.let { player.react(it, loop = true, now) }
        player.still = !animationsOn()
        petView?.blends = animationsOn()
    }

    private fun frameTick() {
        frameRun?.let { main.removeCallbacks(it) }
        val v = petView ?: return
        if (!started || petView !== v) return
        val f = player.frame(SystemClock.uptimeMillis()) ?: return
        if (!v.show(f.anim, f.index)) {
            loaded?.request(f.anim) {
                main.post {
                    if (petView === v) frameTick()
                }
            }
            return
        }
        if (entrancePending && entranceView === v) onFirstFrameReady(v)
        fitFrame()
        val wait = f.nextInMs
        if (wait != null) {
            val r = Runnable { frameTick() }
            frameRun = r
            main.postDelayed(r, wait.coerceAtLeast(16))
        } else {
            frameRun = null
        }
    }

    // ---- FloatingX window placement --------------------------------------------------------------

    /** Places (or moves) the pet's FloatingX window so the rest origin stays put across frame sizes. */
    private fun placePet(force: Boolean = false) {
        val c = petControl ?: return
        val v = petView ?: return
        val at = PetFrames.windowAt(rest, v.frame)
        placePetAt(c, at, force)
    }

    private fun placePetAt(c: FxControl, at: WindowPos, force: Boolean = false) {
        if (!force && at.x == petWindowX && at.y == petWindowY) return
        petWindowX = at.x
        petWindowY = at.y
        runCatching { c.moveTo(at.x.toFloat(), at.y.toFloat(), false) }
    }

    /** Keeps the window big enough for the current picture while the rest origin stays put. */
    private fun fitFrame() {
        val v = petView ?: return
        val l = loaded ?: return
        val next = l.frames.frameFor(v.shown, dragging, v.fadingFrom)
        if (!v.setFrame(next)) return
        if (dragging) {
            // Recompute the drag from the gesture start with the new frame; never from the last window pos.
            applyDrag(dragDx, dragDy)
            return
        }
        // rest stays where it is: the window grows around the body, never moving the pet on screen.
        placePet()
        bubbleId?.let { if (bubbleMeasured != null) placeBubble(it) }
    }

    // ---- attach / detach -------------------------------------------------------------------------

    private fun attachPet(now: Long) {
        if (petView != null) return
        val l = loaded ?: return
        val v = PetView(context, listener)
        v.setSprites(l)
        v.blends = animationsOn()
        dimmed = false
        cancelDimAnim()
        prepareEntrance(v)
        val area = safeArea()
        val home = dockedRest(dock, area, l)
        rest = home
        v.setFrame(l.frames.rest)

        // Hand the window lifecycle to FloatingX: SystemHost owns add/remove/move, and the
        // props feature keeps the rest origin stable when the pet's frame size changes.
        val props = FxWindowPropsFeature().apply {
            touchable = true
            focusable = false
            alpha = 1f
        }
        props.onSizeChanged = { placePet(force = true) }
        val control = installSystemWindow(
            FX_TAG_PET,
            context,
            FxContent.view(v),
            props,
            passiveSystemGesture(),
        )
        if (control == null || !props.attached) {
            runCatching { control?.cancel() }
            props.onSizeChanged = null
            hostFailed = true
            disposeDismissTarget()
            entranceView = null
            entrancePending = false
            cancelEntranceAnim()
            Toast.makeText(context, R.string.overlay_add_failed, Toast.LENGTH_SHORT).show()
            reevaluate = true
            return
        }
        props.apply()
        petView = v
        petControl = control
        petFeature = props
        petWindowX = home.x + v.frame.left
        petWindowY = home.y + v.frame.top
        runCatching { control.moveTo(petWindowX.toFloat(), petWindowY.toFloat(), false) }
        runCatching { control.show() }
        ensureDismissTarget()
        entranceView = v
        entrancePending = true
        tucked = false
        peeking = false
        dragging = false
        dragArea = null
        pressed = false
        lastActivityAt = now
        frameTick()
    }

    private fun detachVisuals() {
        if (detaching) return
        detaching = true
        try {
            val wasDragging = dragging
            dragging = false
            dragArea = null
            dropAim.clear()
            pressed = false
            removeFrameRun()
            cancelRoam()
            cancelMove()
            cancelPeek()
            dismissMenu(false, animated = false)
            removeDismissTarget()
            disposeDismissTarget()
            clearBubble()
            val v = petView
            val c = petControl
            val f = petFeature
            petView = null
            petControl = null
            petFeature = null
            petWindowX = 0
            petWindowY = 0
            entranceView = null
            entrancePending = false
            cancelEntranceAnim()
            cancelDimAnim()
            f?.onSizeChanged = null
            f?.onAttachState = null
            v?.animate()?.cancel()
            runCatching { c?.cancel() }
            tucked = false
            peeking = false
            dimmed = false
            if (wasDragging) runtime?.dragEnd()
        } finally {
            detaching = false
        }
    }

    // ---- motion: entrance and dim share one alpha owner -----------------------------------------

    private fun prepareEntrance(view: PetView) {
        view.pivotX = view.pixelWidth / 2f
        view.pivotY = view.pixelHeight.toFloat()
        if (!animationsOn()) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.alpha = 0f
        view.scaleX = Motion.ENTER_SCALE
        view.scaleY = Motion.ENTER_SCALE
    }

    /** The first decoded frame is on the view: start the entrance once per window. */
    private fun onFirstFrameReady(view: PetView) {
        if (entranceView !== view || !entrancePending) return
        entrancePending = false
        if (!animationsOn()) {
            finishEntranceInstant(view)
            applyDimTarget(view, animated = false)
            return
        }
        cancelEntranceAnim()
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.ENTER_MS
            interpolator = easing
            addUpdateListener { a ->
                if (petView !== view || entranceAnim !== a) return@addUpdateListener
                val f = a.animatedValue as Float
                view.alpha = f
                val s = Motion.ENTER_SCALE + (1f - Motion.ENTER_SCALE) * f
                view.scaleX = s
                view.scaleY = s
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) {}
                override fun onAnimationCancel(animation: Animator) {}
                override fun onAnimationRepeat(animation: Animator) {}
                override fun onAnimationEnd(animation: Animator) {
                    if (entranceAnim !== animation || entranceView !== view) return
                    entranceAnim = null
                    entranceView = null
                    view.scaleX = 1f
                    view.scaleY = 1f
                    view.alpha = 1f
                    applyDimTarget(view, animated = true)
                    maybeGreet()
                }
            })
        }
        entranceAnim = anim
        anim.start()
    }

    /** Ends an in-flight entrance at full size and opacity; used by touch and cleanup. */
    private fun finishEntranceInstant(view: PetView? = petView) {
        val current = view ?: return
        cancelEntranceAnim()
        if (entranceView === current) entranceView = null
        entrancePending = false
        current.scaleX = 1f
        current.scaleY = 1f
        current.alpha = 1f
        maybeGreet()
    }

    private fun cancelEntranceAnim() {
        val a = entranceAnim
        entranceAnim = null
        a?.cancel()
    }

    private fun maybeGreet() {
        if (!started || petView == null || prefs.hasSeenWelcome) return
        runtime?.greet()
    }

    private fun cancelDimAnim() {
        val a = dimAnim
        dimAnim = null
        a?.cancel()
    }

    private fun setDimmed(dim: Boolean) {
        if (dim) dismissMenu(recheck = false, animated = true)
        val v = petView ?: run {
            dimmed = dim
            return
        }
        if (dim == dimmed) return
        dimmed = dim
        if (entranceView === v) return // entrance owns alpha; it applies the latest decision when done
        applyDimTarget(v, animated = true)
    }

    /** Applies the current [dimmed] state to [v]; the current alpha is always the start point. */
    private fun applyDimTarget(v: PetView, animated: Boolean) {
        if (petView !== v) return
        cancelDimAnim()
        val target = if (dimmed) OverlayMachine.DIM_ALPHA else 1f
        if (!animated || !animationsOn()) {
            v.alpha = target
            return
        }
        val from = v.alpha
        if (from == target) return
        val a = ValueAnimator.ofFloat(from, target).apply {
            duration = if (dimmed) Motion.DIM_MS else Motion.UNDIM_MS
            interpolator = easing
            addUpdateListener { anim ->
                if (dimAnim === anim && petView === v) v.alpha = anim.animatedValue as Float
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) {}
                override fun onAnimationCancel(animation: Animator) {}
                override fun onAnimationRepeat(animation: Animator) {}
                override fun onAnimationEnd(animation: Animator) {
                    if (dimAnim === animation) dimAnim = null
                }
            })
        }
        dimAnim = a
        a.start()
    }

    // ---- tuck / peek / movement ------------------------------------------------------------------

    private fun tuck() {
        if (!prefs.autoTuck) return
        if (roaming) return
        val v = petView ?: return
        if (tucked) {
            if (!peeking && !pressed) schedulePeek()
            return
        }
        val area = safeArea()
        tucked = true
        peeking = false
        cancelPeek()
        v.lean = if (dock.side == Side.LEFT) -LEAN_DEG else LEAN_DEG
        val target = tuckedRest(dock, area)
        animateRest(target, 280L) {
            if (tucked && prefs.autoTuck && !pressed && !dragging) schedulePeek()
        }
    }

    private fun untuck(snap: Boolean) {
        val wasOff = tucked || peeking
        cancelPeek()
        tucked = false
        peeking = false
        petView?.lean = 0f
        if (!wasOff) return
        lastActivityAt = SystemClock.uptimeMillis()
        val area = safeArea()
        val target = dockedRest(dock, area)
        cancelMove()
        if (snap || petView == null) {
            rest = target
            applyRest()
        } else {
            animateRest(target, 260L) { evaluate() }
        }
    }

    private fun updateTuck(now: Long, decision: Decision) {
        if (!prefs.autoTuck) {
            if (tucked || peeking) untuck(snap = true)
            return
        }
        val calm = machine.last?.calm == true
        val busy = decision.bubble != null || machine.last?.reaction != null
        if (tucked) {
            if (pressed || dragging) return
            if (menuView != null || busy || !calm) {
                untuck(snap = false)
                return
            }
            if (!peeking) schedulePeek()
            return
        }
        val canIdle = TuckRules.canIdleTuck(
            prefs.autoTuck, true, calm, pressed, dragging, menuView != null, busy, tucked,
        )
        if (!canIdle) return
        if (TuckRules.due(now, lastActivityAt)) tuck()
    }

    private fun schedulePeek() {
        if (!prefs.autoTuck || !tucked || pressed || dragging || menuView != null) return
        if (!animationsOn()) return
        if (peekWait != null || peekBack != null || peeking) return
        val delay = 7_000L + random.nextLong(9_000L)
        val r = Runnable { startPeek() }
        peekWait = r
        main.postDelayed(r, delay)
    }

    private fun startPeek() {
        peekWait = null
        val v = petView ?: return
        if (!prefs.autoTuck || !tucked || dragging || pressed || menuView != null) return
        if (!animationsOn()) return
        if (machine.last?.state == "sleeping") {
            schedulePeek()
            return
        }
        peeking = true
        v.lean = 0f
        val area = safeArea()
        val home = tuckedRest(dock, area)
        val out = EdgeSnap.peek(home, dock.side, v.pixelWidth)
        animateRest(out, 420L) {
            if (!peeking || !tucked || !prefs.autoTuck || dragging || pressed) return@animateRest
            val back = Runnable {
                if (!peeking || !tucked || !prefs.autoTuck || dragging || pressed) return@Runnable
                peeking = false
                petView?.lean = if (dock.side == Side.LEFT) -LEAN_DEG else LEAN_DEG
                animateRest(tuckedRest(dock, safeArea()), 360L) {
                    if (tucked && prefs.autoTuck && !pressed && !dragging) schedulePeek()
                }
            }
            peekBack = back
            main.postDelayed(back, 1_200L + random.nextLong(1_200L))
        }
    }

    private fun cancelPeek() {
        peekWait?.let { main.removeCallbacks(it) }
        peekWait = null
        peekBack?.let { main.removeCallbacks(it) }
        peekBack = null
        peeking = false
    }

    private fun dockedRest(dock: Dock, area: SafeArea, l: PetSprites.Loaded? = loaded): WindowPos {
        val loadedNow = l ?: return rest
        return EdgeSnap.position(dock, loadedNow.frames.reach, area, marginPx())
    }

    private fun tuckedRest(dock: Dock, area: SafeArea): WindowPos {
        val l = loaded ?: return rest
        return EdgeSnap.tucked(dock, l.frames.rest.width, l.frames.reach, area, marginPx())
    }

    private fun applyRest() {
        placePet()
    }

    private fun animateRest(
        target: WindowPos,
        duration: Long,
        onEnd: (() -> Unit)? = null,
    ) {
        cancelMove()
        val v = petView
        val c = petControl
        if (v == null || c == null) {
            rest = target
            onEnd?.invoke()
            return
        }
        if (!animationsOn()) {
            rest = target
            applyRest()
            onEnd?.invoke()
            return
        }
        val from = WindowPos(rest.x, rest.y)
        moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                rest = WindowPos(
                    from.x + ((target.x - from.x) * f).roundToInt(),
                    from.y + ((target.y - from.y) * f).roundToInt(),
                )
                placePetAt(
                    c,
                    WindowPos(rest.x + v.frame.left, rest.y + v.frame.top),
                )
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) {}
                override fun onAnimationCancel(animation: Animator) {}
                override fun onAnimationRepeat(animation: Animator) {}
                override fun onAnimationEnd(animation: Animator) {
                    if (moveAnim !== animation) return
                    moveAnim = null
                    onEnd?.invoke()
                }
            })
            start()
        }
    }

    private fun cancelMove() {
        val a = moveAnim
        moveAnim = null
        a?.cancel()
    }

    // ---- opt-in hopping roam ----------------------------------------------------------------------
    private var roamWait: Runnable? = null
    private var roaming = false
    private fun roamBlocked(decision: Decision, now: Long): Boolean =
        !prefs.roamEnabled || decision.visibility != Visibility.SHOWN || !animationsOn() ||
            tucked || peeking || pressed || dragging || menuView != null || bubbleId != null ||
            machine.last?.reaction != null || roaming

    private fun canRoam(decision: Decision, now: Long): Boolean =
        !roamBlocked(decision, now) && now - lastActivityAt >= ROAM_IDLE_MS

    private fun roamAnimation(): PetAnimation? = loaded?.pack?.primary("roam", 0)

    private fun cancelRoamWait() {
        roamWait?.let { main.removeCallbacks(it) }
        roamWait = null
    }

    private fun scheduleRoam(decision: Decision, now: Long) {
        if (roamBlocked(decision, now)) {
            cancelRoamWait()
            return
        }
        if (roamWait != null) return
        val idleAt = lastActivityAt + ROAM_IDLE_MS
        if (now < idleAt) {
            val r = Runnable { roamWait = null; evaluate() }
            roamWait = r
            main.postDelayed(r, idleAt - now)
        } else {
            val delay = ROAM_MIN_GAP_MS + random.nextLong(ROAM_MAX_GAP_MS - ROAM_MIN_GAP_MS)
            val r = Runnable {
                roamWait = null
                if (canRoam(decision, SystemClock.uptimeMillis())) startRoam()
                else evaluate()
            }
            roamWait = r
            main.postDelayed(r, delay)
        }
    }

    private fun startRoam() {
        val l = loaded ?: return
        if (petView == null || petControl == null) return
        val anim = roamAnimation() ?: return
        val area = safeArea()
        val margin = marginPx() + hugPx()
        val frame = l.frames.cell(anim)
        if (frame.width <= 0 || frame.height <= 0) return
        val minX = EdgeSnap.minX(area, margin) - frame.left
        val maxX = EdgeSnap.maxX(area, frame.width, margin) - frame.left
        val minY = EdgeSnap.minY(area, margin) - frame.top
        val maxY = EdgeSnap.maxY(area, frame.height, margin) - frame.top
        if (minX >= maxX || minY >= maxY) return
        val target = WindowPos(random.nextInt(minX, maxX + 1), random.nextInt(minY, maxY + 1))
        roaming = true
        player.react(anim, loop = true, SystemClock.uptimeMillis())
        frameTick()
        animateRest(target, ROAM_MOVE_MS) {
            if (!roaming) return@animateRest
            player.endReaction()
            lastReactionKey = null
            lastActivityAt = SystemClock.uptimeMillis()
            roaming = false
            evaluate()
        }
    }

    private fun cancelRoam() {
        cancelRoamWait()
        if (roaming) {
            roaming = false
            player.endReaction()
            lastReactionKey = null
        }
    }

    private fun removeFrameRun() {
        frameRun?.let { main.removeCallbacks(it) }
        frameRun = null
    }

    // ---- bubble ----------------------------------------------------------------------------------

    /** Shows or clears the Flutter-rendered popup (plain text bubble or dsh-ui card). */
    private fun syncBubble(bubble: com.deepy.pet_flutter.pet.PetBubble?) {
        if (bubble == null) {
            if (bubbleId != null) clearBubble("dismissed")
            return
        }
        if (bubbleId == bubble.id) return
        val old = bubbleId
        if (old != null) {
            visualHost?.clear(old)
            replies.end(old, "replaced")
        }
        bubbleId = bubble.id
        bubbleText = bubble.text
        bubbleSource = bubble.source
        bubbleInteractive = bubble.interactive
        val isView = bubble.source != null
        bubbleKind = if (isView) "view" else "text"
        bubbleMeasured = null
        if (isView) replies.activate(bubble.id)
        val area = safeArea()
        val margin = marginPx()
        val d = density.coerceAtLeast(0.1f)
        val maxWidthDp = if (isView) {
            val avail = (area.screenW - area.left - area.right - 2 * margin) / d
            minOf(avail, 340f).coerceAtLeast(200f)
        } else 300f
        val maxHeightDp = if (isView) {
            val avail = (area.screenH - area.top - area.bottom - 2 * margin) / d
            minOf(avail, 600f).coerceAtLeast(160f)
        } else 400f
        var host = visualHost
        if (host == null) {
            host = PetVisualHost(context, visualListener).also { visualHost = it; it.start() }
        }
        host.show(
            PetVisualHost.ShowRequest(
                id = bubble.id,
                kind = bubbleKind!!,
                text = if (isView) null else bubble.text,
                source = bubble.source,
                interactive = isView || bubble.interactive,
                maxWidthDp = maxWidthDp,
                maxHeightDp = maxHeightDp,
            ),
        )
    }

    private fun clearBubble(reason: String = "dismissed") {
        val id = bubbleId ?: return
        visualHost?.clear(id)
        replies.end(id, reason)
        bubbleId = null
        bubbleText = null
        bubbleSource = null
        bubbleInteractive = false
        bubbleKind = null
        bubbleMeasured = null
    }

    private fun placeBubble(id: String) {
        if (id != bubbleId) return
        val host = visualHost ?: return
        val m = bubbleMeasured ?: return
        val l = loaded ?: return
        petView ?: return
        val area = safeArea()
        val margin = marginPx()
        val gap = (4f * density).toInt()
        val body = l.frames.body.at(rest)
        // 气泡/卡片始终以静止的身体框为锚点；动画画格（如 idle-spout 冒水向上伸出的画格）会改变
        // art 的上沿，若跟随它定位，动画一播放卡片就上移、结束后又落回。这里只用稳定的 body。
        val art = body
        val bw = (m.w * density).roundToInt().coerceAtLeast(1)
        val bh = (m.h * density).roundToInt().coerceAtLeast(1)
        if (bubbleKind == "text") {
            val tailPx = (m.tailPx * density).roundToInt().coerceAtLeast(0)
            val shadePx = (m.shadePx * density).roundToInt().coerceAtLeast(0)
            val place = EdgeSnap.bubble(
                body, art, dock.side, bw, bh, tailPx, area, gap, margin, (20f * density).toInt(),
            )
            host.place(
                id,
                place.pos.x - shadePx,
                place.pos.y - shadePx,
                place.w + 2 * shadePx,
                place.h + 2 * shadePx,
                tailName(place.tail),
                place.tailAt,
            )
        } else {
            val left = area.left + margin
            val right = area.screenW - area.right - margin
            val top = area.top + margin
            val bottom = area.screenH - area.bottom - margin
            val w = bw.coerceAtMost(maxOf(1, right - left))
            val h = bh.coerceAtMost(maxOf(1, bottom - top))
            val x = (body.centerX - w / 2).coerceIn(left, maxOf(left, right - w))
            var y = art.top - gap - h
            if (y < top) y = art.bottom + gap
            y = y.coerceIn(top, maxOf(top, bottom - h))
            host.place(id, x, y, w, h)
        }
    }

    private fun tailName(tail: Tail): String = when (tail) {
        Tail.DOWN -> "down"
        Tail.UP -> "up"
        Tail.LEFT -> "left"
        Tail.RIGHT -> "right"
    }

    // ---- menu ------------------------------------------------------------------------------------

    private fun menuItems(): List<PetMenuItem> = listOf(
        PetMenuItem.SWITCH_PET,
        PetMenuItem.HIDE_HOUR,
        PetMenuItem.SETTINGS,
        PetMenuItem.CLOSE_PET,
    )

    private fun menuLabel(item: PetMenuItem): String = context.getString(
        when (item) {
            PetMenuItem.SWITCH_PET -> R.string.menu_change_pet
            PetMenuItem.HIDE_HOUR -> R.string.menu_hide_hour
            PetMenuItem.SETTINGS -> R.string.menu_settings
            PetMenuItem.CLOSE_PET -> R.string.menu_close_pet
        },
    )

    private fun wheelLabel(item: PetMenuItem): String = context.getString(
        when (item) {
            PetMenuItem.SWITCH_PET -> R.string.menu_change_pet_short
            PetMenuItem.HIDE_HOUR -> R.string.menu_hide_hour_short
            PetMenuItem.SETTINGS -> R.string.menu_settings_short
            PetMenuItem.CLOSE_PET -> R.string.menu_close_pet_short
        },
    )

    private fun openMenu(rawX: Float? = null, rawY: Float? = null) {
        val now = SystemClock.uptimeMillis()
        machine.onTouch(now)
        lastActivityAt = now
        // The fan blooms around where she is: out from the edge first.
        untuck(snap = true)
        runtime?.dismissBubble()
        clearBubble()
        if (!started) return
        val existing = menuView
        if (existing != null) {
            // Reuse the live menu while the finger is still on the pet.
            if (rawX != null && rawY != null) existing.beginPointer(rawX, rawY)
            scheduleMenuTimeout()
            return
        }
        dismissMenu(false, animated = false)
        val rows = menuItems().map { item ->
            PetMenuView.Row(menuLabel(item), item = item, shortLabel = wheelLabel(item)) {
                if (started) onMenu(item)
            }
        }
        val view = PetMenuView(context, rows, onOutside = { if (started) dismissMenu(animated = true) }, motion = ::animationsOn)
        val g = menuGeometry(view) ?: return
        view.place(g)
        val props = FxWindowPropsFeature().apply {
            touchable = true
            focusable = false
            alpha = 1f
            onOutsideTouch = { if (started) dismissMenu(animated = true) }
        }
        val extraFlags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val control = installSystemWindow(
            FX_TAG_MENU,
            context,
            FxContent.view(view),
            props,
            passiveSystemGesture(),
            extraFlags = extraFlags,
        )
        if (control == null || !props.attached) {
            runCatching { control?.cancel() }
            return
        }
        props.apply()
        menuView = view
        menuControl = control
        runCatching { control.moveTo(g.bounds.left.toFloat(), g.bounds.top.toFloat(), false) }
        runCatching { control.show() }
        if (rawX != null && rawY != null) view.beginPointer(rawX, rawY)
        scheduleMenuTimeout()
        evaluate()
    }

    private fun menuGeometry(view: PetMenuView): PetWheelGeometry? {
        val l = loaded ?: return null
        val area = safeArea()
        val body = l.frames.body.at(rest)
        return PetWheelGeometry.fit(
            view.rowCount.coerceAtLeast(1),
            dock.side, body.centerX.toFloat(), body.centerY.toFloat(), area, density,
            context.resources.configuration.fontScale,
            view.labelWidth(),
        )
    }

    private fun scheduleMenuTimeout() {
        menuWait?.let { main.removeCallbacks(it) }
        val r = Runnable { dismissMenu(animated = true) }
        menuWait = r
        main.postDelayed(r, MENU_MS)
    }

    private fun dismissMenu(recheck: Boolean = true, animated: Boolean = false) {
        menuWait?.let { main.removeCallbacks(it) }
        menuWait = null
        closingMenu?.let { v ->
            closingMenu = null
            closingMenuControl?.let { runCatching { it.cancel() } }
            closingMenuControl = null
        }
        val v = menuView
        val c = menuControl
        menuView = null
        menuControl = null
        if (v != null) {
            if (recheck && started && animated && animationsOn()) {
                closingMenu = v
                closingMenuControl = c
                v.close {
                    if (closingMenu === v) {
                        closingMenu = null
                        closingMenuControl = null
                    }
                    runCatching { c?.cancel() }
                }
            } else {
                runCatching { c?.cancel() }
            }
        }
        if (recheck && started) evaluate()
    }

    private fun onMenu(item: PetMenuItem) {
        val now = SystemClock.uptimeMillis()
        machine.onTouch(now)
        lastActivityAt = now
        when (item) {
            PetMenuItem.SWITCH_PET -> {
                dismissMenu(false, animated = true)
                openSettings("picker")
            }
            PetMenuItem.SETTINGS -> {
                dismissMenu(false, animated = true)
                openSettings("top")
            }
            PetMenuItem.HIDE_HOUR -> {
                dismissMenu(false, animated = true)
                prefs.hideFor(PetPrefs.HIDE_HOUR_MS)
                val remaining = prefs.hiddenUntil - System.currentTimeMillis()
                machine.snoozedUntil = if (remaining > 0) SystemClock.uptimeMillis() + remaining else 0L
                runtime?.reset()
                detachVisuals()
                evaluate()
            }
            PetMenuItem.CLOSE_PET -> {
                dismissMenu(false, animated = true)
                closePet()
            }
        }
    }

    /** The fan's 「关闭」 key: turn the floating pet off and stop its foreground service/MCP. */
    private fun closePet() {
        prefs.packId = "none"
        prefs.unhide()
        runtime?.reset()
        detachVisuals()
        evaluate()
        PetOverlayService.stop(context)
    }

    private fun openSettings(scrollTo: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_SCROLL_TO, scrollTo)
        }
        runCatching { context.startActivity(intent) }
    }

    // ---- touch actions ---------------------------------------------------------------------------

    private fun markTouched() {
        val now = SystemClock.uptimeMillis()
        machine.onTouch(now)
        lastActivityAt = now
        if (entrancePending || entranceView === petView) finishEntranceInstant(petView)
        if (dimmed) setDimmed(false)
        dismissMenu(animated = true)
    }

    private fun poke(leftHalf: Boolean) {
        markTouched()
        if (tucked) {
            untuck(snap = true)
            evaluate()
            return
        }
        val area = safeArea()
        val target = dockedRest(dock, area)
        if (petView != null && rest != target) {
            rest = target
            applyRest()
        }
        runtime?.tap(leftHalf)
    }

    private fun tickle() {
        markTouched()
        if (tucked) {
            untuck(snap = true)
            evaluate()
            return
        }
        val area = safeArea()
        val target = dockedRest(dock, area)
        if (petView != null && rest != target) {
            rest = target
            applyRest()
        }
        runtime?.tickle()
    }

    // ---- dragging --------------------------------------------------------------------------------

    private fun pressStart() {
        if (detaching) return
        cancelRoam()
        pressed = true
        val now = SystemClock.uptimeMillis()
        machine.onTouch(now)
        lastActivityAt = now
        // A press during entrance ends it at normal size/opacity immediately; a dimmed pet
        // starts brightening right away instead of waiting for the tap verdict.
        if (entrancePending || entranceView === petView) finishEntranceInstant(petView)
        if (dimmed) setDimmed(false)
        cancelPeek()
        cancelMove()
    }

    private fun pressEnd() {
        if (detaching) return
        pressed = false
        if (!dragging) lastActivityAt = SystemClock.uptimeMillis()
        evaluate()
    }

    private fun startDrag() {
        if (detaching || dragging) return
        val now = SystemClock.uptimeMillis()
        val v = petView
        val area = safeArea()
        machine.onTouch(now)
        lastActivityAt = now
        cancelRoam()
        cancelMove()
        cancelPeek()
        tucked = false
        peeking = false
        petView?.lean = 0f
        dismissMenu(false, animated = false)
        if (entrancePending || entranceView === petView) finishEntranceInstant(petView)
        dragging = true
        dragArea = area
        dragRestStart = rest
        dragDx = 0
        dragDy = 0
        dragHintShown = false
        dropAim.begin()
        clearBubble()
        if (v != null) {
            val at = PetFrames.windowAt(rest, v.frame)
            dragAllowLeft = maxOf(0, area.left - at.x)
            dragAllowRight = maxOf(0, at.x + v.frame.width - (area.screenW - area.right))
        } else {
            dragAllowLeft = 0
            dragAllowRight = 0
        }
        dropRest = rest
        setDimmed(false)
        showDismissTarget()
        runtime?.dismissBubble()
        runtime?.dragStart()
        evaluate()
    }

    private fun dragBy(dx: Int, dy: Int) {
        if (!dragging) return
        dragDx = dx
        dragDy = dy
        applyDrag(dx, dy)
    }

    private fun applyDrag(dx: Int, dy: Int) {
        val v = petView ?: return
        val c = petControl ?: return
        val area = dragArea ?: safeArea()
        val at = EdgeSnap.carry(dragRestStart, dx, dy, v.frame, area, dragAllowLeft, dragAllowRight)
        placePetAt(c, at)
        dragAllowLeft = minOf(dragAllowLeft, maxOf(0, area.left - at.x))
        dragAllowRight = minOf(dragAllowRight, maxOf(0, at.x + v.frame.width - (area.screenW - area.right)))
        rest = PetFrames.restOf(at, v.frame)
        val requested = WindowPos(dragRestStart.x + dx, dragRestStart.y + dy)
        dropRest = EdgeSnap.clampDrag(requested.x, requested.y, v.pixelWidth, v.pixelHeight, area)
        val radius = (TARGET_DP * density).toInt()
        val valid = dismissTarget != null
        val wasArmed = dropAim.armed
        dropAim.update(valid, valid && EdgeSnap.overDismiss(dropRest, v.pixelWidth, v.pixelHeight, targetCenter, radius))
        val armed = dropAim.armed
        dismissTarget?.armed = armed
        if (armed != wasArmed) {
            animateTargetScale(armed)
            if (armed) {
                dismissTarget?.let { runCatching { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
                if (!dragHintShown) {
                    dragHintShown = true
                    Toast.makeText(context, R.string.hide_to_tomorrow_hint, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun animateTargetScale(armed: Boolean) {
        val view = dismissTarget ?: return
        view.animate().cancel()
        val target = if (armed) Motion.TARGET_HIT_SCALE else 1f
        if (!animationsOn()) {
            view.scaleX = target
            view.scaleY = target
            return
        }
        view.animate()
            .scaleX(target)
            .scaleY(target)
            .setDuration(Motion.TARGET_HIT_MS)
            .setInterpolator(easing)
            .start()
    }

    private fun endDrag(velocityX: Float) {
        if (detaching || !dragging) return
        dragging = false
        dragArea = null
        removeDismissTarget()
        val hide = dropAim.hidesOnRelease(cancelled = false, targetValid = dismissTarget != null)
        if (hide) {
            dropAim.clear()
            prefs.hideToday()
            runtime?.reset()
            detachVisuals()
            evaluate()
            return
        }
        dropAim.clear()
        val area = safeArea()
        val v = petView
        val l = loaded
        val now = SystemClock.uptimeMillis()
        if (v == null || l == null) {
            runtime?.dragEnd()
            evaluate()
            return
        }
        val newDock = EdgeSnap.dockFor(dropRest, v.pixelWidth, v.reach, area, marginPx(), velocityX)
        dock = newDock
        prefs.side = if (newDock.side == Side.LEFT) "left" else "right"
        prefs.yFraction = newDock.yFraction
        lastActivityAt = now
        val tuckOnDrop = TuckRules.tuckOnDrop(prefs.autoTuck, velocityX)
        if (tuckOnDrop) {
            tucked = true
            peeking = false
            cancelPeek()
            v.lean = if (dock.side == Side.LEFT) -LEAN_DEG else LEAN_DEG
            runtime?.dragEnd()
            animateRest(tuckedRest(dock, area), 220L) {
                if (tucked && prefs.autoTuck && !pressed && !dragging) schedulePeek()
            }
        } else {
            tucked = false
            peeking = false
            cancelPeek()
            v.lean = 0f
            runtime?.dragEnd()
            animateRest(dockedRest(dock, area), 180L) { evaluate() }
        }
        evaluate()
    }

    private fun cancelDrag() {
        if (detaching || !dragging) return
        dragging = false
        dragArea = null
        dropAim.clear()
        removeDismissTarget()
        runtime?.dragEnd()
        lastActivityAt = SystemClock.uptimeMillis()
        val area = safeArea()
        tucked = false
        peeking = false
        cancelPeek()
        petView?.lean = 0f
        cancelMove()
        animateRest(dockedRest(dock, area), 200L) { evaluate() }
        evaluate()
    }

    /** Installs the 「×」 window once through FloatingX, hidden; showing it while dragging is just show(). */
    private fun ensureDismissTarget() {
        if (dismissTarget != null) return
        val area = safeArea()
        val size = (TARGET_DP * 1.2f * density).roundToInt()
        val gap = (TARGET_GAP_DP * density).toInt()
        val center = EdgeSnap.dismissCenter(area, size, gap)
        targetCenter = center
        val view = PetDismissTargetView(context).apply {
            layoutParams = FrameLayout.LayoutParams(size, size)
            alpha = 0f
        }
        val props = FxWindowPropsFeature().apply {
            touchable = false
            focusable = false
            alpha = 1f
        }
        val control = installSystemWindow(
            FX_TAG_DISMISS,
            context,
            FxContent.view(view),
            props,
            FxGesture.DisplayOnly,
        )
        if (control == null || !props.attached) {
            runCatching { control?.cancel() }
            return
        }
        props.apply()
        dismissTarget = view
        dismissControl = control
        runCatching {
            control.moveTo((center.x - size / 2).toFloat(), (center.y - size / 2).toFloat(), false)
        }
    }

    private fun showDismissTarget() {
        ensureDismissTarget()
        val view = dismissTarget ?: return
        val control = dismissControl ?: return
        val area = safeArea()
        val size = (TARGET_DP * 1.2f * density).roundToInt()
        val gap = (TARGET_GAP_DP * density).toInt()
        val center = EdgeSnap.dismissCenter(area, size, gap)
        targetCenter = center
        val nx = center.x - size / 2
        val ny = center.y - size / 2
        runCatching { control.moveTo(nx.toFloat(), ny.toFloat(), false) }
        if (!control.isShowing) runCatching { control.show() }
        view.animate().cancel()
        view.armed = false
        if (animationsOn()) {
            view.alpha = 0f
            view.scaleX = Motion.TARGET_START_SCALE
            view.scaleY = Motion.TARGET_START_SCALE
            view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(Motion.TARGET_IN_MS)
                .setInterpolator(easing)
                .start()
        } else {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
        }
    }

    private fun removeDismissTarget() {
        dismissTarget?.let {
            it.animate().cancel()
            it.armed = false
            it.alpha = 0f
            it.scaleX = 1f
            it.scaleY = 1f
        }
        runCatching { dismissControl?.hide() }
    }

    private fun disposeDismissTarget() {
        dismissTarget?.let { it.animate().cancel() }
        val c = dismissControl
        dismissTarget = null
        dismissControl = null
        runCatching { c?.cancel() }
        dropAim.clear()
    }

    // ---- screen geometry -------------------------------------------------------------------------

    private fun marginPx(): Int = (8f * density).toInt()
    private fun hugPx(): Int = (2f * density).toInt()

    private fun safeArea(): SafeArea {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val result = runCatching {
                val metrics = wm.currentWindowMetrics
                val bounds = metrics.bounds
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                SafeArea(
                    bounds.width(), bounds.height(),
                    insets.left, insets.top, insets.right, insets.bottom,
                )
            }.getOrNull()
            if (result != null && result.screenW > 0 && result.screenH > 0) {
                lastArea = result
                return result
            }
        }
        val res = context.resources
        val dm = res.displayMetrics
        val statusId = res.getIdentifier("status_bar_height", "dimen", "android")
        val navId = res.getIdentifier("navigation_bar_height", "dimen", "android")
        val top = if (statusId > 0) res.getDimensionPixelSize(statusId) else (24f * dm.density).toInt()
        val bottom = if (navId > 0) res.getDimensionPixelSize(navId) else (48f * dm.density).toInt()
        return SafeArea(dm.widthPixels, dm.heightPixels, 0, top, 0, bottom).also { lastArea = it }
    }

    private fun isScreenInteractive(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        val interactiveNow = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactiveNow && !locked
    }
}
