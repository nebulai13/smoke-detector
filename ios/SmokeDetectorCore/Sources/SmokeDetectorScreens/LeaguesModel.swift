import Foundation
import Observation
import SmokeDetectorCore

/// The leagues screen (slice 3; SRS FR-COMP-06 to FR-COMP-08, NFR-09; HLD §4.9, §6.2 "The leagues screen"; web:
/// `web/src/app/useLeague.ts`, `periods.ts`, `dates.ts`, `web/src/screens/LeaguesScreen.tsx`,
/// `web/src/screens/leagues/*`). The screen of `Route.leagues`. The view makes it when `AppModel.route` is `.leagues`,
/// for `app.account`, and calls `open()` once. The tests in `LeaguesTests` and `LeaguesAuditTests` say exactly what it
/// must do. NOT BUILT YET: the bodies below are placeholders.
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

    /// `nil` when no account is loaded.
    public init?(app: AppModel) {
        // NOT BUILT YET
        self.app = app
        accountId = ""
    }

    /// The toggles, in order.
    public var kinds: [LeagueKind] {
        [] // NOT BUILT YET
    }

    // MARK: - Actions

    /// Asks for the current week.
    public func open() async {
        // NOT BUILT YET
    }

    /// A toggle: the current period of a type, or the XP of the week.
    public func choose(_ kind: LeagueKind) async {
        // NOT BUILT YET
    }

    /// "The one before".
    public func before() async {
        // NOT BUILT YET
    }

    /// "The current one".
    public func current() async {
        // NOT BUILT YET
    }

    /// "Try again": the same question again.
    public func tryAgain() async {
        // NOT BUILT YET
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
        .commonLoading // NOT BUILT YET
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
        nil // NOT BUILT YET
    }
}

/// A rank as an ordinal in the language of the app (web: `ordinal` in `screens/leagues/words.ts` with the keys
/// `leagues.ordinalOne/Two/Few/Other`): English by the CLDR ordinal rules ("1st", "2nd", "3rd", "4th", "11th", "22nd"),
/// German "2.". Like `NumberWords`, text for a `%@` of a `Phrase` (the catalog cannot nest a phrase in a phrase), so the
/// web's ordinal keys are not in the catalog.
public enum OrdinalWords {
    public static func format(_ rank: Int, language: Language) -> String {
        "" // NOT BUILT YET
    }
}
