import Foundation

struct Skill: Decodable, Identifiable {
    let id: String
    let name: String
    let description: String
    let manaCost: Double
    let cooldownSeconds: Double
    var identity: String { id }
    enum CodingKeys: String, CodingKey { case id, name, description, manaCost, cooldownSeconds }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? id
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? "Class skill"
        manaCost = try c.decodeIfPresent(Double.self, forKey: .manaCost) ?? 0
        cooldownSeconds = try c.decodeIfPresent(Double.self, forKey: .cooldownSeconds) ?? 0
    }
}

struct PlayerSnapshot: Decodable {
    let playerId: String
    let health: Double
    let maxHealth: Double
    let mana: Double
    let maxMana: Double
    let thirst: Double
    let classId: String
    let rank: Int
    let upgradePoints: Int
    let connected: Bool
    let skills: [Skill]
}

struct ActionReply: Decodable { let accepted: Bool }
struct AuthReply: Decodable { let token: String; let expiresInSeconds: Int? }

enum CompanionError: LocalizedError {
    case invalidResponse
    case server(String)
    case missingToken
    var errorDescription: String? {
        switch self {
        case .invalidResponse: return "The server returned an invalid response."
        case .server(let message): return message.replacingOccurrences(of: "_", with: " ")
        case .missingToken: return "No session token was returned."
        }
    }
}

final class CompanionAPI {
    static let shared = CompanionAPI()
    private let base = URL(string: "https://hud.thronesauth.asia")!
    private let session: URLSession
    private init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 12
        config.timeoutIntervalForResource = 20
        config.httpCookieStorage = nil
        config.urlCache = nil
        session = URLSession(configuration: config)
    }

    func authenticate(register: Bool, email: String, password: String, code: String?) async throws -> String {
        var body: [String: String] = ["email": email, "password": password]
        if register { body["code"] = code }
        let result: AuthReply = try await request(register ? "/register" : "/login", method: "POST", token: nil, body: body)
        guard !result.token.isEmpty else { throw CompanionError.missingToken }
        return result.token
    }

    func snapshot(token: String) async throws -> PlayerSnapshot {
        try await request("/snapshot", method: "GET", token: token, body: Optional<[String: String]>.none)
    }

    func perform(token: String, action: String, target: String) async throws {
        let result: ActionReply = try await request("/action", method: "POST", token: token, body: ["action": action, "target": target])
        guard result.accepted else { throw CompanionError.server("action_rejected") }
    }

    func revoke(token: String) async throws {
        struct RevokeReply: Decodable { let revoked: Bool }
        let _: RevokeReply = try await request("/revoke", method: "POST", token: token, body: [String: String]())
    }

    private func request<T: Decodable, Body: Encodable>(_ path: String, method: String, token: String?, body: Body?) async throws -> T {
        var urlRequest = URLRequest(url: base.appendingPathComponent(path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))))
        urlRequest.httpMethod = method
        urlRequest.setValue("application/json", forHTTPHeaderField: "Content-Type")
        urlRequest.setValue("no-store", forHTTPHeaderField: "Cache-Control")
        if let token { urlRequest.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body { urlRequest.httpBody = try JSONEncoder().encode(body) }
        let (data, response) = try await session.data(for: urlRequest)
        guard let http = response as? HTTPURLResponse else { throw CompanionError.invalidResponse }
        let decoded = try? JSONDecoder().decode(T.self, from: data)
        guard (200..<300).contains(http.statusCode) else {
            let error = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
            throw CompanionError.server(error?["error"] as? String ?? "http_\(http.statusCode)")
        }
        guard let decoded else { throw CompanionError.invalidResponse }
        return decoded
    }
}
