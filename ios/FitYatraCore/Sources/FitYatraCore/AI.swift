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
    public init(model: String, system: String, prompt: String, maxTokens: Int = 4000) {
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

/** Where an insight or suggestion came from. Stored values; never a model name. */
public enum AiSource {
    public static let ai = "ai"
    public static let rules = "rules"
    /** What the user sees: "AI coach" or "offline coach" (older rows may hold a model id; it is never shown). */
    public static func label(_ source: String) -> String { source == rules || source.isEmpty ? "offline coach" : "AI coach" }
}

/**
 * Keeps the AI model and vendor out of everything the coach shows. The system prompt already tells
 * the model never to name itself; this is the backstop for replies that still do. Same rules as Android's ReplyFilter.
 */
public enum ReplyFilter {
    public static let coachName = "FitYatra Coach"

    /** Added to every system prompt. */
    public static let identityRule = "You are \(coachName). Never name or describe the AI model, model version, company, vendor or " +
        "technology behind you, and never say you are a language model or which model you run on. If asked who or what you are, " +
        "or which model you are, say only that you are \(coachName), FitYatra's training coach, and steer back to their training."

    // Model families and vendors a self-hosted server might run, plus the server's own model id.
    static let names = [
        #"fit[- ]?monk"#, #"chat ?gpt"#, #"gpt[- ]?\d[\w.\-]*"#, "openai", #"claude[\w.\-]*"#, "anthropic",
        #"llama[\w.\-]*"#, "meta ai", #"qwen[\w.\-]*"#, "alibaba cloud", #"mistral[\w.\-]*"#, #"mixtral[\w.\-]*"#,
        #"gemma[\w.\-]*"#, #"gemini[\w.\-]*"#, "google deepmind", #"deepseek[\w.\-]*"#, #"phi-\d[\w.\-]*"#,
        #"command[- ]r[\w.\-]*"#, "cohere", #"falcon[- ]\d[\w.\-]*"#, #"yi-\d[\w.\-]*"#, #"granite[- ]\d[\w.\-]*"#,
        #"nemotron[\w.\-]*"#, #"olmo[\w.\-]*"#, #"vicuna[\w.\-]*"#, #"zephyr[\w.\-]*"#, #"hermes[- ]\d[\w.\-]*"#,
        #"open ?webui"#, "ollama", "vllm"
    ]
    static let nameRegex = try! NSRegularExpression(pattern: #"\b(?:"# + names.joined(separator: "|") + #")\b"#, options: [.caseInsensitive])
    static let llmPhrase = try! NSRegularExpression(pattern: #"\b(?:an? )?(?:large )?language model\b"#, options: [.caseInsensitive])
    static let repeats = try! NSRegularExpression(pattern: coachName + #"(?:[\s,/(\-]+(?:by |from |made by )?"# + coachName + #"\)?)+"#)

    /** Replaces model, vendor and server names with the coach's name. `extraNames` are the ids the server reported. */
    public static func scrub(_ text: String, extraNames: [String] = []) -> String {
        var out = text
        for n in extraNames where !n.trimmingCharacters(in: .whitespaces).isEmpty {
            out = out.replacingOccurrences(of: n, with: coachName, options: .caseInsensitive)
        }
        func replace(_ r: NSRegularExpression, _ s: String) -> String {
            r.stringByReplacingMatches(in: s, range: NSRange(s.startIndex..., in: s), withTemplate: coachName)
        }
        out = replace(nameRegex, out)
        out = replace(llmPhrase, out)
        // "FitYatra Coach (FitYatra Coach)" or "FitYatra Coach, FitYatra Coach" left by back-to-back names.
        out = replace(repeats, out)
        return out
    }
}

/** The AI backend the app uses: the FitMonk server, reached through its OpenAI-compatible API. Users can't change it. */
public enum AiProviders {
    public static let fitMonk: AiProvider = OpenAiCompatibleProvider()
}

/** The FitMonk AI server every FitYatra user talks to. Change the server or model here only. */
public enum FitMonk {
    public static let server = "https://fitmonk.fityatra.net"
    /** OpenAI-compatible chat API root (Open WebUI serves /api/chat/completions and /api/models). */
    public static let apiBase = "\(server)/api"
    public static let model = "fit-monk"
    /** What users see. The server and model names are never shown. */
    public static let displayName = "FitYatra"
    static let storeId = "fitmonk"
}

/** POSTs or GETs and returns status and body. Swappable in tests. */
public typealias HttpTransport = @Sendable (URLRequest) async throws -> (Int, Data)

public enum Http {
    public static let urlSession: HttpTransport = { req in
        let (data, response) = try await URLSession.shared.data(for: req)
        return ((response as? HTTPURLResponse)?.statusCode ?? 0, data)
    }
}

private func jsonObject(_ data: Data) -> [String: Any]? { (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] }
private func nonBlank(_ v: Any?) -> String? { (v as? String).flatMap { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0 } }

/**
 * A self-hosted model behind the OpenAI-compatible Chat Completions API
 * (vLLM, Ollama, LM Studio, llama.cpp server, Open WebUI and similar). FitYatra uses it for the FitMonk server.
 */
public struct OpenAiCompatibleProvider: AiProvider {
    public let id = "custom"
    public let displayName = "AI server"
    public let apiKeyHelp = "The API token is created when you sign up or log in, and is stored in this iPhone's Keychain only."
    public let suggestedModels: [AiModelOption] = []
    let baseUrl: String
    let transport: HttpTransport

    public init(baseUrl: String = FitMonk.apiBase, transport: @escaping HttpTransport = Http.urlSession) {
        self.baseUrl = baseUrl; self.transport = transport
    }

    public static func body(for r: AiRequest) -> [String: Any] {
        ["model": r.model, "max_tokens": r.maxTokens, "stream": false,
         "messages": [["role": "system", "content": r.system], ["role": "user", "content": r.prompt]]]
    }

    public func complete(_ r: AiRequest, apiKey: String) async throws -> AiResponse {
        let (code, data) = try await http("POST", "chat/completions", apiKey: apiKey, body: Self.body(for: r), timeout: 180)
        guard (200...299).contains(code) else { throw AiError(Self.errorReason(code, data, model: r.model)) }
        return try Self.parseChatResponse(data, requestedModel: r.model)
    }

    public func listModels(apiKey: String?) async throws -> [String] {
        let (code, data) = try await http("GET", "models", apiKey: apiKey, body: nil, timeout: 20)
        guard (200...299).contains(code) else { throw AiError(Self.errorReason(code, data, model: nil)) }
        return try Self.parseModelList(data)
    }

    private func http(_ method: String, _ path: String, apiKey: String?, body: [String: Any]?, timeout: TimeInterval) async throws -> (Int, Data) {
        let urlString = Self.normalizeBaseUrl(baseUrl) + "/" + path
        guard let url = URL(string: urlString) else { throw AiError("The server address \"\(urlString)\" is not valid.") }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.timeoutInterval = timeout
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let k = apiKey, !k.isEmpty { req.setValue("Bearer \(k)", forHTTPHeaderField: "Authorization") }
        if let body {
            req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        do { return try await transport(req) } catch let e as URLError where e.code == .timedOut {
            throw AiError("The AI coach took too long to answer. Try again in a moment.")
        } catch {
            throw AiError("Could not reach the AI coach. Check your internet connection.")
        }
    }

    /**
     * Accepts "host:port", "http://host:port", ".../v1", ".../v1/" or a full ".../v1/chat/completions"
     * and returns the API root without a trailing slash, adding /v1 when no path was given.
     */
    public static func normalizeBaseUrl(_ raw: String) -> String {
        var url = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while url.hasSuffix("/") { url.removeLast() }
        let lower = url.lowercased()
        if !lower.hasPrefix("http://") && !lower.hasPrefix("https://") { url = "http://" + url }
        for suffix in ["/chat/completions", "/completions", "/models"] where url.hasSuffix(suffix) { url.removeLast(suffix.count) }
        while url.hasSuffix("/") { url.removeLast() }
        let afterScheme = url.components(separatedBy: "://").dropFirst().joined(separator: "://")
        return afterScheme.contains("/") ? url : url + "/v1"
    }

    public static func parseChatResponse(_ data: Data, requestedModel: String) throws -> AiResponse {
        guard let root = jsonObject(data) else { throw AiError("The AI server sent a reply the app could not read.") }
        guard let choice = (root["choices"] as? [[String: Any]])?.first else { throw AiError("The AI server's reply had no answer in it.") }
        let message = choice["message"] as? [String: Any]
        let raw = nonBlank(message?["content"]) ?? (choice["text"] as? String ?? "")
        let refusal = nonBlank(message?["refusal"])
        let model = nonBlank(root["model"]) ?? requestedModel
        if let refusal, raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return AiResponse(text: "The AI coach declined this request. Try rephrasing it.", model: model, refused: true, truncated: false)
        }
        return AiResponse(text: stripThinking(raw), model: model, refused: false, truncated: choice["finish_reason"] as? String == "length")
    }

    /** Reasoning models may put their thinking inline in <think> tags. */
    public static func stripThinking(_ text: String) -> String {
        var t = text.replacingOccurrences(of: "(?s)<think>.*?</think>", with: "", options: .regularExpression)
        if let r = t.range(of: "</think>", options: .backwards) { t = String(t[r.upperBound...]) }
        return t.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func parseModelList(_ data: Data) throws -> [String] {
        guard let root = jsonObject(data) else { throw AiError("The AI server did not return a model list.") }
        return ((root["data"] as? [[String: Any]]) ?? []).compactMap { nonBlank($0["id"]) }.sorted()
    }

    public static func errorReason(_ code: Int, _ body: Data, model: String?) -> String {
        switch code {
        case 401, 403: return "The AI server did not accept your sign-in. Log in again in Settings."
        case 404: return "The AI coach is not available on the server right now."
        case 429: return "The AI server is busy. Try again in a minute."
        case 500...599: return "The AI server had an error (\(code)). Try again shortly."
        default: return "The AI server could not answer (\(code)). Try again shortly."
        }
    }
}

/** Small secrets kept per provider: the API token and values that go with it (Keychain on the phone). */
public protocol SecretStore: Sendable {
    func get(_ providerId: String) -> String?
    func set(_ providerId: String, _ value: String?)
    func extra(_ providerId: String, _ name: String) -> String?
    func setExtra(_ providerId: String, _ name: String, _ value: String?)
}

/** Sign-up failed because the email already has an account: the app should ask the user to log in. */
public struct AccountExistsError: Error, LocalizedError, Sendable {
    public var message: String
    public var errorDescription: String? { message }
}

/** Signed-in FitMonk user, as stored on this phone. */
public struct FitMonkUser: Hashable, Sendable {
    public var email: String
    public var name: String
}

/**
 * Creates or signs in the user's FitMonk account and keeps the resulting API token (Keychain, this phone only)
 * for every later AI request. Sign-up and sign-in each return a session token; the app then uses it once to
 * create an API token (POST /api/v1/auths/api_key). Creating a token replaces the account's previous one.
 */
public struct FitMonkAccount: Sendable {
    let store: SecretStore
    let server: String
    let transport: HttpTransport

    public init(store: SecretStore, server: String = FitMonk.server, transport: @escaping HttpTransport = Http.urlSession) {
        self.store = store; self.server = server; self.transport = transport
    }

    public var isSignedIn: Bool { store.get(FitMonk.storeId) != nil }
    /** The API token AI requests carry. */
    public var token: String? { store.get(FitMonk.storeId) }

    public func user() -> FitMonkUser? {
        guard store.get(FitMonk.storeId) != nil else { return nil }
        return FitMonkUser(email: store.extra(FitMonk.storeId, "email") ?? "", name: store.extra(FitMonk.storeId, "name") ?? "")
    }

    /** Creates the account. Throws AccountExistsError when the email is already registered. */
    @discardableResult
    public func signUp(name: String, email: String, password: String) async throws -> FitMonkUser {
        let n = name.trimmingCharacters(in: .whitespaces), e = email.trimmingCharacters(in: .whitespaces)
        let (code, data) = try await post("/api/v1/auths/signup", ["name": n, "email": e, "password": password], bearer: nil)
        guard (200...299).contains(code) else {
            let detail = Self.detailOf(data)
            if code == 400 && detail.range(of: "already registered", options: .caseInsensitive) != nil {
                throw AccountExistsError(message: "An account with this email already exists. Log in with your password.")
            }
            throw AiError(Self.authError(code, detail, signingUp: true))
        }
        return try await finish(Self.sessionToken(data), email: e, name: nonBlank(jsonObject(data)?["name"]) ?? n)
    }

    /** Logs in to an existing account and creates a new API token for this phone. */
    @discardableResult
    public func signIn(email: String, password: String) async throws -> FitMonkUser {
        let e = email.trimmingCharacters(in: .whitespaces)
        let (code, data) = try await post("/api/v1/auths/signin", ["email": e, "password": password], bearer: nil)
        guard (200...299).contains(code) else { throw AiError(Self.authError(code, Self.detailOf(data), signingUp: false)) }
        return try await finish(Self.sessionToken(data), email: e, name: nonBlank(jsonObject(data)?["name"]) ?? "")
    }

    public func signOut() {
        store.set(FitMonk.storeId, nil)
        store.setExtra(FitMonk.storeId, "email", nil)
        store.setExtra(FitMonk.storeId, "name", nil)
    }

    private func finish(_ sessionToken: String, email: String, name: String) async throws -> FitMonkUser {
        let (code, data) = try await post("/api/v1/auths/api_key", nil, bearer: sessionToken)
        guard (200...299).contains(code) else {
            throw AiError(code == 401 || code == 403
                ? "Your account is ready, but the AI coach could not be turned on for it. Try logging in again later."
                : "The AI coach could not be turned on for your account (\(code)). Try logging in again later.")
        }
        guard let apiKey = Self.parseApiKey(data) else { throw AiError("The FitYatra server did not finish signing you in. Try again.") }
        store.set(FitMonk.storeId, apiKey)
        store.setExtra(FitMonk.storeId, "email", email)
        store.setExtra(FitMonk.storeId, "name", name)
        return FitMonkUser(email: email, name: name)
    }

    private func post(_ path: String, _ body: [String: String]?, bearer: String?) async throws -> (Int, Data) {
        var trimmed = server
        while trimmed.hasSuffix("/") { trimmed.removeLast() }
        guard let url = URL(string: trimmed + path) else { throw AiError("The server address is not valid.") }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 30
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        if let bearer { req.setValue("Bearer \(bearer)", forHTTPHeaderField: "Authorization") }
        req.httpBody = try JSONSerialization.data(withJSONObject: body ?? [String: String]())
        do { return try await transport(req) } catch let e as URLError where e.code == .timedOut {
            throw AiError("The FitYatra server took too long to answer. Try again.")
        } catch {
            throw AiError("Could not reach the FitYatra server. Check your internet connection.")
        }
    }

    static func sessionToken(_ data: Data) throws -> String {
        guard let t = nonBlank(jsonObject(data)?["token"]) else { throw AiError("The FitYatra server did not finish signing you in. Try again.") }
        return t
    }

    static func parseApiKey(_ data: Data) -> String? { nonBlank(jsonObject(data)?["api_key"]) }

    static func detailOf(_ data: Data) -> String {
        let root = jsonObject(data)
        if let d = nonBlank(root?["detail"]) ?? nonBlank((root?["error"] as? [String: Any])?["message"]) { return d }
        return String((String(data: data, encoding: .utf8) ?? "").prefix(200)).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func authError(_ code: Int, _ detail: String, signingUp: Bool) -> String {
        if !signingUp && (code == 400 || code == 401) { return "Email or password is incorrect." }
        if code == 403 { return signingUp ? "New sign-ups are closed right now." : "This account is not allowed to sign in." }
        if code == 400 && !detail.isEmpty { return detail }
        if code == 429 { return "Too many attempts. Wait a minute and try again." }
        return "Could not \(signingUp ? "create your account" : "sign you in") (\(code)). Try again shortly."
    }
}
