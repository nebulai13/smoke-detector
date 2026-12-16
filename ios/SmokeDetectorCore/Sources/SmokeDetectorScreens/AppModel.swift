import Foundation
import Observation
import SmokeDetectorCore

/// The shell of the app and the account gate (HLD §6.2 "The shell", "Starting without a connection", "Routes and
/// guards", "The account gate", "Language"; web: `AppShell.tsx`, `AccountGate.tsx`, `lastAccount.ts`,
/// `deviceMemory.ts`). Decides which screen is shown (`route`); the screen models of the signed-out screens and of
/// the onboarding are made with it (`LoginModel(app:)`, …).
///
/// What it must do (the tests in `StartTests`, `OfflineStartTests`, `OnboardingTests` say it exactly):
///
/// - **`start()`**: `route` is `.loading` until it is known who is signed in (`services.session.restore()`).
///   - Signed out: `.login`.
///   - Signed in: the account is loaded (`GET /me`, with `services.api`), meanwhile still `.loading`. Then the device
///     remembers the account (`LastAccountStore.remember`, its id only), `account` is set, the app speaks its
///     `locale`, and `route` is `.onboarding` without a plan, `.home` with one. With a plan, the account's logbook is
///     sent once (`services.logbook(for:).sync()`; on the web the dashboard does this when it opens), so that logs
///     made without a connection go out; a failure of that sync is not shown here.
///   - `restore()` throws `NetworkError` and `LastAccountStore.lastAccount()` has an id: `.offlineStart(accountId:)`.
///   - Any other failure of `restore()` or of `GET /me` (no connection and no remembered account, a 5xx, …):
///     `.startFailed`, with the words of the problem in `problem` (`Problems.swift`).
/// - **`tryAgain()`**: does again what failed. From `.offlineStart` the screen stays while the retry is on its way
///   (`retrying` true); a retry that fails for lack of a connection again keeps `.offlineStart` (same account) and
///   says `offline.stillOffline` in `offlineNotice`; signed in it goes on as `start()` does (any account; the logs
///   of another account are never sent with this one's token: the logbook of an account sends with its own API);
///   signed out it is `.login`.
/// - **`handle(.connectionRestored)`** at `.offlineStart` is a `tryAgain()`; any other event, or another route,
///   does nothing here.
/// - **Following the session** (`services.session.onChange`, subscribed in `init`; the listener may be called on
///   any thread and must hop to the main actor): whenever the status becomes `signedOut` the device forgets the
///   account last signed in (`LastAccountStore.forget()`), `account` is `nil`, and `route` is `.login`. So a session
///   that ends while the app is open (a refused renewal) leads to the login. When it becomes `signedIn` outside
///   `start()` and `tryAgain()` (a login of `LoginModel`), the account is loaded and the app goes on as `start()` does.
/// - **`show(_:)`**: what a link or a button of a screen asks for (the web's links and addresses), with the guards:
///   signed out, only `Route.forGuests` (anything else is `.login`); signed in without a plan, only `.onboarding`;
///   with a plan, `.home` for anything of a guest or the onboarding. `.loading`, `.startFailed` and `.offlineStart`
///   cannot be asked for.
/// - **`logOut()`**: the web's `logOutHere`: empties the account's logbook on this device
///   (`services.logbook(for:).clear()`; a logbook that cannot be opened or emptied does not stop the logout),
///   forgets what the device keeps for the account (`AccountDeviceData.forget`), then `services.session.logOut()`.
///   Then `.login` (by following the session). Push devices are not removed: the app has no notifications yet.
/// - **`planIsMissing()`**: an answer `plan_required` (409) somewhere (the dashboard, later) marks the account as
///   without a plan: `.onboarding`.
/// - **`language`**: the account's `locale` while an account is loaded, the device's otherwise (also at the offline
///   start: the account's language is not known without a connection).
@MainActor
@Observable
public final class AppModel {
    public let services: Services
    /// The language of the device (see `Language`).
    public let deviceLanguage: Language
    /// The IANA time zone of the device, sent with a registration (`TimeZone.current.identifier` in the app).
    public let timeZone: String
    @ObservationIgnored let lastAccount: any LastAccountStore
    @ObservationIgnored let accountData: any AccountDeviceData

    /// The screen shown.
    public private(set) var route: Route = .loading
    /// The account of whoever is signed in, once it is loaded; `nil` otherwise.
    public private(set) var account: Me?
    /// At `.startFailed`: why.
    public private(set) var problem: Phrase?
    /// At `.offlineStart`: a retry is on its way ("Try again" is busy, the screen stays).
    public private(set) var retrying = false
    /// At `.offlineStart`: `offline.stillOffline` after a retry that found no connection either; `nil` otherwise.
    public private(set) var offlineNotice: Phrase?

    /// How many `start()` / `tryAgain()` runs are under way: meanwhile they, not the session's listener, decide the
    /// route.
    @ObservationIgnored private var gateRuns = 0

    public init(services: Services, lastAccount: any LastAccountStore, accountData: any AccountDeviceData, language: Language, timeZone: String) {
        self.services = services
        self.lastAccount = lastAccount
        self.accountData = accountData
        deviceLanguage = language
        self.timeZone = timeZone
        // Called on any thread. The device forgets the account last signed in here at once, in step with the session
        // (a `LastAccountStore` is synchronous); the screens follow on the main actor.
        services.session.onChange { [weak self, lastAccount] status in
            if status == .signedOut {
                lastAccount.forget()
            }
            Task { @MainActor [weak self] in
                await self?.followSession()
            }
        }
    }

    /// The language the screens speak now.
    public var language: Language {
        account?.locale ?? deviceLanguage
    }

    public func start() async {
        route = .loading
        problem = nil
        offlineNotice = nil
        gateRuns += 1
        defer { gateRuns -= 1 }
        await openGate(fromOfflineStart: nil)
        // A tap that waited for the account (G6) was opened by `loadAccount`, or the start did not lead to an account.
        heldNotification = nil
    }

    public func tryAgain() async {
        guard case let .offlineStart(accountId) = route else {
            await start()
            return
        }
        guard !retrying else {
            return
        }
        // The offline start stays while the retry is on its way.
        retrying = true
        offlineNotice = nil
        gateRuns += 1
        defer {
            gateRuns -= 1
            retrying = false
        }
        await openGate(fromOfflineStart: accountId)
        heldNotification = nil
    }

    public func handle(_ event: AppEvent) async {
        guard event == .connectionRestored, case .offlineStart = route else {
            return
        }
        await tryAgain()
    }

    public func show(_ asked: Route) {
        switch asked {
        case .loading, .startFailed, .offlineStart:
            // Not something a screen can ask for.
            return
        default:
            break
        }
        guard let account else {
            if services.session.status == .signedIn {
                // Signed in, the account not loaded yet (or it could not be): the gate decides.
                return
            }
            route = Route.forGuests.contains(asked) ? asked : .login
            return
        }
        guard account.onboardingComplete else {
            route = .onboarding
            return
        }
        // With a plan: the screens of the main menu and the pages behind "More"; anything of a guest or the onboarding
        // is the home screen.
        route = Route.mainMenu.contains(asked) || Route.morePages.contains(asked) ? asked : .home
    }

    public func logOut() async {
        // The invite belongs to the session it waits for (I1).
        dropInvite()
        if let userId = account?.id ?? services.session.userId {
            // First, while the token is still good: this device gets no notifications of the account any more.
            await removePush(of: userId, tellingTheServer: true)
            await eraseLogbook(of: userId)
            await accountData.forget(userId: userId)
        }
        await services.session.logOut()
        account = nil
        route = .login
    }

    /// Erases what the device keeps of the account's logs (A4). A logbook that cannot be opened (or erased) has its
    /// files deleted all the same, without opening them (`eraseLogbookFiles`, G1). Only when they really stay is it
    /// reported (`.eraseFailed`), with no file name and no id; it does not stop what follows.
    func eraseLogbook(of userId: String) async {
        do {
            try await services.logbook(for: userId).erase()
            return
        } catch {
            // Deleted below without opening.
        }
        if let eraseLogbookFiles, (try? eraseLogbookFiles(userId)) != nil {
            return
        }
        storageReporter?.report(.eraseFailed)
    }

    public func planIsMissing() {
        guard var account else {
            return
        }
        account.onboardingComplete = false
        account.plan = nil
        self.account = account
        route = .onboarding
    }

    /// `PUT /me/plan` answered with the account (`OnboardingModel`): it replaces the loaded one, and the app goes to
    /// `.home`. Dropped when it arrives too late: the session is not the one the plan was sent in (`generation`, a
    /// logout or another login meanwhile), or the account loaded is not the one of the answer.
    func accountSaved(_ me: Me, sentIn generation: Int) {
        guard services.session.generation == generation, services.session.status == .signedIn, account?.id == me.id else {
            return
        }
        account = me
        lastAccount.remember(me.id)
        route = homeOf(me)
    }

    // MARK: - Inside

    /// Restores the session and opens what it leads to. `fromOfflineStart`: the account of the offline start that
    /// asked, which stays when there is still no connection.
    private func openGate(fromOfflineStart offlineAccount: String?) async {
        let status: SessionStatus
        do {
            status = try await services.session.restore()
        } catch is NetworkError {
            if let offlineAccount {
                offlineNotice = Phrase(.offlineStillOffline)
                route = .offlineStart(accountId: offlineAccount)
            } else if let remembered = lastAccount.lastAccount() {
                route = .offlineStart(accountId: remembered)
            } else {
                fail(Phrase(.problemNoConnection))
            }
            return
        } catch {
            fail(Problems.explain(error).message ?? Phrase(.problemUnexpected))
            return
        }
        guard status == .signedIn else {
            account = nil
            route = .login
            return
        }
        await loadAccount()
    }

    /// `GET /me`, then the screen of the account. An answer that arrives after the session ended or changed (another
    /// `generation`), or that is not the account the session's token names, is dropped: no account, nothing remembered,
    /// no home screen.
    private func loadAccount() async {
        route = .loading
        problem = nil
        let generation = services.session.generation
        let me: Me
        do {
            me = try await services.api.send(Endpoint(.get, "/me", as: Me.self))
        } catch {
            if services.session.status == .signedOut {
                // The renewal was refused meanwhile: the login.
                account = nil
                route = .login
            } else {
                fail(Problems.explain(error).message ?? Phrase(.problemUnexpected))
            }
            return
        }
        let session = services.session
        let owner = session.userId
        guard session.generation == generation, session.status == .signedIn else {
            // Too late (logged out, ended, or somebody else signed in meanwhile). Whatever the session is now decides.
            account = nil
            if session.status == .signedIn {
                await loadAccount()
            } else {
                route = .login
            }
            return
        }
        guard owner == nil || owner == me.id else {
            // The same session, but the answer names another account than its token: nothing to trust.
            fail(Phrase(.problemUnexpected))
            return
        }
        lastAccount.remember(me.id)
        account = me
        problem = nil
        offlineNotice = nil
        route = homeOf(me)
        if me.onboardingComplete {
            sendWaitingLogs(of: me.id)
        }
        renewPush(of: me)
        if let type = heldNotification {
            // A tap that waited for the account (G6): its screen, through the guards of `show(_:)`.
            heldNotification = nil
            show(PushTarget.route(forType: type))
        }
    }

    /// The logs made without a connection go out once the home screen of their account opens (the web's dashboard
    /// does this). Only with this account's API (`Services.logbook(for:)`): never with another account's token. A
    /// failure is not shown here.
    private func sendWaitingLogs(of userId: String) {
        guard let logbook = try? services.logbook(for: userId) else {
            return
        }
        Task {
            _ = try? await logbook.sync()
        }
    }

    private func fail(_ phrase: Phrase) {
        account = nil
        problem = phrase
        route = .startFailed
    }

    /// What the session's status is now, followed outside `start()` and `tryAgain()`.
    private func followSession() async {
        // An invite opened in a session that is over, or that is somebody else's now, is dropped (I1).
        if let bound = inviteSession, services.session.status != .signedIn || services.session.generation != bound {
            dropInvite()
        }
        guard gateRuns == 0 else {
            return
        }
        switch services.session.status {
        case .signedOut:
            let leaving = account?.id
            account = nil
            if !Route.forGuests.contains(route) {
                route = .login
            }
            // A session that ended by itself (a refused renewal, G2): the device shows no notifications of it any more.
            // Nobody can be asked (the token is gone); the logbook stays for the next sign-in. After a logout or a
            // deletion this finds no registration of the account any more and does nothing.
            if let leaving {
                await removePush(of: leaving, tellingTheServer: false)
            }
        case .signedIn:
            // A login of `LoginModel` at a screen of a guest, or a session of another account than the one loaded:
            // load the account. (A start whose account could not be loaded is left to "Try again".)
            let anotherAccount = account != nil && account?.id != services.session.userId
            guard Route.forGuests.contains(route) || anotherAccount else {
                return
            }
            gateRuns += 1
            defer { gateRuns -= 1 }
            await loadAccount()
        case .unknown:
            return
        }
    }

    // MARK: - slice 3: the invite link
    //
    // An invite link (`https://<app>/invite#<code>`, FR-FRND-01; HLD §6.2 "The invite link") opens the app; the app
    // target hands it over (`onOpenURL`, a universal link's `NSUserActivity`): that is the app's job and a hand check.
    // From here on, as on the web: the code is held in memory only (never stored), until the friends screen takes it,
    // once (`takeInvite()`). Signed in with a plan, the app goes to `.friends` at once; signed out, the login says why
    // (`loginNotice`: `login.invite`) and after the login the app goes to `.friends` instead of `.home`; without a plan
    // the onboarding comes first, then `.friends`. A link that is no invite link changes nothing. A link without a code
    // that can be sent is held as broken (`HeldInvite(code: nil)`): the friends screen says so and sends nothing.

    /// The invite link that waits to be answered; `nil` when none does.
    public private(set) var heldInvite: HeldInvite? = nil
    /// The session (`generation`) the invite was opened in; `nil` for one opened while signed out.
    @ObservationIgnored private var inviteSession: Int?
    /// The code a question of the friends screen is open about (I4).
    @ObservationIgnored private var askedInvite: String?

    /// A link the app was opened with.
    public func openLink(_ url: URL) {
        guard let code = InviteCode.code(ofLink: url) else {
            // No invite link: nothing changes.
            return
        }
        // The same link delivered twice (`onOpenURL` and a universal link's activity), or the one a question is open
        // about: one question, one request (I4). The question is the friends screen's: once that was left, the link asks
        // again.
        if let held = heldInvite, held.code == code {
            return
        }
        if let code, askedInvite == code, route == .friends {
            return
        }
        heldInvite = HeldInvite(code: code)
        // Opened in a session: it belongs to that session (I1). Opened while signed out: it waits for the next login.
        inviteSession = services.session.status == .signedIn ? services.session.generation : nil
        // Signed in with a plan: to the friends screen at once (otherwise the gate leads there once it can).
        if let account, account.onboardingComplete {
            route = .friends
        }
    }

    /// Hands the waiting invite to the friends screen, once: a second call gets `nil`.
    public func takeInvite() -> HeldInvite? {
        defer {
            heldInvite = nil
            inviteSession = nil
        }
        if let code = heldInvite?.code {
            askedInvite = code
        }
        return heldInvite
    }

    /// The question about a code taken from a link was answered (sent or not): the same link may ask again later.
    func inviteAnswered() {
        askedInvite = nil
    }

    private func dropInvite() {
        heldInvite = nil
        inviteSession = nil
        askedInvite = nil
    }

    /// At the login while an invite link waits: `login.invite`; `nil` otherwise.
    public var loginNotice: Phrase? {
        heldInvite != nil && account == nil ? Phrase(.loginInvite) : nil
    }

    /// Where an account opens: the onboarding without a plan; with one the friends screen while an invite link waits,
    /// the home screen otherwise.
    private func homeOf(_ me: Me) -> Route {
        guard me.onboardingComplete else {
            return .onboarding
        }
        return heldInvite != nil ? .friends : .home
    }

    // MARK: - slice 4: push, the pages behind "More", the deletion, the audit of the dashboard round
    //
    // What changes in the behaviour above (the tests in `NotificationsTests`, `MoreTests`, `LogoutErasureTests`,
    // `DeleteAccountTests` say it exactly):
    //
    // - `show(_:)` opens `.more`, `.feed`, `.progress` and `.settings` for somebody with a plan (the guards of `.home`).
    // - **The start** (an account with a plan loaded, `push` set): a registration whose remembered owner
    //   (`push.owner`) is this account and whose permission is `allowed` is registered again
    //   (`POST /devices {deviceId, platform: "ios", token}` with the account's API; one per start), in the background
    //   (the route does not wait for it), without asking anything; one remembered for another account or for nobody, on an installation that is registered, is ended
    //   (`registration.unregister()`, the owner forgotten) without a request and without a question.
    // - **`logOut()`**: first, while the token is still good, when `push.owner` is this account: `POST /devices/remove
    //   {deviceId}` (a failure does not stop the logout), then `registration.unregister()` and the owner forgotten. A
    //   registration of the start still on its way is overtaken: it sends nothing after the logout. Without a
    //   registration of this account nothing about devices is asked. Then the account's logbook is ERASED
    //   (`Logbook.erase()`, A4: nothing of its logs stays on the device; in place of `clear()`); a logbook that cannot
    //   be opened or erased does not stop the logout and is reported (`storageReporter`, `.eraseFailed`). Then
    //   `AccountDeviceData.forget` and the session's logout, as before.

    /// The parts of push on this device; the app sets them once at its start. `nil`: no notifications (the tests that
    /// do not need them).
    @ObservationIgnored public var push: PushSetup? = nil

    /// Where problems of the device's storage are reported (the app's `Logger`); `nil`: nowhere.
    @ObservationIgnored public var storageReporter: (any StorageReporter)? = nil

    // The final audit (built; the tests in `FinalAuditTests` say it exactly; G7 is `DashboardModel`'s, G8
    // `FriendsModel`'s):
    // - G1: when the account's logbook cannot be opened at a logout or after an account deletion (a file that cannot
    //   be READ), its files are deleted all the same through `eraseLogbookFiles`; `.eraseFailed` is reported only when
    //   that throws too (the files are still there).
    // - G2: a session that ends by itself (a refused renewal) ends this device's registration of that account
    //   (`unregister()`, the owner forgotten); its logbook is KEPT (what waits goes out at the next sign-in).
    // - G3: a registration on its way (`DeviceNotificationsModel.turnOn()`) never outlives a logout: nothing is sent
    //   and no owner written for the account that left, and a later account's registration is not ended by it.
    // - G4: at the start, a registration of another account or of nobody is ended also for an account without a plan;
    //   one of this account whose permission was taken back in the system's settings is ended and the device removed
    //   from the server (`POST /devices/remove`).
    // - G5: the settings say "on" only when this run's registration really succeeded; otherwise
    //   `settings.device.notRegistered`.
    // - G6: a tapped notification while the session is not known yet is kept and opened once the account is loaded
    //   (dropped when it turns out signed out: the login); at the offline start it changes nothing.

    /// Deletes the logbook files of an account without opening them (G1); the app sets it to
    /// `FileLogbookStore.erase(userId:directory:)` with its directory. `nil`: only an opened logbook is erased.
    @ObservationIgnored public var eraseLogbookFiles: (@Sendable (String) throws -> Void)? = nil

    /// The word the login screen says once (after the account was deleted); `nil` otherwise.
    public private(set) var loginWord: LoginWord? = nil

    /// Hands the word to the login screen, once: a second call gets `nil`.
    public func takeLoginWord() -> LoginWord? {
        defer { loginWord = nil }
        return loginWord
    }

    /// A tapped notification: the screen of its type (`PushTarget`), through the guards of `show(_:)`. While the
    /// account is not known yet (the start, G6) the tap is held and opened once it is loaded (dropped when the start
    /// leads elsewhere: the login, the offline start). At the offline start it changes nothing.
    public func openNotification(type: String?) {
        if case .offlineStart = route {
            return
        }
        guard account != nil || (services.session.status == .signedOut && gateRuns == 0 && route != .loading) else {
            heldNotification = type ?? ""
            return
        }
        show(PushTarget.route(forType: type))
    }

    /// The type of a notification tapped before the account was known (G6); `""` for one without a type.
    @ObservationIgnored private var heldNotification: String?

    /// Raised by every logout, deletion and session that ended: a registration still on its way (the start's, the
    /// settings' turning on) changes nothing after it.
    @ObservationIgnored private(set) var pushEpoch = 0
    /// This run's registration of the device (once per start): the account, the `pushEpoch` it belongs to, and whether
    /// it succeeded (the token AND the server), still on its way or answered.
    @ObservationIgnored private var renewal: (userId: String, epoch: Int, outcome: Task<Bool, Never>)?

    /// At the start of an account, in the background (LEG-03, G4): a registration of another account or of nobody is
    /// ended, without a request and without a question (also for an account without a plan); the account's own one is
    /// ended and the device removed from the server when the permission was taken back in the system's settings, and
    /// registered again when the account has a plan and the permission is given.
    private func renewPush(of me: Me) {
        guard let push else {
            return
        }
        let userId = me.id
        let epoch = pushEpoch
        Task { @MainActor [weak self] in
            if push.owner.owner() == userId {
                let permission = await push.permission.current()
                guard let self, self.pushEpoch == epoch else {
                    return
                }
                if permission == .denied {
                    await self.removePush(of: userId, tellingTheServer: true)
                } else if permission == .allowed, me.onboardingComplete {
                    _ = self.registration(of: userId)
                }
            } else if await push.registration.isRegistered() {
                guard self?.pushEpoch == epoch, push.owner.owner() != userId else {
                    return
                }
                // Nobody inherits a registration (LEG-03).
                await push.registration.unregister()
                push.owner.setOwner(nil)
            }
        }
    }

    /// This run's registration of the account (the token, then `POST /devices`), started once and shared by the start
    /// and the settings; its outcome is `true` only when both succeeded within the same `pushEpoch`.
    func registration(of userId: String) -> Task<Bool, Never> {
        if let renewal, renewal.userId == userId, renewal.epoch == pushEpoch {
            return renewal.outcome
        }
        let epoch = pushEpoch
        let api = services.api(for: userId)
        let push = push
        let outcome = Task { @MainActor [weak self] () -> Bool in
            guard let push, let token = try? await push.registration.register(), self?.pushEpoch == epoch else {
                // No token, or overtaken by a logout: nothing is sent after it.
                return false
            }
            let body = DeviceRegistration(deviceId: push.device.deviceId(), token: token)
            guard (try? await api.send(Endpoint(.post, "/devices", body: body, as: NoContent.self))) != nil else {
                return false
            }
            return self?.pushEpoch == epoch
        }
        renewal = (userId, epoch, outcome)
        return outcome
    }

    /// Ends this device's notifications of the account: the server is told first (`POST /devices/remove`) when
    /// `tellingTheServer` (at a logout; after a deletion the server has deleted the devices itself), a failure stops
    /// nothing; then the registration is ended and the owner forgotten. Nothing when the registration is not the
    /// account's.
    func removePush(of userId: String, tellingTheServer: Bool) async {
        pushEpoch += 1
        guard let push, push.owner.owner() == userId else {
            return
        }
        push.owner.setOwner(nil)
        if tellingTheServer {
            let reference = DeviceReference(deviceId: push.device.deviceId())
            _ = try? await services.api(for: userId).send(Endpoint(.post, "/devices/remove", body: reference, as: NoContent.self))
        }
        await push.registration.unregister()
        renewal = nil
    }

    /// The device's registration was made for this account by the settings (no second one in this run).
    func notePushRenewed(for userId: String) {
        renewal = (userId, pushEpoch, Task { true })
    }

    /// `work`'s value, or `nil` when it has not answered within `limit` (G3): the waiting ends then, `work` goes on
    /// (whatever it finds afterwards must check that it is still wanted).
    func withinTimeLimit<T: Sendable>(_ limit: Duration, _ work: @escaping @MainActor @Sendable () async -> T) async -> T? {
        let first = FirstAnswer<T?>()
        return await withCheckedContinuation { (continuation: CheckedContinuation<T?, Never>) in
            first.waiting(continuation)
            let clock = Task {
                try? await Task.sleep(for: limit)
                first.answer(nil)
            }
            Task { @MainActor in
                let value = await work()
                clock.cancel()
                first.answer(value)
            }
        }
    }

    /// The server answered with the account (a part of the settings saved): it is the app's account from now on, its
    /// language and zone included. Nothing else changes (not the screen).
    func accountChanged(_ me: Me) {
        guard account?.id == me.id else {
            return
        }
        account = me
    }

    /// The account was deleted on the server (`DELETE /me` answered 204): the device forgets everything of it (its
    /// logbook ERASED, what it keeps per account, its notifications without a request: the server deleted the devices),
    /// and when the session is still this account's, the login gets its word in the account's language and the session
    /// ends with `Session.end()` (no logout is sent, none is owed).
    func accountDeleted(_ userId: String) async {
        let language = account?.id == userId ? account?.locale : nil
        dropInvite()
        await eraseLogbook(of: userId)
        await accountData.forget(userId: userId)
        await removePush(of: userId, tellingTheServer: false)
        let owner = services.session.userId
        guard owner == nil || owner == userId else {
            return
        }
        loginWord = LoginWord(text: Phrase(.settingsDeleteDone), language: language ?? self.language)
        services.session.end()
        account = nil
        route = .login
    }
}

/// Resumes its continuation once, with the first answer (`AppModel.withinTimeLimit`).
private final class FirstAnswer<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<T, Never>?
    private var answered = false

    func waiting(_ continuation: CheckedContinuation<T, Never>) {
        lock.lock()
        self.continuation = continuation
        lock.unlock()
    }

    func answer(_ value: T) {
        lock.lock()
        guard !answered, let continuation else {
            lock.unlock()
            return
        }
        answered = true
        self.continuation = nil
        lock.unlock()
        continuation.resume(returning: value)
    }
}
