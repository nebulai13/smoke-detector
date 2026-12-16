import Foundation

/// Reading an access token without trusting it (web: `userIdOfToken` in `web/src/core/session/session.ts`).
public enum AccessToken {
    /// The `sub` of a JWT's payload (base64url, UTF-8 JSON), without any check of the signature: only for telling
    /// whose a token is, never for trusting it. `nil` for anything that is not three dot-separated parts with a
    /// payload that is a JSON object with a non-empty string `sub`: "cannot tell".
    public static func userId(of token: String?) -> String? {
        guard let token else {
            return nil
        }
        let parts = token.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 3, !parts[1].isEmpty else {
            return nil
        }
        var base64 = parts[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        base64 += String(repeating: "=", count: (4 - base64.count % 4) % 4)
        guard let json = Data(base64Encoded: base64),
              let payload = try? JSONDecoder().decode(Payload.self, from: json),
              let sub = payload.sub, !sub.isEmpty
        else {
            return nil
        }
        return sub
    }

    /// A `sub` that is there but no text fails the decoding, and so names nobody.
    private struct Payload: Decodable {
        var sub: String?
    }
}
