import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Which haptics the dashboard plays (FR-GAME-06, FR-LOG-06, NFR-09; BRAND.md). Which ones, and in which order, is
// decided here; the app turns each into the system's generator. No sound: no sound file exists yet (OQ-1).

final class HapticsTests: XCTestCase {
    func test_FR_LOG_01_a_saved_log_is_one_light_tap() {
        XCTAssertEqual(Haptic.logged, .light)
    }

    func test_FR_GAME_06_a_check_in_plays_one_haptic_per_event_in_the_order_of_the_answer() {
        let events: [DayEventType] = [.checkedIn, .underLimitDay, .streakExtended, .levelUp]
        XCTAssertEqual(Haptic.celebration(events, reduceMotion: false), [.light, .medium, .medium, .success])
    }

    func test_FR_GAME_06_every_event_the_contract_knows_has_a_haptic_and_none_is_a_warning() {
        for event in DayEventType.allCases {
            XCTAssertEqual(Haptic.celebration([event], reduceMotion: false).count, 1, "\(event)")
        }
        // FR-LOG-06: there is nothing negative to play at all.
        XCTAssertEqual(Set(Haptic.allCases), [.light, .medium, .success])
    }

    func test_NFR_09_with_reduce_motion_a_celebration_is_one_tap() {
        XCTAssertEqual(Haptic.celebration([.checkedIn, .underLimitDay, .levelUp], reduceMotion: true), [.success])
        XCTAssertEqual(Haptic.celebration([.checkedIn], reduceMotion: true), [.light])
    }

    func test_FR_GAME_06_no_event_plays_nothing() {
        XCTAssertEqual(Haptic.celebration([], reduceMotion: false), [])
        XCTAssertEqual(Haptic.celebration([], reduceMotion: true), [])
    }

    /// The tap says "saved on this device", so it must not wait for the server (a slow network answers seconds later).
    @MainActor
    func test_FR_LOG_01_a_log_counts_as_kept_before_the_server_answers() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let gate = Gate()
        phone.transport.on("POST", "/logs/sync") { _ in
            await gate.wait()
            throw ConnectionLost()
        }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await model.open()
        XCTAssertEqual(model.keptLogs, 0)

        let logging = await whileOnItsWay({ await model.log() }, until: { model.keptLogs == 1 })

        XCTAssertEqual(model.keptLogs, 1, "not said before the answer of the server")
        await gate.open()
        await logging.value
        XCTAssertEqual(model.keptLogs, 1)
    }

    @MainActor
    func test_FR_LOG_01_a_log_the_device_could_not_keep_is_not_said_to_be_kept() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let knobs = StoreKnobs()
        knobs.cannotOpen.value = true
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        await app.start()
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await model.open()

        await model.log()

        XCTAssertEqual(model.message, Phrase(.dashboardNotKept))
        XCTAssertEqual(model.keptLogs, 0)
    }
}
