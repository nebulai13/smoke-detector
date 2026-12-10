// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built, and
// its accessibility code has never run. The first build on a Mac is its first check.
//
// Badges and health milestones (`ProgressModel`, `Route.progress`, a page behind "More"). Named `ProgressScreenView`, not
// `ProgressView` (SwiftUI's). Thin. The disclaimer and the lead stand BEFORE the milestones (LEG-04), the sources at
// the end; a new badge is announced ("New badge: …"), no sound. `close()` when the page goes away: an answer that
// arrives later is not remembered as shown.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct ProgressScreenView: View {
    @State private var model: ProgressModel?

    init(app: AppModel) {
        _model = State(initialValue: ProgressModel(app: app, shownBadges: DefaultsShownBadges()))
    }

    var body: some View {
        if let model {
            ProgressContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct ProgressContent: View {
    let model: ProgressModel
    @Environment(\.words) private var words
    @State private var opened = false

    var body: some View {
        List {
            if !model.celebration.isEmpty {
                Section {
                    ForEach(Array(model.celebration.enumerated()), id: \.offset) { _, line in
                        Text(words(line))
                            .font(.headline)
                    }
                }
            }
            badgesSection
            healthSection
        }
        .navigationTitle(words(.progressScreenTitle))
        .task {
            guard !opened else {
                return
            }
            opened = true
            await model.open()
        }
        .onDisappear {
            model.close()
            opened = false
        }
        .onChange(of: model.celebration) { _, lines in
            if !lines.isEmpty {
                announce(lines.map { words($0) }.joined(separator: " "))
            }
        }
    }

    @ViewBuilder
    private var badgesSection: some View {
        Section {
            if !model.badgesProblem.isEmpty {
                Text(model.badgesProblem.map { words($0) }.joined(separator: " "))
                AsyncButton(words(.commonTryAgain)) {
                    await model.tryAgainBadges()
                }
            }
            if let count = model.earnedCount {
                Text(words(count))
            }
            Text(words(.progressScreenWhenAwarded))
                .font(.footnote)
                .foregroundStyle(.secondary)
            ForEach(model.badges, id: \.key) { badge in
                VStack(alignment: .leading, spacing: 2) {
                    HStack {
                        Text(words(badge.name))
                            .font(.headline)
                        if badge.isNew {
                            Text(words(.progressScreenNewBadgeLabel))
                                .font(.caption.bold())
                        }
                    }
                    Text(words(badge.about))
                        .font(.footnote)
                    Text(words(badge.state))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .combine)
            }
        } header: {
            Text(words(.progressScreenBadges))
        }
    }

    @ViewBuilder
    private var healthSection: some View {
        Section {
            // Before the milestones: what they are and what they are not (LEG-04).
            Text(words(.progressScreenDisclaimer))
                .font(.footnote)
            Text(words(.progressScreenLead))
            if !model.healthProblem.isEmpty {
                Text(model.healthProblem.map { words($0) }.joined(separator: " "))
                AsyncButton(words(.commonTryAgain)) {
                    await model.tryAgainHealth()
                }
            }
            if let since = model.since {
                Text(words(since))
            }
            if let vaping = model.vaping {
                Text(words(vaping))
                    .font(.footnote)
            }
            ForEach(model.milestones, id: \.key) { milestone in
                VStack(alignment: .leading, spacing: 2) {
                    Text(words(milestone.heading))
                        .font(.headline)
                    Text(words(milestone.summary))
                        .font(.footnote)
                    Text(words(milestone.state))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .combine)
            }
            Text(words(.progressScreenSources))
                .font(.caption)
                .foregroundStyle(.secondary)
        } header: {
            Text(words(.progressScreenHealth))
        }
    }
}
