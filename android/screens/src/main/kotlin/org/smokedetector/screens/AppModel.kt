package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.NetworkError
import org.smokedetector.core.session.SessionStatus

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
 *   logout) leads to [Route.Login] and removes the remembered account; one that ends by itself also ends this device's
 *   push registration of the account (the token deleted, the account forgotten, no request; the logs that wait stay,
 *   [PushDevice.sessionEnded]); a login loads the account as at the start. A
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
    // How it keeps its state when several coroutines and the session's listener act at once:
    // - Everything the screens see (route, account, language, offline start, the back stack) changes under [lock], a
    //   plain monitor: the session calls its listener synchronously, under its own lock, and the change of the route
    //   must happen then (a logout that is followed by an open() must not find the old route).
    // - LOCK ORDER: the session calls its listeners under ITS lock, and they take this lock. So this model NEVER asks the
    //   session (status(), userId(), generation(), …) while it holds [lock]: it reads the session first, then takes the
    //   lock only for the change, and re-validates there with [sessionEvents] (raised by the listeners under this lock):
    //   when it changed since the session was read, the values read are stale and the change is not made.
    // - The held invite and the login note ([heldInvite], [loginNote]) are decided under [lock] and published after it
    //   is released ([locked]; [publishInvite], [flushInvite]): a collector that runs in the publishing thread and calls
    //   back into this model, or into the session, from another thread finds neither lock held. The session's listeners
    //   do not publish them at all (they run under the session's lock): they leave it to [scope] ([publishInviteLater]).
    // - Starting, trying again and loading the account after a login take turns on [settling] (a Mutex), so that two of
    //   them never load the account at once. [handledGeneration] is the session generation the last one dealt with: a
    //   login raises it, so the listener's load after a login runs, and the one that the start's own restore set off
    //   finds nothing left to do.
    private val lock = Any()
    private val settling = Mutex()

    /** [lock] for [block]; once it is released, the held invite and the login note as decided are published. */
    private inline fun <T> locked(block: () -> T): T =
        try {
            synchronized(lock, block)
        } finally {
            flushInvite()
        }
    private var handledGeneration: Long? = null
    private var stack: List<Route> = listOf(Route.Loading)
    private var offlineFor: String? = null
    private var started = false
    private var loggingOut: Job? = null

    // Raised under [lock] by the session's listeners (status and user): see the lock order above.
    private var sessionEvents = 0L

    private val _route = MutableStateFlow<Route>(Route.Loading)
    private val _account = MutableStateFlow<Me?>(null)
    private val _language = MutableStateFlow<Language?>(null)
    private val _offlineStart = MutableStateFlow<OfflineStartModel?>(null)

    public val route: StateFlow<Route> = _route.asStateFlow()

    /** The account that is loaded, `null` when none is. */
    public val account: StateFlow<Me?> = _account.asStateFlow()

    /** The account's language, `null` when no account is loaded (see above). */
    public val language: StateFlow<Language?> = _language.asStateFlow()

    /** The model of the offline start while [route] is [Route.OfflineStart], `null` otherwise. */
    public val offlineStart: StateFlow<OfflineStartModel?> = _offlineStart.asStateFlow()

    /** Restores the session and loads the account. Called once, when the process starts. */
    public fun start(): Job {
        val first = locked { !started.also { started = true } }
        if (first) {
            services.session.onChange(::sessionChanged)
            services.session.onUserChange { userId ->
                // Under the session's lock: the change is decided here, published later (see the lock order above).
                synchronized(lock) {
                    sessionEvents += 1
                    // The held invite belongs to the account it was opened for (or to whoever signs in next, when it
                    // was opened signed out): another account, or nobody, drops it.
                    if (inviteOwner != null && userId != inviteOwner) {
                        dropInvite()
                        publishInvite()
                    }
                }
                publishInviteLater()
            }
            // Listening before anything is asked: "the connection is back" right after the start is not missed.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                connectionBack.collect { if (route.value is Route.OfflineStart) tryAgain() }
            }
        }

        return scope.launch {
            settle()
            pushForAccount()
        }
    }

    /** "Try again" of [Route.CannotStart] and of [Route.OfflineStart]. */
    public fun tryAgain(): Job = scope.launch {
        settle()
        pushForAccount()
    }

    /**
     * The account turned out to have no plan (a `409 plan_required` of the dashboard, which a later slice reports here):
     * it is marked as without one, and the app goes to [Route.Onboarding].
     */
    public fun accountHasNoPlan(): Unit = locked {
        val me = _account.value ?: return
        setAccount(me.copy(onboardingComplete = false, plan = null))
        show(listOf(Route.Onboarding))
    }

    override fun open(route: Route): Unit = locked { openLocked(route) }

    /** Holding [lock]. */
    private fun openLocked(route: Route) {
        val me = _account.value
        val guest = route == Route.Login || route == Route.Register || route == Route.ForgotPassword
        when {
            // Signed out (or not known yet): only the screens for guests; anything else leads to the login.
            me == null -> if (guest) push(route) else show(listOf(Route.Login))
            // Signed in without a plan: only the onboarding.
            !me.onboardingComplete -> show(listOf(Route.Onboarding))
            // Signed in with a plan: neither the onboarding nor the screens for guests.
            guest || route == Route.Onboarding || route == Route.Home -> show(listOf(Route.Home))
            // slice 4: the screens behind "More" stand right above it, wherever they are opened from.
            route in behindMore -> show(listOf(Route.Home, Route.More, route))
            else -> push(route)
        }
    }

    override fun back(): Boolean = locked {
        if (stack.size <= 1) return false
        show(stack.dropLast(1))
        true
    }

    override fun planSaved(me: Me) {
        // An answer that arrives after the session ended or became another account's is dropped: it must neither open
        // an account screen nor replace the account that is loaded now. The session is read before the lock is taken.
        val seen = events()
        val session = services.session
        val status = session.status()
        val owner = session.userId()
        locked {
            if (sessionEvents != seen) return
            if (_account.value?.id != me.id || status != SessionStatus.SignedIn || (owner != null && owner != me.id)) return
            planSavedLocked(me)
        }
    }

    private fun planSavedLocked(me: Me) {
        setAccount(me)
        show(entryStack(me))
    }

    override fun logOut(): Job = locked {
        // A second tap while the logout runs joins it: nothing is sent twice.
        loggingOut?.takeIf { it.isActive } ?: scope.launch { logOutNow() }.also { loggingOut = it }
    }

    private suspend fun logOutNow() {
        val userId = _account.value?.id ?: services.session.userId()
        // slice 4: this device's push registration goes first, while the token is still good (never under the lock).
        val pushDevice = locked { push }
        if (userId != null && pushDevice != null) pushDevice.loggingOut(userId)
        if (userId != null) {
            // A logbook that cannot be emptied does not stop the logout.
            try {
                device.logbooks.logbookFor(userId).clear()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            try {
                device.accountData.forget(userId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        forgetLastAccount()
        services.session.logOut()
        locked { toSignedOut() }
    }

    // --- the start and the account gate ---

    /** One start or retry: restores the session when it is not known yet, then loads the account. */
    private suspend fun settle() = settling.withLock {
        val fromOffline = locked {
            when (val now = _route.value) {
                is Route.OfflineStart -> {
                    showOnly(now.copy(retrying = true, stillOffline = false))
                    true
                }
                is Route.CannotStart -> {
                    showOnly(Route.Loading)
                    false
                }
                else -> false
            }
        }
        val session = services.session
        if (session.status() != SessionStatus.SignedIn) {
            val seen = events()
            val status = try {
                session.restore()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cannotGoOn(e, fromOffline, seen)
                return@withLock
            }
            if (status == SessionStatus.SignedOut) {
                forgetLastAccount()
                locked { toSignedOut() }
                handledGeneration = session.generation()
                return@withLock
            }
        }
        loadAccount(fromOffline)
    }

    /** `GET /me` for the session that is signed in; leads to the onboarding or the home screen. Holding [settling]. */
    private suspend fun loadAccount(fromOffline: Boolean) {
        val seen = events()
        val generation = services.session.generation()
        handledGeneration = generation
        val me = try {
            contractJson.decodeFromJsonElement(Me.serializer(), services.api.get("/me") ?: throw unexpectedAnswer())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failure after the session ended (a logout, a refused renewal) or changed leaves what that change showed.
            if (!stillThe(generation)) return
            if (e is IllegalArgumentException) cannotGoOn(unexpectedAnswer(), fromOffline, seen) else cannotGoOn(e, fromOffline, seen)
            return
        }
        // A logout or another login came in between: that one decides.
        if (!stillThe(generation)) return
        if (!remember(me.id, generation)) return
        // Read before the lock; a sign-out after this read raises sessionEvents under the lock, which the check sees.
        val still = stillThe(generation)
        locked {
            if (!still || sessionEvents != seen) return
            _offlineStart.value = null
            offlineFor = null
            setAccount(me)
            // A notification tapped while the account was loading opens its screen now (instead of where the account
            // opens: no screen flashes in between).
            val target = pushTarget
            pushTarget = null
            if (target != null) openPushLocked(target) else show(entryStack(me))
        }
    }

    /** The session is still the one of [generation], and signed in. */
    private fun stillThe(generation: Long): Boolean =
        services.session.generation() == generation && services.session.status() == SessionStatus.SignedIn

    /**
     * Remembers [userId] as the account last signed in here, and makes sure a sign-out that came while it was being
     * written does not leave it behind: after the write the session is looked at again, and the id is removed when the
     * session is no longer the one of [generation]. `false` then.
     */
    private suspend fun remember(userId: String, generation: Long): Boolean {
        try {
            device.lastAccount.write(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The offline start of a later visit is lost then; the app works all the same.
        }
        if (stillThe(generation)) return true
        forgetLastAccount()
        return false
    }

    /**
     * The start cannot go on. Without a connection and with a remembered account: the offline start for it (the same
     * model across the retries of this visit). Otherwise: "cannot start" with the words of the problem.
     */
    private suspend fun cannotGoOn(error: Throwable, fromOffline: Boolean, seen: Long) {
        val generation = services.session.generation()
        val owner = services.session.userId()
        // Only for the account the session is known to be: after a cold start without a connection there is no access
        // token and the remembered account is trusted; a token that names somebody else (forgetting the account before
        // failed) offers nothing.
        val remembered = (if (error is NetworkError) readLastAccount() else null)?.takeIf { owner == null || owner == it }
        // The session is known to be another account's than the one remembered: it is remembered from now on, so that
        // a forgetting that failed leaves no gap for a later start (decided after the offer above, which it must not
        // change).
        if (owner != null && remembered == null && services.session.status() == SessionStatus.SignedIn) remember(owner, generation)
        locked {
            // The session changed while the remembered account was read (a refused renewal, a logout, another login):
            // what that change showed stands (the login for a signed-out device), never the offline start or
            // "cannot start" for a device nobody is signed in on.
            if (sessionEvents != seen) return
            // A tapped notification waits for an account, which this start did not load.
            pushTarget = null
            if (remembered == null) {
                _offlineStart.value = null
                offlineFor = null
                showOnly(Route.CannotStart(explain(error).message ?: words(StringKey.ProblemUnexpected)))
                return
            }
            if (offlineFor != remembered || _offlineStart.value == null) {
                offlineFor = remembered
                _offlineStart.value = OfflineStartModel(scope) { device.logbooks.logbookFor(remembered) }
            }
            showOnly(Route.OfflineStart(retrying = false, stillOffline = fromOffline))
        }
    }

    /** The session's listener: called synchronously, under the session's lock; quick, and it launches what takes time. */
    private fun sessionChanged(status: SessionStatus) {
        when (status) {
            SessionStatus.SignedOut -> {
                var ended: Pair<PushDevice, String>? = null
                val wasSignedIn = synchronized(lock) {
                    sessionEvents += 1
                    val guest = _route.value == Route.Login || _route.value == Route.Register || _route.value == Route.ForgotPassword
                    val pushDevice = push
                    val loaded = _account.value?.id
                    if (pushDevice != null && loaded != null) ended = pushDevice to loaded
                    if (!guest) toSignedOut()
                    !guest
                }
                publishInviteLater()
                if (wasSignedIn) scope.launch { forgetLastAccount() }
                // slice 4: a session that ends by itself (a refused renewal, `Session.end()`) ends this device's push
                // registration of the account that was loaded: the token deleted and the account forgotten, with no
                // request (the session is gone; the server deletes the device when FCM calls the token gone). The logs
                // that wait stay. After a logout of the user's, [logOutNow] has done it already (nothing is left then).
                ended?.let { (pushDevice, userId) -> scope.launch { pushDevice.sessionEnded(userId) } }
            }
            SessionStatus.SignedIn -> {
                synchronized(lock) {
                    sessionEvents += 1
                    // slice 4: the word about a deleted account is gone as soon as somebody signs in.
                    _deletedNote.value = null
                }
                signedIn()
            }
            SessionStatus.Unknown -> Unit
        }
    }

    /** What a sign-in starts: the account is loaded (not under any lock: this runs on its own). */
    private fun signedIn() {
        scope.launch {
            val loaded = settling.withLock {
                // Already dealt with (the start's own restore, or a renewal of the same session).
                if (services.session.generation() == handledGeneration) return@withLock false
                if (services.session.status() != SessionStatus.SignedIn) return@withLock false
                locked { showOnly(Route.Loading) }
                loadAccount(fromOffline = false)
                true
            }
            // slice 4: only after a load of its own (the start's restore registers in the start's job).
            if (loaded) pushForAccount()
        }
    }

    private fun events(): Long = locked { sessionEvents }

    private suspend fun readLastAccount(): String? = try {
        device.lastAccount.read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Cannot be read: counts as none (the app says it has no connection, as without one).
        null
    }

    private suspend fun forgetLastAccount() {
        try {
            device.lastAccount.clear()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    // --- the state; every function below is called holding [lock] ---

    private fun toSignedOut() {
        // A tapped notification was nobody's: dropped.
        pushTarget = null
        setAccount(null)
        _offlineStart.value = null
        offlineFor = null
        show(listOf(Route.Login))
    }

    private fun setAccount(me: Me?) {
        _account.value = me
        _language.value = me?.locale
        // slice 4: the word about a deleted account is gone once somebody signs in.
        if (me != null) _deletedNote.value = null
        // slice 3: an invite opened signed out belongs to the account that signs in; one of another account, or of an
        // account that is gone, is dropped.
        when {
            invite == null -> Unit
            me == null -> if (inviteOwner != null) dropInvite()
            inviteOwner == null -> inviteOwner = me.id
            inviteOwner != me.id -> dropInvite()
        }
        publishInvite()
    }

    /** Where an account opens: the onboarding without a plan; with one "Today", and the friends above it while an invite waits. */
    private fun entryStack(me: Me): List<Route> = when {
        !me.onboardingComplete -> listOf(Route.Onboarding)
        invite != null -> listOf(Route.Home, Route.Friends)
        else -> listOf(Route.Home)
    }

    /** A screen on top of the ones before; one that is in the stack already is gone back to instead. */
    private fun push(route: Route) {
        val at = stack.indexOf(route)
        show(if (at >= 0) stack.take(at + 1) else stack + route)
    }

    private fun show(newStack: List<Route>) {
        stack = newStack
        _route.value = newStack.last()
        // slice 4: the screens behind "More" mark "More".
        _mainTab.value = if (newStack.last() in behindMore) MainTab.More else MainTab.entries.firstOrNull { it.route == newStack.last() }
    }

    /** A screen that has no screen before it (loading, cannot start, the offline start). */
    private fun showOnly(route: Route) = show(listOf(route))

    private fun unexpectedAnswer() = ApiProblem(200, "unexpected_response", "Unexpected response")

    // --- slice 2: the dashboard ---

    /**
     * The dashboard of the account loaded, for [Route.Home]: the UI makes one when it shows [Route.Home] (in a
     * `ViewModel`, [scope] its `viewModelScope`), calls [DashboardModel.start], and [DashboardModel.close] when it goes.
     * Its logout is this app's [logOut]; its `plan_required` is [accountHasNoPlan]. The logs the offline start left in
     * the account's logbook go out with the dashboard's first sync.
     *
     * @param triggers the connection coming back and the app coming to the front (`:app`): the auto sync's, and the
     *   dashboard loads again when the app comes to the front.
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun dashboard(
        scope: CoroutineScope,
        triggers: org.smokedetector.core.logging.SyncTriggers,
        lastProduct: LastProductStore,
    ): DashboardModel {
        val me = _account.value?.takeIf { it.onboardingComplete } ?: throw IllegalStateException("No account with a plan is loaded.")

        return DashboardModel(services, me, device, lastProduct, this, ::accountHasNoPlan, scope, triggers)
    }

    // --- slice 3: the main menu, friends, duels, leagues and the invite link ---
    //
    // The invite that waits ([invite]) and the account it belongs to ([inviteOwner]: the account loaded when the link was
    // opened, or the one that signs in next when nobody was) change under [lock], like the route; [heldInvite] and
    // [loginNote] are published after it is released (see the lock order at the top). The friends model takes it through
    // [takeInvite] (this lock, never the model's: a model never holds its own lock while it calls here, and this model
    // never calls a screen model).

    private var invite: HeldInvite? = null
    private var inviteOwner: String? = null
    private val _mainTab = MutableStateFlow<MainTab?>(null)
    private val _heldInvite = MutableStateFlow<HeldInvite?>(null)
    private val _loginNote = MutableStateFlow<Text?>(null)

    /**
     * The entry of the main menu of the screen shown ([MainTab.Today] at [Route.Home], [MainTab.Friends] at
     * [Route.Friends], …, [MainTab.More] at [Route.More]); `null` on every other screen (signed out, the onboarding,
     * loading, the offline start), which has no menu.
     */
    public val mainTab: StateFlow<MainTab?> = _mainTab.asStateFlow()

    /**
     * An entry of the main menu: [MainTab.Today] shows [Route.Home] alone, any other entry its screen right above it
     * (the stack is `[Home, that screen]`, so the back button leads to "Today" and from there out of the app). The
     * guards hold: signed out it leads to the login, without a plan to the onboarding.
     */
    public fun openMain(tab: MainTab): Unit = locked { openMainLocked(tab) }

    /** Holding [lock]. */
    private fun openMainLocked(tab: MainTab) {
        val me = _account.value
        when {
            me == null -> show(listOf(Route.Login))
            !me.onboardingComplete -> show(listOf(Route.Onboarding))
            tab == MainTab.Today -> show(listOf(Route.Home))
            else -> show(listOf(Route.Home, tab.route))
        }
    }

    /**
     * The friends screen of the account loaded, for [Route.Friends] (made by the UI when it shows the screen, [scope] its
     * `viewModelScope`). It takes the invite link that waits ([heldInvite]) when it starts, once.
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun friends(scope: CoroutineScope): FriendsModel {
        val me = accountWithPlan()

        return FriendsModel(services, me, { takeInvite(me.id) }, scope, heldInvite)
    }

    /**
     * The duels screen of the account loaded, for [Route.Duels].
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun duels(scope: CoroutineScope): DuelsModel = DuelsModel(services, accountWithPlan(), scope)

    /**
     * The leagues screen of the account loaded, for [Route.Leagues].
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun leagues(scope: CoroutineScope): LeaguesModel = LeaguesModel(services, accountWithPlan(), scope)

    /**
     * The app was opened with an invite link (FR-FRND-01; HLD §6.2 "The invite link"). Receiving the link is the app
     * module's job: the custom scheme the app declares, `smokedetector://invite#<code>` (`Intent.ACTION_VIEW`, also while
     * the app runs; an https App Link would need the host's `assetlinks.json`, a deployment item). It hands over the
     * whole link as it came, e.g. `smokedetector://invite#K7M2QX9RTB`. The code is the part after `#` (spaces and
     * dashes left out, capitals), held in memory only ([heldInvite]; a link without a code that can be sent is held as
     * broken, `code` null), never on the device's storage and never sent anywhere but in the body of
     * `POST /friends/requests`. A newer link replaces one that waits.
     *
     * Signed in with a plan: [Route.Friends] at once (above "Today"), whose model asks whether to send it (a request from
     * a link is never sent without the user's yes, [FriendsQuestionKind.Invite]; while that question is open another link
     * is taken and dropped, see [FriendsModel]). Signed out: the screen shown stays (the login, the registration or
     * "forgot password"); the login says why ([loginNote]) when it is shown; after the login the app opens at
     * [Route.Friends] instead of [Route.Home]. The same link again changes nothing. Without a
     * plan: the onboarding first, then [Route.Friends]. A link opened while the app is starting waits for the start.
     * The held invite belongs to whoever signs in next: a logout, a session that ends, or another account signing in
     * drops it (no request ever goes out as somebody the link was not opened for).
     */
    public fun inviteLinkOpened(link: String) {
        val code = codeOfLink(link)
        locked {
            val me = _account.value
            invite = HeldInvite(code)
            inviteOwner = me?.id
            publishInvite()
            when {
                // Signed out: the screen stays as it is (the registration or "forgot password" being filled in is not
                // thrown away); the login says why once it is shown ([loginNote]). Starting (loading, the offline start,
                // "cannot start"): the start decides, and the invite waits for the account it loads.
                me == null -> Unit
                !me.onboardingComplete -> show(listOf(Route.Onboarding))
                else -> show(listOf(Route.Home, Route.Friends))
            }
        }
    }

    /** The invite link that waits to be sent, `null` when none does (taken by the friends screen, or dropped). */
    public val heldInvite: StateFlow<HeldInvite?> = _heldInvite.asStateFlow()

    /**
     * What the login screen says above its form: [StringKey.LoginInvite] ("Log in to answer the invitation…") while an
     * invite link waits and nobody is signed in, `null` otherwise.
     */
    public val loginNote: StateFlow<Text?> = _loginNote.asStateFlow()

    private fun accountWithPlan(): Me =
        _account.value?.takeIf { it.onboardingComplete } ?: throw IllegalStateException("No account with a plan is loaded.")

    /** The friends screen of [userId] takes the invite that waits for that account, once. */
    private fun takeInvite(userId: String): HeldInvite? = locked {
        val held = invite ?: return null
        if (inviteOwner != userId || _account.value?.id != userId) return null
        dropInvite()
        publishInvite()
        held
    }

    /** Holding [lock]. */
    private fun dropInvite() {
        invite = null
        inviteOwner = null
    }

    /** Holding [lock]: decides what [heldInvite] and [loginNote] say; [flushInvite] publishes it once [lock] is released. */
    private fun publishInvite() {
        val next = InviteShown(invite, if (invite != null && _account.value == null) words(StringKey.LoginInvite) else null)
        if (next != shownInvite.get()) shownInvite.set(next)
    }

    /** What [heldInvite] and [loginNote] are to say, as decided last under [lock]. */
    private data class InviteShown(val held: HeldInvite?, val note: Text?)

    private val shownInvite = java.util.concurrent.atomic.AtomicReference(InviteShown(null, null))
    private val publishing = java.util.concurrent.atomic.AtomicInteger()

    /**
     * Publishes what was decided last, never holding [lock] (nor any other lock of this model). One thread publishes at a
     * time and always the newest decision, so the two flows never go back to an older one; a thread that finds another
     * one publishing leaves its decision to it and returns at once (it never waits: a collector that runs in the
     * publishing thread and calls back here, from that thread or another, cannot block it).
     */
    private fun flushInvite() {
        if (publishing.getAndIncrement() != 0) return
        var missed = 1
        while (true) {
            try {
                val latest = shownInvite.get()
                _heldInvite.value = latest.held
                _loginNote.value = latest.note
            } catch (e: Throwable) {
                publishing.set(0)
                throw e
            }
            missed = publishing.addAndGet(-missed)
            if (missed == 0) return
        }
    }

    /** From a session's listener (under the session's lock): what was decided is published in [scope], not here. */
    private fun publishInviteLater() {
        val latest = shownInvite.get()
        if (_heldInvite.value != latest.held || _loginNote.value != latest.note) scope.launch { flushInvite() }
    }

    // --- slice 4: "More", the feed, the progress, the settings, notifications on this device, the deleted account ---
    //
    // [push] and [_deletedNote] change under [lock], like the route. The push device and the session are called only
    // outside it (read first, then the lock for the change), as everywhere in this model.

    private var push: PushDevice? = null

    // A notification tapped while the start was still loading the account: opened once it is loaded.
    private var pushTarget: Route? = null
    private val _deletedNote = MutableStateFlow<TextIn?>(null)

    /**
     * "More" of the account loaded, for [Route.More]: its links and where they lead ([MoreModel.open]).
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun more(): MoreModel {
        accountWithPlan()

        return MoreModel(this)
    }

    /**
     * The feed of the account loaded, for [Route.Feed] (made by the UI when it shows the screen, [scope] its
     * `viewModelScope`).
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun feed(scope: CoroutineScope): FeedModel = FeedModel(services, accountWithPlan(), scope)

    /**
     * The progress screen of the account loaded, for [Route.Progress].
     * @param shownBadges which badges this device showed to each account (:app's store; its [AccountDeviceData.forget]
     *   forgets the account's entry too).
     * @param clock the device's clock, for "awarded in the last 14 days" only.
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun progress(
        scope: CoroutineScope,
        shownBadges: ShownBadgesStore,
        clock: () -> java.time.Instant = java.time.Instant::now,
    ): ProgressModel = ProgressModel(services, accountWithPlan(), shownBadges, clock, scope)

    /**
     * The settings of the account loaded, for [Route.Settings]. A saved profile or plan is the account the app holds from
     * then on ([account], [language]: a changed language applies to the whole app once the server took it). Deleting
     * the account leads to [Route.Login] with [deletedNote] (when the session was still that account's). Notifications
     * on this device are the region [SettingsModel.push], over the [PushDevice] of [usePush] (without one: unavailable).
     * The deletion itself runs in this app's scope, not in [scope]: an answer that arrives after the screen went is
     * still dealt with (the device is cleaned and the session ended).
     * @param deviceZone the device's time zone, offered when it differs from the account's.
     * @throws IllegalStateException when no account with a plan is loaded.
     */
    public fun settings(scope: CoroutineScope, deviceZone: DeviceZone): SettingsModel {
        val me = accountWithPlan()
        val pushDevice = locked { push }

        return SettingsModel(services, me, this, device, pushDevice, deviceZone, scope, this.scope)
    }

    /**
     * Notifications on this device for this process (:app makes the one [PushDevice] and gives it here before [start]).
     * From then on: once an account is loaded, its own registration is registered again and one of another account is
     * ended ([PushDevice]); [logOut] removes this device's registration first (while the token is good) when this account
     * turned notifications on; deleting the account forgets it. Without one, nothing about devices is ever asked. The
     * registration again once an account is loaded is part of the job of the [start] or [tryAgain] that loaded it (the
     * route is settled before: the UI does not wait for it), so that a test can tell when it is over.
     */
    public fun usePush(push: PushDevice): Unit = locked { this.push = push }

    /**
     * A notification was tapped (:app, from the intent of the notification): opens the screen of [type]
     * ([routeOfPush]) with the guards of [open] (signed out: the login; without a plan: the onboarding). [Route.Home]
     * stands alone; [Route.Duels] and [Route.Leagues] right above "Today"; [Route.Feed] and [Route.Progress] above
     * "More". Nothing else of the push is taken: no id is shown or kept.
     *
     * While the start (or the load of the account after a login) is still running ([Route.Loading]) the target waits and
     * is opened once the account is loaded; when nobody turns out to be signed in it is dropped (the login, then
     * "Today"). At the offline start and at "cannot start" nothing changes.
     */
    public fun openFromPush(type: String?): Unit = locked {
        when (_route.value) {
            // The start (or the load after a login) is still running: the target waits for the account it loads, and
            // is dropped when nobody turns out to be signed in. No login flashes for somebody who is signed in.
            Route.Loading -> pushTarget = routeOfPush(type)
            // The offline start and "cannot start" are no account's screens yet: nothing changes.
            is Route.OfflineStart, is Route.CannotStart -> Unit
            else -> openPushLocked(routeOfPush(type))
        }
    }

    /** Holding [lock]: opens [route] as a tapped notification does (a screen of the main menu, or with [open]'s guards). */
    private fun openPushLocked(route: Route) {
        val tab = MainTab.entries.firstOrNull { it.route == route }
        if (tab != null) openMainLocked(tab) else openLocked(route)
    }

    /**
     * The word for the login screen after this account was deleted here ([StringKey.SettingsDeleteDone], in the deleted
     * account's language, while the login speaks the device's): set when a deletion ended the session, `null`
     * otherwise. Held in memory only (a new process says nothing), and gone once somebody signs in. The UI puts it into a
     * live region that is on the login screen already, a moment after the screen appeared (a region that arrives filled
     * is passed over by TalkBack).
     */
    public val deletedNote: StateFlow<TextIn?> = _deletedNote.asStateFlow()

    /**
     * A profile or a plan the server took ([me], its answer): the account the app holds from then on, without moving
     * anywhere (unlike [planSaved]). Dropped, `false`, when the session ended or became somebody else's, or another
     * account is loaded now. The session is read before the lock is taken.
     */
    internal fun accountSaved(me: Me): Boolean {
        val seen = events()
        val session = services.session
        val status = session.status()
        val owner = session.userId()
        locked {
            if (sessionEvents != seen) return false
            if (_account.value?.id != me.id || status != SessionStatus.SignedIn || (owner != null && owner != me.id)) return false
            setAccount(me)

            return true
        }
    }

    /**
     * The server deleted [me] (a 204 of `DELETE /me`), and the device has forgotten what it kept for it. Only when the
     * session is still that account's (its `userId()` is [me]'s, or cannot be told): `Session.end()` (no logout is sent
     * or owed), which leads to the login through the listener, and the word about it in the account's language. When the
     * session became somebody else's meanwhile, nothing of theirs is touched and no word is left for them.
     */
    internal suspend fun accountDeleted(me: Me) {
        val session = services.session
        val owner = session.userId()
        if (owner != null && owner != me.id) return
        session.end()
        locked {
            // Somebody signed in in the meantime: the word is not theirs.
            if (_account.value == null) _deletedNote.value = TextIn(words(StringKey.SettingsDeleteDone), me.locale)
        }
    }

    /**
     * Once an account is loaded: its own registration registered again, one of another account ended ([PushDevice]).
     * Only while that account is still the session's; never under the lock.
     */
    private suspend fun pushForAccount() {
        val (pushDevice, me) = locked { push to _account.value }
        if (pushDevice == null || me == null) return
        val session = services.session
        if (session.status() != SessionStatus.SignedIn || session.userId() != me.id) return
        pushDevice.accountLoaded(me.id)
    }

    private companion object {
        /** The screens behind "More" (slice 4): each stands right above it, and the menu marks "More" on them. */
        val behindMore: Set<Route> = setOf(Route.Feed, Route.Progress, Route.Settings)
    }
}
