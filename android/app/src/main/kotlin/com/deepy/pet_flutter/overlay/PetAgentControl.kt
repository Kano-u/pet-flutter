package com.deepy.pet_flutter.overlay

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class AgentBubbleSnapshot(
    val text: String,
    val expiresInMs: Long,
    val view: Boolean = false,
)

data class AgentReplySnapshot(
    val cardId: String,
    val text: String,
    val atMs: Long,
)

data class AgentSnapshot(
    val petName: String?,
    val packId: String?,
    val visibility: String,
    val visibilityReason: String,
    val state: String,
    val tier: Int,
    val stateExpiresInMs: Long?,
    val quiet: Boolean,
    val bubble: AgentBubbleSnapshot?,
    val lastReply: AgentReplySnapshot? = null,
)

data class AgentSayResult(
    val displayed: Boolean,
    val reason: String?,
    val visibilityReason: String?,
    val expiresInMs: Long?,
    val cardId: String? = null,
    /** Why a view was refused (e.g. the parser's issue when reason is "invalid"). */
    val detail: String? = null,
)

data class AgentWaitResult(
    val replied: Boolean,
    val cardId: String?,
    val text: String?,
    val reason: String?,
)

/** Main-thread control surface used by the MCP server. */
interface PetAgent {
    fun snapshot(): AgentSnapshot
    fun setState(state: String, tier: Int, ttlSeconds: Int?): AgentSnapshot
    fun say(text: String, ttlSeconds: Int): AgentSayResult
    fun showView(source: String, ttlSeconds: Int): AgentSayResult
    fun waitReply(cardId: String?, timeoutSeconds: Int): AgentWaitResult
}

/** Serializes MCP calls onto the main thread; HTTP threads wait with a bounded timeout. */
class PetAgentControl(
    private val engine: PetOverlayEngine,
    private val timeoutMs: Long = 3_000L,
) : PetAgent {
    private val main = Handler(Looper.getMainLooper())

    override fun snapshot(): AgentSnapshot = onMain { engine.agentSnapshot() }

    override fun setState(state: String, tier: Int, ttlSeconds: Int?): AgentSnapshot =
        onMain { engine.setAgentState(state, tier, ttlSeconds) }

    override fun say(text: String, ttlSeconds: Int): AgentSayResult =
        onMain { engine.sayAgent(text, ttlSeconds) }

    override fun showView(source: String, ttlSeconds: Int): AgentSayResult {
        // Parse once in the real (Dart) renderer before claiming success: an
        // unreadable card must not come back as displayed=true with no effect.
        val problem = engine.validateViewSource(source)
        if (problem != null) {
            return AgentSayResult(
                displayed = false,
                reason = "invalid",
                visibilityReason = null,
                expiresInMs = null,
                detail = problem,
            )
        }
        return onMain { engine.showView(source, ttlSeconds) }
    }

    /** Blocks the calling HTTP worker, never the main thread. */
    override fun waitReply(cardId: String?, timeoutSeconds: Int): AgentWaitResult =
        engine.waitReply(cardId, timeoutSeconds)

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = CountDownLatch(1)
        val result = AtomicReference<T>()
        val failure = AtomicReference<Throwable>()
        val posted = main.post {
            try {
                result.set(block())
            } catch (t: Throwable) {
                failure.set(t)
            } finally {
                latch.countDown()
            }
        }
        if (!posted) throw IllegalStateException("main thread unavailable")
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            throw IllegalStateException("timed out waiting for the pet")
        }
        failure.get()?.let { throw IllegalStateException(it.message ?: it.javaClass.simpleName, it) }
        return result.get()
    }
}
