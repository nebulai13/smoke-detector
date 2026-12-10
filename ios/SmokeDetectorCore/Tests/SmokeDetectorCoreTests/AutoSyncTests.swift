import Foundation
import SmokeDetectorCore
import XCTest

// When the outbox is sent without the user doing anything (HLD §6 "Background sync"), ported from
// `web/src/core/logging/autosync.test.ts`, one test per web test, in the same order. Adapted: the browser's
// `online` and `visibilitychange` events are `AppEvent`s the app reports (`NWPathMonitor`, `scenePhase`).

private struct TheServerIsDown: Error, Equatable {}

/// The events of the app, as the app target will report them.
private func appEvents() -> (AsyncStream<AppEvent>, AsyncStream<AppEvent>.Continuation) {
    let (stream, continuation) = AsyncStream.makeStream(of: AppEvent.self)
    return (stream, continuation)
}

final class AutoSyncTests: XCTestCase {
    func test_NFR_03_syncs_when_it_starts_when_the_connection_comes_back_and_when_the_app_comes_to_the_front() async throws {
        let (events, app) = appEvents()
        let syncs = Locked(0)
        let autoSync = AutoSync(events: events, sync: { syncs.withLock { $0 += 1 } })
        let started = await eventually { syncs.value == 1 }
        XCTAssertTrue(started, "no sync at the start")

        app.yield(.connectionRestored)
        let reconnected = await eventually { syncs.value == 2 }
        XCTAssertTrue(reconnected, "no sync when the connection came back")

        app.yield(.enteredBackground)
        try await Task.sleep(for: .milliseconds(20))
        XCTAssertEqual(syncs.value, 2)
        app.yield(.becameActive)
        let inFront = await eventually { syncs.value == 3 }
        XCTAssertTrue(inFront, "no sync when the app came to the front")

        autoSync.stop()
    }

    func test_stops_listening_when_it_is_stopped() async throws {
        let (events, app) = appEvents()
        let syncs = Locked(0)
        let autoSync = AutoSync(events: events, sync: { syncs.withLock { $0 += 1 } })
        let started = await eventually { syncs.value == 1 }
        XCTAssertTrue(started, "no sync at the start")

        autoSync.stop()
        app.yield(.connectionRestored)
        app.yield(.enteredBackground)
        app.yield(.becameActive)
        try await Task.sleep(for: .milliseconds(20))

        XCTAssertEqual(syncs.value, 1)
    }

    func test_NFR_03_a_sync_that_fails_is_reported_and_does_not_stop_the_next_one() async throws {
        let (events, app) = appEvents()
        let syncs = Locked(0)
        let failures = Locked<[String]>([])
        let autoSync = AutoSync(
            events: events,
            sync: {
                let number = syncs.withLock { count -> Int in
                    count += 1
                    return count
                }
                if number == 1 {
                    throw TheServerIsDown()
                }
            },
            onError: { error in failures.withLock { $0.append(String(describing: error)) } }
        )
        let reported = await eventually { failures.value.count == 1 }
        XCTAssertTrue(reported, "the failure was not reported")

        app.yield(.connectionRestored)
        let again = await eventually { syncs.value == 2 }
        XCTAssertTrue(again, "no sync after the failure")

        XCTAssertEqual(failures.value, [String(describing: TheServerIsDown())])
        autoSync.stop()
    }

    // Audit finding 13.

    func test_NFR_03_an_auto_sync_that_is_let_go_without_stop_stops_listening() async throws {
        let (events, app) = appEvents()
        let syncs = Locked(0)
        var autoSync: AutoSync? = AutoSync(events: events, sync: { syncs.withLock { $0 += 1 } })
        let started = await eventually { syncs.value == 1 }
        XCTAssertTrue(started, "no sync at the start")

        autoSync = nil
        XCTAssertNil(autoSync)
        app.yield(.connectionRestored)
        app.yield(.becameActive)
        try await Task.sleep(for: .milliseconds(50))

        XCTAssertEqual(syncs.value, 1, "an AutoSync that nobody holds any more still synced")
    }
}
