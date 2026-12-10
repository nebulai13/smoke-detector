// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built, and
// its accessibility code (focus, announcements) has never run. The first build on a Mac is its first check.
//
// The registration (`RegisterModel`): the consent versions are asked for when it appears; the form, the three
// consents (none on at first), and "Look into your inbox" afterwards.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct RegisterView: View {
    @State private var model: RegisterModel
    /// The versions were asked for once: a `.task` that SwiftUI runs again (the view re-appears) does not reset the
    /// form.
    @State private var loaded = false
    @Environment(\.words) private var words
    @FocusState private var field: Field?
    @AccessibilityFocusState private var voiceOver: Field?

    private enum Field: Hashable {
        case displayName, email, password, consents, message, heading
    }

    init(app: AppModel) {
        _model = State(initialValue: RegisterModel(app: app))
    }

    var body: some View {
        content
            .navigationTitle(words(.registerTitle))
            .task {
                guard !loaded else {
                    return
                }
                loaded = true
                await model.load()
            }
            .onChange(of: model.notice) { _, notice in
                if let notice {
                    announce(words(notice))
                }
            }
    }

    @ViewBuilder
    private var content: some View {
        switch model.stage {
        case .loading:
            LoadingView()
        case .failed:
            VStack(spacing: 16) {
                if let message = model.message {
                    Text(words(message))
                }
                AsyncButton(words(.commonTryAgain)) {
                    await model.load()
                }
            }
            .padding()
        case .outdated:
            VStack(spacing: 16) {
                if let message = model.message {
                    Text(words(message))
                }
                Button(words(.registerHaveAccount)) {
                    model.app.show(.login)
                }
            }
            .padding()
        case .form:
            form
        case .sent:
            inbox
        }
    }

    private var form: some View {
        Form {
            Section {
                Text(words(.registerIntro))
            }
            Section {
                TextField(words(.registerDisplayName), text: $model.displayName)
                    .textContentType(.nickname)
                    .focused($field, equals: .displayName)
                    .accessibilityFocused($voiceOver, equals: .displayName)
                Text(words(.registerDisplayNameHint))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                FieldProblem(model.fieldErrors[.displayName])
                TextField(words(.commonEmail), text: $model.email)
                    .textContentType(.emailAddress)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($field, equals: .email)
                    .accessibilityFocused($voiceOver, equals: .email)
                FieldProblem(model.fieldErrors[.email])
                SecureField(words(.commonPassword), text: $model.password)
                    .textContentType(.newPassword)
                    .focused($field, equals: .password)
                    .accessibilityFocused($voiceOver, equals: .password)
                Text(words(.commonPasswordHint))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                FieldProblem(model.fieldErrors[.password])
            }
            Section {
                ForEach(ConsentKey.allCases, id: \.self) { key in
                    Toggle(isOn: consentBinding(key)) {
                        Text(words(key.text))
                    }
                    if model.missingConsents.contains(key) {
                        FieldProblem(Phrase(.registerConsentMissing))
                    }
                }
            } header: {
                Text(words(.registerConsentsTitle))
                    .accessibilityFocused($voiceOver, equals: .consents)
            }
            if let message = model.message {
                Section {
                    Text(words(message))
                        .accessibilityFocused($voiceOver, equals: .message)
                }
            }
            Section {
                AsyncButton(words(.registerSubmit), busy: model.busy) {
                    await model.register()
                    moveFocus()
                }
                Button(words(.registerHaveAccount)) {
                    model.app.show(.login)
                }
            }
        }
    }

    private var inbox: some View {
        Form {
            Section {
                Text(words(.inboxTitle))
                    .font(.title2)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityFocused($voiceOver, equals: .heading)
                if let sentTo = model.sentTo {
                    Text(words(sentTo))
                }
                Text(words(.inboxValidity))
                Text(words(.inboxPassword))
                Text(words(.inboxThenLogIn))
            }
            Section {
                Button(words(.mailNothingArrived)) {
                    model.toggleNothingArrived()
                }
                if model.nothingArrivedOpen {
                    Text(words(.mailSpam))
                    Text(words(.mailNewLinkCost))
                    AsyncButton(words(.inboxResend), busy: model.resending) {
                        await model.resend()
                    }
                }
                if let notice = model.notice {
                    Text(words(notice))
                }
                if let message = model.message {
                    Text(words(message))
                }
            }
            Section {
                Button(words(.loginSubmit)) {
                    model.app.show(.login)
                }
            }
        }
    }

    /// After a try: the heading of the inbox screen when the mail is on its way; otherwise the first field with a
    /// problem, then the first consent missing, then the message.
    private func moveFocus() {
        if case .sent = model.stage {
            voiceOver = .heading
            return
        }
        for (name, focus) in [(FieldName.displayName, Field.displayName), (.email, .email), (.password, .password)] where model.fieldErrors[name] != nil {
            field = focus
            voiceOver = focus
            return
        }
        if !model.missingConsents.isEmpty {
            voiceOver = .consents
        } else if model.message != nil {
            voiceOver = .message
        }
    }

    private func consentBinding(_ key: ConsentKey) -> Binding<Bool> {
        Binding(
            get: { model.consents.contains(key) },
            set: { given in
                if given {
                    model.consents.insert(key)
                } else {
                    model.consents.remove(key)
                }
            }
        )
    }
}
