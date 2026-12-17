package com.deepy.pet_flutter.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPresenceTest {
    @Test fun startsIdleWithNoTierOrDeadline() {
        val presence = AgentPresence()
        assertEquals(PetPack.IDLE, presence.state)
        assertEquals(0, presence.tier)
        assertNull(presence.expiresAt)
        assertEquals(AgentRuntimeState(PetPack.IDLE, 0, null), presence.snapshot(now = 1_000L))
    }

    @Test fun setStoresTierAndRemainingTime() {
        val presence = AgentPresence()
        presence.set("working", tier = 2, ttlMs = 5_000L, now = 10_000L)
        assertEquals("working", presence.state)
        assertEquals(2, presence.tier)
        assertEquals(15_000L, presence.expiresAt)
        assertEquals(5_000L, presence.remaining(10_000L))
        assertEquals(4_000L, presence.remaining(11_000L))
        assertEquals(0L, presence.remaining(20_000L))
    }

    @Test fun expireIfDueClearsOnlyAtOrAfterDeadline() {
        val presence = AgentPresence()
        presence.set("error", tier = 1, ttlMs = 1_000L, now = 500L)
        assertFalse(presence.expireIfDue(1_499L))
        assertEquals("error", presence.state)
        assertTrue(presence.expireIfDue(1_500L))
        assertEquals(PetPack.IDLE, presence.state)
        assertEquals(0, presence.tier)
        assertNull(presence.expiresAt)
        assertFalse(presence.expireIfDue(9_999L))
    }

    @Test fun newerSetReplacesOldDeadlineAndNoTtlStays() {
        val presence = AgentPresence()
        presence.set("working", tier = 1, ttlMs = 10_000L, now = 0L)
        presence.set("thinking", tier = 3, ttlMs = 3_000L, now = 1_000L)
        assertEquals(4_000L, presence.expiresAt)
        assertFalse(presence.expireIfDue(3_999L))
        assertTrue(presence.expireIfDue(4_000L))

        presence.set("juggling", tier = 9, ttlMs = null, now = 5_000L)
        assertEquals(3, presence.tier)
        assertNull(presence.expiresAt)
        assertFalse(presence.expireIfDue(1_000_000L))
    }

    @Test fun idleAndClearDiscardDeadlineAndClampTier() {
        val presence = AgentPresence()
        presence.set("working", tier = 0, ttlMs = null, now = 0L)
        assertEquals(1, presence.tier)
        presence.set("idle", tier = 3, ttlMs = 50_000L, now = 1_000L)
        assertEquals(PetPack.IDLE, presence.state)
        assertEquals(0, presence.tier)
        assertNull(presence.expiresAt)

        presence.set("carrying", tier = 2, ttlMs = 5_000L, now = 2_000L)
        presence.clear()
        assertEquals(PetPack.IDLE, presence.state)
        assertEquals(0, presence.tier)
        assertNull(presence.remaining(2_000L))
    }
}
