import Foundation
import SmokeDetectorCore
import XCTest

// Audit finding 11: nothing prints a token or a password (NFR-06), not by `description` and `debugDescription`,
// and not by reflection either: `String(reflecting:)`, `dump` and the `Mirror` children (what the debugger's `po`
// and a crash report show). A log-in request does not print the e-mail address either.

private let secrets = ["access-secret", "refresh-secret", "password-secret", "link-secret"]
private let email = "anna.secret@example.org"

/// A request body the API cannot know: it holds a password (as `DeleteMeRequest` of the contract does).
private struct DeleteMeBody: Encodable, Sendable {
    var password: String
}

/// Everything a value prints: its descriptions, its dump, and what its mirror's children print.
private func everythingPrinted(_ value: Any) -> [String] {
    var dumped = ""
    dump(value, to: &dumped)
    var texts = [String(describing: value), String(reflecting: value), dumped]
    for child in Mirror(reflecting: value).children {
        texts.append("\(child.label ?? "_"): \(String(describing: child.value))")
        texts.append("\(child.label ?? "_"): \(String(reflecting: child.value))")
    }
    if let described = value as? CustomStringConvertible {
        texts.append(described.description)
    }
    if let debugged = value as? CustomDebugStringConvertible {
        texts.append(debugged.debugDescription)
    }
    return texts
}

private func assertPrintsNoSecret(_ value: Any, _ name: String, alsoNot others: [String] = [], file: StaticString = #filePath, line: UInt = #line) {
    for text in everythingPrinted(value) {
        for secret in secrets + others where text.contains(secret) {
            XCTFail("\(name) prints \(secret) in: \(text)", file: file, line: line)
        }
    }
}

final class RedactionTests: XCTestCase {
    func test_NFR_06_a_request_prints_no_token_and_no_password_not_even_by_reflection() {
        let request = HTTPRequest(
            method: "POST",
            url: URL(string: "\(baseURLString)/auth/refresh")!,
            headers: ["Authorization": "Bearer access-secret", "Content-Type": "application/json", "Cookie": "refresh_token=refresh-secret"],
            body: Data(#"{"refreshToken":"refresh-secret","password":"password-secret"}"#.utf8)
        )

        assertPrintsNoSecret(request, "HTTPRequest")
    }

    func test_NFR_06_a_response_prints_no_token_not_even_by_reflection() {
        let response = HTTPResponse(
            status: 200,
            headers: ["Content-Type": "application/json", "Set-Cookie": "refresh_token=refresh-secret; HttpOnly"],
            body: sessionAnswer(access: "access-secret", refresh: "refresh-secret").data
        )

        assertPrintsNoSecret(response, "HTTPResponse")
    }

    func test_NFR_06_an_endpoint_prints_no_body() {
        let endpoint = Endpoint(.post, "/me/delete", body: DeleteMeBody(password: "password-secret"), as: NoContent.self)

        assertPrintsNoSecret(endpoint, "Endpoint")
    }

    func test_NFR_06_a_session_answer_prints_no_token_not_even_by_reflection() {
        let answer = SessionBody(accessToken: "access-secret", expiresIn: 900, refreshToken: "refresh-secret")

        assertPrintsNoSecret(answer, "SessionBody")
    }

    func test_NFR_06_the_bodies_and_requests_of_login_and_confirmation_print_no_password_no_token_and_no_email_address() {
        assertPrintsNoSecret(LogInRequest(email: email, password: "password-secret"), "LogInRequest", alsoNot: [email])
        assertPrintsNoSecret(
            LoginRequestBody(email: email, password: "password-secret", refreshIn: .body),
            "LoginRequestBody",
            alsoNot: [email]
        )
        assertPrintsNoSecret(VerifyEmailRequest(token: "link-secret", password: "password-secret"), "VerifyEmailRequest")
        assertPrintsNoSecret(VerifyEmailRequestBody(token: "link-secret", password: "password-secret", refreshIn: .body), "VerifyEmailRequestBody")
        assertPrintsNoSecret(RefreshTokenRequest(refreshToken: "refresh-secret"), "RefreshTokenRequest")
    }

    func test_NFR_06_a_signed_in_session_prints_no_token_not_even_by_reflection() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-secret", refresh: "refresh-secret")) }
        let session = device.newSession()
        try await session.logIn(LogInRequest(email: email, password: "password-secret"))
        XCTAssertEqual(session.accessToken, "access-secret")

        assertPrintsNoSecret(session, "Session", alsoNot: [email])
    }
}
