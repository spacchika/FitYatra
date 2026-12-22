package com.fityatra.app

import com.fityatra.app.ai.AiConnection
import com.fityatra.app.ai.AiException
import com.fityatra.app.ai.AiRequest
import com.fityatra.app.ai.OpenAiCompatibleProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Talks to a fake OpenAI-compatible server (shaped like Open WebUI's /api) to check the real HTTP path. */
class OpenAiCompatibleServerTest {
    private val server = FakeHttpServer { req ->
        when (req.path) {
            "/api/models" -> 200 to """{"data":[{"id":"fit-monk"}]}"""
            "/api/chat/completions" -> {
                val model = JSONObject(req.body).getString("model")
                if (model == "missing") 404 to """{"detail":"Model not found"}"""
                else 200 to """{"model":"$model","choices":[{"message":{"content":"Hello from the GPU"},"finish_reason":"stop"}]}"""
            }
            else -> 404 to "{}"
        }
    }
    private val base get() = "${server.url}/api"

    @After fun stop() = server.close()

    @Test fun completesAndListsModels() = runBlocking {
        val p = OpenAiCompatibleProvider()
        val r = p.complete(AiRequest("fit-monk", "sys", "hi", 50), AiConnection("sk-123", base))
        assertEquals("Hello from the GPU", r.text)
        val req = server.requests.last()
        assertEquals("Bearer sk-123", req.headers["authorization"])
        val sent = JSONObject(req.body)
        assertEquals("fit-monk", sent.getString("model"))
        assertEquals("system", sent.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals(50, sent.getInt("max_tokens"))
        assertEquals(listOf("fit-monk"), p.listModels(AiConnection("sk-123", base)))
    }

    @Test fun explainsMissingModel() = runBlocking {
        try {
            OpenAiCompatibleProvider().complete(AiRequest("missing", "s", "p"), AiConnection("k", base)); fail()
        } catch (e: AiException) { assertTrue(e.message!!, e.message!!.contains("could not find model \"missing\"")) }
    }

    @Test fun explainsUnreachableServer() = runBlocking {
        try { OpenAiCompatibleProvider().complete(AiRequest("m", "s", "p"), AiConnection("k", "http://127.0.0.1:1/api")); fail() }
        catch (e: AiException) { assertTrue(e.message!!, e.message!!.startsWith("Could not reach the AI server")) }
    }
}
