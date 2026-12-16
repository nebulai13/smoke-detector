import Foundation
import SmokeDetectorCore

/// What a background run did. It names nobody: it is the most the app may log of it.
public enum BackgroundSendOutcome: String, Sendable, Equatable {
    /// Everything that waited was taken by the server; nothing is left.
    case sent
    /// There was nothing to send (or nobody to send it for): no request was made.
    case nothingWaits
    /// Something still waits: no connection, no session of the account, a server that failed, a logbook or Keychain
    /// that cannot be read yet, or the system cut the run off. The next run, or the app's next start, tries again.
    case notSent
}

/// Sending the waiting logs in the background (FR-LOG-02, NFR-03; HLD §6 "Background sync", §6.5). iOS starts the app
/// for a moment (`BGAppRefreshTask`); the app only registers the task and asks this what to do.
///
/// The decisions, in this order, each of which ends the run:
/// 1. The account last signed in here (`LastAccountStore`); none: `.nothingWaits`.
/// 2. Its logbook (`Services.logbook(for:)`) has something pending; none: `.nothingWaits`, without a request. A
///    renewal rotates the refresh token, and one cut off by the system can cost the login (issue #61): never without
///    a reason. A logbook that cannot be opened or read (the phone not unlocked since it started): `.notSent`,
///    without a request.
/// 3. The session: used as it is when it is signed in already (the app was only suspended: nothing is renewed),
///    otherwise `Session.restore()`. Not signed in, no connection, a Keychain that cannot be read: `.notSent`.
/// 4. The session's user is the remembered account (NFR-06: one account's logs never go with another's token);
///    otherwise `.notSent`.
/// 5. `Logbook.sync()`. `.sent` when nothing is left pending afterwards, `.notSent` otherwise (an answer that did not
///    come, `Logbook.sync()` answering `.offline`, a server that failed).
///
/// Nothing is shown, nothing is loaded for a screen, and a failure logs nobody out (`Session` decides that alone, on
/// a refused renewal, as it does in the foreground).
///
/// Cancellation (the system's expiration handler cancels the task): the run ends at once with `.notSent`. What is in
/// the air goes on and settles in the logbook only when its answer comes; until then everything stays pending, so
/// no log that was not accepted is lost. The login can be: cut off while the session is renewed, and suspended before the
/// answer comes, the app never learns the new refresh token, and the old one is refused later (issue #61). That is why
/// nothing is renewed unless something waits.
public final class BackgroundSend: Sendable, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    private let services: Services
    private let lastAccount: any LastAccountStore

    public init(services: Services, lastAccount: any LastAccountStore) {
        self.services = services
        self.lastAccount = lastAccount
    }

    /// Whether a background run is worth asking the system for: logs wait for the remembered account, or its logbook
    /// cannot be read now (the phone not unlocked since it started), which is "cannot tell". Sends nothing.
    public func isWanted() async -> Bool {
        guard let account = lastAccount.lastAccount() else {
            return false
        }
        guard let logbook = try? services.logbook(for: account), let pending = try? await logbook.pending() else {
            return true
        }
        return pending > 0
    }

    public func run() async -> BackgroundSendOutcome {
        guard let account = lastAccount.lastAccount() else {
            return .nothingWaits
        }
        guard let logbook = try? services.logbook(for: account), let pending = try? await logbook.pending() else {
            return .notSent
        }
        guard pending > 0 else {
            return .nothingWaits
        }
        let session = services.session
        if session.status != .signedIn {
            guard let status = await Self.unlessCancelled({ try await session.restore() }), status == .signedIn else {
                return .notSent
            }
        }
        guard session.userId == account, !Task.isCancelled else {
            return .notSent
        }
        guard await Self.unlessCancelled({ try await logbook.sync() }) != nil else {
            return .notSent
        }
        return (try? await logbook.pending()) == 0 ? .sent : .notSent
    }

    public var description: String { "BackgroundSend" }
    public var debugDescription: String { description }
    public var customMirror: Mirror { Mirror(self, children: [:]) }

    /// The answer of `work`; `nil` when it throws, or as soon as the task is cancelled (also before it began, then
    /// without starting it). `work` runs on in that case: `Session` and `Logbook` run their requests in tasks of their
    /// own and keep what they have not settled.
    private static func unlessCancelled<T: Sendable>(_ work: @escaping @Sendable () async throws -> T) async -> T? {
        if Task.isCancelled {
            return nil
        }
        let first = FirstOf<T?>()
        return await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                first.waiting(continuation)
                Task {
                    first.answer(try? await work())
                }
            }
        } onCancel: {
            first.answer(nil)
        }
    }
}

/// Resumes its continuation once, with the first answer, whichever comes first: the continuation or the answer (a
/// cancellation can arrive before the continuation is made).
///
/// `@unchecked Sendable`: its fields are only read and written while `lock` is held, and the continuation is
/// resumed outside the lock, exactly once (it is taken out of the field under the lock first).
private final class FirstOf<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<T, Never>?
    private var result: T?
    private var answered = false

    func waiting(_ continuation: CheckedContinuation<T, Never>) {
        lock.lock()
        guard answered, let result else {
            self.continuation = continuation
            lock.unlock()
            return
        }
        lock.unlock()
        continuation.resume(returning: result)
    }

    func answer(_ value: T) {
        lock.lock()
        guard !answered else {
            lock.unlock()
            return
        }
        answered = true
        result = value
        let continuation = self.continuation
        self.continuation = nil
        lock.unlock()
        continuation?.resume(returning: value)
    }
}
