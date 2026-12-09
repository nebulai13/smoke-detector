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

/// Runs `sync` at once, and again on `connectionRestored` and `becameActive`, until it is stopped. A failed sync is
/// passed to `onError` (or dropped quietly) and does not stop the next one. A failing `onError` stops nothing either.
public final class AutoSync: Sendable {
    public init(
        events: AsyncStream<AppEvent>,
        sync: @escaping @Sendable () async throws -> Void,
        onError: (@Sendable (any Error) -> Void)? = nil
    ) {
        // NOT BUILT YET
    }

    /// Stops listening. A sync already running is not cancelled.
    public func stop() {
        // NOT BUILT YET
    }
}
