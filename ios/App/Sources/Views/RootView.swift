// The root of the app: shows the screen of `AppModel.route` (HLD §6.2 "Routes and guards", in the app's terms) in the
// language of `AppModel.language`. Each screen view makes its own screen model when it appears, so a new visit of a
// screen starts fresh (the offline start must not remember a product chosen before). The screens of the main menu, `.home` among
// them, are in the tab bar of `MainTabs`.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct RootView: View {
    let app: AppModel

    var body: some View {
        Group {
            if app.route.menuEntry != nil {
                // Signed in with a plan: the tab bar of the main menu (each tab has its own navigation).
                MainTabs(app: app)
            } else {
                NavigationStack {
                    screen
                }
            }
        }
        .environment(\.words, Words(language: app.language))
        .environment(\.locale, Locale(identifier: app.language.rawValue))
        .task {
            // Before the start, the first thing that reads the Keychain. Not in `App.init()`: there the system still
            // says that the protected data is not available, and the marker would never do anything.
            InstallMarker.clearLeftoversOfAnEarlierInstall(tokens: KeychainTokenStore(), flags: DefaultsDeviceFlags())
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
        case .home, .friends, .duels, .leagues, .more, .feed, .progress, .settings:
            // Shown by `MainTabs`.
            EmptyView()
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
        .accessibilityElement(children: .combine)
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
