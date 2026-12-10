package org.smokedetector.screens

import kotlinx.coroutines.Job

/**
 * Which screen the app shows: navigation as a value (the web's addresses). The UI shows the screen of [AppModel.route]
 * and nothing else; it keeps no back stack of its own (the system back button calls [Navigator.back]).
 *
 * No route carries anything of an account: the offline start does not even name whose it is.
 */
public sealed interface Route {
    /** "Loading…": the session is being restored, or the account is being loaded. */
    public data object Loading : Route

    /**
     * "Smoke Detector cannot start" ([StringKey.StartFailedTitle]) with [message] and "Try again" ([AppModel.tryAgain]):
     * the session or the account could not be loaded, and there is no offline start.
     */
    public data class CannotStart(val message: Text) : Route

    /**
     * Starting without a connection (HLD §6.2): the screen of [AppModel.offlineStart]. [retrying]: "Try again" is on its
     * way (its button busy). [stillOffline]: the last try failed for lack of a connection too ("Still no connection.").
     */
    public data class OfflineStart(val retrying: Boolean = false, val stillOffline: Boolean = false) : Route

    public data object Login : Route

    public data object Register : Route

    /** Asking for a password reset link. */
    public data object ForgotPassword : Route

    /** The plan, for a signed-in account without one. */
    public data object Onboarding : Route

    /** The start of the signed-in app (the dashboard, built in a later slice). */
    public data object Home : Route

    // slice 3: the screens of the main menu besides "Today" ([Home]); see [MainTab] and [AppModel.openMain]. Like
    // every screen of the signed-in area they are for an account with a plan only (the guards of [Navigator]).

    /** Friends ([FriendsModel], made by [AppModel.friends]). An invite link that was opened leads here. */
    public data object Friends : Route

    /** Duels ([DuelsModel], made by [AppModel.duels]). */
    public data object Duels : Route

    /** Leagues ([LeaguesModel], made by [AppModel.leagues]). */
    public data object Leagues : Route

    /**
     * "More": links to the feed, the progress and the settings, each with a line on what is there ([StringKey.MoreTitle],
     * [StringKey.NavFeed] with [StringKey.MoreFeed], …). Those three screens are not in this slice: the page shows its
     * links and they open nothing yet.
     */
    public data object More : Route

    // slice 4: the three screens behind "More" (MoreModel). Each stands right above "More" (the stack is
    // `[Home, More, that screen]`, also when a tapped notification opens it), and the main menu marks "More" on them.

    /** The feed ([FeedModel], made by [AppModel.feed]). */
    public data object Feed : Route

    /** The progress: badges and health milestones ([ProgressModel], made by [AppModel.progress]). */
    public data object Progress : Route

    /** The settings ([SettingsModel], made by [AppModel.settings]). */
    public data object Settings : Route
}

/**
 * Moving between screens. The guards of the web's routes hold for every move: signed out only [Route.Login],
 * [Route.Register] and [Route.ForgotPassword] can be opened (anything else leads to the login); signed in without a
 * plan only [Route.Onboarding]; signed in with a plan anything but the onboarding and the screens for guests (those
 * lead to [Route.Home]).
 */
public interface Navigator {
    /** Opens [route] on top of the screen shown (or what the guards make of it). */
    public fun open(route: Route)

    /**
     * The system back button: back to the screen before, `true`; `false` when there is none (the UI then leaves the app,
     * as Android does).
     */
    public fun back(): Boolean
}

/** What a screen of a signed-in account can ask of the app. */
public interface SignedInArea {
    /**
     * The plan was saved, and [me] is the account as the server answered it: it replaces the loaded one, and the app
     * goes to [Route.Home].
     */
    public fun planSaved(me: Me)

    /**
     * Logs out on this device (the web's `logOutHere`): empties the account's logbook, forgets what the device keeps
     * for it ([AccountDeviceData]) and the remembered account, then `Session.logOut`. A logbook that cannot be emptied
     * does not stop the logout. The route becomes [Route.Login]. The job ends when all of it is done.
     *
     * Not yet: removing the device's push registration first (FCM comes with a later part of step 10).
     */
    public fun logOut(): Job
}

// slice 2: [Route.Home] is the dashboard. The UI shows the [DashboardModel] that [AppModel.dashboard] makes for the
// account loaded; its logout is [SignedInArea.logOut], and a `plan_required` of the server leads to [Route.Onboarding]
// through [AppModel.accountHasNoPlan]. The logs the offline start left in the account's logbook are sent when the
// dashboard opens (its first sync), not by the start of the app.

// slice 3: the main menu (HLD §6.2 "The main menu"). The UI shows the menu on [Route.Home], [Route.Friends],
// [Route.Duels], [Route.Leagues] and [Route.More] and calls [AppModel.openMain] for an entry, which puts that screen
// right above "Today" (the system back button leads from any entry to "Today", and from "Today" out of the app, as
// Android's bottom navigation does); [AppModel.mainTab] is the entry of the screen shown, for the current entry's mark.
// [Navigator.open] keeps its rules for the other screens. An invite link the app was opened with goes to
// [AppModel.inviteLinkOpened] (the app module receives the link; see android/README.md, slice 3).

// slice 4: "More" leads to [Route.Feed], [Route.Progress] and [Route.Settings] ([MoreModel.open]); [Navigator.open] of
// any of the three puts it right above "More" (`[Home, More, it]`), and [AppModel.mainTab] is [MainTab.More] there.
// [Route.More]'s note above ("they open nothing yet") is out of date from this slice on. A tapped notification goes to
// [AppModel.openFromPush] with its type alone ([routeOfPush]). [SignedInArea.logOut] removes this device's push
// registration first when this account turned notifications on ([PushDevice]).
