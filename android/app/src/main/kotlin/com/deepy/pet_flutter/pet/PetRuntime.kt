package com.deepy.pet_flutter.pet

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.deepy.pet_flutter.R
import com.deepy.pet_flutter.data.PetLibrary
import com.deepy.pet_flutter.data.PetPrefs
import kotlin.random.Random

/**
 * Standalone host for the pet pack: turns user actions into reactions and speech.
 * Pack animations stay as authored; all speech comes from string resources.
 */
class PetRuntime(
    context: Context,
    private val prefs: PetPrefs,
    private val emit: (PetPush) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private val random = Random.Default
    private var pack: PetPack? = null
    private var bubble: SpeechSlot? = null
    private val agent = AgentPresence()
    private var bubbleSeq = 0L
    private var reactionKey: String? = null
    private var reactionLoop = false

    private val bubbleOff = Runnable { clearBubble() }
    private val agentOff = Runnable {
        if (agent.expireIfDue(SystemClock.uptimeMillis())) publish(reactionKey, reactionLoop)
    }
    private val reactionOff = Runnable {
        reactionKey = null
        reactionLoop = false
        publish(null, false)
    }

    init {
        reloadPack()
    }

    private fun str(id: Int, vararg args: Any): String =
        if (args.isEmpty()) appContext.getString(id) else appContext.getString(id, *args)

    /** Re-publishes the current state after a display-only pref changed (no reset, no re-decode). */
    internal fun refreshPrefs() {
        if (prefs.quiet && bubble != null) {
            main.removeCallbacks(bubbleOff)
            bubble = null
        }
        publish(reactionKey, reactionLoop)
    }

    fun reloadPack() {
        val id = prefs.packId
        pack = runCatching { PetLibrary.load(appContext, id) }.getOrNull()
        if (pack == null) {
            clearBubble()
            clearReaction()
        }
        publish(reactionKey, reactionLoop)
    }

    fun greet() {
        if (prefs.hasSeenWelcome) return
        prefs.hasSeenWelcome = true
        bubble(str(R.string.bubble_welcome), 3_400)
    }

    fun tap(left: Boolean) {
        val kind = if (left) "tapLeft" else "tapRight"
        val anim = pack?.reaction(kind) ?: pack?.reaction(if (left) "tapRight" else "tapLeft")
        if (anim != null) {
            playReaction(kindFor(anim, kind), anim, false, anim.totalMs)
            if (bubble == null && random.nextFloat() < 0.45f) {
                bubble(
                    when (random.nextInt(3)) {
                        0 -> str(if (left) R.string.bubble_tap_left else R.string.bubble_tap_right)
                        1 -> str(R.string.bubble_tap_comfy)
                        else -> str(R.string.bubble_play)
                    },
                    (anim.totalMs + 1_400L).coerceIn(2_000L, 4_200L),
                )
            }
        } else {
            bubble(str(R.string.bubble_here), 2_200)
        }
    }

    fun tickle() {
        val anim = pack?.reaction("tickle") ?: pack?.reaction("tapRight") ?: pack?.reaction("tapLeft")
        if (anim != null) {
            val loops = anim.loop
            val ms = if (loops) 2 * anim.totalMs else anim.totalMs
            playReaction(kindFor(anim, "tickle"), anim, loops, ms)
            bubble(str(R.string.bubble_tickle), 2_200)
        } else {
            bubble(str(R.string.bubble_giggle), 2_000)
        }
    }

    fun dragStart() {
        val anim = pack?.reaction("drag") ?: return
        playReaction("drag", anim, true, 0)
    }

    fun dragEnd() {
        if (reactionKey == "drag") {
            main.removeCallbacks(reactionOff)
            reactionKey = null
            reactionLoop = false
            publish(null, false)
        }
    }

    fun setAgentState(state: String, tier: Int, ttlSeconds: Int?) {
        val now = SystemClock.uptimeMillis()
        main.removeCallbacks(agentOff)
        val ttlMs = ttlSeconds?.let { it * 1_000L }
        agent.set(state, tier, ttlMs, now)
        if (agent.expiresAt != null) main.postDelayed(agentOff, ttlMs!! + 20L)
        publish(reactionKey, reactionLoop)
    }

    fun clearAgentState() {
        main.removeCallbacks(agentOff)
        agent.clear()
        publish(reactionKey, reactionLoop)
    }

    /** Snapshot for MCP; lazily expires the state so readers never see a stale deadline. */
    fun agentState(now: Long = SystemClock.uptimeMillis()): AgentRuntimeState {
        if (agent.expireIfDue(now)) publish(reactionKey, reactionLoop)
        return agent.snapshot(now)
    }

    fun currentBubble(now: Long = SystemClock.uptimeMillis()): SpeechSlot? =
        bubble?.takeIf { now < it.showUntil }

    /** Shows an Agent-owned bubble. Returns false in quiet mode; hidden checks live in the engine. */
    fun sayAgent(text: String, ttlSeconds: Int): Boolean {
        if (prefs.quiet) return false
        bubble(text, ttlSeconds * 1_000L, agent = true)
        return true
    }

    /** Shows an Agent-owned dsh-ui visual reply card. Returns false in quiet mode. */
    fun showView(source: String, ttlSeconds: Int): Boolean {
        if (prefs.quiet) return false
        bubble("", ttlSeconds * 1_000L, agent = true, source = source, interactive = true)
        return true
    }

    fun reset() {
        main.removeCallbacks(agentOff)
        agent.clear()
        clearBubble()
        clearReaction()
        publish(null, false)
    }

    fun dismissBubble() {
        if (bubble != null) clearBubble()
    }

    private fun kindFor(anim: PetAnimation, fallback: String): String {
        val reactions = pack?.reactions ?: return fallback
        return reactions.entries.firstOrNull { it.value.contains(anim.name) }?.key ?: fallback
    }

    private fun playReaction(key: String, anim: PetAnimation, loop: Boolean, ms: Long) {
        reactionKey = key
        reactionLoop = loop
        main.removeCallbacks(reactionOff)
        if (ms > 0) main.postDelayed(reactionOff, ms + 40)
        publish(reactionKey, reactionLoop)
    }

    private fun clearReaction() {
        main.removeCallbacks(reactionOff)
        reactionKey = null
        reactionLoop = false
    }

    private fun bubble(
        text: String,
        ttlMs: Long,
        agent: Boolean = false,
        source: String? = null,
        interactive: Boolean = false,
    ) {
        if (prefs.quiet) return
        val now = SystemClock.uptimeMillis()
        val maxTtl = if (source != null) 300_000L else 30_000L
        val ttl = if (agent) ttlMs.coerceIn(1_000L, maxTtl) else ttlMs.coerceIn(1_800L, 5_000L)
        val prefix = when {
            source != null -> "view"
            agent -> "agent"
            else -> "local"
        }
        val id = if (!agent) "local-${now}" else "$prefix-${++bubbleSeq}-${now}"
        val slot = SpeechSlot(id, text, now, now + ttl, now + ttl, agent, source, interactive)
        main.removeCallbacks(bubbleOff)
        bubble = slot
        // A speech bubble is more important than a small reaction; publish together.
        publish(reactionKey, reactionLoop)
        main.postDelayed(bubbleOff, ttl + 80)
    }

    private fun clearBubble() {
        main.removeCallbacks(bubbleOff)
        if (bubble == null) return
        bubble = null
        publish(reactionKey, reactionLoop)
    }

    private fun publish(reaction: String?, loop: Boolean) {
        val p = pack
        val now = SystemClock.uptimeMillis()
        val packId = if (p != null) prefs.packId else null
        val visibleBubble = bubble?.takeIf { now < it.showUntil }
        emit(
            PetPush(
                packId = packId,
                state = agent.state,
                tier = agent.tier,
                bubble = visibleBubble?.let {
                    PetBubble(
                        id = it.id,
                        text = it.text,
                        kind = if (it.source != null) "view" else "speech",
                        untilMs = it.showUntil,
                        source = it.source,
                        interactive = it.interactive,
                    )
                },
                quiet = prefs.quiet,
                reduceMotion = false,
                fade = prefs.fade,
                reaction = reaction,
                reactionLoop = loop,
            ),
        )
    }
}

/** A speech bubble with a fixed lifetime on screen. */
class SpeechSlot(
    val id: String,
    val text: String,
    val shownAt: Long,
    val showUntil: Long,
    val wakeAt: Long,
    val agent: Boolean = false,
    val source: String? = null,
    val interactive: Boolean = false,
) {
    /** Remaining milliseconds, for scheduling the next machine tick. */
    fun remaining(now: Long): Long = (showUntil - now).coerceAtLeast(0)
}
