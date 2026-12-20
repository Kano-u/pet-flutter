package com.deepy.pet_flutter.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class VisualRepliesTest {
    @Test fun waitWakesWhenReplyArrivesFromAnotherThread() {
        val replies = VisualReplies()
        replies.activate("v1")
        val out = arrayOfNulls<VisualReplies.Outcome>(1)
        val started = CountDownLatch(1)
        val worker = Thread {
            started.countDown()
            out[0] = replies.wait("v1", 2_000)
        }
        worker.start()
        assertTrue(started.await(1, TimeUnit.SECONDS))
        Thread.sleep(30)
        replies.recordReply("v1", "[dsh-ui reply]\n选择：方案 A")
        worker.join(2_000)
        val result = out[0]!!
        assertTrue(result.replied)
        assertEquals("v1", result.cardId)
        assertEquals("[dsh-ui reply]\n选择：方案 A", result.text)
        assertEquals("v1", replies.lastReply()?.cardId)
    }

    @Test fun immediateWaitAfterReplyReturnsIt() {
        val replies = VisualReplies()
        replies.activate("v1")
        replies.recordReply("v1", "[dsh-ui reply]\n确认")
        val result = replies.wait("v1", 0)
        assertTrue(result.replied)
        assertEquals("[dsh-ui reply]\n确认", result.text)
    }

    @Test fun replacingCardWakesWaiterWithReplaced() {
        val replies = VisualReplies()
        replies.activate("v1")
        val out = arrayOfNulls<VisualReplies.Outcome>(1)
        val worker = Thread { out[0] = replies.wait("v1", 2_000) }
        worker.start()
        Thread.sleep(30)
        replies.activate("v2")
        worker.join(2_000)
        assertFalse(out[0]!!.replied)
        assertEquals("replaced", out[0]!!.reason)
    }

    @Test fun clearingCardWakesWaiterWithDismissed() {
        val replies = VisualReplies()
        replies.activate("v1")
        val out = arrayOfNulls<VisualReplies.Outcome>(1)
        val worker = Thread { out[0] = replies.wait("v1", 2_000) }
        worker.start()
        Thread.sleep(30)
        replies.end("v1", "dismissed")
        worker.join(2_000)
        assertFalse(out[0]!!.replied)
        assertEquals("dismissed", out[0]!!.reason)
    }

    @Test fun cancelActiveWakesWaiterButKeepsWorkingForNextCard() {
        val replies = VisualReplies()
        replies.activate("v1")
        val out = arrayOfNulls<VisualReplies.Outcome>(1)
        val worker = Thread { out[0] = replies.wait("v1", 2_000) }
        worker.start()
        Thread.sleep(30)
        replies.cancelActive()
        worker.join(2_000)
        assertFalse(out[0]!!.replied)
        assertEquals("cancelled", out[0]!!.reason)

        replies.activate("v2")
        replies.recordReply("v2", "[dsh-ui reply]\n确认")
        val next = replies.wait("v2", 0)
        assertTrue(next.replied)
        assertEquals("[dsh-ui reply]\n确认", next.text)
    }

    @Test fun timeoutAndShutdownAreReported() {
        val replies = VisualReplies()
        val unknown = replies.wait("nope", 0)
        assertFalse(unknown.replied)
        assertEquals("dismissed", unknown.reason)

        replies.activate("v1")
        val timed = replies.wait("v1", 30)
        assertFalse(timed.replied)
        assertEquals("timeout", timed.reason)

        val out = arrayOfNulls<VisualReplies.Outcome>(1)
        val worker = Thread { out[0] = replies.wait("v1", 2_000) }
        worker.start()
        Thread.sleep(30)
        replies.shutdown()
        worker.join(2_000)
        assertFalse(out[0]!!.replied)
        assertEquals("cancelled", out[0]!!.reason)
    }
}
