package com.deepy.pet_flutter.pet

import kotlin.math.abs
import kotlin.math.roundToInt

/** Touch drag: when it starts and how far the finger has moved from the original DOWN. Pure, for tests. */
internal object DragRules {
    /** Past the touch slop, measured from the original DOWN in screen coordinates. */
    fun crossedSlop(dx: Float, dy: Float, slop: Int): Boolean = abs(dx) > slop || abs(dy) > slop

    /** Total displacement from DOWN, rounded once to physical pixels. */
    fun offset(rawX: Float, rawY: Float, downX: Float, downY: Float): WindowPos =
        WindowPos((rawX - downX).roundToInt(), (rawY - downY).roundToInt())
}

/** The 「×」 drop target across one drag: armed only by the latest position over a shown target. */
internal class DropAim {
    var armed = false
        private set

    fun begin() { armed = false }

    fun update(targetValid: Boolean, overTarget: Boolean) { armed = targetValid && overTarget }

    /** Only a normal release over an armed, shown target hides; cancel never does. */
    fun hidesOnRelease(cancelled: Boolean, targetValid: Boolean): Boolean = !cancelled && targetValid && armed

    fun clear() { armed = false }
}

/** When the pet tucks to the edge and whether a release hides half of her. Pure, for tests. */
internal object TuckRules {
    const val IDLE_MS = 30_000L

    fun canIdleTuck(
        autoTuck: Boolean, shown: Boolean, calm: Boolean, pressed: Boolean, dragging: Boolean,
        menuOpen: Boolean, bubbleVisible: Boolean, tucked: Boolean,
    ): Boolean = autoTuck && shown && calm && !pressed && !dragging && !menuOpen && !bubbleVisible && !tucked

    /** The idle-tuck deadline, or null when no timer belongs to the current state. */
    fun idleDeadline(canIdleTuck: Boolean, lastActivityAt: Long): Long? =
        if (canIdleTuck) lastActivityAt + IDLE_MS else null

    /** The wake time to schedule for idle tuck: never a deadline that already passed. */
    fun nextWake(canIdleTuck: Boolean, lastActivityAt: Long, now: Long): Long? =
        idleDeadline(canIdleTuck, lastActivityAt)?.takeIf { it > now }

    fun due(now: Long, lastActivityAt: Long): Boolean = now - lastActivityAt >= IDLE_MS

    fun tuckOnDrop(autoTuck: Boolean, velocityX: Float): Boolean = autoTuck && EdgeSnap.flung(velocityX)
}
