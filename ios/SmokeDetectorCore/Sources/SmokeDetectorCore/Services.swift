import Foundation

// What the screens work with (web: `web/src/app/services.ts`): one session, the API, the API of one account, and
// the logbook of each user.
//
// Different from the web: the logbook's storage comes from `makeLogbookStore` (in the app: a SwiftData store per
// user; in the tests: `InMemoryLogbookStore`) instead of an IndexedDB database named after the user. Removing a
// logbook (the web's `removeLogbook`) and the "account last signed in here" (`lastAccount.ts`) come with the
// screens.

public final class Services: Sendable {
    /// The one session of the app.
    public let session: Session
    /// The API for what belongs to nobody in particular (the consent versions, the login screens).
    public let api: API

    private let baseURL: URL
    private let transport: any HTTPTransport
    private let timeout: Duration

    /// - Parameter makeLogbookStore: Opens the storage of one user's logbook, given the user id. Every user has a
    ///   logbook of their own: what one user has not sent yet is never sent with another user's token.
    public init(
        baseURL: URL,
        transport: any HTTPTransport,
        tokenStore: any TokenStore,
        flags: any DeviceFlags,
        timeout: Duration = .seconds(30),
        makeLogbookStore: @escaping @Sendable (String) throws -> any LogbookStore
    ) {
        // Only the wiring; what the parts do is not built yet.
        self.baseURL = baseURL
        self.transport = transport
        self.timeout = timeout
        session = Session(baseURL: baseURL, transport: transport, tokenStore: tokenStore, flags: flags, timeout: timeout)
        api = API(baseURL: baseURL, session: session, transport: transport, timeout: timeout)
    }

    /// The API for what belongs to one account (its dashboard, its days, its logbook): a request is not sent when
    /// the session's token is somebody else's (`WrongAccountError`). The same instance for the same user.
    public func api(for userId: String) -> API {
        // NOT BUILT YET: not kept per user yet.
        API(baseURL: baseURL, session: session, transport: transport, timeout: timeout, asUser: userId)
    }

    /// The logbook of the user on this device (`makeLogbookStore`, bound to `api(for:)`), made once per user and
    /// kept: its `sync()` runs once at a time, also when the foreground and a background refresh ask at the same
    /// moment. Throws what `makeLogbookStore` throws; the next call tries again.
    public func logbook(for userId: String) throws -> Logbook {
        throw NotBuiltYet()
    }
}
