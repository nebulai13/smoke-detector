import Foundation
import Observation
import SmokeDetectorCore

/// The leagues screen (slice 3; SRS FR-COMP-06 to FR-COMP-08, NFR-09; HLD §4.9, §6.2 "The leagues screen"; web:
/// `web/src/app/useLeague.ts`, `periods.ts`, `dates.ts`, `web/src/screens/LeaguesScreen.tsx`,
/// `web/src/screens/leagues/*`). The screen of `Route.leagues`. The view makes it when `AppModel.route` is `.leagues`,
/// for `app.account`, and calls `open()` once. The tests in `LeaguesTests` and `LeaguesAuditTests` say exactly what it
/// must do.
///
/// Everything goes through `app.services.api(for: accountId)`. No id is in a URL: `type` and `period` are query
/// parameters, in this order (`GET /leagues?type=week&period=current`).
///
/// **What is asked** (one league at a time, the one asked for last): `kinds` are the toggles, in order (Week, Month,
/// Quarter, Half-year, XP of the week); `kind` is the one pressed, which follows the newest `choose(_:)` at once. The
/// first four ask `GET /leagues?type=<LeagueType>&period=current`, the last `GET /leagues/xp`. `open()` asks the week.
/// `before()` asks the period before the one shown, by its key (`LeaguePeriod.before`), `current()` the current one
/// again; `tryAgain()` asks the same question again. Each returns once its answer is there (or failed). Only the answer
/// to the newest question is shown: an older one (or its failure) that arrives late is thrown away.
///
/// **While a question is on its way**: `loading`, and nothing of the league before (`rows` empty, `announcement` nil).
///
/// **The answer**:
/// - `announcement`: the dates (`leagues.dates` with both ends by `LocalDate.periodEnds`: the end always with its year,
///   the start too when it is of another year), or `leagues.notFound` for `league_not_found` (no failure). One property,
///   so the view announces it in one place (NFR-09).
/// - `note`: of a league that is not `final`, `leagues.running` when the period asked for is `current`,
///   `leagues.overNotFinal` otherwise (never the device's clock); `leagues.xpNote` for the XP; `nil` for a final league.
/// - `award`: of a final league with an award, `leagues.award` (`OrdinalWords.format` of the rank, the participants,
///   the XP) or, with 0 XP, `leagues.awardNoXp`.
/// - `rows` (`StandingRow`), in the server's order. RUNNING: a friend's `result` is `leagues.ahead`, `leagues.level` or
///   `leagues.behind`, without a standing `leagues.noDayYet` (no day counts) or `leagues.notCompared`; a friend has NO
///   rank and NO percentage, even when the server sent one, and the model does not keep one (`LeaguesAuditTests` looks
///   at everything it holds). The user's own row: the rank when the server sends one, `leagues.less`/`leagues.more`
///   (never a minus sign), or `leagues.noDayYet`. FINAL: everybody with a rank has it, with the percentage when there
///   is one, else `leagues.tooFewDays`; without a rank `leagues.noDayCounted`. `facts` of everybody with counted days:
///   `leagues.smokeFree`, `leagues.checkIns` (each when sent) and `leagues.counted`. XP: rank, name and `leagues.xp`.
/// - `alone`: only the user's own entry ("Nobody to compare with yet.", the way to the friends: `app.show(.friends)`).
/// - `canGoBefore`: a league of a period type is shown (not for the XP, not after `league_not_found`);
///   `canGoCurrent`: a period other than `current` was asked for.
/// - Failures: `loadProblem` (`leagues.problem.planRequired` for `plan_required`, otherwise `Problems.explain`) and
///   "Try again"; the toggles stay.
///
/// The view's job (hand checks): the toggles as buttons with their state (`accessibilityAddTraits(.isSelected)`),
/// `announcement` read out when it changes, the own row marked, `%lld` grouped, the focus.
@MainActor
@Observable
public final class LeaguesModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this screen. Never shown.
    @ObservationIgnored public let accountId: String

    /// The toggle that is pressed.
    public private(set) var kind: LeagueKind = .week
    /// A question is on its way.
    public private(set) var loading = false
    public private(set) var loadProblem: Phrase?
    /// The dates of what is shown, or that there is no league in this period.
    public private(set) var announcement: Phrase?
    /// "Still running", "over, not final", or the note of the XP.
    public private(set) var note: Phrase?
    /// What the user won in a final league.
    public private(set) var award: Phrase?
    /// "Standings".
    public private(set) var rows: [StandingRow] = []
    /// Only the user's own entry is there.
    public private(set) var alone = false
    /// "The one before" is offered.
    public private(set) var canGoBefore = false
    /// "The current one" is offered.
    public private(set) var canGoCurrent = false

    /// The number of the newest question: only its answer is shown.
    @ObservationIgnored private var newestQuestion = 0
    /// The period asked for last (`current` or a key), for "Try again".
    @ObservationIgnored private var askedPeriod = "current"
    /// The type and the first day of the league shown, for "The one before".
    @ObservationIgnored private var shown: (type: LeagueType, startsOn: String)?

    /// `nil` when no account is loaded.
    public init?(app: AppModel) {
        guard let account = app.account else {
            return nil
        }
        self.app = app
        accountId = account.id
    }

    /// The toggles, in order.
    public var kinds: [LeagueKind] {
        LeagueKind.allCases
    }

    // MARK: - Actions

    /// Asks for the current week.
    public func open() async {
        await ask(.week, period: "current")
    }

    /// A toggle: the current period of a type, or the XP of the week.
    public func choose(_ kind: LeagueKind) async {
        await ask(kind, period: "current")
    }

    /// "The one before".
    public func before() async {
        guard canGoBefore, let shown, let key = LeaguePeriod.before(shown.type, startsOn: shown.startsOn) else {
            return
        }
        await ask(kind, period: key)
    }

    /// "The current one".
    public func current() async {
        await ask(kind, period: "current")
    }

    /// "Try again": the same question again.
    public func tryAgain() async {
        await ask(kind, period: askedPeriod)
    }

    // MARK: - Inside

    private var api: API {
        app.services.api(for: accountId)
    }

    /// Asks one question; nothing of the league before stays while it is on its way, and only the answer to the
    /// newest question is shown.
    private func ask(_ kind: LeagueKind, period: String) async {
        newestQuestion += 1
        let number = newestQuestion
        self.kind = kind
        askedPeriod = period
        loading = true
        loadProblem = nil
        announcement = nil
        note = nil
        award = nil
        rows = []
        alone = false
        shown = nil
        canGoBefore = false
        canGoCurrent = period != "current"
        defer {
            if number == newestQuestion {
                loading = false
            }
        }
        do {
            if let type = kind.type {
                let endpoint = Endpoint(.get, "/leagues", query: [QueryItem("type", type.rawValue), QueryItem("period", period)], as: League.self)
                let league = try await api.send(endpoint)
                guard number == newestQuestion else {
                    return
                }
                show(league, type: type, period: period)
            } else {
                let league = try await api.send(Endpoint(.get, "/leagues/xp", as: XpLeague.self))
                guard number == newestQuestion else {
                    return
                }
                show(league)
            }
        } catch {
            guard number == newestQuestion else {
                return
            }
            switch (error as? APIProblem)?.type {
            case "league_not_found":
                // No failure: there is no league for the user in this period.
                announcement = Phrase(.leaguesNotFound)
            case "plan_required":
                loadProblem = Phrase(.leaguesProblemPlanRequired)
            default:
                loadProblem = Problems.explain(error).message ?? Phrase(.problemUnexpected)
            }
        }
    }

    private func show(_ league: League, type: LeagueType, period: String) {
        announcement = dates(league.startsOn, league.endsOn)
        note = league.final ? nil : Phrase(period == "current" ? .leaguesRunning : .leaguesOverNotFinal)
        if league.final, let won = league.award {
            let rank = OrdinalWords.format(won.rank, language: app.language)
            award = won.xp > 0
                ? Phrase(.leaguesAward, .text(rank), .number(won.participants), .number(won.xp))
                : Phrase(.leaguesAwardNoXp, .text(rank), .number(won.participants))
        }
        // Turned into what the screen shows at once: of a friend in a running league no rank and no percentage is
        // kept, even when the server sent one (FR-COMP-08).
        rows = league.entries.map { row(of: $0, final: league.final) }
        alone = league.entries.count == 1 && league.entries[0].you
        shown = (type, league.startsOn)
        canGoBefore = true
    }

    private func show(_ league: XpLeague) {
        announcement = dates(league.startsOn, league.endsOn)
        note = Phrase(.leaguesXpNote)
        rows = league.entries.map { entry in
            StandingRow(
                userId: entry.user.userId,
                name: entry.you ? nil : entry.user.displayName,
                you: entry.you,
                rank: Phrase(.leaguesRank, .number(entry.rank)),
                facts: [],
                result: Phrase(.leaguesXp, .number(entry.xp))
            )
        }
        alone = league.entries.count == 1 && league.entries[0].you
    }

    private func row(of entry: LeagueEntry, final: Bool) -> StandingRow {
        // While the league runs, only the user's own entry has a rank and a percentage.
        let open = final || entry.you
        let rank = open ? entry.rank.map { Phrase(.leaguesRank, .number($0)) } : nil
        let percent = open ? entry.reductionPercent.map(Self.reduction) : nil
        var facts: [Phrase] = []
        if let counted = entry.countedDays {
            if let smokeFree = entry.smokeFreeDays {
                facts.append(Phrase(.leaguesSmokeFree, .number(smokeFree)))
            }
            if let checkIns = entry.checkIns {
                facts.append(Phrase(.leaguesCheckIns, .number(checkIns)))
            }
            facts.append(Phrase(.leaguesCounted, .number(counted)))
        }
        let result: Phrase
        if final {
            // A final league is made of stored results: without one there is no rank.
            result = entry.rank == nil ? Phrase(.leaguesNoDayCounted) : (percent ?? Phrase(.leaguesTooFewDays))
        } else if entry.you {
            result = percent ?? Phrase(.leaguesNoDayYet)
        } else {
            switch entry.standing {
            case "ahead": result = Phrase(.leaguesAhead)
            case "level": result = Phrase(.leaguesLevel)
            case "behind": result = Phrase(.leaguesBehind)
            default: result = Phrase(entry.countedDays == nil ? .leaguesNoDayYet : .leaguesNotCompared)
            }
        }
        return StandingRow(userId: entry.user.userId, name: entry.you ? nil : entry.user.displayName, you: entry.you, rank: rank, facts: facts, result: result)
    }

    private func dates(_ startsOn: String, _ endsOn: String) -> Phrase? {
        LocalDate.periodEnds(startsOn: startsOn, endsOn: endsOn, language: app.language).map {
            Phrase(.leaguesDates, .text($0.from), .text($0.to))
        }
    }

    /// "50 % less", "8 % more": never a minus sign.
    private static func reduction(_ percent: Int) -> Phrase {
        percent < 0 ? Phrase(.leaguesMore, .number(-percent)) : Phrase(.leaguesLess, .number(percent))
    }
}

/// A toggle of the leagues screen.
public enum LeagueKind: Hashable, Sendable, CaseIterable {
    case week
    case month
    case quarter
    case halfYear
    case xp

    /// `leagues.week` … `leagues.xpOfWeek`.
    public var labelKey: TextKey {
        switch self {
        case .week: .leaguesWeek
        case .month: .leaguesMonth
        case .quarter: .leaguesQuarter
        case .halfYear: .leaguesHalfYear
        case .xp: .leaguesXpOfWeek
        }
    }

    /// The `type` of a league of periods; `nil` for the XP of the week.
    var type: LeagueType? {
        switch self {
        case .week: .week
        case .month: .month
        case .quarter: .quarter
        case .halfYear: .halfYear
        case .xp: nil
        }
    }
}

/// A row of "Standings": what it says about one person, nothing more.
public struct StandingRow: Equatable, Sendable {
    /// For telling rows apart; never shown.
    public var userId: String
    /// The friend's name; `nil` for the user's own row (`leagues.you`).
    public var name: String?
    public var you: Bool
    /// `leagues.rank`; `nil` without one (and always for a friend while the league runs).
    public var rank: Phrase?
    /// Smoke-free days, check-ins, counted days.
    public var facts: [Phrase]
    /// The standing, the percentage, or the XP: what ends the row.
    public var result: Phrase?

    public init(userId: String, name: String?, you: Bool, rank: Phrase?, facts: [Phrase], result: Phrase?) {
        self.userId = userId
        self.name = name
        self.you = you
        self.rank = rank
        self.facts = facts
        self.result = result
    }
}

/// The keys of the league periods (HLD §4.9 "Periods"; web: `periods.ts`): `2026-W47` (ISO week, the year of the key
/// is the ISO year), `2026-11`, `2026-Q4`, `2026-H2`. By the date string alone, never the device's clock or zone.
public enum LeaguePeriod {
    /// The key of the period before the one that starts on `startsOn`: the period of the day before it
    /// (`before(.week, startsOn: "2027-01-04")` is `"2026-W53"`). `nil` when `startsOn` is no date.
    public static func before(_ type: LeagueType, startsOn: String) -> String? {
        guard let dayBefore = LocalDate.adding(-1, to: startsOn), let (year, month, day) = LocalDate.parts(dayBefore) else {
            return nil
        }
        switch type {
        case .week:
            // The ISO week of the day before: the week of its Thursday, in the year of that Thursday.
            let days = LocalDate.daysFromCivil(year, month, day)
            let weekday = ((days % 7) + 7 + 3) % 7 + 1 // Monday 1 … Sunday 7 (1970-01-01 was a Thursday)
            let thursday = days - (weekday - 1) + 3
            let (isoYear, _, _) = LocalDate.civil(fromDays: thursday)
            let week = (thursday - LocalDate.daysFromCivil(isoYear, 1, 1)) / 7 + 1
            return "\(LocalDate.padded(isoYear, 4))-W\(LocalDate.padded(week, 2))"
        case .month:
            return "\(LocalDate.padded(year, 4))-\(LocalDate.padded(month, 2))"
        case .quarter:
            return "\(LocalDate.padded(year, 4))-Q\((month - 1) / 3 + 1)"
        case .halfYear:
            return "\(LocalDate.padded(year, 4))-H\(month <= 6 ? 1 : 2)"
        }
    }
}

/// A rank as an ordinal in the language of the app (web: `ordinal` in `screens/leagues/words.ts` with the keys
/// `leagues.ordinalOne/Two/Few/Other`): English by the CLDR ordinal rules ("1st", "2nd", "3rd", "4th", "11th", "22nd"),
/// German "2.". Like `NumberWords`, text for a `%@` of a `Phrase` (the catalog cannot nest a phrase in a phrase), so the
/// web's ordinal keys are not in the catalog.
public enum OrdinalWords {
    public static func format(_ rank: Int, language: Language) -> String {
        switch language {
        case .de:
            return "\(rank)."
        case .en:
            // The CLDR ordinal rules of English: one (1, 21, 31, … not 11), two (2, 22, … not 12), few (3, 23, … not 13).
            let lastTwo = rank.magnitude % 100
            let last = rank.magnitude % 10
            let suffix: String
            switch (last, lastTwo) {
            case (1, let tens) where tens != 11: suffix = "st"
            case (2, let tens) where tens != 12: suffix = "nd"
            case (3, let tens) where tens != 13: suffix = "rd"
            default: suffix = "th"
            }
            return "\(rank)\(suffix)"
        }
    }
}
