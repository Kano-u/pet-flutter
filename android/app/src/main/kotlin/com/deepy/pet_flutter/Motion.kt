package com.deepy.pet_flutter

import android.view.animation.PathInterpolator

/**
 * Shared motion tokens. Durations and easing live here so the overlay, menu, bubble,
 * drag target and settings page animate with one consistent feel.
 */
object Motion {
    /** Standard ease-out curve used by the original overlay entrance and dim fades. */
    val EASE: PathInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    const val ENTER_MS = 220L
    const val DIM_MS = 400L
    const val UNDIM_MS = 150L
    const val SELECT_MS = 180L
    const val PREVIEW_FADE_MS = 180L
    const val SEGMENT_MS = 180L
    const val MENU_IN_MS = 180L
    const val MENU_OUT_MS = 120L
    const val BUBBLE_IN_MS = 200L
    const val BUBBLE_OUT_MS = 120L
    const val TARGET_IN_MS = 150L
    const val TARGET_HIT_MS = 120L
    const val PRESS_MS = 90L

    /** Entrances and bubbles scale from slightly smaller while fading in. */
    const val ENTER_SCALE = 0.9f
    const val MENU_START_SCALE = 0.92f
    const val BUBBLE_START_SCALE = 0.88f
    const val TARGET_START_SCALE = 0.85f
    const val TARGET_HIT_SCALE = 1.2f
}
