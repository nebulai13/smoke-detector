import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The system cuts a background run off when its time is up (the task's expiration handler cancels it): the run must
// end at once, and whatever the server has not accepted stays in the logbook for the next time (FR-LOG-02, NFR-03).

final class BackgroundSendCancellationTests: XCTestCase {
    func test_NFR_03_a_run_cut_off_by_the_system_ends_at_once_and_keeps_what_was_not_accepted() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        let gate = Gate()
        phone.transport.on("POST", "/logs/sync") { _ in
            await gate.wait()
            throw ConnectionLost()
        }
        let sender = BackgroundSend(services: phone.services(), lastAccount: phone.lastAccount)

        let run = Task { await sender.run() }
        let inTheAir = await eventually { phone.count("POST", "/logs/sync") == 1 }
        XCTAssertTrue(inTheAir)
        run.cancel()
        let outcome = await run.value

        XCTAssertEqual(outcome, .notSent)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
        await gate.open()
    }

    func test_NFR_03_a_run_cancelled_before_it_starts_sends_nothing() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        let sender = BackgroundSend(services: phone.services(), lastAccount: phone.lastAccount)

        let run = Task {
            withUnsafeCurrentTask { $0?.cancel() }
            return await sender.run()
        }
        let outcome = await run.value

        XCTAssertEqual(outcome, .notSent)
        XCTAssertEqual(phone.transport.sent.count, 0)
        XCTAssertEqual(try phone.device.tokens.refreshToken(), "refresh-0")
    }
}
