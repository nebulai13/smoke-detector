package org.smokedetector.screens

// Slice 4: the page "More" (HLD §6.2 "The main menu"; the web's `screens/MoreScreen.tsx`).

/** A link of "More": the screen it opens, its name ([title]) and the line on what is there ([line]). */
public data class MoreLink(val route: Route, val title: StringKey, val line: StringKey)

/**
 * "More" ([Route.More], [StringKey.MoreTitle]): links to the feed ([StringKey.NavFeed], [StringKey.MoreFeed]), the
 * progress ([StringKey.NavProgress], [StringKey.MoreProgress]) and the settings ([StringKey.NavSettings],
 * [StringKey.MoreSettings]), in this order. Made by [AppModel.more] for the account loaded.
 *
 * [open] shows the screen of a link right above "More": the stack is `[Home, More, that screen]`, so the back button
 * leads to "More", then to "Today", then out of the app; [AppModel.mainTab] is [MainTab.More] on all three.
 */
public class MoreModel internal constructor(private val navigator: Navigator) {
    public val links: List<MoreLink> = listOf(
        MoreLink(Route.Feed, StringKey.NavFeed, StringKey.MoreFeed),
        MoreLink(Route.Progress, StringKey.NavProgress, StringKey.MoreProgress),
        MoreLink(Route.Settings, StringKey.NavSettings, StringKey.MoreSettings),
    )

    /** Opens [route] with the rules of [Navigator.open]: the three screens of [links] stand right above "More". */
    public fun open(route: Route): Unit = navigator.open(route)
}
