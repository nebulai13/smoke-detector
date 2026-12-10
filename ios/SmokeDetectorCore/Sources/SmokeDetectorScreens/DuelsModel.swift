import Foundation
import Observation
import SmokeDetectorCore

/// The duels screen (slice 3; SRS FR-COMP-01 to FR-COMP-05, FR-COMP-08, FR-COMP-09, NFR-09; HLD §4.8, §6.2 "The duels
/// screen"; web: `web/src/app/useDuels.ts`, `web/src/screens/DuelsScreen.tsx`, `web/src/screens/duels/*`). The screen
/// of `Route.duels`. The view makes it when `AppModel.route` is `.duels`, for `app.account`, and calls `open()` once.
/// The tests in `DuelsTests` say exactly what it must do. NOT BUILT YET: the bodies below are placeholders.
///
/// Everything goes through `app.services.api(for: accountId)`; the duel id travels in the BODY of `/duels/show`,
/// `/duels/accept`, `/duels/decline` and `/duels/cancel`, the friend's id in the body of `POST /duels`, never in a path.
///
/// **Opening** (`open()`): loads `GET /duels` and `GET /friends` together and returns once both answered (or one
/// failed); `isLoaded` then. Only the newest load is shown. If they fail: `loadProblem` (`Problems.explain`) and
/// "Try again" (`tryAgain()`), no lists. Without a duel in any list: `isEmpty` ("No duel yet…", `duels.none`).
///
/// **The lists**, each in the server's order (newest first), each shown only when it has a duel:
/// - `incoming` (`proposed`, not the challenger): `title` `duels.incoming` (name, the period as `.key`), `detail`
///   `duels.answerUntil` with the day and month of `expiresAt` in the ACCOUNT's time zone (`Me.timeZone`, not the
///   device's).
/// - `outgoing` (`proposed`, the challenger): `title` `duels.outgoing`, `detail` the period (`DuelPeriod.nameKey`).
/// - `running` (`active`): `title` `duels.against`, `detail` the dates (`duels.dates`: the period, both ends by
///   `LocalDate.periodEnds`; the period alone while the duel has no dates), `standing` (`duels.ahead`, `duels.behind`,
///   `duels.level`; without one `duels.noDayYet` when no day of either side counts, else `duels.standingLater`),
///   `mine` (`duels.youLess`/`duels.youMore`: never a minus sign), `theirs` ONLY `duels.counted` with the friend's
///   counted days. Never a percentage of the friend, never the friend's smoke-free days or check-ins: the model does not
///   even keep them (`DuelsTests` looks at everything it holds).
/// - `finished` (every other status, but a challenge the user declined themself): `title` says what happened
///   (`duels.won`/`lost`/`draw`, their `…Anonymous` forms without an opponent, `duels.declinedByThem`,
///   `duels.expiredMine`/`expiredTheirs`, `duels.cancelled`, `duels.forfeited`), `detail` the dates as for a running
///   duel, and of a completed duel `mine`, `theirs` (`duels.theyLess`/`theyMore`) and `xp` (`duels.xp`, only above 0:
///   FR-COMP-03).
/// An opponent that is `null` is named `duels.formerFriend` (`DuelRow.name`).
///
/// **Challenging** (`opponents`, `opponentId`, `period`, `challenge()`): the friends by name; the one chosen, or the
/// first; one of `periods` (a week by default). `POST /duels`, then `duels.challenged` in `status` and the duels are
/// loaded again. Without friends `opponents` is empty (`duels.noFriends`, the way to the friends: `app.show(.friends)`).
///
/// **Answering**: `accept(duelId:)` (the answer replaces the duel; `duels.accepted` with the day and month of
/// `startsOn`, `duels.acceptedNoDate` without; the duels are loaded again), `decline(duelId:)`, `withdraw(duelId:)`
/// (`POST /duels/cancel`; 204: the duel leaves the lists at once; `duels.declined`, `duels.withdrawn`).
///
/// **Changes**, one at a time for the whole screen (`working`; `isBusy` while one is on its way, and every other change
/// does nothing). Refusals in `message`: `duel_exists`, `duel_limit_reached`, `friend_not_found`, `duel_not_open`,
/// `duel_not_found` (the duels are loaded again), `plan_required` (`duels.problem.planRequired`), every other error in
/// the words of `Problems.explain`.
///
/// **The days of a duel** (FR-COMP-09; `toggleDays(duelId:)`, a read outside the lane): `POST /duels/show`, then
/// `days[duelId]`, a table "The days of the duel with <name>" with the levels in words (`DuelDayLevel.nameKey`; an own
/// day that does not count yet `duels.stillOpen`, a day of the friend that is not final `duels.notFinal`); a second
/// call hides it. `loadingDays` while it is on its way.
///
/// The view's job (hand checks): the radio of the periods, the picker of the opponent, the table's headers, the focus
/// (after accept, decline and take back on the heading "New duel", after the days on their button), `%lld` grouped.
@MainActor
@Observable
public final class DuelsModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this screen. Never shown.
    @ObservationIgnored public let accountId: String

    public private(set) var isLoaded = false
    public private(set) var loadProblem: Phrase?
    /// "Challenges to you".
    public private(set) var incoming: [DuelRow] = []
    /// "Your challenges".
    public private(set) var outgoing: [DuelRow] = []
    /// "Running".
    public private(set) var running: [DuelRow] = []
    /// "Finished".
    public private(set) var finished: [DuelRow] = []
    /// Whom the user can challenge: the friends by name.
    public private(set) var opponents: [PersonRow] = []
    /// The friend chosen; `nil` (or one who is no friend any more) is the first of `opponents`.
    public var opponentId: String?
    /// The period chosen (a week by default).
    public var period: DuelPeriod = .week
    public private(set) var message: Phrase?
    public private(set) var status: Phrase?
    /// The change on its way; `nil` when none is.
    public private(set) var working: DuelsWork?
    /// The days shown, by duel id.
    public private(set) var days: [String: DuelDaysTable] = [:]
    /// The duel whose days are on their way.
    public private(set) var loadingDays: String?

    /// `nil` when no account is loaded.
    public init?(app: AppModel) {
        // NOT BUILT YET
        self.app = app
        accountId = ""
    }

    // MARK: - What the view shows

    /// No duel in any list: `duels.none`.
    public var isEmpty: Bool {
        false // NOT BUILT YET
    }

    /// A change is on its way: every other is disabled.
    public var isBusy: Bool {
        false // NOT BUILT YET
    }

    /// The four periods, in order.
    public var periods: [DuelPeriod] {
        [] // NOT BUILT YET
    }

    // MARK: - Actions

    public func open() async {
        // NOT BUILT YET
    }

    public func tryAgain() async {
        // NOT BUILT YET
    }

    /// "Challenge" the friend chosen for the period chosen.
    public func challenge() async {
        // NOT BUILT YET
    }

    public func accept(duelId: String) async {
        // NOT BUILT YET
    }

    public func decline(duelId: String) async {
        // NOT BUILT YET
    }

    /// "Take back" an own challenge (`POST /duels/cancel`).
    public func withdraw(duelId: String) async {
        // NOT BUILT YET
    }

    /// "Show the days" / hide them again.
    public func toggleDays(duelId: String) async {
        // NOT BUILT YET
    }
}

/// A duel in one of the four lists: what its entry says, nothing more.
public struct DuelRow: Equatable, Sendable {
    /// For the actions; never shown.
    public var duelId: String
    /// The opponent for the names of the buttons ("Accept the duel with <name>"): `.text(name)`, or
    /// `.key(.duelsFormerFriend)` when the opponent is not known any more.
    public var name: PhraseArgument
    /// The first line (see `DuelsModel`).
    public var title: Phrase
    /// The second line: the answer-until date, the period, or the dates.
    public var detail: Phrase?
    /// Of a running duel: who is ahead.
    public var standing: Phrase?
    /// The user's own reduction.
    public var mine: Phrase?
    /// Of a running duel the friend's counted days; of a decided one the friend's reduction.
    public var theirs: Phrase?
    /// "+N XP" of a decided duel, only above 0.
    public var xp: Phrase?
    /// Whether "Show the days" is offered (a running duel with an opponent, a decided one with an opponent).
    public var showsDays: Bool

    public init(duelId: String, name: PhraseArgument, title: Phrase, detail: Phrase?, standing: Phrase?, mine: Phrase?, theirs: Phrase?, xp: Phrase?, showsDays: Bool) {
        self.duelId = duelId
        self.name = name
        self.title = title
        self.detail = detail
        self.standing = standing
        self.mine = mine
        self.theirs = theirs
        self.xp = xp
        self.showsDays = showsDays
    }
}

/// The days of a duel (FR-COMP-09).
public struct DuelDaysTable: Equatable, Sendable {
    /// The opponent: the header of the third column and the table's name (`duels.daysTable`).
    public var name: PhraseArgument
    public var rows: [DuelDayRow]

    public init(name: PhraseArgument, rows: [DuelDayRow]) {
        self.name = name
        self.rows = rows
    }
}

/// A day of a duel: its number and two levels in words.
public struct DuelDayRow: Equatable, Sendable {
    public var day: Int
    public var mine: Phrase
    public var theirs: Phrase

    public init(day: Int, mine: Phrase, theirs: Phrase) {
        self.day = day
        self.mine = mine
        self.theirs = theirs
    }
}

/// The change of the duels screen on its way.
public enum DuelsWork: Equatable, Sendable {
    case load
    case challenge
    case accept(duelId: String)
    case decline(duelId: String)
    case withdraw(duelId: String)
}

extension DuelPeriod {
    /// `duels.period7` … `duels.period180`.
    public var nameKey: TextKey {
        .commonLoading // NOT BUILT YET
    }
}

extension DuelDayLevel {
    /// `duels.dayLevel.<level>`.
    public var nameKey: TextKey {
        .commonLoading // NOT BUILT YET
    }
}
