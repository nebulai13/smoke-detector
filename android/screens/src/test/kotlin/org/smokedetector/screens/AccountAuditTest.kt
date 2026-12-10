package org.smokedetector.screens

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.LogInRequest
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.hang
import org.smokedetector.screens.testing.invalid
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.meJson
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.newcomer
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor

// What the audit of the built screen models of slice 1 found (no web test covers it; the iOS client has the same
// rules). One section per finding:
//  1. a saved plan whose answer arrives after the session ended or changed owner is dropped;
//  2. the remembered account is never written back after a sign-out that came while the account was loaded;
//  3. a `GET /me` that fails after the session ended leaves the login as it is;
//  4. the offline start is offered only for the account the session is known to be;
//  5. the registration sends nothing while the consent versions are not ready;
//  6. the state never prints a secret, and the password is emptied where it must be typed again;
//  7. an absurdly large target is said as the web says it;
//  8. a second tap on "Log out" does nothing more.
//
// Decision on 4 (what the app can know without a connection): the owner of the session is the `sub` of its access
// token (`Session.userId()`). After a cold start without a connection there is no access token (the refresh token is
// opaque): then the remembered account is trusted, as before. When the session has an access token and it names
// another user than the remembered one (somebody else signed in, and forgetting the one before had failed), there is
// no offline start: "cannot start" with the words of the problem.

class AccountAuditTest {
    private val bob = "0193a000-0000-7000-8000-00000000b0b0"
    private val anna = "anna@example.org"
    private val password = "correct horse battery"

    private fun planOf(me: Me): Me = me.copy(
        onboardingComplete = true,
        plan = CurrentPlan(GoalMode.Reduce, 6, TaperSpeed.Normal, ProductType.Cigarette, "2026-12-02", baseline = 12.0, dailyLimit = 9),
    )

    private suspend fun Device.onboarding(me: Me = newcomer()): Pair<AppModel, OnboardingModel> {
        givenSomebodyIsSignedIn(me)
        val app = app()
        app.start().join()
        assertEquals(Route.Onboarding, app.route.value)

        return app to OnboardingModel(services, app.account.value!!, app, scope)
    }

    /** `PUT /me/plan` waits for [answer], then answers with [me] with a plan (and changes nothing else on the server). */
    private fun Device.planAnswerHeldBy(answer: Gate, me: Me) {
        server.on("PUT", "/me/plan") {
            answer.await()
            json(meJson(planOf(me)))
        }
    }

    // --- 1. AppModel.planSaved ---

    @Test
    fun `FR-PLAN-01 a plan saved after Log out was tapped opens no account screen and remembers nobody`() = screensTest {
        val me = newcomer()
        val (app, onboarding) = onboarding(me)
        val answer = Gate()
        planAnswerHeldBy(answer, me)
        server.on("POST", "/auth/logout") { noContent() }
        onboarding.setBaseline("12")
        onboarding.setTarget("6")

        val saving = onboarding.submit()
        eventually { server.requests("PUT", "/me/plan").isNotEmpty() }
        onboarding.logOut().join()
        assertEquals(Route.Login, app.route.value)
        answer.open()
        saving.join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.account.value)
        assertNull(app.language.value)
        assertNull(lastAccount.userId)
    }

    @Test
    fun `NFR-03 a plan saved after the session became another account's does not replace that account`() = screensTest {
        val me = newcomer()
        val (app, onboarding) = onboarding(me)
        val answer = Gate()
        planAnswerHeldBy(answer, me)
        onboarding.setBaseline("12")
        onboarding.setTarget("6")
        val saving = onboarding.submit()
        eventually { server.requests("PUT", "/me/plan").isNotEmpty() }

        // Meanwhile the session ends and another account signs in on this device.
        server.on("POST", "/auth/logout") { noContent() }
        services.session.logOut()
        givenAnAccount(member(id = bob, displayName = "Bob"))
        server.on("POST", "/auth/login") { sessionAnswer(tokenFor(bob), "refresh-bob") }
        services.session.logIn(LogInRequest("bob@example.org", password))
        eventually { app.account.value?.id == bob }
        assertEquals(Route.Home, app.route.value)

        answer.open()
        saving.join()

        assertEquals(bob, app.account.value?.id)
        assertEquals(Route.Home, app.route.value)
        assertEquals(bob, lastAccount.userId)
    }

    // --- 2. AppModel.loadAccount: the remembered account after a sign-out ---

    @Test
    fun `NFR-03 a logout while the account is being loaded leaves the login and no remembered account`() = screensTest {
        val me = givenSomebodyIsSignedIn()
        val answer = Gate()
        server.on("GET", "/me") {
            answer.await()
            json(meJson(me))
        }
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()

        val started = app.start()
        eventually { server.requests("GET", "/me").isNotEmpty() }
        app.logOut().join()
        answer.open()
        started.join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.account.value)
        assertNull(lastAccount.userId)
    }

    @Test
    fun `NFR-03 a logout while the account id is being written leaves the remembered account empty`() = screensTest {
        givenSomebodyIsSignedIn()
        server.on("POST", "/auth/logout") { noContent() }
        val held = CompletableDeferred<Unit>()
        lastAccount.holdWrites = held
        val app = app()

        val started = app.start()
        lastAccount.writeStarted.await()
        val loggingOut = app.logOut()
        // Whatever the order the app chooses, the write is let go after the logout had its chance to run.
        delay(300)
        held.complete(Unit)
        started.join()
        loggingOut.join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.account.value)
        assertNull(lastAccount.userId)
    }

    @Test
    fun `NFR-03 a renewal refused while the account id is being written leaves the remembered account empty`() = screensTest {
        givenSomebodyIsSignedIn()
        val held = CompletableDeferred<Unit>()
        lastAccount.holdWrites = held
        val app = app()

        val started = app.start()
        lastAccount.writeStarted.await()
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        val refused = scope.launch { services.session.refresh() }
        delay(300)
        held.complete(Unit)
        started.join()
        refused.join()

        // The session's listener and the forgetting it starts have had their time.
        delay(300)
        assertEquals(Route.Login, app.route.value)
        assertNull(app.account.value)
        assertNull(lastAccount.userId)
    }

    // --- 3. A GET /me that fails after the session ended ---

    @Test
    fun `FR-ACC-04 a GET me refused with 401 after the logout leaves the login`() = screensTest {
        givenSomebodyIsSignedIn()
        val answer = Gate()
        server.on("GET", "/me") {
            answer.await()
            problem(401, "unauthorized")
        }
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()

        val started = app.start()
        eventually { server.requests("GET", "/me").isNotEmpty() }
        app.logOut().join()
        answer.open()
        started.join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.offlineStart.value)
    }

    @Test
    fun `FR-ACC-04 a GET me without an answer after the logout leaves the login, not the offline start`() = screensTest {
        val me = givenSomebodyIsSignedIn()
        // Remembered from an earlier visit: a failure without a connection would offer the offline start.
        lastAccount.userId = me.id
        val answer = Gate()
        server.on("GET", "/me") {
            answer.await()
            networkError()
        }
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()

        val started = app.start()
        eventually { server.requests("GET", "/me").isNotEmpty() }
        app.logOut().join()
        answer.open()
        started.join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.offlineStart.value)
    }

    @Test
    fun `FR-ACC-04 a GET me that runs into the time limit after the logout leaves the login`() = screensTest {
        val me = givenSomebodyIsSignedIn()
        lastAccount.userId = me.id
        // No answer at all: the request ends with the time limit of the services (5 s in the tests).
        server.on("GET", "/me") { hang() }
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()

        val started = app.start()
        eventually { server.requests("GET", "/me").isNotEmpty() }
        app.logOut().join()
        started.join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.offlineStart.value)
    }

    // --- 4. The offline start only for the account the session is ---

    @Test
    fun `NFR-03 when forgetting the account before failed, another account's failed start offers no offline start for it`() = screensTest {
        val before = givenSomebodyIsSignedIn(member(displayName = "Anna"))
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()
        app.start().join()
        assertEquals(before.id, lastAccount.userId)
        // The storage of the device fails: the account before stays remembered.
        lastAccount.clearFails = Int.MAX_VALUE
        app.logOut().join()
        assertEquals(before.id, lastAccount.userId)

        // Bob logs in here; his account cannot be loaded for lack of a connection.
        server.on("POST", "/auth/login") { sessionAnswer(tokenFor(bob), "refresh-bob") }
        server.on("GET", "/me") { networkError() }
        val login = LoginModel(services, app, scope)
        login.setEmail("bob@example.org")
        login.setPassword(password)
        login.submit().join()
        eventually { app.route.value is Route.CannotStart || app.route.value is Route.OfflineStart }

        assertEquals(Route.CannotStart(text(StringKey.ProblemNoConnection)), app.route.value)
        assertNull(app.offlineStart.value)
    }

    @Test
    fun `FR-LOG-02 the offline start is still offered when the session is known to be the remembered account`() = screensTest {
        // The other side of the rule above: the renewal worked (its token names the remembered account), the account
        // cannot be loaded for lack of a connection.
        val me = givenSomebodyIsSignedIn()
        lastAccount.userId = me.id
        server.on("GET", "/me") { networkError() }
        val app = app()

        app.start().join()

        assertEquals(Route.OfflineStart(), app.route.value)
    }

    // --- 5. RegisterModel.submit only with the versions in force ---

    private suspend fun Device.registerFilledIn(): RegisterModel {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()
        app.open(Route.Register)

        return RegisterModel(services, app, scope, Language.En, "Europe/Vienna")
    }

    private fun RegisterModel.fillIn() {
        setDisplayName("Anna")
        setEmail(anna)
        setPassword(password)
        ConsentKey.entries.forEach { setConsent(it, true) }
    }

    @Test
    fun `LEG-03 the registration sends nothing while the consent versions are still being asked for`() = screensTest {
        val answer = Gate()
        server.on("GET", "/legal/consents") {
            answer.await()
            json("""{"age18":"draft-2","art9":"draft-2","privacy":"draft-2"}""")
        }
        val register = registerFilledIn()
        val loading = register.load()
        eventually { server.requests("GET", "/legal/consents").isNotEmpty() }
        register.fillIn()
        val before = register.state.value

        register.submit().join()

        assertEquals(before, register.state.value)
        assertEquals(emptyList<Any>(), server.requests("POST", "/auth/register"))
        answer.open()
        loading.join()
    }

    @Test
    fun `LEG-03 the registration sends nothing when the consent versions are out of date`() = screensTest {
        server.on("GET", "/legal/consents") { json("""{"age18":"draft-2","art9":"a-newer-version","privacy":"draft-2"}""") }
        val register = registerFilledIn()
        register.load().join()
        register.fillIn()
        val before = register.state.value
        assertEquals(ConsentVersions.Outdated, before.versions)

        register.submit().join()

        assertEquals(before, register.state.value)
        assertEquals(emptyList<Any>(), server.requests("POST", "/auth/register"))
    }

    @Test
    fun `LEG-03 the registration sends nothing when the consent versions could not be read`() = screensTest {
        server.on("GET", "/legal/consents") { problem(503, "service_unavailable") }
        val register = registerFilledIn()
        register.load().join()
        register.fillIn()
        val before = register.state.value

        register.submit().join()

        assertEquals(before, register.state.value)
        assertEquals(emptyList<Any>(), server.requests("POST", "/auth/register"))
    }

    // --- 6. No secret in the state's text, and the password emptied where it must be typed again ---

    @Test
    fun `NFR-06 the state of the login prints no password and no address`() {
        val printed = LoginState(email = anna, password = password).toString()

        assertFalse(printed.contains(password), printed)
        assertFalse(printed.contains(anna), printed)
    }

    @Test
    fun `NFR-06 the state of the registration prints no password, no address and no name`() {
        val inbox = InboxState(email = anna, sentTo = text(StringKey.InboxSentTo, anna))
        val printed = RegisterState(displayName = "Annabel Example", email = anna, password = password, inbox = inbox).toString()

        assertFalse(printed.contains(password), printed)
        assertFalse(printed.contains(anna), printed)
        assertFalse(printed.contains("Annabel"), printed)
    }

    @Test
    fun `NFR-06 the inbox prints no address`() {
        val printed = InboxState(email = anna, sentTo = text(StringKey.InboxSentTo, anna)).toString()

        assertFalse(printed.contains(anna), printed)
    }

    @Test
    fun `NFR-06 the state of forgot password prints no address`() {
        val printed = ForgotPasswordState(email = anna).toString()

        assertFalse(printed.contains(anna), printed)
    }

    private suspend fun Device.loginScreen(): Pair<AppModel, LoginModel> {
        givenNobodyIsSignedIn()
        givenAnAccount()
        val app = app()
        app.start().join()

        return app to LoginModel(services, app, scope).apply {
            setEmail(anna)
            setPassword(password)
        }
    }

    @Test
    fun `NFR-06 the password is emptied after a successful login`() = screensTest {
        val me = givenAnAccount()
        server.on("POST", "/auth/login") { sessionAnswer(tokenFor(me.id), "refresh-1") }
        val (app, login) = loginScreen()
        givenAnAccount(me)

        login.submit().join()

        eventually { app.route.value == Route.Home }
        assertEquals("", login.state.value.password)
    }

    @Test
    fun `NFR-06 the password is emptied after a refused login`() = screensTest {
        server.on("POST", "/auth/login") { problem(401, "invalid_credentials") }
        val (_, login) = loginScreen()

        login.submit().join()

        assertEquals("", login.state.value.password)
        assertEquals(anna, login.state.value.email)
    }

    @Test
    fun `NFR-06 the password is emptied after the server refused the password field`() = screensTest {
        server.on("POST", "/auth/login") { invalid("password" to "too_long") }
        val (_, login) = loginScreen()

        login.submit().join()

        assertEquals("", login.state.value.password)
        assertEquals(text(StringKey.FieldPasswordTooLong), login.state.value.passwordError)
    }

    @ParameterizedTest(name = "NFR-06 the password is kept for a login that can simply be sent again: {0}")
    @ValueSource(strings = ["no connection", "server down", "too many tries"])
    fun `NFR-06 the password is kept for a login that can simply be sent again`(what: String) = screensTest {
        server.on("POST", "/auth/login") { againAnswer(what) }
        val (_, login) = loginScreen()

        login.submit().join()

        assertEquals(password, login.state.value.password)
    }

    private fun againAnswer(what: String): MockResponse = when (what) {
        "no connection" -> networkError()
        "server down" -> problem(503, "service_unavailable")
        else -> problemRetryAfter(429, "rate_limited", "60")
    }

    private suspend fun Device.registerReady(): RegisterModel {
        server.on("GET", "/legal/consents") { json("""{"age18":"draft-2","art9":"draft-2","privacy":"draft-2"}""") }
        val register = registerFilledIn()
        register.load().join()
        register.fillIn()

        return register
    }

    @Test
    fun `NFR-06 the password is emptied when the registration was sent`() = screensTest {
        server.on("POST", "/auth/register") { json("""{"status":"verification_sent"}""", 202) }
        val register = registerReady()

        register.submit().join()

        assertEquals("", register.state.value.password)
    }

    @Test
    fun `NFR-06 the password of the registration is emptied after the server refused the password field`() = screensTest {
        server.on("POST", "/auth/register") { invalid("password" to "too_long") }
        val register = registerReady()

        register.submit().join()

        assertEquals("", register.state.value.password)
        assertEquals(text(StringKey.FieldPasswordTooLong), register.state.value.passwordError)
    }

    @ParameterizedTest(name = "NFR-06 the password is kept for a registration that can simply be sent again: {0}")
    @ValueSource(strings = ["no connection", "server down", "too many tries"])
    fun `NFR-06 the password is kept for a registration that can simply be sent again`(what: String) = screensTest {
        server.on("POST", "/auth/register") { againAnswer(what) }
        val register = registerReady()

        register.submit().join()

        assertEquals(password, register.state.value.password)
    }

    // --- 7. An absurdly large number in the plan ---

    @Test
    fun `FR-PLAN-01 an absurdly large target is more than one smokes now, as the web says`() = screensTest {
        val (_, onboarding) = onboarding()

        onboarding.setBaseline("12")
        onboarding.setTarget("99999999999")
        onboarding.submit().join()

        assertEquals(text(StringKey.FieldTargetMustBeBelowBaseline), onboarding.state.value.targetError)
        assertNull(onboarding.state.value.baselineError)
    }

    @Test
    fun `FR-PLAN-01 an absurdly large number of a day is out of range`() = screensTest {
        val (_, onboarding) = onboarding()

        onboarding.setBaseline("99999999999")
        onboarding.setTarget("6")
        onboarding.submit().join()

        assertEquals(text(StringKey.FieldStartingBaselineOutOfRange), onboarding.state.value.baselineError)
    }

    // --- 8. Log out once ---

    @Test
    fun `FR-ACC-04 a second tap on Log out while the logout runs sends nothing more`() = screensTest {
        givenSomebodyIsSignedIn()
        val answer = Gate()
        server.on("POST", "/auth/logout") {
            answer.await()
            noContent()
        }
        val app = app()
        app.start().join()

        val first = app.logOut()
        eventually { server.requests("POST", "/auth/logout").isNotEmpty() }
        val second = app.logOut()
        delay(200)
        answer.open()
        first.join()
        second.join()

        assertEquals(1, server.requests("POST", "/auth/logout").size)
        assertEquals(Route.Login, app.route.value)
    }
}
