package com.fityatra.app

import com.fityatra.app.ai.AiConnection
import com.fityatra.app.ai.AiException
import com.fityatra.app.ai.AiRequest
import com.fityatra.app.ai.OpenAiCompatibleProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Talks to a fake OpenAI-compatible server on localhost to check the real HTTP path. */
class OpenAiCompatibleServerTest {
    private lateinit var server: ServerSocket
    @Volatile private var lastBody = ""
    @Volatile private var lastAuth: String? = null
    private val base get() = "http://127.0.0.1:${server.localPort}"

    /** A minimal HTTP/1.1 server (one request per connection) so the test needs no extra libraries. */
    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                socket.use { s ->
                    val input = s.getInputStream().bufferedReader()
                    val path = input.readLine().split(' ')[1]
                    var length = 0; var auth: String? = null
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        val (k, v) = line.split(':', limit = 2).map { it.trim() }
                        if (k.equals("Content-Length", true)) length = v.toInt()
                        if (k.equals("Authorization", true)) auth = v
                    }
                    val body = CharArray(length).also { var n = 0; while (n < length) n += input.read(it, n, length - n) }.concatToString()
                    val (code, out) = when (path) {
                        "/v1/models" -> 200 to """{"data":[{"id":"my-llm"}]}"""
                        "/v1/chat/completions" -> {
                            lastBody = body; lastAuth = auth
                            val model = JSONObject(body).getString("model")
                            if (model == "missing") 404 to """{"error":{"message":"model not found"}}"""
                            else 200 to """{"model":"$model","choices":[{"message":{"content":"Hello from the GPU"},"finish_reason":"stop"}]}"""
                        }
                        else -> 404 to "{}"
                    }
                    val bytes = out.toByteArray()
                    s.getOutputStream().apply {
                        write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes); flush()
                    }
                }
            }
        }
    }

    @After fun stop() = server.close()

    @Test fun completesAndListsModels() = runBlocking {
        val p = OpenAiCompatibleProvider()
        val r = p.complete(AiRequest("my-llm", "sys", "hi", 50), AiConnection("secret", base))
        assertEquals("Hello from the GPU", r.text)
        assertEquals("Bearer secret", lastAuth)
        val sent = JSONObject(lastBody)
        assertEquals("system", sent.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals(50, sent.getInt("max_tokens"))
        assertEquals(listOf("my-llm"), p.listModels(AiConnection(null, "$base/v1")))
    }

    @Test fun noKeySendsNoAuthHeader() = runBlocking {
        OpenAiCompatibleProvider().complete(AiRequest("my-llm", "s", "p"), AiConnection(null, base))
        assertNull(lastAuth)
    }

    @Test fun explainsMissingModel() = runBlocking {
        try {
            OpenAiCompatibleProvider().complete(AiRequest("missing", "s", "p"), AiConnection(null, base)); fail()
        } catch (e: AiException) { assertTrue(e.message!!, e.message!!.contains("could not find model \"missing\"")) }
    }

    @Test fun explainsUnreachableServer() = runBlocking {
        val dead = "http://127.0.0.1:1/v1"
        try { OpenAiCompatibleProvider().complete(AiRequest("m", "s", "p"), AiConnection(null, dead)); fail() }
        catch (e: AiException) { assertTrue(e.message!!, e.message!!.startsWith("Could not reach your server")) }
    }
}
