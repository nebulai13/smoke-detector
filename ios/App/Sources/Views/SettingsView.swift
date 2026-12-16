// UNVERIFIED on a device: its accessibility code has never been run.
//
// The settings (`SettingsModel`, `Route.settings`, a page behind "More"): profile, plan, what friends see,
// notifications, notifications on this device, the data export, deleting the account. Each part saves by itself and
// shows what the server answered (its status as text, not only announced). Thin. The model is kept when the language
// changes (a choice not saved yet in one part stays): the view is not rebuilt with a new model then.
//
// The export goes to the share sheet from memory (`ShareLink` with a `Transferable` of the data and its name): the app
// writes no file. `ShareLink` says nothing when its sheet closes, so the document is dropped (`handedOver()`) when the
// settings page goes away. UNVERIFIED: whether the system's share sheet itself writes a temporary file for some targets.

import CoreTransferable
import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI
import UniformTypeIdentifiers

struct SettingsView: View {
    @State private var model: SettingsModel?

    init(app: AppModel) {
        _model = State(initialValue: SettingsModel(app: app))
    }

    var body: some View {
        if let model {
            SettingsContent(model: model)
        } else {
            LoadingView()
        }
    }
}

private struct SettingsContent: View {
    let model: SettingsModel
    @Environment(\.words) private var words
    @State private var opened = false
    /// The plan's number field; its "Done" sits in the keyboard's toolbar, which belongs on the `Form` (a toolbar on a
    /// `Section` is not shown).
    @FocusState private var targetFocused: Bool

    var body: some View {
        Form {
            ProfileSection(part: model.profile)
            PlanSection(part: model.plan, targetFocused: $targetFocused)
            PrivacySection(part: model.privacy)
            NotificationsSection(part: model.notifications)
            DeviceSection(part: model.device)
            DataSection(part: model.data)
            DeleteSection(part: model.deletion)
        }
        .navigationTitle(words(.settingsTitle))
        .toolbar {
            NumberPadDone { targetFocused = false }
        }
        .task {
            guard !opened else {
                return
            }
            opened = true
            await model.open()
        }
        .onDisappear {
            // Nothing of the export stays in memory once the page is gone.
            model.data.handedOver()
        }
    }
}

/// What a part says after its last action: shown as text (and announced).
private struct PartStatus: View {
    let status: Phrase?
    let message: [Phrase]
    @Environment(\.words) private var words

    var body: some View {
        if !message.isEmpty {
            Text(message.map { words($0) }.joined(separator: " "))
                .foregroundStyle(.red)
        }
        if let status {
            Text(words(status))
                .foregroundStyle(.secondary)
                .onAppear { announce(words(status)) }
        }
    }
}

private struct ProfileSection: View {
    @Bindable var part: ProfileSettingsModel
    @Environment(\.words) private var words

    var body: some View {
        Section(words(.settingsProfileTitle)) {
            TextField(words(.settingsProfileDisplayName), text: $part.displayName)
                .textContentType(.nickname)
            FieldProblem(part.displayNameProblem)
            Picker(words(.settingsProfileAvatar), selection: $part.avatar) {
                ForEach(Array(ProfileSettingsModel.avatars.enumerated()), id: \.element) { index, avatar in
                    Text(words(Phrase(.settingsProfileAvatarNumber, .number(index + 1)))).tag(avatar)
                }
            }
            Picker(words(.settingsProfileLanguage), selection: $part.language) {
                Text(words(.settingsLanguageEn)).tag(Language.en)
                Text(words(.settingsLanguageDe)).tag(Language.de)
            }
            Picker(words(.settingsProfileTimeZone), selection: $part.timeZone) {
                ForEach(part.zones, id: \.self) { zone in
                    Text(verbatim: zone).tag(zone)
                }
            }
            if let offer = part.deviceZoneOffer {
                Button(words(offer)) {
                    part.useDeviceZone()
                }
            }
            LabeledContent(words(.settingsProfileEmail), value: part.email)
            Text(words(.settingsProfileEmailHint))
                .font(.footnote)
                .foregroundStyle(.secondary)
            AsyncButton(words(.settingsProfileSave), busy: part.isBusy) {
                await part.save()
            }
            PartStatus(status: part.status, message: part.message.map { [$0] } ?? [])
        }
    }
}

private struct PlanSection: View {
    @Bindable var part: PlanSettingsModel
    /// Owned by `SettingsView`, whose `Form` carries the keyboard's "Done".
    var targetFocused: FocusState<Bool>.Binding
    @Environment(\.words) private var words

    var body: some View {
        Section(words(.settingsPlanTitle)) {
            if let baseline = part.baselineWords {
                Text(words(baseline))
            }
            if let limit = part.limitWords {
                Text(words(limit))
            }
            if let pending = part.pendingWords {
                Text(words(pending))
            }
            Picker(words(.onboardingGoal), selection: $part.goalMode) {
                Text(words(.onboardingReduce)).tag(GoalMode.reduce)
                Text(words(.onboardingQuit)).tag(GoalMode.quit)
            }
            if part.asksTarget {
                TextField(words(.onboardingTarget), text: $part.target)
                    .keyboardType(.numberPad)
                    .focused(targetFocused)
                FieldProblem(part.targetProblem)
            }
            Picker(words(.onboardingPace), selection: $part.taperSpeed) {
                Text(words(.onboardingGentle)).tag(TaperSpeed.gentle)
                Text(words(.onboardingNormal)).tag(TaperSpeed.normal)
                Text(words(.onboardingFast)).tag(TaperSpeed.fast)
            }
            Picker(words(.onboardingProduct), selection: $part.product) {
                ForEach(ProductType.allCases, id: \.self) { product in
                    Text(words(product.nameKey)).tag(product)
                }
            }
            AsyncButton(words(.settingsPlanSave), busy: part.isBusy) {
                targetFocused.wrappedValue = false
                await part.save()
            }
            PartStatus(status: part.status, message: part.message.map { [$0] } ?? [])
        }
    }
}

private struct PrivacySection: View {
    let part: PrivacySettingsModel
    @Environment(\.words) private var words

    var body: some View {
        Section(words(.settingsPrivacyTitle)) {
            if !part.loadProblem.isEmpty {
                // No form over settings never loaded: it would save defaults over the user's.
                Text(part.loadProblem.map { words($0) }.joined(separator: " "))
                AsyncButton(words(.commonTryAgain), busy: part.isBusy) {
                    await part.tryAgain()
                }
            } else if part.isLoaded {
                Text(words(.settingsPrivacyMilestones))
                if let unknown = part.unknownNote {
                    Text(words(unknown))
                        .font(.footnote)
                }
                ForEach(MilestoneSharing.allCases, id: \.self) { sharing in
                    Button {
                        part.choose(sharing)
                    } label: {
                        VStack(alignment: .leading) {
                            Text(words(sharing.labelKey))
                            Text(words(sharing.hintKey))
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .accessibilityAddTraits(part.sharing == sharing ? .isSelected : [])
                }
                FieldProblem(part.choiceProblem)
                Toggle(words(.settingsPrivacyFeed), isOn: Binding(get: { part.showInFriendsFeed }, set: { part.setShowInFriendsFeed($0) }))
                    .accessibilityHint(words(.settingsPrivacyFeedHint))
                Text(words(.settingsPrivacyFeedHint))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                AsyncButton(words(.settingsSave), busy: part.isBusy) {
                    await part.save()
                }
                .accessibilityIdentifier("settings.save.sharing")
                PartStatus(status: part.status, message: part.message)
            }
        }
    }
}

private struct NotificationsSection: View {
    let part: NotificationSettingsModel
    @Environment(\.words) private var words

    var body: some View {
        Section(words(.settingsNotificationsTitle)) {
            if !part.loadProblem.isEmpty {
                Text(part.loadProblem.map { words($0) }.joined(separator: " "))
                AsyncButton(words(.commonTryAgain), busy: part.isBusy) {
                    await part.tryAgain()
                }
            } else if let settings = part.settings {
                ForEach(NotificationKind.allCases, id: \.self) { kind in
                    Toggle(words(kind.labelKey), isOn: Binding(get: { part.isOn(kind) }, set: { part.set(kind, $0) }))
                }
                timePicker(.reminderTime, .settingsNotificationsReminderTime, settings.reminderTime)
                Text(words(.settingsNotificationsQuietHours))
                timePicker(.quietFrom, .settingsNotificationsQuietFrom, settings.quietHours.from)
                timePicker(.quietUntil, .settingsNotificationsQuietUntil, settings.quietHours.until)
                if let quiet = part.quietNote {
                    Text(words(quiet))
                        .font(.footnote)
                }
                Text(words(.settingsNotificationsQuietNote))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                AsyncButton(words(.settingsSave), busy: part.isBusy) {
                    await part.save()
                }
                .accessibilityIdentifier("settings.save.notifications")
                PartStatus(status: part.status, message: part.message)
            }
        }
    }

    private func timePicker(_ field: NotificationTimeField, _ label: TextKey, _ value: String) -> some View {
        Picker(words(label), selection: Binding(get: { value }, set: { part.setTime(field, $0) })) {
            ForEach(part.times, id: \.self) { time in
                Text(verbatim: time).tag(time)
            }
        }
        .foregroundStyle(part.fieldProblems.contains(field) ? .red : .primary)
    }
}

private struct DeviceSection: View {
    let part: DeviceNotificationsModel
    @Environment(\.words) private var words

    var body: some View {
        if part.state != .unavailable {
            Section(words(.settingsDeviceTitle)) {
                Text(words(.settingsPushAbout))
                    .font(.footnote)
                if let status = part.statusWords {
                    Text(words(status))
                }
                if let notice = part.notice {
                    Text(words(notice))
                        .font(.footnote)
                }
                if part.canTurnOn {
                    // The system's question comes here, and only here.
                    AsyncButton(words(.settingsDeviceTurnOn), busy: part.isBusy) {
                        await part.turnOn()
                    }
                }
                if part.canTurnOff {
                    AsyncButton(words(.settingsDeviceTurnOff), busy: part.isBusy) {
                        await part.turnOff()
                    }
                }
                PartStatus(status: nil, message: part.message)
            }
        }
    }
}

/// The export as the share sheet takes it: the data from memory and the name of the file.
private struct ExportItem: Transferable {
    let data: Data
    let fileName: String

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .json) { item in item.data }
            .suggestedFileName { $0.fileName }
    }
}

private struct DataSection: View {
    let part: DataExportModel
    @Environment(\.words) private var words

    var body: some View {
        Section(words(.settingsDataTitle)) {
            Text(words(.settingsDataAbout))
                .font(.footnote)
            AsyncButton(words(.settingsDataDownload), busy: part.isBusy) {
                await part.download()
            }
            if let export = part.export {
                ShareLink(
                    item: ExportItem(data: export.data, fileName: export.fileName),
                    preview: SharePreview(export.fileName)
                ) {
                    Label(export.fileName, systemImage: "square.and.arrow.up")
                }
            }
            PartStatus(status: part.status, message: part.message.map { [$0] } ?? [])
        }
    }
}

private struct DeleteSection: View {
    @Bindable var part: DeleteAccountModel
    @Environment(\.words) private var words

    var body: some View {
        Section(words(.settingsDeleteTitle)) {
            Text(words(.settingsDeleteAbout))
                .font(.footnote)
            // A plain secure field, no content type: it confirms the password, it does not set one, so the system
            // must not offer to save it (`.password` beside the account's e-mail can make iOS offer that after the
            // deletion). `.oneTimeCode` would be wrong too. Device check: no "Save password?" after a deletion.
            SecureField(words(.settingsDeletePassword), text: $part.password)
            Text(words(.settingsDeletePasswordHint))
                .font(.footnote)
                .foregroundStyle(.secondary)
            FieldProblem(part.passwordProblem)
            Toggle(words(.settingsDeleteConfirm), isOn: $part.confirmed)
            FieldProblem(part.confirmProblem)
            AsyncButton(words(.settingsDeleteSubmit), busy: part.isBusy, role: .destructive) {
                await part.delete()
            }
            PartStatus(status: nil, message: part.message.map { [$0] } ?? [])
        }
    }
}
