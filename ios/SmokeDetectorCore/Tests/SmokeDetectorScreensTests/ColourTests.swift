import Foundation
import XCTest

/// The text colours of the app (`ios/App/Resources/Assets.xcassets`) against the backgrounds of its forms: WCAG 2.1 AA
/// asks for 4.5:1 (NFR-09). The app's accessibility audit measures pixels and is unsure near the limit; this is exact.
final class ColourTests: XCTestCase {
    private struct Colour {
        var red: Double
        var green: Double
        var blue: Double

        init(_ hex: Int) {
            red = Double(hex >> 16 & 0xff) / 255
            green = Double(hex >> 8 & 0xff) / 255
            blue = Double(hex & 0xff) / 255
        }

        private var luminance: Double {
            func linear(_ value: Double) -> Double {
                value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
        }

        func contrast(to other: Colour) -> Double {
            let (one, two) = (luminance, other.luminance)
            return (max(one, two) + 0.05) / (min(one, two) + 0.05)
        }
    }

    /// The page and the rows of a grouped form, as the system draws them.
    private let grounds = [false: [Colour(0xF2F2F7), Colour(0xFFFFFF)], true: [Colour(0x000000), Colour(0x1C1C1E)]]

    func test_NFR_09_every_text_colour_is_readable_on_the_forms_in_light_and_dark() throws {
        for name in ["InkSoft", "AccentColor", "Destructive"] {
            try assertContrast(of: name, atLeast: 4.5)
        }
    }

    /// The mark beside a problem is a picture, its words stand next to it in the text's colour: 3:1 (WCAG 1.4.11).
    func test_NFR_09_the_mark_of_a_problem_is_seen_in_light_and_dark() throws {
        try assertContrast(of: "Problem", atLeast: 3)
    }

    func test_NFR_09_the_words_on_a_filled_button_are_readable_in_light_and_dark() throws {
        for dark in [false, true] {
            let contrast = try colour("OnAccent", dark: dark).contrast(to: colour("AccentColor", dark: dark))
            XCTAssertGreaterThanOrEqual(contrast, 4.5, dark ? "dark" : "light")
        }
    }

    /// The system's grey (`.secondary`), red and the like are too weak for text: the views name only the colours checked
    /// here, `.primary`, or what they were given. (`Colours.swift` is where the names are made.)
    func test_NFR_09_the_views_use_no_other_text_colours() throws {
        let folder = try Repository.required().appendingPathComponent("ios/App/Sources/Views")
        let files = try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)
            .filter { $0.pathExtension == "swift" && $0.lastPathComponent != "Colours.swift" }
        XCTAssertGreaterThan(files.count, 10, "the views are not where they were")
        let weak = try NSRegularExpression(pattern: #"(\(|\? |: |Color)\.(secondary|tertiary|quaternary|gray|red|orange|yellow|green|mint|teal|cyan|blue|indigo|purple|pink|brown)\b"#)
        for file in files {
            for (index, line) in try String(contentsOf: file, encoding: .utf8).components(separatedBy: "\n").enumerated() {
                let found = weak.firstMatch(in: line, range: NSRange(line.startIndex..., in: line))
                XCTAssertNil(found, "\(file.lastPathComponent):\(index + 1): \(line.trimmingCharacters(in: .whitespaces))")
            }
        }
    }

    /// The measure itself: black on white is 21:1, and the system's grey and red, which the app does not use for text, fail.
    func test_NFR_09_the_measure_knows_a_weak_colour() {
        XCTAssertEqual(Colour(0x000000).contrast(to: Colour(0xFFFFFF)), 21, accuracy: 0.01)
        XCTAssertLessThan(Colour(0x8A8A8E).contrast(to: Colour(0xFFFFFF)), 4.5)
        XCTAssertLessThan(Colour(0xFF383C).contrast(to: Colour(0xFFFFFF)), 4.5, "the system's red")
    }

    private func assertContrast(of name: String, atLeast limit: Double) throws {
        for dark in [false, true] {
            let colour = try colour(name, dark: dark)
            for ground in try XCTUnwrap(grounds[dark]) {
                XCTAssertGreaterThanOrEqual(colour.contrast(to: ground), limit, "\(name), \(dark ? "dark" : "light")")
            }
        }
    }

    private func colour(_ name: String, dark: Bool) throws -> Colour {
        let url = try Repository.required().appendingPathComponent("ios/App/Resources/Assets.xcassets/\(name).colorset/Contents.json")
        let root = try XCTUnwrap(try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let colours = try XCTUnwrap(root["colors"] as? [[String: Any]])
        let entry = try XCTUnwrap(colours.first { ($0["appearances"] != nil) == dark }, "\(name) has no such appearance")
        let parts = try XCTUnwrap((entry["color"] as? [String: Any])?["components"] as? [String: String])
        XCTAssertEqual(parts["alpha"], "1.000", "\(name) must be opaque: its contrast is worked out here")
        func part(_ key: String) throws -> Int {
            let text = try XCTUnwrap(parts[key])
            return try XCTUnwrap(Int(text.dropFirst(2), radix: 16), "\(name): \(key) is not written as 0x..")
        }
        return try Colour(part("red") << 16 | part("green") << 8 | part("blue"))
    }
}
