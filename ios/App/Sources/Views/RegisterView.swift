// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// The registration (`RegisterModel`): the consent versions are asked for when it appears; the form, the three
// consents (none on at first), and "Look into your inbox" afterwards.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct RegisterView: View {
    @State private var model: RegisterModel
    @Environment(\.words) private var words

    init(app: AppModel) {
        _model = State(initialValue: RegisterModel(app: app))
    }

    var body: some View {
        content
            .navigationTitle(words(.registerTitle))
            .task {
                await model.load()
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
                Text(words(.registerDisplayNameHint))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                FieldProblem(model.fieldErrors[.displayName])
                TextField(words(.commonEmail), text: $model.email)
                    .textContentType(.emailAddress)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                FieldProblem(model.fieldErrors[.email])
                SecureField(words(.commonPassword), text: $model.password)
                    .textContentType(.newPassword)
                Text(words(.commonPasswordHint))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                FieldProblem(model.fieldErrors[.password])
            }
            Section(words(.registerConsentsTitle)) {
                ForEach(ConsentKey.allCases, id: \.self) { key in
                    Toggle(isOn: consentBinding(key)) {
                        Text(words(key.text))
                    }
                    if model.missingConsents.contains(key) {
                        FieldProblem(Phrase(.registerConsentMissing))
                    }
                }
            }
            if let message = model.message {
                Section {
                    Text(words(message))
                }
            }
            Section {
                AsyncButton(words(.registerSubmit), busy: model.busy) {
                    await model.register()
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
