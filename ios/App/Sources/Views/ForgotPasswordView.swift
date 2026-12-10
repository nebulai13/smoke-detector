// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// Asking for a password reset (`ForgotPasswordModel`). The link of the mail opens the web page.

import SmokeDetectorScreens
import SwiftUI

struct ForgotPasswordView: View {
    @State private var model: ForgotPasswordModel
    @Environment(\.words) private var words

    init(app: AppModel) {
        _model = State(initialValue: ForgotPasswordModel(app: app))
    }

    var body: some View {
        Form {
            if model.sent {
                Section {
                    if let notice = model.notice {
                        Text(words(notice))
                    }
                    Text(words(.forgotLinkOpensWeb))
                }
                Section {
                    Button(words(.mailNothingArrived)) {
                        model.toggleNothingArrived()
                    }
                    if model.nothingArrivedOpen {
                        Text(words(.mailSpam))
                        Text(words(.mailNewLinkCost))
                        Text(words(.forgotNotConfirmed))
                        AsyncButton(words(.loginResend), busy: model.resending) {
                            await model.resendConfirmation()
                        }
                        Button(words(.forgotAskAgain)) {
                            model.askAgain()
                        }
                    }
                }
            } else {
                Section {
                    Text(words(.forgotIntro))
                    TextField(words(.commonEmail), text: $model.email)
                        .textContentType(.emailAddress)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    FieldProblem(model.fieldErrors[.email])
                    AsyncButton(words(.forgotSubmit), busy: model.busy) {
                        await model.send()
                    }
                }
            }
            if let message = model.message {
                Section {
                    Text(words(message))
                }
            }
            Section {
                Button(words(.forgotBackToLogin)) {
                    model.app.show(.login)
                }
            }
        }
        .navigationTitle(words(.forgotTitle))
    }
}
