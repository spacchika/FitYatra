package com.fityatra.app

import com.fityatra.app.ai.AiConnection
import com.fityatra.app.ai.AiException
import com.fityatra.app.ai.OpenAiCompatibleProvider
import com.fityatra.app.ai.OpenAiCompatibleProvider.Companion.normalizeBaseUrl
import com.fityatra.app.ai.OpenAiCompatibleProvider.Companion.parseChatResponse
import com.fityatra.app.ai.OpenAiCompatibleProvider.Companion.parseModelList
import com.fityatra.app.ai.OpenAiCompatibleProvider.Companion.stripThinking
import com.fityatra.app.ui.screens.isPrivateAddress
import org.junit.Assert.*
import org.junit.Test

class OpenAiCompatibleProviderTest {
    @Test fun normalizesServerAddresses() {
        assertEquals("http://192.168.1.50:8000/v1", normalizeBaseUrl("192.168.1.50:8000"))
        assertEquals("http://192.168.1.50:8000/v1", normalizeBaseUrl("http://192.168.1.50:8000/"))
        assertEquals("http://192.168.1.50:8000/v1", normalizeBaseUrl("http://192.168.1.50:8000/v1/"))
        assertEquals("http://gpu:11434/v1", normalizeBaseUrl("http://gpu:11434/v1/chat/completions"))
        assertEquals("https://ai.example.com/api/v1", normalizeBaseUrl(" https://ai.example.com/api/v1 "))
    }

    @Test fun parsesChatReply() {
        val r = parseChatResponse("""{"model":"qwen3-32b","choices":[{"message":{"role":"assistant","content":"<think>plan</think>\nDo 3x8."},"finish_reason":"stop"}]}""", "x")
        assertEquals("Do 3x8.", r.text)
        assertEquals("qwen3-32b", r.model)
        assertFalse(r.truncated)
        val cut = parseChatResponse("""{"choices":[{"message":{"content":"Partial"},"finish_reason":"length"}]}""", "my-model")
        assertTrue(cut.truncated)
        assertEquals("my-model", cut.model)
    }

    @Test fun stripsUnclosedLeadingThinking() {
        assertEquals("Answer", stripThinking("reasoning without open tag</think>Answer"))
        assertEquals("Plain", stripThinking("Plain"))
    }

    @Test(expected = AiException::class) fun rejectsNonJson() {
        parseChatResponse("<html>not found</html>", "m")
    }

    @Test fun parsesModelList() {
        assertEquals(listOf("llama-3.3-70b", "qwen3"), parseModelList("""{"object":"list","data":[{"id":"qwen3"},{"id":"llama-3.3-70b"}]}"""))
    }

    @Test fun keyIsOptional() {
        val p = OpenAiCompatibleProvider()
        assertTrue(p.isConfigured(AiConnection(null, "http://10.0.0.2:8000/v1")))
        assertFalse(p.isConfigured(AiConnection("k", null)))
    }

    @Test fun detectsPrivateAddresses() {
        assertTrue(isPrivateAddress("http://192.168.1.50:8000/v1"))
        assertTrue(isPrivateAddress("http://100.101.1.2:8000"))
        assertTrue(isPrivateAddress("http://gpu-box.local:11434"))
        assertFalse(isPrivateAddress("http://203.0.113.9:8000/v1"))
        assertFalse(isPrivateAddress("http://ai.example.com/v1"))
    }
}
