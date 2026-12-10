import Foundation
import Observation
import SmokeDetectorCore

/// The dashboard (slice 2; SRS FR-LOG-01 to FR-LOG-07, FR-GAME-06, FR-SOC-03, NFR-03, NFR-09; HLD §6.2 "The
/// dashboard: counting", "The check-in", "Nudges on the dashboard", "The progress", "Logging out with logs waiting";
/// web: `web/src/app/useToday.ts`, `web/src/screens/DashboardScreen.tsx`, `web/src/screens/dashboard/*`). The screen of
/// `Route.home`. The view makes it when `AppModel.route` is `.home`, for `app.account` (a new one for every visit and for
/// every account), calls `open()` once, feeds it the app's events (`handle(_:)`, `dayMayHaveChanged()`) and calls
/// `close()` when it goes away. The tests in `DashboardTests`, `DashboardAuditTests`, `StreakHintTests`,
/// `DashboardNudgesTests` and `DashboardNativeTests` say exactly what it must do.
///
/// Everything of this account goes through `app.services.api(for: accountId)` and `app.services.logbook(for:
/// accountId)`: never with another account's token. Logging works without a connection; everything else needs the
/// server.
///
/// **Opening** (`open()`): asks `GET /me/dashboard`, `GET /nudges` and the rejections kept in the logbook, and sends
/// the outbox once (the logs of the offline start, of a visit before: NFR-03). Once today's date is known it asks
/// `GET /days?from=<today−2>&to=<today−1>`, worked out from the server's date string (`LocalDate`), never from the
/// device's clock; asked again only when the server's today becomes another date. `open()` returns once all of that
/// has been answered (or has failed). `AppModel` also sends the account's logbook when it opens `.home` (slice 1; its
/// tests rely on it): the logbook makes overlapping syncs one run, and the count shown must include the logs that
/// waited when the dashboard opened, whoever sent them.
/// - The dashboard fails: `loadProblem` says why (`Problems.swift`) and "Try again" (`tryAgain()`) is offered; the
///   heading and the log buttons stay, the check-in does not (`canCheckIn` false), and no nudge is shown. A load that
///   fails after the dashboard was shown once in this visit changes nothing. `409 plan_required`: `app.planIsMissing()`
///   (the onboarding, no problem shown).
/// - The nudges or the earlier days fail: nothing is said (a hint; the dashboard works without them).
///
/// **Counting** (FR-LOG-01, -02, -05, -06): `today` is the server's day with the logs of this visit that the server
/// has not counted yet on top (optimistic). A log counts at once, before anything is sent; then the outbox is sent.
/// When a sync has emptied the outbox, every log written before it is in the server's count, and the day of its answer
/// is shown. A sync that refused logs, or brought nothing about today, or found the outbox emptied by somebody else
/// (the account gate, a visit before), makes the dashboard be asked again. An answer of the dashboard never replaces a
/// day that a newer answer (of a sync or a check-in) brought meanwhile.
/// - `count`: `dashboard.count` (`3 of 5`); `countWords`: `dashboard.left` (what is left), `dashboard.atLimit`,
///   `dashboard.smokeFree` (a limit of 0, nothing smoked), `dashboard.over` (neutral, never an alarm: `message` stays
///   `nil`).
/// - `waiting`: `dashboard.waiting` with the items in the outbox, once a sync could not send them (not in the moment
///   before the first try); `nil` when nothing waits. Waiting is nothing the user did wrong: no `message`.
///
/// **Logging**: `log()` logs one of `product` (the big "+1": the product this account logged last on this device,
/// `LastProductStore`, else the plan's `defaultProduct`, else cigarette). "Something else" (`toggleProducts()`) opens
/// the list of every other product of the contract (`productChoices`, in the contract's order); `log(_:)` logs the one
/// chosen, closes the list, makes it the big button's product and remembers it for this account. `closeProducts()`
/// closes the list without logging (the web's Escape). A logbook that cannot be opened or refuses the log: the log is
/// not counted and `message` is `dashboard.notKept`. While a logout is under way nothing is logged (`canLog` false).
///
/// **Undo** (FR-LOG-03): `canUndo` while the last log of this visit can be taken back (one log, one undo; never one
/// the server refused). `undo()` removes it from the logbook (a log a sync already tried to send gets a deletion: the
/// request may have arrived) and sends.
///
/// **Refused logs** (FR-LOG-07): `notes`, one per rejection kept in the logbook (so they survive a restart), with the
/// words of its reason (`rejection.<reason>`; a reason this version does not know: `rejection.unknown`), each until
/// `dismiss(id:)`.
///
/// **The check-in** (FR-LOG-04): `checkIn()` checks today in, `checkIn(date:)` an earlier day of `openDayRows`. First
/// the outbox is sent; if something still waits: `message` `problem.noConnection`, and nothing is asked. Then `POST
/// /days/{date}/check-in`: its day (when it is today's) and its progress are shown, the day leaves `openDays` once it
/// is checked in, and `celebration` holds the events in the order of the answer (`events`, a type this version does
/// not know is left out, for the view's sounds, haptics and animation: BRAND.md) and their words (`lines`). When a
/// check-in of an earlier day answers without `streak_extended` and a later day is still open and not checked in,
/// `lines` ends with `dashboard.streakEndedYesterday` (that day is the day before the server's today) or
/// `dashboard.streakEndedOn` with its day and month (FR-GAME-06). `checkingIn` while it is on its way. Refusals:
/// `day_finalized`: `dashboard.dayClosed`, the day leaves `openDays` and the dashboard is asked again;
/// `day_in_future`, `day_before_start`: `dashboard.cannotCheckIn`; `plan_required`: `app.planIsMissing()`; anything
/// else: the words of `Problems.swift`. `isCheckedIn`: today is checked in (`dashboard.checkedIn` instead of the
/// button); logging stays possible.
///
/// **Earlier days**: `openDays` are the days of `GET /days` that are `provisional`, not checked in and not today;
/// `openDayRows` says each: the day before the server's today as "yesterday" (`dashboard.openYesterday`,
/// `dashboard.checkInYesterday`), any other by its day and month in `app.language` (`dashboard.openDay`,
/// `dashboard.checkInDay`).
///
/// **Nudges** (FR-SOC-03): `nudges` says who nudged the user today (`dashboard.nudgedBy`), the first one first, as the
/// server sends them; nothing once today is checked in, whatever an answer said, and nothing while `loadProblem` is
/// there. A nudge belongs to the day it was asked for: when the server's today becomes another date the nudges are
/// dropped at once and asked again (a failure then shows none rather than yesterday's).
///
/// **The progress** (FR-GAME-06): `progress` as the server has it (dashboard, check-in); `checkInStreak` and
/// `underLimitStreak` are `progress.days` with the current streak. The view shows freezes, level and XP with
/// `NumberWords`, the bar from `progress.level`, and `progress.provisional` while `progress.provisional`.
///
/// **Events of the app** (the web's `online` and `visibilitychange`): `handle(.connectionRestored)` sends the outbox;
/// `handle(.becameActive)` sends the outbox and asks the dashboard and the nudges again (another device may have
/// logged, a friend may have nudged); `.enteredBackground` does nothing. `dayMayHaveChanged()` (the app's
/// `significantTimeChangeNotification`: the device's midnight, a change of the zone or the clock) asks the dashboard
/// again, so that a dashboard left open over midnight shows the server's new today; the device's clock decides nothing.
/// After `close()` (or a logout) nothing is sent or asked any more.
///
/// **Logging out** (NFR-03): `logOut()` first tries to send what waits. If something still waits, `logoutQuestion` is
/// `logout.lost` with the number (the view: an alert "Log out anyway?" with "Stay logged in", the safe answer that
/// dismissing it gives too, and "Log out anyway"), and nothing else happens. `stayLoggedIn()` closes the question;
/// the logs keep waiting and go out with the next trigger. `logOutAnyway()`, or `logOut()` with nothing waiting,
/// forgets the product of this account (`LastProductStore.forget`) and then `app.logOut()` (which empties the
/// logbook, forgets what the device keeps for the account and ends the session). `loggingOut` from then on. A logbook
/// that cannot be opened does not stop a logout (nothing waits in it).
///
/// The view's job (hand checks, `ios/README.md`): the words of `TextKey`, the count announced as a whole when it
/// changes (one element), the focus back on the big button after a product is chosen and after "Undo" disappears,
/// the question as an alert whose cancel button is "Stay logged in", the celebration's sound and haptics.
@MainActor
@Observable
public final class DashboardModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this dashboard: the one loaded when it was made. Never shown.
    @ObservationIgnored public let accountId: String
    @ObservationIgnored let products: any LastProductStore

    /// Today as the server has it, with the logs of this visit it has not counted yet on top; `nil` until known.
    public private(set) var today: Day?
    public private(set) var progress: GameProgress?
    /// The dashboard could not be loaded (and was not loaded before in this visit): why. "Try again" is offered.
    public private(set) var loadProblem: Phrase?
    /// Items in the outbox, as counted after the last sync.
    public private(set) var pending = 0
    /// The rejections kept in the logbook, in the order they were kept.
    public private(set) var rejections: [Rejected] = []
    /// The earlier days (of the two before today) that are open and not checked in.
    public private(set) var openDays: [Day] = []
    /// Who nudged the user today, the first one first; empty once today is checked in.
    public private(set) var nudgedBy: [PublicUser] = []
    /// Whether "Undo" is offered.
    public private(set) var canUndo = false
    /// The product of the big "+1".
    public private(set) var product: ProductType
    /// Whether the list "Something else" is open.
    public private(set) var productListOpen = false
    /// What went wrong at the last action (an alert); `nil` when nothing did.
    public private(set) var message: Phrase?
    /// What the last check-in gave; `nil` before one.
    public private(set) var celebration: Celebration?
    /// A check-in is on its way ("Done for today" and the buttons of the earlier days are busy).
    public private(set) var checkingIn = false
    /// A logout is under way: nothing is logged any more.
    public private(set) var loggingOut = false
    /// The question "Log out anyway?": `logout.lost` with the number of logs that would be lost; `nil` when it is not
    /// asked.
    public private(set) var logoutQuestion: Phrase?

    /// `nil` when no account is loaded (`app.account`): the dashboard is the screen of an account.
    public init?(app: AppModel, products: any LastProductStore) {
        // NOT BUILT YET: the account of `app.account`, the product (`products`, the plan's, cigarette).
        self.app = app
        self.products = products
        accountId = ""
        product = .other
    }

    // MARK: - What the view shows

    /// `dashboard.count`: the count of today and the limit; `nil` until today is known.
    public var count: Phrase? {
        nil // NOT BUILT YET
    }

    /// What is left, or that the limit is reached, or over (neutral), or smoke-free (a limit of 0); `nil` until today is
    /// known.
    public var countWords: Phrase? {
        nil // NOT BUILT YET
    }

    /// `dashboard.waiting` with the number of items that wait; `nil` when none.
    public var waiting: Phrase? {
        nil // NOT BUILT YET
    }

    /// `dashboard.log` with the name of `product`.
    public var logButton: Phrase {
        Phrase(.dashboardLog) // NOT BUILT YET
    }

    /// While the list is open: every product of the contract but `product`, in the contract's order; empty otherwise.
    public var productChoices: [ProductType] {
        [] // NOT BUILT YET
    }

    /// Whether the log buttons work (not while a logout is under way).
    public var canLog: Bool {
        false // NOT BUILT YET
    }

    /// Whether "Done for today" is offered: today is known, not checked in, and the dashboard is loaded.
    public var canCheckIn: Bool {
        false // NOT BUILT YET
    }

    /// Whether today is checked in (`dashboard.checkedIn` instead of the button).
    public var isCheckedIn: Bool {
        false // NOT BUILT YET
    }

    /// "Still open": one row per day of `openDays`.
    public var openDayRows: [OpenDayRow] {
        [] // NOT BUILT YET
    }

    /// `dashboard.nudgedBy` per friend of `nudgedBy`, in order; empty when there is nothing to show.
    public var nudges: [Phrase] {
        [] // NOT BUILT YET
    }

    /// The refused logs with the words of their reason.
    public var notes: [RejectionNote] {
        [] // NOT BUILT YET
    }

    /// `progress.days` with the current check-in streak; `nil` without progress.
    public var checkInStreak: Phrase? {
        nil // NOT BUILT YET
    }

    /// `progress.days` with the current under-limit streak; `nil` without progress.
    public var underLimitStreak: Phrase? {
        nil // NOT BUILT YET
    }

    // MARK: - Actions

    public func open() async {
        // NOT BUILT YET
    }

    /// Stops listening and sending (the view went away).
    public func close() {
        // NOT BUILT YET
    }

    public func handle(_ event: AppEvent) async {
        // NOT BUILT YET
    }

    /// The device's day may have changed (midnight, another zone, the clock set): the dashboard is asked again.
    public func dayMayHaveChanged() async {
        // NOT BUILT YET
    }

    /// "Try again" after the dashboard could not be loaded: sends what waits first, then asks for the dashboard.
    public func tryAgain() async {
        // NOT BUILT YET
    }

    /// The big "+1".
    public func log() async {
        // NOT BUILT YET
    }

    /// A product of the list "Something else".
    public func log(_ chosen: ProductType) async {
        // NOT BUILT YET
    }

    public func toggleProducts() {
        // NOT BUILT YET
    }

    public func closeProducts() {
        // NOT BUILT YET
    }

    public func undo() async {
        // NOT BUILT YET
    }

    /// "OK" at a refused log.
    public func dismiss(id: String) async {
        // NOT BUILT YET
    }

    /// "Done for today".
    public func checkIn() async {
        // NOT BUILT YET
    }

    /// "Check in yesterday" / "Check in 30 November".
    public func checkIn(date: String) async {
        // NOT BUILT YET
    }

    public func logOut() async {
        // NOT BUILT YET
    }

    /// "Stay logged in" (also when the question is dismissed).
    public func stayLoggedIn() {
        // NOT BUILT YET
    }

    public func logOutAnyway() async {
        // NOT BUILT YET
    }
}

/// What a check-in gave (FR-LOG-04, FR-GAME-06): the status "Checked in" (`dashboard.celebration`).
public struct Celebration: Equatable, Sendable {
    /// The day checked in.
    public var date: String
    /// The events this version knows, in the order of the answer: for the view's sounds, haptics and animation.
    public var events: [DayEventType]
    /// The words, one line per event of `events`, and at the end, when it applies, the hint that a later open day has
    /// ended the streak.
    public var lines: [Phrase]

    public init(date: String, events: [DayEventType], lines: [Phrase]) {
        self.date = date
        self.events = events
        self.lines = lines
    }
}

/// A day of "Still open".
public struct OpenDayRow: Equatable, Sendable {
    public var date: String
    /// `dashboard.openYesterday` or `dashboard.openDay`.
    public var label: Phrase
    /// `dashboard.checkInYesterday` or `dashboard.checkInDay`.
    public var button: Phrase

    public init(date: String, label: Phrase, button: Phrase) {
        self.date = date
        self.label = label
        self.button = button
    }
}

/// A refused log, until it is dismissed.
public struct RejectionNote: Equatable, Sendable {
    /// The id of the rejection (`dismiss(id:)`).
    public var id: String
    public var text: Phrase

    public init(id: String, text: Phrase) {
        self.id = id
        self.text = text
    }
}
