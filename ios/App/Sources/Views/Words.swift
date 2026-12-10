// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// Turns the screen models' words (`TextKey`, `Phrase`) into text, in the language the app speaks
// (`AppModel.language`), not only the device's: the strings are looked up in the `.lproj` of that language, which
// Xcode compiles from `Resources/Localizable.xcstrings`.

import Foundation
import SmokeDetectorScreens
import SwiftUI

struct Words: Sendable {
    let language: Language

    /// The compiled strings of the language; the main bundle (its development language) when there are none.
    private var bundle: Bundle {
        Bundle.main.path(forResource: language.rawValue, ofType: "lproj").flatMap(Bundle.init(path:)) ?? .main
    }

    /// The words of a key that has no placeholder.
    func callAsFunction(_ key: TextKey) -> String {
        bundle.localizedString(forKey: key.rawValue, value: nil, table: nil)
    }

    /// The words of a phrase: `%lld` and `%@` filled in order; a `.key` argument is the words of that key in the same
    /// language. A plural key chooses its form by its number (the catalog's plural variations).
    func callAsFunction(_ phrase: Phrase) -> String {
        let format = self(phrase.key)
        guard !phrase.arguments.isEmpty else {
            return format
        }
        let arguments: [any CVarArg] = phrase.arguments.map { argument in
            switch argument {
            case let .number(value): Int64(value)
            case let .text(text): text
            case let .key(key): self(key)
            }
        }
        return String(format: format, locale: Locale(identifier: language.rawValue), arguments: arguments)
    }
}

private struct WordsKey: EnvironmentKey {
    static let defaultValue = Words(language: .en)
}

extension EnvironmentValues {
    var words: Words {
        get { self[WordsKey.self] }
        set { self[WordsKey.self] = newValue }
    }
}

/// A problem said at a field, or nothing.
struct FieldProblem: View {
    let phrase: Phrase?
    @Environment(\.words) private var words

    init(_ phrase: Phrase?) {
        self.phrase = phrase
    }

    var body: some View {
        if let phrase {
            Text(words(phrase))
                .font(.footnote)
                .foregroundStyle(.red)
        }
    }
}

/// A button whose action is `async`; disabled while `busy` (so a second tap sends nothing).
struct AsyncButton: View {
    let title: String
    let busy: Bool
    let action: @MainActor () async -> Void

    init(_ title: String, busy: Bool = false, action: @escaping @MainActor () async -> Void) {
        self.title = title
        self.busy = busy
        self.action = action
    }

    var body: some View {
        Button {
            Task { await action() }
        } label: {
            HStack {
                Text(title)
                if busy {
                    ProgressView()
                }
            }
        }
        .disabled(busy)
    }
}
