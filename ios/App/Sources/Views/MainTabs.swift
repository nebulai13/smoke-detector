// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built. The
// first build on a Mac is its first check.
//
// The main menu of the signed-in app (`Route.mainMenu`): a tab bar of Today, Friends, Duels, Leagues and More. The
// selected tab is `AppModel.route.menuEntry` (the pages behind "More" mark "More"); choosing a tab is
// `AppModel.show(_:)` (with its guards). Only the selected tab's screen is built, so every visit of a tab makes a new
// screen model, as on the web. The "More" tab shows the page of `Route.more`, or the page behind it that is open (the
// feed, the progress, the settings) with a back button to "More" (`Route.parent`).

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
            morePage
        }
    }

    /// "More", or the page behind it that is open, with its back button.
    @ViewBuilder
    private var morePage: some View {
        switch app.route {
        case .feed:
            FeedView(app: app)
                .id(app.account?.id)
                .toolbar { backToMore }
        case .progress:
            ProgressScreenView(app: app)
                .id(app.account?.id)
                .toolbar { backToMore }
        case .settings:
            // Keyed by the account only: a change of the language keeps the model (a choice not saved yet stays).
            SettingsView(app: app)
                .id(app.account?.id)
                .toolbar { backToMore }
        default:
            MoreView(app: app)
        }
    }

    private var backToMore: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Button {
                app.show(app.route.parent ?? .more)
            } label: {
                Label(words(.navMore), systemImage: "chevron.backward")
            }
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

/// "More" (`MoreModel.entries`): the feed, the progress and the settings, each with a line on what is there; and "Log
/// out", which asks the same question as the dashboard's when logs still wait to be sent (it makes a `DashboardModel`
/// for that one purpose and uses its `logOut()` / `logOutAnyway()`, so the rule stays in one place).
struct MoreView: View {
    let app: AppModel
    @Environment(\.words) private var words
    @State private var leaving: DashboardModel?

    var body: some View {
        List {
            Section {
                ForEach(MoreModel.entries, id: \.route) { entry in
                    Button {
                        app.show(entry.route)
                    } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(words(entry.title))
                                .font(.headline)
                            Text(words(entry.line))
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
            Section {
                AsyncButton(words(.accountLogOut), busy: leaving?.loggingOut == true) {
                    let model = leaving ?? DashboardModel(app: app, products: DefaultsLastProducts())
                    leaving = model
                    await model?.logOut()
                }
            }
        }
        .navigationTitle(words(.moreTitle))
        .alert(words(.logoutQuestion), isPresented: Binding(get: { leaving?.logoutQuestion != nil }, set: { _ in })) {
            // Each button says what happens; the binding's setter does nothing (see `FriendsView`).
            Button(words(.logoutStay), role: .cancel) {
                leaving?.stayLoggedIn()
            }
            Button(words(.logoutAnyway), role: .destructive) {
                // The question is taken here, synchronously (as `FriendsView` does): a second tap, or the alert shown
                // again before the task runs, finds no question and does nothing. `stayLoggedIn()` only closes it.
                guard let model = leaving, model.logoutQuestion != nil else {
                    return
                }
                model.stayLoggedIn()
                Task { await model.logOutAnyway() }
            }
        } message: {
            if let question = leaving?.logoutQuestion {
                Text(words(question))
            }
        }
    }
}
