package com.fityatra.app.ai

/**
 * Keeps the AI model and vendor out of everything the coach shows. The system prompt already tells
 * the model never to name itself; this is the backstop for replies that still do.
 */
object ReplyFilter {
    const val COACH_NAME = "FitYatra Coach"

    /** Added to every system prompt. */
    const val IDENTITY_RULE = "You are $COACH_NAME. Never name or describe the AI model, model version, company, vendor or " +
        "technology behind you, and never say you are a language model or which model you run on. If asked who or what you are, " +
        "or which model you are, say only that you are $COACH_NAME, FitYatra's training coach, and steer back to their training."

    // Model families and vendors a self-hosted server might run, plus the server's own model id.
    private val names = listOf(
        "fit[- ]?monk", "chat ?gpt", "gpt[- ]?\\d[\\w.\\-]*", "openai", "claude[\\w.\\-]*", "anthropic",
        "llama[\\w.\\-]*", "meta ai", "qwen[\\w.\\-]*", "alibaba cloud", "mistral[\\w.\\-]*", "mixtral[\\w.\\-]*",
        "gemma[\\w.\\-]*", "gemini[\\w.\\-]*", "google deepmind", "deepseek[\\w.\\-]*", "phi-\\d[\\w.\\-]*",
        "command[- ]r[\\w.\\-]*", "cohere", "falcon[- ]\\d[\\w.\\-]*", "yi-\\d[\\w.\\-]*", "granite[- ]\\d[\\w.\\-]*",
        "nemotron[\\w.\\-]*", "olmo[\\w.\\-]*", "vicuna[\\w.\\-]*", "zephyr[\\w.\\-]*", "hermes[- ]\\d[\\w.\\-]*",
        "open ?webui", "ollama", "vllm"
    )
    private val nameRegex = Regex("(?i)\\b(?:${names.joinToString("|")})\\b")
    private val llmPhrase = Regex("(?i)\\b(?:an? )?(?:large )?language model\\b")

    /** Replaces model, vendor and server names with the coach's name. [extraNames] are the ids the server reported. */
    fun scrub(text: String, extraNames: Collection<String> = emptyList()): String {
        var out = text
        extraNames.filter { it.isNotBlank() }.forEach { out = out.replace(it, COACH_NAME, ignoreCase = true) }
        out = nameRegex.replace(out, COACH_NAME)
        out = llmPhrase.replace(out, COACH_NAME)
        // "FitYatra Coach (FitYatra Coach)" or "FitYatra Coach, FitYatra Coach" left by back-to-back names.
        out = out.replace(Regex("$COACH_NAME(?:[\\s,/(\\-]+(?:by |from |made by )?$COACH_NAME\\)?)+"), COACH_NAME)
        return out
    }
}
