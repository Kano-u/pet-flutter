package com.deepy.pet_flutter.mcp

import com.deepy.pet_flutter.overlay.AgentSnapshot
import com.deepy.pet_flutter.overlay.AgentSayResult
import com.deepy.pet_flutter.overlay.PetAgent
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** One HTTP response produced by the MCP JSON-RPC layer; [body] is null only for 202/204. */
data class McpReply(
    val status: Int,
    val body: String?,
)

/**
 * Dependency-free MCP JSON-RPC dispatch: legacy initialize handshake (2025-03-26 through
 * 2025-11-25) plus the stateless 2026-07-28 revision.
 */
class McpProtocol(
    private val agent: PetAgent,
    private val serverName: String = "deepy-pet",
    private val serverVersion: String = "1.0.0",
) {
    companion object {
        const val MODERN_VERSION = "2026-07-28"
        const val LEGACY_LATEST = "2025-11-25"
        val LEGACY_VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26")
        val SUPPORTED_VERSIONS = listOf(MODERN_VERSION) + LEGACY_VERSIONS
        const val MAX_BODY_BYTES = 64 * 1024
        const val MAX_TEXT_CHARS = 200
        const val MAX_STATE_TTL_SECONDS = 86_400
        const val MAX_BUBBLE_TTL_SECONDS = 30
        const val MAX_VIEW_BYTES = 16_384
        const val MAX_VIEW_TTL_SECONDS = 300
        const val DEFAULT_VIEW_TTL_SECONDS = 30
        const val MAX_WAIT_SECONDS = 60

        val STATES = listOf(
            "idle", "thinking", "working", "juggling", "error",
            "attention", "notification", "sweeping", "carrying", "sleeping",
        )

        private const val VIEW_GUIDE =
            "Render a dsh-ui visual reply card beside the desktop pet. `source` is the dsh-ui JSON object " +
                "or markdown containing a ```dsh-ui fenced block (up to 16 KiB UTF-8). Root is usually " +
                "{\"type\":\"stack\",\"title\":\"…\",\"children\":[…]} (or \"form\" for live v2 cards); " +
                "common children: text (Markdown), metric, compare, steps, callout, chart " +
                "(bar/hbar/line/area/donut/scatter/radar/gauge/heatmap/gantt/funnel/waterfall/boxplot/candlestick), " +
                "options, confirm, quiz, timer/countdown, checklist, plot, and v2 inputs/formulas. " +
                "Timer/countdown: {\"type\":\"timer\",\"label\":\"…\",\"seconds\":300} counts down and starts on tap; " +
                "{\"type\":\"countdown\",\"label\":\"…\",\"until\":\"2027-01-01T00:00:00+08:00\"} counts to a moment " +
                "(ISO 8601 with timezone desired) and {\"type\":\"countdown\",\"seconds\":300} is also accepted. " +
                "Put an options/confirm card last; the user's answer comes back as text starting with " +
                "\"[dsh-ui reply]\" and can be collected with pet_wait_reply. " +
                "If the view cannot be parsed the call returns displayed=false with reason \"invalid\" and detail " +
                "naming the bad field: fix it and call pet_show_view again. " +
                "Not supported: dsh-app HTML mini apps, fullscreen zoom, saving/sharing card images, plugin genui views."

        private const val INSTRUCTIONS =
            "Control Deepy, a desktop pet. Use pet_set_state to mirror your task phase " +
                "(working, thinking, error, ...), pet_say for short progress messages, " +
                "pet_show_view for dsh-ui visual reply cards (charts, comparisons, tap options, quizzes, timers), " +
                "pet_wait_reply to wait for the user's choice on a visual card, and " +
                "pet_get_state to check visibility, quiet mode, the current bubble, or the last reply."
    }

    private class ToolFailure(message: String) : Exception(message)

    fun handle(body: String): McpReply {
        val root = try {
            JSONTokener(body).nextValue()
        } catch (e: Exception) {
            return rpcError(400, null, -32700, "Parse error")
        }
        if (root !is JSONObject) {
            return rpcError(400, null, -32600, "Invalid Request")
        }
        val version = root.opt("jsonrpc")
        if (version != "2.0") {
            return rpcError(400, root.opt("id").takeIf { it != null && it != JSONObject.NULL }, -32600, "Invalid Request")
        }
        val methodValue = root.opt("method")
        if (methodValue !is String || methodValue.isBlank()) {
            return rpcError(400, root.opt("id").takeIf { it != null && it != JSONObject.NULL }, -32600, "Invalid Request")
        }
        val hasId = root.has("id") && !root.isNull("id")
        val id = if (hasId) root.opt("id") else null
        val paramsValue = root.opt("params")
        if (hasId && paramsValue != null && paramsValue != JSONObject.NULL && paramsValue !is JSONObject) {
            return rpcError(200, id, -32602, "Invalid params: params must be an object")
        }
        val params = paramsValue as? JSONObject
        // JSON-RPC notifications never execute; accepted notifications get 202 with no body.
        if (!hasId) return McpReply(202, null)

        val meta = params?.optJSONObject("_meta")
        val metaVersion = meta?.optString("io.modelcontextprotocol/protocolVersion")?.takeIf { it.isNotEmpty() }
        val modern = methodValue == "server/discover" || metaVersion != null
        if (modern) {
            if (metaVersion == null) {
                return rpcError(400, id, -32602, "Invalid params: missing protocol version metadata")
            }
            if (metaVersion != MODERN_VERSION) {
                val data = JSONObject()
                    .put("supported", JSONArray(SUPPORTED_VERSIONS))
                    .put("requested", metaVersion)
                return rpcError(400, id, -32022, "Unsupported protocol version", data)
            }
            val caps = meta.opt("io.modelcontextprotocol/clientCapabilities")
            if (caps !is JSONObject) {
                return rpcError(400, id, -32602, "Invalid params: missing client capabilities metadata")
            }
        }

        return try {
            when (methodValue) {
                "notifications/initialized" -> McpReply(202, null)
                "initialize" -> {
                    if (modern) return rpcError(404, id, -32601, "Method not found: $methodValue")
                    initialize(id, params)
                }
                "server/discover" -> discover(id)
                "ping" -> {
                    if (modern) return rpcError(404, id, -32601, "Method not found: $methodValue")
                    rpcResult(200, id, JSONObject())
                }
                "tools/list" -> toolsList(id, modern)
                "tools/call" -> toolsCall(id, params, modern)
                else -> {
                    val status = if (modern) 404 else 200
                    rpcError(status, id, -32601, "Method not found: $methodValue")
                }
            }
        } catch (t: Throwable) {
            rpcError(500, id, -32603, "Internal error: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun initialize(id: Any?, params: JSONObject?): McpReply {
        val requested = params?.optString("protocolVersion")?.takeIf { it.isNotEmpty() }
        val negotiated = if (requested in LEGACY_VERSIONS) requested else LEGACY_LATEST
        val result = JSONObject()
            .put("protocolVersion", negotiated)
            .put("capabilities", JSONObject().put("tools", JSONObject()))
            .put("serverInfo", JSONObject().put("name", serverName).put("version", serverVersion))
            .put("instructions", INSTRUCTIONS)
        return rpcResult(200, id, result)
    }

    private fun discover(id: Any?): McpReply {
        val meta = JSONObject().put(
            "io.modelcontextprotocol/serverInfo",
            JSONObject().put("name", serverName).put("version", serverVersion),
        )
        val result = JSONObject()
            .put("resultType", "complete")
            .put("supportedVersions", JSONArray(SUPPORTED_VERSIONS))
            .put("capabilities", JSONObject().put("tools", JSONObject()))
            .put("_meta", meta)
            .put("instructions", INSTRUCTIONS)
            .put("ttlMs", 3_600_000L)
            .put("cacheScope", "public")
        return rpcResult(200, id, result)
    }

    private fun toolsList(id: Any?, modern: Boolean): McpReply {
        val result = JSONObject().put(
            "tools",
            JSONArray()
                .put(getStateTool())
                .put(setStateTool())
                .put(sayTool())
                .put(showViewTool())
                .put(waitReplyTool()),
        )
        if (modern) {
            result.put("resultType", "complete")
            result.put("ttlMs", 0L)
            result.put("cacheScope", "public")
        }
        return rpcResult(200, id, result)
    }

    private fun getStateTool(): JSONObject = JSONObject()
        .put("name", "pet_get_state")
        .put("description", "Read the desktop pet's name, visibility, current agent state, quiet mode, and active speech bubble.")
        .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject()))

    private fun setStateTool(): JSONObject {
        val props = JSONObject()
            .put(
                "state",
                JSONObject()
                    .put("type", "string")
                    .put("enum", JSONArray(STATES))
                    .put("description", "Task phase to display; idle clears the agent state and timer."),
            )
            .put(
                "tier",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", 3)
                    .put("default", 1)
                    .put("description", "Animation variant tier (1-3)."),
            )
            .put(
                "ttlSeconds",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", MAX_STATE_TTL_SECONDS)
                    .put("description", "Optional time until the pet returns to idle; omit to keep the state."),
            )
        return JSONObject()
            .put("name", "pet_set_state")
            .put("description", "Set the desktop pet's animation state. idle clears it; non-idle states stay until changed or until the optional TTL expires. Local touch reactions briefly override and then return to this state.")
            .put(
                "inputSchema",
                JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                    .put("required", JSONArray().put("state")),
            )
    }

    private fun sayTool(): JSONObject {
        val props = JSONObject()
            .put(
                "text",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", MAX_TEXT_CHARS)
                    .put("description", "Bubble text, 1-200 characters after trimming surrounding whitespace."),
            )
            .put(
                "ttlSeconds",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", MAX_BUBBLE_TTL_SECONDS)
                    .put("default", 5)
                    .put("description", "How long the bubble stays visible (1-30 seconds)."),
            )
        return JSONObject()
            .put("name", "pet_say")
            .put("description", "Show a speech bubble on the desktop pet. The latest bubble replaces the old one; nothing is queued when quiet or while the pet is not shown.")
            .put(
                "inputSchema",
                JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                    .put("required", JSONArray().put("text")),
            )
    }

    private fun showViewTool(): JSONObject {
        val props = JSONObject()
            .put(
                "source",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", MAX_VIEW_BYTES)
                    .put("description", "dsh-ui JSON object or markdown with a ```dsh-ui fenced block."),
            )
            .put(
                "ttlSeconds",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", MAX_VIEW_TTL_SECONDS)
                    .put("default", DEFAULT_VIEW_TTL_SECONDS)
                    .put("description", "How long the card stays on screen (1-300 seconds)."),
            )
        return JSONObject()
            .put("name", "pet_show_view")
            .put("description", VIEW_GUIDE)
            .put(
                "inputSchema",
                JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                    .put("required", JSONArray().put("source")),
            )
    }

    private fun waitReplyTool(): JSONObject {
        val props = JSONObject()
            .put(
                "cardId",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 200)
                    .put("description", "cardId returned by pet_show_view; omit to wait for any new card reply."),
            )
            .put(
                "timeoutSeconds",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 0)
                    .put("maximum", MAX_WAIT_SECONDS)
                    .put("default", 30)
                    .put("description", "How long to wait for the user's answer (0-60 seconds)."),
            )
        return JSONObject()
            .put("name", "pet_wait_reply")
            .put(
                "description",
                "Wait for the user to answer a dsh-ui card shown by pet_show_view (options / confirm / form). " +
                    "Returns {replied:true, cardId, text} where text starts with \"[dsh-ui reply]\", " +
                    "or {replied:false, reason} with reason timeout, dismissed, replaced, or cancelled.",
            )
            .put("inputSchema", JSONObject().put("type", "object").put("properties", props))
    }

    private fun toolsCall(id: Any?, params: JSONObject?, modern: Boolean): McpReply {
        if (params == null) {
            return rpcError(400, id, -32602, "Invalid params: missing params")
        }
        val nameValue = params.opt("name")
        if (nameValue !is String || nameValue.isBlank()) {
            return rpcError(400, id, -32602, "Invalid params: missing tool name")
        }
        val argsValue = params.opt("arguments")
        if (argsValue != null && argsValue != JSONObject.NULL && argsValue !is JSONObject) {
            return rpcError(400, id, -32602, "Invalid params: arguments must be an object")
        }
        val args = argsValue as? JSONObject ?: JSONObject()
        val structured = try {
            when (nameValue) {
                "pet_get_state" -> snapshotJson(agent.snapshot())
                "pet_set_state" -> setState(args)
                "pet_say" -> say(args)
                "pet_show_view" -> showView(args)
                "pet_wait_reply" -> waitReply(args)
                else -> throw ToolFailure("Unknown tool: $nameValue")
            }
        } catch (e: ToolFailure) {
            return rpcResult(200, id, toolResult(errorJson(e.message ?: "Invalid arguments"), true, modern))
        } catch (e: Throwable) {
            val message = e.message ?: e.javaClass.simpleName
            return rpcResult(200, id, toolResult(errorJson("Tool failed: $message"), true, modern))
        }
        return rpcResult(200, id, toolResult(structured, false, modern))
    }

    private fun setState(args: JSONObject): JSONObject {
        val stateValue = args.opt("state")
        if (stateValue !is String) throw ToolFailure("state is required and must be a string")
        if (stateValue !in STATES) {
            throw ToolFailure("state must be one of: ${STATES.joinToString(", ")}")
        }
        val tier = optionalInt(args, "tier", 1, 3) ?: 1
        val ttl = optionalInt(args, "ttlSeconds", 1, MAX_STATE_TTL_SECONDS)
        return snapshotJson(agent.setState(stateValue, tier, ttl))
    }

    private fun say(args: JSONObject): JSONObject {
        val textValue = args.opt("text")
        if (textValue !is String) throw ToolFailure("text is required and must be a string")
        val text = textValue.trim()
        val chars = text.codePointCount(0, text.length)
        if (chars < 1 || chars > MAX_TEXT_CHARS) {
            throw ToolFailure("text must be 1-$MAX_TEXT_CHARS characters after trimming")
        }
        val ttl = optionalInt(args, "ttlSeconds", 1, MAX_BUBBLE_TTL_SECONDS) ?: 5
        val result: AgentSayResult = agent.say(text, ttl)
        val out = JSONObject().put("displayed", result.displayed)
        if (result.reason != null) out.put("reason", result.reason)
        if (result.visibilityReason != null) out.put("visibilityReason", result.visibilityReason)
        if (result.displayed) out.put("expiresInMs", result.expiresInMs ?: JSONObject.NULL)
        return out
    }

    private fun showView(args: JSONObject): JSONObject {
        val raw = args.opt("source")
        if (raw !is String) throw ToolFailure("source is required and must be a string")
        val source = raw.trim()
        if (source.isEmpty()) throw ToolFailure("source must not be empty")
        if (source.toByteArray(Charsets.UTF_8).size > MAX_VIEW_BYTES) {
            throw ToolFailure("source must be at most $MAX_VIEW_BYTES UTF-8 bytes")
        }
        val ttl = optionalInt(args, "ttlSeconds", 1, MAX_VIEW_TTL_SECONDS) ?: DEFAULT_VIEW_TTL_SECONDS
        val result = agent.showView(source, ttl)
        val out = JSONObject().put("displayed", result.displayed)
        if (result.reason != null) out.put("reason", result.reason)
        if (result.visibilityReason != null) out.put("visibilityReason", result.visibilityReason)
        if (result.detail != null) out.put("detail", result.detail)
        if (result.cardId != null) out.put("cardId", result.cardId)
        if (result.displayed) out.put("expiresInMs", result.expiresInMs ?: JSONObject.NULL)
        return out
    }

    private fun waitReply(args: JSONObject): JSONObject {
        val cardValue = args.opt("cardId")
        val cardId = when {
            cardValue == null || cardValue == JSONObject.NULL -> null
            cardValue is String && cardValue.length <= 200 -> cardValue.takeIf { it.isNotBlank() }
            else -> throw ToolFailure("cardId must be a string of at most 200 characters")
        }
        val timeout = optionalInt(args, "timeoutSeconds", 0, MAX_WAIT_SECONDS) ?: 30
        val result = agent.waitReply(cardId, timeout)
        val out = JSONObject().put("replied", result.replied)
        if (result.cardId != null) out.put("cardId", result.cardId)
        if (result.text != null) out.put("text", result.text)
        if (result.reason != null) out.put("reason", result.reason)
        return out
    }

    private fun optionalInt(args: JSONObject, key: String, min: Int, max: Int): Int? {
        if (!args.has(key) || args.isNull(key)) return null
        val value = args.get(key)
        if (value !is Number) throw ToolFailure("$key must be an integer")
        val number = value.toDouble()
        if (!number.isFinite() || number % 1.0 != 0.0) throw ToolFailure("$key must be an integer")
        val long = number.toLong()
        if (long < min || long > max) throw ToolFailure("$key must be between $min and $max")
        return long.toInt()
    }

    private fun snapshotJson(s: AgentSnapshot): JSONObject {
        val out = JSONObject()
            .put("petName", s.petName ?: JSONObject.NULL)
            .put("packId", s.packId ?: JSONObject.NULL)
            .put("visibility", s.visibility)
            .put("visibilityReason", s.visibilityReason)
            .put("state", s.state)
            .put("tier", s.tier)
            .put("stateExpiresInMs", s.stateExpiresInMs ?: JSONObject.NULL)
            .put("quiet", s.quiet)
        out.put(
            "bubble",
            s.bubble?.let {
                JSONObject()
                    .put("text", it.text)
                    .put("expiresInMs", it.expiresInMs)
                    .put("view", it.view)
            } ?: JSONObject.NULL,
        )
        out.put(
            "lastReply",
            s.lastReply?.let {
                JSONObject().put("cardId", it.cardId).put("text", it.text).put("atMs", it.atMs)
            } ?: JSONObject.NULL,
        )
        return out
    }

    private fun errorJson(message: String): JSONObject = JSONObject().put("error", message)

    private fun toolResult(structured: JSONObject, isError: Boolean, modern: Boolean): JSONObject {
        val result = JSONObject()
        if (modern) result.put("resultType", "complete")
        result.put(
            "content",
            JSONArray().put(JSONObject().put("type", "text").put("text", structured.toString())),
        )
        result.put("structuredContent", structured)
        result.put("isError", isError)
        return result
    }

    private fun rpcResult(status: Int, id: Any?, result: JSONObject): McpReply {
        val out = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("result", result)
        return McpReply(status, out.toString())
    }

    private fun rpcError(
        status: Int,
        id: Any?,
        code: Int,
        message: String,
        data: JSONObject? = null,
    ): McpReply {
        val error = JSONObject().put("code", code).put("message", message)
        if (data != null) error.put("data", data)
        val out = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("error", error)
        return McpReply(status, out.toString())
    }
}
