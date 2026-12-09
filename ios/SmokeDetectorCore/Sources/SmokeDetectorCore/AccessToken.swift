import Foundation

/// Reading an access token without trusting it (web: `userIdOfToken` in `web/src/core/session/session.ts`).
public enum AccessToken {
    /// The `sub` of a JWT's payload (base64url, UTF-8 JSON), without any check of the signature: only for telling
    /// whose a token is, never for trusting it. `nil` for anything that is not three dot-separated parts with a
    /// payload that is a JSON object with a non-empty string `sub`: "cannot tell".
    public static func userId(of token: String?) -> String? {
        "not built yet" // NOT BUILT YET
    }
}
