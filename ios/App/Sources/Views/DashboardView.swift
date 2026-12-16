// The simulator's accessibility audit and the UI tests ran it; nobody has heard it with VoiceOver on a device yet
// (README "What only a device can show").
//
// The dashboard (`DashboardModel`, `Route.home`): the count, the big log button with the product choice, undo, what
// waits, refused logs, the check-in and its celebration, earlier open days, nudges, the progress, and the logout
// question as an alert. Thin: every decision is the model's. The view feeds it the app's events: `scenePhase`
// (`.becameActive`, `.enteredBackground`), the connection watch (`.connectionRestored`) and
// `significantTimeChangeNotification` (`dayMayHaveChanged()`).
//
// Haptics (`Feedback`): the package's `Haptic` chooses them, this file plays them. No sounds: no sound file exists yet
// (BRAND.md, OQ-1).

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI
import UIKit

struct DashboardView: View {
    @State private var model: DashboardModel?

    /// Made for the account loaded now; `RootView` gives the view the account's id, so another account gets another
    /// model.
    init(app: AppModel) {
        _model = State(initialValue: DashboardModel(app: app, products: DefaultsLastProducts()))
    }

    var body: some View {
        if let model {
            DashboardContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct DashboardContent: View {
    let model: DashboardModel
    @Environment(\.words) private var words
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// `open()` once per appearance: a `.task` SwiftUI runs again does not load twice.
    @State private var opened = false
    @AccessibilityFocusState private var onLogButton: Bool
    /// The count's size: 56 points at the default text size, growing and shrinking with it.
    @ScaledMetric(relativeTo: .largeTitle) private var countSize: CGFloat = 56

    var body: some View {
        List {
            if let problem = model.loadProblem {
                Section {
                    Text(words(problem))
                    AsyncButton(words(.commonTryAgain)) {
                        await model.tryAgain()
                    }
                }
            }
            if let message = model.message {
                Section {
                    ProblemText(words(message))
                }
            }
            countSection
            logSection
            if let notice = model.storageNotice {
                Section {
                    AdaptiveStack {
                        Text(words(notice))
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Button(words(.dashboardOk)) {
                            model.dismissStorageNotice()
                        }
                    }
                }
            }
            if !model.notes.isEmpty {
                Section {
                    ForEach(model.notes, id: \.id) { note in
                        AdaptiveStack {
                            Text(words(note.text))
                                .frame(maxWidth: .infinity, alignment: .leading)
                            AsyncButton(words(.dashboardOk)) {
                                await model.dismiss(id: note.id)
                            }
                        }
                    }
                }
            }
            if !model.nudges.isEmpty {
                Section(titled: words(.dashboardNudgesTitle)) {
                    ForEach(Array(model.nudges.enumerated()), id: \.offset) { _, nudge in
                        Text(words(nudge))
                    }
                }
            }
            checkInSection
            if !model.openDayRows.isEmpty {
                Section(titled: words(.dashboardOpenTitle)) {
                    ForEach(model.openDayRows, id: \.date) { row in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(words(row.label))
                            AsyncButton(words(row.button), busy: model.checkingIn) {
                                await model.checkIn(date: row.date)
                            }
                        }
                    }
                }
            }
            progressSection
            Section {
                AsyncButton(words(.accountLogOut), busy: model.loggingOut) {
                    await model.logOut()
                }
            }
        }
        .navigationTitle(words(.dashboardTitle))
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
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .active:
                Task { await model.handle(.becameActive) }
            case .background:
                Task { await model.handle(.enteredBackground) }
            default:
                break
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: .connectionRestored)) { _ in
            Task { await model.handle(.connectionRestored) }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
            Task { await model.dayMayHaveChanged() }
        }
        .onChange(of: model.waiting) { _, waiting in
            if let waiting {
                announce(words(waiting))
            }
        }
        .onChange(of: model.storageNotice) { _, notice in
            if let notice {
                announce(words(notice))
            }
        }
        .onChange(of: model.notes) { old, notes in
            // A refused log is announced (not as an alert).
            if let new = notes.first(where: { note in !old.contains(note) }) {
                announce(words(new.text))
            }
        }
        .onChange(of: model.keptLogs) { _, _ in
            Feedback.logged()
        }
        .onChange(of: model.celebration) { _, celebration in
            guard let celebration else {
                return
            }
            Feedback.celebrate(celebration.events, reduceMotion: reduceMotion)
            announce(celebration.lines.map { words($0) }.joined(separator: " "))
        }
        .alert(words(.logoutQuestion), isPresented: questionShown) {
            // The cancel button, and what dismissing the alert gives: the safe answer.
            Button(words(.logoutStay), role: .cancel) {
                model.stayLoggedIn()
            }
            Button(words(.logoutAnyway), role: .destructive) {
                // The question is taken here, synchronously (as `FriendsView` does): a second tap, or the alert shown
                // again before the task runs, finds no question and does nothing. `stayLoggedIn()` only closes it.
                guard model.logoutQuestion != nil else {
                    return
                }
                model.stayLoggedIn()
                Task { await model.logOutAnyway() }
            }
        } message: {
            if let question = model.logoutQuestion {
                Text(words(question))
            }
        }
    }

    private var countSection: some View {
        Section(titled: words(.dashboardCountTitle)) {
            if let count = model.count {
                VStack(alignment: .leading, spacing: 4) {
                    // One element, read as a whole when it changes ("4 of 5", not "4").
                    Text(words(count))
                        .font(.system(size: countSize, weight: .bold, design: .rounded))
                        // On one line, made smaller rather than cut off at the largest sizes ("12 of 80").
                        .lineLimit(1)
                        .minimumScaleFactor(0.4)
                        .accessibilityAddTraits(.updatesFrequently)
                    if let countWords = model.countWords {
                        Text(words(countWords))
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private var logSection: some View {
        Section {
            AsyncButton(words(model.logButton)) {
                await model.log()
            }
            .font(.title)
            .prominentButton()
            .disabled(!model.canLog)
            .accessibilityFocused($onLogButton)
            Button(words(.dashboardOther)) {
                model.toggleProducts()
            }
            .disabled(!model.canLog)
            ForEach(model.productChoices, id: \.self) { product in
                AsyncButton(words(product.nameKey)) {
                    await model.log(product)
                    onLogButton = true
                }
                .disabled(!model.canLog)
            }
            if let waiting = model.waiting {
                Text(words(waiting))
                    .foregroundStyle(Colours.inkSoft)
            }
            if model.canUndo {
                AsyncButton(words(.dashboardUndo)) {
                    await model.undo()
                    // "Undo" is gone: VoiceOver goes on at the big button.
                    onLogButton = true
                }
            }
        }
    }

    @ViewBuilder
    private var checkInSection: some View {
        if model.isCheckedIn {
            Section {
                Text(words(.dashboardCheckedIn))
            }
        } else if model.canCheckIn {
            Section {
                AsyncButton(words(.dashboardCheckIn), busy: model.checkingIn) {
                    await model.checkIn()
                }
            }
        }
        if let celebration = model.celebration {
            Section(titled: words(.dashboardCelebration)) {
                ForEach(Array(celebration.lines.enumerated()), id: \.offset) { _, line in
                    Text(words(line))
                }
            }
        }
    }

    @ViewBuilder
    private var progressSection: some View {
        if let progress = model.progress {
            let language = words.language
            Section(titled: words(.progressTitle)) {
                LabeledContent(words(.progressCheckInStreak), value: model.checkInStreak.map { words($0) } ?? "")
                    .softValue()
                LabeledContent(words(.progressUnderLimitStreak), value: model.underLimitStreak.map { words($0) } ?? "")
                    .softValue()
                LabeledContent(words(.progressFreezes), value: NumberWords.format(progress.freezes, language: language))
                    .softValue()
                LabeledContent(words(.progressLevel), value: NumberWords.format(progress.level.number, language: language))
                    .softValue()
                LabeledContent(words(.progressXp), value: NumberWords.format(progress.xp, language: language))
                    .softValue()
                ProgressView(
                    value: Double(progress.level.xpIntoLevel),
                    total: Double(max(1, progress.level.xpForNextLevel))
                ) {
                    Text(words(.progressToNextLevel))
                }
                .accessibilityValue(words(Phrase(.progressToNextLevelValue, .number(progress.level.xpIntoLevel), .number(progress.level.xpForNextLevel))))
                if progress.provisional {
                    Text(words(.progressProvisional))
                        .font(.footnote)
                        .foregroundStyle(Colours.inkSoft)
                }
            }
        }
    }

    /// Shown while the question is asked. The setter does nothing: the alert closes through its buttons, each of which
    /// says what happens (the cancel button is "Stay logged in").
    private var questionShown: Binding<Bool> {
        Binding(get: { model.logoutQuestion != nil }, set: { _ in })
    }
}

/// The haptics of the dashboard (FR-GAME-06, NFR-09; BRAND.md). Which ones is the package's (`Haptic`); here each
/// becomes the system's generator. Several are played one after the other with a short pause, never overlapping
/// (a new call waits for the ones before it), and never blocking the main thread (the pause is a `Task.sleep`).
/// No sounds: BRAND.md describes them, but no sound file exists yet (OQ-1). UNVERIFIED: haptics cannot be felt on a
/// simulator; a device must show them.
@MainActor
enum Feedback {
    /// The pause between two haptics of one celebration.
    private static let pause: Duration = .milliseconds(150)
    /// The haptics asked for so far, played in order.
    private static var playing: Task<Void, Never>?

    /// The subtle "+1 saved" of a log (FR-LOG-01), once it is kept on the device (`DashboardModel.keptLogs`), not once
    /// it is sent. Nothing over the limit or otherwise negative (FR-LOG-06).
    static func logged() {
        play([Haptic.logged])
    }

    /// One haptic per event, in the order of the answer; one with Reduce Motion.
    static func celebrate(_ events: [DayEventType], reduceMotion: Bool) {
        play(Haptic.celebration(events, reduceMotion: reduceMotion))
    }

    private static func play(_ haptics: [Haptic]) {
        guard !haptics.isEmpty else {
            return
        }
        let before = playing
        playing = Task { @MainActor in
            await before?.value
            for (index, haptic) in haptics.enumerated() {
                if index > 0 {
                    try? await Task.sleep(for: pause)
                }
                fire(haptic)
            }
            // A short pause after the last, so that the next call does not start on top of it.
            try? await Task.sleep(for: pause)
        }
    }

    private static func fire(_ haptic: Haptic) {
        switch haptic {
        case .light:
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        case .medium:
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        case .success:
            UINotificationFeedbackGenerator().notificationOccurred(.success)
        }
    }
}
