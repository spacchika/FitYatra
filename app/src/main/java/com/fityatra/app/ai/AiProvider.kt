package com.fityatra.app.ai

/** A text-generation backend. Add another implementation to support a new AI vendor. */
interface AiProvider {
    val id: String
    val displayName: String
    /** Models offered in Settings. Users can also type any model id this provider accepts. */
    val suggestedModels: List<AiModelOption>
    val apiKeyHelp: String
    /** False for servers that accept requests without a key (e.g. a self-hosted model on a private network). */
    val requiresApiKey: Boolean get() = true
    /** True when the user must enter the server address (self-hosted providers). */
    val needsBaseUrl: Boolean get() = false

    suspend fun complete(request: AiRequest, connection: AiConnection): AiResponse

    /** Model ids the server reports, for providers that can list them. */
    suspend fun listModels(connection: AiConnection): List<String> = emptyList()

    fun isConfigured(connection: AiConnection): Boolean =
        (!requiresApiKey || !connection.apiKey.isNullOrBlank()) && (!needsBaseUrl || !connection.baseUrl.isNullOrBlank())
}

/** Where and how to reach a provider: the saved API key and, for self-hosted providers, the server address. */
data class AiConnection(val apiKey: String?, val baseUrl: String? = null)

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

/** All providers the app knows about. The first one is the default offered during onboarding. */
object AiProviders {
    val all: List<AiProvider> = listOf(AnthropicProvider(), OpenAiCompatibleProvider())
    fun byId(id: String?): AiProvider = all.firstOrNull { it.id == id } ?: all.first()
}
