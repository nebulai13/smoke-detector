import Foundation
import XCTest

// Reading the string catalog of the app (`ios/App/Resources/Localizable.xcstrings`) and the web's words
// (`web/src/i18n/en.ts`, `de.ts`) in the tests. Both live outside the package: the tests find the repository from
// the environment variable `SMOKE_DETECTOR_REPO` (the container mounts the repository there, see `ios/README.md`),
// or else from the path of this file (`<repo>/ios/SmokeDetectorCore/Tests/SmokeDetectorScreensTests/Support/`).

enum Repository {
    /// The root of the repository, `nil` when the catalog cannot be found from here.
    static func root(file: String = #filePath) -> URL? {
        var candidates: [URL] = []
        if let given = ProcessInfo.processInfo.environment["SMOKE_DETECTOR_REPO"], !given.isEmpty {
            candidates.append(URL(fileURLWithPath: given))
        }
        var here = URL(fileURLWithPath: file)
        for _ in 0..<6 {
            here.deleteLastPathComponent()
        }
        candidates.append(here)
        return candidates.first { FileManager.default.fileExists(atPath: $0.appendingPathComponent(Catalog.path).path) }
    }

    /// The root, or a failure that says how to make it reachable.
    static func required() throws -> URL {
        try XCTUnwrap(
            root(),
            "The repository is not reachable from the tests: run them with the repository mounted (SMOKE_DETECTOR_REPO, ios/README.md)"
        )
    }
}

/// The string catalog: per key, per language, the forms of the text (one, or `one` and `other` of a plural).
struct Catalog {
    static let path = "ios/App/Resources/Localizable.xcstrings"

    struct Entry {
        /// Per language: the plain text, or the plural forms by name.
        var texts: [String: [String: String]]
        var isPlural: [String: Bool]
    }

    var sourceLanguage: String
    var entries: [String: Entry]

    static func load() throws -> Catalog {
        let url = try Repository.required().appendingPathComponent(path)
        let data = try Data(contentsOf: url)
        let root = try XCTUnwrap(try JSONSerialization.jsonObject(with: data) as? [String: Any], "the catalog is no JSON object")
        let strings = try XCTUnwrap(root["strings"] as? [String: Any], "the catalog has no strings")
        var entries: [String: Entry] = [:]
        for (key, value) in strings {
            var entry = Entry(texts: [:], isPlural: [:])
            let localizations = ((value as? [String: Any])?["localizations"] as? [String: Any]) ?? [:]
            for (language, localization) in localizations {
                let localization = localization as? [String: Any] ?? [:]
                if let unit = localization["stringUnit"] as? [String: Any], let text = unit["value"] as? String {
                    entry.texts[language] = ["": text]
                    entry.isPlural[language] = false
                } else if let plural = (localization["variations"] as? [String: Any])?["plural"] as? [String: Any] {
                    var forms: [String: String] = [:]
                    for (form, content) in plural {
                        if let text = ((content as? [String: Any])?["stringUnit"] as? [String: Any])?["value"] as? String {
                            forms[form] = text
                        }
                    }
                    entry.texts[language] = forms
                    entry.isPlural[language] = true
                }
            }
            entries[key] = entry
        }
        return Catalog(sourceLanguage: root["sourceLanguage"] as? String ?? "", entries: entries)
    }

    /// The text of a key that is no plural, `nil` when there is none.
    func text(_ key: String, _ language: String) -> String? {
        entries[key]?.texts[language]?[""]
    }
}

/// The placeholders of a text in order (`%lld`, `%@`, and any other `%…` but `%%`).
func placeholders(in text: String) -> [String] {
    var found: [String] = []
    var rest = Substring(text)
    while let percent = rest.firstIndex(of: "%") {
        rest = rest[rest.index(after: percent)...]
        if rest.first == "%" {
            rest = rest.dropFirst()
            continue
        }
        var spec = "%"
        while let next = rest.first, "0123456789$.lhqLjzt".contains(next) {
            spec.append(next)
            rest = rest.dropFirst()
        }
        if let conversion = rest.first {
            spec.append(conversion)
            rest = rest.dropFirst()
        }
        found.append(spec)
    }
    return found
}

/// The words of the web client (`web/src/i18n/en.ts`, `de.ts`) by their dotted key (`login.title`,
/// `problem.rateLimited_one`). Reads the simple shape those files have: `name: {`, `},`, `name: 'text',`, and
/// `name:` with `'text',` on the next line.
enum WebMessages {
    static func load(_ language: String) throws -> [String: String] {
        let url = try Repository.required().appendingPathComponent("web/src/i18n/\(language).ts")
        let source = try String(contentsOf: url, encoding: .utf8)
        var messages: [String: String] = [:]
        var path: [String] = []
        var pending: String?
        for rawLine in source.split(separator: "\n", omittingEmptySubsequences: false) {
            let line = rawLine.trimmingCharacters(in: .whitespaces)
            if line.isEmpty || line.hasPrefix("//") {
                continue
            }
            if let name = pending {
                if let text = quoted(line) {
                    messages[(path + [name]).joined(separator: ".")] = text
                }
                pending = nil
                continue
            }
            if line.hasSuffix(": {"), let name = identifier(line.dropLast(3)) {
                path.append(name)
                continue
            }
            if line == "}," || line == "}" || line == "};" {
                if !path.isEmpty {
                    path.removeLast()
                }
                continue
            }
            if let colon = line.range(of: ": '"), let name = identifier(line[..<colon.lowerBound]),
               let text = quoted(String(line[line.index(colon.upperBound, offsetBy: -1)...])) {
                messages[(path + [name]).joined(separator: ".")] = text
                continue
            }
            if line.hasSuffix(":"), let name = identifier(line.dropLast()) {
                pending = name
            }
        }
        return messages
    }

    private static func identifier(_ text: Substring) -> String? {
        !text.isEmpty && text.allSatisfy({ $0.isLetter || $0.isNumber || $0 == "_" }) ? String(text) : nil
    }

    /// `'text',` as text, with `\'` unescaped.
    private static func quoted(_ line: String) -> String? {
        guard line.hasPrefix("'"), line.hasSuffix("',"), line.count >= 3 else {
            return nil
        }
        return String(line.dropFirst().dropLast(2)).replacingOccurrences(of: "\\'", with: "'")
    }

    /// A web text in the catalog's form: each `{{…}}` replaced by the placeholder of the argument at its position.
    static func inCatalogForm(_ text: String, placeholders: [String]) -> String {
        var result = ""
        var rest = Substring(text)
        var index = 0
        while let open = rest.range(of: "{{"), let close = rest.range(of: "}}", range: open.upperBound..<rest.endIndex) {
            result += rest[..<open.lowerBound]
            result += index < placeholders.count ? placeholders[index] : "{{?}}"
            index += 1
            rest = rest[close.upperBound...]
        }
        return result + rest
    }
}

/// SHA-256 (FIPS 180-4), for the fingerprints of the consent texts, which must be the web's (`consents.test.ts`).
/// Neither CryptoKit nor swift-crypto: the package has no dependencies, and CryptoKit is not on Linux.
func sha256Hex(_ text: String) -> String {
    let k: [UInt32] = [
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
    ]
    var h: [UInt32] = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19]
    var message = Array(text.utf8)
    let bitLength = UInt64(message.count) * 8
    message.append(0x80)
    while message.count % 64 != 56 {
        message.append(0)
    }
    for shift in stride(from: 56, through: 0, by: -8) {
        message.append(UInt8(truncatingIfNeeded: bitLength >> UInt64(shift)))
    }
    func rotr(_ x: UInt32, _ n: UInt32) -> UInt32 { (x >> n) | (x << (32 - n)) }
    for chunk in stride(from: 0, to: message.count, by: 64) {
        var w = [UInt32](repeating: 0, count: 64)
        for i in 0..<16 {
            let j = chunk + i * 4
            w[i] = UInt32(message[j]) << 24 | UInt32(message[j + 1]) << 16 | UInt32(message[j + 2]) << 8 | UInt32(message[j + 3])
        }
        for i in 16..<64 {
            let s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >> 3)
            let s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >> 10)
            w[i] = w[i - 16] &+ s0 &+ w[i - 7] &+ s1
        }
        var (a, b, c, d, e, f, g, hh) = (h[0], h[1], h[2], h[3], h[4], h[5], h[6], h[7])
        for i in 0..<64 {
            let s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)
            let choice = (e & f) ^ (~e & g)
            let t1 = hh &+ s1 &+ choice &+ k[i] &+ w[i]
            let s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)
            let majority = (a & b) ^ (a & c) ^ (b & c)
            let t2 = s0 &+ majority
            (hh, g, f, e, d, c, b, a) = (g, f, e, d &+ t1, c, b, a, t1 &+ t2)
        }
        h[0] = h[0] &+ a
        h[1] = h[1] &+ b
        h[2] = h[2] &+ c
        h[3] = h[3] &+ d
        h[4] = h[4] &+ e
        h[5] = h[5] &+ f
        h[6] = h[6] &+ g
        h[7] = h[7] &+ hh
    }
    return h.map { word in
        let hex = String(word, radix: 16)
        return String(repeating: "0", count: 8 - hex.count) + hex
    }.joined()
}
