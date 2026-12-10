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
