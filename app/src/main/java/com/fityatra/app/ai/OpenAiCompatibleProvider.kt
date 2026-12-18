package com.fityatra.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * A self-hosted model behind the OpenAI-compatible Chat Completions API
 * (vLLM, Ollama, LM Studio, llama.cpp server, TGI, LocalAI, LiteLLM and similar).
 * The user enters the server address in Settings; the API key is optional.
 */
class OpenAiCompatibleProvider : AiProvider {
    override val id = "custom"
    override val displayName = "My server"
    override val apiKeyHelp = "Enter your server's address, for example http://192.168.1.50:8000/v1 (vLLM), " +
        "http://192.168.1.50:11434/v1 (Ollama) or https://ai.example.com/v1. The API key is optional; add one if your server checks it. " +
        "Both are stored encrypted on this phone only."
    override val suggestedModels: List<AiModelOption> = emptyList()
    override val requiresApiKey = false
    override val needsBaseUrl = true

    override suspend fun complete(request: AiRequest, connection: AiConnection): AiResponse = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("model", request.model)
            .put("max_tokens", request.maxTokens)
            .put("stream", false)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", request.system))
                .put(JSONObject().put("role", "user").put("content", request.prompt)))
        val (code, text) = http("POST", endpoint(connection, "chat/completions"), connection.apiKey, body.toString(), readTimeoutMs = 180_000)
        if (code !in 200..299) throw AiException(errorReason(code, text, request.model))
        parseChatResponse(text, request.model)
    }

    override suspend fun listModels(connection: AiConnection): List<String> = withContext(Dispatchers.IO) {
        val (code, text) = http("GET", endpoint(connection, "models"), connection.apiKey, null, readTimeoutMs = 20_000)
        if (code !in 200..299) throw AiException(errorReason(code, text, null))
        parseModelList(text)
    }

    private fun endpoint(connection: AiConnection, path: String): String {
        val base = connection.baseUrl?.takeIf { it.isNotBlank() } ?: throw AiException("Add your server address in Settings.")
        return normalizeBaseUrl(base) + "/" + path
    }

    private fun http(method: String, url: String, apiKey: String?, body: String?, readTimeoutMs: Int): Pair<Int, String> {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw AiException("The server address \"$url\" is not valid.", e)
        }
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("Accept", "application/json")
            if (!apiKey.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $apiKey")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: SocketTimeoutException) {
            throw AiException("Your server took too long to answer. Check it is running and not overloaded.", e)
        } catch (e: IOException) {
            throw AiException("Could not reach your server at ${hostOf(url)}: ${e.message}. Check the address, and that this phone can reach it (same Wi-Fi or VPN).", e)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /**
         * Accepts "host:port", "http://host:port", ".../v1", ".../v1/" or a full ".../v1/chat/completions"
         * and returns the API root without a trailing slash, adding /v1 when no path was given.
         */
        fun normalizeBaseUrl(raw: String): String {
            var url = raw.trim().trimEnd('/')
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) url = "http://$url"
            url = url.removeSuffix("/chat/completions").removeSuffix("/completions").removeSuffix("/models").trimEnd('/')
            val path = url.substringAfter("://").substringAfter('/', "")
            return if (path.isEmpty()) "$url/v1" else url
        }

        fun parseChatResponse(json: String, requestedModel: String): AiResponse {
            val root = try { JSONObject(json) } catch (e: Exception) {
                throw AiException("Your server sent a reply the app could not read. Is the address the OpenAI-compatible API root (usually ending in /v1)?", e)
            }
            val choice = root.optJSONArray("choices")?.optJSONObject(0)
                ?: throw AiException("Your server's reply had no answer in it.")
            val message = choice.optJSONObject("message")
            val raw = message?.optString("content").orEmpty().ifBlank { choice.optString("text") }
            val refusal = message?.optString("refusal").orEmpty()
            val finish = choice.optString("finish_reason")
            val model = root.optString("model").ifBlank { requestedModel }
            if (refusal.isNotBlank() && raw.isBlank()) return AiResponse(refusal, model, refused = true)
            return AiResponse(stripThinking(raw), model, truncated = finish == "length")
        }

        /** Reasoning models (Qwen, DeepSeek R1 and others) may put their thinking inline in <think> tags. */
        fun stripThinking(text: String): String =
            text.replace(Regex("(?s)<think>.*?</think>"), "")
                .let { if (it.contains("</think>")) it.substringAfterLast("</think>") else it }
                .trim()

        fun parseModelList(json: String): List<String> = try {
            val data = JSONObject(json).optJSONArray("data") ?: JSONArray()
            (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }.sorted()
        } catch (e: Exception) {
            throw AiException("Your server did not return a model list.", e)
        }

        fun errorReason(code: Int, body: String, model: String?): String {
            val detail = try {
                val root = JSONObject(body)
                root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: root.optString("error").takeIf { it.isNotBlank() }
                    ?: root.optString("detail").takeIf { it.isNotBlank() }
                    ?: root.optString("message").takeIf { it.isNotBlank() }
            } catch (_: Exception) { null } ?: body.take(200).trim()
            return when (code) {
                401, 403 -> "Your server rejected the API key. Check it in Settings."
                404 -> if (model != null) "Your server could not find model \"$model\" or the chat endpoint. Check the model name and that the address ends in /v1. ${detail.take(120)}".trim()
                       else "Your server has no model list at this address. Check that it ends in /v1."
                429 -> "Your server is busy (rate limited). Try again in a minute."
                in 500..599 -> "Your server had an error ($code): ${detail.take(160)}"
                else -> "Your server answered $code: ${detail.take(160)}"
            }
        }

        private fun hostOf(url: String) = url.substringAfter("://").substringBefore('/')
    }
}
