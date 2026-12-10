import Foundation
import Observation
import SmokeDetectorCore

/// Badges and health milestones (slice 4; SRS FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04, NFR-03; HLD §4.10, §6.2
/// "The progress screen"; web: `web/src/app/useProgress.ts`, `achievements.ts`, `shownBadges.ts`,
/// `web/src/screens/ProgressScreen.tsx`, `web/src/screens/progress/*`). The screen of `Route.progress`. The view makes it
/// when `AppModel.route` is `.progress`, for `app.account` (a new one for every visit), calls `open()` once and `close()`
/// when it goes away. The tests in `ProgressTests` say exactly what it must do.
///
/// Two parts, each loaded by itself in its own lane (`GET /me/badges`, `GET /me/health-milestones`, together at
/// `open()`, which returns once both answered or failed); one that fails says so (`badgesProblem`:
/// `progressScreen.badgesFailed` and the words of `Problems.explain`; `healthProblem` likewise) and has its own "Try
/// again" (`tryAgainBadges()`, `tryAgainHealth()`), while the other part stays as it is. Only the newest load of a part
/// is shown. Dates are said in the ACCOUNT's time zone (`Me.timeZone`) and language, never the device's.
///
/// **Badges** (FR-GAME-08): `badges` holds all of `BadgeKey`, in its order, each with its name and what it is for, and
/// `progressScreen.earnedOn` with the day, month and year it was awarded, or `progressScreen.notYet`. A key this version
/// does not know is left out and not counted. `earnedCount` is `progressScreen.earnedCount` (earned, 17).
///
/// **A new badge** (FR-GAME-06): a badge is new when this device has not shown it to this account (`ShownBadgesStore`)
/// and it was awarded in the last 14 days by `now()` (the device's clock, the one place it is read: a device that has
/// shown nothing yet must not celebrate badges of years ago). The new ones are celebrated once: `celebration` holds
/// `progressScreen.newBadge` with the `.key` of each name, in `BadgeKey` order, and their cards say `isNew`. They are
/// remembered as shown (`remember`) when the model takes the answer over while it is open; an answer that arrives
/// after `close()` is dropped and remembers nothing, so the next visit celebrates them. What was shown is kept per
/// account; a logout and an account deletion forget it (`AccountDeviceData.forget`, the app's `UserDefaults`).
///
/// **Health milestones** (FR-GAME-09, LEG-04): the server's word only (`reached`, `reachedAt`): the app works out no
/// milestone and reads no clock for them. `since` is `progressScreen.since` with the date and the time (24 hours) of the
/// last session in the account's zone, or `progressScreen.nothingYet` when there is nothing to count from (then no
/// milestones). `milestones` are those this version knows, in the contract's order, each once, each with its heading
/// (`milestones.after.<key>`), its summary (`milestones.summary.<key>`) and `progressScreen.reached` or
/// `progressScreen.due` with the day, month and year. `vaping` is `progressScreen.vaping` for somebody who only vapes,
/// `nil` otherwise. Nothing about a milestone is celebrated or sent anywhere. The disclaimer (`progressScreen.disclaimer`)
/// and the sources are the view's, always there, the disclaimer and the lead (`progressScreen.lead`) BEFORE the
/// milestones.
@MainActor
@Observable
public final class ProgressModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this screen. Never shown.
    @ObservationIgnored public let accountId: String
    @ObservationIgnored let shownBadges: any ShownBadgesStore
    @ObservationIgnored let now: @Sendable () -> Date

    /// The badges have been loaded at least once in this visit.
    public private(set) var badgesLoaded = false
    /// The badges could not be loaded: `progressScreen.badgesFailed` and why; empty otherwise.
    public private(set) var badgesProblem: [Phrase] = []
    /// Every badge of the contract, in its order.
    public private(set) var badges: [BadgeCard] = []
    /// The celebration of the new badges: `progressScreen.newBadge` per badge; empty when there is none.
    public private(set) var celebration: [Phrase] = []

    /// The health milestones have been loaded at least once in this visit.
    public private(set) var healthLoaded = false
    /// They could not be loaded: `progressScreen.healthFailed` and why; empty otherwise.
    public private(set) var healthProblem: [Phrase] = []
    /// `progressScreen.since` or `progressScreen.nothingYet`; `nil` until loaded.
    public private(set) var since: Phrase?
    /// `progressScreen.vaping` for somebody who only vapes; `nil` otherwise.
    public private(set) var vaping: Phrase?
    /// The milestones this version knows, in the contract's order.
    public private(set) var milestones: [MilestoneCard] = []

    /// `false` after `close()`: an answer that arrives later is dropped.
    @ObservationIgnored private var open_ = true
    /// The number of the newest load of each part: only its answer is shown.
    @ObservationIgnored private var newestBadges = 0
    @ObservationIgnored private var newestHealth = 0

    /// `nil` when no account is loaded (`app.account`).
    /// - Parameter now: The device's clock, read only to tell whether a badge is new (14 days).
    public init?(app: AppModel, shownBadges: any ShownBadgesStore, now: @escaping @Sendable () -> Date = { Date() }) {
        guard let account = app.account else {
            return nil
        }
        self.app = app
        self.shownBadges = shownBadges
        self.now = now
        accountId = account.id
    }

    /// `progressScreen.earnedCount`: the badges earned that this version knows, of 17; `nil` until loaded.
    public var earnedCount: Phrase? {
        guard badgesLoaded else {
            return nil
        }
        return Phrase(.progressScreenEarnedCount, .number(badges.filter { $0.state != Phrase(.progressScreenNotYet) }.count), .number(BadgeKey.allCases.count))
    }

    public func open() async {
        open_ = true
        async let badges: Void = loadBadges()
        async let health: Void = loadHealth()
        _ = await (badges, health)
    }

    /// The view went away: an answer that arrives later is dropped (and its badges are not remembered as shown).
    public func close() {
        open_ = false
    }

    public func tryAgainBadges() async {
        await loadBadges()
    }

    public func tryAgainHealth() async {
        await loadHealth()
    }

    // MARK: - Inside

    private var api: API {
        app.services.api(for: accountId)
    }

    /// The account's zone, for every date of this screen.
    private var zone: String {
        app.account?.timeZone ?? "UTC"
    }

    private func loadBadges() async {
        newestBadges += 1
        let number = newestBadges
        do {
            let list = try await api.send(Endpoint(.get, "/me/badges", as: BadgeList.self))
            guard open_, number == newestBadges else {
                return
            }
            take(list)
        } catch {
            guard open_, number == newestBadges else {
                return
            }
            badgesProblem = [Phrase(.progressScreenBadgesFailed), Problems.explain(error).message ?? Phrase(.problemUnexpected)]
        }
    }

    private func take(_ list: BadgeList) {
        var awarded: [BadgeKey: String] = [:]
        for badge in list.badges {
            if let key = BadgeKey(rawValue: badge.key), awarded[key] == nil {
                awarded[key] = badge.awardedAt
            }
        }
        // New: not shown on this device to this account, and awarded in the last 14 days (the one place the device's
        // clock is read: a device that has shown nothing must not celebrate badges of years ago).
        let shown = shownBadges.shown(of: accountId)
        let since = now().addingTimeInterval(-14 * 24 * 60 * 60)
        let parser = ISO8601DateFormatter()
        let fractions = ISO8601DateFormatter()
        fractions.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        func isNew(_ key: BadgeKey) -> Bool {
            guard !shown.contains(key), let at = awarded[key], let date = parser.date(from: at) ?? fractions.date(from: at) else {
                return false
            }
            return date >= since
        }
        let language = app.language
        badges = BadgeKey.allCases.map { key in
            let state: Phrase
            if let at = awarded[key] {
                state = Phrase(.progressScreenEarnedOn, .text(LocalDate.dayMonthAndYear(at: at, timeZone: zone, language: language) ?? ""))
            } else {
                state = Phrase(.progressScreenNotYet)
            }
            return BadgeCard(key: key, name: key.nameKey, about: key.aboutKey, state: state, isNew: isNew(key))
        }
        celebration = badges.filter(\.isNew).map { Phrase(.progressScreenNewBadge, .key($0.name)) }
        badgesProblem = []
        badgesLoaded = true
        // Shown now: remembered, so that the next visit does not celebrate them again.
        if !awarded.isEmpty {
            shownBadges.remember(Set(awarded.keys), of: accountId)
        }
    }

    private func loadHealth() async {
        newestHealth += 1
        let number = newestHealth
        do {
            let health = try await api.send(Endpoint(.get, "/me/health-milestones", as: HealthMilestones.self))
            guard open_, number == newestHealth else {
                return
            }
            take(health)
        } catch {
            guard open_, number == newestHealth else {
                return
            }
            healthProblem = [Phrase(.progressScreenHealthFailed), Problems.explain(error).message ?? Phrase(.problemUnexpected)]
        }
    }

    private func take(_ health: HealthMilestones) {
        let language = app.language
        vaping = health.vapingOnly ? Phrase(.progressScreenVaping) : nil
        if let last = health.since, let moment = LocalDate.dateAndTime(at: last, timeZone: zone, language: language) {
            since = Phrase(.progressScreenSince, .text(moment.date), .text(moment.time))
            // The server's word only: the app works out no milestone and reads no clock for them.
            var states: [HealthMilestoneKey: HealthMilestoneState] = [:]
            for state in health.milestones {
                if let key = HealthMilestoneKey(rawValue: state.key), states[key] == nil {
                    states[key] = state
                }
            }
            milestones = HealthMilestoneKey.allCases.compactMap { key in
                guard let state = states[key] else {
                    return nil
                }
                let words = state.reached
                    ? Phrase(.progressScreenReached)
                    : Phrase(.progressScreenDue, .text(LocalDate.dayMonthAndYear(at: state.reachedAt, timeZone: zone, language: language) ?? ""))
                return MilestoneCard(key: key, heading: key.afterKey, summary: key.summaryKey, state: words)
            }
        } else {
            // Nothing to count from: no milestones.
            since = Phrase(.progressScreenNothingYet)
            milestones = []
        }
        healthProblem = []
        healthLoaded = true
    }
}

/// One badge of the progress screen.
public struct BadgeCard: Equatable, Sendable {
    public var key: BadgeKey
    /// `badges.name.<key>`.
    public var name: TextKey
    /// `badges.about.<key>`.
    public var about: TextKey
    /// `progressScreen.earnedOn` with the date, or `progressScreen.notYet`.
    public var state: Phrase
    /// Celebrated now ("New").
    public var isNew: Bool

    public init(key: BadgeKey, name: TextKey, about: TextKey, state: Phrase, isNew: Bool) {
        self.key = key
        self.name = name
        self.about = about
        self.state = state
        self.isNew = isNew
    }
}

/// One health milestone of the progress screen.
public struct MilestoneCard: Equatable, Sendable {
    public var key: HealthMilestoneKey
    /// `milestones.after.<key>`.
    public var heading: TextKey
    /// `milestones.summary.<key>`.
    public var summary: TextKey
    /// `progressScreen.reached`, or `progressScreen.due` with the date.
    public var state: Phrase

    public init(key: HealthMilestoneKey, heading: TextKey, summary: TextKey, state: Phrase) {
        self.key = key
        self.heading = heading
        self.summary = summary
        self.state = state
    }
}

extension BadgeKey {
    /// `badges.about.<key>`.
    public var aboutKey: TextKey {
        TextKey(rawValue: "badges.about.\(rawValue)") ?? .commonLoading
    }
}

extension HealthMilestoneKey {
    /// `milestones.name.<key>`: the time since the last session ("12 hours since the last session"), for the feed.
    public var nameKey: TextKey {
        TextKey(rawValue: "milestones.name.\(rawValue)") ?? .commonLoading
    }

    /// `milestones.after.<key>`: the heading on the progress screen.
    public var afterKey: TextKey {
        TextKey(rawValue: "milestones.after.\(rawValue)") ?? .commonLoading
    }

    /// `milestones.summary.<key>`: what studies found (SRS Appendix C), nothing about the user's own body.
    public var summaryKey: TextKey {
        TextKey(rawValue: "milestones.summary.\(rawValue)") ?? .commonLoading
    }
}

extension LocalDate {
    /// The date and the time (24 hours, `08:00`) of a moment in `timeZone` (an IANA name; one this device does not
    /// know falls back to UTC): ("1 December 2026", "08:00"), ("1. Dezember 2026", "08:00"). `nil` when `instant` is no
    /// instant.
    public static func dateAndTime(at instant: String, timeZone: String, language: Language) -> (date: String, time: String)? {
        guard let parts = moment(instant, timeZone: timeZone),
              let date = dayMonthAndYear("\(padded(parts.year, 4))-\(padded(parts.month, 2))-\(padded(parts.day, 2))", language: language)
        else {
            return nil
        }
        return (date, "\(padded(parts.hour, 2)):\(padded(parts.minute, 2))")
    }

    /// The day, month and year of a moment in `timeZone`: "22 November 2026", "1. Dezember 2026".
    public static func dayMonthAndYear(at instant: String, timeZone: String, language: Language) -> String? {
        dateAndTime(at: instant, timeZone: timeZone, language: language)?.date
    }
}
