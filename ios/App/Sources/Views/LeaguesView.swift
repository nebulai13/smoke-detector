// The simulator's accessibility audit and the UI tests ran it; nobody has heard it with VoiceOver on a device yet
// (README "What only a device can show").
//
// The leagues screen (`LeaguesModel`, `Route.leagues`): the five toggles, the dates of what is shown (one place,
// announced when it changes), the note, the award, the standings (of a friend in a running league only ahead, level
// or behind: the model holds nothing more), the way to the period before and back, and to the friends when nobody is
// there to compare with. Thin: every decision is the model's.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct LeaguesView: View {
    @State private var model: LeaguesModel?

    init(app: AppModel) {
        _model = State(initialValue: LeaguesModel(app: app))
    }

    var body: some View {
        if let model {
            LeaguesContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct LeaguesContent: View {
    let model: LeaguesModel
    @Environment(\.words) private var words
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var opened = false

    var body: some View {
        List {
            Section(titled: words(.leaguesWhich)) {
                // Side by side (scrolled), one under the other at the accessibility text sizes: never cut off.
                if dynamicTypeSize.isAccessibilitySize {
                    VStack(alignment: .leading, spacing: 8) {
                        kindButtons
                    }
                } else {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            kindButtons
                        }
                    }
                }
            }
            Section {
                // The one place that says which period is shown (or that there is none): announced when it changes.
                if model.loading {
                    ProgressView()
                        .accessibilityLabel(words(.commonLoading))
                } else if let announcement = model.announcement {
                    Text(words(announcement))
                        .font(.headline)
                }
                if let note = model.note {
                    Text(words(note))
                        .font(.footnote)
                        .foregroundStyle(Colours.inkSoft)
                }
                if let award = model.award {
                    Text(words(award))
                }
                if let problem = model.loadProblem {
                    Text(words(problem))
                    AsyncButton(words(.commonTryAgain), busy: model.loading) {
                        await model.tryAgain()
                    }
                }
            }
            if !model.rows.isEmpty {
                Section(titled: words(.leaguesStandings)) {
                    ForEach(model.rows, id: \.userId) { row in
                        StandingRowView(row: row)
                    }
                }
            }
            if model.alone {
                Section {
                    Text(words(.leaguesAlone))
                    Button(words(.leaguesAddFriends)) {
                        model.app.show(.friends)
                    }
                }
            }
            if model.canGoBefore || model.canGoCurrent {
                Section {
                    if model.canGoBefore {
                        AsyncButton(words(.leaguesBefore)) {
                            await model.before()
                        }
                        .disabled(model.loading)
                    }
                    if model.canGoCurrent {
                        AsyncButton(words(.leaguesCurrent)) {
                            await model.current()
                        }
                        .disabled(model.loading)
                    }
                }
            }
        }
        .navigationTitle(words(.leaguesTitle))
        .task {
            guard !opened else {
                return
            }
            opened = true
            await model.open()
        }
        .onChange(of: model.announcement) { _, announcement in
            if let announcement {
                announce(words(announcement))
            }
        }
    }

    private var kindButtons: some View {
        ForEach(model.kinds, id: \.self) { kind in
            Button(words(kind.labelKey)) {
                Task { await model.choose(kind) }
            }
            .buttonStyle(ChoiceButtonStyle(chosen: model.kind == kind))
            .accessibilityAddTraits(model.kind == kind ? .isSelected : [])
        }
    }
}

/// A row of the standings: the rank (when there is one to show), the name ("You" for the user, marked), the facts,
/// and what ends the row.
private struct StandingRowView: View {
    let row: StandingRow
    @Environment(\.words) private var words

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        // One under the other at the accessibility text sizes, where the result would squeeze the name.
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
        layout {
            if let rank = row.rank {
                Text(words(rank))
                    .monospacedDigit()
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(row.name.map { $0 } ?? words(.leaguesYou))
                    .fontWeight(row.you ? .bold : .regular)
                if !row.facts.isEmpty {
                    Text(row.facts.map { words($0) }.joined(separator: " · "))
                        .font(.footnote)
                        .foregroundStyle(Colours.inkSoft)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let result = row.result {
                // A percentage and its sign stay on one line.
                Text(words(result))
                    .lineLimit(1)
                    .fixedSize()
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(row.you ? .isSelected : [])
    }
}
