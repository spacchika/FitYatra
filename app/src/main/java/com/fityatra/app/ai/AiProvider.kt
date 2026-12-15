package com.fityatra.app.ai

/** A text-generation backend. Add another implementation to support a new AI vendor. */
interface AiProvider {
    val id: String
    val displayName: String
    /** Models offered in Settings. Users can also type any model id this provider accepts. */
    val suggestedModels: List<AiModelOption>
    val apiKeyHelp: String

    suspend fun complete(request: AiRequest, apiKey: String): AiResponse
}

data class AiModelOption(val id: String, val label: String)

data class AiRequest(
    val model: String,
    val system: String,
    val prompt: String,
    val maxTokens: Long = 4000
)

data class AiResponse(
    val text: String,
    val model: String,
    val refused: Boolean = false,
    val truncated: Boolean = false
)

class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** All providers the app knows about. */
object AiProviders {
    val all: List<AiProvider> = listOf(AnthropicProvider())
    fun byId(id: String?): AiProvider = all.firstOrNull { it.id == id } ?: all.first()
}
