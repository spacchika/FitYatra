import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

public struct AiModelOption: Hashable, Sendable, Identifiable {
    public var id: String
    public var label: String
}

public struct AiRequest: Sendable {
    public var model: String
    public var system: String
    public var prompt: String
    public var maxTokens: Int
    public init(model: String, system: String, prompt: String, maxTokens: Int = 16000) {
        self.model = model; self.system = system; self.prompt = prompt; self.maxTokens = maxTokens
    }
}

public struct AiResponse: Sendable {
    public var text: String
    public var model: String
    public var refused: Bool
    public var truncated: Bool
}

public struct AiError: Error, LocalizedError, Sendable {
    public var message: String
    public init(_ message: String) { self.message = message }
    public var errorDescription: String? { message }
}

/** A text-generation backend. Add another implementation to support a new AI vendor. */
public protocol AiProvider: Sendable {
    var id: String { get }
    var displayName: String { get }
    var suggestedModels: [AiModelOption] { get }
    var apiKeyHelp: String { get }
    func complete(_ request: AiRequest, apiKey: String) async throws -> AiResponse
}

public enum AiProviders {
    public static let all: [AiProvider] = [AnthropicProvider()]
    public static func byId(_ id: String?) -> AiProvider { all.first { $0.id == id } ?? all[0] }
}

/** Claude through the Anthropic Messages API (plain HTTPS; there is no official Swift SDK). */
public struct AnthropicProvider: AiProvider {
    public let id = "anthropic"
    public let displayName = "Anthropic Claude"
    public let apiKeyHelp = "Create a key at console.anthropic.com → API keys. It is stored in this iPhone's Keychain only."
    public let suggestedModels = [
        AiModelOption(id: "claude-opus-5-5", label: "Claude Opus 5.5 (best quality)"),
        AiModelOption(id: "claude-sonnet-5-5", label: "Claude Sonnet 5.5 (faster, cheaper)"),
        AiModelOption(id: "claude-haiku-5-5", label: "Claude Haiku 5.5 (fastest, cheapest)"),
        AiModelOption(id: "claude-fable-5-2", label: "Claude Fable 5.2 (most capable)")
    ]

    /** Models that accept the effort setting. */
    static let effortModels: Set<String> = [
        "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5", "claude-fable-5-2", "claude-fable-5-1",
        "claude-fable-5", "claude-opus-5", "claude-sonnet-5", "claude-opus-4-8", "claude-opus-4-7"
    ]
    /** Models that accept server-side refusal fallbacks. */
    static let fallbackModels: Set<String> = ["claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5"]

    let session: URLSession
    public init(session: URLSession = .shared) { self.session = session }

    /** Request body for a single-turn message. Exposed for tests. */
    public static func body(for r: AiRequest) -> [String: Any] {
        var body: [String: Any] = [
            "model": r.model,
            "max_tokens": r.maxTokens,
            "system": r.system,
            "messages": [["role": "user", "content": r.prompt]]
        ]
        if effortModels.contains(r.model) { body["output_config"] = ["effort": "medium"] }
        // Let the API retry a declined request on a suitable model.
        if fallbackModels.contains(r.model) { body["fallbacks"] = "default" }
        return body
    }

    public func complete(_ r: AiRequest, apiKey: String) async throws -> AiResponse {
        var req = URLRequest(url: URL(string: "https://api.anthropic.com/v1/messages")!)
        req.httpMethod = "POST"
        req.timeoutInterval = 180
        req.setValue("application/json", forHTTPHeaderField: "content-type")
        req.setValue(apiKey, forHTTPHeaderField: "x-api-key")
        req.setValue("2026-10-21", forHTTPHeaderField: "anthropic-version")
        if Self.fallbackModels.contains(r.model) { req.setValue("server-side-fallback-2026-07-01", forHTTPHeaderField: "anthropic-beta") }
        req.httpBody = try JSONSerialization.data(withJSONObject: Self.body(for: r))

        let data: Data
        let response: URLResponse
        do { (data, response) = try await session.data(for: req) }
        catch { throw AiError("Could not reach the AI service: \(error.localizedDescription)") }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard status == 200 else {
            let detail = ((try? JSONSerialization.jsonObject(with: data)) as? [String: Any])
                .flatMap { $0["error"] as? [String: Any] }?["message"] as? String ?? ""
            switch status {
            case 401: throw AiError("The API key was rejected. Check it in Settings.")
            case 404: throw AiError("Model \"\(r.model)\" was not found. Pick another model in Settings.")
            case 429: throw AiError("Rate limit reached. Try again in a minute.")
            case 503, 529: throw AiError("The AI service is busy. Try again shortly.")
            default: throw AiError("AI request failed (\(status)): \(detail)")
            }
        }
        return try Self.parse(data, requestedModel: r.model)
    }

    /** Reads a Messages API response. Exposed for tests. */
    public static func parse(_ data: Data, requestedModel: String) throws -> AiResponse {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw AiError("Unreadable AI response.") }
        let stop = obj["stop_reason"] as? String
        let model = obj["model"] as? String ?? requestedModel
        if stop == "refusal" {
            return AiResponse(text: "The AI model declined this request. Try rephrasing or a different model.", model: model, refused: true, truncated: false)
        }
        let blocks = obj["content"] as? [[String: Any]] ?? []
        let text = blocks.filter { $0["type"] as? String == "text" }.compactMap { $0["text"] as? String }
            .joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        return AiResponse(text: text, model: model, refused: false, truncated: stop == "max_tokens")
    }
}
