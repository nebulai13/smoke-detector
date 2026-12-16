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

    // MARK: What the shown values are made of (the web's `useToday`)

    /// The server's day, without the logs of this visit on top.
    @ObservationIgnored private var server: Day?
    /// Raised with every day taken over, so that an older answer does not replace a newer one.
    @ObservationIgnored private var stamp = 0
    @ObservationIgnored private var loadedOnce = false
    /// `false` after `close()` or once a logout began: nothing is sent or asked any more.
    @ObservationIgnored private var alive = true
    /// Changes of the count the server's day does not hold yet, by key. `written`: it is in the outbox (or gone from
    /// it).
    @ObservationIgnored private var unsettled: [String: (delta: Int, written: Bool)] = [:]
    @ObservationIgnored private var nextKey = 0
    /// The log of this visit that "Undo" takes back.
    @ObservationIgnored private var lastLog: (key: String, id: String, count: Int)?
    /// The sync on its way, and the one that follows it for whoever asks meanwhile (what they wrote may have missed it).
    @ObservationIgnored private var syncing: (id: Int, task: Task<Void, any Error>)?
    @ObservationIgnored private var queued: Task<Void, any Error>?
    @ObservationIgnored private var lastSyncId = 0
    /// The days of `GET /days`, unfiltered, and the server's today they were asked for.
    @ObservationIgnored private var earlier: [Day] = []
    @ObservationIgnored private var earlierFor: String?
    /// Who nudged, as the last answer said, and the number of the newest question (only its answer is shown).
    @ObservationIgnored private var nudgeAnswer: [PublicUser] = []
    @ObservationIgnored private var nudgesAsked = 0
    /// "Log out" is trying to send what waits.
    private var leaving = false
    /// How many items waited when `open()` began, before anything was sent or asked: taken over by the next run of the
    /// sync as items that waited before it (see `runSync()`).
    @ObservationIgnored private var waitedAtOpen = 0
    /// The keys of `unsettled` in the order they were written to the outbox (the order the server gets them in): a
    /// sync that sent some batches and not all settles the first of them (B9).
    @ObservationIgnored private var writtenOrder: [String] = []
    /// The last request for the earlier days failed: the next reload asks again (B1).
    @ObservationIgnored private var earlierFailed = false
    /// The id in the outbox of each written key of `unsettled`: the log's id (a log), or the id of the log it takes back
    /// (an "Undo").
    @ObservationIgnored private var outboxIds: [String: String] = [:]
    /// A sync did not end cleanly (it threw, perhaps after batches the server took, G7a): what the server holds of this
    /// visit's logs is not known from the order. The next dashboard answer settles it without the order: its count, and
    /// on top only the changes whose entry is still in the outbox.
    @ObservationIgnored private var syncBroke = false

    /// How often one sync goes round again while the outbox empties.
    private static let maxRounds = 10

    /// `nil` when no account is loaded (`app.account`): the dashboard is the screen of an account.
    public init?(app: AppModel, products: any LastProductStore) {
        guard let account = app.account else {
            return nil
        }
        self.app = app
        self.products = products
        accountId = account.id
        product = products.lastProduct(of: account.id) ?? account.plan?.defaultProduct ?? .cigarette
    }

    // MARK: - What the view shows

    /// `dashboard.count`: the count of today and the limit; `nil` until today is known.
    public var count: Phrase? {
        today.map { Phrase(.dashboardCount, .number($0.count), .number($0.limit)) }
    }

    /// What is left, or that the limit is reached, or over (neutral), or smoke-free (a limit of 0); `nil` until today is
    /// known.
    public var countWords: Phrase? {
        guard let today else {
            return nil
        }
        if today.count > today.limit {
            return Phrase(.dashboardOver)
        }
        if today.count < today.limit {
            return Phrase(.dashboardLeft, .number(today.limit - today.count))
        }
        return Phrase(today.limit == 0 ? .dashboardSmokeFree : .dashboardAtLimit)
    }

    /// `dashboard.waiting` with the number of items that wait; `nil` when none.
    public var waiting: Phrase? {
        pending > 0 ? Phrase(.dashboardWaiting, .number(pending)) : nil
    }

    /// `dashboard.log` with the name of `product`.
    public var logButton: Phrase {
        Phrase(.dashboardLog, .key(product.nameKey))
    }

    /// While the list is open: every product of the contract but `product`, in the contract's order; empty otherwise.
    public var productChoices: [ProductType] {
        productListOpen ? ProductType.allCases.filter { $0 != product } : []
    }

    /// Whether the log buttons work (not while a logout is under way).
    public var canLog: Bool {
        !loggingOut && !leaving
    }

    /// Whether "Done for today" is offered: today is known, not checked in, and the dashboard is loaded.
    public var canCheckIn: Bool {
        guard let today, loadProblem == nil else {
            return false
        }
        return !today.checkedIn
    }

    /// Whether today is checked in (`dashboard.checkedIn` instead of the button).
    public var isCheckedIn: Bool {
        today?.checkedIn == true
    }

    /// "Still open": one row per day of `openDays`.
    public var openDayRows: [OpenDayRow] {
        let yesterday = today.flatMap { LocalDate.adding(-1, to: $0.date) }
        return openDays.map { day in
            if day.date == yesterday {
                return OpenDayRow(date: day.date, label: Phrase(.dashboardOpenYesterday, .number(day.count), .number(day.limit)), button: Phrase(.dashboardCheckInYesterday))
            }
            let name = LocalDate.dayAndMonth(day.date, language: app.language) ?? day.date
            return OpenDayRow(
                date: day.date,
                label: Phrase(.dashboardOpenDay, .text(name), .number(day.count), .number(day.limit)),
                button: Phrase(.dashboardCheckInDay, .text(name))
            )
        }
    }

    /// `dashboard.nudgedBy` per friend of `nudgedBy`, in order; empty when there is nothing to show.
    public var nudges: [Phrase] {
        nudgedBy.map { Phrase(.dashboardNudgedBy, .text($0.displayName)) }
    }

    /// The refused logs with the words of their reason.
    public var notes: [RejectionNote] {
        rejections.map { RejectionNote(id: $0.id, text: Phrase(Self.words(of: $0.reason))) }
    }

    /// `progress.days` with the current check-in streak; `nil` without progress.
    public var checkInStreak: Phrase? {
        progress.map { Phrase(.progressDays, .number($0.checkInStreak.current)) }
    }

    /// `progress.days` with the current under-limit streak; `nil` without progress.
    public var underLimitStreak: Phrase? {
        progress.map { Phrase(.progressDays, .number($0.underLimitStreak.current)) }
    }

    // MARK: - Actions

    public func open() async {
        alive = true
        // Counted before the dashboard is asked for. The account gate may be sending these very logs already: should
        // its sync empty the outbox after the dashboard was answered but before this visit's sync looks, that sync
        // must still know that logs waited, and ask for the dashboard again (the answer may not count them).
        waitedAtOpen = (try? await logbook().pending()) ?? 0
        // Logs that waited on this device and could not be read are lost: said once (A5). (The app's log line about it
        // is written where the store moved the file aside: `LogbookFiles`.)
        if let book = try? logbook(), await book.takeLossNotice() {
            storageNotice = Phrase(.dashboardLogsLost)
        }
        async let dashboard: Void = loadDashboard()
        async let nudged: Void = loadNudges()
        async let refused: Void = loadRejections()
        // The logs that waited (of the offline start, of a visit before) go out now (NFR-03).
        async let sent: Void = quietSync()
        _ = await (dashboard, nudged, refused, sent)
    }

    /// Stops listening and sending (the view went away).
    public func close() {
        alive = false
    }

    public func handle(_ event: AppEvent) async {
        guard alive else {
            return
        }
        switch event {
        case .connectionRestored:
            await quietSync()
        case .becameActive:
            // Another device may have logged meanwhile, or a friend nudged.
            async let sent: Void = quietSync()
            async let dashboard: Void = loadDashboard()
            async let nudged: Void = loadNudges()
            _ = await (sent, dashboard, nudged)
            await askEarlierAgainIfItFailed()
        case .enteredBackground:
            return
        }
    }

    /// The device's day may have changed (midnight, another zone, the clock set): the dashboard is asked again.
    public func dayMayHaveChanged() async {
        guard alive else {
            return
        }
        await loadDashboard()
    }

    /// "Try again" after the dashboard could not be loaded: sends what waits first, then asks for the dashboard.
    public func tryAgain() async {
        guard alive else {
            return
        }
        loadProblem = nil
        recount()
        // What waits goes first: the day its answer brings is not replaced by the dashboard asked after it.
        let since = stamp
        await quietSync()
        await loadDashboard(since: since)
        await askEarlierAgainIfItFailed()
    }

    /// The earlier days are asked again at a reload when their last request failed (B1).
    private func askEarlierAgainIfItFailed() async {
        guard alive, earlierFailed, let date = earlierFor else {
            return
        }
        await loadEarlier(for: date)
    }

    /// How many logs of this visit the device has kept: it grows as soon as a log is in the logbook, before anything is
    /// sent. The view plays the "+1 saved" haptic when it changes.
    public private(set) var keptLogs = 0

    /// The big "+1".
    public func log() async {
        await log(product: product)
    }

    /// A product of the list "Something else".
    public func log(_ chosen: ProductType) async {
        productListOpen = false
        await log(product: chosen)
    }

    public func toggleProducts() {
        productListOpen.toggle()
    }

    public func closeProducts() {
        productListOpen = false
    }

    public func undo() async {
        guard let last = lastLog else {
            return
        }
        lastLog = nil
        canUndo = false
        message = nil
        // Not counted by the server yet: only this visit's +1 goes. Counted already: one less on top of its count.
        var undoKey: String?
        if unsettled[last.key] != nil {
            unsettled[last.key] = nil
        } else {
            undoKey = "undo-\(last.key)"
            unsettled[undoKey!] = (-last.count, false)
        }
        recount()
        let wasUnsettled = undoKey == nil
        do {
            let book = try logbook()
            try await book.remove(id: last.id)
            if let undoKey {
                unsettled[undoKey]?.written = true
                writtenOrder.append(undoKey)
                outboxIds[undoKey] = last.id
            }
            let waiting = try await book.pending()
            if alive {
                pending = waiting
            }
        } catch {
            // Nothing was removed: the log is counted as before, and "Undo" can be tried again (B7).
            if let undoKey {
                unsettled[undoKey] = nil
            }
            if wasUnsettled {
                unsettled[last.key] = (last.count, true)
            }
            lastLog = last
            canUndo = true
            recount()
            message = Phrase(.problemUnexpected)
            return
        }
        await quietSync()
    }

    /// "OK" at a refused log.
    public func dismiss(id: String) async {
        do {
            let book = try logbook()
            try await book.dismissRejection(id: id)
            await refreshRejections(book)
        } catch {
            message = Phrase(.problemUnexpected)
        }
    }

    /// "Done for today".
    public func checkIn() async {
        guard let date = today?.date else {
            return
        }
        await checkIn(date: date)
    }

    /// "Check in yesterday" / "Check in 30 November".
    public func checkIn(date: String) async {
        guard !checkingIn, alive else {
            return
        }
        checkingIn = true
        defer { checkingIn = false }
        message = nil
        let result: CheckInResult
        do {
            // What waits first: the check-in confirms the count, which must hold every log (FR-LOG-04).
            try await syncNow()
            if try await logbook().pending() > 0 {
                throw NetworkError(reason: "logs still wait to be sent")
            }
            result = try await api.send(Endpoint(.post, "/days/{date}/check-in", pathParameters: ["date": date], as: CheckInResult.self))
        } catch {
            await checkInFailed(error, date: date)
            return
        }
        guard alive else {
            return
        }
        progress = result.progress
        if server?.date == result.day.date {
            await takeDay(result.day)
        } else {
            // Newer progress than any dashboard answer asked before: such an answer replaces nothing (B2).
            stamp += 1
        }
        earlier = earlier.map { $0.date == result.day.date ? result.day : $0 }
        recount()
        celebration = celebrate(result, date: date)
    }

    public func logOut() async {
        guard !leaving, !loggingOut else {
            return
        }
        leaving = true
        let waiting = await stillWaiting()
        leaving = false
        if waiting > 0 {
            logoutQuestion = Phrase(.logoutLost, .number(waiting))
            return
        }
        await leave()
    }

    /// "Stay logged in" (also when the question is dismissed).
    public func stayLoggedIn() {
        logoutQuestion = nil
    }

    public func logOutAnyway() async {
        guard !loggingOut else {
            return
        }
        await leave()
    }

    // MARK: - Inside

    /// Every request of this account's dashboard refuses to go out with somebody else's token.
    private var api: API {
        app.services.api(for: accountId)
    }

    /// Asked for each time, not kept: a logbook that could not be opened is tried again at the next use.
    private func logbook() throws -> Logbook {
        try app.services.logbook(for: accountId)
    }

    /// Drops what belongs to keys no longer in `unsettled`.
    private func forgetSettled() {
        writtenOrder.removeAll { unsettled[$0] == nil }
        outboxIds = outboxIds.filter { unsettled[$0.key] != nil }
    }

    /// Works out what is shown from the server's day, the changes on top, the earlier days and the nudges.
    private func recount() {
        if let server {
            let delta = unsettled.values.reduce(0) { $0 + $1.delta }
            var shown = server
            shown.count = max(0, server.count + delta)
            shown.remaining = max(0, server.limit - server.count - delta)
            today = shown
        } else {
            today = nil
        }
        // Only the two days before the server's today can be open (B1), whatever an answer held.
        let window = Set([-1, -2].compactMap { offset in server.flatMap { LocalDate.adding(offset, to: $0.date) } })
        openDays = earlier.filter { $0.status == .provisional && !$0.checkedIn && window.contains($0.date) }
        // A nudge is about today's check-in: once the day shown is checked in there is nothing to nudge about, and
        // nothing is shown while the dashboard could not be loaded.
        nudgedBy = (today == nil || today?.checkedIn == true || loadProblem != nil) ? [] : nudgeAnswer
    }

    /// Takes over the server's day; when it is another date than before, the nudges of the day before are dropped at
    /// once and asked again, and the earlier days of the new today are asked for.
    private func takeDay(_ day: Day) async {
        server = day
        stamp += 1
        recount()
        guard day.date != earlierFor else {
            return
        }
        let before = earlierFor
        earlierFor = day.date
        if before != nil {
            // A new day: what belonged to the day before goes at once. A nudge belongs to the day it was asked for
            // (none rather than yesterday's); the earlier days of the old date (B1); the celebration of the old day
            // (B5); "Undo" and the optimistic logs of the old day, which the server counts for that day (B10).
            nudgeAnswer = []
            nudgesAsked += 1
            earlier = []
            earlierFailed = false
            celebration = nil
            lastLog = nil
            canUndo = false
            unsettled = [:]
            forgetSettled()
            recount()
            async let asked: Void = loadNudges()
            async let days: Void = loadEarlier(for: day.date)
            _ = await (asked, days)
        } else {
            await loadEarlier(for: day.date)
        }
    }

    /// `since`: the stamp from which a day taken meanwhile is newer than this answer (default: when it is asked).
    private func loadDashboard(since: Int? = nil) async {
        // A closed dashboard asks nothing any more (B3).
        guard alive else {
            return
        }
        let at = since ?? stamp
        do {
            let dashboard = try await api.send(Endpoint(.get, "/me/dashboard", as: Dashboard.self))
            guard alive else {
                return
            }
            loadedOnce = true
            loadProblem = nil
            if stamp == at, syncBroke, let stillOut = try? await logbook().pendingIds(), alive, stamp == at {
                // After a broken sync (G7a): what is no longer in the outbox, the server took (or refused); its count
                // holds it (or never will), so it is not counted on top.
                syncBroke = false
                for (key, change) in unsettled where change.written {
                    if let id = outboxIds[key], !stillOut.contains(id) {
                        unsettled[key] = nil
                    }
                }
                forgetSettled()
            }
            if stamp == at {
                // Neither the day nor the progress of an answer asked before a newer one was taken over (B2).
                progress = dashboard.progress
                await takeDay(dashboard.today)
            } else {
                recount()
            }
        } catch {
            guard alive, !(error is WrongAccountError) else {
                // Another account's token: the account gate shows that account anew.
                return
            }
            if (error as? APIProblem)?.type == "plan_required" {
                app.planIsMissing()
            } else if !loadedOnce {
                // Once the dashboard is shown, a reload that fails (in the background) changes nothing.
                loadProblem = Problems.explain(error).message ?? Phrase(.problemUnexpected)
                recount()
            }
        }
    }

    /// Who nudged the user today. Silent on failure: a nudge is a hint, and the dashboard works without it.
    private func loadNudges() async {
        guard alive else {
            return
        }
        nudgesAsked += 1
        let number = nudgesAsked
        guard let answer = try? await api.send(Endpoint(.get, "/nudges", as: NudgeList.self)) else {
            return
        }
        if alive, number == nudgesAsked {
            nudgeAnswer = answer.nudges.map(\.user)
            recount()
        }
    }

    /// The two days before the server's today, by the date string alone. Silent on failure.
    private func loadEarlier(for date: String) async {
        guard let from = LocalDate.adding(-2, to: date), let to = LocalDate.adding(-1, to: date) else {
            return
        }
        guard alive else {
            return
        }
        let endpoint = Endpoint(.get, "/days", query: [QueryItem("from", from), QueryItem("to", to)], as: DayList.self)
        guard let list = try? await api.send(endpoint) else {
            if earlierFor == date {
                earlierFailed = true
            }
            return
        }
        if alive, earlierFor == date {
            earlierFailed = false
            earlier = list.days
            recount()
        }
    }

    private func loadRejections() async {
        guard let book = try? logbook() else {
            return
        }
        await refreshRejections(book)
    }

    private func refreshRejections(_ book: Logbook) async {
        guard let refused = try? await book.rejections(), alive else {
            return
        }
        rejections = refused
        if let last = lastLog, refused.contains(where: { $0.id == last.id }) {
            // A refused log cannot be taken back.
            lastLog = nil
            canUndo = false
        }
    }

    private func log(product chosen: ProductType) async {
        guard canLog else {
            return
        }
        message = nil
        product = chosen
        products.remember(chosen, of: accountId)
        nextKey += 1
        let key = "log-\(nextKey)"
        // Counted at once, before anything is sent (optimistic).
        unsettled[key] = (1, false)
        recount()
        let entry: Log
        do {
            entry = try await logbook().log(LogInput(productType: chosen))
        } catch {
            // Not kept, so not counted.
            unsettled[key] = nil
            recount()
            message = Phrase(.dashboardNotKept)
            return
        }
        keptLogs += 1
        unsettled[key]?.written = true
        writtenOrder.append(key)
        outboxIds[key] = entry.id
        if alive {
            lastLog = (key, entry.id, entry.count)
            canUndo = true
        }
        // "Waiting" is said once a sync could not send it, not in the moment before the first try.
        await quietSync()
    }

    private func quietSync() async {
        // The logs wait in the outbox, and "N logs waiting" says so: the next trigger tries again.
        try? await syncNow()
    }

    /// Sends the outbox, then shows what the server answered (see "Counting"). One at a time; whoever asks while one
    /// runs gets the one run that follows it.
    private func syncNow() async throws {
        if let running = syncing?.task {
            if queued == nil {
                queued = Task {
                    _ = try? await running.value
                    self.queued = nil
                    try await self.syncNow()
                }
            }
            try await queued?.value
            return
        }
        lastSyncId += 1
        let id = lastSyncId
        let task = Task {
            defer {
                if self.syncing?.id == id {
                    self.syncing = nil
                }
            }
            try await self.runSync()
        }
        syncing = (id, task)
        try await task.value
    }

    private func runSync() async throws {
        let book = try logbook()
        // Items that wait now and are gone afterwards without this run sending them were sent by somebody else (the
        // account gate, a visit before): the server's day changed all the same.
        let pendingAtStart = try await book.pending()
        let before = max(pendingAtStart, waitedAtOpen)
        waitedAtOpen = 0
        // Items ahead of this visit's own in the outbox (written before it, by another visit or the offline start): the
        // server gets them first.
        let foreign = max(0, pendingAtStart - unsettled.values.filter(\.written).count)
        var day: Day?
        var sent = false
        var refused = false
        var settled = false
        var doneInAll = 0
        do {
            var round = 1
            while true {
                guard alive else {
                    // The dashboard is gone (logged out, or closed): it sends nothing more.
                    return
                }
                let outcome = try await book.sync()
                let done = outcome.accepted + outcome.rejected.count
                doneInAll += done
                sent = sent || done > 0
                refused = refused || !outcome.rejected.isEmpty
                // Only a day whose date is the server's today, as a dashboard answer said it: never a guess. Before the
                // first answer of the dashboard nothing of a sync is taken for today (B8).
                if let date = server?.date {
                    day = outcome.days.first { $0.date == date } ?? day
                }
                // Written before the outbox is counted: if it is empty then, these are all in the server's count.
                let written = unsettled.filter(\.value.written).map(\.key)
                let waiting = try await book.pending()
                if alive {
                    pending = waiting
                }
                // More than one batch, or a log that was corrected while its batch was on its way.
                if outcome.status == .synced, waiting > 0, done > 0, round < Self.maxRounds {
                    round += 1
                    continue
                }
                if outcome.status == .synced, waiting == 0 {
                    settled = true
                    for key in written {
                        unsettled[key] = nil
                    }
                    forgetSettled()
                    syncBroke = false
                }
                break
            }
        } catch {
            syncBroke = true
            if let waiting = try? await book.pending(), alive {
                pending = waiting
            }
            await refreshRejections(book)
            recount()
            throw error
        }
        await refreshRejections(book)
        recount()
        guard alive else {
            return
        }
        guard settled else {
            // Some batches went and others did not (B9): the first of this visit's own items the server took are in its
            // count now, and must not be counted on top of it again.
            let ownDone = doneInAll - foreign
            if ownDone > 0 {
                let order = writtenOrder.filter { unsettled[$0]?.written == true }
                for key in order.prefix(ownDone) {
                    unsettled[key] = nil
                }
                forgetSettled()
                if let day, !refused {
                    await takeDay(day)
                } else {
                    recount()
                }
            }
            return
        }
        if let day, !refused {
            await takeDay(day)
        } else if sent || before > 0 {
            await loadDashboard()
        }
    }

    private func checkInFailed(_ error: any Error, date: String) async {
        let type = (error as? APIProblem)?.type
        switch type {
        case "plan_required":
            // The server has no plan for this account: the onboarding, not an error.
            app.planIsMissing()
        case "day_finalized":
            // Final meanwhile: it cannot be checked in any more, so it is not "still open" either.
            message = Phrase(.dashboardDayClosed)
            earlier.removeAll { $0.date == date }
            recount()
            await loadDashboard()
        case "day_in_future", "day_before_start":
            // Trying again cannot help.
            message = Phrase(.dashboardCannotCheckIn)
        default:
            message = Problems.explain(error).message ?? Phrase(.problemUnexpected)
        }
    }

    /// The events this version knows and their words; and, when a later day than the one checked in is still open
    /// and the answer has no `streak_extended`, the hint that this day ended the streak (FR-GAME-06).
    private func celebrate(_ result: CheckInResult, date: String) -> Celebration {
        var events: [DayEventType] = []
        var lines: [Phrase] = []
        for event in result.events {
            guard let kind = event.kind else {
                // The contract: an app ignores what it does not know.
                continue
            }
            events.append(kind)
            lines.append(Self.words(of: kind, value: event.value ?? 0))
        }
        let openLater = openDays.map(\.date).filter { $0 > date }.sorted().first
        if let openLater, !result.events.contains(where: { $0.kind == .streakExtended }) {
            if let today, openLater == LocalDate.adding(-1, to: today.date) {
                lines.append(Phrase(.dashboardStreakEndedYesterday))
            } else {
                lines.append(Phrase(.dashboardStreakEndedOn, .text(LocalDate.dayAndMonth(openLater, language: app.language) ?? openLater)))
            }
        }
        return Celebration(date: date, events: events, lines: lines)
    }

    /// How many logs still wait after a last try to send them; none when the logbook cannot even be opened.
    private func stillWaiting() async -> Int {
        await quietSync()
        return (try? await logbook().pending()) ?? 0
    }

    private func leave() async {
        logoutQuestion = nil
        loggingOut = true
        alive = false
        // The product logged last says how this account smokes: it does not stay on the device.
        products.forget(userId: accountId)
        await app.logOut()
    }

    private static func words(of reason: RejectReason) -> TextKey {
        switch reason {
        case .dayFinalized: .rejectionDayFinalized
        case .inFuture: .rejectionInFuture
        case .beforeStart: .rejectionBeforeStart
        case .dayFull: .rejectionDayFull
        case .notYours: .rejectionNotYours
        case .unknown: .rejectionUnknown
        }
    }

    // MARK: - slice 4: what the audit of the dashboard round found
    //
    // The tests in `DashboardThirdAuditTests` and `LogoutErasureTests` say exactly what changes:
    // - B1: the earlier days are asked again at the next reload (`handle(.becameActive)`, `tryAgain()`) when their last
    //   request failed, not only when the server's date changes; when the server's date changes, the earlier days of the
    //   old date are dropped at once; only the two days before the server's today can ever be in `openDays`.
    // - B2: an answer of the dashboard asked before a newer day or progress was taken over (a check-in, a sync) replaces
    //   neither: not the day, and not the progress either.
    // - B3: after `close()` nothing is sent or asked any more, also not the reload after a failed check-in.
    // - B5: `celebration` is `nil` once the server's date has changed.
    // - B7: an undo whose removal failed can be tried again (`canUndo` stays, the count is the one before the undo).
    // - A4: the logout (`leave()`) erases the logbook through `app.logOut()` (see `AppModel`).
    // - A5: `open()` takes the logbook's loss notice (`Logbook.takeLossNotice()`): `storageNotice` is
    //   `dashboard.logsLost` once, until `dismissStorageNotice()`; a later visit does not say it again.

    /// `dashboard.logsLost` when logs that waited on this device were lost (A5); `nil` otherwise.
    public private(set) var storageNotice: Phrase? = nil

    /// "OK" at `storageNotice`.
    public func dismissStorageNotice() {
        storageNotice = nil
    }

    private static func words(of event: DayEventType, value: Int) -> Phrase {
        switch event {
        case .checkedIn: Phrase(.eventCheckedIn)
        case .underLimitDay: Phrase(.eventUnderLimitDay, .number(value))
        case .smokeFreeDay: Phrase(.eventSmokeFreeDay)
        case .streakExtended: Phrase(.eventStreakExtended, .number(value))
        case .streakMilestone: Phrase(.eventStreakMilestone, .number(value))
        case .freezeEarned: Phrase(.eventFreezeEarned)
        case .freezeUsed: Phrase(.eventFreezeUsed)
        case .streakBroken: Phrase(.eventStreakBroken)
        case .levelUp: Phrase(.eventLevelUp, .number(value))
        }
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
