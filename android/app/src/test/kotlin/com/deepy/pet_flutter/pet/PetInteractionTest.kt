package com.deepy.pet_flutter.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PetInteractionTest {
    private val area = SafeArea(screenW = 1000, screenH = 2000, left = 40, top = 80, right = 60, bottom = 100)

    @Test fun firstMovePastSlopReportsTotalDisplacement() {
        assertFalse(DragRules.crossedSlop(5f, 3f, 8))
        assertTrue(DragRules.crossedSlop(12f, 5f, 8))
        assertEquals(WindowPos(12, 5), DragRules.offset(112f, 105f, 100f, 100f))
        assertEquals(WindowPos(30, 10), DragRules.offset(130f, 110f, 100f, 100f))
        assertEquals(WindowPos(32, 12), DragRules.offset(132f, 112f, 100f, 100f))
    }

    @Test fun frameRoundTripKeepsRestOrigin() {
        val rest = WindowPos(765, 912)
        val held = FramePx(-8, -42, 92, 158)
        val window = PetFrames.windowAt(rest, held)
        assertEquals(WindowPos(757, 870), window)
        assertEquals(rest, PetFrames.restOf(window, held))
        val restFrame = FramePx(0, 0, 100, 200)
        val back = PetFrames.windowAt(rest, restFrame)
        assertEquals(rest, back)
        assertEquals(rest, PetFrames.restOf(back, restFrame))
    }

    @Test fun safeAreaBoundsUseAllInsets() {
        assertEquals(40, EdgeSnap.minX(area, 0))
        assertEquals(840, EdgeSnap.maxX(area, 100, 0))
        assertEquals(80, EdgeSnap.minY(area, 0))
        assertEquals(1700, EdgeSnap.maxY(area, 200, 0))
    }

    @Test fun dockRoundTripBothSidesAndHeights() {
        val w = 100
        val h = 200
        val margin = 24
        for (side in Side.values()) for (f in listOf(0f, 0.5f, 1f)) {
            val dock = Dock(side, f)
            val at = EdgeSnap.position(dock, w, h, area, margin)
            val back = EdgeSnap.dockFor(at.x, at.y, w, h, area, margin)
            val again = EdgeSnap.position(back, w, h, area, margin)
            assertEquals(side, back.side)
            assertTrue("x ${at.x} vs ${again.x}", kotlin.math.abs(at.x - again.x) <= 1)
            assertTrue("y ${at.y} vs ${again.y}", kotlin.math.abs(at.y - again.y) <= 1)
        }
    }

    @Test fun velocityBoundarySelectsSideAndTucks() {
        val xOnRight = 700
        assertEquals(Side.LEFT, EdgeSnap.sideFor(xOnRight, 100, area, -1200f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, -1199f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, 0f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, 1199f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, 1200f))
        assertEquals(Side.LEFT, EdgeSnap.sideFor(xOnRight, 100, area, -1200f))

        assertFalse(TuckRules.tuckOnDrop(false, -1200f))
        assertFalse(TuckRules.tuckOnDrop(false, 1200f))
        assertFalse(TuckRules.tuckOnDrop(true, -1199f))
        assertFalse(TuckRules.tuckOnDrop(true, 1199f))
        assertTrue(TuckRules.tuckOnDrop(true, -1200f))
        assertTrue(TuckRules.tuckOnDrop(true, 1200f))
    }

    @Test fun idleTuckDeadlineFiresOnceAndNeverWhenOff() {
        val last = 1_000L
        assertTrue(TuckRules.canIdleTuck(true, true, true, false, false, false, false, false))
        assertEquals(31_000L, TuckRules.nextWake(true, last, 30_999L))
        assertNull(TuckRules.nextWake(true, last, 31_000L))
        assertNull(TuckRules.nextWake(true, last, 61_000L))
        assertTrue(TuckRules.due(31_000L, last))
        assertTrue(TuckRules.due(61_000L, last))

        // After the one tuck, the state no longer asks for an idle deadline.
        assertFalse(TuckRules.canIdleTuck(true, true, true, false, false, false, false, true))
        assertNull(TuckRules.nextWake(false, last, 30_999L))

        // Switch off: no idle action and no stale wake.
        assertFalse(TuckRules.canIdleTuck(false, true, true, false, false, false, false, false))
        assertNull(TuckRules.idleDeadline(false, last))
        assertNull(TuckRules.nextWake(false, last, 30_999L))
    }

    @Test fun idleTuckInterruptedByAnyBlockingState() {
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = true, dragging = false, menuOpen = false, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = false, dragging = true, menuOpen = false, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = false, dragging = false, menuOpen = true, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = false, dragging = false, menuOpen = false, bubbleVisible = true, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, calm = false, pressed = false, dragging = false, menuOpen = false, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, shown = false, calm = true, pressed = false, dragging = false, menuOpen = false, bubbleVisible = false, tucked = false))
    }

    @Test fun dropAimHidesOnlyOnArmedNormalRelease() {
        val aim = DropAim()
        aim.begin(); aim.update(targetValid = true, overTarget = true)
        assertTrue(aim.hidesOnRelease(cancelled = false, targetValid = true))
        assertFalse(aim.hidesOnRelease(cancelled = true, targetValid = true))
        assertFalse(aim.hidesOnRelease(cancelled = false, targetValid = false))

        aim.begin(); aim.update(true, true); aim.update(true, false)
        assertFalse(aim.hidesOnRelease(false, true))

        // A previous hit must not leak into the next short drag.
        aim.begin(); aim.update(true, false)
        assertFalse(aim.hidesOnRelease(false, true))
    }

    private fun push(
        fade: Boolean = true,
        quiet: Boolean = false,
        bubble: PetBubble? = null,
        reaction: String? = null,
        state: String = PetPack.IDLE,
        tier: Int = 0,
    ) = PetPush(
        packId = "deepy-whale",
        state = state,
        tier = tier,
        bubble = bubble,
        quiet = quiet,
        fade = fade,
        reaction = reaction,
    )

    private fun shownMachine(now: Long = 1_000L, fade: Boolean = true): OverlayMachine =
        OverlayMachine().apply {
            enabled = true
            canHost = true
            hasPet = true
            interactive = true
            onPush(push(fade = fade), now)
        }

    @Test fun standalonePetShowsWithoutTasksOrBubbles() {
        val machine = shownMachine()
        val decision = machine.decide(1_000L)
        assertEquals(Visibility.SHOWN, decision.visibility)
        assertNull(decision.bubble)
        assertFalse(decision.dimmed)
    }

    @Test fun idleOverFiveMinutesStaysShown() {
        val machine = shownMachine()
        machine.onTouch(1_000L)
        assertEquals(Visibility.SHOWN, machine.decide(301_000L).visibility)
        assertEquals(Visibility.SHOWN, machine.decide(601_000L).visibility)
    }

    @Test fun missingWindowPermissionHides() {
        val machine = shownMachine()
        machine.canHost = false
        val decision = machine.decide(2_000L)
        assertEquals(Visibility.HIDDEN, decision.visibility)
        assertEquals("no window permission", decision.why)
    }

    @Test fun lockPausesAndUnlockResumes() {
        val machine = shownMachine()
        machine.interactive = false
        assertEquals(Visibility.PAUSED, machine.decide(2_000L).visibility)
        machine.interactive = true
        assertEquals(Visibility.SHOWN, machine.decide(2_000L).visibility)
    }

    @Test fun snoozeHidesUntilDeadlineThenShows() {
        val machine = shownMachine()
        machine.snoozedUntil = 50_000L
        val before = machine.decide(20_000L)
        assertEquals(Visibility.HIDDEN, before.visibility)
        assertEquals(50_000L, before.wakeAt)
        assertEquals(Visibility.HIDDEN, machine.decide(49_999L).visibility)
        assertEquals(Visibility.SHOWN, machine.decide(50_000L).visibility)
    }

    @Test fun quietSuppressesBubble() {
        val machine = shownMachine()
        val bubble = PetBubble(id = "b1", text = "你好", kind = "speech", untilMs = 5_000L)
        machine.onPush(push(quiet = true, bubble = bubble), 1_000L)
        assertNull(machine.decide(2_000L).bubble)
    }

    @Test fun dimHappensExactlyTenSecondsAfterIdle() {
        val machine = shownMachine()
        machine.onTouch(1_000L)
        val first = machine.decide(1_000L)
        assertFalse(first.dimmed)
        assertEquals(11_000L, first.wakeAt)
        val justBefore = machine.decide(10_999L)
        assertFalse(justBefore.dimmed)
        assertEquals(11_000L, justBefore.wakeAt)
        assertTrue(machine.decide(11_000L).dimmed)
    }

    @Test fun nonIdleAgentStateStaysClearAndBlocksIdleTuckUntilIdleReturns() {
        val machine = shownMachine()
        machine.onPush(push(state = "working", tier = 2), 1_000L)
        machine.onTouch(1_000L)
        val working = machine.decide(60_000L)
        assertEquals(Visibility.SHOWN, working.visibility)
        assertFalse(working.dimmed)
        val workingPush = machine.last!!
        assertEquals("working", workingPush.state)
        assertEquals(2, workingPush.tier)
        assertFalse(workingPush.calm)
        assertFalse(
            TuckRules.canIdleTuck(
                true, true, calm = workingPush.calm, pressed = false, dragging = false,
                menuOpen = false, bubbleVisible = false, tucked = false,
            ),
        )

        machine.onPush(push(state = PetPack.IDLE), 60_000L)
        machine.onTouch(60_000L)
        val idlePush = machine.last!!
        assertTrue(idlePush.calm)
        assertTrue(
            TuckRules.canIdleTuck(
                true, true, calm = idlePush.calm, pressed = false, dragging = false,
                menuOpen = false, bubbleVisible = false, tucked = false,
            ),
        )
        assertFalse(machine.decide(69_999L).dimmed)
        assertTrue(machine.decide(70_000L).dimmed)
    }

    @Test fun fadeOffKeepsFullOpacityAndBubblePreventsDim() {
        val off = shownMachine(fade = false)
        off.onTouch(1_000L)
        val d = off.decide(60_000L)
        assertEquals(Visibility.SHOWN, d.visibility)
        assertFalse(d.dimmed)
        assertNull(d.wakeAt)

        val machine = shownMachine()
        machine.onTouch(1_000L)
        val bubble = PetBubble(id = "b1", text = "你好", kind = "speech", untilMs = 30_000L)
        machine.onPush(push(bubble = bubble), 1_000L)
        val during = machine.decide(20_000L)
        assertFalse(during.dimmed)
        assertEquals(30_000L, during.wakeAt)
        assertTrue(machine.decide(30_001L).dimmed)
    }

    @Test fun legacyOverlaySwitchMigratesToPackSelectionAndIsIdempotent() {
        val oldOff = mapOf(
            "pack_id" to "deepy-whale",
            "overlay_enabled" to false,
            "pending_overlay_enable" to true,
            "always_show" to true,
            "quiet" to true,
            "fade" to false,
            "size_key" to "custom:36",
            "custom_last_dp" to 36f,
            "hidden_until" to 9_999L,
        )
        val plan = com.deepy.pet_flutter.data.PetMigration.plan(oldOff)
        assertTrue("always_show" in plan.removeKeys)
        assertTrue("overlay_enabled" in plan.removeKeys)
        assertTrue("pending_overlay_enable" in plan.removeKeys)
        assertEquals("none", plan.updates["pack_id"])
        val migrated = (oldOff - plan.removeKeys) + plan.updates
        assertEquals(setOf("pack_id"), plan.updates.keys)
        assertEquals("none", migrated["pack_id"])
        assertEquals(true, migrated["quiet"])
        assertEquals(false, migrated["fade"])
        assertEquals("custom:36", migrated["size_key"])
        assertEquals(36f, migrated["custom_last_dp"])
        assertEquals(9_999L, migrated["hidden_until"])
        assertFalse(com.deepy.pet_flutter.data.PetMigration.plan(migrated).changed)

        // Old overlay on with a chosen pack keeps that pet; an old "none" stays off.
        val oldOn = mapOf("pack_id" to "deepy-whale", "overlay_enabled" to true)
        val onPlan = com.deepy.pet_flutter.data.PetMigration.plan(oldOn)
        assertTrue("overlay_enabled" in onPlan.removeKeys)
        assertTrue(onPlan.updates.isEmpty())
        assertEquals("deepy-whale", (oldOn - onPlan.removeKeys)["pack_id"])

        val oldNone = mapOf("pack_id" to "none", "overlay_enabled" to true)
        val nonePlan = com.deepy.pet_flutter.data.PetMigration.plan(oldNone)
        assertTrue(nonePlan.updates.isEmpty())
        assertEquals("none", (oldNone - nonePlan.removeKeys)["pack_id"])
    }

    @Test fun repeatedCellAnimationUsesFrameCellNotPlaybackIndex() {
        val anim = PetAnimation(
            name = "idle",
            sheet = "idle.png",
            frameW = 10,
            frameH = 10,
            cols = 3,
            box = PetBox(0f, 0f, 10f, 10f),
            frames = listOf(PetFrame(cell = 5, ms = 100), PetFrame(cell = 2, ms = 100), PetFrame(cell = 5, ms = 100)),
            loop = true,
        )
        assertEquals(5, anim.cellAt(0))
        assertEquals(2, anim.cellAt(1))
        assertEquals(5, anim.cellAt(2))
        assertNull(anim.cellAt(3))
        assertEquals(2 to 1, anim.cellGrid(anim.cellAt(0)!!))
        assertEquals(2 to 0, anim.cellGrid(anim.cellAt(1)!!))
        assertEquals(2 to 1, anim.cellGrid(anim.cellAt(2)!!))
    }

    @Test fun customSizeLimitsAndRememberedPreference() {
        assertEquals(15f, PetSize.CUSTOM_MIN)
        assertEquals(90f, PetSize.CUSTOM_MAX)
        assertEquals(30f, PetSize.DEFAULT_CUSTOM_DP)
        assertEquals(36f, PetSize.customDp("custom:36"))
        assertEquals(15f, PetSize.customDp("custom:1"))
        assertEquals(90f, PetSize.customDp("custom:200"))
        assertNull(PetSize.customDp("small"))
        assertNull(PetSize.customDp("custom:abc"))

        assertEquals(36f, PetSize.dpOf("custom:36"))
        assertEquals(40f, PetSize.dpOf("large"))
        assertEquals(30f, PetSize.dpOf("unknown"))

        // Remembered custom height restores when switching away and back; presets clamp too.
        assertEquals(36f, PetSize.rememberedCustomDp("custom:36", 20f))
        assertEquals(42f, PetSize.rememberedCustomDp("small", 42f))
        assertEquals(30f, PetSize.rememberedCustomDp("medium", null))
        assertEquals(90f, PetSize.rememberedCustomDp(null, 200f))
        assertEquals(15f, PetSize.rememberedCustomDp(null, -5f))
        assertEquals(30f, PetSize.rememberedCustomDp(null, Float.NaN))
    }

    @Test fun stillPlayerNeedsNoPerFrameScheduling() {
        val anim = PetAnimation(
            name = "idle",
            sheet = "idle.png",
            frameW = 10,
            frameH = 10,
            cols = 2,
            box = PetBox(0f, 0f, 10f, 10f),
            frames = listOf(PetFrame(0, 100), PetFrame(1, 100)),
            loop = true,
        )
        val calmPlayer = PetPlayer(Random(1))
        calmPlayer.still = true
        calmPlayer.setState(anim, emptyList(), null, now = 1_000L)
        val first = calmPlayer.frame(1_000L)!!
        assertEquals(0, first.index)
        assertNull(first.nextInMs)
        val later = calmPlayer.frame(1_500L)!!
        assertEquals(0, later.index)
        assertNull(later.nextInMs)

        val activePlayer = PetPlayer(Random(1))
        activePlayer.still = true
        activePlayer.setState(anim, null, null, now = 1_000L)
        val active = activePlayer.frame(1_100L)!!
        assertEquals(0, active.index)
        assertNull(active.nextInMs)

        // A one-shot reaction still schedules one wake at its end, not per frame.
        calmPlayer.react(anim, loop = false, now = 2_000L)
        val reaction = calmPlayer.frame(2_050L)!!
        assertEquals(0, reaction.index)
        assertEquals(150L, reaction.nextInMs)
        val backToIdle = calmPlayer.frame(2_200L)!!
        assertEquals(anim, backToIdle.anim)
        assertNull(backToIdle.nextInMs)
    }

    @Test fun staleAsyncLoadTokenIsRejected() {
        val gate = RequestGate()
        val old = gate.next()
        val newest = gate.next()
        assertFalse(gate.isCurrent(old))
        assertTrue(gate.isCurrent(newest))
        gate.cancel()
        assertFalse(gate.isCurrent(newest))
        val after = gate.next()
        assertTrue(gate.isCurrent(after))
        assertFalse(gate.isCurrent(old))
    }
}
