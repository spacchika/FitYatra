package com.fityatra.app

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** One received request, as the fake server saw it. */
data class FakeRequest(val method: String, val path: String, val headers: Map<String, String>, val body: String)

/** A minimal HTTP/1.1 server on localhost (one request per connection) so tests need no extra libraries. */
class FakeHttpServer(private val handler: (FakeRequest) -> Pair<Int, String>) : AutoCloseable {
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val url get() = "http://127.0.0.1:${socket.localPort}"
    val requests = java.util.concurrent.CopyOnWriteArrayList<FakeRequest>()

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s = try { socket.accept() } catch (_: Exception) { break }
                s.use {
                    val input = s.getInputStream().bufferedReader()
                    val (method, path) = input.readLine().split(' ').let { it[0] to it[1] }
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        val (k, v) = line.split(':', limit = 2).map { it.trim() }
                        headers[k.lowercase()] = v
                    }
                    val length = headers["content-length"]?.toInt() ?: 0
                    val body = CharArray(length).also { var n = 0; while (n < length) n += input.read(it, n, length - n) }.concatToString()
                    val req = FakeRequest(method, path, headers, body)
                    requests += req
                    val (code, out) = handler(req)
                    val bytes = out.toByteArray()
                    s.getOutputStream().apply {
                        write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes); flush()
                    }
                }
            }
        }
    }

    override fun close() = socket.close()
}
