package com.deepy.pet_flutter.pet

import kotlin.math.hypot

/** A short line over the pet shown for a lifetime, owned by the local runtime. */
data class PetBubble(
    val id: String,
    val text: String,
    val kind: String,
    /** Device clock; the bubble goes at this time. */
    val untilMs: Long,
    /** dsh-ui source for a visual reply card; null for a plain speech bubble. */
    val source: String? = null,
    /** Whether the visual reply card takes touches. */
    val interactive: Boolean = false,
) {
    val line: String get() = if (source == null) text else ""
}

/**
 * One local snapshot the runtime publishes to the overlay: the current animation state, the
 * bubble, preferences and a one-off reaction. Standalone builds have no remote producer.
 */
data class PetPush(
    /** Pack id; null while no pack is available. */
    val packId: String?,
    val state: String,
    val tier: Int = 0,
    val bubble: PetBubble? = null,
    /** 安静模式: no bubbles. */
    val quiet: Boolean = false,
    val reduceMotion: Boolean = false,
    /** 闲置时变淡. */
    val fade: Boolean = true,
    /** A reaction key (tapLeft / tapRight / tickle / drag) played over the state. */
    val reaction: String? = null,
    val reactionLoop: Boolean = false,
) {
    /** Idle and asleep play a still frame with an occasional action; the rest plays at full speed. */
    val calm: Boolean get() = state == PetPack.IDLE
}

enum class Visibility { HIDDEN, SHOWN, PAUSED }

/**
 * One evaluation: whether the window shows, whether it is dimmed, the bubble up now,
 * and when to evaluate again without any event ([wakeAt]).
 */
data class Decision(
    val visibility: Visibility,
    val dimmed: Boolean,
    val bubble: PetBubble?,
    val wakeAt: Long?,
    val why: String,
)

/** A tap plays with the pet; a second one soon after, close by, opens a double-tap action. */
internal class PetTaps(private val timeoutMs: Long, private val slop: Float) {
    private var waiting = false
    private var at = 0L
    private var x = 0f
    private var y = 0f

    /**
     * Whether the tap pressed at [downMs] and released at [upMs] on ([tapX], [tapY]) is the second
     * of a pair. As the platform's double tap: the wait runs from one release to the next press.
     */
    fun second(downMs: Long, upMs: Long, tapX: Float, tapY: Float): Boolean {
        val paired = waiting && downMs - at in 0..timeoutMs && hypot(tapX - x, tapY - y) <= slop
        waiting = !paired
        at = upMs; x = tapX; y = tapY
        return paired
    }

    /** A drag, a long press or a cancelled touch came in between: the next tap starts over. */
    fun clear() { waiting = false }
}

/**
 * The standalone pet's visibility and dim rules:
 *
 * - hidden while the pet is off (「不显示」), the window permission is missing,
 *   no pack is loaded, or while snoozed;
 * - paused with the screen off or locked;
 * - otherwise shown on every app: idle time, missing task events and missing bubbles
 *   never hide the pet;
 * - dims after [DIM_AFTER_MS] of calm unless 空闲变淡 is off, a bubble is up or something is held.
 */
class OverlayMachine {
    var enabled = false
    var snoozedUntil = 0L

    /** The overlay permission is usable. */
    var canHost = false

    /** The selected pack finished loading. */
    var hasPet = false
    var interactive = true

    /** A menu or answer holds the pet out and lit. */
    var holding = false

    var last: PetPush? = null
        private set

    /** Touches and new calls for attention restart the dim wait. */
    var lastCallAt = 0L
        private set

    private var wasShown = false

    fun onPush(p: PetPush, now: Long) {
        val prev = last
        last = p
        if (p.bubble != null && p.bubble.id != prev?.bubble?.id) lastCallAt = now
    }

    /** The person touched the pet or its bubble. */
    fun onTouch(now: Long) {
        lastCallAt = now
    }

    fun lineEnded(now: Long) { lastCallAt = now }

    fun snoozed(now: Long) = now < snoozedUntil

    fun decide(now: Long): Decision {
        val d = rule(now)
        val shown = d.visibility == Visibility.SHOWN
        if (shown && !wasShown) lastCallAt = now
        wasShown = shown
        return if (shown) withDim(d, now) else d
    }

    /** Non-mutating visibility query for snapshots; unlike [decide] it never advances timing. */
    fun peek(now: Long): Decision {
        val d = rule(now)
        return if (d.visibility == Visibility.SHOWN) withDim(d, now) else d
    }

    private fun withDim(d: Decision, now: Long): Decision {
        val p = last
        if (p?.calm != true || p.fade == false || d.bubble != null || holding) return d
        val dimAt = lastCallAt + DIM_AFTER_MS
        if (now >= dimAt) return d.copy(dimmed = true)
        return d.copy(wakeAt = listOfNotNull(d.wakeAt, dimAt).minOrNull())
    }

    private fun rule(now: Long): Decision {
        fun hidden(why: String, wakeAt: Long? = null) =
            Decision(Visibility.HIDDEN, false, null, wakeAt, why)

        if (!enabled) return hidden("off")
        if (!canHost) return hidden("no window permission")
        if (!hasPet) return hidden("pack not loaded")
        if (snoozed(now)) return hidden("snoozed", wakeAt = snoozedUntil)

        val p = last
        val bubble = if (p == null || p.quiet) null else p.bubble?.takeIf { now < it.untilMs }
        val wakeAt = bubble?.untilMs
        if (!interactive) return Decision(Visibility.PAUSED, false, bubble, wakeAt, "screen off")
        return Decision(Visibility.SHOWN, false, bubble, wakeAt, "shown")
    }

    companion object {
        const val DIM_AFTER_MS = 10_000L

        /** The pet's opacity while dimmed. */
        const val DIM_ALPHA = 0.6f
    }
}
