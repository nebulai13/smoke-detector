import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The fixtures of the screen tests (the web tests' `web/src/test/app.tsx`): a phone with its network, Keychain,
// flags, the account it remembers, and the logbooks of its users, which outlive a start of the app.

let anna = "0193a000-0000-7000-8000-00000000000a"
let bob = "0193a000-0000-7000-8000-00000000b0b0"

/// `UserDefaults` of the tests for the account last signed in.
final class FakeLastAccount: LastAccountStore, @unchecked Sendable {
    private let kept = Locked<String?>(nil)

    init(_ initial: String? = nil) {
        kept.value = initial
    }

    var stored: String? { kept.value }

    func lastAccount() -> String? { kept.value }

    func remember(_ userId: String) { kept.value = userId }

    func forget() { kept.value = nil }
}

/// What the device keeps for an account besides its logbook: which accounts were forgotten.
final class FakeAccountData: AccountDeviceData, @unchecked Sendable {
    private let log = Locked<[String]>([])

    var forgotten: [String] { log.value }

    func forget(userId: String) async {
        log.withLock { $0.append(userId) }
    }
}

/// One phone. `app()` is a start of the app on it.
final class Phone: Sendable {
    let device: Device
    let lastAccount: FakeLastAccount
    let accountData = FakeAccountData()
    private let stores = Locked<[String: InMemoryLogbookStore]>([:])

    init(refreshToken: String? = nil, logoutOwed: Bool = false, lastAccount: String? = nil) {
        device = Device(refreshToken: refreshToken, logoutOwed: logoutOwed)
        self.lastAccount = FakeLastAccount(lastAccount)
    }

    var transport: FakeTransport { device.transport }

    /// The storage of a user's logbook on this phone (SwiftData in the app): the same across starts.
    func store(of userId: String) -> InMemoryLogbookStore {
        stores.withLock { stores in
            if let store = stores[userId] {
                return store
            }
            let store = InMemoryLogbookStore()
            stores[userId] = store
            return store
        }
    }

    func services() -> Services {
        Services(baseURL: baseURL, transport: device.transport, tokenStore: device.tokens, flags: device.flags) { [self] userId in
            store(of: userId)
        }
    }

    /// A start of the app (not started yet: call `start()`).
    @MainActor
    func app(language: Language = .en, timeZone: String = "Europe/Vienna") -> AppModel {
        AppModel(services: services(), lastAccount: lastAccount, accountData: accountData, language: language, timeZone: timeZone)
    }

    /// How many items wait in the user's logbook on this phone.
    func pending(of userId: String) async throws -> Int {
        try await store(of: userId).pendingCount()
    }

    /// Logs waiting from before this start (made by an earlier start of the app).
    func givenLogsWaiting(of userId: String, _ products: [ProductType]) async throws {
        let logbook = Logbook(api: device.newAPI(device.newSession(), asUser: userId), store: store(of: userId))
        for product in products {
            try await logbook.log(LogInput(productType: product))
        }
    }

    // MARK: - What the server answers

    /// Nothing is stored: the start answers "signed out" without a request (no refresh token on the phone).
    func givenNobodyIsSignedIn() {}

    /// `GET /me` answers this account.
    func givenAnAccount(_ me: JSONValue) {
        transport.on("GET", "/me") { _ in Reply.json(me) }
    }

    /// The phone has a refresh token, the renewal answers a session of this account, and `GET /me` the account.
    func givenSomebodyIsSignedIn(_ me: JSONValue = member()) {
        try? device.tokens.setRefreshToken("refresh-0")
        let id = string(me["id"]) ?? anna
        transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: tokenFor(id), refresh: "refresh-1")) }
        givenAnAccount(me)
    }

    /// The phone has a refresh token, and the renewal gets no answer.
    func givenNoConnection() {
        try? device.tokens.setRefreshToken("refresh-0")
        transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }
    }

    /// `POST /logs/sync` accepts everything; returns what was sent, and with whose token.
    func givenLogsAreAccepted() -> Locked<[(authorization: String?, ids: [String])]> {
        let sent = Locked<[(authorization: String?, ids: [String])]>([])
        transport.on("POST", "/logs/sync") { request in
            var ids: [String] = []
            if case let .array(items)? = body(of: request)?["items"] {
                for item in items {
                    if case let .string(id)? = item["id"] {
                        ids.append(id)
                    }
                }
            }
            sent.withLock { $0.append((header("Authorization", of: request), ids)) }
            let results = JSONValue.array(ids.map { ["id": .string($0), "status": "accepted"] })
            return Reply.json(["results": results, "days": []])
        }
        return sent
    }

    /// The JSON bodies of the requests sent to `method path`, in order.
    func bodies(_ method: String, _ path: String) -> [JSONValue?] {
        transport.sent.filter { $0.method == method && FakeTransport.path(of: $0.url) == path }.map { body(of: $0) }
    }

    /// How many requests went to `method path`.
    func count(_ method: String, _ path: String) -> Int {
        bodies(method, path).count
    }
}

// MARK: - Accounts

/// The text of a JSON value, `nil` when it is none.
func string(_ value: JSONValue?) -> String? {
    if case let .string(text)? = value {
        return text
    }
    return nil
}

/// An account that has not done the onboarding.
func newcomer(id: String = anna, displayName: String = "Kim", locale: String = "en") -> JSONValue {
    [
        "id": .string(id),
        "email": "kim@example.org",
        "displayName": .string(displayName),
        "avatar": "avatar-01",
        "locale": .string(locale),
        "timeZone": "Europe/Vienna",
        "onboardingComplete": false,
    ]
}

/// An account with a plan.
func member(id: String = anna, displayName: String = "Kim", locale: String = "en") -> JSONValue {
    withPlan(newcomer(id: id, displayName: displayName, locale: locale), target: 4, baseline: 7.4, dailyLimit: 5)
}

/// The account with a plan, as `PUT /me/plan` answers it.
func withPlan(_ me: JSONValue, target: Int = 6, baseline: Double = 12, dailyLimit: Int = 9) -> JSONValue {
    me.merging([
        "onboardingComplete": true,
        "plan": [
            "goalMode": "reduce", "target": .number(Double(target)), "taperSpeed": "normal", "defaultProduct": "cigarette",
            "startDate": "2026-12-02", "baseline": .number(baseline), "dailyLimit": .number(Double(dailyLimit)),
        ],
    ])
}

// MARK: - Answers

/// A 422 `validation_failed` with these field errors; the `message` of each is the server's developer text, which the
/// app must never show.
func invalid(_ errors: (field: String, code: String)...) -> HTTPResponse {
    let list = JSONValue.array(errors.map { ["field": .string($0.field), "code": .string($0.code), "message": .string("The server says: \($0.code)")] })
    return Reply.problem(422, "validation_failed", ["errors": list])
}

/// `202 {"status": "verification_sent"}`.
func verificationSent() -> HTTPResponse {
    Reply.json(["status": "verification_sent"], status: 202)
}

/// Waits until the model shows `route` (a change that follows the session arrives a moment later).
@MainActor
func waitForRoute(_ app: AppModel, _ route: Route, file: StaticString = #filePath, line: UInt = #line) async {
    let reached = await eventually { await app.route == route }
    XCTAssertTrue(reached, "the app shows \(app.route), not \(route)", file: file, line: line)
}

/// Runs `action` and returns once `condition` holds while it is still on its way (a request held behind a gate).
@MainActor
func whileOnItsWay(
    _ action: @escaping @MainActor @Sendable () async -> Void,
    until condition: @escaping @MainActor @Sendable () -> Bool
) async -> Task<Void, Never> {
    let task = Task { @MainActor in await action() }
    _ = await eventually { await MainActor.run { condition() } }
    return task
}
