package com.deepy.pet_flutter.mcp

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Small dependency-free HTTP/1.1 transport for Streamable HTTP MCP: POST /mcp only,
 * JSON responses, no sessions, no SSE stream (GET returns 405), one request per connection.
 */
class McpHttpServer(
    private val protocol: McpProtocol,
    val host: String = "0.0.0.0",
    val requestedPort: Int = 8765,
    private val readTimeoutMs: Int = 5_000,
) {
    companion object {
        const val MAX_HEADER_BYTES = 16 * 1024
        const val MAX_BODY_BYTES = McpProtocol.MAX_BODY_BYTES
    }

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private var acceptThread: Thread? = null
    private var workers: ExecutorService? = null

    /** Actual bound port (useful when [requestedPort] is 0 in tests). */
    @Volatile
    var boundPort: Int = requestedPort
        private set

    val isRunning: Boolean
        get() = running && serverSocket != null

    /** Binds synchronously; bind failures propagate to the caller. */
    @Synchronized
    fun start() {
        if (running) return
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(host, requestedPort))
            serverSocket = socket
            boundPort = socket.localPort
            running = true
            workers = Executors.newCachedThreadPool { r ->
                Thread(r, "pet-mcp-worker").apply { isDaemon = true }
            }
            val thread = Thread({ acceptLoop(socket) }, "pet-mcp-$boundPort")
            thread.isDaemon = true
            acceptThread = thread
            thread.start()
        } catch (e: Exception) {
            runCatching { socket.close() }
            serverSocket = null
            running = false
            workers?.shutdownNow()
            workers = null
            throw e
        }
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        val sockets = activeSockets.toList()
        activeSockets.clear()
        sockets.forEach { runCatching { it.close() } }
        workers?.shutdownNow()
        workers = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                break
            }
            if (!running) {
                runCatching { client.close() }
                break
            }
            activeSockets.add(client)
            val pool = workers
            if (pool == null) {
                activeSockets.remove(client)
                runCatching { client.close() }
                continue
            }
            try {
                pool.execute { serve(client) }
            } catch (_: RejectedExecutionException) {
                activeSockets.remove(client)
                runCatching { client.close() }
            }
        }
    }

    /** One connection on a worker thread so a waiting tool never blocks other requests. */
    private fun serve(client: Socket) {
        try {
            handleClient(client)
        } catch (e: IOException) {
            // Client went away or the server was stopped; the connection is already done.
        } catch (t: Throwable) {
            runCatching { sendPlain(client, 500, "Internal Server Error", "Internal Server Error") }
        } finally {
            activeSockets.remove(client)
            runCatching { client.close() }
        }
    }

    private class BadRequest(message: String) : Exception(message)
    private class HeaderTooLarge : Exception()
    private class BodyTooLarge : Exception()
    private class LineTooLong : Exception()

    private fun handleClient(client: Socket) {
        client.soTimeout = readTimeoutMs
        val input = client.getInputStream()
        val head = try {
            readHead(input)
        } catch (e: HeaderTooLarge) {
            sendPlain(client, 431, "Request Header Fields Too Large", "Request headers too large")
            return
        } ?: run {
            sendPlain(client, 400, "Bad Request", "Incomplete request")
            return
        }

        val text = String(head, Charsets.ISO_8859_1)
        val lines = text.split("\r\n")
        val requestLine = lines.firstOrNull() ?: ""
        val parts = requestLine.split(" ", limit = 3)
        if (parts.size < 3) {
            sendPlain(client, 400, "Bad Request", "Malformed request line")
            return
        }
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore('?')
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val name = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            val old = headers[name]
            headers[name] = if (old == null) value else "$old, $value"
        }

        if (path != "/mcp") {
            sendPlain(client, 404, "Not Found", "Not Found")
            return
        }
        if (method != "POST") {
            sendPlain(client, 405, "Method Not Allowed", "Use POST /mcp", mapOf("Allow" to "POST"))
            return
        }

        val body = try {
            readBody(input, headers)
        } catch (e: BodyTooLarge) {
            sendPlain(client, 413, "Payload Too Large", "Request body exceeds 64 KiB")
            return
        } catch (e: BadRequest) {
            sendPlain(client, 400, "Bad Request", e.message ?: "Bad Request")
            return
        } catch (e: LineTooLong) {
            sendPlain(client, 400, "Bad Request", "Malformed chunked body")
            return
        } catch (e: SocketTimeoutException) {
            sendPlain(client, 408, "Request Timeout", "Timed out reading request body")
            return
        }

        val reply = protocol.handle(String(body, Charsets.UTF_8))
        writeReply(client, reply)
    }

    private fun readHead(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else null
            out.write(b)
            if (out.size() > MAX_HEADER_BYTES) throw HeaderTooLarge()
            matched = when {
                b == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                b == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) return out.toByteArray()
        }
    }

    private fun readBody(input: InputStream, headers: Map<String, String>): ByteArray {
        val transferEncoding = headers["transfer-encoding"]?.lowercase()
        val contentLength = headers["content-length"]
        if (transferEncoding != null && transferEncoding.contains("chunked")) {
            if (contentLength != null) throw BadRequest("Both Content-Length and Transfer-Encoding")
            return readChunked(input)
        }
        if (transferEncoding != null && transferEncoding.isNotEmpty() && transferEncoding != "identity") {
            throw BadRequest("Unsupported Transfer-Encoding")
        }
        val length = contentLength?.trim()?.toLongOrNull()
            ?: if (contentLength == null) 0L else throw BadRequest("Invalid Content-Length")
        if (length < 0) throw BadRequest("Invalid Content-Length")
        if (length > MAX_BODY_BYTES) throw BodyTooLarge()
        val body = ByteArray(length.toInt())
        var offset = 0
        while (offset < body.size) {
            val read = input.read(body, offset, body.size - offset)
            if (read < 0) throw BadRequest("Incomplete request body")
            offset += read
        }
        return body
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readCrlfLine(input) ?: throw BadRequest("Incomplete chunked body")
            val sizeText = line.substringBefore(';').trim()
            val size = sizeText.toLongOrNull(16) ?: throw BadRequest("Invalid chunk size")
            if (size < 0) throw BadRequest("Invalid chunk size")
            if (size == 0L) {
                while (true) {
                    val trailer = readCrlfLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                return out.toByteArray()
            }
            if (out.size() + size > MAX_BODY_BYTES) throw BodyTooLarge()
            val chunk = ByteArray(size.toInt())
            var offset = 0
            while (offset < chunk.size) {
                val read = input.read(chunk, offset, chunk.size - offset)
                if (read < 0) throw BadRequest("Incomplete chunked body")
                offset += read
            }
            out.write(chunk)
            val end = readCrlfLine(input) ?: throw BadRequest("Incomplete chunked body")
            if (end.isNotEmpty()) throw BadRequest("Malformed chunk ending")
        }
    }

    private fun readCrlfLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val length = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, length, Charsets.ISO_8859_1)
            }
            out.write(b)
            if (out.size() > 1024) throw LineTooLong()
        }
    }

    private fun writeReply(client: Socket, reply: McpReply) {
        val body = reply.body?.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ${reply.status} ${reason(reply.status)}\r\n")
            if (body != null) append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${body?.size ?: 0}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        val out = client.getOutputStream()
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (body != null) out.write(body)
        out.flush()
    }

    private fun sendPlain(
        client: Socket,
        status: Int,
        reason: String,
        message: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val body = message.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            for ((k, v) in extraHeaders) append("$k: $v\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        runCatching {
            val out = client.getOutputStream()
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()
        }
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        400 -> "Bad Request"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        408 -> "Request Timeout"
        413 -> "Payload Too Large"
        431 -> "Request Header Fields Too Large"
        500 -> "Internal Server Error"
        else -> "Response"
    }
}
