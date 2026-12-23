import XCTest
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
@testable import FitYatraCore

final class OpenAiCompatibleProviderTests: XCTestCase {
    typealias P = OpenAiCompatibleProvider

    func testNormalizesServerAddresses() {
        XCTAssertEqual(P.normalizeBaseUrl("192.168.1.50:8000"), "http://192.168.1.50:8000/v1")
        XCTAssertEqual(P.normalizeBaseUrl("http://192.168.1.50:8000/"), "http://192.168.1.50:8000/v1")
        XCTAssertEqual(P.normalizeBaseUrl("http://192.168.1.50:8000/v1/"), "http://192.168.1.50:8000/v1")
        XCTAssertEqual(P.normalizeBaseUrl("http://gpu:11434/v1/chat/completions"), "http://gpu:11434/v1")
        XCTAssertEqual(P.normalizeBaseUrl(" https://ai.example.com/api/v1 "), "https://ai.example.com/api/v1")
        XCTAssertEqual(P.normalizeBaseUrl(FitMonk.apiBase), "https://fitmonk.fityatra.net/api")
    }

    func testParsesChatReply() throws {
        let r = try P.parseChatResponse(Data(#"{"model":"qwen3-32b","choices":[{"message":{"role":"assistant","content":"<think>plan</think>\nDo 3x8."},"finish_reason":"stop"}]}"#.utf8), requestedModel: "x")
        XCTAssertEqual(r.text, "Do 3x8.")
        XCTAssertEqual(r.model, "qwen3-32b")
        XCTAssertFalse(r.truncated)
        let cut = try P.parseChatResponse(Data(#"{"choices":[{"message":{"content":"Partial"},"finish_reason":"length"}]}"#.utf8), requestedModel: "my-model")
        XCTAssertTrue(cut.truncated)
        XCTAssertEqual(cut.model, "my-model")
    }

    func testStripsUnclosedLeadingThinking() {
        XCTAssertEqual(P.stripThinking("reasoning without open tag</think>Answer"), "Answer")
        XCTAssertEqual(P.stripThinking("Plain"), "Plain")
    }

    func testRejectsNonJson() {
        XCTAssertThrowsError(try P.parseChatResponse(Data("<html>not found</html>".utf8), requestedModel: "m"))
    }

    func testParsesModelList() throws {
        XCTAssertEqual(try P.parseModelList(Data(#"{"object":"list","data":[{"id":"qwen3"},{"id":"llama-3.3-70b"}]}"#.utf8)), ["llama-3.3-70b", "qwen3"])
    }

    func testSendsFitMonkModelWithBearerToken() async throws {
        let seen = Recorder()
        let p = P(transport: { req in
            await seen.add(req)
            return (200, Data(#"{"model":"fit-monk","choices":[{"message":{"content":"Hello"},"finish_reason":"stop"}]}"#.utf8))
        })
        let r = try await p.complete(AiRequest(model: FitMonk.model, system: "s", prompt: "p"), apiKey: "sk-1")
        XCTAssertEqual(r.text, "Hello")
        let req = await seen.requests[0]
        XCTAssertEqual(req.url?.absoluteString, "https://fitmonk.fityatra.net/api/chat/completions")
        XCTAssertEqual(req.value(forHTTPHeaderField: "Authorization"), "Bearer sk-1")
        let body = try JSONSerialization.jsonObject(with: req.httpBody!) as! [String: Any]
        XCTAssertEqual(body["model"] as? String, "fit-monk")
        XCTAssertEqual((body["messages"] as? [[String: String]])?.map { $0["role"]! }, ["system", "user"])
    }
}

actor Recorder {
    var requests: [URLRequest] = []
    func add(_ r: URLRequest) { requests.append(r) }
}

final class MemoryStore: SecretStore, @unchecked Sendable {
    private var map: [String: String] = [:]
    private let lock = NSLock()
    func get(_ id: String) -> String? { lock.withLock { map["key_\(id)"] } }
    func set(_ id: String, _ value: String?) { lock.withLock { map["key_\(id)"] = value } }
    func extra(_ id: String, _ name: String) -> String? { lock.withLock { map["\(name)_\(id)"] } }
    func setExtra(_ id: String, _ name: String, _ value: String?) { lock.withLock { map["\(name)_\(id)"] = value } }
}

/** Sign-up and log-in against a fake server shaped like Open WebUI's auth API. */
final class FitMonkAccountTests: XCTestCase {
    actor FakeServer {
        var users = ["taken@example.com": "right-password"]
        var keyCount = 0
        var requests: [URLRequest] = []

        func handle(_ req: URLRequest) -> (Int, Data) {
            requests.append(req)
            let b = (req.httpBody.flatMap { try? JSONSerialization.jsonObject(with: $0) } as? [String: String]) ?? [:]
            func out(_ code: Int, _ s: String) -> (Int, Data) { (code, Data(s.utf8)) }
            switch req.url?.path {
            case "/api/v1/auths/signup":
                let email = b["email"] ?? ""
                if users[email] != nil { return out(400, #"{"detail":"Uh-oh! This email is already registered. Sign in with your existing account or choose another email to start anew."}"#) }
                users[email] = b["password"]
                return out(200, #"{"token":"eyJsignup","token_type":"Bearer","name":"\#(b["name"] ?? "")","email":"\#(email)","role":"user"}"#)
            case "/api/v1/auths/signin":
                if let e = b["email"], users[e] == b["password"] { return out(200, #"{"token":"eyJsignin","name":"Old User","email":"\#(e)"}"#) }
                return out(400, #"{"detail":"The email or password provided is incorrect. Please check for typos and try logging in again."}"#)
            case "/api/v1/auths/api_key":
                if req.value(forHTTPHeaderField: "Authorization")?.hasPrefix("Bearer eyJ") == true { keyCount += 1; return out(200, #"{"api_key":"sk-\#(keyCount)"}"#) }
                return out(401, #"{"detail":"Not authenticated"}"#)
            default: return out(404, "{}")
            }
        }
    }

    let server = FakeServer()
    let store = MemoryStore()
    lazy var account = FitMonkAccount(store: store, server: "https://fitmonk.test", transport: { [server] in await server.handle($0) })

    func testSignUpCreatesAndStoresApiToken() async throws {
        let user = try await account.signUp(name: "Jane", email: "jane@example.com", password: "a-strong-password")
        XCTAssertEqual(user.email, "jane@example.com")
        XCTAssertTrue(account.isSignedIn)
        XCTAssertEqual(account.token, "sk-1")
        let reqs = await server.requests
        XCTAssertEqual(reqs.last?.url?.path, "/api/v1/auths/api_key")
        XCTAssertEqual(reqs.last?.httpMethod, "POST")
        XCTAssertEqual(reqs.last?.value(forHTTPHeaderField: "Authorization"), "Bearer eyJsignup")
        let first = try JSONSerialization.jsonObject(with: reqs[0].httpBody!) as! [String: String]
        XCTAssertEqual(first["name"], "Jane")
    }

    func testExistingEmailAsksToLogIn() async throws {
        do {
            try await account.signUp(name: "Someone", email: "taken@example.com", password: "whatever-123")
            XCTFail("expected AccountExistsError")
        } catch let e as AccountExistsError {
            XCTAssertTrue(e.message.contains("Log in"))
        }
        XCTAssertFalse(account.isSignedIn)
        let user = try await account.signIn(email: "taken@example.com", password: "right-password")
        XCTAssertEqual(user.name, "Old User")
        XCTAssertEqual(store.get("fitmonk"), "sk-1")
        let last = await server.requests.last
        XCTAssertEqual(last?.value(forHTTPHeaderField: "Authorization"), "Bearer eyJsignin")
    }

    func testWrongPasswordIsExplained() async {
        do {
            try await account.signIn(email: "taken@example.com", password: "nope")
            XCTFail("expected error")
        } catch {
            XCTAssertEqual(error.localizedDescription, "Email or password is incorrect.")
        }
        XCTAssertFalse(account.isSignedIn)
    }

    func testSignOutForgetsToken() async throws {
        try await account.signUp(name: "Jane", email: "jane@example.com", password: "a-strong-password")
        account.signOut()
        XCTAssertFalse(account.isSignedIn)
        XCTAssertNil(account.user())
    }
}

final class AiPrivacyTests: XCTestCase {
    func testModelNamesAreNeverShown() {
        XCTAssertEqual(AiPrivacy.scrub("I am fit-monk, built on Qwen3-32B."), "I am FitYatra Coach, built on FitYatra Coach.")
        XCTAssertEqual(AiPrivacy.scrub("Do 3 sets of squats."), "Do 3 sets of squats.")
        XCTAssertEqual(AiSource.label("fit-monk"), "AI coach")
        XCTAssertEqual(AiSource.label("claude-opus-5-5"), "AI coach")
        XCTAssertEqual(AiSource.label("rules"), "offline coach")
        XCTAssertFalse(P.errorReason(404, Data(), model: "fit-monk").contains("fit-monk"))
        XCTAssertFalse(P.errorReason(500, Data(#"{"detail":"Model fit-monk crashed"}"#.utf8), model: "fit-monk").contains("fit-monk"))
    }
    typealias P = OpenAiCompatibleProvider

    func testCoachReplySourceIsGeneric() async {
        struct Fake: AiProvider {
            let id = "x", displayName = "x", apiKeyHelp = ""
            let suggestedModels: [AiModelOption] = []
            func complete(_ request: AiRequest, apiKey: String) async throws -> AiResponse {
                AiResponse(text: "Hi, I'm fit-monk. Rest today.", model: "fit-monk", refused: false, truncated: false)
            }
        }
        var d = AppData(); d.ensureSeedData()
        let i = await Coach.run(.recovery, data: d.coachData(), apiKey: "k", provider: Fake())
        XCTAssertEqual(i.source, "ai")
        XCTAssertFalse(i.content.contains("fit-monk"))
    }
}
