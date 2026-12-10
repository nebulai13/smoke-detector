// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// Turns the screen models' words (`TextKey`, `Phrase`) into text, in the language the app speaks
// (`AppModel.language`), not only the device's: words without placeholders from the `.lproj` of that language, which
// Xcode compiles from `Resources/Localizable.xcstrings`; words with placeholders (plurals among them) through
// `LocalizedStringResource` with the language's locale. UNVERIFIED: that both find the same language's words, and that
// the plural forms come out right ("1 minute" / "9 minutes", "1 Minute" / "9 Minuten").

import Foundation
import SmokeDetectorScreens
import SwiftUI

struct Words: Sendable {
    let language: Language

    private var locale: Locale {
        Locale(identifier: language.rawValue)
    }

    /// The compiled strings of the language; the main bundle (its development language) when there are none.
    private var bundle: Bundle {
        Bundle.main.path(forResource: language.rawValue, ofType: "lproj").flatMap(Bundle.init(path:)) ?? .main
    }

    /// The words of a key that has no placeholder.
    func callAsFunction(_ key: TextKey) -> String {
        bundle.localizedString(forKey: key.rawValue, value: nil, table: nil)
    }

    /// The words of one argument (a name, or the words of a key such as "a former friend").
    func callAsFunction(_ argument: PhraseArgument) -> String {
        switch argument {
        case let .text(text): text
        case let .key(key): self(key)
        case let .number(value): NumberWords.format(value, language: language)
        }
    }

    /// The words of a phrase in the app's language. A key with placeholders is looked up as a
    /// `LocalizedStringResource` whose arguments come from the interpolation of its default value, so that the
    /// catalog's plural variations are chosen by the number and `%lld` is grouped in the language ("12.500"). Its key
    /// must be written out (`StaticString`), hence one line per key: every plural key, and the keys of slices 1 and 2
    /// with placeholders. Any other key with placeholders (slice 3's non-plural ones) is formatted from its words with
    /// `String(format:locale:)`, which is right as long as it has no plural variations: a plural key added to the
    /// catalog must get its line here.
    func callAsFunction(_ phrase: Phrase) -> String {
        let arguments = phrase.arguments
        guard !arguments.isEmpty else {
            return self(phrase.key)
        }
        func n(_ index: Int) -> Int {
            if index < arguments.count, case let .number(value) = arguments[index] {
                return value
            }
            return 0
        }
        func t(_ index: Int) -> String {
            guard index < arguments.count else {
                return ""
            }
            switch arguments[index] {
            case let .text(text): return text
            case let .key(key): return self(key)
            case let .number(value): return NumberWords.format(value, language: language)
            }
        }
        let resource: LocalizedStringResource
        switch phrase.key {
        case .problemRateLimited: resource = LocalizedStringResource("problem.rateLimited", defaultValue: "\(n(0))", locale: locale)
        case .offlineLogged: resource = LocalizedStringResource("offline.logged", defaultValue: "\(n(0))", locale: locale)
        case .loginLockedForEverybody: resource = LocalizedStringResource("login.lockedForEverybody", defaultValue: "\(n(0))", locale: locale)
        case .dashboardLeft: resource = LocalizedStringResource("dashboard.left", defaultValue: "\(n(0))", locale: locale)
        case .dashboardWaiting: resource = LocalizedStringResource("dashboard.waiting", defaultValue: "\(n(0))", locale: locale)
        case .eventUnderLimitDay: resource = LocalizedStringResource("event.under_limit_day", defaultValue: "\(n(0))", locale: locale)
        case .eventStreakExtended: resource = LocalizedStringResource("event.streak_extended", defaultValue: "\(n(0))", locale: locale)
        case .eventStreakMilestone: resource = LocalizedStringResource("event.streak_milestone", defaultValue: "\(n(0))", locale: locale)
        case .eventLevelUp: resource = LocalizedStringResource("event.level_up", defaultValue: "\(n(0))", locale: locale)
        case .progressDays: resource = LocalizedStringResource("progress.days", defaultValue: "\(n(0))", locale: locale)
        case .logoutLost: resource = LocalizedStringResource("logout.lost", defaultValue: "\(n(0))", locale: locale)
        case .dashboardCount: resource = LocalizedStringResource("dashboard.count", defaultValue: "\(n(0)) \(n(1))", locale: locale)
        case .dashboardOpenYesterday: resource = LocalizedStringResource("dashboard.openYesterday", defaultValue: "\(n(0)) \(n(1))", locale: locale)
        case .progressToNextLevelValue: resource = LocalizedStringResource("progress.toNextLevelValue", defaultValue: "\(n(0)) \(n(1))", locale: locale)
        case .dashboardOpenDay: resource = LocalizedStringResource("dashboard.openDay", defaultValue: "\(t(0)) \(n(1)) \(n(2))", locale: locale)
        case .dashboardLog: resource = LocalizedStringResource("dashboard.log", defaultValue: "\(t(0))", locale: locale)
        case .inboxSentTo: resource = LocalizedStringResource("inbox.sentTo", defaultValue: "\(t(0))", locale: locale)
        case .dashboardCheckInDay: resource = LocalizedStringResource("dashboard.checkInDay", defaultValue: "\(t(0))", locale: locale)
        case .dashboardStreakEndedOn: resource = LocalizedStringResource("dashboard.streakEndedOn", defaultValue: "\(t(0))", locale: locale)
        case .dashboardNudgedBy: resource = LocalizedStringResource("dashboard.nudgedBy", defaultValue: "\(t(0))", locale: locale)
        // slice 3: the plural keys
        case .friendsCheckInStreak: resource = LocalizedStringResource("friends.checkInStreak", defaultValue: "\(n(0))", locale: locale)
        case .friendsUnderLimitStreak: resource = LocalizedStringResource("friends.underLimitStreak", defaultValue: "\(n(0))", locale: locale)
        case .friendsBadges: resource = LocalizedStringResource("friends.badges", defaultValue: "\(n(0))", locale: locale)
        case .duelsCounted: resource = LocalizedStringResource("duels.counted", defaultValue: "\(t(0)) \(n(1))", locale: locale)
        case .leaguesSmokeFree: resource = LocalizedStringResource("leagues.smokeFree", defaultValue: "\(n(0))", locale: locale)
        case .leaguesCheckIns: resource = LocalizedStringResource("leagues.checkIns", defaultValue: "\(n(0))", locale: locale)
        case .leaguesCounted: resource = LocalizedStringResource("leagues.counted", defaultValue: "\(n(0))", locale: locale)
        default:
            // No plural: the words of the key with its arguments in order (`%%` becomes one `%`). A number is put in
            // as text grouped in the app's language ("1,250 XP", "1.250 XP"): every `%lld` becomes `%@`.
            let format = self(phrase.key).replacingOccurrences(of: "%lld", with: "%@")
            let values: [any CVarArg] = arguments.indices.map { index -> any CVarArg in
                if case .number = arguments[index] {
                    return NumberWords.format(n(index), language: language)
                }
                return t(index)
            }
            return String(format: format, locale: locale, arguments: values)
        }
        return String(localized: resource)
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

/// A button whose action is `async`; disabled while `busy` (so a second tap sends nothing). The progress indicator
/// says "Loading" to VoiceOver.
struct AsyncButton: View {
    let title: String
    let busy: Bool
    /// `.destructive` for a button that deletes (the system colours it and says so to VoiceOver).
    let role: ButtonRole?
    let action: @MainActor () async -> Void
    @Environment(\.words) private var words

    init(_ title: String, busy: Bool = false, role: ButtonRole? = nil, action: @escaping @MainActor () async -> Void) {
        self.title = title
        self.busy = busy
        self.role = role
        self.action = action
    }

    var body: some View {
        Button(role: role) {
            Task { await action() }
        } label: {
            HStack {
                Text(title)
                if busy {
                    ProgressView()
                        .accessibilityLabel(words(.commonLoading))
                }
            }
        }
        .disabled(busy)
    }
}

/// Says `text` to VoiceOver now (a notice that appeared: `login.resent`, `offline.logged`, …). UNVERIFIED (never run):
/// `AccessibilityNotification.Announcement` of iOS 17.
@MainActor
func announce(_ text: String) {
    AccessibilityNotification.Announcement(text).post()
}

/// "Done" above the number pad, which has no return key: ends the editing (`dismiss`). The words are the catalog's
/// `common.done` ("Done", "Fertig").
struct NumberPadDone: ToolbarContent {
    let dismiss: () -> Void
    @Environment(\.words) private var words

    var body: some ToolbarContent {
        ToolbarItemGroup(placement: .keyboard) {
            Spacer()
            Button(words(.commonDone), action: dismiss)
        }
    }
}
