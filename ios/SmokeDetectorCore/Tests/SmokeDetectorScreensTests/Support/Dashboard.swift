import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The fixtures of the dashboard's tests (the web tests' `day()`, `progress()`, `givenSomebodyIsSignedIn({ dashboard,
// earlierDays })` of `web/src/test/app.tsx`, and the counting `givenLogsAreAccepted` of `dashboard.test.tsx`).

/// The local day the fake server calls today.
let TODAY = "2026-12-02"
let YESTERDAY = "2026-12-01"
let TWO_DAYS_AGO = "2026-11-30"

/// A `Day`: by default three of five today, open, not checked in.
func day(date: String = TODAY, count: Int = 3, limit: Int = 5, remaining: Int? = nil, checkedIn: Bool = false, status: String = "provisional") -> JSONValue {
    [
        "date": .string(date),
        "count": .number(Double(count)),
        "limit": .number(Double(limit)),
        "remaining": .number(Double(remaining ?? max(0, limit - count))),
        "checkedIn": .bool(checkedIn),
        "status": .string(status),
    ]
}

/// A `Progress`: streaks of 3 and 2 days, one freeze, 140 XP, level 2 with 40 of 150.
func progress(checkIn: Int = 3, checkInLongest: Int = 9, underLimit: Int = 2, xp: Int = 140, provisional: Bool = false) -> JSONValue {
    [
        "checkInStreak": ["current": .number(Double(checkIn)), "longest": .number(Double(checkInLongest))],
        "underLimitStreak": ["current": .number(Double(underLimit)), "longest": 4],
        "freezes": 1,
        "xp": .number(Double(xp)),
        "level": ["number": 2, "xpIntoLevel": 40, "xpForNextLevel": 150],
        "provisional": .bool(provisional),
    ]
}

/// A `PublicUser`.
func person(_ number: Int, _ displayName: String) -> JSONValue {
    let digits = String(number)
    return [
        "userId": .string("0193b000-0000-7000-8000-\(String(repeating: "0", count: 12 - digits.count))\(digits)"),
        "displayName": .string(displayName),
        "avatar": "avatar-02",
    ]
}

let BOB_FRIEND = person(2, "Bob")
let CAROL_FRIEND = person(3, "Carol")

/// A `DayEvent`.
func event(_ type: String, _ value: Int? = nil) -> JSONValue {
    var members: [String: JSONValue] = ["type": .string(type)]
    if let value {
        members["value"] = .number(Double(value))
    }
    return .object(members)
}

/// The product this account logged last, per account (`UserDefaults` in the app).
final class FakeLastProducts: LastProductStore, @unchecked Sendable {
    private let kept = Locked<[String: ProductType]>([:])
    private let forgotten = Locked<[String]>([])

    func lastProduct(of userId: String) -> ProductType? { kept.value[userId] }

    func remember(_ product: ProductType, of userId: String) { kept.withLock { $0[userId] = product } }

    func forget(userId: String) {
        kept.withLock { $0[userId] = nil }
        forgotten.withLock { $0.append(userId) }
    }

    /// The accounts forgotten, in order.
    var forgottenAccounts: [String] { forgotten.value }
}

/// What the fake server of one account holds: its dashboard (changed by the counting sync, or by a test), how often it
/// was asked, and every item of `POST /logs/sync` that arrived.
final class AccountServer: @unchecked Sendable {
    let me: JSONValue
    private let dashboard: Locked<JSONValue>
    private let asked = Locked(0)
    private let arrived = Locked<[JSONValue]>([])
    private let tokens = Locked<[String?]>([])

    init(me: JSONValue, today: JSONValue, progress: JSONValue) {
        self.me = me
        dashboard = Locked(["today": today, "progress": progress])
    }

    /// What `GET /me/dashboard` answers from now on.
    func setDashboard(today: JSONValue, progress: JSONValue = progress()) {
        dashboard.value = ["today": today, "progress": progress]
    }

    var today: JSONValue { dashboard.value["today"] ?? day() }

    /// How often the dashboard was asked for.
    var dashboardRequests: Int { asked.value }

    /// Every item of `POST /logs/sync` that arrived (when the sync counts), in order.
    var items: [JSONValue] { arrived.value }

    /// The `Authorization` of each item that arrived, in order.
    var authorizations: [String?] { tokens.value }

    fileprivate func answerDashboard() -> JSONValue {
        asked.withLock { $0 += 1 }
        return dashboard.value
    }

    fileprivate func note(_ item: JSONValue, authorization: String?) {
        arrived.withLock { $0.append(item) }
        tokens.withLock { $0.append(authorization) }
    }
}

extension Phone {
    /// Somebody is signed in (`givenSomebodyIsSignedIn`), and the account's dashboard, earlier days and nudges answer
    /// (the web's `givenSomebodyIsSignedIn({ me, dashboard, earlierDays })`). Default: an account with a plan, three of
    /// five today, no earlier day open, no nudge. Nothing else answers: a test that logs or checks in registers that
    /// itself.
    @discardableResult
    func givenADashboard(
        me: JSONValue = member(),
        today: JSONValue = day(),
        progress: JSONValue = progress(),
        earlierDays: [JSONValue] = [],
        nudges: [JSONValue] = []
    ) -> AccountServer {
        givenSomebodyIsSignedIn(me)
        let server = AccountServer(me: me, today: today, progress: progress)
        let onboarded = me["onboardingComplete"] == .bool(true)
        transport.on("GET", "/me/dashboard") { _ in
            onboarded ? Reply.json(server.answerDashboard()) : Reply.problem(409, "plan_required")
        }
        transport.on("GET", "/days") { _ in Reply.json(["days": .array(earlierDays)]) }
        givenNudges(nudges)
        return server
    }

    /// `GET /nudges` answers these users (`PublicUser`s), the first one first.
    func givenNudges(_ users: [JSONValue]) {
        transport.on("GET", "/nudges") { _ in Reply.json(["nudges": .array(users.map { ["user": $0] })]) }
    }

    /// `POST /logs/sync` accepts everything and keeps count like the server: a log adds its count to today, a deletion
    /// takes the log's count away again, and the dashboard answers with the same day from then on.
    func givenLogsAreCounted(by server: AccountServer) {
        let stored = Locked<[String: Int]>([:])
        transport.on("POST", "/logs/sync") { request in
            let authorization = header("Authorization", of: request)
            guard case let .array(items)? = body(of: request)?["items"] else {
                return Reply.problem(422, "validation_failed")
            }
            var results: [JSONValue] = []
            var today = server.today
            for item in items {
                server.note(item, authorization: authorization)
                let id = string(item["id"]) ?? ""
                let deleted = item["deleted"] == .bool(true)
                let newCount = deleted ? 0 : Int(number(item["count"]) ?? 0)
                let change = stored.withLock { known -> Int in
                    let before = known[id] ?? 0
                    known[id] = newCount
                    return newCount - before
                }
                let count = Int(number(today["count"]) ?? 0) + change
                let limit = Int(number(today["limit"]) ?? 0)
                today = today.merging(["count": .number(Double(count)), "remaining": .number(Double(max(0, limit - count)))])
                results.append(["id": .string(id), "status": "accepted"])
            }
            server.setDashboard(today: today)
            return Reply.json(["results": .array(results), "days": [today]])
        }
    }

    /// `POST /logs/sync` gets no answer.
    func givenNoConnectionForLogs() {
        transport.on("POST", "/logs/sync") { _ in throw ConnectionLost() }
    }

    /// `POST /logs/sync` refuses every item for `reason`, and says nothing about any day.
    func givenLogsAreRefused(_ reason: String) {
        transport.on("POST", "/logs/sync") { request in
            var results: [JSONValue] = []
            if case let .array(items)? = body(of: request)?["items"] {
                for item in items {
                    results.append(["id": .string(string(item["id"]) ?? ""), "status": "rejected", "reason": .string(reason)])
                }
            }
            return Reply.json(["results": .array(results), "days": []])
        }
    }

    /// `POST /days/{date}/check-in` answers with this day, these events and this progress; returns the dates asked for.
    @discardableResult
    func givenCheckInAnswers(day checked: JSONValue = day(checkedIn: true), events: [JSONValue] = [event("checked_in")], progress answered: JSONValue = progress()) -> Locked<[String]> {
        let asked = Locked<[String]>([])
        transport.on("POST", "/days/:date/check-in") { request in
            let date = FakeTransport.path(of: request.url).split(separator: "/").dropFirst().first.map(String.init) ?? ""
            asked.withLock { $0.append(date) }
            return Reply.json(["day": checked, "events": .array(events), "progress": answered])
        }
        return asked
    }

    /// The paths and queries of the requests to `GET /days`, in order (`?from=…&to=…`).
    var daysAsked: [String] {
        transport.calls.filter { $0.hasPrefix("GET /days?") || $0 == "GET /days" }.map { String($0.dropFirst("GET /days".count)) }
    }
}

/// The number of a JSON value, `nil` when it is none.
func number(_ value: JSONValue?) -> Double? {
    if case let .number(number)? = value {
        return number
    }
    return nil
}

/// The start of the app with somebody signed in, and the dashboard of the account opened (the web's `renderApp('/')`
/// and waiting for "Today's count"). Fails the test, and stops it, when the dashboard shows no count of today.
@MainActor
func openDashboard(
    _ phone: Phone,
    products: FakeLastProducts = FakeLastProducts(),
    language: Language = .en,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, DashboardModel) {
    let app = phone.app(language: language)
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    let model = try XCTUnwrap(DashboardModel(app: app, products: products), "no dashboard for the account", file: file, line: line)
    await model.open()
    _ = try XCTUnwrap(model.count, "the dashboard shows no count of today", file: file, line: line)
    return (app, model)
}

/// `dashboard.count`: `smoked of limit`.
func countOf(_ smoked: Int, _ limit: Int) -> Phrase {
    Phrase(.dashboardCount, .number(smoked), .number(limit))
}

/// Waits until the dashboard shows this count.
@MainActor
func waitForCount(_ model: DashboardModel, _ smoked: Int, _ limit: Int, file: StaticString = #filePath, line: UInt = #line) async {
    let reached = await eventually { await model.count == countOf(smoked, limit) }
    XCTAssertTrue(reached, "the dashboard shows \(model.count.map(\.description) ?? "no count"), not \(countOf(smoked, limit))", file: file, line: line)
}

/// A log item as the server reads it: a log with a UUID, an instant of whole seconds, the product and the count.
func isLog(_ item: JSONValue?, product: String, count: Int = 1) -> Bool {
    guard case let .object(members)? = item, Set(members.keys) == ["id", "smokedAt", "productType", "count"] else {
        return false
    }
    let id = string(members["id"]) ?? ""
    let smokedAt = string(members["smokedAt"]) ?? ""
    return id.range(of: #"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"#, options: .regularExpression) != nil
        && smokedAt.range(of: #"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$"#, options: .regularExpression) != nil
        && members["productType"] == .string(product)
        && members["count"] == .number(Double(count))
}
