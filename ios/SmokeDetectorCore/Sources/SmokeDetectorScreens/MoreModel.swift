// "More" (slice 4; HLD §6.2 "The main menu"; web: `web/src/screens/MoreScreen.tsx`, `app/more.test.tsx`): the fifth
// entry of the main menu, a page that leads to the feed, the progress and the settings, each with a line on what is
// there. The page of `Route.more`; a button of it is `AppModel.show(entry.route)`. The tests in `MoreTests` say exactly
// what it must hold.

/// One entry of "More".
public struct MoreEntry: Equatable, Sendable {
    public var route: Route
    /// `nav.feed`, `nav.progress`, `nav.settings`.
    public var title: TextKey
    /// `more.feed`, `more.progress`, `more.settings`.
    public var line: TextKey

    public init(route: Route, title: TextKey, line: TextKey) {
        self.route = route
        self.title = title
        self.line = line
    }
}

public enum MoreModel {
    /// The entries, in order: the feed, the progress, the settings. The heading is `more.title`.
    public static var entries: [MoreEntry] {
        [
            MoreEntry(route: .feed, title: .navFeed, line: .moreFeed),
            MoreEntry(route: .progress, title: .navProgress, line: .moreProgress),
            MoreEntry(route: .settings, title: .navSettings, line: .moreSettings),
        ]
    }
}
