package com.deepy.pet_flutter.pet

/** State reported by a connected Agent, with an optional monotonic expiry. */
data class AgentRuntimeState(
    val state: String,
    val tier: Int,
    val expiresInMs: Long?,
)

/** Pure state holder for the Agent-owned animation state; timing is supplied by the caller. */
class AgentPresence {
    var state: String = PetPack.IDLE
        private set
    var tier: Int = 0
        private set
    var expiresAt: Long? = null
        private set

    fun set(state: String, tier: Int, ttlMs: Long?, now: Long) {
        this.state = state
        this.tier = if (state == PetPack.IDLE) 0 else tier.coerceIn(1, 3)
        expiresAt = if (state == PetPack.IDLE) null else ttlMs?.let { now + it }
    }

    fun clear() {
        state = PetPack.IDLE
        tier = 0
        expiresAt = null
    }

    /** Clears the state when its deadline passed. Returns true when it changed. */
    fun expireIfDue(now: Long): Boolean {
        val deadline = expiresAt ?: return false
        if (now < deadline) return false
        clear()
        return true
    }

    /** Remaining time, or null when the state has no expiry. */
    fun remaining(now: Long): Long? = expiresAt?.let { (it - now).coerceAtLeast(0L) }

    fun snapshot(now: Long) = AgentRuntimeState(state, tier, remaining(now))
}
