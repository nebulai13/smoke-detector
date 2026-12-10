// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// The login (`LoginModel`): binds the fields, calls the actions, shows the state. Nothing is decided here.

import SmokeDetectorScreens
import SwiftUI

struct LoginView: View {
    @State private var model: LoginModel
    @Environment(\.words) private var words

    init(app: AppModel) {
        _model = State(initialValue: LoginModel(app: app))
    }

    var body: some View {
        Form {
            Section {
                Text(words(.loginIntro))
            }
            Section {
                TextField(words(.commonEmail), text: $model.email)
                    .textContentType(.username)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                FieldProblem(model.fieldErrors[.email])
                SecureField(words(.commonPassword), text: $model.password)
                    .textContentType(.password)
                FieldProblem(model.fieldErrors[.password])
            }
            if let problem = model.problem {
                Section {
                    Text(words(problem.text))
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
                }
                Button(words(.loginForgot)) {
                    model.app.show(.forgotPassword)
                }
            }
            Section(words(.loginNewHere)) {
                Button(words(.loginRegister)) {
                    model.app.show(.register)
                }
            }
        }
        .navigationTitle(words(.loginTitle))
    }
}
