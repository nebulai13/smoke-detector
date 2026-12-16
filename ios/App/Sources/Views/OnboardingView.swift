// The simulator's accessibility audit and the UI tests ran it; nobody has heard it with VoiceOver on a device yet
// (README "What only a device can show").
//
// The onboarding (`OnboardingModel`): the plan, once, and the health disclaimer (LEG-04). The number pad has no
// return key: "Done" above it ends the editing. "Log out" is disabled while the plan is being saved. After a check
// that failed the focus goes to the first field with a problem, or VoiceOver to the message.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct OnboardingView: View {
    @State private var model: OnboardingModel
    @Environment(\.words) private var words
    @FocusState private var field: Field?
    @AccessibilityFocusState private var voiceOver: Field?
    @State private var loggingOut = false

    private enum Field: Hashable {
        case baseline, target, message
    }

    init(app: AppModel) {
        _model = State(initialValue: OnboardingModel(app: app))
    }

    var body: some View {
        Form {
            Section {
                Text(words(.onboardingIntro))
            }
            Section {
                LabelledField(words(.onboardingBaseline)) {
                    TextField(text: $model.baseline) { EmptyView() }
                        .keyboardType(.numberPad)
                        .focused($field, equals: .baseline)
                        .accessibilityFocused($voiceOver, equals: .baseline)
                }
                Text(words(.onboardingBaselineHint))
                    .font(.footnote)
                    .foregroundStyle(Colours.inkSoft)
                FieldProblem(model.fieldErrors[.startingBaseline])
            }
            Section {
                Picker(words(.onboardingGoal), selection: $model.goalMode) {
                    Text(words(.onboardingReduce)).tag(GoalMode.reduce)
                    Text(words(.onboardingQuit)).tag(GoalMode.quit)
                }
                .softValue()
                if model.showsTarget {
                    LabelledField(words(.onboardingTarget)) {
                        TextField(text: $model.target) { EmptyView() }
                            .keyboardType(.numberPad)
                            .focused($field, equals: .target)
                            .accessibilityFocused($voiceOver, equals: .target)
                    }
                    Text(words(.onboardingTargetHint))
                        .font(.footnote)
                        .foregroundStyle(Colours.inkSoft)
                }
                FieldProblem(model.fieldErrors[.target])
            }
            Section {
                Picker(words(.onboardingPace), selection: $model.taperSpeed) {
                    Text(words(.onboardingGentle)).tag(TaperSpeed.gentle)
                    Text(words(.onboardingNormal)).tag(TaperSpeed.normal)
                    Text(words(.onboardingFast)).tag(TaperSpeed.fast)
                }
                .softValue()
                Picker(words(.onboardingProduct), selection: $model.product) {
                    ForEach(model.products, id: \.self) { product in
                        Text(words(product.nameKey)).tag(product)
                    }
                }
                .softValue()
            }
            if let disclaimer = model.disclaimer {
                Section {
                    Text(words(disclaimer))
                        .font(.footnote)
                }
            }
            if let message = model.message {
                Section {
                    Text(words(message))
                        .accessibilityFocused($voiceOver, equals: .message)
                }
            }
            Section {
                AsyncButton(words(.onboardingSubmit), busy: model.busy) {
                    field = nil
                    await model.save()
                    moveFocus()
                }
                AsyncButton(words(.accountLogOut), busy: loggingOut) {
                    loggingOut = true
                    await model.logOut()
                    loggingOut = false
                }
                // Not while the plan is on its way: its answer would arrive for an account that logged out.
                .disabled(model.busy)
            }
        }
        .navigationTitle(words(.onboardingTitle))
        .toolbar {
            NumberPadDone { field = nil }
        }
    }

    private func moveFocus() {
        if model.fieldErrors[.startingBaseline] != nil {
            field = .baseline
            voiceOver = .baseline
        } else if model.fieldErrors[.target] != nil {
            field = .target
            voiceOver = .target
        } else if model.message != nil {
            voiceOver = .message
        }
    }
}
