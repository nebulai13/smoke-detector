import Foundation
import Observation
import SmokeDetectorCore

/// The duels screen (slice 3; SRS FR-COMP-01 to FR-COMP-05, FR-COMP-08, FR-COMP-09, NFR-09; HLD §4.8, §6.2 "The duels
/// screen"; web: `web/src/app/useDuels.ts`, `web/src/screens/DuelsScreen.tsx`, `web/src/screens/duels/*`). The screen
/// of `Route.duels`. The view makes it when `AppModel.route` is `.duels`, for `app.account`, and calls `open()` once.
/// The tests in `DuelsTests` say exactly what it must do.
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

    /// The number of the newest load: only its answer is shown.
    @ObservationIgnored private var newestLoad = 0

    /// `nil` when no account is loaded.
    public init?(app: AppModel) {
        guard let account = app.account else {
            return nil
        }
        self.app = app
        accountId = account.id
    }

    // MARK: - What the view shows

    /// No duel in any list: `duels.none`.
    public var isEmpty: Bool {
        incoming.isEmpty && outgoing.isEmpty && running.isEmpty && finished.isEmpty
    }

    /// A change is on its way: every other is disabled.
    public var isBusy: Bool {
        working != nil
    }

    /// The four periods, in order.
    public var periods: [DuelPeriod] {
        DuelPeriod.allCases
    }

    // MARK: - Actions

    public func open() async {
        await load()
    }

    public func tryAgain() async {
        await load()
    }

    /// "Challenge" the friend chosen for the period chosen.
    public func challenge() async {
        guard !isBusy else {
            return
        }
        let chosen = opponents.first { $0.userId == opponentId } ?? opponents.first
        guard let chosen, begin(.challenge) else {
            return
        }
        defer { working = nil }
        do {
            _ = try await api.send(Endpoint(.post, "/duels", body: DuelProposal(opponentId: chosen.userId, periodDays: period.rawValue), as: Duel.self))
            status = Phrase(.duelsChallenged, .text(chosen.name))
            await load(asWork: false)
        } catch {
            await refused(error)
        }
    }

    public func accept(duelId: String) async {
        guard let row = incoming.first(where: { $0.duelId == duelId }), begin(.accept(duelId: duelId)) else {
            return
        }
        defer { working = nil }
        do {
            let accepted = try await api.send(Endpoint(.post, "/duels/accept", body: DuelReference(duelId: duelId), as: Duel.self))
            incoming.removeAll { $0.duelId == duelId }
            if let place = classify(accepted) {
                put(place)
            }
            if let startsOn = accepted.startsOn, let day = LocalDate.dayAndMonth(startsOn, language: app.language) {
                status = Phrase(.duelsAccepted, row.name, .text(day))
            } else {
                status = Phrase(.duelsAcceptedNoDate, row.name)
            }
            await load(asWork: false)
        } catch {
            await refused(error)
        }
    }

    public func decline(duelId: String) async {
        guard let row = incoming.first(where: { $0.duelId == duelId }), begin(.decline(duelId: duelId)) else {
            return
        }
        defer { working = nil }
        do {
            _ = try await api.send(Endpoint(.post, "/duels/decline", body: DuelReference(duelId: duelId), as: NoContent.self))
            incoming.removeAll { $0.duelId == duelId }
            status = Phrase(.duelsDeclined, row.name)
        } catch {
            await refused(error)
        }
    }

    /// "Take back" an own challenge (`POST /duels/cancel`).
    public func withdraw(duelId: String) async {
        guard let row = outgoing.first(where: { $0.duelId == duelId }), begin(.withdraw(duelId: duelId)) else {
            return
        }
        defer { working = nil }
        do {
            _ = try await api.send(Endpoint(.post, "/duels/cancel", body: DuelReference(duelId: duelId), as: NoContent.self))
            outgoing.removeAll { $0.duelId == duelId }
            status = Phrase(.duelsWithdrawn, row.name)
        } catch {
            await refused(error)
        }
    }

    /// "Show the days" / hide them again.
    public func toggleDays(duelId: String) async {
        if days[duelId] != nil {
            days[duelId] = nil
            return
        }
        guard loadingDays == nil, let row = (running + finished).first(where: { $0.duelId == duelId }), row.showsDays else {
            return
        }
        loadingDays = duelId
        defer { loadingDays = nil }
        do {
            let detail = try await api.send(Endpoint(.post, "/duels/show", body: DuelReference(duelId: duelId), as: DuelDetail.self))
            // The levels in words, and nothing else of the answer.
            days[duelId] = DuelDaysTable(name: row.name, rows: detail.days.map { day in
                DuelDayRow(
                    day: day.day,
                    mine: day.mine.flatMap(DuelDayLevel.init(rawValue:)).map { Phrase($0.nameKey) } ?? Phrase(.duelsStillOpen),
                    theirs: day.theirs.flatMap(DuelDayLevel.init(rawValue:)).map { Phrase($0.nameKey) } ?? Phrase(.duelsNotFinal)
                )
            })
        } catch {
            message = Problems.explain(error).message ?? Phrase(.problemUnexpected)
        }
    }

    // MARK: - Inside

    private enum Place {
        case incoming(DuelRow)
        case outgoing(DuelRow)
        case running(DuelRow)
        case finished(DuelRow)
    }

    private var api: API {
        app.services.api(for: accountId)
    }

    private func begin(_ work: DuelsWork) -> Bool {
        guard working == nil else {
            return false
        }
        working = work
        message = nil
        status = nil
        return true
    }

    private func put(_ place: Place) {
        switch place {
        case let .incoming(row): incoming.append(row)
        case let .outgoing(row): outgoing.append(row)
        case let .running(row): running.append(row)
        case let .finished(row): finished.append(row)
        }
    }

    /// Loads the duels and the friends together; only the newest load is shown.
    private func load(asWork: Bool = true) async {
        newestLoad += 1
        let number = newestLoad
        let started = asWork && working == nil
        if started {
            working = .load
        }
        defer {
            if started, working == .load {
                working = nil
            }
        }
        let api = self.api
        do {
            async let duelList = api.send(Endpoint(.get, "/duels", as: DuelList.self))
            async let friendList = api.send(Endpoint(.get, "/friends", as: FriendOverview.self))
            let (list, overview) = try await (duelList, friendList)
            guard number == newestLoad else {
                return
            }
            // Turned into what the screen shows at once: nothing else of the other side is kept.
            incoming = []
            outgoing = []
            running = []
            finished = []
            for duel in list.duels {
                if let place = classify(duel) {
                    put(place)
                }
            }
            opponents = overview.friends
                .map { PersonRow(userId: $0.user.userId, name: $0.user.displayName, line: nil) }
                .sorted { $0.name.compare($1.name, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedAscending }
            loadProblem = nil
            isLoaded = true
        } catch {
            guard number == newestLoad else {
                return
            }
            if !isLoaded {
                loadProblem = Problems.explain(error).message ?? Phrase(.problemUnexpected)
            }
        }
    }

    /// Where a duel is listed and what its entry says; `nil` for what is nothing to list (a challenge the user
    /// declined themself, a period this version does not know).
    private func classify(_ duel: Duel) -> Place? {
        guard let period = DuelPeriod(rawValue: duel.periodDays) else {
            return nil
        }
        let known = duel.opponent?.displayName
        let name: PhraseArgument = known.map { .text($0) } ?? .key(.duelsFormerFriend)
        let dates: Phrase = {
            guard let startsOn = duel.startsOn, let endsOn = duel.endsOn,
                  let ends = LocalDate.periodEnds(startsOn: startsOn, endsOn: endsOn, language: app.language)
            else {
                return Phrase(period.nameKey)
            }
            return Phrase(.duelsDates, .key(period.nameKey), .text(ends.from), .text(ends.to))
        }()
        func row(title: Phrase, detail: Phrase?, standing: Phrase? = nil, mine: Phrase? = nil, theirs: Phrase? = nil, xp: Phrase? = nil, showsDays: Bool = false) -> DuelRow {
            DuelRow(duelId: duel.id, name: name, title: title, detail: detail, standing: standing, mine: mine, theirs: theirs, xp: xp, showsDays: showsDays)
        }
        let own = duel.mine?.reductionPercent.map(Self.ownReduction)
        switch duel.status {
        case "proposed":
            if duel.challenger {
                return .outgoing(row(title: Phrase(.duelsOutgoing, name), detail: Phrase(period.nameKey)))
            }
            let zone = app.account?.timeZone ?? "UTC"
            let until = LocalDate.dayAndMonth(at: duel.expiresAt, timeZone: zone, language: app.language)
            return .incoming(row(
                title: Phrase(.duelsIncoming, name, .key(period.nameKey)),
                detail: until.map { Phrase(.duelsAnswerUntil, .text($0)) }
            ))
        case "active":
            // Of the friend only the counted days: never a percentage, smoke-free days or check-ins (FR-COMP-08).
            let theirs = duel.theirs.map { Phrase(.duelsCounted, name, .number($0.countedDays)) }
            let standing: Phrase
            switch duel.standing {
            case "ahead": standing = Phrase(.duelsAhead)
            case "behind": standing = Phrase(.duelsBehind, name)
            case "level": standing = Phrase(.duelsLevel)
            default:
                let counted = (duel.mine?.countedDays ?? 0) + (duel.theirs?.countedDays ?? 0)
                standing = Phrase(counted == 0 ? .duelsNoDayYet : .duelsStandingLater)
            }
            return .running(row(title: Phrase(.duelsAgainst, name), detail: dates, standing: standing, mine: own, theirs: theirs, showsDays: duel.opponent != nil))
        default:
            if duel.status == "declined", !duel.challenger {
                // What the user declined themself is nothing to list.
                return nil
            }
            let decided = duel.status == "completed"
            let theirs: Phrase? = decided ? duel.theirs?.reductionPercent.flatMap { percent in
                known.map { Self.theirReduction(.text($0), percent) }
            } : nil
            let xp: Phrase? = decided ? duel.xp.flatMap { $0 > 0 ? Phrase(.duelsXp, .number($0)) : nil } : nil
            return .finished(row(
                title: Self.ending(duel, name: known),
                detail: dates,
                mine: decided ? own : nil,
                theirs: theirs,
                xp: xp,
                showsDays: decided && known != nil
            ))
        }
    }

    /// What happened to a duel that is over, with the name when it is known.
    private static func ending(_ duel: Duel, name: String?) -> Phrase {
        let named = name.map { PhraseArgument.text($0) }
        switch duel.status {
        case "completed":
            switch duel.outcome {
            case "won": return named.map { Phrase(.duelsWon, $0) } ?? Phrase(.duelsWonAnonymous)
            case "lost": return named.map { Phrase(.duelsLost, $0) } ?? Phrase(.duelsLostAnonymous)
            default: return named.map { Phrase(.duelsDraw, $0) } ?? Phrase(.duelsDrawAnonymous)
            }
        case "declined":
            return named.map { Phrase(.duelsDeclinedByThem, $0) } ?? Phrase(.duelsDeclinedAnonymous)
        case "expired":
            if duel.challenger {
                return named.map { Phrase(.duelsExpiredMine, $0) } ?? Phrase(.duelsExpiredMineAnonymous)
            }
            return named.map { Phrase(.duelsExpiredTheirs, $0) } ?? Phrase(.duelsExpiredTheirsAnonymous)
        case "cancelled":
            return Phrase(.duelsCancelled)
        default:
            return Phrase(.duelsForfeited)
        }
    }

    /// "You: 40 % less", "You: 12 % more": never a minus sign.
    private static func ownReduction(_ percent: Int) -> Phrase {
        percent < 0 ? Phrase(.duelsYouMore, .number(-percent)) : Phrase(.duelsYouLess, .number(percent))
    }

    /// "Bob: 30 % less", of a decided duel only.
    private static func theirReduction(_ name: PhraseArgument, _ percent: Int) -> Phrase {
        percent < 0 ? Phrase(.duelsTheyMore, name, .number(-percent)) : Phrase(.duelsTheyLess, name, .number(percent))
    }

    /// A refusal in the words of the app; those that say the lists are out of date load them again.
    private func refused(_ error: any Error) async {
        let words: TextKey?
        switch (error as? APIProblem)?.type {
        case "duel_exists": words = .duelsProblemExists
        case "duel_limit_reached": words = .duelsProblemLimit
        case "friend_not_found": words = .duelsProblemNotFriends
        case "duel_not_open": words = .duelsProblemNotOpen
        case "duel_not_found": words = .duelsProblemNotFound
        case "plan_required":
            message = Phrase(.duelsProblemPlanRequired)
            return
        default: words = nil
        }
        guard let words else {
            message = Problems.explain(error).message ?? Phrase(.problemUnexpected)
            return
        }
        message = Phrase(words)
        await load(asWork: false)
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
        switch self {
        case .week: .duelsPeriod7
        case .month: .duelsPeriod30
        case .quarter: .duelsPeriod90
        case .halfYear: .duelsPeriod180
        }
    }
}

extension DuelDayLevel {
    /// `duels.dayLevel.<level>`.
    public var nameKey: TextKey {
        switch self {
        case .smokeFree: .duelsDayLevelSmokeFree
        case .wellUnder: .duelsDayLevelWellUnder
        case .under: .duelsDayLevelUnder
        case .notUnder: .duelsDayLevelNotUnder
        }
    }
}
