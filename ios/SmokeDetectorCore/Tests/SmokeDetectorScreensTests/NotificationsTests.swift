import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Notifications on the device (SRS FR-NOTIF-01, FR-NOTIF-03, LEG-03, NFR-03; HLD §4.15, §6.2), ported from
// `web/src/app/web-push.test.tsx` (the model of the rules: the permission on a button only; nobody inherits somebody
// else's registration; removed at logout, first), one test per web test in the same order.
//
// Adapted: the browser's permission, service worker and push manager → `PushPermission` and `PushRegistration` (the
// app's `UNUserNotificationCenter` and `registerForRemoteNotifications`), `localStorage`'s device id and push account →
// `DeviceIdentity` and `PushOwnerStore`; `platform: "web"` with a subscription → `platform: "ios"` with the APNs token.
// The part is `SettingsModel.device`; "Notifications in this browser" → `settings.device.*` (the app's own words).
// Dropped, with their native counterpart:
// - "a browser that cannot do it is told so" (every iPhone can) → "when the system gives no device token, nothing is
//   registered and it says so".
// - "a server without a key for it" (APNs needs no key of the server in the app) → opening asks nothing of the server
//   either (the next test).
// The tap on a notification (the web's worker, `sw/push.ts`) → `PushTarget` and `AppModel.openNotification(type:)`
// (new tests at the end).

/// The settings opened with these push parts (the device part answered).
@MainActor
private func openWithPush(_ phone: Phone, _ push: FakePush, me: JSONValue = member(), file: StaticString = #filePath, line: UInt = #line) async throws -> (AppModel, DeviceNotificationsModel) {
    let (app, model, _) = try await openSettings(phone, me: me, push: push.setup, file: file, line: line)
    return (app, model.device)
}

/// The dashboard of an app with these push parts, ready to log out.
@MainActor
private func dashboardWithPush(_ phone: Phone, _ push: FakePush) async throws -> (AppModel, DashboardModel) {
    phone.givenADashboard()
    let app = phone.app()
    app.push = push.setup
    await app.start()
    let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
    await model.open()
    return (app, model)
}

final class NotificationsTests: XCTestCase {
    @MainActor
    func test_FR_NOTIF_01_when_the_system_gives_no_device_token_nothing_is_registered_and_it_says_so() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(registration: FakePushRegistration(failing: true))
        let (_, device) = try await openWithPush(phone, push)

        await device.turnOn()

        XCTAssertEqual(device.message.first, Phrase(.settingsPushNotOn))
        XCTAssertEqual(device.state, .off)
        XCTAssertEqual(devices.calls, [])
        XCTAssertNil(push.owner.owner())
    }

    @MainActor
    func test_FR_NOTIF_01_opening_the_settings_asks_the_system_for_nothing_the_permission_is_asked_on_the_button_only() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush()
        let (_, device) = try await openWithPush(phone, push)

        XCTAssertEqual(device.state, .off)
        XCTAssertTrue(device.canTurnOn)
        XCTAssertEqual(device.statusWords, Phrase(.settingsDeviceOff))
        XCTAssertEqual(push.permission.questions, 0)
        XCTAssertEqual(push.registration.calls, [])
        XCTAssertEqual(devices.calls, [])
    }

    @MainActor
    func test_FR_NOTIF_01_turning_them_on_asks_for_the_permission_gets_the_token_and_registers_the_device() async throws {
        let phone = Phone()
        let push = FakePush()
        let ownerWhenRegistered = Locked<String?>("not asked")
        let devices = phone.givenDevices(register: {
            ownerWhenRegistered.value = push.owner.owner()
            return Reply.noContent()
        })
        let (_, device) = try await openWithPush(phone, push)

        await device.turnOn()

        XCTAssertEqual(device.state, .on)
        XCTAssertEqual(device.statusWords, Phrase(.settingsDeviceOn))
        XCTAssertEqual(push.permission.questions, 1)
        // Whose choice it is, is written down before the server is asked.
        XCTAssertEqual(ownerWhenRegistered.value, anna)
        XCTAssertEqual(devices.calls, ["register"])
        XCTAssertEqual(devices.bodies.first ?? nil, ["deviceId": .string(DEVICE_ID), "platform": "ios", "token": .string(APNS_TOKEN)])
        XCTAssertTrue(device.canTurnOff)
        XCTAssertEqual(push.owner.owner(), anna)
        // The token is a credential: never printed.
        XCTAssertFalse("\(DeviceRegistration(deviceId: DEVICE_ID, token: APNS_TOKEN))".contains(APNS_TOKEN))
    }

    @MainActor
    func test_FR_NOTIF_01_when_the_system_does_not_allow_it_nothing_is_registered_and_the_screen_says_where_to_change_it() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(answer: .denied))
        let (_, device) = try await openWithPush(phone, push)

        await device.turnOn()

        XCTAssertEqual(device.state, .denied)
        XCTAssertEqual(device.statusWords, Phrase(.settingsDeviceDenied))
        XCTAssertTrue(try words([.settingsDeviceDenied])[0].contains("Settings app"))
        XCTAssertEqual(push.registration.calls, [])
        XCTAssertEqual(devices.calls, [])
        XCTAssertFalse(device.canTurnOn)
    }

    @MainActor
    func test_FR_NOTIF_01_a_system_that_said_no_before_is_not_asked_at_all() async throws {
        let phone = Phone()
        phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.denied))
        let (_, device) = try await openWithPush(phone, push)

        XCTAssertEqual(device.state, .denied)
        XCTAssertFalse(device.canTurnOn)
        XCTAssertEqual(push.permission.questions, 0)
    }

    @MainActor
    func test_FR_NOTIF_01_when_the_server_does_not_take_the_device_the_registration_is_ended_again_and_the_screen_says_it_did_not_work() async throws {
        let phone = Phone()
        phone.givenDevices(register: { Reply.problem(503, "service_unavailable") })
        let push = FakePush()
        let (_, device) = try await openWithPush(phone, push)

        await device.turnOn()

        XCTAssertEqual(device.message, [Phrase(.settingsPushNotOn), Phrase(.problemServer)])
        XCTAssertEqual(push.registration.calls, ["register", "unregister"])
        XCTAssertNil(push.owner.owner())
        XCTAssertEqual(device.state, .off)
        XCTAssertTrue(device.canTurnOn)
    }

    @MainActor
    func test_FR_NOTIF_01_a_device_that_is_on_already_shows_it_and_is_registered_again_for_this_account() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))

        let (_, device) = try await openWithPush(phone, push)

        XCTAssertEqual(device.state, .on)
        let registered = await eventually { devices.calls == ["register"] }
        XCTAssertTrue(registered, "calls: \(devices.calls)")
        XCTAssertEqual(devices.bodies.first??["deviceId"], .string(DEVICE_ID))
        XCTAssertEqual(devices.bodies.first??["platform"], "ios")
    }

    @MainActor
    func test_FR_NOTIF_01_turning_them_off_removes_the_device_from_the_server_and_ends_the_registration() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        let (_, device) = try await openWithPush(phone, push)
        XCTAssertEqual(device.state, .on)

        await device.turnOff()

        XCTAssertEqual(device.state, .off)
        XCTAssertEqual(devices.calls.last, "remove")
        XCTAssertEqual(devices.bodies.last ?? nil, ["deviceId": .string(DEVICE_ID)])
        XCTAssertEqual(push.registration.calls.last, "unregister")
        XCTAssertFalse(push.registration.isRegisteredNow)
        XCTAssertNil(push.owner.owner())
    }

    @MainActor
    func test_FR_NOTIF_01_NFR_03_logging_out_removes_the_device_first_so_that_nobody_gets_the_notifications_of_who_was_here_before() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        let (app, dashboard) = try await dashboardWithPush(phone, push)

        await dashboard.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(devices.calls.filter { $0 != "register" }, ["remove", "logout"])
        XCTAssertEqual(push.registration.calls.last, "unregister")
        XCTAssertNil(push.owner.owner())
    }

    @MainActor
    func test_FR_NOTIF_01_logging_out_works_all_the_same_when_the_device_cannot_be_removed_and_the_registration_is_ended() async throws {
        let phone = Phone()
        phone.givenDevices(remove: { throw ConnectionLost() })
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        let (app, dashboard) = try await dashboardWithPush(phone, push)

        await dashboard.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(push.registration.calls.last, "unregister")
        XCTAssertNil(push.owner.owner())
    }

    @MainActor
    func test_LEG_03_FR_NOTIF_01_a_registration_that_somebody_else_turned_on_on_this_device_is_not_taken_over_it_is_ended() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(bob))
        phone.givenADashboard()
        let app = phone.app()
        app.push = push.setup

        await app.start()

        let ended = await eventually { push.registration.calls == ["unregister"] }
        XCTAssertTrue(ended, "calls: \(push.registration.calls)")
        XCTAssertEqual(devices.calls, [])
        XCTAssertEqual(push.permission.questions, 0)
        XCTAssertNil(push.owner.owner())
    }

    @MainActor
    func test_LEG_03_FR_NOTIF_01_a_registration_nobody_is_remembered_for_is_not_taken_over_either() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true))

        let (_, device) = try await openWithPush(phone, push)

        XCTAssertEqual(device.state, .off)
        XCTAssertTrue(push.registration.calls.contains("unregister"))
        XCTAssertFalse(push.registration.calls.contains("register"))
        XCTAssertEqual(devices.calls, [])
    }

    @MainActor
    func test_FR_NOTIF_01_at_the_start_of_the_app_the_own_registration_is_registered_again_without_opening_the_settings() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        phone.givenADashboard()
        let app = phone.app()
        app.push = push.setup

        await app.start()

        let registered = await eventually { devices.calls == ["register"] }
        XCTAssertTrue(registered, "calls: \(devices.calls)")
        XCTAssertEqual(push.permission.questions, 0)
    }

    @MainActor
    func test_NFR_03_a_logout_that_overtakes_the_registration_of_the_start_is_not_undone_by_it() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let gate = Gate()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true, gate: gate), owner: FakePushOwner(anna))
        let (app, dashboard) = try await dashboardWithPush(phone, push)
        let asked = await eventually { push.registration.calls.contains("register") }
        XCTAssertTrue(asked, "the start did not ask for the token")

        await dashboard.logOut()
        await waitForRoute(app, .login)
        await gate.open()
        try await Task.sleep(for: .milliseconds(100))

        XCTAssertTrue(devices.calls.contains("logout"))
        let afterLogout = devices.calls.drop { $0 != "logout" }.dropFirst()
        XCTAssertFalse(afterLogout.contains("register"), "calls: \(devices.calls)")
        if let lastRemove = devices.calls.lastIndex(of: "remove") {
            XCTAssertFalse(devices.calls[(lastRemove + 1)...].contains("register"), "calls: \(devices.calls)")
        }
    }

    @MainActor
    func test_FR_NOTIF_01_logging_out_on_a_device_without_notifications_asks_the_server_for_nothing_about_devices() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let push = FakePush()
        let (app, dashboard) = try await dashboardWithPush(phone, push)

        await dashboard.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(devices.calls, ["logout"])
    }

    @MainActor
    func test_FR_ACC_09_in_German() async throws {
        let phone = Phone()
        phone.givenDevices()
        let push = FakePush()
        let (app, device) = try await openWithPush(phone, push, me: member(locale: "de"))
        XCTAssertEqual(app.language, .de)
        XCTAssertEqual(try device.statusWords.map { try words($0, "de") }, "Dieses Gerät zeigt keine Mitteilungen der App.")
        XCTAssertEqual(try words([.settingsDeviceTurnOn], "de"), ["Mitteilungen auf diesem Gerät einschalten"])

        await device.turnOn()

        XCTAssertEqual(try device.statusWords.map { try words($0, "de") }, "Dieses Gerät zeigt Mitteilungen der App.")
        XCTAssertEqual(try words([.settingsDeviceTurnOff], "de"), ["Mitteilungen auf diesem Gerät ausschalten"])
    }

    // MARK: New: a tapped notification (the web's worker, `sw/push.ts`)

    func test_FR_NOTIF_01_a_tapped_notification_leads_to_the_screen_of_its_type_by_the_type_alone() {
        let expected: [String?: Route] = [
            "check_in_reminder": .home, "streak_at_risk": .home, "nudge": .home,
            "duel_invitation": .duels, "duel_started": .duels, "duel_result": .duels,
            "league_overtaken": .leagues, "reaction": .feed, "badge_earned": .progress,
            "moon_landing": .home, "constructor": .home, "": .home, nil: .home,
        ]
        for (type, route) in expected {
            XCTAssertEqual(PushTarget.route(forType: type), route, "\(String(describing: type))")
        }
    }

    @MainActor
    func test_FR_NOTIF_01_a_tapped_notification_opens_its_screen_through_the_guards() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let app = phone.app()
        await app.start()

        app.openNotification(type: "reaction")
        XCTAssertEqual(app.route, .feed)
        app.openNotification(type: "duel_result")
        XCTAssertEqual(app.route, .duels)

        let signedOut = Phone().app()
        await signedOut.start()
        signedOut.openNotification(type: "badge_earned")
        XCTAssertEqual(signedOut.route, .login)
    }
}
