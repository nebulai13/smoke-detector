// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built. The
// first build on a Mac is its first check.
//
// The main menu of the signed-in app (`Route.mainMenu`): a tab bar of Today, Friends, Duels, Leagues and More. The
// selected tab is `AppModel.route.menuEntry`; choosing a tab is `AppModel.show(_:)` (with its guards). Only the selected
// tab's screen is built, so every visit of a tab makes a new screen model, as on the web.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct MainTabs: View {
    let app: AppModel
    @Environment(\.words) private var words

    var body: some View {
        TabView(selection: selection) {
            ForEach(Route.mainMenu, id: \.self) { entry in
                NavigationStack {
                    if app.route.menuEntry == entry {
                        screen(of: entry)
                    }
                }
                .tabItem {
                    Label(entry.menuLabel.map { words($0) } ?? "", systemImage: Self.symbol(of: entry))
                }
                .tag(entry)
            }
        }
    }

    @ViewBuilder
    private func screen(of entry: Route) -> some View {
        switch entry {
        case .home:
            // A new dashboard for every account.
            DashboardView(app: app)
                .id(app.account?.id)
        case .friends:
            FriendsView(app: app)
                .id(app.account?.id)
        case .duels:
            DuelsView(app: app)
                .id(app.account?.id)
        case .leagues:
            LeaguesView(app: app)
                .id(app.account?.id)
        default:
            MoreView(app: app)
        }
    }

    private var selection: Binding<Route> {
        Binding(
            get: { app.route.menuEntry ?? .home },
            set: { app.show($0) }
        )
    }

    private static func symbol(of entry: Route) -> String {
        switch entry {
        case .home: "sun.max"
        case .friends: "person.2"
        case .duels: "figure.fencing"
        case .leagues: "trophy"
        default: "ellipsis.circle"
        }
    }
}

/// "More": for now only "Log out". TODO (slice 4): the feed, the progress and the settings, with their words (no keys
/// for them in the catalog yet, so no placeholder rows are shown).
///
/// "Log out" here asks the same question as the dashboard's when logs still wait to be sent (they would be lost): it
/// makes a `DashboardModel` for that one purpose and uses its `logOut()` / `logOutAnyway()`, so the rule stays in one
/// place.
struct MoreView: View {
    let app: AppModel
    @Environment(\.words) private var words
    @State private var leaving: DashboardModel?

    var body: some View {
        List {
            Section {
                AsyncButton(words(.accountLogOut), busy: leaving?.loggingOut == true) {
                    let model = leaving ?? DashboardModel(app: app, products: DefaultsLastProducts())
                    leaving = model
                    await model?.logOut()
                }
            }
        }
        .navigationTitle(words(.navMore))
        .alert(words(.logoutQuestion), isPresented: questionShown) {
            Button(words(.logoutStay), role: .cancel) {
                leaving?.stayLoggedIn()
            }
            Button(words(.logoutAnyway), role: .destructive) {
                Task { await leaving?.logOutAnyway() }
            }
        } message: {
            if let question = leaving?.logoutQuestion {
                Text(words(question))
            }
        }
    }

    private var questionShown: Binding<Bool> {
        Binding(
            get: { leaving?.logoutQuestion != nil },
            set: { shown in
                if !shown {
                    leaving?.stayLoggedIn()
                }
            }
        )
    }
}
