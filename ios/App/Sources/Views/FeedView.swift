// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built, and
// its accessibility code has never run. The first build on a Mac is its first check.
//
// The feed (`FeedModel`, `Route.feed`, a page behind "More"): one sentence per entry, the three reactions of a friend's
// entry as toggle buttons, who reacted to an own entry. Thin. VoiceOver: the group of an entry's buttons is named with
// its sentence, the emoji are hidden, a chosen reaction is selected, what a reaction earned is announced and shown.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct FeedView: View {
    @State private var model: FeedModel?

    init(app: AppModel) {
        _model = State(initialValue: FeedModel(app: app))
    }

    var body: some View {
        if let model {
            FeedContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct FeedContent: View {
    let model: FeedModel
    @Environment(\.words) private var words
    @State private var opened = false

    var body: some View {
        List {
            if !model.loadProblem.isEmpty {
                Section {
                    Text(model.loadProblem.map { words($0) }.joined(separator: " "))
                    AsyncButton(words(.commonTryAgain), busy: model.working == .load) {
                        await model.tryAgain()
                    }
                }
            }
            if let message = model.message {
                Section {
                    Text(words(message))
                        .foregroundStyle(.red)
                }
            }
            if model.isLoaded {
                Section(words(.feedList)) {
                    if model.entries.isEmpty {
                        Text(words(.feedEmpty))
                    }
                    ForEach(model.entries, id: \.id) { entry in
                        FeedRow(entry: entry, model: model)
                    }
                }
            }
        }
        .navigationTitle(words(.feedTitle))
        // What went wrong is announced, not only shown (VoiceOver users would not find it otherwise).
        .onChange(of: model.message) { _, message in
            if let message {
                announce(words(message))
            }
        }
        .onChange(of: model.loadProblem) { _, problem in
            if !problem.isEmpty {
                announce(problem.map { words($0) }.joined(separator: " "))
            }
        }
        .task {
            guard !opened else {
                return
            }
            opened = true
            await model.open()
        }
    }
}

private struct FeedRow: View {
    let entry: FeedCard
    let model: FeedModel
    @Environment(\.words) private var words

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(words(entry.sentence))
            if !entry.offers.isEmpty {
                HStack {
                    ForEach(entry.offers, id: \.self) { reaction in
                        Button {
                            Task { await model.react(entryId: entry.id, reaction) }
                        } label: {
                            HStack(spacing: 4) {
                                Text(verbatim: reaction.emoji)
                                    .accessibilityHidden(true)
                                Text(words(reaction.nameKey))
                            }
                        }
                        .buttonStyle(.bordered)
                        .tint(entry.chosen == reaction ? .accentColor : .secondary)
                        .accessibilityAddTraits(entry.chosen == reaction ? .isSelected : [])
                        .disabled(model.isBusy)
                    }
                }
                // VoiceOver says which entry the buttons are for.
                .accessibilityElement(children: .contain)
                .accessibilityLabel(words(entry.sentence))
            }
            if let earned = entry.earned {
                // Shown, and announced.
                Text(words(earned))
                    .font(.footnote)
                    .onAppear { announce(words(earned)) }
            }
            ForEach(Array(entry.reactedBy.enumerated()), id: \.offset) { _, line in
                HStack(spacing: 4) {
                    Text(verbatim: line.reaction.emoji)
                        .accessibilityHidden(true)
                    Text(words(line.words))
                }
                .font(.footnote)
            }
        }
    }
}
