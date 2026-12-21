package com.deepy.pet_flutter.mcp

import com.deepy.pet_flutter.overlay.AgentBubbleSnapshot
import com.deepy.pet_flutter.overlay.AgentSayResult
import com.deepy.pet_flutter.overlay.AgentSnapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolTest {
    private val agent = FakePetAgent()
    private val protocol = McpProtocol(agent)

    private fun request(method: String, params: JSONObject? = null, id: Any? = 1): String {
        val out = JSONObject().put("jsonrpc", "2.0").put("method", method)
        if (params != null) out.put("params", params)
        if (id != null) out.put("id", id)
        return out.toString()
    }

    private fun call(method: String, params: JSONObject? = null, id: Any? = 1): Pair<McpReply, JSONObject> {
        val reply = protocol.handle(request(method, params, id))
        return reply to JSONObject(reply.body!!)
    }

    private fun assertJsonEquals(expected: Any?, actual: Any?) {
        when (expected) {
            is JSONObject -> {
                assertTrue("Expected an object but was $actual", actual is JSONObject)
                val actualObject = actual as JSONObject
                val expectedKeys = expected.keys().asSequence().toSet()
                val actualKeys = actualObject.keys().asSequence().toSet()
                assertEquals(expectedKeys, actualKeys)
                for (key in expectedKeys) assertJsonEquals(expected.opt(key), actualObject.opt(key))
            }
            is JSONArray -> {
                assertTrue("Expected an array but was $actual", actual is JSONArray)
                val actualArray = actual as JSONArray
                assertEquals(expected.length(), actualArray.length())
                for (i in 0 until expected.length()) assertJsonEquals(expected.opt(i), actualArray.opt(i))
            }
            is Number -> {
                assertTrue("Expected a number but was $actual", actual is Number)
                assertEquals(expected.toDouble(), (actual as Number).toDouble(), 0.0)
            }
            else -> assertEquals(expected, actual)
        }
    }

    private fun toolCall(name: String, args: JSONObject): JSONObject {
        val params = JSONObject().put("name", name).put("arguments", args)
        val (reply, root) = call("tools/call", params)
        assertEquals(200, reply.status)
        assertFalse(root.has("error"))
        val result = root.getJSONObject("result")
        assertTrue(result.has("structuredContent"))
        val text = result.getJSONArray("content").getJSONObject(0).getString("text")
        assertJsonEquals(result.getJSONObject("structuredContent"), JSONObject(text))
        return result
    }

    private fun tools(root: JSONObject): JSONArray = root.getJSONObject("result").getJSONArray("tools")

    private fun toolByName(tools: JSONArray, name: String): JSONObject =
        (0 until tools.length()).map { tools.getJSONObject(it) }.first { it.getString("name") == name }

    @Test fun legacyInitializeNegotiatesVersionAndHandlesNotifications() {
        val params = JSONObject()
            .put("protocolVersion", "2025-06-18")
            .put("capabilities", JSONObject())
            .put("clientInfo", JSONObject().put("name", "test").put("version", "1"))
        val (reply, root) = call("initialize", params, id = "init-1")
        assertEquals(200, reply.status)
        assertEquals("init-1", root.getString("id"))
        val result = root.getJSONObject("result")
        assertEquals("2025-06-18", result.getString("protocolVersion"))
        assertEquals("deepy-pet", result.getJSONObject("serverInfo").getString("name"))
        assertTrue(result.getJSONObject("capabilities").has("tools"))
        assertTrue(result.getString("instructions").isNotBlank())

        val (oldReply, oldRoot) = call("initialize", JSONObject().put("protocolVersion", "2025-03-26"))
        assertEquals(200, oldReply.status)
        assertEquals("2025-03-26", oldRoot.getJSONObject("result").getString("protocolVersion"))

        val (futureReply, futureRoot) = call("initialize", JSONObject().put("protocolVersion", "2099-01-01"))
        assertEquals(200, futureReply.status)
        assertEquals(McpProtocol.LEGACY_LATEST, futureRoot.getJSONObject("result").getString("protocolVersion"))

        val initialized = protocol.handle(
            JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized").toString(),
        )
        assertEquals(202, initialized.status)
        assertNull(initialized.body)

        val cancelled = protocol.handle(
            JSONObject().put("jsonrpc", "2.0").put("method", "notifications/cancelled").toString(),
        )
        assertEquals(202, cancelled.status)
        assertNull(cancelled.body)

        val (pingReply, pingRoot) = call("ping")
        assertEquals(200, pingReply.status)
        assertEquals(0, pingRoot.getJSONObject("result").length())
    }

    @Test fun legacyToolsListDeclaresFiveToolsAndSchemas() {
        val (reply, root) = call("tools/list")
        assertEquals(200, reply.status)
        val result = root.getJSONObject("result")
        assertFalse(result.has("resultType"))
        val tools = tools(root)
        assertEquals(
            listOf("pet_get_state", "pet_set_state", "pet_say", "pet_show_view", "pet_wait_reply"),
            (0 until tools.length()).map { tools.getJSONObject(it).getString("name") },
        )

        val getSchema = toolByName(tools, "pet_get_state").getJSONObject("inputSchema")
        assertEquals("object", getSchema.getString("type"))
        assertEquals(0, getSchema.getJSONObject("properties").length())

        val setSchema = toolByName(tools, "pet_set_state").getJSONObject("inputSchema")
        assertEquals("state", setSchema.getJSONArray("required").getString(0))
        val setProps = setSchema.getJSONObject("properties")
        assertEquals(
            McpProtocol.STATES,
            setProps.getJSONObject("state").getJSONArray("enum").let { arr ->
                (0 until arr.length()).map { arr.getString(it) }
            },
        )
        assertEquals(1, setProps.getJSONObject("tier").getInt("minimum"))
        assertEquals(3, setProps.getJSONObject("tier").getInt("maximum"))
        assertEquals(86_400, setProps.getJSONObject("ttlSeconds").getInt("maximum"))

        val saySchema = toolByName(tools, "pet_say").getJSONObject("inputSchema")
        assertEquals("text", saySchema.getJSONArray("required").getString(0))
        val sayProps = saySchema.getJSONObject("properties")
        assertEquals(200, sayProps.getJSONObject("text").getInt("maxLength"))
        assertEquals(5, sayProps.getJSONObject("ttlSeconds").getInt("default"))
        assertEquals(30, sayProps.getJSONObject("ttlSeconds").getInt("maximum"))

        val viewSchema = toolByName(tools, "pet_show_view").getJSONObject("inputSchema")
        assertEquals("source", viewSchema.getJSONArray("required").getString(0))
        val viewProps = viewSchema.getJSONObject("properties")
        assertEquals(16_384, viewProps.getJSONObject("source").getInt("maxLength"))
        assertEquals(30, viewProps.getJSONObject("ttlSeconds").getInt("default"))
        assertEquals(300, viewProps.getJSONObject("ttlSeconds").getInt("maximum"))

        val waitSchema = toolByName(tools, "pet_wait_reply").getJSONObject("inputSchema")
        val waitProps = waitSchema.getJSONObject("properties")
        assertEquals(60, waitProps.getJSONObject("timeoutSeconds").getInt("maximum"))
        assertEquals(0, waitProps.getJSONObject("timeoutSeconds").getInt("minimum"))
    }

    @Test fun modernDiscoveryAndMetadataNegotiation() {
        val meta = JSONObject()
            .put("io.modelcontextprotocol/protocolVersion", McpProtocol.MODERN_VERSION)
            .put("io.modelcontextprotocol/clientCapabilities", JSONObject())
        val discoverParams = JSONObject().put("_meta", meta)
        val (discoverReply, discoverRoot) = call("server/discover", discoverParams)
        assertEquals(200, discoverReply.status)
        val discover = discoverRoot.getJSONObject("result")
        assertEquals("complete", discover.getString("resultType"))
        assertTrue(discover.getJSONObject("capabilities").has("tools"))
        assertEquals("deepy-pet", discover.getJSONObject("_meta").getJSONObject("io.modelcontextprotocol/serverInfo").getString("name"))
        assertTrue(discover.getLong("ttlMs") > 0)
        assertEquals("public", discover.getString("cacheScope"))
        val supported = discover.getJSONArray("supportedVersions").let { arr ->
            (0 until arr.length()).map { arr.getString(it) }
        }
        assertTrue(McpProtocol.MODERN_VERSION in supported)
        assertTrue("2025-06-18" in supported)

        val (listReply, listRoot) = call("tools/list", JSONObject().put("_meta", meta))
        assertEquals(200, listReply.status)
        val listResult = listRoot.getJSONObject("result")
        assertEquals("complete", listResult.getString("resultType"))
        assertEquals(5, listResult.getJSONArray("tools").length())

        val callParams = JSONObject()
            .put("name", "pet_get_state")
            .put("arguments", JSONObject())
            .put("_meta", meta)
        val (callReply, callRoot) = call("tools/call", callParams)
        assertEquals(200, callReply.status)
        val callResult = callRoot.getJSONObject("result")
        assertEquals("complete", callResult.getString("resultType"))
        assertFalse(callResult.getBoolean("isError"))

        val badMeta = JSONObject()
            .put("io.modelcontextprotocol/protocolVersion", "2025-11-25")
            .put("io.modelcontextprotocol/clientCapabilities", JSONObject())
        val (badReply, badRoot) = call("tools/list", JSONObject().put("_meta", badMeta))
        assertEquals(400, badReply.status)
        val badError = badRoot.getJSONObject("error")
        assertEquals(-32022, badError.getInt("code"))
        assertEquals("2025-11-25", badError.getJSONObject("data").getString("requested"))
        assertTrue(badError.getJSONObject("data").getJSONArray("supported").length() >= 4)

        val noCaps = JSONObject().put(
            "_meta",
            JSONObject().put("io.modelcontextprotocol/protocolVersion", McpProtocol.MODERN_VERSION),
        )
        val (noCapsReply, noCapsRoot) = call("tools/list", noCaps)
        assertEquals(400, noCapsReply.status)
        assertEquals(-32602, noCapsRoot.getJSONObject("error").getInt("code"))

        // Without version metadata a tools/list request is treated as a legacy client.
        val (noMetaReply, noMetaRoot) = call("tools/list", JSONObject().put("_meta", JSONObject()))
        assertEquals(200, noMetaReply.status)
        assertFalse(noMetaRoot.getJSONObject("result").has("resultType"))

        val (pingReply, pingRoot) = call("ping", JSONObject().put("_meta", meta))
        assertEquals(404, pingReply.status)
        assertEquals(-32601, pingRoot.getJSONObject("error").getInt("code"))
    }

    @Test fun getStateReturnsNullableSnapshotAndToolErrors() {
        agent.snapshotValue = AgentSnapshot(
            petName = "小鲸鱼",
            packId = "deepy-whale",
            visibility = "hidden",
            visibilityReason = "app on screen",
            state = "working",
            tier = 2,
            stateExpiresInMs = 12_000L,
            quiet = false,
            bubble = AgentBubbleSnapshot("正在整理文件…", 4_200L),
        )
        val result = toolCall("pet_get_state", JSONObject())
        assertFalse(result.getBoolean("isError"))
        val state = result.getJSONObject("structuredContent")
        assertEquals("小鲸鱼", state.getString("petName"))
        assertEquals("deepy-whale", state.getString("packId"))
        assertEquals("hidden", state.getString("visibility"))
        assertEquals("app on screen", state.getString("visibilityReason"))
        assertEquals("working", state.getString("state"))
        assertEquals(2, state.getInt("tier"))
        assertEquals(12_000L, state.getLong("stateExpiresInMs"))
        assertFalse(state.getBoolean("quiet"))
        assertEquals("正在整理文件…", state.getJSONObject("bubble").getString("text"))
        assertEquals(4_200L, state.getJSONObject("bubble").getLong("expiresInMs"))
        assertEquals(1, agent.snapshotCalls)

        agent.snapshotValue = AgentSnapshot(
            petName = null,
            packId = null,
            visibility = "shown",
            visibilityReason = "shown",
            state = "idle",
            tier = 0,
            stateExpiresInMs = null,
            quiet = true,
            bubble = null,
        )
        val idle = toolCall("pet_get_state", JSONObject()).getJSONObject("structuredContent")
        assertTrue(idle.isNull("petName"))
        assertTrue(idle.isNull("packId"))
        assertTrue(idle.isNull("stateExpiresInMs"))
        assertTrue(idle.isNull("bubble"))
        assertTrue(idle.getBoolean("quiet"))

        agent.failSnapshot = true
        val failed = toolCall("pet_get_state", JSONObject())
        assertTrue(failed.getBoolean("isError"))
        assertTrue(failed.getJSONObject("structuredContent").getString("error").contains("boom"))
        agent.failSnapshot = false
    }

    @Test fun setStateValidatesArgumentsAndCallsAgent() {
        agent.resetCalls()
        val result = toolCall(
            "pet_set_state",
            JSONObject().put("state", "working").put("tier", 2).put("ttlSeconds", 5),
        )
        assertFalse(result.getBoolean("isError"))
        var state = result.getJSONObject("structuredContent")
        assertEquals("working", state.getString("state"))
        assertEquals(2, state.getInt("tier"))
        assertEquals(5_000L, state.getLong("stateExpiresInMs"))
        assertEquals(Triple("working", 2, 5), agent.setCalls.single())

        val defaulted = toolCall("pet_set_state", JSONObject().put("state", "thinking"))
        assertFalse(defaulted.getBoolean("isError"))
        state = defaulted.getJSONObject("structuredContent")
        assertEquals("thinking", state.getString("state"))
        assertEquals(1, state.getInt("tier"))
        assertTrue(state.isNull("stateExpiresInMs"))
        assertEquals(Triple("thinking", 1, null), agent.setCalls.last())

        val idle = toolCall(
            "pet_set_state",
            JSONObject().put("state", "idle").put("tier", 3).put("ttlSeconds", 10),
        )
        state = idle.getJSONObject("structuredContent")
        assertEquals("idle", state.getString("state"))
        assertEquals(0, state.getInt("tier"))
        assertTrue(state.isNull("stateExpiresInMs"))
        assertEquals(Triple("idle", 3, 10), agent.setCalls.last())

        val before = agent.setCalls.size
        val invalid = listOf(
            JSONObject(),
            JSONObject().put("state", "flying"),
            JSONObject().put("state", 5),
            JSONObject().put("state", "working").put("tier", 0),
            JSONObject().put("state", "working").put("tier", 4),
            JSONObject().put("state", "working").put("tier", 1.5),
            JSONObject().put("state", "working").put("ttlSeconds", 0),
            JSONObject().put("state", "working").put("ttlSeconds", 86_401),
            JSONObject().put("state", "working").put("ttlSeconds", "5"),
        )
        for (args in invalid) {
            val bad = toolCall("pet_set_state", args)
            assertTrue("args=$args", bad.getBoolean("isError"))
            assertTrue(bad.getJSONObject("structuredContent").has("error"))
        }
        assertEquals(before, agent.setCalls.size)

        val unknown = toolCall("pet_fly", JSONObject())
        assertTrue(unknown.getBoolean("isError"))
        assertTrue(unknown.getJSONObject("structuredContent").getString("error").contains("Unknown tool"))

        val badArguments = JSONObject().put("name", "pet_get_state").put("arguments", JSONArray())
        val (badArgsReply, badArgsRoot) = call("tools/call", badArguments)
        assertEquals(400, badArgsReply.status)
        assertEquals(-32602, badArgsRoot.getJSONObject("error").getInt("code"))
        assertFalse(badArgsRoot.has("result"))

        agent.failSet = true
        val failed = toolCall("pet_set_state", JSONObject().put("state", "working"))
        assertTrue(failed.getBoolean("isError"))
        assertTrue(failed.getJSONObject("structuredContent").getString("error").contains("set failed"))
        agent.failSet = false
    }

    @Test fun sayTrimsValidatesAndReportsDisplayState() {
        agent.resetCalls()
        val result = toolCall(
            "pet_say",
            JSONObject().put("text", "  正在整理文件…  ").put("ttlSeconds", 7),
        )
        assertFalse(result.getBoolean("isError"))
        var say = result.getJSONObject("structuredContent")
        assertTrue(say.getBoolean("displayed"))
        assertEquals(5_000L, say.getLong("expiresInMs"))
        assertFalse(say.has("reason"))
        assertFalse(say.has("visibilityReason"))
        assertEquals("正在整理文件…" to 7, agent.sayCalls.last())

        val defaulted = toolCall("pet_say", JSONObject().put("text", "hello"))
        assertTrue(defaulted.getJSONObject("structuredContent").getBoolean("displayed"))
        assertEquals("hello" to 5, agent.sayCalls.last())

        val maxLength = toolCall("pet_say", JSONObject().put("text", "a".repeat(200)))
        assertFalse(maxLength.getBoolean("isError"))

        val invalid = listOf(
            JSONObject(),
            JSONObject().put("text", "   "),
            JSONObject().put("text", "a".repeat(201)),
            JSONObject().put("text", 5),
            JSONObject().put("text", "hi").put("ttlSeconds", 0),
            JSONObject().put("text", "hi").put("ttlSeconds", 31),
            JSONObject().put("text", "hi").put("ttlSeconds", 2.5),
        )
        for (args in invalid) {
            val bad = toolCall("pet_say", args)
            assertTrue("args=$args", bad.getBoolean("isError"))
            assertTrue(bad.getJSONObject("structuredContent").has("error"))
        }

        agent.sayResult = AgentSayResult(false, "quiet", null, null)
        val quiet = toolCall("pet_say", JSONObject().put("text", "hi"))
        assertFalse(quiet.getBoolean("isError"))
        say = quiet.getJSONObject("structuredContent")
        assertFalse(say.getBoolean("displayed"))
        assertEquals("quiet", say.getString("reason"))
        assertFalse(say.has("visibilityReason"))
        assertFalse(say.has("expiresInMs"))

        agent.sayResult = AgentSayResult(false, null, "app on screen", null)
        val hidden = toolCall("pet_say", JSONObject().put("text", "hi"))
        assertFalse(hidden.getBoolean("isError"))
        say = hidden.getJSONObject("structuredContent")
        assertFalse(say.getBoolean("displayed"))
        assertEquals("app on screen", say.getString("visibilityReason"))
        assertFalse(say.has("reason"))
        assertFalse(say.has("expiresInMs"))

        agent.failSay = true
        val failed = toolCall("pet_say", JSONObject().put("text", "hi"))
        assertTrue(failed.getBoolean("isError"))
        assertTrue(failed.getJSONObject("structuredContent").getString("error").contains("say failed"))
        agent.failSay = false
    }

    @Test fun showViewValidatesSourceCallsAgentAndReportsDisplayState() {
        agent.resetCalls()
        val card = """{"type":"stack","title":"进度","children":[{"type":"metric","label":"完成","value":"80%"}]}"""
        val result = toolCall("pet_show_view", JSONObject().put("source", "  $card  ").put("ttlSeconds", 45))
        assertFalse(result.getBoolean("isError"))
        var view = result.getJSONObject("structuredContent")
        assertTrue(view.getBoolean("displayed"))
        assertEquals("view-1", view.getString("cardId"))
        assertEquals(30_000L, view.getLong("expiresInMs"))
        assertEquals(card to 45, agent.showViewCalls.last())

        val defaulted = toolCall("pet_show_view", JSONObject().put("source", card))
        assertTrue(defaulted.getJSONObject("structuredContent").getBoolean("displayed"))
        assertEquals(card to 30, agent.showViewCalls.last())

        val invalid = listOf(
            JSONObject(),
            JSONObject().put("source", "   "),
            JSONObject().put("source", 5),
            JSONObject().put("source", "a".repeat(McpProtocol.MAX_VIEW_BYTES + 1)),
            JSONObject().put("source", "a").put("ttlSeconds", 0),
            JSONObject().put("source", "a").put("ttlSeconds", 301),
        )
        for (args in invalid) {
            val bad = toolCall("pet_show_view", args)
            assertTrue("args=$args", bad.getBoolean("isError"))
            assertTrue(bad.getJSONObject("structuredContent").has("error"))
        }

        agent.showViewResult = AgentSayResult(false, "quiet", null, null)
        val quiet = toolCall("pet_show_view", JSONObject().put("source", card)).getJSONObject("structuredContent")
        assertFalse(quiet.getBoolean("displayed"))
        assertEquals("quiet", quiet.getString("reason"))
        assertFalse(quiet.has("cardId"))

        val issue = "view.children[0].until：倒计时需要一个能识别的时间（如 2026-12-31T00:00:00+08:00）"
        agent.showViewResult = AgentSayResult(false, "invalid", null, null, detail = issue)
        val invalidView = toolCall("pet_show_view", JSONObject().put("source", card)).getJSONObject("structuredContent")
        assertFalse(invalidView.getBoolean("displayed"))
        assertEquals("invalid", invalidView.getString("reason"))
        assertEquals(issue, invalidView.getString("detail"))

        agent.failShowView = true
        val failed = toolCall("pet_show_view", JSONObject().put("source", card))
        assertTrue(failed.getBoolean("isError"))
        assertTrue(failed.getJSONObject("structuredContent").getString("error").contains("show view failed"))
        agent.failShowView = false
    }

    @Test fun waitReplyValidatesArgumentsAndReturnsAgentAnswer() {
        agent.resetCalls()
        agent.waitResult = com.deepy.pet_flutter.overlay.AgentWaitResult(
            replied = true,
            cardId = "view-1",
            text = "[dsh-ui reply]\n选择：A",
            reason = null,
        )
        val result = toolCall("pet_wait_reply", JSONObject().put("cardId", "view-1").put("timeoutSeconds", 15))
        assertFalse(result.getBoolean("isError"))
        val wait = result.getJSONObject("structuredContent")
        assertTrue(wait.getBoolean("replied"))
        assertEquals("view-1", wait.getString("cardId"))
        assertEquals("[dsh-ui reply]\n选择：A", wait.getString("text"))
        assertEquals("view-1" to 15, agent.waitCalls.last())

        val defaulted = toolCall("pet_wait_reply", JSONObject())
        assertTrue(defaulted.getJSONObject("structuredContent").getBoolean("replied"))
        assertEquals(null to 30, agent.waitCalls.last())

        agent.waitResult = com.deepy.pet_flutter.overlay.AgentWaitResult(
            replied = false,
            cardId = "view-1",
            text = null,
            reason = "timeout",
        )
        val timeout = toolCall("pet_wait_reply", JSONObject().put("cardId", "view-1")).getJSONObject("structuredContent")
        assertFalse(timeout.getBoolean("replied"))
        assertEquals("timeout", timeout.getString("reason"))
        assertFalse(timeout.has("text"))

        val invalid = listOf(
            JSONObject().put("cardId", 5),
            JSONObject().put("timeoutSeconds", -1),
            JSONObject().put("timeoutSeconds", 61),
            JSONObject().put("timeoutSeconds", 1.5),
        )
        for (args in invalid) {
            val bad = toolCall("pet_wait_reply", args)
            assertTrue("args=$args", bad.getBoolean("isError"))
        }
    }

    @Test fun jsonRpcRequestErrorsAndUnknownMethods() {
        val parse = protocol.handle("{")
        assertEquals(400, parse.status)
        val parseRoot = JSONObject(parse.body!!)
        assertEquals(-32700, parseRoot.getJSONObject("error").getInt("code"))
        assertTrue(parseRoot.isNull("id"))

        val array = protocol.handle("[]")
        assertEquals(400, array.status)
        assertEquals(-32600, JSONObject(array.body!!).getJSONObject("error").getInt("code"))

        val version = protocol.handle("""{"jsonrpc":"1.0","id":7,"method":"ping"}""")
        assertEquals(400, version.status)
        val versionRoot = JSONObject(version.body!!)
        assertEquals(-32600, versionRoot.getJSONObject("error").getInt("code"))
        assertEquals(7, versionRoot.getInt("id"))

        val noMethod = protocol.handle("""{"jsonrpc":"2.0","id":"x"}""")
        assertEquals(400, noMethod.status)
        val noMethodRoot = JSONObject(noMethod.body!!)
        assertEquals(-32600, noMethodRoot.getJSONObject("error").getInt("code"))
        assertEquals("x", noMethodRoot.getString("id"))

        val (unknownReply, unknownRoot) = call("pet/dance")
        assertEquals(200, unknownReply.status)
        assertEquals(-32601, unknownRoot.getJSONObject("error").getInt("code"))

        val badParams = protocol.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list","params":[]}""")
        assertEquals(200, badParams.status)
        assertEquals(-32602, JSONObject(badParams.body!!).getJSONObject("error").getInt("code"))

        val (noParamsReply, noParamsRoot) = call("tools/call", null)
        assertEquals(400, noParamsReply.status)
        assertEquals(-32602, noParamsRoot.getJSONObject("error").getInt("code"))

        val notification = protocol.handle(
            JSONObject().put("jsonrpc", "2.0").put("method", "notifications/progress").toString(),
        )
        assertEquals(202, notification.status)
        assertNull(notification.body)
    }
}
