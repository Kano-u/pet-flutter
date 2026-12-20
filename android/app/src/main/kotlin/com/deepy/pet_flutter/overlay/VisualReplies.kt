package com.deepy.pet_flutter.overlay

import java.util.LinkedHashMap

/**
 * 可视化卡片的回答存储与阻塞等待。写/清理在主线程，等待在 MCP 工作线程用
 * 条件变量等待；卡片被替换、清除或安静模式收起时唤醒等待者并给出原因。
 */
internal class VisualReplies {
    data class Reply(val cardId: String, val text: String, val atMs: Long)

    data class Outcome(val replied: Boolean, val cardId: String?, val text: String?, val reason: String?)

    private val lock = Object()
    private var last: Reply? = null
    private var seq = 0L
    private var active: String? = null
    private val ended = LinkedHashMap<String, String>()
    private var shutdown = false

    /** Monotonic milliseconds for deadlines (pure JVM so unit tests need no Android clock mock). */
    private fun tick(): Long = System.nanoTime() / 1_000_000L

    fun activate(cardId: String) = synchronized(lock) {
        if (shutdown) return@synchronized
        val prev = active
        if (prev != null && prev != cardId) remember(prev, "replaced")
        active = cardId
        lock.notifyAll()
    }

    fun recordReply(cardId: String, text: String) = synchronized(lock) {
        seq += 1
        last = Reply(cardId, text, System.currentTimeMillis())
        lock.notifyAll()
    }

    fun end(cardId: String, reason: String) = synchronized(lock) {
        if (active == cardId) active = null
        remember(cardId, reason)
        lock.notifyAll()
    }

    /** Ends the active card for a reload/teardown without stopping the store for future cards. */
    fun cancelActive(reason: String = "cancelled") = synchronized(lock) {
        active?.let { remember(it, reason) }
        active = null
        lock.notifyAll()
    }

    fun shutdown() = synchronized(lock) {
        shutdown = true
        active?.let { remember(it, "cancelled") }
        active = null
        lock.notifyAll()
    }

    fun lastReply(): Reply? = synchronized(lock) { last }

    fun wait(cardId: String?, timeoutMs: Long): Outcome = synchronized(lock) {
        val deadline = tick() + timeoutMs.coerceAtLeast(0)
        val startSeq = seq
        while (true) {
            if (shutdown) return Outcome(false, cardId, null, "cancelled")
            val l = last
            if (cardId != null) {
                if (l != null && l.cardId == cardId) return Outcome(true, cardId, l.text, null)
                if (active != cardId) {
                    val reason = ended[cardId] ?: if (active == null) "dismissed" else "replaced"
                    return Outcome(false, cardId, null, reason)
                }
            } else {
                if (l != null && seq > startSeq) return Outcome(true, l.cardId, l.text, null)
                if (active == null) return Outcome(false, null, null, "dismissed")
            }
            val left = deadline - tick()
            if (left <= 0) return Outcome(false, cardId ?: active, null, "timeout")
            try {
                lock.wait(left)
            } catch (_: InterruptedException) {
                return Outcome(false, cardId, null, "cancelled")
            }
        }
        @Suppress("UNREACHABLE_CODE")
        Outcome(false, cardId, null, "timeout")
    }

    private fun remember(cardId: String, reason: String) {
        ended[cardId] = reason
        if (ended.size > 32) ended.remove(ended.keys.first())
    }
}
