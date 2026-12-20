package com.deepy.pet_flutter.mcp

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class McpHttpServerTest {
    private lateinit var server: McpHttpServer
    private val agent = FakePetAgent()

    @Before fun setUp() {
        server = McpHttpServer(
            protocol = McpProtocol(agent),
            host = "127.0.0.1",
            requestedPort = 0,
            readTimeoutMs = 1_000,
        )
        server.start()
    }

    @After fun tearDown() {
        if (::server.isInitialized) server.stop()
    }

    private data class Response(
        val status: Int,
        val body: String,
        val contentType: String?,
        val allow: String?,
    )

    private fun http(
        method: String,
        path: String = "/mcp",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val conn = URL("http://127.0.0.1:${server.boundPort}$path").openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 2_000
        conn.readTimeout = 3_000
        conn.instanceFollowRedirects = false
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val status = conn.responseCode
        val stream = if (status in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        val result = Response(status, text, conn.contentType, conn.getHeaderField("Allow"))
        conn.disconnect()
        return result
    }

    private fun rpc(method: String, params: JSONObject? = null, id: Any? = 1): Response {
        val out = JSONObject().put("jsonrpc", "2.0").put("method", method)
        if (params != null) out.put("params", params)
        if (id != null) out.put("id", id)
        return http("POST", body = out.toString())
    }

    private fun rawPost(head: String): String {
        Socket("127.0.0.1", server.boundPort).use { socket ->
            socket.soTimeout = 3_000
            socket.getOutputStream().write(head.toByteArray(Charsets.ISO_8859_1))
            socket.getOutputStream().flush()
            return socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
    }

    @Test fun postInitializeNotificationAndToolCallWork() {
        assertTrue(server.isRunning)
        assertTrue(server.boundPort > 0)

        val init = rpc(
            "initialize",
            JSONObject()
                .put("protocolVersion", "2025-06-18")
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "http-test").put("version", "1")),
        )
        assertEquals(200, init.status)
        assertTrue(init.contentType.orEmpty().startsWith("application/json"))
        val initRoot = JSONObject(init.body)
        assertEquals("2025-06-18", initRoot.getJSONObject("result").getString("protocolVersion"))

        val notification = http(
            "POST",
            body = """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
        )
        assertEquals(202, notification.status)
        assertEquals("", notification.body)

        val tools = rpc("tools/list")
        assertEquals(200, tools.status)
        assertEquals(5, JSONObject(tools.body).getJSONObject("result").getJSONArray("tools").length())

        val call = rpc(
            "tools/call",
            JSONObject()
                .put("name", "pet_say")
                .put("arguments", JSONObject().put("text", "hello").put("ttlSeconds", 5)),
        )
        assertEquals(200, call.status)
        val result = JSONObject(call.body).getJSONObject("result")
        assertFalse(result.getBoolean("isError"))
        assertTrue(result.getJSONObject("structuredContent").getBoolean("displayed"))
        assertEquals("hello" to 5, agent.sayCalls.last())

        val ping = rpc("ping")
        assertEquals(200, ping.status)
        assertEquals(0, JSONObject(ping.body).getJSONObject("result").length())
    }

    @Test fun httpErrorStatusesAreReportedCorrectly() {
        val get = http("GET")
        assertEquals(405, get.status)
        assertEquals("POST", get.allow)

        val wrongPath = http("POST", path = "/other", body = "{}")
        assertEquals(404, wrongPath.status)

        val badJson = http("POST", body = "{")
        assertEquals(400, badJson.status)
        val badJsonRoot = JSONObject(badJson.body)
        assertEquals(-32700, badJsonRoot.getJSONObject("error").getInt("code"))

        val oversized = rawPost(
            "POST /mcp HTTP/1.1\r\n" +
                "Host: 127.0.0.1:${server.boundPort}\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${McpHttpServer.MAX_BODY_BYTES + 1}\r\n" +
                "Connection: close\r\n\r\n",
        )
        assertTrue(oversized, oversized.startsWith("HTTP/1.1 413"))
    }

    @Test fun stopClosesListenerAndRefusesConnections() {
        val port = server.boundPort
        server.stop()
        assertFalse(server.isRunning)
        server.stop()

        var refused = false
        try {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 300) }
        } catch (e: IOException) {
            refused = true
        }
        assertTrue("Expected connection to closed port to be refused", refused)
    }

    @Test fun concurrentRequestsAllSucceed() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..8).map { Callable { rpc("ping", id = it).status } }
            val statuses = pool.invokeAll(tasks).map { it.get() }
            assertTrue(statuses.all { it == 200 })
        } finally {
            pool.shutdownNow()
        }
    }
}

