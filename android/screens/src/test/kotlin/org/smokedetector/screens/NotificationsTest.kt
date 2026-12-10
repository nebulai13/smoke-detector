package org.smokedetector.screens

import kotlinx.coroutines.CompletableDeferred
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.DEVICE_ID
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.DeviceCalls
import org.smokedetector.screens.testing.Push
import org.smokedetector.screens.testing.UUID_FORM
import org.smokedetector.screens.testing.deviceReference
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.registration
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedInTo
import org.smokedetector.screens.testing.text

// Notifications on this device (SRS FR-NOTIF-01, FR-NOTIF-03, NFR-03, LEG-03; HLD §4.15, §6.2), ported from
// web/src/app/web-push.test.tsx ("Notifications in the browser"): one test for each test there, in the same order, on
// `NotificationsModel`, `PushDevice` and `AppModel` with the fake server. The system's permission is the opt-in; the
// app asks for it on the button only, registers the FCM token as a device, and removes it at logout and when switched
// off. The device's side is behind fakes (`Push`): the permission, the FCM token (no Firebase project yet: the app
// module's `available()` is false) and what the device keeps.
//
// Adapted: "the browser's subscription" is the FCM token, "ending it" is deleting the token (`PushTokens.delete`), the
// browser's `localStorage` keys are `PushMemory`, the subscription's `{endpoint, keys}` is `"platform":"android"` with
// the token. The words are the app's own (on this device, not in this browser).
//
// Dropped or changed, with the reason:
// - "a browser that cannot do it" is a device without Firebase (or without Play services): `available()` false.
// - "a server without a key for it" (the VAPID key of Web Push) has no counterpart: FCM needs no key from the server.
//   Its place: "no token can be had", which turns nothing on and asks the server nothing.
// - "the key is the server's 65 bytes, `userVisibleOnly`": Web Push only.
// - Changed in meaning: "a subscription nobody is remembered for is not taken over either": on a phone a token nobody
//   turned on is registered nowhere (turning on remembers the owner before the registration, and clearing the app's
//   data makes a new token), so it is left alone (not deleted); what holds is that nothing is registered for whoever is
//   signed in.

class NotificationsTest {
    private val me = member(id = "0193a000-0000-7000-8000-00000000a0a0")
    private val somebodyElse = "0193a000-0000-7000-8000-00000000b0b0"

    private class Screen(val app: AppModel, val model: NotificationsModel, val push: Push, val calls: DeviceCalls) {
        val state: NotificationsState get() = model.state.value
    }

    /** The app with notifications on this device, started for [account]. */
    private suspend fun Device.start(push: Push, account: Me = me): AppModel {
        val app = app()
        app.usePush(push.push)

        return signedInTo(app, account)
    }

    private suspend fun Device.openSettings(push: Push = Push(this), account: Me = me, register: () -> okhttp3.mockwebserver.MockResponse = { noContent() }): Screen {
        val calls = DeviceCalls(server, register)
        val app = start(push, account)
        server.givenSettings()

        return Screen(app, settingsOf(app).push, push, calls)
    }

    @Test
    fun `FR-NOTIF-01 a device that cannot do it is told so, and nothing is asked`() = screensTest {
        val push = Push(this).apply { tokens.available = false }

        val screen = openSettings(push)

        assertEquals(PushStatus.Unavailable, screen.state.status)
        assertEquals("This device cannot get notifications of the app yet.", say(screen.state.words))
        assertEquals(0, push.permission.asked.get())
        assertEquals(0, push.tokens.asked.get())
        assertEquals(emptyList<String>(), screen.calls.calls())
    }

    @Test
    fun `FR-NOTIF-01 a device that gets no token turns nothing on, and nothing is asked of the server`() = screensTest {
        // Changed: the web's "a server without a key for it" (Web Push) has no counterpart; this is its place.
        val push = Push(this).apply { tokens.token = null }
        val screen = openSettings(push)

        screen.model.turnOn().join()

        assertEquals(PushStatus.Unavailable, screen.state.status)
        assertEquals(text(StringKey.SettingsPushNotOn), screen.state.message)
        assertEquals(emptyList<String>(), screen.calls.calls())
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 opening the settings asks the system for nothing - the permission is asked on the button only`() = screensTest {
        val screen = openSettings()

        assertEquals(PushStatus.Off, screen.state.status)
        assertEquals("Notifications are off on this device.", say(screen.state.words))
        assertEquals("Turn on notifications on this device", say(text(StringKey.PushTurnOn)))
        assertEquals(0, screen.push.permission.asked.get())
        assertEquals(0, screen.push.tokens.deleted.get())
        assertEquals(emptyList<String>(), screen.calls.calls())
    }

    @Test
    fun `FR-NOTIF-01 turning them on asks for the permission and registers the device with its token`() = screensTest {
        val push = Push(this)
        var ownerWhenRegistered: String? = "not asked"
        val screen = openSettings(push, register = {
            ownerWhenRegistered = push.memory.owner
            noContent()
        })

        screen.model.turnOn().join()

        assertEquals(PushStatus.On, screen.state.status)
        assertEquals("Notifications are on for this device.", say(screen.state.words))
        assertEquals(1, push.permission.asked.get())
        // Whose choice it is, is written down before the server is asked.
        assertEquals(me.id, ownerWhenRegistered)
        // The device is this installation of the app, named by an id the app made up once.
        val deviceId = push.memory.deviceId!!
        assertTrue(UUID_FORM.matches(deviceId), deviceId)
        assertEquals(listOf("register" to registration(deviceId, "fcm-token-1")), screen.calls.seen.toList())
        // The device remembers whose choice this was (an id, nothing else): nobody else inherits it.
        assertEquals(me.id, push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 when the system does not allow it, nothing is registered, and the screen says where to change it`() = screensTest {
        val push = Push(this).apply { permission.answer = PushPermissionState.Denied }
        val screen = openSettings(push)

        screen.model.turnOn().join()

        assertEquals(PushStatus.Denied, screen.state.status)
        assertEquals(
            "Notifications of the app are not allowed on this device. You can change that in the system settings of the app.",
            say(screen.state.words),
        )
        assertEquals(emptyList<String>(), screen.calls.calls())
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 a device that said no before is not asked at all`() = screensTest {
        val push = Push(this, PushPermissionState.Denied)

        val screen = openSettings(push)
        screen.model.turnOn().join()

        assertEquals(PushStatus.Denied, screen.state.status)
        assertEquals(0, push.permission.asked.get())
        assertEquals(emptyList<String>(), screen.calls.calls())
    }

    @Test
    fun `FR-NOTIF-01 when the server does not take the device, the token is deleted again and the screen says it did not work`() = screensTest {
        val push = Push(this)
        val screen = openSettings(push, register = { problem(503, "service_unavailable") })

        screen.model.turnOn().join()

        assertEquals(text(StringKey.SettingsPushNotOn), screen.state.message)
        assertEquals(text(StringKey.ProblemServer), screen.state.reason)
        // No registration is left that the server knows nothing of, and nobody is remembered for it.
        assertEquals(1, push.tokens.deleted.get())
        assertNull(push.memory.owner)
        assertEquals(PushStatus.Off, screen.state.status)
    }

    @Test
    fun `FR-NOTIF-01 a device that is on already shows it, and the device is registered again for this account`() = screensTest {
        // Tokens change: the own registration is sent again, once for the start of the app and the settings together.
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)

        val screen = openSettings(push)

        assertEquals(PushStatus.On, screen.state.status)
        assertEquals(listOf("register" to registration(DEVICE_ID, "fcm-token-1")), screen.calls.seen.toList())
        assertEquals(0, push.permission.asked.get())
    }

    @Test
    fun `FR-NOTIF-01 turning them off removes the device from the server and deletes the token`() = screensTest {
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val screen = openSettings(push)
        assertEquals(PushStatus.On, screen.state.status)

        screen.model.turnOff().join()

        assertEquals(PushStatus.Off, screen.state.status)
        assertEquals("remove" to deviceReference(DEVICE_ID), screen.calls.seen.last())
        assertEquals(1, push.tokens.deleted.get())
        // The id names the installation: it stays for the next time.
        assertEquals(DEVICE_ID, push.memory.deviceId)
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01, NFR-03 logging out removes the device first, so that nobody gets the notifications of who was here before`() = screensTest {
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)
        val app = start(push)

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        // While the token is still good: the device, then the logout.
        assertEquals(listOf("remove" to deviceReference(DEVICE_ID), "logout" to null), calls.seen.filter { it.first != "register" })
        assertEquals(1, push.tokens.deleted.get())
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 logging out works all the same when the device cannot be removed, and the token is deleted`() = screensTest {
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)
        calls.remove = { networkError() }
        val app = start(push)

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        // Nothing arrives on this device any more, whatever the server still has.
        assertEquals(1, push.tokens.deleted.get())
        assertNull(push.memory.owner)
    }

    @Test
    fun `LEG-03, FR-NOTIF-01 notifications that somebody else turned on on this device are not taken over - their token is deleted`() = screensTest {
        // Decided after an audit on 2026-12-09. The session of the one before ended without a logout here (it ran out).
        // Whoever signs in next has allowed nothing: they get nothing until they turn notifications on, and this device
        // stops getting the notifications of the one before.
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, somebodyElse)
        val calls = DeviceCalls(server)

        start(push)

        assertEquals(1, push.tokens.deleted.get())
        assertEquals(emptyList<String>(), calls.calls())
        assertEquals(0, push.permission.asked.get())
        assertNull(push.memory.owner)
    }

    @Test
    fun `LEG-03, FR-NOTIF-01 a device nobody is remembered for registers nothing for whoever is signed in`() = screensTest {
        // Changed in meaning (see above): the token is left alone, nothing is registered.
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, null)

        val screen = openSettings(push)

        assertEquals(PushStatus.Off, screen.state.status)
        assertEquals(emptyList<String>(), screen.calls.calls())
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 at the start of the app the own registration is sent again, without opening the settings`() = screensTest {
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)

        start(push)

        assertEquals(listOf("register" to registration(DEVICE_ID, "fcm-token-1")), calls.seen.toList())
    }

    @Test
    fun `FR-NOTIF-01 a logout that overtakes the registration of the start is not undone by it`() = screensTest {
        // Found by an audit on 2026-12-09: the start was still waiting when the logout removed the device, and
        // registered it again afterwards for the account that had just logged out.
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val held = CompletableDeferred<Unit>()
        push.tokens.holdToken = held
        val calls = DeviceCalls(server)
        val app = app()
        app.usePush(push.push)
        givenSomebodyIsSignedIn(me)

        val starting = app.start()
        push.tokens.tokenAsked.await()
        eventually { app.route.value == Route.Home }
        app.logOut().join()
        held.complete(Unit)
        starting.join()

        val seen = calls.calls()
        assertTrue("logout" in seen, seen.toString())
        assertTrue("register" !in seen.drop(seen.lastIndexOf("remove") + 1), seen.toString())
        assertTrue("register" !in seen.drop(seen.indexOf("logout") + 1), seen.toString())
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 logging out on a device without notifications asks the server for nothing about devices`() = screensTest {
        val push = Push(this)
        val calls = DeviceCalls(server)
        val app = start(push)

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertEquals(listOf("logout"), calls.calls())
        assertEquals(0, push.tokens.deleted.get())
    }

    @Test
    fun `FR-ACC-09 in German`() = screensTest {
        val screen = openSettings(account = member(id = me.id, locale = Language.De))

        assertEquals("Mitteilungen sind auf diesem Gerät aus.", say(screen.state.words, "de"))
        assertEquals("Mitteilungen auf diesem Gerät einschalten", say(text(StringKey.PushTurnOn), "de"))
        screen.model.turnOn().join()

        assertEquals("Mitteilungen sind auf diesem Gerät an.", say(screen.state.words, "de"))
        assertEquals("Mitteilungen auf diesem Gerät ausschalten", say(text(StringKey.PushTurnOff), "de"))
    }
}
