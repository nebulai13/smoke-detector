package org.smokedetector.screens

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.core.Services
import org.smokedetector.core.api.Api
import org.smokedetector.core.session.LogInRequest
import org.smokedetector.screens.testing.HeldLastAccount
import org.smokedetector.screens.testing.ProbingSession
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

// What the second audit (2026-12-10) found in the app model and in what the states print, D10 to D12.

class AppSecondAuditTest {
    // --- D10. "Cannot go on" racing a sign-out ---

    @ParameterizedTest(name = "NFR-03 a renewal refused while the remembered account is read ends at the login (remembered: {0})")
    @ValueSource(booleans = [true, false])
    fun `NFR-03 a renewal refused while the remembered account is read ends at the login`(remembered: Boolean) = screensTest {
        val me = givenSomebodyIsSignedIn()
        // GET /me finds no connection: the app reads which account it remembers, to offer the offline start.
        server.on("GET", "/me") { networkError() }
        val lastAccount = HeldLastAccount(if (remembered) me.id else null).apply { holdReads = CompletableDeferred() }
        val app = AppModel(services, DeviceMemory(lastAccount, logbooks, accountData), scope, connectionBack)

        val started = app.start()
        lastAccount.readStarted.await()
        // Meanwhile the session ends: the server refuses the renewal.
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        services.session.refresh()
        assertEquals(Route.Login, app.route.value)
        lastAccount.holdReads!!.complete(Unit)
        started.join()

        // Never the offline start or "cannot start" for a device nobody is signed in on.
        assertEquals(Route.Login, app.route.value)
        assertNull(app.offlineStart.value)
    }

    // --- D11. What the states print ---

    private val address = "annabel@example.org"
    private val name = "Annabel Example"

    @Test
    fun `NFR-06 an account prints no address and no name`() {
        val printed = member(displayName = name).copy(email = address).toString()

        assertFalse(printed.contains(address), printed)
        assertFalse(printed.contains("Annabel"), printed)
    }

    @Test
    fun `NFR-06 the state of the onboarding prints no number of a day`() {
        val printed = OnboardingState(baseline = "37", target = "29").toString()

        assertFalse(printed.contains("37"), printed)
        assertFalse(printed.contains("29"), printed)
    }

    @Test
    fun `NFR-06 the state of the offline start prints no count`() {
        val printed = OfflineStartState(logged = 7, status = plural(PluralKey.OfflineLogged, 7), canUndo = true).toString()

        assertFalse(printed.contains("7"), printed)
    }

    @Test
    fun `NFR-06 the state of the dashboard prints no count of the day and no name of a friend`() {
        val printed = DashboardState(
            today = day(count = 17, limit = 23, remaining = 6),
            count = text(StringKey.DashboardCount, 17, 23),
            countWords = plural(PluralKey.DashboardLeft, 6),
            waiting = plural(PluralKey.DashboardWaiting, 19),
            nudges = listOf(text(StringKey.DashboardNudgedBy, name)),
            logoutQuestion = plural(PluralKey.LogoutLost, 19),
        ).toString()

        for (secret in listOf("17", "23", "19", "Annabel")) assertFalse(printed.contains(secret), printed)
    }

    @Test
    fun `NFR-06 a text prints its key and not its arguments`() {
        val nudge = text(StringKey.DashboardNudgedBy, name).toString()
        val count = text(StringKey.DashboardCount, 17, 23).toString()
        val waiting = plural(PluralKey.DashboardWaiting, 19).toString()

        assertFalse(nudge.contains("Annabel"), nudge)
        assertTrue(nudge.contains("DashboardNudgedBy"), nudge)
        assertFalse(count.contains("17") || count.contains("23"), count)
        assertTrue(count.contains("DashboardCount"), count)
        assertFalse(waiting.contains("19"), waiting)
        assertTrue(waiting.contains("DashboardWaiting"), waiting)
    }

    // --- D12. The lock order of AppModel and the session ---

    @Test
    fun `NFR-03 the app model never asks the session while it holds its own lock`() = screensTest {
        // Structural: the session calls the app's listener under its own lock, so asking the session under the app's
        // lock can deadlock. ProbingSession notes every status(), userId() and generation() asked under the app's lock.
        val me = givenSomebodyIsSignedIn()
        server.on("POST", "/auth/logout") { noContent() }
        // A short patience: each violation costs it once (the whole test must stay within the 20 s of screensTest).
        val probing = ProbingSession(services.session, patience = 250)
        val real = services
        val watched = object : Services {
            override val session = probing
            override val api: Api = real.api
            override fun apiFor(userId: String): Api = real.apiFor(userId)
        }
        val app = AppModel(watched, memory, scope, connectionBack)
        probing.app = app

        app.start().join()
        assertEquals(Route.Home, app.route.value)
        app.planSaved(app.account.value!!)
        app.accountHasNoPlan()
        app.planSaved(me)
        app.logOut().join()
        assertEquals(Route.Login, app.route.value)

        assertEquals(emptyList<String>(), probing.violations.toList())
    }

    @Test
    fun `NFR-03 a plan saved again and again while the session signs in and out never blocks either side`() = screensTest {
        // Stress: the account's answers on one thread against logins and logouts (each telling the app's listener under
        // the session's lock) on another. A deadlock leaves a thread alive past its time limit. Whether the race is hit
        // in a run is chance: the structural test above is the reliable one.
        val me = givenSomebodyIsSignedIn()
        server.on("POST", "/auth/login") { sessionAnswer(tokenFor(me.id), "refresh-again") }
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()
        app.start().join()
        assertEquals(Route.Home, app.route.value)
        val done = AtomicBoolean(false)
        val rounds = AtomicInteger()

        val saving = thread(isDaemon = true, name = "plan saved") {
            while (!done.get()) app.planSaved(me)
        }
        val signing = thread(isDaemon = true, name = "session") {
            runBlocking {
                repeat(40) {
                    services.session.logOut()
                    services.session.logIn(LogInRequest("kim@example.org", "correct horse battery"))
                    rounds.incrementAndGet()
                }
            }
            done.set(true)
        }
        signing.join(12_000)
        done.set(true)
        saving.join(3_000)

        if (signing.isAlive || saving.isAlive) {
            fail<Unit>("Blocked after ${rounds.get()} rounds: session thread ${signing.state}, plan thread ${saving.state}")
        }
        assertEquals(40, rounds.get())
    }
}
