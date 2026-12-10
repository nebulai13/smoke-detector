import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Asking for a password reset (HLD §6.2; FR-ACC-05), ported from the first part of `web/src/app/password.test.tsx`
// ("asking for a password reset"), in the same order.
//
// Dropped: the second part, "the page behind the reset link" (11 tests, one of them two cases): in this step the link
// of the mail opens the web page, which sets the new password; the app does not handle the link (no universal link,
// no screen for it), so there is nothing of it to test here. When the app handles mail links, those tests are ported
// with that screen. Also dropped from that part: "NFR-09: after asking for the link, the focus is on the heading"
// (the view's job, on the list of hand checks).

final class ForgotPasswordTests: XCTestCase {
    @MainActor
    private func openForgotPassword() async -> (Phone, AppModel, ForgotPasswordModel) {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        await app.start()
        app.show(.forgotPassword)
        XCTAssertEqual(app.route, .forgotPassword)
        return (phone, app, ForgotPasswordModel(app: app))
    }

    @MainActor
    func test_FR_ACC_05_asks_for_the_link_and_answers_the_same_whether_or_not_the_address_has_an_account() async {
        let (phone, app, model) = await openForgotPassword()
        phone.transport.on("POST", "/auth/password-reset/request") { _ in Reply.json(["status": "reset_requested"], status: 202) }

        model.email = "anna@example.org"
        await model.send()

        // Not "we have sent": the mail is queued, and for an address without an account there is none.
        XCTAssertEqual(model.notice, Phrase(.forgotSent))
        XCTAssertEqual(phone.bodies("POST", "/auth/password-reset/request"), [["email": "anna@example.org"]])
        // The form is gone: asking again is not the first thing to do about an empty inbox.
        XCTAssertTrue(model.sent)
        XCTAssertFalse(model.nothingArrivedOpen)

        // It is offered all the same, with what it costs, and the address is still there.
        model.toggleNothingArrived()
        XCTAssertTrue(model.nothingArrivedOpen)
        model.askAgain()
        XCTAssertFalse(model.sent)
        XCTAssertEqual(model.email, "anna@example.org")

        // "Back to the login".
        app.show(.login)
        XCTAssertEqual(app.route, .login)
    }

    @MainActor
    func test_FR_ACC_05_too_many_requests_say_how_long_to_wait() async {
        let (phone, _, model) = await openForgotPassword()
        phone.transport.on("POST", "/auth/password-reset/request") { _ in
            Reply.problem(429, "rate_limited", headers: ["Retry-After": "3600"])
        }

        model.email = "anna@example.org"
        await model.send()

        XCTAssertEqual(model.message, Phrase(.problemRateLimited, .number(60)))
        XCTAssertFalse(model.sent)
    }
}
