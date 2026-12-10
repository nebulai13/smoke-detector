import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The fixtures of the tests of slice 3 (friends, duels, leagues), as in the web tests: `person()` (in
// `Dashboard.swift`), `friend()`, `duel()`, `running()`, `entry()`, `RUNNING`, `FINAL`, `givenFriends()`,
// `givenDuels()`, `givenLeagues()`, and `held(by:)`, which lists every number and text a screen model holds (to show
// that it keeps nothing of another user that its screen must not show).

let KIM_IN_LEAGUE = person(1, "Kim")
let DAVE_FRIEND = person(4, "Dave")
let ERIN_FRIEND = person(5, "Erin")

/// The `userId` of a `PublicUser`.
func idOf(_ user: JSONValue) -> String {
    string(user["userId"]) ?? ""
}

/// A number or `null`.
func json(_ value: Int?) -> JSONValue {
    value.map { .number(Double($0)) } ?? .null
}

/// What a screen does not show, as the screen model reports it: it was asked for and is not there.
struct ScreenNotShown: Error {}

// MARK: - Friends

let INVITE_CODE = "K7M2QX9RTB"
let INVITE_URL = "https://app.example.org/invite#K7M2QX9RTB"

/// A `Friend` of the contract (the web's `friend()`): level 4, 1,250 XP, streaks of 6 and 1, two badges.
func friend(
    _ user: JSONValue,
    level: Int = 4,
    xp: Int = 1250,
    checkIn: Int = 6,
    checkInLongest: Int = 12,
    underLimit: Int = 1,
    underLimitLongest: Int = 5,
    badges: [String] = ["first_check_in", "check_in_streak_7"],
    milestones: [String] = [],
    since: String = "2026-11-20T10:00:00Z"
) -> JSONValue {
    [
        "user": user,
        "since": .string(since),
        "level": .number(Double(level)),
        "xp": .number(Double(xp)),
        "checkInStreak": ["current": .number(Double(checkIn)), "longest": .number(Double(checkInLongest))],
        "underLimitStreak": ["current": .number(Double(underLimit)), "longest": .number(Double(underLimitLongest))],
        "badges": .array(badges.map { .string($0) }),
        "healthMilestones": .array(milestones.map { .string($0) }),
    ]
}

/// A `FriendRequest`.
func friendRequest(_ user: JSONValue, at time: String = "2026-12-01T09:00:00Z") -> JSONValue {
    ["user": user, "requestedAt": .string(time)]
}

/// A `FriendOverview`.
func overview(friends: [JSONValue] = [], incoming: [JSONValue] = [], outgoing: [JSONValue] = []) -> JSONValue {
    ["friends": .array(friends), "incoming": .array(incoming), "outgoing": .array(outgoing)]
}

/// A block of the list `GET /friends/blocked`.
func block(_ user: JSONValue, at time: String = "2026-12-01T12:00:00Z") -> JSONValue {
    ["user": user, "blockedAt": .string(time)]
}

/// What `GET /friends` and `GET /friends/blocked` answer until a test changes it.
final class FriendsServer: @unchecked Sendable {
    private let lists: Locked<JSONValue>
    private let blocks: Locked<[JSONValue]>

    init(overview: JSONValue, blocked: [JSONValue]) {
        lists = Locked(overview)
        blocks = Locked(blocked)
    }

    var overview: JSONValue { lists.value }
    var blocked: [JSONValue] { blocks.value }

    func set(_ next: JSONValue) { lists.value = next }
    func setBlocked(_ next: [JSONValue]) { blocks.value = next }
}

extension Phone {
    /// The friends screen's three reads answer (the web's `givenFriends`).
    @discardableResult
    func givenFriends(_ lists: JSONValue = overview(), blocked: [JSONValue] = []) -> FriendsServer {
        let server = FriendsServer(overview: lists, blocked: blocked)
        transport.on("GET", "/friends") { _ in Reply.json(server.overview) }
        transport.on("GET", "/me/invite") { _ in Reply.json(["code": .string(INVITE_CODE), "url": .string(INVITE_URL)]) }
        transport.on("GET", "/friends/blocked") { _ in Reply.json(["blocked": .array(server.blocked)]) }
        return server
    }

    /// `POST <path>` answers 204 (the bodies: `bodies("POST", path)`).
    func givenDone(_ path: String) {
        transport.on("POST", path) { _ in Reply.noContent() }
    }

    /// `POST /friends/requests` answers `status` with this user.
    func givenRequestAnswers(_ status: String, _ user: JSONValue) {
        transport.on("POST", "/friends/requests") { _ in Reply.json(["status": .string(status), "user": user]) }
    }
}

/// The start of the app with somebody signed in (an account with a plan in `language`), and the friends screen opened
/// (the web's `open()`: `renderApp('/friends')` and the heading). Fails the test, and stops it, when the screen shows no
/// lists.
@MainActor
func openFriends(
    _ phone: Phone,
    _ lists: JSONValue = overview(),
    blocked: [JSONValue] = [],
    language: Language = .en,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, FriendsModel, FriendsServer) {
    phone.givenSomebodyIsSignedIn(member(locale: language.rawValue))
    let server = phone.givenFriends(lists, blocked: blocked)
    let app = phone.app(language: language)
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    let model = try XCTUnwrap(FriendsModel(app: app), "no friends screen for the account", file: file, line: line)
    await model.open()
    guard model.isLoaded else {
        XCTFail("the friends screen shows no lists", file: file, line: line)
        throw ScreenNotShown()
    }
    return (app, model, server)
}

/// The card of the friend with this name.
@MainActor
func card(_ model: FriendsModel, _ name: String, file: StaticString = #filePath, line: UInt = #line) throws -> FriendCard {
    try XCTUnwrap(model.friends.first { $0.name == name }, "no card for \(name)", file: file, line: line)
}

// MARK: - Duels

/// The id of duel `number`.
func duelId(_ number: Int) -> String {
    let digits = String(number)
    return "0193c000-0000-7000-8000-\(String(repeating: "0", count: 12 - digits.count))\(digits)"
}

/// A `DuelSide`.
func side(_ reductionPercent: Int?, smokeFreeDays: Int = 1, checkIns: Int = 2, countedDays: Int = 2) -> JSONValue {
    [
        "reductionPercent": json(reductionPercent),
        "smokeFreeDays": .number(Double(smokeFreeDays)),
        "checkIns": .number(Double(checkIns)),
        "countedDays": .number(Double(countedDays)),
    ]
}

/// A `Duel` (the web's `duel()`): by default a challenge of Bob to the user over a week, proposed.
func duel(_ number: Int, _ over: [String: JSONValue] = [:]) -> JSONValue {
    let base: JSONValue = [
        "id": .string(duelId(number)),
        "status": "proposed",
        "periodDays": 7,
        "challenger": false,
        "opponent": BOB_FRIEND,
        "createdAt": "2026-12-01T12:00:00Z",
        "expiresAt": "2026-12-04T12:00:00Z",
        "startsOn": .null,
        "endsOn": .null,
        "mine": .null,
        "theirs": .null,
        "standing": .null,
        "outcome": .null,
        "xp": .null,
        "provisional": false,
    ]
    return base.merging(over)
}

/// A running duel (the web's `running()`): the user challenged Bob, 30 November to 6 December, 40 % less, ahead; of
/// Bob one counted day and no percentage.
func running(_ number: Int, _ over: [String: JSONValue] = [:]) -> JSONValue {
    var fields: [String: JSONValue] = [
        "status": "active",
        "challenger": true,
        "startsOn": "2026-11-30",
        "endsOn": "2026-12-06",
        "mine": side(40, smokeFreeDays: 1, checkIns: 2, countedDays: 2),
        "theirs": side(nil, smokeFreeDays: 0, checkIns: 1, countedDays: 1),
        "standing": "ahead",
        "provisional": true,
    ]
    fields.merge(over) { $1 }
    return duel(number, fields)
}

/// A `Friend` whom the user can challenge (the duels screen reads only the user of it).
func plainFriend(_ user: JSONValue) -> JSONValue {
    friend(user, level: 1, xp: 100, checkIn: 1, checkInLongest: 1, underLimit: 1, underLimitLongest: 1, badges: [])
}

/// What `GET /duels` answers until a test changes it.
final class DuelsServer: @unchecked Sendable {
    private let list: Locked<[JSONValue]>

    init(_ duels: [JSONValue]) {
        list = Locked(duels)
    }

    var duels: [JSONValue] { list.value }

    func set(_ next: [JSONValue]) { list.value = next }
}

extension Phone {
    /// `GET /duels` and `GET /friends` answer (the web's `givenDuels`).
    @discardableResult
    func givenDuels(_ duels: [JSONValue] = [], friends: [JSONValue] = [BOB_FRIEND, CAROL_FRIEND]) -> DuelsServer {
        let server = DuelsServer(duels)
        transport.on("GET", "/duels") { _ in Reply.json(["duels": .array(server.duels)]) }
        transport.on("GET", "/friends") { _ in Reply.json(overview(friends: friends.map(plainFriend))) }
        return server
    }
}

/// The start of the app with somebody signed in, and the duels screen opened. Fails the test, and stops it, when the
/// screen shows no lists.
@MainActor
func openDuels(
    _ phone: Phone,
    _ duels: [JSONValue] = [],
    friends: [JSONValue] = [BOB_FRIEND, CAROL_FRIEND],
    language: Language = .en,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, DuelsModel, DuelsServer) {
    phone.givenSomebodyIsSignedIn(member(locale: language.rawValue))
    let server = phone.givenDuels(duels, friends: friends)
    let app = phone.app(language: language)
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    let model = try XCTUnwrap(DuelsModel(app: app), "no duels screen for the account", file: file, line: line)
    await model.open()
    guard model.isLoaded else {
        XCTFail("the duels screen shows no lists", file: file, line: line)
        throw ScreenNotShown()
    }
    return (app, model, server)
}

// MARK: - Leagues

/// A `LeagueEntry` (the web's `entry()`): no rank, no standing, no percentage, one smoke-free day, two check-ins, two
/// counted days.
func entry(_ user: JSONValue, _ over: [String: JSONValue] = [:]) -> JSONValue {
    let base: JSONValue = [
        "rank": .null,
        "standing": .null,
        "user": user,
        "you": false,
        "reductionPercent": .null,
        "smokeFreeDays": 1,
        "checkIns": 2,
        "countedDays": 2,
    ]
    return base.merging(over)
}

/// The entry without any day that counts.
let NO_DAY: [String: JSONValue] = ["smokeFreeDays": .null, "checkIns": .null, "countedDays": .null]

/// A `League` (the audit's `league()`): the running week 2026-W47, the user first with 50 %, Bob behind.
func league(_ over: [String: JSONValue] = [:]) -> JSONValue {
    let base: JSONValue = [
        "type": "week",
        "period": "2026-W47",
        "startsOn": "2026-11-16",
        "endsOn": "2026-11-22",
        "final": false,
        "entries": [
            entry(KIM_IN_LEAGUE, ["you": true, "rank": 1, "reductionPercent": 50]),
            entry(BOB_FRIEND, ["standing": "behind"]),
        ],
        "award": .null,
    ]
    return base.merging(over)
}

/// The web's `RUNNING`: Bob ahead, the user 2nd with 50 %, Carol behind, Dave without a day.
let RUNNING_LEAGUE = league([
    "entries": [
        entry(BOB_FRIEND, ["standing": "ahead"]),
        entry(KIM_IN_LEAGUE, ["you": true, "rank": 2, "reductionPercent": 50]),
        entry(CAROL_FRIEND, ["standing": "behind"]),
        entry(DAVE_FRIEND, NO_DAY),
    ],
])

/// The web's `FINAL`: the week before, final; Carol ranked over fewer than seven days, without a percentage.
let FINAL_LEAGUE = league([
    "period": "2026-W46",
    "startsOn": "2026-11-09",
    "endsOn": "2026-11-15",
    "final": true,
    "entries": [
        entry(BOB_FRIEND, ["rank": 1, "reductionPercent": 62, "smokeFreeDays": 3, "checkIns": 7, "countedDays": 7]),
        entry(KIM_IN_LEAGUE, ["you": true, "rank": 2, "reductionPercent": 50, "smokeFreeDays": 1, "checkIns": 7, "countedDays": 7]),
        entry(CAROL_FRIEND, ["rank": 3, "reductionPercent": .null, "smokeFreeDays": 0, "checkIns": 3, "countedDays": 3]),
        entry(DAVE_FRIEND, NO_DAY),
    ],
    "award": ["rank": 2, "participants": 3, "xp": 100],
])

extension Phone {
    /// `GET /leagues` answers by the `period` asked for (`league_not_found` for any other).
    func givenLeagues(_ byPeriod: [String: HTTPResponse]) {
        transport.on("GET", "/leagues") { request in
            let period = URLComponents(url: request.url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "period" }?.value ?? ""
            return byPeriod[period] ?? Reply.problem(404, "league_not_found")
        }
    }

    /// The queries of the requests to `GET /leagues`, in order (`?type=week&period=current`).
    var leaguesAsked: [String] {
        transport.calls.filter { $0.hasPrefix("GET /leagues?") }.map { String($0.dropFirst("GET /leagues".count)) }
    }
}

/// The start of the app with somebody signed in, and the leagues screen opened (it asks for the current week). Fails
/// the test, and stops it, when the screen asked nothing.
@MainActor
func openLeagues(
    _ phone: Phone,
    _ byPeriod: [String: HTTPResponse] = ["current": Reply.json(RUNNING_LEAGUE)],
    language: Language = .en,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, LeaguesModel) {
    phone.givenSomebodyIsSignedIn(member(locale: language.rawValue))
    phone.givenLeagues(byPeriod)
    let app = phone.app(language: language)
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    let model = try XCTUnwrap(LeaguesModel(app: app), "no leagues screen for the account", file: file, line: line)
    await model.open()
    guard !phone.leaguesAsked.isEmpty else {
        XCTFail("the leagues screen asked for no league", file: file, line: line)
        throw ScreenNotShown()
    }
    return (app, model)
}

/// The rows of the standings as the web's tests match them: the rank, the name ("You" for the user), the result.
func standingWords(_ row: StandingRow) -> String {
    [row.rank?.description, row.name ?? "You", row.result?.description].compactMap { $0 }.joined(separator: " ")
}

// MARK: - What a model holds

/// Every whole number and every text a value holds, by reflection, as deep as it goes (`app` and the registrar of
/// `@Observable` left out: the shell, not the screen). A screen model that holds a value can show it, or hand it to a
/// view that does: a value its screen must not show must not be in it at all.
struct Held {
    var numbers: [Int] = []
    var texts: [String] = []
}

func held(by subject: Any) -> Held {
    var found = Held()
    func walk(_ value: Any, depth: Int) {
        if let number = value as? Int {
            found.numbers.append(number)
            return
        }
        if let text = value as? String {
            found.texts.append(text)
            return
        }
        guard depth > 0 else {
            return
        }
        for child in Mirror(reflecting: value).children {
            if let label = child.label, ["app", "_app", "_$observationRegistrar"].contains(label) {
                continue
            }
            walk(child.value, depth: depth - 1)
        }
    }
    walk(subject, depth: 16)
    return found
}
