// The simulator's accessibility audit and the UI tests ran it; nobody has heard it with VoiceOver on a device yet
// (README "What only a device can show").
//
// The login (`LoginModel`): binds the fields, calls the actions, shows the state. Nothing is decided here. The view's
// part of NFR-09: after a check that failed the focus goes to the first field with a problem; after a refusal
// VoiceOver goes to the problem; a notice is announced.

import SmokeDetectorScreens
import SwiftUI

struct LoginView: View {
    @State private var model: LoginModel
    @Environment(\.words) private var words
    @FocusState private var field: Field?
    @AccessibilityFocusState private var voiceOver: Field?
    /// The word after an account deletion, taken once from the app, in the language it was said in.
    @State private var word: LoginWord?

    private enum Field: Hashable {
        case email, password, problem
    }

    init(app: AppModel) {
        _model = State(initialValue: LoginModel(app: app))
    }

    var body: some View {
        Form {
            if let word {
                Section {
                    Text(Words(language: word.language)(word.text))
                }
            }
            if let notice = model.app.loginNotice {
                // An invite link waits: log in to answer it.
                Section {
                    Text(words(notice))
                }
            }
            Section {
                Text(words(.loginIntro))
            }
            Section {
                LabelledField(words(.commonEmail)) {
                    TextField(text: $model.email) { EmptyView() }
                        .textContentType(.username)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .focused($field, equals: .email)
                        .accessibilityFocused($voiceOver, equals: .email)
                        .accessibilityHint(model.fieldErrors[.email].map { words($0) } ?? "")
                }
                FieldProblem(model.fieldErrors[.email])
                LabelledField(words(.commonPassword)) {
                    SecureField(text: $model.password) { EmptyView() }
                        .textContentType(.password)
                        .focused($field, equals: .password)
                        .accessibilityFocused($voiceOver, equals: .password)
                        .accessibilityHint(model.fieldErrors[.password].map { words($0) } ?? "")
                }
                FieldProblem(model.fieldErrors[.password])
            }
            if let problem = model.problem {
                Section {
                    Text(words(problem.text))
                        .accessibilityFocused($voiceOver, equals: .problem)
                    if problem.offersReset {
                        Button(words(.loginSetNewPassword)) {
                            model.app.show(.forgotPassword)
                        }
                    }
                    if model.offersResend {
                        AsyncButton(words(.loginResend), busy: model.resending) {
                            await model.resendConfirmation()
                        }
                    }
                }
            }
            if let notice = model.notice {
                Section {
                    Text(words(notice))
                }
            }
            Section {
                AsyncButton(words(.loginSubmit), busy: model.busy) {
                    await model.logIn()
                    moveFocus()
                }
                Button(words(.loginForgot)) {
                    model.app.show(.forgotPassword)
                }
            }
            Section(titled: words(.loginNewHere)) {
                Button(words(.loginRegister)) {
                    model.app.show(.register)
                }
            }
        }
        .navigationTitle(words(.loginTitle))
        .onAppear {
            if word == nil, let taken = model.app.takeLoginWord() {
                word = taken
                announce(Words(language: taken.language)(taken.text))
            }
        }
        .onChange(of: model.notice) { _, notice in
            if let notice {
                announce(words(notice))
            }
        }
    }

    /// After a try: the first field with a problem, else the problem that belongs to no field.
    private func moveFocus() {
        if model.fieldErrors[.email] != nil {
            field = .email
            voiceOver = .email
        } else if model.fieldErrors[.password] != nil {
            field = .password
            voiceOver = .password
        } else if model.problem != nil {
            voiceOver = .problem
        }
    }
}
