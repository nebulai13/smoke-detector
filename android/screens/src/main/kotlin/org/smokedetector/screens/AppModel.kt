package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.smokedetector.core.Services

/**
 * The shell and the account gate of the app (HLD §6.2 "The shell", "The account gate", "Starting without a
 * connection"; the web's `AppShell.tsx` and `AccountGate.tsx`), one per process.
 *
 * - **The start** ([start]): [Route.Loading] until `Session.restore` has answered. Signed out: [Route.Login].
 *   Signed in: still [Route.Loading] while `GET /me` loads the account (through `services.api`), then [Route.Onboarding]
 *   without a plan (`onboardingComplete` false) or [Route.Home] with one; the account is remembered on the device
 *   ([LastAccountStore.write]) and [account] and [language] are set.
 * - **Without a connection** (`NetworkError` of the restore) and with a remembered account: [Route.OfflineStart] and
 *   [offlineStart] (a model for that account, the same one across retries of this visit). Without a remembered account,
 *   or for any other failure of the restore or of `GET /me`: [Route.CannotStart] with the words of the problem
 *   ([StringKey.ProblemNoConnection], [StringKey.ProblemServer], [StringKey.ProblemUnexpected], …).
 * - **Trying again** ([tryAgain], and each emission of `connectionBack` while the offline start is shown): asks again.
 *   From the offline start the route keeps [Route.OfflineStart] with `retrying` meanwhile; still no connection: the
 *   same, with `stillOffline`. Signed in afterwards: the app opens at [Route.Home] (or the onboarding) for whichever
 *   account the session is; another account than the remembered one replaces it, and the offline logs stay in the first
 *   account's logbook (its API refuses another user's token). Signed out: [Route.Login], the remembered account removed.
 * - **Following the session** (`Session.onChange`): a session that ends while the app is open (a refused renewal, a
 *   logout) leads to [Route.Login] and removes the remembered account; a login loads the account as at the start. A
 *   logout still owed at the start never reaches the offline start: `restore` answers signed out then.
 *
 * Language: [language] is the account's `locale` while an account is loaded, `null` otherwise (signed out, and the
 * offline start, where the account's language is not known): then the UI speaks the device's language. Applying it
 * (per-app locale) is the UI's job.
 *
 * Every action returns the job that does it; the UI may ignore it. [start] and [tryAgain] end when the route is settled
 * (no longer [Route.Loading] and not retrying).
 *
 * @param connectionBack emits when the connection comes back (from Android's `ConnectivityManager`, in :app).
 */
public class AppModel(
    private val services: Services,
    private val device: DeviceMemory,
    private val scope: CoroutineScope,
    private val connectionBack: Flow<Unit> = emptyFlow(),
) : Navigator, SignedInArea {
    public val route: StateFlow<Route>
        get() = TODO("not built yet")

    /** The account that is loaded, `null` when none is. */
    public val account: StateFlow<Me?>
        get() = TODO("not built yet")

    /** The account's language, `null` when no account is loaded (see above). */
    public val language: StateFlow<Language?>
        get() = TODO("not built yet")

    /** The model of the offline start while [route] is [Route.OfflineStart], `null` otherwise. */
    public val offlineStart: StateFlow<OfflineStartModel?>
        get() = TODO("not built yet")

    /** Restores the session and loads the account. Called once, when the process starts. */
    public fun start(): Job = TODO("not built yet")

    /** "Try again" of [Route.CannotStart] and of [Route.OfflineStart]. */
    public fun tryAgain(): Job = TODO("not built yet")

    /**
     * The account turned out to have no plan (a `409 plan_required` of the dashboard, which a later slice reports here):
     * it is marked as without one, and the app goes to [Route.Onboarding].
     */
    public fun accountHasNoPlan(): Unit = TODO("not built yet")

    override fun open(route: Route): Unit = TODO("not built yet")

    override fun back(): Boolean = TODO("not built yet")

    override fun planSaved(me: Me): Unit = TODO("not built yet")

    override fun logOut(): Job = TODO("not built yet")
}
