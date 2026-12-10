import Foundation

// When the outbox is sent without the user doing anything (HLD §6 "Background sync"; web:
// `web/src/core/logging/autosync.ts`): at the start, when the connection comes back, and when the app comes to the
// front.
//
// Different from the web core: the events are not the browser's (`online`, `visibilitychange`) but what the app
// target reports into an `AsyncStream`: `NWPathMonitor` (connection back) and `scenePhase` (active, background).
// Those frameworks are Apple-only and are wired in the app target, not here. The background refresh
// (`BGAppRefreshTask`) calls the sync itself and is not an event of this stream.

/// What the app reports.
public enum AppEvent: Sendable, Equatable {
    /// The connection is back (`NWPathMonitor` says `satisfied` after it was not).
    case connectionRestored
    /// The app came to the front (`scenePhase == .active`).
    case becameActive
    /// The app went to the background (`scenePhase == .background`): no sync.
    case enteredBackground
}

/// Runs `sync` at once, and again on `connectionRestored` and `becameActive`, until it is stopped or let go. A failed sync is
/// passed to `onError` (or dropped quietly) and does not stop the next one. A failing `onError` stops nothing either.
///
/// Every trigger starts a sync of its own and does not wait for the one before, as on the web: a sync that hangs
/// until its time limit does not hold back the next event, and the logbook makes overlapping syncs one run.
public final class AutoSync: Sendable {
    private let listening: Task<Void, Never>
    private let stopped: Protected<Bool>

    public init(
        events: AsyncStream<AppEvent>,
        sync: @escaping @Sendable () async throws -> Void,
        onError: (@Sendable (any Error) -> Void)? = nil
    ) {
        let stopped = Protected(false)
        self.stopped = stopped
        let run: @Sendable () -> Void = {
            Task {
                do {
                    try await sync()
                } catch {
                    onError?(error)
                }
            }
        }
        listening = Task {
            run()
            for await event in events {
                // Checked for every event: an event the stream still held when `stop()` was called starts nothing.
                if stopped.withLock({ $0 }) {
                    break
                }
                switch event {
                case .connectionRestored, .becameActive:
                    // Checked again: `stop()` may have come while the loop was waiting for this event.
                    if stopped.withLock({ $0 }) || Task.isCancelled {
                        break
                    }
                    run()
                case .enteredBackground:
                    break
                }
            }
        }
    }

    /// Stops listening. A sync already running is not cancelled.
    public func stop() {
        stopped.withLock { $0 = true }
        listening.cancel()
    }

    /// Let go without `stop()`: stops listening all the same (the task of the stream does not hold this object, so
    /// nothing else would end it).
    deinit {
        stop()
    }
}
