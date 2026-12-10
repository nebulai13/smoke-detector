// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// The onboarding (`OnboardingModel`): the plan, once, and the health disclaimer (LEG-04).

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct OnboardingView: View {
    @State private var model: OnboardingModel
    @Environment(\.words) private var words

    init(app: AppModel) {
        _model = State(initialValue: OnboardingModel(app: app))
    }

    var body: some View {
        Form {
            Section {
                Text(words(.onboardingIntro))
            }
            Section {
                TextField(words(.onboardingBaseline), text: $model.baseline)
                    .keyboardType(.numberPad)
                Text(words(.onboardingBaselineHint))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                FieldProblem(model.fieldErrors[.startingBaseline])
            }
            Section {
                Picker(words(.onboardingGoal), selection: $model.goalMode) {
                    Text(words(.onboardingReduce)).tag(GoalMode.reduce)
                    Text(words(.onboardingQuit)).tag(GoalMode.quit)
                }
                if model.showsTarget {
                    TextField(words(.onboardingTarget), text: $model.target)
                        .keyboardType(.numberPad)
                    Text(words(.onboardingTargetHint))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                FieldProblem(model.fieldErrors[.target])
            }
            Section {
                Picker(words(.onboardingPace), selection: $model.taperSpeed) {
                    Text(words(.onboardingGentle)).tag(TaperSpeed.gentle)
                    Text(words(.onboardingNormal)).tag(TaperSpeed.normal)
                    Text(words(.onboardingFast)).tag(TaperSpeed.fast)
                }
                Picker(words(.onboardingProduct), selection: $model.product) {
                    ForEach(model.products, id: \.self) { product in
                        Text(words(product.nameKey)).tag(product)
                    }
                }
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
                }
            }
            Section {
                AsyncButton(words(.onboardingSubmit), busy: model.busy) {
                    await model.save()
                }
                AsyncButton(words(.accountLogOut)) {
                    await model.logOut()
                }
            }
        }
        .navigationTitle(words(.onboardingTitle))
    }
}
