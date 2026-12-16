import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What the final audit of slice 4 found (G1 to G9). Two existing tests were changed with it:
// `LogoutErasureTests…a_logbook_that_cannot_be_opened…` (G1 changes its rule) and the first-sync test of
// `DashboardThirdAuditTests` (G7c: it asserts the count too). Nothing here sleeps to prove a point: a fake's answer is
// held behind a `Gate` and released.

/// The system's permission whose question is held until the test opens `gate`; its state can be set.
final class HeldPushPermission: PushPermission, @unchecked Sendable {
    let state: Locked<PushPermissionState>
    private let answer: PushPermissionState
    private let asked = Locked(0)
    let gate = Gate()

    init(_ state: PushPermissionState = .notAsked, answer: PushPermissionState = .allowed) {
        self.state = Locked(state)
        self.answer = answer
    }

    var questions: Int { asked.value }

    func current() async -> PushPermissionState { state.value }

    func ask() async -> PushPermissionState {
        asked.withLock { $0 += 1 }
        await gate.wait()
        state.value = answer
        return answer
    }
}

private let inviteURL = URL(string: INVITE_URL)!

/// A directory of its own for logbook files, removed (permissions restored) by `tearDown`.
private func logbookDirectory() throws -> URL {
    let directory = FileManager.default.temporaryDirectory.appendingPathComponent("final-audit-\(UUID().uuidString)", isDirectory: true)
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    return directory
}

final class FinalAuditTests: XCTestCase {
    private var directories: [URL] = []

    override func tearDownWithError() throws {
        for directory in directories {
            try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path)
            for name in (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? [] {
                try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: directory.appendingPathComponent(name).path)
            }
            try? FileManager.default.removeItem(at: directory)
        }
    }

    // MARK: G1: a logbook that cannot be opened is erased all the same

    /// An app over real logbook files in `directory`, with the seam set to the file store's erasure; Anna has a logbook
    /// file there that cannot be read (so it cannot be opened).
    @MainActor
    private func appOverUnreadableLogbook(_ phone: Phone, reporter: FakeStorageReporter) async throws -> (AppModel, URL) {
        let directory = try logbookDirectory()
        directories.append(directory)
        let store = try FileLogbookStore(userId: anna, directory: directory)
        try await store.enqueue(LogItem(id: "0193a000-0000-7000-8000-000000000001", smokedAt: "2026-12-02T08:00:00Z", productType: .cigarette, count: 1), markKnown: false)
        let file = FileLogbookStore.file(of: anna, in: directory)
        try FileManager.default.setAttributes([.posixPermissions: 0o000], ofItemAtPath: file.path)
        if FileManager.default.isReadableFile(atPath: file.path) {
            throw XCTSkip("running as root: file permissions do not stop a read here")
        }
        let services = Services(baseURL: baseURL, transport: phone.device.transport, tokenStore: phone.device.tokens, flags: phone.device.flags) { userId in
            try FileLogbookStore(userId: userId, directory: directory)
        }
        let app = AppModel(services: services, lastAccount: phone.lastAccount, accountData: phone.accountData, language: .en, timeZone: "Europe/Vienna")
        app.storageReporter = reporter
        app.eraseLogbookFiles = { userId in try FileLogbookStore.erase(userId: userId, directory: directory) }
        return (app, directory)
    }

    @MainActor
    func test_NFR_03_at_the_logout_a_logbook_file_that_cannot_be_read_is_deleted_and_nothing_is_reported() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let reporter = FakeStorageReporter()
        let (app, directory) = try await appOverUnreadableLogbook(phone, reporter: reporter)
        await app.start()

        await app.logOut()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: directory.path), [], "the account's logbook file is still on the device")
        XCTAssertEqual(reporter.reports, [])
    }

    @MainActor
    func test_NFR_03_when_the_files_really_stay_the_failure_is_reported_and_the_logout_goes_on() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let reporter = FakeStorageReporter()
        let (app, directory) = try await appOverUnreadableLogbook(phone, reporter: reporter)
        await app.start()
        // Nothing in the directory can be deleted now.
        try FileManager.default.setAttributes([.posixPermissions: 0o500], ofItemAtPath: directory.path)

        await app.logOut()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(phone.count("POST", "/auth/logout"), 1)
        XCTAssertEqual(reporter.reports, [.eraseFailed])
        XCTAssertTrue(FileManager.default.fileExists(atPath: FileLogbookStore.file(of: anna, in: directory).path))
    }

    @MainActor
    func test_FR_ACC_08_after_the_deletion_a_logbook_file_that_cannot_be_read_is_deleted() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenSettings()
        _ = phone.givenDeletionAnswers { Reply.noContent() }
        let reporter = FakeStorageReporter()
        let (app, directory) = try await appOverUnreadableLogbook(phone, reporter: reporter)
        await app.start()
        app.show(.settings)
        let model = try XCTUnwrap(SettingsModel(app: app))
        await model.open()
        model.deletion.password = "correct horse battery"
        model.deletion.confirmed = true

        await model.deletion.delete()

        await waitForRoute(app, .login)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: directory.path), [], "the deleted account's logbook file is still on the device")
        XCTAssertEqual(reporter.reports, [])
    }

    // MARK: G2: a session that ends by itself

    @MainActor
    func test_FR_NOTIF_01_a_session_that_ends_by_itself_ends_the_devices_registration_and_keeps_the_logbook() async throws {
        let phone = Phone()
        phone.givenADashboard()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        phone.givenNoConnectionForLogs()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        let knobs = StoreKnobs()
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        app.push = push.setup
        await app.start()
        let renewed = await eventually { devices.calls == ["register"] }
        XCTAssertTrue(renewed)

        // The server refuses the next renewal: the session is over.
        phone.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }
        _ = try? await app.services.session.refresh()

        await waitForRoute(app, .login)
        let ended = await eventually { push.registration.calls.last == "unregister" }
        XCTAssertTrue(ended, "the phone still shows the notifications of an account whose session is over: \(push.registration.calls)")
        XCTAssertNil(push.owner.owner())
        // What waits to be sent survives until the person signs in again.
        XCTAssertEqual(knobs.erasures, [])
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    // MARK: G3: a registration on its way and a logout

    @MainActor
    private func settingsWithHeldQuestion(_ phone: Phone, registration: FakePushRegistration = FakePushRegistration(), owner: FakePushOwner = FakePushOwner()) async throws -> (AppModel, SettingsModel, HeldPushPermission, DeviceServer) {
        let devices = phone.givenDevices()
        let permission = HeldPushPermission()
        let setup = PushSetup(permission: permission, registration: registration, device: FakeDeviceIdentity(), owner: owner)
        let (app, model, _) = try await openSettings(phone, push: setup)
        return (app, model, permission, devices)
    }

    @MainActor
    func test_NFR_03_a_turn_on_still_waiting_for_the_systems_question_sends_nothing_after_the_logout() async throws {
        let phone = Phone()
        let owner = FakePushOwner()
        let (app, model, permission, devices) = try await settingsWithHeldQuestion(phone, owner: owner)
        let turning = await whileOnItsWay({ await model.device.turnOn() }, until: { permission.questions == 1 })

        await app.logOut()
        await permission.gate.open()
        await turning.value

        XCTAssertFalse(devices.calls.contains("register"), "calls: \(devices.calls)")
        XCTAssertNil(owner.owner(), "the account that left is remembered as the owner")
    }

    @MainActor
    func test_NFR_03_a_turn_on_of_the_account_that_left_neither_registers_for_it_nor_ends_the_next_accounts_registration() async throws {
        let phone = Phone()
        let owner = FakePushOwner()
        let registration = FakePushRegistration()
        let (app, model, permission, devices) = try await settingsWithHeldQuestion(phone, registration: registration, owner: owner)
        let turning = await whileOnItsWay({ await model.device.turnOn() }, until: { permission.questions == 1 })
        await app.logOut()

        // Bob signs in on the same phone and turns notifications on for himself.
        phone.givenAnAccount(member(id: bob))
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(bob))) }
        let login = LoginModel(app: app)
        login.email = "bob@example.org"
        login.password = "correct horse battery"
        await login.logIn()
        await waitForRoute(app, .home)
        _ = try await registration.register()
        owner.setOwner(bob)
        let before = registration.calls.count

        await permission.gate.open()
        await turning.value

        XCTAssertEqual(owner.owner(), bob, "the old attempt wrote or forgot the owner")
        XCTAssertFalse(registration.calls.dropFirst(before).contains("unregister"), "the old attempt ended Bob's registration: \(registration.calls)")
        XCTAssertFalse(devices.calls.contains("register"), "a registration went out for the account that left: \(devices.calls)")
    }

    @MainActor
    func test_FR_NOTIF_01_a_token_that_never_comes_ends_the_turn_on_after_the_time_limit() async throws {
        let phone = Phone()
        phone.givenDevices()
        let gate = Gate()
        var setup = FakePush(registration: FakePushRegistration(gate: gate)).setup
        setup.timeLimit = .milliseconds(200)
        let (_, model, _) = try await openSettings(phone, push: setup)
        let done = Locked(false)

        let turning = Task { @MainActor in
            await model.device.turnOn()
            done.value = true
        }
        let ended = await eventually(timeout: .seconds(3)) { done.value }
        await gate.open()
        await turning.value

        XCTAssertTrue(ended, "turning on waits for ever")
        XCTAssertEqual(model.device.message.first, Phrase(.settingsPushNotOn))
        XCTAssertEqual(model.device.state, .off)
    }

    @MainActor
    func test_FR_NOTIF_01_a_registration_that_never_answers_does_not_hold_the_settings() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenSettings()
        phone.givenDevices()
        let gate = Gate()
        // At the start the permission is not given yet, so the start registers nothing; then it is.
        let permission = HeldPushPermission(.notAsked)
        let registration = FakePushRegistration(registered: true, gate: gate)
        var setup = PushSetup(permission: permission, registration: registration, device: FakeDeviceIdentity(), owner: FakePushOwner(anna))
        setup.timeLimit = .milliseconds(200)
        let app = phone.app()
        app.push = setup
        await app.start()
        permission.state.value = .allowed
        app.show(.settings)
        let model = try XCTUnwrap(SettingsModel(app: app))
        let opened = Locked(false)

        let opening = Task { @MainActor in
            await model.open()
            opened.value = true
        }
        let returned = await eventually(timeout: .seconds(3)) { opened.value }
        await gate.open()
        await opening.value

        XCTAssertTrue(returned, "the settings wait for ever for the registration")
        XCTAssertEqual(registration.calls, ["register"])
        XCTAssertEqual(model.device.notice, Phrase(.settingsDeviceNotRegistered))
    }

    // MARK: G4: the start

    @MainActor
    func test_LEG_03_at_the_start_somebody_elses_registration_is_ended_also_for_an_account_without_a_plan() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(newcomer())
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(bob))
        let app = phone.app()
        app.push = push.setup

        await app.start()

        XCTAssertEqual(app.route, .onboarding)
        let ended = await eventually { push.registration.calls == ["unregister"] }
        XCTAssertTrue(ended, "calls: \(push.registration.calls)")
        XCTAssertNil(push.owner.owner())
        XCTAssertEqual(devices.calls, [])
    }

    @MainActor
    func test_FR_NOTIF_01_at_the_start_a_registration_whose_permission_was_taken_back_is_ended_and_the_device_removed() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let devices = phone.givenDevices()
        let push = FakePush(permission: FakePushPermission(.denied), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        let app = phone.app()
        app.push = push.setup

        await app.start()

        let removed = await eventually { devices.calls == ["remove"] }
        XCTAssertTrue(removed, "calls: \(devices.calls)")
        XCTAssertEqual(devices.bodies.first ?? nil, ["deviceId": .string(DEVICE_ID)])
        let ended = await eventually { push.registration.calls == ["unregister"] }
        XCTAssertTrue(ended, "calls: \(push.registration.calls)")
        XCTAssertNil(push.owner.owner())
    }

    // MARK: G5: "on" only when this run's registration succeeded

    @MainActor
    private func settingsAfterAFailedRenewal(_ phone: Phone, registration: FakePushRegistration, devices: DeviceServer, failedWhen: @escaping @MainActor @Sendable () -> Bool) async throws -> SettingsModel {
        phone.givenSomebodyIsSignedIn()
        phone.givenSettings()
        let push = FakePush(permission: FakePushPermission(.allowed), registration: registration, owner: FakePushOwner(anna))
        let app = phone.app()
        app.push = push.setup
        await app.start()
        let tried = await eventually { await MainActor.run { failedWhen() } }
        XCTAssertTrue(tried, "the start did not try to register")
        // Let the start's renewal take its answer in (no time passes: the main actor's queue is run).
        for _ in 0..<50 {
            await Task.yield()
        }
        app.show(.settings)
        let model = try XCTUnwrap(SettingsModel(app: app))
        await model.open()
        return model
    }

    @MainActor
    func test_FR_NOTIF_01_settings_after_a_start_that_got_no_token_do_not_say_on() async throws {
        let phone = Phone()
        let devices = phone.givenDevices()
        let registration = FakePushRegistration(registered: true, failing: true)
        let model = try await settingsAfterAFailedRenewal(phone, registration: registration, devices: devices) { registration.calls.contains("register") }

        XCTAssertNotEqual(model.device.statusWords, Phrase(.settingsDeviceOn), "\"on\" after a renewal that failed")
        XCTAssertEqual(model.device.notice, Phrase(.settingsDeviceNotRegistered))
    }

    @MainActor
    func test_FR_NOTIF_01_settings_after_a_start_whose_registration_the_server_refused_do_not_say_on() async throws {
        let phone = Phone()
        let devices = phone.givenDevices(register: { Reply.problem(503, "service_unavailable") })
        let model = try await settingsAfterAFailedRenewal(phone, registration: FakePushRegistration(registered: true), devices: devices) { devices.calls == ["register"] }

        XCTAssertNotEqual(model.device.statusWords, Phrase(.settingsDeviceOn), "\"on\" after a renewal the server refused")
        XCTAssertEqual(model.device.notice, Phrase(.settingsDeviceNotRegistered))
    }

    // MARK: G6: a tapped notification

    @MainActor
    func test_FR_NOTIF_01_a_notification_tapped_before_the_account_is_known_is_opened_once_it_is() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFeed()
        let app = phone.app()

        app.openNotification(type: "reaction")
        XCTAssertNotEqual(app.route, .login, "the tap threw the user out of the start")
        await app.start()

        XCTAssertEqual(app.route, .feed)
    }

    @MainActor
    func test_FR_NOTIF_01_a_notification_tapped_before_the_start_of_somebody_signed_out_leads_to_the_login_and_is_dropped() async {
        let phone = Phone()
        let app = phone.app()
        app.openNotification(type: "reaction")
        await app.start()
        XCTAssertEqual(app.route, .login)

        phone.givenAnAccount(member())
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(anna))) }
        let login = LoginModel(app: app)
        login.email = "anna@example.org"
        login.password = "correct horse battery"
        await login.logIn()

        await waitForRoute(app, .home)
    }

    @MainActor
    func test_FR_NOTIF_01_a_notification_tapped_at_the_offline_start_changes_nothing() async {
        let phone = Phone(lastAccount: anna)
        phone.givenNoConnection()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .offlineStart(accountId: anna))

        app.openNotification(type: "reaction")

        XCTAssertEqual(app.route, .offlineStart(accountId: anna))
    }

    // MARK: G7: counting after a broken sync

    @MainActor
    func test_FR_LOG_05_a_sync_that_fails_with_a_5xx_after_its_first_batch_and_a_reload_count_no_log_twice() async throws {
        let phone = Phone()
        let server = phone.givenADashboard(today: day(count: 3, limit: 500))
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        let logs = Logbook.syncBatchSize + 1
        for _ in 0..<logs {
            await model.log()
        }
        await waitForCount(model, 3 + logs, 500)

        // The first batch is counted; the second gets a 503.
        let answered = Locked(0)
        phone.transport.on("POST", "/logs/sync") { request in
            guard answered.withLock({ count -> Bool in count += 1; return count == 1 }) else {
                return Reply.problem(503, "service_unavailable")
            }
            guard case let .array(items)? = body(of: request)?["items"] else {
                return Reply.problem(422, "validation_failed")
            }
            let today = server.today.merging(["count": .number(Double(3 + items.count))])
            server.setDashboard(today: today)
            return Reply.json(["results": .array(items.map { ["id": $0["id"] ?? .null, "status": "accepted"] }), "days": [today]])
        }
        await model.handle(.connectionRestored)
        await model.handle(.becameActive)

        await waitForCount(model, 3 + logs, 500)
        XCTAssertEqual(model.count, countOf(3 + logs, 500), "a log was counted twice")
    }

    @MainActor
    func test_FR_LOG_07_a_sync_with_a_refused_item_does_not_make_the_accepted_ones_vanish_from_the_count() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        await model.log()
        await model.log()
        await waitForCount(model, 6, 5)

        // Two are accepted, the last is refused.
        phone.transport.on("POST", "/logs/sync") { request in
            guard case let .array(items)? = body(of: request)?["items"] else {
                return Reply.problem(422, "validation_failed")
            }
            let accepted = items.dropLast()
            let today = server.today.merging(["count": .number(Double(3 + accepted.count)), "remaining": 0])
            server.setDashboard(today: today)
            var results: [JSONValue] = accepted.map { ["id": $0["id"] ?? .null, "status": "accepted"] }
            results.append(["id": items.last?["id"] ?? .null, "status": "rejected", "reason": "day_full"])
            return Reply.json(["results": .array(results), "days": [today]])
        }
        await model.handle(.connectionRestored)

        XCTAssertEqual(model.notes.map(\.text), [Phrase(.rejectionDayFull)])
        await waitForCount(model, 5, 5)
        XCTAssertNil(model.waiting)
    }

    @MainActor
    func test_FR_LOG_05_two_dashboard_answers_on_their_way_end_with_the_newer_count_when_the_first_answers_last() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenNudges([])
        phone.transport.on("GET", "/days") { _ in Reply.json(["days": []]) }
        let gate = Gate()
        let asked = Locked(0)
        phone.transport.on("GET", "/me/dashboard") { _ in
            let number = asked.withLock { count -> Int in count += 1; return count }
            if number == 1 {
                // The first one, asked when the dashboard opened: answered last, with the older count.
                await gate.wait()
                return Reply.json(["today": day(count: 3), "progress": progress()])
            }
            return Reply.json(["today": day(count: 4), "progress": progress()])
        }
        // The log is taken, and the answer says nothing about a day: the dashboard is asked again.
        phone.transport.on("POST", "/logs/sync") { request in
            var results: [JSONValue] = []
            if case let .array(items)? = body(of: request)?["items"] {
                results = items.map { ["id": $0["id"] ?? .null, "status": "accepted"] }
            }
            return Reply.json(["results": .array(results), "days": []])
        }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        let opening = await whileOnItsWay({ await model.open() }, until: { asked.value == 1 })

        await model.log()
        let second = await eventually { asked.value >= 2 }
        XCTAssertTrue(second, "the dashboard was not asked again after the sync")
        await waitForCount(model, 4, 5)
        await gate.open()
        await opening.value

        XCTAssertEqual(model.count, countOf(4, 5), "the older answer replaced the newer count")
    }

    // MARK: G8: a held invite and the friends screen

    @MainActor
    func test_FR_FRND_01_an_invite_that_arrives_while_a_question_is_open_is_asked_once_it_is_answered() async throws {
        let phone = Phone()
        let (app, model, _) = try await openFriends(phone, overview(friends: [friend(BOB_FRIEND)]))
        model.askToRemove(userId: idOf(BOB_FRIEND))

        app.openLink(inviteURL)
        await model.inviteArrived()
        XCTAssertEqual(model.question, .remove(userId: idOf(BOB_FRIEND), name: "Bob"))

        model.keep()

        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE), "the invite waits until the screen is left")
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
    }

    /// Found with the app running: after "Do not send" and a look at another tab, a tap on the same link did nothing.
    @MainActor
    func test_FR_FRND_01_a_link_answered_with_no_asks_again_when_it_is_opened_from_another_screen() async throws {
        let phone = Phone()
        let (app, model, _) = try await openFriends(phone)
        app.openLink(inviteURL)
        await model.inviteArrived()
        model.keep()
        XCTAssertNil(model.question)

        app.show(.home)
        app.openLink(inviteURL)

        XCTAssertEqual(app.route, .friends)
        let visit = try XCTUnwrap(FriendsModel(app: app))
        await visit.open()
        XCTAssertEqual(visit.question, .sendInvite(code: INVITE_CODE))
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
    }

    @MainActor
    func test_FR_FRND_01_an_invite_that_arrives_while_an_action_is_on_its_way_is_asked_once_it_is_done() async throws {
        let phone = Phone()
        let (app, model, _) = try await openFriends(phone, overview(friends: [friend(BOB_FRIEND)]))
        let gate = Gate()
        phone.transport.on("POST", "/friends/nudge") { _ in
            await gate.wait()
            return Reply.noContent()
        }
        let nudging = await whileOnItsWay({ await model.nudge(userId: idOf(BOB_FRIEND)) }, until: { phone.count("POST", "/friends/nudge") == 1 })

        app.openLink(inviteURL)
        await model.inviteArrived()
        XCTAssertNil(model.question)
        await gate.open()
        await nudging.value

        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE), "the invite waits until the screen is left")
    }

    @MainActor
    func test_FR_FRND_01_the_views_sequence_keep_then_confirm_with_the_link_delivered_again_is_one_request_and_no_second_question() async throws {
        let phone = Phone()
        let (app, model, _) = try await openFriends(phone)
        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        app.openLink(inviteURL)
        await model.inviteArrived()
        let asked = try XCTUnwrap(model.question)
        XCTAssertEqual(asked, .sendInvite(code: INVITE_CODE))

        // The alert's binding clears the question, the link comes again, then the button's task confirms.
        model.keep()
        app.openLink(inviteURL)
        await model.confirm(asked)
        await model.inviteArrived()

        XCTAssertEqual(phone.count("POST", "/friends/requests"), 1)
        XCTAssertNil(model.question, "asked a second time")
        XCTAssertNil(app.heldInvite)
    }

    // MARK: G9: the deletion

    @MainActor
    func test_FR_ACC_08_after_the_deletion_the_password_is_empty_and_the_registration_is_ended_without_a_request() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenSettings()
        let devices = phone.givenDevices()
        _ = phone.givenDeletionAnswers { Reply.noContent() }
        let push = FakePush(permission: FakePushPermission(.allowed), registration: FakePushRegistration(registered: true), owner: FakePushOwner(anna))
        let app = phone.app()
        app.push = push.setup
        await app.start()
        app.show(.settings)
        let model = try XCTUnwrap(SettingsModel(app: app))
        await model.open()
        model.deletion.password = "correct horse battery"
        model.deletion.confirmed = true

        await model.deletion.delete()

        await waitForRoute(app, .login)
        XCTAssertEqual(model.deletion.password, "")
        XCTAssertEqual(push.registration.calls.last, "unregister")
        XCTAssertNil(push.owner.owner())
        XCTAssertFalse(devices.calls.contains("remove"), "the server was asked about a device of an account that is gone")
    }
}
