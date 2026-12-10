// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built, and
// its accessibility code (labels, focus, announcements) has never run. The first build on a Mac is its first check.
//
// The duels screen (`DuelsModel`, `Route.duels`): challenges to the user and of the user, the running duels (of the
// friend only the counted days: the model holds nothing more), the finished ones, a new challenge, and the days of a
// duel as a table. Thin: every decision is the model's. VoiceOver: each button says its verb and is named with the
// duel ("Accept the duel with Bob"); a status is announced; after accept, decline and take back VoiceOver goes to the
// heading "New duel".

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct DuelsView: View {
    @State private var model: DuelsModel?

    init(app: AppModel) {
        _model = State(initialValue: DuelsModel(app: app))
    }

    var body: some View {
        if let model {
            DuelsContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct DuelsContent: View {
    @Bindable var model: DuelsModel
    @Environment(\.words) private var words
    @State private var opened = false
    @AccessibilityFocusState private var onNewDuel: Bool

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
                    Text(words(message))
                        .foregroundStyle(.red)
                }
            }
            if model.isLoaded {
                if model.isEmpty {
                    Section {
                        Text(words(.duelsNone))
                    }
                }
                listSection(.duelsIncomingTitle, model.incoming) { row in
                    HStack {
                        rowButton(.duelsAccept, .duelsAcceptName, row, busy: model.working == .accept(duelId: row.duelId)) {
                            await model.accept(duelId: row.duelId)
                            onNewDuel = true
                        }
                        rowButton(.duelsDecline, .duelsDeclineName, row, busy: model.working == .decline(duelId: row.duelId)) {
                            await model.decline(duelId: row.duelId)
                            onNewDuel = true
                        }
                    }
                }
                listSection(.duelsOutgoingTitle, model.outgoing) { row in
                    rowButton(.duelsWithdraw, .duelsWithdrawName, row, busy: model.working == .withdraw(duelId: row.duelId)) {
                        await model.withdraw(duelId: row.duelId)
                        onNewDuel = true
                    }
                }
                if !model.running.isEmpty {
                    Section {
                        Text(words(.duelsRunningNote))
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }
                }
                listSection(.duelsRunningTitle, model.running) { row in
                    daysButton(row)
                }
                listSection(.duelsFinishedTitle, model.finished) { row in
                    daysButton(row)
                }
                newDuelSection
            }
        }
        .navigationTitle(words(.duelsTitle))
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
    }

    @ViewBuilder
    private func listSection(_ title: TextKey, _ rows: [DuelRow], @ViewBuilder actions: @escaping (DuelRow) -> some View) -> some View {
        if !rows.isEmpty {
            Section(words(title)) {
                ForEach(rows, id: \.duelId) { row in
                    VStack(alignment: .leading, spacing: 6) {
                        Text(words(row.title))
                            .font(.headline)
                        if let detail = row.detail {
                            Text(words(detail))
                                .foregroundStyle(.secondary)
                        }
                        if let standing = row.standing {
                            Text(words(standing))
                        }
                        // A percentage and its sign stay on one line: the words have a no-break space.
                        ForEach(Array([row.mine, row.theirs, row.xp].compactMap { $0 }.enumerated()), id: \.offset) { _, fact in
                            Text(words(fact))
                                .font(.callout)
                        }
                        actions(row)
                            .buttonStyle(.bordered)
                        if let table = model.days[row.duelId] {
                            DaysTable(table: table)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func daysButton(_ row: DuelRow) -> some View {
        if row.showsDays {
            AsyncButton(words(.duelsShowDays), busy: model.loadingDays == row.duelId) {
                await model.toggleDays(duelId: row.duelId)
            }
            .accessibilityLabel(words(Phrase(.duelsShowDaysName, row.name)))
            .accessibilityValue(model.days[row.duelId] == nil ? Text(verbatim: "") : Text(words(Phrase(.duelsDaysTable, row.name))))
        }
    }

    /// A button whose words are the verb and whose name for VoiceOver says which duel.
    private func rowButton(_ verb: TextKey, _ named: TextKey, _ row: DuelRow, busy: Bool, action: @escaping @MainActor () async -> Void) -> some View {
        AsyncButton(words(verb), busy: busy, action: action)
            .accessibilityLabel(words(Phrase(named, row.name)))
            .disabled(model.isBusy && !busy)
    }

    private var newDuelSection: some View {
        Section {
            if model.opponents.isEmpty {
                Text(words(.duelsNoFriends))
                Button(words(.duelsToFriends)) {
                    model.app.show(.friends)
                }
            } else {
                Picker(words(.duelsWhom), selection: opponentChoice) {
                    ForEach(model.opponents, id: \.userId) { person in
                        Text(verbatim: person.name).tag(person.userId)
                    }
                }
                Picker(words(.duelsPeriod), selection: $model.period) {
                    ForEach(model.periods, id: \.self) { period in
                        Text(words(period.nameKey)).tag(period)
                    }
                }
                .pickerStyle(.inline)
                AsyncButton(words(.duelsChallenge), busy: model.working == .challenge) {
                    await model.challenge()
                }
                .disabled(model.isBusy)
            }
        } header: {
            Text(words(.duelsNewTitle))
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($onNewDuel)
        }
    }

    /// The friend chosen; none chosen (or one who is no friend any more) is the first.
    private var opponentChoice: Binding<String> {
        Binding(
            get: {
                let chosen = model.opponentId
                return model.opponents.contains { $0.userId == chosen } ? chosen ?? "" : model.opponents.first?.userId ?? ""
            },
            set: { model.opponentId = $0 }
        )
    }
}

/// "The days of the duel with Bob": the day, the user's level, the friend's level, in words.
private struct DaysTable: View {
    let table: DuelDaysTable
    @Environment(\.words) private var words

    var body: some View {
        Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 4) {
            GridRow {
                Text(words(.duelsDay))
                Text(words(.duelsYou))
                Text(words(table.name))
            }
            .font(.footnote.bold())
            .accessibilityAddTraits(.isHeader)
            ForEach(table.rows, id: \.day) { row in
                GridRow {
                    Text(verbatim: "\(row.day)")
                    Text(words(row.mine))
                    Text(words(row.theirs))
                }
                .font(.footnote)
                .accessibilityElement(children: .combine)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(words(Phrase(.duelsDaysTable, table.name)))
    }
}
