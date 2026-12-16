import Foundation

/// State that several tasks and threads share, behind a lock.
///
/// A lock and not an actor, because the parts that use it answer synchronously (`Session.status`, `Session.end()`,
/// `Services.logbook(for:)`): an actor would make every one of them `async`. `Mutex` of the Synchronization module
/// would do the same, but needs iOS 18 / macOS 15, and the package supports iOS 17 / macOS 14.
///
/// Rule for every user: never `await` while holding the lock (the closure is synchronous, so it cannot), and never
/// call code of somebody else (a listener, a callback) inside it.
final class Protected<State>: @unchecked Sendable {
    private let lock = NSLock()
    private var state: State

    init(_ state: State) {
        self.state = state
    }

    func withLock<Result>(_ body: (inout State) throws -> Result) rethrows -> Result {
        lock.lock()
        defer { lock.unlock() }
        return try body(&state)
    }
}
