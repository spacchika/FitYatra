package com.fityatra.app.ai

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration

/** Claude via the official Anthropic Java SDK. */
class AnthropicProvider : AiProvider {
    override val id = "anthropic"
    override val displayName = "Anthropic Claude"
    override val apiKeyHelp = "Create a key at console.anthropic.com → API keys. It is stored encrypted on this phone only."
    override val suggestedModels = listOf(
        AiModelOption("claude-opus-5-5", "Claude Opus 5.5 (best quality)"),
        AiModelOption("claude-sonnet-5-5", "Claude Sonnet 5.5 (faster, cheaper)"),
        AiModelOption("claude-haiku-5-5", "Claude Haiku 5.5 (fastest, cheapest)"),
        AiModelOption("claude-fable-5-2", "Claude Fable 5.2 (most capable)")
    )

    // Models that accept the effort setting and server-side refusal fallbacks.
    private val effortModels = setOf(
        "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5", "claude-fable-5-2", "claude-fable-5-1",
        "claude-fable-5", "claude-opus-5", "claude-sonnet-5", "claude-opus-4-8", "claude-opus-4-7"
    )
    private val fallbackModels = setOf("claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5")

    override suspend fun complete(request: AiRequest, connection: AiConnection): AiResponse = withContext(Dispatchers.IO) {
        val apiKey = connection.apiKey ?: throw AiException("Add an API key in Settings.")
        val client = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .timeout(Duration.ofMinutes(3))
            .build()
        try {
            val params = MessageCreateParams.builder()
                .model(request.model)
                .maxTokens(request.maxTokens)
                .system(request.system)
                .addUserMessage(request.prompt)
                .apply {
                    if (request.model in effortModels) {
                        outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
                    }
                    if (request.model in fallbackModels) {
                        // Let the API retry a declined request on a suitable model.
                        addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                        fallbacksDefault()
                    }
                }
                .build()
            val message = client.beta().messages().create(params)
            val stop = message.stopReason().orElse(null)
            val text = message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()
            if (stop == BetaStopReason.REFUSAL) {
                return@withContext AiResponse("The AI model declined this request. Try rephrasing or a different model.", request.model, refused = true)
            }
            AiResponse(text, message.model().asString(), truncated = stop == BetaStopReason.MAX_TOKENS)
        } catch (e: AnthropicServiceException) {
            val reason = when (e.statusCode()) {
                401 -> "The API key was rejected. Check it in Settings."
                404 -> "Model \"${request.model}\" was not found. Pick another model in Settings."
                429 -> "Rate limit reached. Try again in a minute."
                529, 503 -> "The AI service is busy. Try again shortly."
                else -> "AI request failed (${e.statusCode()}): ${e.message}"
            }
            throw AiException(reason, e)
        } catch (e: Exception) {
            throw AiException("Could not reach the AI service: ${e.message}", e)
        } finally {
            client.close()
        }
    }
}
