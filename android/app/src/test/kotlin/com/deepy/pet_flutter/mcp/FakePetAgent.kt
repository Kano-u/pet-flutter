package com.deepy.pet_flutter.mcp

import com.deepy.pet_flutter.overlay.AgentSayResult
import com.deepy.pet_flutter.overlay.AgentSnapshot
import com.deepy.pet_flutter.overlay.AgentWaitResult
import com.deepy.pet_flutter.overlay.PetAgent

/** Pure in-memory PetAgent used by protocol and HTTP tests. */
class FakePetAgent : PetAgent {
    var snapshotValue = AgentSnapshot(
        petName = "小鲸鱼",
        packId = "deepy-whale",
        visibility = "shown",
        visibilityReason = "shown",
        state = "idle",
        tier = 0,
        stateExpiresInMs = null,
        quiet = false,
        bubble = null,
    )
    var sayResult = AgentSayResult(displayed = true, reason = null, visibilityReason = null, expiresInMs = 5_000L)
    var showViewResult = AgentSayResult(
        displayed = true,
        reason = null,
        visibilityReason = null,
        expiresInMs = 30_000L,
        cardId = "view-1",
    )
    var waitResult = AgentWaitResult(replied = true, cardId = "view-1", text = "[dsh-ui reply]\n选择：A", reason = null)
    var snapshotCalls = 0
    val setCalls = mutableListOf<Triple<String, Int, Int?>>()
    val sayCalls = mutableListOf<Pair<String, Int>>()
    val showViewCalls = mutableListOf<Pair<String, Int>>()
    val waitCalls = mutableListOf<Pair<String?, Int>>()
    var failSnapshot = false
    var failSet = false
    var failSay = false
    var failShowView = false

    fun resetCalls() {
        snapshotCalls = 0
        setCalls.clear()
        sayCalls.clear()
        showViewCalls.clear()
        waitCalls.clear()
    }

    override fun snapshot(): AgentSnapshot {
        if (failSnapshot) error("boom")
        snapshotCalls++
        return snapshotValue
    }

    override fun setState(state: String, tier: Int, ttlSeconds: Int?): AgentSnapshot {
        if (failSet) error("set failed")
        setCalls += Triple(state, tier, ttlSeconds)
        val effectiveTier = if (state == "idle") 0 else tier.coerceIn(1, 3)
        val expires = if (state == "idle") null else ttlSeconds?.times(1_000L)
        snapshotValue = snapshotValue.copy(
            state = state,
            tier = effectiveTier,
            stateExpiresInMs = expires,
        )
        return snapshotValue
    }

    override fun say(text: String, ttlSeconds: Int): AgentSayResult {
        if (failSay) error("say failed")
        sayCalls += text to ttlSeconds
        return sayResult
    }

    override fun showView(source: String, ttlSeconds: Int): AgentSayResult {
        if (failShowView) error("show view failed")
        showViewCalls += source to ttlSeconds
        return showViewResult
    }

    override fun waitReply(cardId: String?, timeoutSeconds: Int): AgentWaitResult {
        waitCalls += cardId to timeoutSeconds
        return waitResult
    }
}
