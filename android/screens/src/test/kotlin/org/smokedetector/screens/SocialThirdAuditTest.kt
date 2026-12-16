package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.core.Services
import org.smokedetector.core.api.Api
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.DuelData
import org.smokedetector.screens.testing.INVITE_CODE
import org.smokedetector.screens.testing.INVITE_URL
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.duel
import org.smokedetector.screens.testing.duelDetail
import org.smokedetector.screens.testing.duelId
import org.smokedetector.screens.testing.duelsOf
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.friendsOf
import org.smokedetector.screens.testing.givenDuels
import org.smokedetector.screens.testing.givenFriends
import org.smokedetector.screens.testing.givenLeagues
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.requestSent
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.running
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

// What the third audit (of the built friends, duels, leagues and app model, 2026-12-10) found, H4 to H8: defects no
// test caught. The order of events is decided by holding an answer and releasing it, never by sleeping.

class SocialThirdAuditTest {
    private val otherUrl = "https://app.example.org/invite#ABCDEFGHJK"

    // --- H4. Invite links from outside: any app can send one ---

    @Test
    fun `FR-FRND-01 a link with another code while the question about an invite is open does not change what is asked and sent`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", BOB) }
        app.inviteLinkOpened(INVITE_URL)
        val model = friendsOf(app)
        assertEquals(INVITE_CODE, model.state.value.question?.code)

        app.inviteLinkOpened(otherUrl)
        // The friends screen takes the second link (to keep it for later or to ignore it).
        eventually { app.heldInvite.value == null }

        assertEquals(INVITE_CODE, model.state.value.question?.code)
        model.confirm().join()
        assertEquals(parse("""{"code":"$INVITE_CODE"}"""), server.bodies("/friends/requests").first())
    }

    @ParameterizedTest(name = "FR-FRND-01 a link while signed out on the {0} screen does not throw that screen away")
    @ValueSource(strings = ["Register", "ForgotPassword"])
    fun `FR-FRND-01 a link while signed out on a guest screen does not throw that screen away`(screen: String) = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()
        val route = if (screen == "Register") Route.Register else Route.ForgotPassword
        app.open(route)

        app.inviteLinkOpened(INVITE_URL)

        assertEquals(route, app.route.value)
        assertEquals(HeldInvite(INVITE_CODE), app.heldInvite.value)
        assertTrue(app.back())
        assertEquals(Route.Login, app.route.value)
        assertEquals(text(StringKey.LoginInvite), app.loginNote.value)
    }

    @Test
    fun `FR-FRND-01 the same link again while the friends screen asks about it changes nothing`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", BOB) }
        app.inviteLinkOpened(INVITE_URL)
        val model = friendsOf(app)
        val asked = model.state.value.question

        app.inviteLinkOpened(INVITE_URL)
        eventually { app.heldInvite.value == null }

        assertEquals(asked, model.state.value.question)
        assertEquals(Route.Friends, app.route.value)
        model.confirm().join()
        assertEquals(1, server.requests("POST", "/friends/requests").size)
    }

    // --- H5. Leagues: a load that ends with neither an answer nor an error ---

    /** Services whose API of each account throws the core's own [CancellationException] once for `GET /leagues`. */
    private class CancelOnce(private val real: Services) : Services by real {
        val thrown = AtomicBoolean(false)

        override fun apiFor(userId: String): Api {
            val api = real.apiFor(userId)
            return object : Api by api {
                override suspend fun get(path: String, pathParams: Map<String, String>, query: Map<String, String>): JsonElement? {
                    if (path == "/leagues" && thrown.compareAndSet(false, true)) throw CancellationException("dropped by the core")
                    return api.get(path, pathParams, query)
                }
            }
        }
    }

    @Test
    fun `FR-COMP-06 a league load that ends without an answer and without an error does not stay "loading" for ever`() = screensTest {
        givenSomebodyIsSignedIn(member())
        server.givenLeagues()
        val services = CancelOnce(this.services)
        val app = AppModel(services, memory, scope, connectionBack)
        app.start().join()
        assertEquals(Route.Home, app.route.value)

        val model = app.leagues(scope)
        model.start().join()

        assertTrue(services.thrown.get())
        assertFalse(model.state.value.loading, model.state.value.toString())
        // And it can be asked again.
        model.retry().join()
        assertFalse(model.state.value.loading)
        assertTrue(model.state.value.rows.isNotEmpty())
    }

    // --- H6. Duels: an open days table after the rows were loaded again ---

    @Test
    fun `FR-COMP-09 after the rows are loaded again an open days table is loaded anew or closed, never the old one`() = screensTest {
        val app = signedIn()
        val duels = server.givenDuels(listOf(running(1), duel(2)))
        val dayCount = java.util.concurrent.atomic.AtomicInteger(1)
        server.on("POST", "/duels/show") {
            duelDetail(running(1), *(1..dayCount.get()).map { Triple(it, "under", "not_under") }.toTypedArray())
        }
        server.on("POST", "/duels/accept") {
            val active = DuelData(2, status = "active", startsOn = "2026-12-03", endsOn = "2026-12-09", provisional = true)
            duels.duels = listOf(running(1), active)
            json(active.json())
        }
        val model = duelsOf(app)
        model.toggleDays(duelId(1)).join()
        assertEquals(1, model.state.value.days[duelId(1)]!!.rows.size)

        // A day became final meanwhile; accepting another duel loads the rows again.
        dayCount.set(2)
        model.accept(duelId(2)).join()

        eventually { model.state.value.days[duelId(1)].let { it == null || it.rows.size == 2 } }
    }

    @Test
    fun `FR-COMP-09 the days table of a duel that is gone is dropped when the rows are loaded again`() = screensTest {
        val app = signedIn()
        val duels = server.givenDuels(listOf(running(1), duel(2)))
        server.on("POST", "/duels/show") { duelDetail(running(1), Triple(1, "under", "not_under")) }
        server.on("POST", "/duels/accept") {
            val active = DuelData(2, status = "active", startsOn = "2026-12-03", endsOn = "2026-12-09", provisional = true)
            // The first duel is gone meanwhile (its friendship ended).
            duels.duels = listOf(active)
            json(active.json())
        }
        val model = duelsOf(app)
        model.toggleDays(duelId(1)).join()

        model.accept(duelId(2)).join()

        eventually { model.state.value.running.none { it.duelId == duelId(1) } }
        assertFalse(duelId(1) in model.state.value.days, model.state.value.days.keys.toString())
    }

    // --- H7. What the views print ---

    @Test
    fun `NFR-06 the views of friends, duels and leagues print no invite code, no link, no id and no name`() {
        val code = "K7M2QX9RTB"
        val link = "https://app.example.org/invite#$code"
        val id = "0193b000-0000-7000-8000-0000000000aa"
        val name = "Annabel"
        val printed = mapOf(
            "HeldInvite" to HeldInvite(code),
            "InviteView" to InviteView(code, link),
            "FriendsQuestion" to FriendsQuestion(FriendsQuestionKind.Invite, id, text(StringKey.FriendsConfirmInvite), null, text(StringKey.FriendsInviteDismiss), text(StringKey.FriendsSend), code),
            "FriendCard" to FriendCard(id, name, "avatar-02", text(StringKey.FriendsLevel, 4), text(StringKey.FriendsXp, Amount(1250)), text(StringKey.FriendsLevel, 6), text(StringKey.FriendsLevel, 1), text(StringKey.FriendsBadgesLead), emptyList(), emptyList(), text(StringKey.FriendsNudged, name)),
            "PersonLine" to PersonLine(id, name, "avatar-02", text(StringKey.FriendsIncoming, name)),
            "Challengeable" to Challengeable(id, name),
            "FriendsAction.Accept" to FriendsAction.Accept(id),
            "FriendsAction.Decline" to FriendsAction.Decline(id),
            "FriendsAction.Withdraw" to FriendsAction.Withdraw(id),
            "FriendsAction.Remove" to FriendsAction.Remove(id),
            "FriendsAction.Block" to FriendsAction.Block(id),
            "FriendsAction.Unblock" to FriendsAction.Unblock(id),
            "FriendsAction.Nudge" to FriendsAction.Nudge(id),
            "ChallengeView" to ChallengeView(id, text(StringKey.DuelsIncoming, name), text(StringKey.DuelsPeriod7), null, emptyList()),
            "RunningDuelView" to RunningDuelView(id, text(StringKey.DuelsAgainst, name), text(StringKey.DuelsDates), text(StringKey.DuelsAhead), null, null, null),
            "FinishedDuelView" to FinishedDuelView(id, text(StringKey.DuelsWon, name), text(StringKey.DuelsDates), null, null, null, null),
            "DuelDaysView" to DuelDaysView(text(StringKey.DuelsDaysTable, name), name, emptyList()),
            "NewDuelView" to NewDuelView(listOf(Challengeable(id, name)), id, DuelPeriod.entries.first(), null),
            "DuelsAction.Accept" to DuelsAction.Accept(id),
            "DuelsAction.Decline" to DuelsAction.Decline(id),
            "DuelsAction.Withdraw" to DuelsAction.Withdraw(id),
            "StandingRow" to StandingRow(false, name, null, emptyList(), text(StringKey.LeaguesAhead)),
        ).mapValues { (_, view) -> view.toString() }

        val leaks = printed.filter { (_, words) -> listOf(code, link, id, name).any { words.contains(it) } }
        assertEquals(emptyMap<String, String>(), leaks)
    }

    // --- H8. The held invite and the login note are never published under AppModel's lock ---

    /**
     * Collectors of [AppModel.heldInvite] and [AppModel.loginNote] that run in the thread that publishes (unconfined)
     * and, for each new value, let ANOTHER thread call into AppModel and wait for it (as `ProbingSession` does). When
     * that thread cannot get AppModel's lock within [patience] ms, the value was published under it: a violation.
     */
    private class Probe(private val app: AppModel, device: Device, private val patience: Long = 250) {
        val violations = CopyOnWriteArrayList<String>()
        private val stranger = member()

        init {
            device.scope.launch(Dispatchers.Unconfined) { app.heldInvite.collect { probe("heldInvite=${it != null}") } }
            device.scope.launch(Dispatchers.Unconfined) { app.loginNote.collect { probe("loginNote=${it != null}") } }
        }

        private fun probe(what: String) {
            val other = thread(isDaemon = true, name = "invite probe") { app.planSaved(stranger) }
            other.join(patience)
            if (other.isAlive) violations += "$what published while AppModel's lock was held"
        }
    }

    @Test
    fun `NFR-03 an invite link opened signed in and signed out publishes nothing under the app's lock`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()
        val probe = Probe(app, this)

        app.inviteLinkOpened(INVITE_URL)
        app.inviteLinkOpened(otherUrl)

        assertEquals(emptyList<String>(), probe.violations.toList())
    }

    @Test
    fun `NFR-03 the friends screen taking the invite publishes nothing under the app's lock`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        app.inviteLinkOpened(INVITE_URL)
        val probe = Probe(app, this)

        friendsOf(app)
        eventually { app.heldInvite.value == null }

        assertEquals(emptyList<String>(), probe.violations.toList())
    }

    @Test
    fun `NFR-03 opening an entry of the menu with an invite waiting publishes nothing under the app's lock`() = screensTest {
        val app = signedIn()
        app.inviteLinkOpened(INVITE_URL)
        val probe = Probe(app, this)

        app.openMain(MainTab.Duels)
        app.openMain(MainTab.Today)
        app.openMain(MainTab.Friends)

        assertEquals(emptyList<String>(), probe.violations.toList())
    }

    @Test
    fun `NFR-03 a logout that drops a waiting invite publishes nothing under the app's lock`() = screensTest {
        val app = signedIn()
        server.on("POST", "/auth/logout") { noContent() }
        app.inviteLinkOpened(INVITE_URL)
        val probe = Probe(app, this)

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertEquals(null, app.heldInvite.value)
        assertEquals(emptyList<String>(), probe.violations.toList())
    }
}
