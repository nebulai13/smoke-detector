package org.smokedetector.screens.testing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.smokedetector.core.Services
import org.smokedetector.core.logging.InMemoryLogbookStore
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.createLogbook
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.Amount
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.BadgeKey
import org.smokedetector.screens.DayAndMonth
import org.smokedetector.screens.DayMonthAndYear
import org.smokedetector.screens.DeviceMemory
import org.smokedetector.screens.DeviceZone
import org.smokedetector.screens.FeedModel
import org.smokedetector.screens.FeedState
import org.smokedetector.screens.Logbooks
import org.smokedetector.screens.Me
import org.smokedetector.screens.OneDecimal
import org.smokedetector.screens.ProgressModel
import org.smokedetector.screens.PublicUser
import org.smokedetector.screens.PushDevice
import org.smokedetector.screens.PushMemory
import org.smokedetector.screens.PushPermission
import org.smokedetector.screens.PushPermissionState
import org.smokedetector.screens.PushTokens
import org.smokedetector.screens.Route
import org.smokedetector.screens.SettingsModel
import org.smokedetector.screens.ShownBadgesStore
import org.smokedetector.screens.Text
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Slice 4: what the tests of the feed, the progress, the settings, notifications on the device, the deletion of the
// account and the background sync share (the `entry`, `mine`, `givenFeed`, `givenProgress`, `givenSettings`,
// `givenABrowserWithPush` and `givenTheServer` of web/src/app/feed.test.tsx, progress.test.tsx, settings.test.tsx and
// web-push.test.tsx). Everything the fake server answers is written by hand, so the tests check the decoding too.

private fun nullable(value: Int?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

private fun nullable(value: String?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

// --- the feed ---

/** The id of a feed entry: random for the server, numbered here. */
fun feedEntryId(number: Int): String = "0193d000-0000-7000-8000-${number.toString().padStart(12, '0')}"

/**
 * `FeedEntry` of the contract; Bob reached level 5 (the web's `entry`). [omit] leaves members out of the JSON altogether
 * (a server of another version); [extra] adds members the contract does not have (a later version of the server).
 */
data class FeedEntryData(
    val number: Int,
    val type: String = "level_up",
    val user: PublicUser = BOB,
    val mine: Boolean = false,
    val level: Int? = 5,
    val badge: String? = null,
    val milestone: String? = null,
    val opponent: PublicUser? = null,
    val myReaction: String? = null,
    val reactions: List<Pair<PublicUser, String>> = emptyList(),
    val omit: Set<String> = emptySet(),
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    val id: String get() = feedEntryId(number)

    fun json(): JsonObject {
        val all = linkedMapOf<String, JsonElement>(
            "id" to JsonPrimitive(id),
            "type" to JsonPrimitive(type),
            "user" to userJson(user),
            "mine" to JsonPrimitive(mine),
            "level" to nullable(level),
            "badge" to nullable(badge),
            "milestone" to nullable(milestone),
            "opponent" to (opponent?.let(::userJson) ?: JsonNull),
            "myReaction" to nullable(myReaction),
            "reactions" to JsonArray(reactions.map { (who, reaction) -> buildJsonObject { put("user", userJson(who)); put("reaction", reaction) } }),
        )
        omit.forEach { all.remove(it) }
        all.putAll(extra)

        return JsonObject(all)
    }
}

fun feedEntry(number: Int): FeedEntryData = FeedEntryData(number)

/** An entry of the user's own (the web's `mine`). */
fun ownEntry(number: Int): FeedEntryData = FeedEntryData(number, user = KIM, mine = true)

/** `GET /feed` answers [entries] (the web's `givenFeed`); what they are can be changed, and the requests are counted. */
class FeedServer(server: FakeServer, entries: List<FeedEntryData>) {
    @Volatile var entries: List<FeedEntryData> = entries

    /** Answers this instead of the entries while set. */
    @Volatile var failing: MockResponse? = null
    val requests = AtomicInteger()

    init {
        server.on("GET", "/feed") {
            requests.incrementAndGet()
            failing ?: json(buildJsonObject { put("entries", JsonArray(this@FeedServer.entries.map { entry -> entry.json() })) })
        }
    }
}

fun FakeServer.givenFeed(entries: List<FeedEntryData> = emptyList()): FeedServer = FeedServer(this, entries)

/** `ReactionResult` as the server writes it. */
fun reactionAnswer(reaction: String, xp: Int): MockResponse = json(buildJsonObject {
    put("reaction", reaction)
    put("xp", xp)
})

/** The feed screen of [app], started (its first load answered). */
suspend fun Device.feedOf(app: AppModel): FeedModel = app.feed(scope).also { it.start().join() }

/** The words of each entry, in English unless asked otherwise. */
fun FeedState.sentences(language: String = "en"): List<String?> = entries.map { say(it.sentence, language) }

// --- the progress ---

/** A `Badge` as the server writes it. */
fun badgeJson(key: String, awardedAt: String): JsonObject = buildJsonObject {
    put("key", key)
    put("awardedAt", awardedAt)
}

/** A `HealthMilestone` as the server writes it. */
fun milestoneJson(key: String, reachedAt: String, reached: Boolean): JsonObject = buildJsonObject {
    put("key", key)
    put("reachedAt", reachedAt)
    put("reached", reached)
}

/** `HealthMilestones` as the server writes it. */
fun healthJson(since: String?, vapingOnly: Boolean, milestones: List<JsonObject>): JsonObject = buildJsonObject {
    put("since", nullable(since))
    put("vapingOnly", vapingOnly)
    put("milestones", JsonArray(milestones))
}

/** Somebody whose last session was on 1 December 2026 at 08:00 in Vienna (07:00 UTC): the web's `HEALTH`. */
val HEALTH_MILESTONES: List<JsonObject> = listOf(
    milestoneJson("heart_rate", "2026-12-01T07:20:00Z", true),
    milestoneJson("carbon_monoxide", "2026-12-01T19:00:00Z", true),
    milestoneJson("circulation", "2026-12-15T07:00:00Z", false),
    milestoneJson("breathing", "2026-12-31T07:00:00Z", false),
    milestoneJson("heart_disease_halved", "2027-12-01T07:00:00Z", false),
    milestoneJson("stroke", "2031-11-30T07:00:00Z", false),
    milestoneJson("lung_cancer_halved", "2036-11-28T07:00:00Z", false),
    milestoneJson("heart_disease_gone", "2041-11-27T07:00:00Z", false),
)

val HEALTH: JsonObject = healthJson("2026-12-01T07:00:00Z", false, HEALTH_MILESTONES)

/**
 * `GET /me/badges` and `GET /me/health-milestones` (the web's `givenProgress`). Each answers its JSON, or the
 * [MockResponse] it is set to; [holdBadges] makes the badges wait for the gate.
 */
class ProgressServer(server: FakeServer, badges: List<JsonObject>, health: JsonObject) {
    @Volatile var badges: List<JsonObject> = badges
    @Volatile var badgesAnswer: MockResponse? = null
    @Volatile var health: JsonObject = health
    @Volatile var healthAnswer: MockResponse? = null
    @Volatile var holdBadges: Gate? = null
    val badgeRequests = AtomicInteger()
    val healthRequests = AtomicInteger()

    init {
        server.on("GET", "/me/badges") {
            badgeRequests.incrementAndGet()
            holdBadges?.await()
            badgesAnswer ?: json(buildJsonObject { put("badges", JsonArray(this@ProgressServer.badges)) })
        }
        server.on("GET", "/me/health-milestones") {
            healthRequests.incrementAndGet()
            healthAnswer ?: json(this@ProgressServer.health)
        }
    }
}

fun FakeServer.givenProgress(badges: List<JsonObject> = emptyList(), health: JsonObject = HEALTH): ProgressServer =
    ProgressServer(this, badges, health)

/** The device's clock of progress.test.tsx: 2 December 2026, 12:00 UTC. */
val NOW: Instant = Instant.parse("2026-12-02T12:00:00Z")

/** Which badges this device showed to each account, in memory (DataStore in the app); every write is noted. */
class MemoryShownBadges : ShownBadgesStore {
    val shown = ConcurrentHashMap<String, Set<BadgeKey>>()
    val writes = AtomicInteger()

    override suspend fun shown(userId: String): Set<BadgeKey> = shown[userId].orEmpty()

    override suspend fun remember(userId: String, badges: Set<BadgeKey>) {
        writes.incrementAndGet()
        shown.merge(userId, badges) { before, added -> before + added }
    }
}

/** What the app keeps per account, as the app's implementation does it: forgetting forgets the badges shown too. */
class ForgettingShownBadges(private val badges: MemoryShownBadges) : AccountDeviceData {
    val forgotten = CopyOnWriteArrayList<String>()

    override suspend fun forget(userId: String) {
        badges.shown.remove(userId)
        forgotten += userId
    }
}

/** The progress screen of [app], started (both regions answered). */
suspend fun Device.progressOf(app: AppModel, shown: ShownBadgesStore, clock: () -> Instant = { NOW }): ProgressModel =
    app.progress(scope, shown, clock).also { it.start().join() }

// --- the settings ---

fun settingsJson(milestoneSharing: String = "from_two_weeks", showInFriendsFeed: Boolean = true): JsonObject = buildJsonObject {
    put("milestoneSharing", milestoneSharing)
    put("showInFriendsFeed", showInFriendsFeed)
}

/** `NotificationSettings` with the defaults of the contract (the web's `NOTIFICATIONS`), changed where given. */
fun notificationsJson(
    reminderTime: String = "20:00",
    leagues: Boolean = true,
    nudges: Boolean = true,
    from: String = "22:00",
    until: String = "08:00",
): JsonObject = buildJsonObject {
    put("checkInReminder", true)
    put("reminderTime", reminderTime)
    put("streakAtRisk", true)
    put("duels", true)
    put("leagues", leagues)
    put("reactions", true)
    put("nudges", nudges)
    put("badges", true)
    putJsonObject("quietHours") {
        put("from", from)
        put("until", until)
    }
}

/** `GET /me/settings` and `GET /me/notification-settings` (the web's `givenSettings`): their JSON, or an answer. */
class SettingsServer(server: FakeServer, settings: JsonObject, notifications: JsonObject) {
    @Volatile var settings: JsonObject = settings
    @Volatile var settingsAnswer: MockResponse? = null
    @Volatile var notifications: JsonObject = notifications
    @Volatile var notificationsAnswer: MockResponse? = null

    init {
        server.on("GET", "/me/settings") { settingsAnswer ?: json(this@SettingsServer.settings) }
        server.on("GET", "/me/notification-settings") { notificationsAnswer ?: json(this@SettingsServer.notifications) }
    }
}

fun FakeServer.givenSettings(settings: JsonObject = settingsJson(), notifications: JsonObject = notificationsJson()): SettingsServer =
    SettingsServer(this, settings, notifications)

/** The device's time zone, as :app reads it: Vienna unless a test says otherwise. */
class TestZone(@Volatile var zone: String = "Europe/Vienna") : DeviceZone {
    override fun id(): String = zone
}

/** The settings screen of [app], started (every region that loads has answered). */
suspend fun Device.settingsOf(app: AppModel, zone: DeviceZone = TestZone()): SettingsModel =
    app.settings(scope, zone).also { it.start().join() }

// --- notifications on the device ---

/** The system's permission: [state] before anybody asks, [answer] what the question ends with; [asked] counts questions. */
class FakePermission(
    @Volatile var state: PushPermissionState = PushPermissionState.CanAsk,
    @Volatile var answer: PushPermissionState = PushPermissionState.Granted,
) : PushPermission {
    val asked = AtomicInteger()

    override fun state(): PushPermissionState = state

    override suspend fun request(): PushPermissionState {
        asked.incrementAndGet()
        state = answer

        return state
    }
}

/**
 * The FCM side: [available] (Firebase in the build), the [token] it hands out, how often it was asked ([asked]) and
 * deleted ([deleted]). [holdToken] makes the next `token()` wait for the gate, after completing [tokenAsked].
 */
class FakeTokens(@Volatile var available: Boolean = true, @Volatile var token: String? = "fcm-token-1") : PushTokens {
    val asked = AtomicInteger()
    val deleted = AtomicInteger()
    @Volatile var holdToken: CompletableDeferred<Unit>? = null
    val tokenAsked = CompletableDeferred<Unit>()

    override fun available(): Boolean = available

    override suspend fun token(): String? {
        asked.incrementAndGet()
        tokenAsked.complete(Unit)
        holdToken?.await()

        return token
    }

    override suspend fun delete() {
        deleted.incrementAndGet()
    }
}

/** What the device keeps for notifications, in memory (SharedPreferences in the app). */
class MemoryPushMemory(@Volatile var deviceId: String? = null, @Volatile var owner: String? = null) : PushMemory {
    override suspend fun deviceId(): String? = deviceId

    override suspend fun setDeviceId(id: String) {
        deviceId = id
    }

    override suspend fun owner(): String? = owner

    override suspend fun setOwner(userId: String?) {
        owner = userId
    }
}

/** A device id as the app makes it, given here so that the tests can name it. */
const val DEVICE_ID = "0193a000-0000-7000-8000-0000000000d1"

/** A UUID in its usual form. */
val UUID_FORM = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

/** The push side of one device: its fakes and the [PushDevice] over them. */
class Push(device: Device, permission: PushPermissionState = PushPermissionState.CanAsk, deviceId: String? = null, owner: String? = null) {
    val permission = FakePermission(permission)
    val tokens = FakeTokens()
    val memory = MemoryPushMemory(deviceId, owner)
    val push = PushDevice(device.services, this.permission, tokens, memory, device.scope)
}

/**
 * The server's device calls, in the order they came (the web's `givenTheServer`): `register` with its body, `remove`
 * with its body, `logout`. [register] answers `POST /devices` (204 unless given).
 */
class DeviceCalls(server: FakeServer, register: () -> MockResponse = { noContent() }, remove: () -> MockResponse = { noContent() }) {
    val seen = CopyOnWriteArrayList<Pair<String, JsonElement?>>()
    @Volatile var register: () -> MockResponse = register
    @Volatile var remove: () -> MockResponse = remove

    init {
        server.on("POST", "/devices") { request -> seen += "register" to request.json; this.register() }
        server.on("POST", "/devices/remove") { request -> seen += "remove" to request.json; this.remove() }
        server.on("POST", "/auth/logout") { seen += "logout" to null; noContent() }
    }

    fun calls(): List<String> = seen.map { it.first }
}

fun FakeServer.givenDeviceCalls(register: () -> MockResponse = { noContent() }): DeviceCalls = DeviceCalls(this, register)

/** `DeviceRegistration` as the app must send it. */
fun registration(deviceId: String, token: String): JsonElement = parse("""{"deviceId":"$deviceId","platform":"android","token":"$token"}""")

/** `DeviceReference`. */
fun deviceReference(deviceId: String): JsonElement = parse("""{"deviceId":"$deviceId"}""")

// --- the device's logbooks, which can be erased ---

/**
 * The logbook of each user over a store in memory (Room in the app), which [erase] erases for good as the app's must:
 * the store is gone, and the account's logbook cannot be opened again. [eraseFails] makes it throw (the files cannot be
 * deleted).
 */
class ErasableLogbooks(private val services: () -> Services) : Logbooks {
    private val logbooks = ConcurrentHashMap<String, Logbook>()
    val erased = CopyOnWriteArrayList<String>()
    @Volatile var eraseFails = false

    override suspend fun logbookFor(userId: String): Logbook {
        check(userId !in erased) { "The logbook of this account was erased." }

        return logbooks.computeIfAbsent(userId) { createLogbook(services().apiFor(it), InMemoryLogbookStore()) }
    }

    override suspend fun erase(userId: String) {
        erased += userId
        logbooks.remove(userId)
        if (eraseFails) throw StorageBroken("erase the logbook")
    }

    /** Whether a logbook of the account is on the device. */
    fun holds(userId: String): Boolean = logbooks.containsKey(userId)
}

/** An app on this device's services and fakes, with other logbooks or other per-account data than [Device.memory]. */
fun Device.appOver(logbooks: Logbooks = this.logbooks, accountData: AccountDeviceData = this.accountData): AppModel =
    AppModel(services, DeviceMemory(lastAccount, logbooks, accountData), scope, connectionBack)

/** Somebody with a plan ([me]) is signed in and [app] has started at [Route.Home]. */
suspend fun Device.signedInTo(app: AppModel, me: Me = member()): AppModel {
    givenSomebodyIsSignedIn(me)
    app.start().join()
    assertEquals(Route.Home, app.route.value)

    return app
}

// --- words, and what a state holds ---

/**
 * The words the UI would show for [text] in [language] (as `wordsOf` of slice 3), with the arguments of slice 4 as the
 * UI must write them too: [OneDecimal] "7.4" / "7,4" (at most one decimal place, "7" for 7.0).
 */
fun say(text: Text?, language: String = "en"): String? {
    if (text == null) return null
    val xml = AndroidStrings.of(language)
    val locale = if (language == "de") Locale.GERMAN else Locale.UK

    fun argument(value: Any): Any = when (value) {
        is Text -> say(value, language)!!
        is DayAndMonth -> LocalDate.parse(value.date).format(DateTimeFormatter.ofPattern(if (language == "de") "d. MMMM" else "d MMMM", locale))
        is DayMonthAndYear -> LocalDate.parse(value.date).format(DateTimeFormatter.ofPattern(if (language == "de") "d. MMMM yyyy" else "d MMMM yyyy", locale))
        is Amount -> NumberFormat.getIntegerInstance(locale).format(value.value)
        is OneDecimal -> NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(value.value)
        else -> value
    }

    return when (text) {
        is Text.Str -> {
            val pattern = xml.strings[text.key.resName] ?: error("No string ${text.key.resName} in $language")
            if (text.args.isEmpty()) pattern else String.format(Locale.ROOT, pattern, *text.args.map(::argument).toTypedArray())
        }
        is Text.Plural -> {
            val items = xml.plurals[text.key.resName] ?: error("No plurals ${text.key.resName} in $language")
            String.format(Locale.ROOT, items[if (text.count == 1) "one" else "other"]!!, text.count)
        }
    }
}

/**
 * Where [sentinel] is held in [value]: the paths of the leaves (`leavesOf`) whose text contains it (a byte array is read
 * as UTF-8), and `toString()` when the printed value contains it. Empty: it is not held.
 */
fun whereHeld(value: Any?, sentinel: String): List<String> {
    val leaves = leavesOf(value).filter { (_, leaf) ->
        when (leaf) {
            null -> false
            is ByteArray -> String(leaf, Charsets.UTF_8).contains(sentinel)
            else -> leaf.toString().contains(sentinel)
        }
    }.map { it.first }

    return leaves + (if (value.toString().contains(sentinel)) listOf("toString()") else emptyList())
}

/** Whether [text] or any of its arguments, however deep, is a [Text] of [key]. */
fun mentionsKey(text: Text?, key: org.smokedetector.screens.StringKey): Boolean = when (text) {
    null -> false
    is Text.Plural -> false
    is Text.Str -> text.key == key || text.args.any { it is Text && mentionsKey(it, key) }
}

// --- the plan in the settings ---

/** The wire name of a product (`ProductType` of the contract). */
fun productWire(product: org.smokedetector.core.logging.ProductType): String =
    if (product == org.smokedetector.core.logging.ProductType.HeatedTobacco) "heated_tobacco" else product.name.lowercase()

/** `Me` as the server writes it, with the whole plan (`meJson` of slice 1 writes the product and no optional day). */
fun fullMeJson(me: Me): JsonObject = buildJsonObject {
    put("id", me.id)
    put("email", me.email)
    put("displayName", me.displayName)
    put("avatar", me.avatar)
    put("locale", if (me.locale == org.smokedetector.screens.Language.De) "de" else "en")
    put("timeZone", me.timeZone)
    put("onboardingComplete", me.onboardingComplete)
    val plan = me.plan
    if (plan != null) {
        putJsonObject("plan") {
            put("goalMode", plan.goalMode.name.lowercase())
            put("target", plan.target)
            put("taperSpeed", plan.taperSpeed.name.lowercase())
            put("defaultProduct", productWire(plan.defaultProduct))
            put("startDate", plan.startDate)
            if (plan.lastSessionBefore != null) put("lastSessionBefore", plan.lastSessionBefore)
            put("baseline", plan.baseline)
            put("dailyLimit", plan.dailyLimit)
            if (plan.pendingFrom != null) put("pendingFrom", plan.pendingFrom)
        }
    }
}

/** `GET /me` answers [me] with its whole plan. */
fun Device.givenTheAccount(me: Me): Me {
    server.on("GET", "/me") { json(fullMeJson(me)) }

    return me
}

/** An account last signed in that cannot be read (the device's storage fails). */
class LastAccountStoreThatFails : org.smokedetector.screens.LastAccountStore {
    override suspend fun read(): String? = throw StorageBroken("read the last account")

    override suspend fun write(userId: String) = throw StorageBroken("write the last account")

    override suspend fun clear() = throw StorageBroken("clear the last account")
}
