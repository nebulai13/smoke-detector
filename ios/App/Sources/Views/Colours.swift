// The colours and small layouts that keep the screens readable (NFR-09, WCAG 2.1 AA). The colours are the colour sets
// of Resources/Assets.xcassets, light and dark, taken from the web's checked tokens (web/src/ui/tokens.css, BRAND.md):
// the system's grey (`.secondary`, about 3.4:1), blue (4.0:1) and red (3.5:1) are too weak for text.

import SwiftUI

enum Colours {
    /// Quieter text (hints, details, headers): --ink-soft, 4.5:1 or more on the screens' backgrounds.
    static let inkSoft = Color("InkSoft")
    /// The mark of a problem: --problem, neutral, never red (BRAND.md).
    static let problem = Color("Problem")
    /// The words of a button that deletes: red, as iOS does it, but darker (lighter in dark mode) than the system's. For
    /// nothing else: a problem or a count over the limit is never red (BRAND.md).
    static let destructive = Color("Destructive")
    /// Text on a filled accent button: --action-fg (white in light mode, dark in dark mode, where the accent is light).
    static let onAccent = Color("OnAccent")
}

extension View {
    /// The big filled button: its words in `OnAccent` on the accent (the system's white is 1.8:1 on the dark mode's).
    func prominentButton() -> some View {
        buttonStyle(.borderedProminent)
            .foregroundStyle(Colours.onAccent)
    }

    /// The value of a picker or of a row with a label, in `InkSoft` (the system's grey is too weak).
    func softValue() -> some View {
        tint(Colours.inkSoft)
            .labeledContentStyle(SoftValueStyle())
    }
}

/// `LabeledContent` as the system draws it, its value in `InkSoft`.
struct SoftValueStyle: LabeledContentStyle {
    func makeBody(configuration: Configuration) -> some View {
        LabeledContent {
            configuration.content
                .foregroundStyle(Colours.inkSoft)
        } label: {
            configuration.label
        }
        .labeledContentStyle(.automatic)
    }
}

/// A section's header in `InkSoft` (the system's grey is too weak); still a heading for VoiceOver.
struct SectionTitle: View {
    let title: String

    init(_ title: String) {
        self.title = title
    }

    var body: some View {
        Text(title)
            .foregroundStyle(Colours.inkSoft)
            .accessibilityAddTraits(.isHeader)
    }
}

extension Section where Parent == SectionTitle, Footer == EmptyView, Content: View {
    /// `Section(_:content:)` with the header in `InkSoft`.
    @MainActor init(titled title: String, @ViewBuilder content: () -> Content) {
        self.init(content: content, header: { SectionTitle(title) })
    }
}

/// What went wrong: in the text's own colour with a neutral mark, never red (BRAND.md: Dex never flashes red). The
/// mark is hidden from VoiceOver, which reads the words.
struct ProblemText: View {
    let text: String

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Image(systemName: "exclamationmark.circle")
                .foregroundStyle(Colours.problem)
                .accessibilityHidden(true)
            Text(text)
        }
    }
}

/// One of several choices shown as buttons (a league, a reaction): the chosen one filled with the accent and its
/// words in `OnAccent`, the others in `InkSoft` on a light fill of it. Each 4.5:1 or more, light and dark. One style
/// for both states, so that a button keeps its identity (and VoiceOver its place) when it is chosen.
struct ChoiceButtonStyle: ButtonStyle {
    let chosen: Bool

    func makeBody(configuration: Configuration) -> some View {
        ChoiceLabel(configuration: configuration, chosen: chosen)
    }

    private struct ChoiceLabel: View {
        let configuration: ButtonStyleConfiguration
        let chosen: Bool
        @Environment(\.isEnabled) private var isEnabled

        var body: some View {
            configuration.label
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .foregroundStyle(chosen ? Colours.onAccent : Colours.inkSoft)
                .background(chosen ? Color.accentColor : Colours.inkSoft.opacity(0.12), in: .capsule)
                .contentShape(.capsule)
                // A disabled button may be weak (WCAG exempts it).
                .opacity(isEnabled ? (configuration.isPressed ? 0.7 : 1) : 0.5)
        }
    }
}

/// A row of things side by side, one under the other at the accessibility text sizes (where side by side they would
/// be cut off). One layout for both, so that the views keep their identity when the size changes.
struct AdaptiveStack<Content: View>: View {
    let content: Content
    @Environment(\.dynamicTypeSize) private var size

    init(@ViewBuilder content: () -> Content) {
        self.content = content()
    }

    var body: some View {
        let layout = size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout())
        layout {
            content
        }
    }
}

/// A text field (or secure field) with its words shown above it: a filled field ("6") no longer shows its
/// placeholder, so the words stay visible. VoiceOver hears them once, as the field's label (the words above are
/// hidden); UI tests find the field by them. The field is given without a placeholder, with all its own modifiers.
/// A tap on the words starts the typing too: in an empty field they are all there is to see.
struct LabelledField<Field: View>: View {
    let label: String
    let field: Field
    @FocusState private var focused: Bool

    init(_ label: String, @ViewBuilder field: () -> Field) {
        self.label = label
        self.field = field()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.footnote)
                .foregroundStyle(Colours.inkSoft)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityHidden(true)
            field
                .accessibilityLabel(label)
                .focused($focused)
        }
        .contentShape(.rect)
        .onTapGesture {
            focused = true
        }
    }
}
