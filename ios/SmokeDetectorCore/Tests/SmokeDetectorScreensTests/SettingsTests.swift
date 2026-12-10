import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The settings (HLD §6.2; SRS FR-ACC-07, FR-ACC-09, FR-GAME-09, FR-SOC-01, FR-NOTIF-03), ported from
// `web/src/app/settings.test.tsx`, one test per web test in the same order.
//
// Adapted:
// - A region is a part of `SettingsModel` (`profile`, `privacy`, `notifications`, `data`); a status is its `status`, an
//   alert its `message`, a field marked invalid its problem; radios and checkboxes are the part's values.
// - "a changed language changes the app at once" → `AppModel.language`; the document's `lang` and the menu's words are
//   the view's, which speaks `app.language`.
// - "the browser's zones" → the device's known zones (`zones`); "this device's zone" is `AppModel.timeZone`.
// - The export: no object URL and no link: the document is handed to the share sheet (`data.export`, a file name and
//   the JSON); `settings.data.ready` in place of "downloaded".
// - The focus on a refused field is the view's (hand check).

final class SettingsTests: XCTestCase {
    @MainActor
    func test_the_main_menu_leads_to_the_settings() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenSettings()
        let app = phone.app()
        await app.start()

        app.show(.more)
        XCTAssertEqual(MoreModel.entries.last?.route, .settings)
        app.show(.settings)

        XCTAssertEqual(app.route, .settings)
        XCTAssertEqual(app.route.menuEntry, .more)
        XCTAssertEqual(try words([.settingsTitle]), ["Settings"])
    }

    @MainActor
    func test_FR_ACC_09_nobody_who_is_signed_out_sees_the_settings() async {
        let app = Phone().app()
        await app.start()

        app.show(.settings)

        XCTAssertEqual(app.route, .login)
        XCTAssertNil(SettingsModel(app: app))
    }

    // MARK: profile

    @MainActor
    func test_FR_ACC_09_the_profile_shows_the_account_as_it_is_and_the_email_address_as_something_that_cannot_be_changed_here() async throws {
        let me = member(displayName: "Kim").merging(["avatar": "avatar-03"])
        let (_, model, _) = try await openSettings(Phone(), me: me)

        let profile = model.profile
        XCTAssertEqual(profile.displayName, "Kim")
        XCTAssertEqual(ProfileSettingsModel.avatars, (1...12).map { String(format: "avatar-%02d", $0) })
        XCTAssertEqual(try words(Phrase(.settingsProfileAvatarNumber, .number(3))), "Avatar 3")
        XCTAssertEqual(profile.avatar, "avatar-03")
        XCTAssertEqual(profile.language, .en)
        XCTAssertEqual(profile.timeZone, "Europe/Vienna")
        XCTAssertEqual(profile.email, "kim@example.org")
        XCTAssertEqual(try words([.settingsProfileEmailHint]), ["It cannot be changed here."])
    }

    @MainActor
    func test_FR_ACC_09_only_what_was_changed_is_sent_and_the_screen_shows_the_account_the_server_answered_with() async throws {
        let phone = Phone()
        let me = member(displayName: "Kim")
        let (app, model, _) = try await openSettings(phone, me: me)
        phone.transport.on("PATCH", "/me") { _ in Reply.json(me.merging(["displayName": "Kim B.", "avatar": "avatar-07"])) }

        model.profile.displayName = " Kim B. "
        model.profile.avatar = "avatar-07"
        await model.profile.save()

        XCTAssertEqual(model.profile.status, Phrase(.settingsProfileSaved))
        XCTAssertEqual(phone.bodies("PATCH", "/me"), [["displayName": " Kim B. ", "avatar": "avatar-07"]])
        XCTAssertEqual(model.profile.displayName, "Kim B.")
        XCTAssertEqual(model.profile.avatar, "avatar-07")
        XCTAssertEqual(app.account?.displayName, "Kim B.")
    }

    @MainActor
    func test_FR_ACC_09_with_nothing_changed_nothing_is_sent_and_it_says_so() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)

        await model.profile.save()

        XCTAssertEqual(model.profile.status, Phrase(.settingsProfileUnchanged))
        XCTAssertNil(model.profile.message)
        XCTAssertEqual(phone.count("PATCH", "/me"), 0)
    }

    @MainActor
    func test_FR_ACC_09_FR_I18N_01_a_changed_language_changes_the_app_at_once() async throws {
        let phone = Phone()
        let me = member(locale: "en")
        let (app, model, _) = try await openSettings(phone, me: me)
        phone.transport.on("PATCH", "/me") { _ in Reply.json(me.merging(["locale": "de"])) }
        XCTAssertEqual(app.language, .en)

        model.profile.language = .de
        await model.profile.save()

        XCTAssertEqual(phone.bodies("PATCH", "/me"), [["locale": "de"]])
        XCTAssertEqual(app.language, .de)
        XCTAssertEqual(try words([.settingsTitle, .navToday], "de"), ["Einstellungen", "Heute"])
    }

    @MainActor
    func test_FR_ACC_09_the_language_is_not_changed_before_the_server_took_it() async throws {
        let phone = Phone()
        let (app, model, _) = try await openSettings(phone, me: member(locale: "en"))
        phone.transport.on("PATCH", "/me") { _ in throw ConnectionLost() }

        model.profile.language = .de
        await model.profile.save()

        XCTAssertEqual(model.profile.message, Phrase(.problemNoConnection))
        XCTAssertEqual(app.language, .en)
        // What the user chose is still chosen: the next try sends it again.
        XCTAssertEqual(model.profile.language, .de)
    }

    @MainActor
    func test_FR_ACC_09_the_time_zone_can_be_changed_and_the_one_of_this_device_is_offered() async throws {
        let phone = Phone()
        let me = member()
        let (app, model, _) = try await openSettings(phone, me: me, deviceZone: "America/New_York")
        phone.transport.on("PATCH", "/me") { _ in Reply.json(me.merging(["timeZone": "America/New_York"])) }

        XCTAssertEqual(model.profile.deviceZoneOffer, Phrase(.settingsProfileUseDeviceZone, .text("America/New_York")))
        model.profile.useDeviceZone()
        XCTAssertEqual(model.profile.timeZone, "America/New_York")
        await model.profile.save()

        XCTAssertEqual(model.profile.status, Phrase(.settingsProfileSaved))
        XCTAssertEqual(phone.bodies("PATCH", "/me"), [["timeZone": "America/New_York"]])
        XCTAssertEqual(app.account?.timeZone, "America/New_York")
        // The same zone now: nothing to offer.
        XCTAssertNil(model.profile.deviceZoneOffer)
    }

    @MainActor
    func test_FR_ACC_09_a_time_zone_of_the_account_that_this_device_does_not_list_is_in_the_list_all_the_same() async throws {
        let (_, model, _) = try await openSettings(Phone(), me: member().merging(["timeZone": "Mars/Olympus_Mons"]))

        XCTAssertEqual(model.profile.timeZone, "Mars/Olympus_Mons")
        XCTAssertTrue(model.profile.zones.contains("Mars/Olympus_Mons"))
        XCTAssertTrue(model.profile.zones.contains("Europe/Vienna"))
    }

    @MainActor
    func test_FR_ACC_09_an_empty_name_is_caught_before_it_is_sent() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)

        model.profile.displayName = "  "
        await model.profile.save()

        XCTAssertEqual(model.profile.displayNameProblem, Phrase(.settingsProfileNameRequired))
        XCTAssertEqual(try words([.settingsProfileNameRequired]), ["Please enter a display name."])
        XCTAssertEqual(phone.count("PATCH", "/me"), 0)
    }

    @MainActor
    func test_FR_ACC_09_a_name_the_server_refuses_is_said_at_the_field() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        phone.transport.on("PATCH", "/me") { _ in invalid((field: "displayName", code: "too_short")) }

        model.profile.displayName = "K"
        await model.profile.save()

        XCTAssertEqual(model.profile.displayNameProblem, Phrase(.fieldDisplayNameTooShort))
        XCTAssertNil(model.profile.status)
    }

    // MARK: what friends see

    @MainActor
    func test_FR_GAME_09_FR_SOC_01_the_settings_are_shown_as_the_server_has_them() async throws {
        let (_, model, _) = try await openSettings(Phone(), settings: Reply.json(["milestoneSharing": "private", "showInFriendsFeed": false]))

        XCTAssertEqual(MilestoneSharing.allCases.map(\.rawValue), ["from_two_weeks", "private", "all"])
        XCTAssertEqual(model.privacy.sharing, .private)
        XCTAssertFalse(model.privacy.showInFriendsFeed)
    }

    @MainActor
    func test_FR_GAME_09_each_choice_says_what_friends_see_with_it() async throws {
        let (_, model, _) = try await openSettings(Phone())

        XCTAssertEqual(model.privacy.sharing, .fromTwoWeeks)
        XCTAssertEqual(try words(MilestoneSharing.allCases.map(\.labelKey)), ["From two weeks on", "None", "All"])
        XCTAssertEqual(try words(MilestoneSharing.allCases.map(\.hintKey)), [
            "Friends see the milestones from two weeks on, not the two short ones.",
            "Friends see none of your health milestones.",
            "Friends also see the two short ones (20 minutes, 12 hours).",
        ])
    }

    @MainActor
    func test_FR_GAME_09_FR_SOC_01_both_settings_are_sent_together_and_it_says_that_they_count_at_once() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        phone.transport.on("PUT", "/me/settings") { _ in Reply.json(["milestoneSharing": "all", "showInFriendsFeed": false]) }

        model.privacy.choose(.all)
        model.privacy.setShowInFriendsFeed(false)
        await model.privacy.save()

        XCTAssertEqual(model.privacy.status, Phrase(.settingsPrivacySaved))
        XCTAssertEqual(try words([.settingsPrivacySaved]), ["Saved. It counts from now on."])
        XCTAssertEqual(phone.bodies("PUT", "/me/settings"), [["milestoneSharing": "all", "showInFriendsFeed": false]])
        XCTAssertEqual(model.privacy.sharing, .all)
    }

    @MainActor
    func test_FR_GAME_09_settings_that_could_not_be_saved_are_not_shown_as_saved_and_the_choice_stays_for_the_next_try() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        phone.transport.on("PUT", "/me/settings") { _ in Reply.problem(503, "service_unavailable") }

        model.privacy.choose(.private)
        await model.privacy.save()

        XCTAssertEqual(model.privacy.message, [Phrase(.settingsNotSaved), Phrase(.problemServer)])
        XCTAssertNil(model.privacy.status)
        XCTAssertEqual(model.privacy.sharing, .private)
    }

    @MainActor
    func test_FR_GAME_09_a_sharing_value_this_version_does_not_know_is_not_replaced_by_a_guess() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone, settings: Reply.json(["milestoneSharing": "friends_of_friends", "showInFriendsFeed": true]))
        // No answer for PUT /me/settings: asking would fail the test.

        XCTAssertNil(model.privacy.sharing)
        XCTAssertEqual(model.privacy.unknownNote, Phrase(.settingsPrivacyUnknown))
        await model.privacy.save()

        XCTAssertEqual(model.privacy.choiceProblem, Phrase(.settingsPrivacyChoose))
        XCTAssertEqual(try words([.settingsPrivacyChoose]), ["Please choose what friends see of your health milestones."])
        XCTAssertEqual(phone.count("PUT", "/me/settings"), 0)
    }

    @MainActor
    func test_FR_GAME_09_settings_that_cannot_be_loaded_say_so_and_offer_no_form_that_would_overwrite_them() async throws {
        let (_, model, server) = try await openSettings(Phone(), settings: Reply.problem(503, "service_unavailable"))

        XCTAssertEqual(model.privacy.loadProblem, [Phrase(.settingsFailed), Phrase(.problemServer)])
        XCTAssertFalse(model.privacy.isLoaded)
        XCTAssertNil(model.privacy.sharing)
        // The other parts are there.
        XCTAssertEqual(model.profile.displayName, "Kim")
        XCTAssertTrue(model.notifications.isLoaded)

        server.setSettings(SETTINGS)
        await model.privacy.tryAgain()

        XCTAssertTrue(model.privacy.isLoaded)
        XCTAssertEqual(model.privacy.loadProblem, [])
        XCTAssertEqual(model.privacy.sharing, .fromTwoWeeks)
    }

    // MARK: notifications

    @MainActor
    func test_FR_NOTIF_03_every_kind_has_its_switch_and_the_times_are_shown() async throws {
        let (_, model, _) = try await openSettings(Phone(), notifications: Reply.json(NOTIFICATIONS.merging(["leagues": false, "reminderTime": "19:45"])))

        XCTAssertEqual(try words(NotificationKind.allCases.map(\.labelKey)), [
            "Daily check-in reminder", "Streak at risk", "Duels: invitation, start and result", "Overtaken in a league",
            "Reactions to your entries", "Nudges from friends", "Badges",
        ])
        XCTAssertFalse(model.notifications.isOn(.leagues))
        XCTAssertTrue(model.notifications.isOn(.badges))
        XCTAssertEqual(model.notifications.settings?.reminderTime, "19:45")
        XCTAssertEqual(model.notifications.settings?.quietHours, QuietHours(from: "22:00", until: "08:00"))
    }

    @MainActor
    func test_FR_NOTIF_03_everything_is_sent_together_as_the_contract_asks() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        let saved = NOTIFICATIONS.merging(["nudges": false, "reminderTime": "07:15"])
        phone.transport.on("PUT", "/me/notification-settings") { _ in Reply.json(saved) }

        model.notifications.set(.nudges, false)
        model.notifications.setTime(.reminderTime, "07:15")
        await model.notifications.save()

        XCTAssertEqual(model.notifications.status, Phrase(.settingsNotificationsSaved))
        XCTAssertEqual(phone.bodies("PUT", "/me/notification-settings"), [saved])
    }

    @MainActor
    func test_FR_NOTIF_03_the_reminder_time_is_offered_in_steps_of_a_quarter_of_an_hour() async throws {
        let (_, model, _) = try await openSettings(Phone())

        XCTAssertEqual(model.notifications.times.count, 96)
        XCTAssertEqual(Array(model.notifications.times.prefix(3)), ["00:00", "00:15", "00:30"])
        XCTAssertEqual(model.notifications.times.last, "23:45")
    }

    @MainActor
    func test_FR_NOTIF_03_quiet_hours_that_begin_and_end_at_the_same_time_are_said_to_be_none() async throws {
        let (_, model, _) = try await openSettings(Phone())
        XCTAssertNil(model.notifications.quietNote)

        model.notifications.setTime(.quietUntil, "22:00")

        XCTAssertEqual(model.notifications.quietNote, Phrase(.settingsNotificationsNoQuietHours))
        XCTAssertEqual(try words([.settingsNotificationsNoQuietHours]), ["The same time twice: no quiet hours."])
    }

    @MainActor
    func test_FR_NOTIF_03_it_says_that_the_reminder_comes_at_its_time_also_in_the_quiet_hours() async throws {
        _ = try await openSettings(Phone())

        XCTAssertEqual(try words([.settingsNotificationsQuietNote]), ["Quiet hours hold back everything except the check-in reminder: it comes at the time you chose."])
    }

    @MainActor
    func test_FR_NOTIF_03_a_time_the_server_refuses_is_said_and_nothing_is_shown_as_saved() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        phone.transport.on("PUT", "/me/notification-settings") { _ in invalid((field: "reminderTime", code: "invalid_format")) }

        await model.notifications.save()

        XCTAssertEqual(model.notifications.fieldProblems, [.reminderTime])
        XCTAssertNil(model.notifications.status)
        XCTAssertEqual(model.notifications.message.first, Phrase(.settingsNotSaved))
    }

    // MARK: the export

    @MainActor
    func test_FR_ACC_07_the_data_is_fetched_and_handed_over_as_a_JSON_file() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        let document: JSONValue = ["exportedAt": "2026-12-02T10:00:00Z", "account": ["displayName": "Kim"]]
        phone.transport.on("GET", "/me/export") { _ in Reply.json(document) }

        await model.data.download()

        XCTAssertEqual(model.data.status, Phrase(.settingsDataReady))
        let file = try XCTUnwrap(model.data.export, "nothing for the share sheet")
        XCTAssertEqual(file.fileName, "smoke-detector-data.json")
        XCTAssertEqual(file.contentType, "application/json")
        XCTAssertEqual(JSONValue(data: file.data), document)
        XCTAssertEqual(phone.count("GET", "/me/export"), 1)
    }

    @MainActor
    func test_FR_ACC_07_at_the_limit_of_exports_it_says_when_the_next_one_is_possible() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        phone.transport.on("GET", "/me/export") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "1800"]) }

        await model.data.download()

        XCTAssertEqual(model.data.message, Phrase(.settingsDataLimit, .number(30)))
        XCTAssertTrue(try words(Phrase(.settingsDataLimit, .number(30))).hasSuffix("in 30 minutes."))
        XCTAssertNil(model.data.status)
        XCTAssertNil(model.data.export)
    }

    @MainActor
    func test_FR_ACC_07_it_says_what_the_file_holds_and_that_it_is_the_users_to_keep_safe() async throws {
        _ = try await openSettings(Phone())

        XCTAssertEqual(try words([.settingsDataAbout]), ["Everything we store about you, as one JSON file. It holds your logs: keep it somewhere safe."])
    }

    @MainActor
    func test_FR_I18N_01_in_German() async throws {
        let (_, model, _) = try await openSettings(Phone(), me: member(locale: "de"))

        XCTAssertEqual(try words([.settingsProfileTitle, .settingsPrivacyTitle, .settingsNotificationsTitle, .settingsDataTitle], "de"), ["Profil", "Was Freunde sehen", "Benachrichtigungen", "Deine Daten"])
        XCTAssertTrue(model.privacy.showInFriendsFeed)
        XCTAssertEqual(try words([.settingsPrivacyFeed, .settingsNotificationsCheckInReminder], "de"), ["Meine Erfolge im Feed meiner Freunde zeigen", "Tägliche Check-in-Erinnerung"])
        XCTAssertTrue(model.notifications.isOn(.checkInReminder))
    }
}

// The settings: what the audit found, ported from `web/src/app/settings.audit.test.tsx`.
//
// Adapted: "the switch is read out with what switching it off does" → the hint's words (the view gives them to
// VoiceOver with the switch: hand check). The export: no object URL; "nothing written to the device's storage or the
// console" → nothing in `UserDefaults` (the fakes), no file of it below the temporary directory, nothing of it held by
// the model once the share sheet closed.

final class SettingsAuditTests: XCTestCase {
    @MainActor
    func test_FR_GAME_09_once_a_choice_is_made_nothing_asks_for_a_choice_any_more() async throws {
        let (_, model, _) = try await openSettings(Phone(), settings: Reply.json(["milestoneSharing": "friends_of_friends", "showInFriendsFeed": true]))
        await model.privacy.save()
        XCTAssertNotNil(model.privacy.choiceProblem)

        model.privacy.choose(.private)

        XCTAssertNil(model.privacy.choiceProblem)
        XCTAssertNil(model.privacy.unknownNote)
    }

    @MainActor
    func test_NFR_09_the_switch_for_the_friends_feed_is_read_out_with_what_switching_it_off_does() async throws {
        _ = try await openSettings(Phone())

        XCTAssertTrue(try words([.settingsPrivacyFeedHint])[0].contains("do not appear in your friends’ feed"))
    }

    @MainActor
    func test_FR_ACC_09_choices_not_saved_yet_in_another_part_are_still_there_after_the_language_was_changed() async throws {
        let phone = Phone()
        let me = member(locale: "en")
        let (app, model, _) = try await openSettings(phone, me: me)
        phone.transport.on("PATCH", "/me") { _ in Reply.json(me.merging(["locale": "de"])) }
        model.privacy.choose(.private)

        model.profile.language = .de
        await model.profile.save()

        XCTAssertEqual(app.language, .de)
        XCTAssertEqual(model.privacy.sharing, .private)
    }

    // MARK: the export

    @MainActor
    func test_FR_ACC_07_an_export_that_fails_says_so_hands_over_nothing_and_can_be_asked_for_again() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        let fail = Locked(true)
        phone.transport.on("GET", "/me/export") { _ in fail.value ? Reply.problem(503, "service_unavailable") : Reply.json(["account": [:]]) }

        await model.data.download()

        XCTAssertEqual(model.data.message, Phrase(.problemServer))
        XCTAssertNil(model.data.export)
        XCTAssertNil(model.data.status)

        fail.value = false
        await model.data.download()

        XCTAssertEqual(model.data.status, Phrase(.settingsDataReady))
        XCTAssertNotNil(model.data.export)
        XCTAssertNil(model.data.message)
    }

    @MainActor
    func test_FR_ACC_07_a_second_tap_while_the_export_is_on_its_way_asks_for_nothing_more() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone)
        let gate = Gate()
        phone.transport.on("GET", "/me/export") { _ in
            await gate.wait()
            return Reply.json(["account": [:]])
        }

        let first = await whileOnItsWay({ await model.data.download() }, until: { phone.count("GET", "/me/export") == 1 })
        XCTAssertTrue(model.data.isBusy)
        await model.data.download()
        await gate.open()
        await first.value

        XCTAssertEqual(phone.count("GET", "/me/export"), 1)
        XCTAssertNotNil(model.data.export)
    }

    @MainActor
    func test_FR_ACC_07_nothing_of_the_export_is_written_to_the_device_or_kept_after_the_share_sheet() async throws {
        let phone = Phone()
        let started = Date().addingTimeInterval(-1)
        let (_, model, _) = try await openSettings(phone)
        phone.transport.on("GET", "/me/export") { _ in Reply.json(["logs": [["note": "a-secret-of-the-export"]]]) }

        await model.data.download()
        let file = try XCTUnwrap(model.data.export)
        XCTAssertTrue(String(decoding: file.data, as: UTF8.self).contains("a-secret-of-the-export"))
        model.data.handedOver()

        XCTAssertNil(model.data.export)
        XCTAssertFalse(held(by: model).texts.contains { $0.contains("a-secret-of-the-export") })
        XCTAssertEqual(filesHolding("a-secret-of-the-export", since: started), [])
        XCTAssertEqual(phone.lastAccount.stored, anna)
        XCTAssertEqual(phone.accountData.forgotten, [])
    }
}

// Logging out: what the audit found (`settings.audit.test.tsx`, "logging out: what the audit found").

final class LogoutAuditTests: XCTestCase {
    @MainActor
    func test_NFR_03_logging_out_from_the_dashboard_leaves_no_key_of_the_account_in_the_devices_storage() async throws {
        // Adapted: `localStorage` → what the app keeps per account (the product logged last, the badges shown), in one
        // store like the app's `UserDefaults`.
        let phone = Phone()
        phone.givenADashboard()
        let memory = FakeDeviceDefaults()
        memory.remember([.firstCheckIn], of: anna)
        let products = FakeLastProducts()
        products.remember(.cigarette, of: anna)
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let app = AppModel(services: phone.services(), lastAccount: phone.lastAccount, accountData: memory, language: .en, timeZone: "Europe/Vienna")
        await app.start()
        let dashboard = try XCTUnwrap(DashboardModel(app: app, products: products))
        await dashboard.open()

        await dashboard.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(memory.accounts, [])
        XCTAssertNil(products.lastProduct(of: anna))
    }
}
