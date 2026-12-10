// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// The root of the app: shows the screen of `AppModel.route` (HLD §6.2 "Routes and guards", in the app's terms) in the
// language of `AppModel.language`. Each screen view makes its own screen model when it appears, so a new visit of a
// screen starts fresh (the offline start must not remember a product chosen before).

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct RootView: View {
    let app: AppModel

    var body: some View {
        NavigationStack {
            screen
        }
        .environment(\.words, Words(language: app.language))
        .environment(\.locale, Locale(identifier: app.language.rawValue))
        .task {
            await app.start()
        }
    }

    @ViewBuilder
    private var screen: some View {
        switch app.route {
        case .loading:
            LoadingView()
        case .startFailed:
            StartFailedView(app: app)
        case let .offlineStart(accountId):
            OfflineStartView(app: app, accountId: accountId)
                .id(accountId)
        case .login:
            LoginView(app: app)
        case .register:
            RegisterView(app: app)
        case .forgotPassword:
            ForgotPasswordView(app: app)
        case .onboarding:
            OnboardingView(app: app)
        case .home:
            HomeView(app: app)
        }
    }
}

struct LoadingView: View {
    @Environment(\.words) private var words

    var body: some View {
        VStack(spacing: 12) {
            ProgressView()
            Text(words(.commonLoading))
        }
    }
}

/// "Smoke Detector cannot start", why, and "Try again".
struct StartFailedView: View {
    let app: AppModel
    @Environment(\.words) private var words

    var body: some View {
        VStack(spacing: 16) {
            Text(words(.startFailedTitle))
                .font(.title2)
                .accessibilityAddTraits(.isHeader)
            if let problem = app.problem {
                Text(words(problem))
            }
            AsyncButton(words(.commonTryAgain)) {
                await app.tryAgain()
            }
            .buttonStyle(.borderedProminent)
        }
        .padding()
    }
}

/// The dashboard comes in a later slice: until then the home screen offers "Log out" and nothing else.
struct HomeView: View {
    let app: AppModel
    @Environment(\.words) private var words
    @State private var loggingOut = false

    var body: some View {
        VStack(spacing: 16) {
            Text(verbatim: "Smoke Detector")
                .font(.largeTitle)
                .accessibilityAddTraits(.isHeader)
            AsyncButton(words(.accountLogOut), busy: loggingOut) {
                loggingOut = true
                await app.logOut()
                loggingOut = false
            }
        }
        .padding()
    }
}
