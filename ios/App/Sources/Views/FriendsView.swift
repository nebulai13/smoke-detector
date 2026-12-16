// The simulator's accessibility audit and the UI tests ran it; nobody has heard it with VoiceOver on a device yet
// (README "What only a device can show").
//
// The friends screen (`FriendsModel`, `Route.friends`): requests to the user, the friends with their cards, the own
// requests, the own invite (shared with the share sheet), adding by code, blocks, nudging, and the questions as
// alerts. Thin: every decision is the model's. VoiceOver: each button says its verb and is named with the person
// ("Accept Carol"); a status is announced; after a change whose button is gone VoiceOver goes to the heading "Your
// friends"; after a nudge to its sentence; after a refused code to the field.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct FriendsView: View {
    @State private var model: FriendsModel?

    init(app: AppModel) {
        _model = State(initialValue: FriendsModel(app: app))
    }

    var body: some View {
        if let model {
            FriendsContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct FriendsContent: View {
    @Bindable var model: FriendsModel
    @Environment(\.words) private var words
    @State private var opened = false
    @FocusState private var codeFocused: Bool
    @AccessibilityFocusState private var voiceOver: FriendsTarget?

    var body: some View {
        List {
            if let problem = model.loadProblem {
                Section {
                    Text(words(problem))
                    AsyncButton(words(.commonTryAgain), busy: model.working == .load) {
                        await model.tryAgain()
                    }
                }
            }
            if let message = model.message {
                Section {
                    ProblemText(words(message))
                }
            }
            if model.isLoaded {
                incomingSection
                friendsSection
                outgoingSection
                inviteSection
                addSection
                blockedSection
            }
        }
        .navigationTitle(words(.friendsTitle))
        .task {
            guard !opened else {
                return
            }
            opened = true
            await model.open()
        }
        .onChange(of: model.status) { _, status in
            if let status {
                announce(words(status))
            }
        }
        .onChange(of: model.app.heldInvite) { _, held in
            // A link that arrives while this screen is shown is answered now (I2).
            if held != nil {
                Task { await model.inviteArrived() }
            }
        }
        .safeAreaInset(edge: .bottom) {
            // What the last action did, shown until the next one (not only announced).
            if let status = model.status {
                Text(words(status))
                    .font(.footnote)
                    .padding(8)
                    .frame(maxWidth: .infinity)
                    .background(.thinMaterial)
            }
        }
        .alert(model.questionWords.map { words($0.title) } ?? "", isPresented: questionShown, presenting: model.questionWords) { question in
            // The cancel button, and what dismissing the alert gives: the safe answer.
            Button(words(question.keep), role: .cancel) {
                model.keep()
            }
            Button(words(question.act), role: .destructive) {
                // The question is taken here, synchronously: by the time a task runs, the alert's dismissal may have
                // changed what the model holds (the slice-3 audit).
                guard let asked = model.question else {
                    return
                }
                model.keep()
                Task {
                    await model.confirm(asked)
                    voiceOver = .friendsHeading
                }
            }
        } message: { question in
            Text(words(question.text))
        }
    }

    @ViewBuilder
    private var incomingSection: some View {
        if !model.incoming.isEmpty {
            Section(titled: words(.friendsIncomingTitle)) {
                ForEach(model.incoming, id: \.userId) { person in
                    VStack(alignment: .leading, spacing: 8) {
                        if let line = person.line {
                            Text(words(line))
                        }
                        AdaptiveStack {
                            personButton(.friendsAccept, .friendsAcceptName, person.name, busy: model.working == .accept(userId: person.userId)) {
                                await model.accept(userId: person.userId)
                                voiceOver = .friendsHeading
                            }
                            personButton(.friendsDecline, .friendsDeclineName, person.name, busy: model.working == .decline(userId: person.userId)) {
                                await model.decline(userId: person.userId)
                                voiceOver = .friendsHeading
                            }
                            Button(words(.friendsBlock)) {
                                model.askToBlock(userId: person.userId)
                            }
                            .accessibilityLabel(words(Phrase(.friendsBlockName, .text(person.name))))
                            .disabled(model.isBusy)
                        }
                        .buttonStyle(.bordered)
                    }
                }
            }
        }
    }

    private var friendsSection: some View {
        Section {
            if model.friends.isEmpty {
                Text(words(.friendsNone))
            }
            ForEach(model.friends, id: \.userId) { friend in
                FriendCardView(card: friend, model: model, voiceOver: $voiceOver)
            }
        } header: {
            SectionTitle(words(.friendsListTitle))
                .accessibilityFocused($voiceOver, equals: .friendsHeading)
        }
    }

    @ViewBuilder
    private var outgoingSection: some View {
        if !model.outgoing.isEmpty {
            Section(titled: words(.friendsOutgoingTitle)) {
                ForEach(model.outgoing, id: \.userId) { person in
                    AdaptiveStack {
                        if let line = person.line {
                            Text(words(line))
                                .frame(maxWidth: .infinity, alignment: .leading)
                        } else {
                            Spacer()
                        }
                        personButton(.friendsWithdraw, .friendsWithdrawName, person.name, busy: model.working == .withdraw(userId: person.userId)) {
                            await model.withdraw(userId: person.userId)
                            voiceOver = .friendsHeading
                        }
                        .buttonStyle(.bordered)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var inviteSection: some View {
        if let invite = model.invite {
            Section(titled: words(.friendsInviteTitle)) {
                LabeledContent(words(.friendsInviteCode)) {
                    Text(verbatim: invite.code)
                        .font(.system(.title3, design: .monospaced))
                        // Never broken over two lines: the hyphen put there would be read as part of the code.
                        .lineLimit(1)
                        .minimumScaleFactor(0.4)
                        .textSelection(.enabled)
                }
                .softValue()
                Text(words(.friendsInviteText))
                    .font(.footnote)
                if let link = URL(string: invite.url) {
                    ShareLink(item: link) {
                        // No icon: at the largest text sizes the second line would begin under it.
                        Text(words(.friendsShare))
                    }
                    .disabled(model.isBusy)
                }
                AsyncButton(words(.friendsRenew), busy: model.working == .renew) {
                    model.askForNewCode()
                }
                .disabled(model.isBusy)
            }
        }
    }

    private var addSection: some View {
        Section(titled: words(.friendsAddTitle)) {
            LabelledField(words(.friendsCode)) {
                TextField(text: $model.code) { EmptyView() }
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                    .textContentType(nil)
                    .focused($codeFocused)
                    .accessibilityFocused($voiceOver, equals: .code)
                    .accessibilityHint(model.codeProblem.map { words($0) } ?? words(.friendsCodeHint))
            }
            Text(words(.friendsCodeHint))
                .font(.footnote)
                .foregroundStyle(Colours.inkSoft)
            FieldProblem(model.codeProblem)
            AsyncButton(words(.friendsSend), busy: model.working == .send) {
                await model.send()
                if model.codeProblem != nil || model.message != nil {
                    codeFocused = true
                    voiceOver = .code
                } else {
                    // Sent: the keyboard would cover the answer and the tab bar.
                    codeFocused = false
                }
            }
            .disabled(model.isBusy)
        }
    }

    @ViewBuilder
    private var blockedSection: some View {
        if !model.blocked.isEmpty {
            Section {
                ForEach(model.blocked, id: \.userId) { person in
                    AdaptiveStack {
                        Text(verbatim: person.name)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        personButton(.friendsUnblock, .friendsUnblockName, person.name, busy: model.working == .unblock(userId: person.userId)) {
                            await model.unblock(userId: person.userId)
                            voiceOver = .friendsHeading
                        }
                        .buttonStyle(.bordered)
                    }
                }
            } header: {
                SectionTitle(words(.friendsBlockedTitle))
            } footer: {
                Text(words(.friendsBlockedText))
                    .foregroundStyle(Colours.inkSoft)
            }
        }
    }

    /// A button whose words are the verb ("Accept") and whose name for VoiceOver says whom ("Accept Carol").
    private func personButton(_ verb: TextKey, _ named: TextKey, _ name: String, busy: Bool, action: @escaping @MainActor () async -> Void) -> some View {
        AsyncButton(words(verb), busy: busy, action: action)
            .accessibilityLabel(words(Phrase(named, .text(name))))
            .disabled(model.isBusy && !busy)
    }

    /// Shown while there is a question. The setter does nothing: an alert closes only through its buttons, and each
    /// button says what happens (a setter that cleared the question could run before the acting button's task).
    private var questionShown: Binding<Bool> {
        Binding(get: { model.question != nil }, set: { _ in })
    }
}

/// Where VoiceOver goes after a change on the friends screen.
private enum FriendsTarget: Hashable {
    case friendsHeading
    case code
    /// The sentence in place of a friend's "Nudge" button.
    case note(String)
}

/// A friend's card: what the model holds of the friend, and nothing more.
private struct FriendCardView: View {
    let card: FriendCard
    let model: FriendsModel
    var voiceOver: AccessibilityFocusState<FriendsTarget?>.Binding
    @Environment(\.words) private var words

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(verbatim: card.name)
                .font(.headline)
            Text([words(card.level), words(card.xp)].joined(separator: " · "))
            Text(words(card.checkInStreak))
            Text(words(card.underLimitStreak))
            Text(words(card.badgeCount))
            if !card.badges.isEmpty {
                // "Bob's badges": a list of chips, each by its name.
                VStack(alignment: .leading, spacing: 2) {
                    Text(words(Phrase(.friendsBadgesOf, .text(card.name))))
                        .font(.footnote)
                        .foregroundStyle(Colours.inkSoft)
                    ForEach(card.badges, id: \.self) { badge in
                        Text(words(badge.nameKey))
                            .font(.footnote)
                    }
                }
                .accessibilityElement(children: .combine)
            }
            if !card.milestones.isEmpty {
                // Each by its time only: nothing about the body (LEG-04). None at all: nothing is said.
                VStack(alignment: .leading, spacing: 2) {
                    Text(words(Phrase(.friendsMilestonesOf, .text(card.name))))
                        .font(.footnote)
                        .foregroundStyle(Colours.inkSoft)
                    ForEach(card.milestones, id: \.self) { milestone in
                        Text(words(milestone.timeKey))
                            .font(.footnote)
                    }
                }
                .accessibilityElement(children: .combine)
            }
            if let note = card.nudgeNote {
                Text(words(note))
                    .font(.footnote)
                    .accessibilityFocused(voiceOver, equals: .note(card.userId))
            }
            AdaptiveStack {
                if card.nudgeNote == nil {
                    AsyncButton(words(.friendsNudge), busy: model.working == .nudge(userId: card.userId)) {
                        await model.nudge(userId: card.userId)
                        if model.friends.first(where: { $0.userId == card.userId })?.nudgeNote != nil {
                            voiceOver.wrappedValue = .note(card.userId)
                        }
                    }
                    .accessibilityLabel(words(Phrase(.friendsNudgeName, .text(card.name))))
                    .disabled(model.isBusy)
                }
                Button(words(.friendsRemove)) {
                    model.askToRemove(userId: card.userId)
                }
                .accessibilityLabel(words(Phrase(.friendsRemoveName, .text(card.name))))
                .disabled(model.isBusy)
                Button(words(.friendsBlock)) {
                    model.askToBlock(userId: card.userId)
                }
                .accessibilityLabel(words(Phrase(.friendsBlockName, .text(card.name))))
                .disabled(model.isBusy)
            }
            .buttonStyle(.bordered)
        }
    }
}
