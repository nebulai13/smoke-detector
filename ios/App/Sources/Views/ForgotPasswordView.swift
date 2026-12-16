// The simulator's accessibility audit and the UI tests ran it; nobody has heard it with VoiceOver on a device yet
// (README "What only a device can show").
//
// Asking for a password reset (`ForgotPasswordModel`). The link of the mail opens the web page. NFR-09: after "Send
// the link" VoiceOver goes to the notice that heads the screen now; after "Ask again" the focus is on the address.

import SmokeDetectorScreens
import SwiftUI

struct ForgotPasswordView: View {
    @State private var model: ForgotPasswordModel
    @Environment(\.words) private var words
    @FocusState private var addressFocused: Bool
    @AccessibilityFocusState private var voiceOver: Target?

    private enum Target: Hashable {
        case heading, address, message
    }

    init(app: AppModel) {
        _model = State(initialValue: ForgotPasswordModel(app: app))
    }

    var body: some View {
        Form {
            if model.sent {
                Section {
                    if let notice = model.notice {
                        Text(words(notice))
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityFocused($voiceOver, equals: .heading)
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
                            addressFocused = true
                            voiceOver = .address
                        }
                    }
                }
            } else {
                Section {
                    Text(words(.forgotIntro))
                    LabelledField(words(.commonEmail)) {
                        TextField(text: $model.email) { EmptyView() }
                            .textContentType(.emailAddress)
                            .keyboardType(.emailAddress)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .focused($addressFocused)
                            .accessibilityFocused($voiceOver, equals: .address)
                    }
                    FieldProblem(model.fieldErrors[.email])
                    AsyncButton(words(.forgotSubmit), busy: model.busy) {
                        await model.send()
                        if model.sent {
                            voiceOver = .heading
                        } else if model.fieldErrors[.email] != nil {
                            addressFocused = true
                            voiceOver = .address
                        } else if model.message != nil {
                            voiceOver = .message
                        }
                    }
                }
            }
            if let message = model.message {
                Section {
                    Text(words(message))
                        .accessibilityFocused($voiceOver, equals: .message)
                }
            }
            Section {
                Button(words(.forgotBackToLogin)) {
                    model.app.show(.login)
                }
            }
        }
        .navigationTitle(words(.forgotTitle))
        .onChange(of: model.notice) { _, notice in
            // `forgot.sent` gets the focus itself; `login.resent` (asked from "Nothing arrived?") is announced.
            if let notice, notice != Phrase(.forgotSent) {
                announce(words(notice))
            }
        }
    }
}
