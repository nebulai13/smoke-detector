// What the screens keep on the device, behind protocols (the app: `UserDefaults`; the tests: fakes). The refresh
// token (Keychain), the note "a logout is owed" (`DeviceFlags`) and the logbook (`LogbookStore`) are the core's.

/// The account last signed in on this device (FR-LOG-02, NFR-03; HLD §6.2 "Starting without a connection"; web:
/// `web/src/app/lastAccount.ts`, `localStorage` key `smoke-detector.last-account`). Its id and NOTHING else: no name,
/// no address, no product.
///
/// Who writes it: `AppModel`, whenever a signed-in start has loaded the account (`GET /me`), so another account that
/// signs in here replaces it. Who removes it: `AppModel`, whenever the session's status becomes `signedOut` (a logout,
/// a refused renewal, a logout still owed at the start, `Session.end()`), and only then. A start without a connection
/// leaves the status `unknown` and keeps it.
///
/// Synchronous, like `UserDefaults`. A storage that cannot be read answers `nil`: then there is no offline start.
public protocol LastAccountStore: Sendable {
    /// The id of the account last signed in here; `nil` when there is none.
    func lastAccount() -> String?
    func remember(_ userId: String)
    /// Removing when there is none is no error.
    func forget()
}

/// What the app keeps on the device for one account besides its logbook (web: `forgetAccountOnDevice` in
/// `web/src/app/deviceMemory.ts`: the product logged last, the badges shown). Nothing of the kind exists on iOS in this
/// slice; the dashboard and the progress screen will keep theirs behind this protocol, and a logout forgets it here.
public protocol AccountDeviceData: Sendable {
    /// Forgets everything the device keeps for the account. Never throws: a logout must go on.
    func forget(userId: String) async
}
