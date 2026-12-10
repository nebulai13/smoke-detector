import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The fixtures of slice 4 (the feed, the progress, the settings, notifications on the device) and of the audit of the
// dashboard round: the web tests' `entry()`, `mine()`, `HEALTH`, `SETTINGS`, `NOTIFICATIONS`, the fakes of the device's
// parts (push, the badges shown), a logbook store that can be told to fail, and `words(_:_:)`, which fills a `Phrase`
// from the catalog as the view does (without grouping numbers), so that a test can compare with the web's sentences.

// MARK: - Words

/// The text of a phrase in `language`, from the catalog: placeholders filled in order, `.key` arguments looked up, the
/// plural form chosen by the first number (1: `one`, else `other`).
func words(_ phrase: Phrase, _ language: String = "en", file: StaticString = #filePath, line: UInt = #line) throws -> String {
    let catalog = try Catalog.load()
    let entry = try XCTUnwrap(catalog.entries[phrase.key.rawValue], "\(phrase.key.rawValue) is not in the catalog", file: file, line: line)
    let forms = try XCTUnwrap(entry.texts[language], "\(phrase.key.rawValue) has no \(language)", file: file, line: line)
    var text: String
    if let plain = forms[""] {
        text = plain
    } else {
        let count = phrase.arguments.lazy.compactMap { if case let .number(value) = $0 { value } else { nil } }.first ?? 0
        text = try XCTUnwrap(forms[count == 1 ? "one" : "other"], file: file, line: line)
    }
    var result = ""
    var arguments = phrase.arguments.makeIterator()
    var rest = Substring(text)
    while let percent = rest.firstIndex(of: "%") {
        result += rest[..<percent]
        let after = rest[percent...]
        if after.hasPrefix("%%") {
            result += "%"
            rest = after.dropFirst(2)
        } else if after.hasPrefix("%lld") || after.hasPrefix("%@") {
            switch arguments.next() {
            case let .number(value)?: result += String(value)
            case let .text(value)?: result += value
            case let .key(key)?: result += try words(Phrase(key), language, file: file, line: line)
            case nil: XCTFail("too few arguments for \(phrase)", file: file, line: line)
            }
            rest = after.dropFirst(after.hasPrefix("%@") ? 2 : 4)
        } else {
            result += "%"
            rest = after.dropFirst()
        }
    }
    return result + rest
}

/// The words of several keys.
func words(_ keys: [TextKey], _ language: String = "en") throws -> [String] {
    try keys.map { try words(Phrase($0), language) }
}

// MARK: - The feed

let ME_IN_FEED = person(1, "Kim")

/// The id of feed entry `number`.
func entryId(_ number: Int) -> String {
    let digits = String(number)
    return "0193d000-0000-7000-8000-\(String(repeating: "0", count: 12 - digits.count))\(digits)"
}

/// A `FeedEntry` (the web's `entry()`): by default "Bob reached level 5.", no reaction.
func feedEntry(_ number: Int, _ over: [String: JSONValue] = [:]) -> JSONValue {
    let base: JSONValue = [
        "id": .string(entryId(number)),
        "type": "level_up",
        "user": BOB_FRIEND,
        "mine": false,
        "level": 5,
        "badge": .null,
        "milestone": .null,
        "opponent": .null,
        "myReaction": .null,
        "reactions": [],
    ]
    return base.merging(over)
}

/// An entry of the user's own (the web's `mine()`).
func mineEntry(_ number: Int, _ over: [String: JSONValue] = [:]) -> JSONValue {
    var fields: [String: JSONValue] = ["user": ME_IN_FEED, "mine": true]
    fields.merge(over) { $1 }
    return feedEntry(number, fields)
}

/// A `FeedReaction`.
func reacted(_ user: JSONValue, _ reaction: String) -> JSONValue {
    ["user": user, "reaction": .string(reaction)]
}

/// What `GET /feed` answers until a test changes it, and how often it was asked.
final class FeedServer: @unchecked Sendable {
    private let list: Locked<[JSONValue]>
    private let asked = Locked(0)

    init(_ entries: [JSONValue]) {
        list = Locked(entries)
    }

    var entries: [JSONValue] { list.value }
    var requests: Int { asked.value }

    func set(_ next: [JSONValue]) { list.value = next }

    fileprivate func answer() -> JSONValue {
        asked.withLock { $0 += 1 }
        return ["entries": .array(list.value)]
    }
}

extension Phone {
    @discardableResult
    func givenFeed(_ entries: [JSONValue] = []) -> FeedServer {
        let server = FeedServer(entries)
        transport.on("GET", "/feed") { _ in Reply.json(server.answer()) }
        return server
    }
}

/// The start of the app with somebody signed in, and the feed opened. Fails the test, and stops it, when the feed
/// shows nothing.
@MainActor
func openFeed(
    _ phone: Phone,
    _ entries: [JSONValue] = [],
    language: Language = .en,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, FeedModel, FeedServer) {
    phone.givenSomebodyIsSignedIn(member(locale: language.rawValue))
    let server = phone.givenFeed(entries)
    let app = phone.app(language: language)
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    app.show(.feed)
    let model = try XCTUnwrap(FeedModel(app: app), "no feed for the account", file: file, line: line)
    await model.open()
    guard model.isLoaded else {
        XCTFail("the feed shows nothing", file: file, line: line)
        throw ScreenNotShown()
    }
    return (app, model, server)
}

/// The card whose sentence is `sentence`.
@MainActor
func card(_ model: FeedModel, _ sentence: Phrase, file: StaticString = #filePath, line: UInt = #line) throws -> FeedCard {
    try XCTUnwrap(model.entries.first { $0.sentence == sentence }, "no entry says \(sentence)", file: file, line: line)
}

// MARK: - The progress

/// A `HealthMilestone`.
func healthMilestone(_ key: String, _ reachedAt: String, _ reached: Bool) -> JSONValue {
    ["key": .string(key), "reachedAt": .string(reachedAt), "reached": .bool(reached)]
}

/// The web's `HEALTH`: the last session on 1 December 2026 at 08:00 in Vienna (07:00 UTC).
let HEALTH: JSONValue = [
    "since": "2026-12-01T07:00:00Z",
    "vapingOnly": false,
    "milestones": [
        healthMilestone("heart_rate", "2026-12-01T07:20:00Z", true),
        healthMilestone("carbon_monoxide", "2026-12-01T19:00:00Z", true),
        healthMilestone("circulation", "2026-12-15T07:00:00Z", false),
        healthMilestone("breathing", "2026-12-31T07:00:00Z", false),
        healthMilestone("heart_disease_halved", "2027-12-01T07:00:00Z", false),
        healthMilestone("stroke", "2031-11-30T07:00:00Z", false),
        healthMilestone("lung_cancer_halved", "2036-11-28T07:00:00Z", false),
        healthMilestone("heart_disease_gone", "2041-11-27T07:00:00Z", false),
    ],
]

/// A `Badge`.
func earned(_ key: String, _ awardedAt: String) -> JSONValue {
    ["key": .string(key), "awardedAt": .string(awardedAt)]
}

/// The device's clock of the progress tests (the web's `vi.setSystemTime`): 2 December 2026, 12:00 UTC.
let PROGRESS_NOW = instant("2026-12-02T12:00:00Z")

/// What `GET /me/badges` and `GET /me/health-milestones` answer until a test changes it.
final class ProgressServer: @unchecked Sendable {
    private let badges: Locked<HTTPResponse>
    private let health: Locked<HTTPResponse>

    init(badges: HTTPResponse, health: HTTPResponse) {
        self.badges = Locked(badges)
        self.health = Locked(health)
    }

    var badgeAnswer: HTTPResponse { badges.value }
    var healthAnswer: HTTPResponse { health.value }

    func setBadges(_ list: [JSONValue]) { badges.value = Reply.json(["badges": .array(list)]) }
    func setHealth(_ answer: HTTPResponse) { health.value = answer }
}

extension Phone {
    @discardableResult
    func givenProgress(badges: [JSONValue] = [], badgeAnswer: HTTPResponse? = nil, health: HTTPResponse = Reply.json(HEALTH)) -> ProgressServer {
        let server = ProgressServer(badges: badgeAnswer ?? Reply.json(["badges": .array(badges)]), health: health)
        transport.on("GET", "/me/badges") { _ in server.badgeAnswer }
        transport.on("GET", "/me/health-milestones") { _ in server.healthAnswer }
        return server
    }
}

/// The `UserDefaults` of the app for what it keeps per account (the badges shown, and what `AccountDeviceData` forgets):
/// one store, so that a test sees whether a logout left anything of the account.
final class FakeDeviceDefaults: ShownBadgesStore, AccountDeviceData, @unchecked Sendable {
    private let kept = Locked<[String: Set<BadgeKey>]>([:])

    /// Every account that has something kept.
    var accounts: [String] { kept.value.filter { !$0.value.isEmpty }.map(\.key).sorted() }

    func shown(of userId: String) -> Set<BadgeKey> { kept.value[userId] ?? [] }

    func remember(_ badges: Set<BadgeKey>, of userId: String) {
        kept.withLock { $0[userId, default: []].formUnion(badges) }
    }

    /// Both `ShownBadgesStore.forget` and `AccountDeviceData.forget` (the app's `UserDefaults` forgets every key of the
    /// account).
    func forget(userId: String) {
        kept.withLock { $0[userId] = nil }
    }
}

/// The start of the app with somebody signed in, and the progress screen opened (both parts answered or failed).
@MainActor
func openProgress(
    _ phone: Phone,
    badges: [JSONValue] = [],
    badgeAnswer: HTTPResponse? = nil,
    health: HTTPResponse = Reply.json(HEALTH),
    shown: FakeDeviceDefaults = FakeDeviceDefaults(),
    language: Language = .en,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, ProgressModel, ProgressServer) {
    phone.givenSomebodyIsSignedIn(member(locale: language.rawValue))
    let server = phone.givenProgress(badges: badges, badgeAnswer: badgeAnswer, health: health)
    let app = phone.app(language: language)
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    app.show(.progress)
    let model = try XCTUnwrap(ProgressModel(app: app, shownBadges: shown, now: { PROGRESS_NOW }), "no progress screen for the account", file: file, line: line)
    await model.open()
    guard model.badgesLoaded || !model.badgesProblem.isEmpty else {
        XCTFail("the progress screen shows no badges and no problem", file: file, line: line)
        throw ScreenNotShown()
    }
    return (app, model, server)
}

// MARK: - The settings

let SETTINGS: JSONValue = ["milestoneSharing": "from_two_weeks", "showInFriendsFeed": true]

let NOTIFICATIONS: JSONValue = [
    "checkInReminder": true,
    "reminderTime": "20:00",
    "streakAtRisk": true,
    "duels": true,
    "leagues": true,
    "reactions": true,
    "nudges": true,
    "badges": true,
    "quietHours": ["from": "22:00", "until": "08:00"],
]

/// What `GET /me/settings` and `GET /me/notification-settings` answer until a test changes it.
final class SettingsServer: @unchecked Sendable {
    private let settings: Locked<HTTPResponse>
    private let notifications: Locked<HTTPResponse>

    init(settings: HTTPResponse, notifications: HTTPResponse) {
        self.settings = Locked(settings)
        self.notifications = Locked(notifications)
    }

    var settingsAnswer: HTTPResponse { settings.value }
    var notificationsAnswer: HTTPResponse { notifications.value }

    func setSettings(_ value: JSONValue) { settings.value = Reply.json(value) }
    func setNotifications(_ value: JSONValue) { notifications.value = Reply.json(value) }
}

extension Phone {
    @discardableResult
    func givenSettings(settings: HTTPResponse = Reply.json(SETTINGS), notifications: HTTPResponse = Reply.json(NOTIFICATIONS)) -> SettingsServer {
        let server = SettingsServer(settings: settings, notifications: notifications)
        transport.on("GET", "/me/settings") { _ in server.settingsAnswer }
        transport.on("GET", "/me/notification-settings") { _ in server.notificationsAnswer }
        return server
    }
}

/// The start of the app with `me` signed in, and the settings opened (every part answered or failed).
@MainActor
func openSettings(
    _ phone: Phone,
    me: JSONValue = member(),
    settings: HTTPResponse = Reply.json(SETTINGS),
    notifications: HTTPResponse = Reply.json(NOTIFICATIONS),
    push: PushSetup? = nil,
    deviceLanguage: Language = .en,
    deviceZone: String = "Europe/Vienna",
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, SettingsModel, SettingsServer) {
    phone.givenSomebodyIsSignedIn(me)
    let server = phone.givenSettings(settings: settings, notifications: notifications)
    let app = phone.app(language: deviceLanguage, timeZone: deviceZone)
    app.push = push
    await app.start()
    XCTAssertEqual(app.route, .home, "the app opens the home screen", file: file, line: line)
    app.show(.settings)
    let model = try XCTUnwrap(SettingsModel(app: app), "no settings for the account", file: file, line: line)
    await model.open()
    guard model.privacy.isLoaded || !model.privacy.loadProblem.isEmpty else {
        XCTFail("the settings show nothing", file: file, line: line)
        throw ScreenNotShown()
    }
    return (app, model, server)
}

/// A plan of the contract (the web's `plan()` of `plan-change.test.tsx`).
func planJSON(goalMode: String = "reduce", target: Int = 4, taperSpeed: String = "normal", product: String = "cigarette", baseline: Double = 7.4, dailyLimit: Int = 5, extra: [String: JSONValue] = [:]) -> JSONValue {
    JSONValue.object([
        "goalMode": .string(goalMode), "target": .number(Double(target)), "taperSpeed": .string(taperSpeed),
        "defaultProduct": .string(product), "startDate": "2026-11-20", "baseline": .number(baseline),
        "dailyLimit": .number(Double(dailyLimit)),
    ]).merging(extra)
}

/// An account with this plan.
func memberWith(plan: JSONValue, locale: String = "en") -> JSONValue {
    member(locale: locale).merging(["plan": plan])
}

// MARK: - Push on the device

let DEVICE_ID = "0193a000-0000-7000-8000-0000000000d1"
let APNS_TOKEN = String(repeating: "ab", count: 32)

/// The system's permission: what it says, what it answers when asked, and how often it was asked.
final class FakePushPermission: PushPermission, @unchecked Sendable {
    private let state: Locked<PushPermissionState>
    private let answer: PushPermissionState
    private let asked = Locked(0)

    init(_ state: PushPermissionState = .notAsked, answer: PushPermissionState = .allowed) {
        self.state = Locked(state)
        self.answer = answer
    }

    var questions: Int { asked.value }

    func current() async -> PushPermissionState { state.value }

    func ask() async -> PushPermissionState {
        asked.withLock { $0 += 1 }
        state.value = answer
        return answer
    }
}

/// The registration with Apple's push service: whether this installation is registered, the token it gives, and every
/// call in order. `register()` can be held behind a gate.
final class FakePushRegistration: PushRegistration, @unchecked Sendable {
    private let registered: Locked<Bool>
    private let failing: Bool
    private let log = Locked<[String]>([])
    let gate: Gate?

    init(registered: Bool = false, failing: Bool = false, gate: Gate? = nil) {
        self.registered = Locked(registered)
        self.failing = failing
        self.gate = gate
    }

    /// "register", "unregister", in order.
    var calls: [String] { log.value }
    var isRegisteredNow: Bool { registered.value }

    func isRegistered() async -> Bool { registered.value }

    func register() async throws -> String {
        log.withLock { $0.append("register") }
        await gate?.wait()
        if failing {
            throw ConnectionLost()
        }
        registered.value = true
        return APNS_TOKEN
    }

    func unregister() async {
        log.withLock { $0.append("unregister") }
        registered.value = false
    }
}

final class FakeDeviceIdentity: DeviceIdentity, @unchecked Sendable {
    func deviceId() -> String { DEVICE_ID }
}

final class FakePushOwner: PushOwnerStore, @unchecked Sendable {
    private let kept: Locked<String?>

    init(_ owner: String? = nil) {
        kept = Locked(owner)
    }

    func owner() -> String? { kept.value }
    func setOwner(_ userId: String?) { kept.value = userId }
}

/// The push parts of one phone.
struct FakePush {
    let permission: FakePushPermission
    let registration: FakePushRegistration
    let owner: FakePushOwner

    init(permission: FakePushPermission = FakePushPermission(), registration: FakePushRegistration = FakePushRegistration(), owner: FakePushOwner = FakePushOwner()) {
        self.permission = permission
        self.registration = registration
        self.owner = owner
    }

    var setup: PushSetup {
        PushSetup(permission: permission, registration: registration, device: FakeDeviceIdentity(), owner: owner)
    }
}

/// What the fake server saw of the devices and the logout, in order: "register", "remove", "logout", with the bodies.
final class DeviceServer: @unchecked Sendable {
    private let log = Locked<[(call: String, body: JSONValue?)]>([])

    var calls: [String] { log.value.map(\.call) }
    var bodies: [JSONValue?] { log.value.map(\.body) }

    fileprivate func note(_ call: String, _ body: JSONValue?) {
        log.withLock { $0.append((call, body)) }
    }
}

extension Phone {
    /// `POST /devices`, `POST /devices/remove` and `POST /auth/logout` answer (`register`: the answer of a registration).
    @discardableResult
    func givenDevices(register: @escaping @Sendable () -> HTTPResponse = { Reply.noContent() }, remove: @escaping @Sendable () throws -> HTTPResponse = { Reply.noContent() }) -> DeviceServer {
        let server = DeviceServer()
        transport.on("POST", "/devices") { request in
            server.note("register", body(of: request))
            return register()
        }
        transport.on("POST", "/devices/remove") { request in
            server.note("remove", body(of: request))
            return try remove()
        }
        transport.on("POST", "/auth/logout") { _ in
            server.note("logout", nil)
            return Reply.noContent()
        }
        return server
    }
}

// MARK: - A logbook store that can be told to fail (the audit of the dashboard round)

/// What a test tells the stores of a phone: how many removals fail, whether erasing fails, whether a store says it lost
/// logs; and what was erased.
final class StoreKnobs: @unchecked Sendable {
    let failingRemovals = Locked(0)
    let eraseFails = Locked(false)
    let lossNotice = Locked(false)
    let cannotOpen = Locked(false)
    private let erased = Locked<[String]>([])

    /// The users whose logbook was erased, in order.
    var erasures: [String] { erased.value }

    fileprivate func noteErasure(_ userId: String) {
        erased.withLock { $0.append(userId) }
    }
}

struct StoreRefused: Error {}

/// A user's store on the phone (the phone's `InMemoryLogbookStore`), with the knobs.
final class KnobbedStore: LogbookStore, @unchecked Sendable {
    let inner: InMemoryLogbookStore
    let userId: String
    let knobs: StoreKnobs

    init(inner: InMemoryLogbookStore, userId: String, knobs: StoreKnobs) {
        self.inner = inner
        self.userId = userId
        self.knobs = knobs
    }

    func enqueue(_ item: LogItem, markKnown: Bool) async throws { try await inner.enqueue(item, markKnown: markKnown) }

    func remove(id: String) async throws {
        let fails = knobs.failingRemovals.withLock { left -> Bool in
            guard left > 0 else {
                return false
            }
            left -= 1
            return true
        }
        if fails {
            throw StoreRefused()
        }
        try await inner.remove(id: id)
    }

    func pendingCount() async throws -> Int { try await inner.pendingCount() }
    func lastSeq() async throws -> Int64? { try await inner.lastSeq() }
    func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] {
        try await inner.takeBatch(after: after, upTo: upTo, limit: limit)
    }
    func settle(removing seqs: [Int64], rejections: [Rejected]) async throws {
        try await inner.settle(removing: seqs, rejections: rejections)
    }
    func rejections() async throws -> [Rejected] { try await inner.rejections() }
    func dismissRejection(id: String) async throws { try await inner.dismissRejection(id: id) }
    func clear() async throws { try await inner.clear() }

    func erase() async throws {
        if knobs.eraseFails.value {
            throw StoreRefused()
        }
        knobs.noteErasure(userId)
        try await inner.clear()
    }

    func takeLossNotice() async -> Bool {
        knobs.lossNotice.withLock { notice in
            defer { notice = false }
            return notice
        }
    }
}

/// What the app reported about its storage.
final class FakeStorageReporter: StorageReporter, @unchecked Sendable {
    private let log = Locked<[StorageReport]>([])

    var reports: [StorageReport] { log.value }

    func report(_ report: StorageReport) {
        log.withLock { $0.append(report) }
    }
}

extension Phone {
    /// A start of the app whose logbook stores obey `knobs` (the same stores as `store(of:)` underneath).
    @MainActor
    func app(knobs: StoreKnobs, accountData: any AccountDeviceData, language: Language = .en) -> AppModel {
        let services = Services(baseURL: baseURL, transport: device.transport, tokenStore: device.tokens, flags: device.flags) { [self] userId in
            if knobs.cannotOpen.value {
                throw StoreRefused()
            }
            return KnobbedStore(inner: store(of: userId), userId: userId, knobs: knobs)
        }
        return AppModel(services: services, lastAccount: lastAccount, accountData: accountData, language: language, timeZone: "Europe/Vienna")
    }
}

// MARK: - What is on the disk

/// The files below the temporary directory (two levels) changed since `since` whose content holds `secret`.
func filesHolding(_ secret: String, since: Date) -> [String] {
    let manager = FileManager.default
    var found: [String] = []
    func look(_ directory: URL, depth: Int) {
        guard let names = try? manager.contentsOfDirectory(atPath: directory.path) else {
            return
        }
        for name in names {
            let url = directory.appendingPathComponent(name)
            guard let values = try? url.resourceValues(forKeys: [.isDirectoryKey, .contentModificationDateKey, .fileSizeKey]) else {
                continue
            }
            if values.isDirectory == true {
                if depth > 0 {
                    look(url, depth: depth - 1)
                }
            } else if (values.contentModificationDate ?? .distantPast) >= since, (values.fileSize ?? 0) < 4_000_000,
                      let data = try? Data(contentsOf: url), String(decoding: data, as: UTF8.self).contains(secret) {
                found.append(url.path)
            }
        }
    }
    look(manager.temporaryDirectory, depth: 2)
    return found
}
