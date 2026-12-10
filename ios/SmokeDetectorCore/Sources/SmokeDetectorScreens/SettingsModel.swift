import Foundation
import Observation
import SmokeDetectorCore

/// The settings (slice 4; SRS FR-ACC-07, FR-ACC-08, FR-ACC-09, FR-PLAN-01, FR-PLAN-03, FR-GAME-09, FR-SOC-01,
/// FR-NOTIF-01, FR-NOTIF-03, NFR-03, NFR-06; HLD §6.2 "The settings screen", "Notifications in this browser", "Deleting
/// the account"; web: `web/src/app/useSettings.ts`, `web/src/screens/SettingsScreen.tsx`, `web/src/screens/settings/*`,
/// and `PlanSection.tsx`, `app/plan.ts` of the branch `dev/web-leftovers`). The screen of `Route.settings`. The view makes
/// it when `AppModel.route` is `.settings`, for `app.account` (a new one for every visit; NOT when the language changes:
/// a choice not saved yet in one part stays), and calls `open()` once. The tests in `SettingsTests`,
/// `SettingsAuditTests`, `PlanSettingsTests`, `DeleteAccountTests` and `NotificationsTests` say exactly what it must do.
/// NOT BUILT YET: the bodies below are placeholders.
///
/// Seven parts, each saved by itself with its own button and its own lane (one request at a time per part), each saying
/// what the server answered: nothing is shown as saved that the server did not take. Everything goes through
/// `app.services.api(for: accountId)`; no id travels in a path.
///
/// `open()` loads what friends see (`GET /me/settings`), the notifications (`GET /me/notification-settings`) and the
/// state of push on this device (`device.open()`) together, and returns once all have answered or failed. A part that
/// cannot be loaded says so (`settings.failed` and the words of `Problems.explain`), offers "Try again" for itself and
/// shows NO form (a form over settings never loaded would save defaults over the user's); the other parts stay.
@MainActor
@Observable
public final class SettingsModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this screen. Never shown.
    @ObservationIgnored public let accountId: String

    public let profile: ProfileSettingsModel
    public let plan: PlanSettingsModel
    public let privacy: PrivacySettingsModel
    public let notifications: NotificationSettingsModel
    public let device: DeviceNotificationsModel
    public let data: DataExportModel
    public let deletion: DeleteAccountModel

    /// `nil` when no account is loaded (`app.account`).
    public init?(app: AppModel) {
        // NOT BUILT YET: `nil` without `app.account`, the account's id otherwise.
        self.app = app
        accountId = ""
        profile = ProfileSettingsModel(app: app, accountId: "")
        plan = PlanSettingsModel(app: app, accountId: "")
        privacy = PrivacySettingsModel(app: app, accountId: "")
        notifications = NotificationSettingsModel(app: app, accountId: "")
        device = DeviceNotificationsModel(app: app, accountId: "")
        data = DataExportModel(app: app, accountId: "")
        deletion = DeleteAccountModel(app: app, accountId: "")
    }

    public func open() async {
        // NOT BUILT YET
    }
}

// MARK: - Profile

/// The profile (FR-ACC-09): display name, avatar (the 12 presets `avatar-01` … `avatar-12`, said "Avatar 1" … with
/// `settings.profile.avatarNumber`), language and time zone, filled from `app.account`; the e-mail address is shown,
/// not asked. `save()`: an empty name (after trimming) is caught before anything is sent (`displayNameProblem`:
/// `settings.profile.nameRequired`); with nothing changed nothing is sent (`status`: `settings.profile.unchanged`);
/// otherwise `PATCH /me` with ONLY the members that differ from the account, the name exactly as typed (the server
/// trims it). After a success the fields show the account the server answered with (`settings.profile.saved`), and that
/// account becomes the app's (`AppModel.account`): a changed language switches the app (`AppModel.language`) only then,
/// a changed zone is the account's zone for its dates. A refused name is said at its field
/// (`field.displayName.<code>`), every other failure in `message`; after a failure what was chosen stays, and the next
/// `save()` sends it again. `zones` lists the device's known zones, with the account's own and the device's
/// (`app.timeZone`) added when missing; `deviceZoneOffer` is `settings.profile.useDeviceZone` with the device's zone
/// while it differs from the one chosen, `useDeviceZone()` chooses it.
@MainActor
@Observable
public final class ProfileSettingsModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    public var displayName = ""
    public var avatar = ""
    public var language: Language = .en
    public var timeZone = ""
    /// The address of the account, shown as text ("It cannot be changed here.").
    public private(set) var email = ""
    public private(set) var displayNameProblem: Phrase?
    public private(set) var message: Phrase?
    /// `settings.profile.saved` or `settings.profile.unchanged`; `nil` otherwise.
    public private(set) var status: Phrase?
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    /// The presets of `AvatarKey`, in order.
    public static let avatars: [String] = [] // NOT BUILT YET

    /// The zones offered: the device's known ones, with the account's and the device's added when missing.
    public var zones: [String] {
        [] // NOT BUILT YET
    }

    /// "Use this device's time zone (<zone>)" while the device's zone differs from the one chosen; `nil` otherwise.
    public var deviceZoneOffer: Phrase? {
        nil // NOT BUILT YET
    }

    public func useDeviceZone() {
        // NOT BUILT YET
    }

    public func save() async {
        // NOT BUILT YET
    }
}

// MARK: - Your plan

/// The plan after the onboarding (FR-PLAN-01, FR-PLAN-03): goal, target, pace and product, with the onboarding's
/// checks, filled from `app.account?.plan`. The baseline is shown, not asked (`baselineWords`:
/// `settings.plan.baseline` with one decimal in the account's language), so is today's limit (`limitWords`), and a
/// change that counts from a later day (`pendingWords`: `settings.plan.pending` with the day, month and year).
/// `save()`: the target is checked as in the onboarding (`field.target.required`, `wrong_type`, `too_low`), and must be
/// below the CURRENT baseline only when the goal or the target changes (" 04 " is the target 4 kept); quitting sends
/// target 0 and asks for no number. Unchanged: nothing is sent (`settings.plan.unchanged`). Otherwise `PUT /me/plan`
/// without `startingBaseline` and with `lastSessionBefore` as the plan has it; the answer is the account, shown here
/// (`settings.plan.saved`) and made the app's. A refusal is said at the target (`Problems`), anything else in `message`;
/// nothing is shown as saved. When the account's plan becomes another choice underneath (another part's answer, the
/// profile's included), the form shows that choice; a plan with the same choice keeps what is typed.
@MainActor
@Observable
public final class PlanSettingsModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    public var goalMode: GoalMode = .reduce
    /// The target as typed; not asked while `goalMode` is `.quit`.
    public var target = ""
    public var taperSpeed: TaperSpeed = .normal
    public var product: ProductType = .cigarette
    public private(set) var targetProblem: Phrase?
    public private(set) var message: Phrase?
    /// `settings.plan.saved` or `settings.plan.unchanged`; `nil` otherwise.
    public private(set) var status: Phrase?
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    /// Whether the target is asked (`goalMode` is `.reduce`).
    public var asksTarget: Bool {
        false // NOT BUILT YET
    }

    /// `settings.plan.baseline`; `nil` without a plan.
    public var baselineWords: Phrase? {
        nil // NOT BUILT YET
    }

    /// `settings.plan.limit`; `nil` without a plan.
    public var limitWords: Phrase? {
        nil // NOT BUILT YET
    }

    /// `settings.plan.pending`; `nil` when the plan has no change waiting.
    public var pendingWords: Phrase? {
        nil // NOT BUILT YET
    }

    public func save() async {
        // NOT BUILT YET
    }
}

// MARK: - What friends see

/// What friends see (FR-GAME-09, FR-SOC-01): the sharing of the health milestones (`MilestoneSharing`, each with its
/// label and what friends see with it) and the switch for the friends' feed (its hint is what "off" means: the view
/// gives it to VoiceOver with the switch). Exact, because it changes what other people see: a sharing value this
/// version does not know is no choice (`sharing` `nil`) with `unknownNote` (`settings.privacy.unknown`), never a guess;
/// saving without a choice sends nothing and asks for one (`choiceProblem`: `settings.privacy.choose`); choosing removes
/// both at once. `save()` sends both with `PUT /me/settings` exactly as chosen and shows what the server answered
/// (`settings.privacy.saved`). After a failure the choice stays and `message` is `settings.notSaved` and the words of
/// `Problems.explain`; choosing again does not remove it (it stays true until something is saved).
@MainActor
@Observable
public final class PrivacySettingsModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    public private(set) var isLoaded = false
    /// `settings.failed` and why; empty otherwise ("Try again", no form).
    public private(set) var loadProblem: [Phrase] = []
    public private(set) var sharing: MilestoneSharing?
    public private(set) var showInFriendsFeed = true
    /// `settings.privacy.unknown` while the server's value is one this version does not know and nothing is chosen.
    public private(set) var unknownNote: Phrase?
    /// `settings.privacy.choose` after saving without a choice; `nil` once one is made.
    public private(set) var choiceProblem: Phrase?
    /// `settings.notSaved` and why, after a failure; empty otherwise.
    public private(set) var message: [Phrase] = []
    /// `settings.privacy.saved`; `nil` otherwise.
    public private(set) var status: Phrase?
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    public func choose(_ sharing: MilestoneSharing) {
        // NOT BUILT YET
    }

    public func setShowInFriendsFeed(_ on: Bool) {
        // NOT BUILT YET
    }

    public func save() async {
        // NOT BUILT YET
    }

    public func tryAgain() async {
        // NOT BUILT YET
    }
}

// MARK: - Notifications (what is sent)

/// The time fields of the notification settings.
public enum NotificationTimeField: String, Sendable, CaseIterable {
    case reminderTime
    case quietFrom
    case quietUntil
}

/// The notification settings (FR-NOTIF-03), for every device of the account: a switch per `NotificationKind`, the
/// reminder time and the quiet hours, each a choice of `times` (the 96 quarter hours of the contract; a time set
/// elsewhere that is not a quarter hour is added as it is). `quietNote` is `settings.notifications.noQuietHours` while
/// the quiet hours begin and end at the same time. `save()` sends EVERYTHING with `PUT /me/notification-settings` (it
/// replaces all) and shows what the server answered (`settings.notifications.saved`); a refused time is marked at its
/// field (`fieldProblems`) with `settings.notSaved` in `message`, and nothing is shown as saved.
@MainActor
@Observable
public final class NotificationSettingsModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    public private(set) var isLoaded = false
    public private(set) var loadProblem: [Phrase] = []
    /// What the form shows (and `save()` sends); `nil` until loaded.
    public private(set) var settings: NotificationSettings?
    public private(set) var fieldProblems: Set<NotificationTimeField> = []
    public private(set) var message: [Phrase] = []
    /// `settings.notifications.saved`; `nil` otherwise.
    public private(set) var status: Phrase?
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    /// The times offered for each field: the 96 quarter hours `00:00` … `23:45`, and the shown values that are not one.
    public var times: [String] {
        [] // NOT BUILT YET
    }

    /// `settings.notifications.noQuietHours` while both quiet times are the same; `nil` otherwise.
    public var quietNote: Phrase? {
        nil // NOT BUILT YET
    }

    public func isOn(_ kind: NotificationKind) -> Bool {
        false // NOT BUILT YET
    }

    public func set(_ kind: NotificationKind, _ on: Bool) {
        // NOT BUILT YET
    }

    public func setTime(_ field: NotificationTimeField, _ time: String) {
        // NOT BUILT YET
    }

    public func save() async {
        // NOT BUILT YET
    }

    public func tryAgain() async {
        // NOT BUILT YET
    }
}

// MARK: - Notifications on this device

/// What the part "Notifications on this device" says.
public enum DevicePushState: Equatable, Sendable {
    /// `open()` has not answered yet.
    case loading
    /// The app has no push (`AppModel.push` is `nil`): nothing is offered.
    case unavailable
    /// `settings.device.off`, "Turn on" offered.
    case off
    /// `settings.device.on`, "Turn off" offered.
    case on
    /// `settings.device.denied`: the system does not allow it; nothing is offered (the app does not ask again).
    case denied
}

/// Push on this device (FR-NOTIF-01; the web's "Notifications in this browser", `app/web-push.test.tsx`), with
/// `AppModel.push`. Which notifications come is chosen in `NotificationSettingsModel`.
///
/// - `open()` asks NOTHING of the user (no permission question). Permission `denied`: `.denied`. A registration of this
///   installation remembered for this account (`push.owner`) with the permission `allowed`: `.on`, and it is
///   registered again (`POST /devices`), once per account and registration with what the start did; a refusal of that
///   keeps `.on` and says `settings.device.notRegistered` (`notice`). A registration remembered for another account or
///   for nobody is ended (`unregister()`, the owner forgotten) without a request: `.off`. Otherwise `.off`.
/// - `turnOn()`, on the button only: the system's question (`permission.ask()`); `denied`: `.denied`, nothing
///   registered; `allowed`: the APNs token (`registration.register()`; none: `settings.push.notOn`), the owner
///   remembered RIGHT BEFORE `POST /devices {deviceId, platform: "ios", token}` leaves (a start in that moment must not
///   find a registration of nobody), then `.on`. When the server refuses it, or the token cannot be had: the owner is
///   forgotten, the registration ended, `.off`, and `message` is `settings.push.notOn` and the words of
///   `Problems.explain`.
/// - `turnOff()`: the owner forgotten, `POST /devices/remove {deviceId}`, then `unregister()` (also when the server
///   could not be told), `.off`. The device id stays (it names the installation).
@MainActor
@Observable
public final class DeviceNotificationsModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    public private(set) var state: DevicePushState = .loading
    /// `settings.device.notRegistered` (the server could not be told at `open()`); `nil` otherwise.
    public private(set) var notice: Phrase?
    /// What went wrong at turning on or off (an alert); empty otherwise.
    public private(set) var message: [Phrase] = []
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    /// `settings.device.on`, `.off` or `.denied` for the state; `nil` while loading or unavailable.
    public var statusWords: Phrase? {
        nil // NOT BUILT YET
    }

    public var canTurnOn: Bool {
        false // NOT BUILT YET
    }

    public var canTurnOff: Bool {
        false // NOT BUILT YET
    }

    public func open() async {
        // NOT BUILT YET
    }

    public func turnOn() async {
        // NOT BUILT YET
    }

    public func turnOff() async {
        // NOT BUILT YET
    }
}

// MARK: - Your data

/// The export, ready for the share sheet: the JSON document in memory and the name the file gets.
public struct ExportFile: Equatable, Sendable {
    public var data: Data
    public var fileName: String
    /// `application/json`.
    public var contentType: String

    public init(data: Data, fileName: String, contentType: String) {
        self.data = data
        self.fileName = fileName
        self.contentType = contentType
    }
}

/// The export of the user's data (FR-ACC-07). `download()`: `GET /me/export` with the account's API (one at a time: a
/// second tap while it is on its way asks nothing), then `export` holds the document exactly as the server sent it,
/// named `smoke-detector-data.json`, for the share sheet, and `status` is `settings.data.ready`. At the limit (429)
/// `message` is `settings.data.limit` with the whole minutes of `Retry-After` (`problem.rateLimitedLater` without it);
/// anything else the words of `Problems.explain`; then nothing is handed over.
///
/// Nothing of it is kept: the model writes no file and nothing to `UserDefaults` or a log; the view hands
/// `export.data` to the share sheet from memory (`ShareLink` with a `Transferable` of the data and its name, never a file
/// in Documents, Caches or tmp that a backup or another app could read), and calls `handedOver()` when the sheet is
/// closed, which drops the document from memory. Where it goes is the user's choice in the sheet.
@MainActor
@Observable
public final class DataExportModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    /// The document for the share sheet; `nil` when there is none (any more).
    public private(set) var export: ExportFile?
    public private(set) var status: Phrase?
    public private(set) var message: Phrase?
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    public func download() async {
        // NOT BUILT YET
    }

    /// The share sheet was closed: the document is dropped from memory.
    public func handedOver() {
        // NOT BUILT YET
    }
}

// MARK: - Delete account

/// Deleting the account (FR-ACC-08). `password` is the field (a secure field, `.password` content type) and
/// `confirmed` the toggle. `delete()`: without the password (`passwordProblem`: `settings.delete.passwordRequired`) or
/// without the tick (`confirmProblem`: `settings.delete.confirmRequired`) nothing is sent. Then `DELETE /me {password}`
/// exactly as typed, with the account's API; a second tap while it is on its way sends nothing. After EVERY answer, and
/// without one, `password` is emptied: it is never kept (not in the model, not on the device, not in a log); the tick
/// stays.
///
/// - 204: the device forgets everything of the account, in every case: its logbook is erased (`Logbook.erase()`, a
///   failure reported, never stopping), `AccountDeviceData.forget` (the product logged last, the badges shown), and push
///   (the server deleted the devices: `unregister()` and the owner forgotten when it is this account's, no request).
///   Then, when the session is still this account's (`session.userId` is the account's or `nil`), the login's word is
///   `settings.delete.done` in the ACCOUNT's language (`AppModel.loginWord`), and the session ends with
///   `Session.end()`: no logout is sent (nothing left to log out of), none is owed, no token is asked for. The app is at
///   the login, which speaks the device's language again.
/// - 401 `invalid_credentials`: `settings.delete.wrongPassword` (nothing deleted; still signed in; nothing asked again).
/// - 429: `settings.delete.tooMany` with the whole minutes of `Retry-After`; without it `settings.delete.tooManyLater`.
/// - 500 with the server's own problem document: `settings.delete.serverFailed`.
/// - No answer, 502, 503, 504, a 500 that is not the server's problem document: `settings.delete.noAnswerApp` (the app
///   does not claim either way, and forgets nothing on a guess).
/// - Anything else: the words of `Problems.explain`.
@MainActor
@Observable
public final class DeleteAccountModel {
    @ObservationIgnored public let app: AppModel
    @ObservationIgnored public let accountId: String

    /// The field "Your password". Emptied after every answer.
    public var password = ""
    /// The toggle "I understand …".
    public var confirmed = false
    public private(set) var passwordProblem: Phrase?
    public private(set) var confirmProblem: Phrase?
    public private(set) var message: Phrase?
    public private(set) var isBusy = false

    init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    public func delete() async {
        // NOT BUILT YET
    }
}
