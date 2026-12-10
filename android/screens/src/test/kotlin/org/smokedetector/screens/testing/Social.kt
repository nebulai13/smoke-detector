package org.smokedetector.screens.testing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.smokedetector.screens.Amount
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DayAndMonth
import org.smokedetector.screens.DayMonthAndYear
import org.smokedetector.screens.DuelsModel
import org.smokedetector.screens.FriendsModel
import org.smokedetector.screens.LeaguesModel
import org.smokedetector.screens.LoginModel
import org.smokedetector.screens.Me
import org.smokedetector.screens.Ordinal
import org.smokedetector.screens.PublicUser
import org.smokedetector.screens.Route
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.Text
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

// Slice 3: what the tests of the friends, duels and leagues screens share (the `person`, `friend`, `duel`, `running`,
// `entry` and `givenFriends`/`givenDuels`/`givenLeagues` of web/src/app/friends.test.tsx, duels.test.tsx and
// leagues.test.tsx). Everything the fake server answers is written by hand, so the tests check the decoding too.

val KIM = person(1, "Kim")
val DAVE = person(4, "Dave")
val ERIN = person(5, "Erin")

const val INVITE_CODE = "K7M2QX9RTB"
const val INVITE_URL = "https://app.example.org/invite#K7M2QX9RTB"

/** `PublicUser` as the server writes it. */
fun userJson(user: PublicUser): JsonObject = buildJsonObject {
    put("userId", user.userId)
    put("displayName", user.displayName)
    put("avatar", user.avatar)
}

private fun nullable(value: Int?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

private fun nullable(value: String?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

// --- friends ---

/** `Friend` of the contract; level 4, 1,250 XP, streaks of 6 and 1, two badges, no milestone (the web's `friend`). */
data class FriendData(
    val user: PublicUser,
    val since: String = "2026-11-20T10:00:00Z",
    val level: Int = 4,
    val xp: Int = 1250,
    val checkInStreak: Pair<Int, Int> = 6 to 12,
    val underLimitStreak: Pair<Int, Int> = 1 to 5,
    val badges: List<String> = listOf("first_check_in", "check_in_streak_7"),
    val healthMilestones: List<String> = emptyList(),
) {
    fun json(): JsonObject = buildJsonObject {
        put("user", userJson(user))
        put("since", since)
        put("level", level)
        put("xp", xp)
        putJsonObject("checkInStreak") {
            put("current", checkInStreak.first)
            put("longest", checkInStreak.second)
        }
        putJsonObject("underLimitStreak") {
            put("current", underLimitStreak.first)
            put("longest", underLimitStreak.second)
        }
        put("badges", JsonArray(badges.map(::JsonPrimitive)))
        put("healthMilestones", JsonArray(healthMilestones.map(::JsonPrimitive)))
    }
}

fun friend(user: PublicUser, level: Int = 4, xp: Int = 1250, badges: List<String> = listOf("first_check_in", "check_in_streak_7")): FriendData =
    FriendData(user, level = level, xp = xp, badges = badges)

/** A request in either direction, `requestedAt` 2026-12-01 09:00 UTC. */
data class RequestData(val user: PublicUser, val requestedAt: String = "2026-12-01T09:00:00Z")

/** `FriendOverview` of the contract. */
data class Overview(
    val friends: List<FriendData> = emptyList(),
    val incoming: List<RequestData> = emptyList(),
    val outgoing: List<RequestData> = emptyList(),
) {
    fun json(): JsonObject = buildJsonObject {
        put("friends", JsonArray(friends.map { it.json() }))
        put("incoming", JsonArray(incoming.map { buildJsonObject { put("user", userJson(it.user)); put("requestedAt", it.requestedAt) } }))
        put("outgoing", JsonArray(outgoing.map { buildJsonObject { put("user", userJson(it.user)); put("requestedAt", it.requestedAt) } }))
    }
}

/** A block, `blockedAt` 2026-12-01 12:00 UTC. */
data class BlockData(val user: PublicUser, val blockedAt: String = "2026-12-01T12:00:00Z")

/** `Invite` as the server writes it. */
fun inviteJson(code: String = INVITE_CODE, url: String = "https://app.example.org/invite#$code"): JsonObject = buildJsonObject {
    put("code", code)
    put("url", url)
}

/**
 * The friends screen's three reads on the fake server (the web's `givenFriends`): [overview] and [blocked] are what
 * `GET /friends` and `GET /friends/blocked` answer until a test changes them; [failing] makes all three break the
 * connection.
 */
class FriendsServer(server: FakeServer, overview: Overview, blocked: List<BlockData>) {
    @Volatile var overview: Overview = overview
    @Volatile var blocked: List<BlockData> = blocked
    @Volatile var invite: JsonObject = inviteJson()
    @Volatile var failing: Boolean = false

    init {
        server.on("GET", "/friends") { if (failing) networkError() else json(this@FriendsServer.overview.json()) }
        server.on("GET", "/me/invite") { if (failing) networkError() else json(invite) }
        server.on("GET", "/friends/blocked") {
            if (failing) {
                networkError()
            } else {
                json(buildJsonObject {
                    put("blocked", JsonArray(this@FriendsServer.blocked.map { block -> buildJsonObject { put("user", userJson(block.user)); put("blockedAt", block.blockedAt) } }))
                })
            }
        }
    }
}

fun FakeServer.givenFriends(overview: Overview = Overview(), blocked: List<BlockData> = emptyList()): FriendsServer =
    FriendsServer(this, overview, blocked)

/** `POST` to [path] answers 204 (the web's `givenDone`); the bodies are in [FakeServer.received]. */
fun FakeServer.givenDone(path: String) = on("POST", path) { noContent() }

/** `FriendRequestSent` as the server writes it. */
fun requestSent(status: String, user: PublicUser): MockResponse = json(buildJsonObject {
    put("status", status)
    put("user", userJson(user))
})

// --- duels ---

/** `DuelSide` of the contract. */
data class SideData(val reductionPercent: Int?, val smokeFreeDays: Int, val checkIns: Int, val countedDays: Int) {
    fun json(): JsonObject = buildJsonObject {
        put("reductionPercent", nullable(reductionPercent))
        put("smokeFreeDays", smokeFreeDays)
        put("checkIns", checkIns)
        put("countedDays", countedDays)
    }
}

/** `Duel` of the contract; a proposal of Bob's to the user over a week (the web's `duel`). */
data class DuelData(
    val number: Int,
    val status: String = "proposed",
    val periodDays: Int = 7,
    val challenger: Boolean = false,
    val opponent: PublicUser? = BOB,
    val createdAt: String = "2026-12-01T12:00:00Z",
    val expiresAt: String = "2026-12-04T12:00:00Z",
    val startsOn: String? = null,
    val endsOn: String? = null,
    val mine: SideData? = null,
    val theirs: SideData? = null,
    val standing: String? = null,
    val outcome: String? = null,
    val xp: Int? = null,
    val provisional: Boolean = false,
) {
    val id: String get() = duelId(number)

    fun json(): JsonObject = buildJsonObject {
        put("id", id)
        put("status", status)
        put("periodDays", periodDays)
        put("challenger", challenger)
        put("opponent", opponent?.let(::userJson) ?: JsonNull)
        put("createdAt", createdAt)
        put("expiresAt", expiresAt)
        put("startsOn", nullable(startsOn))
        put("endsOn", nullable(endsOn))
        put("mine", mine?.json() ?: JsonNull)
        put("theirs", theirs?.json() ?: JsonNull)
        put("standing", nullable(standing))
        put("outcome", nullable(outcome))
        put("xp", nullable(xp))
        put("provisional", provisional)
    }
}

fun duelId(number: Int): String = "0193c000-0000-7000-8000-${number.toString().padStart(12, '0')}"

fun duel(number: Int): DuelData = DuelData(number)

/** A running duel the user challenged Bob to: 30 November to 6 December 2026, 40 % less, ahead (the web's `running`). */
fun running(number: Int): DuelData = DuelData(
    number,
    status = "active",
    challenger = true,
    startsOn = "2026-11-30",
    endsOn = "2026-12-06",
    mine = SideData(40, 1, 2, 2),
    theirs = SideData(null, 0, 1, 1),
    standing = "ahead",
    provisional = true,
)

/** `GET /duels` and `GET /friends` (the web's `givenDuels`); what the duels are can be changed. */
class DuelsServer(server: FakeServer, duels: List<DuelData>, friends: List<PublicUser>) {
    @Volatile var duels: List<DuelData> = duels
    @Volatile var friends: List<PublicUser> = friends
    @Volatile var failing: Boolean = false

    init {
        server.on("GET", "/duels") {
            if (failing) networkError() else json(buildJsonObject { put("duels", JsonArray(this@DuelsServer.duels.map { duel -> duel.json() })) })
        }
        server.on("GET", "/friends") {
            if (failing) {
                networkError()
            } else {
                json(Overview(friends = this@DuelsServer.friends.map { user -> FriendData(user, level = 1, xp = 100, checkInStreak = 1 to 1, underLimitStreak = 1 to 1, badges = emptyList()) }).json())
            }
        }
    }
}

fun FakeServer.givenDuels(duels: List<DuelData> = emptyList(), friends: List<PublicUser> = listOf(BOB, CAROL)): DuelsServer =
    DuelsServer(this, duels, friends)

/** `DuelDetail` as the server writes it: the days as `(day, mine, theirs)`. */
fun duelDetail(duel: DuelData, vararg days: Triple<Int, String?, String?>): MockResponse = json(buildJsonObject {
    put("duel", duel.json())
    putJsonArray("days") {
        days.forEach { (day, mine, theirs) ->
            add(buildJsonObject {
                put("day", day)
                put("mine", nullable(mine))
                put("theirs", nullable(theirs))
            })
        }
    }
})

// --- leagues ---

/** `LeagueEntry` of the contract; a friend without rank or standing, with figures (the web's `entry`). */
data class EntryData(
    val user: PublicUser,
    val rank: Int? = null,
    val standing: String? = null,
    val you: Boolean = false,
    val reductionPercent: Int? = null,
    val smokeFreeDays: Int? = 1,
    val checkIns: Int? = 2,
    val countedDays: Int? = 2,
) {
    fun json(): JsonObject = buildJsonObject {
        put("rank", nullable(rank))
        put("standing", nullable(standing))
        put("user", userJson(user))
        put("you", you)
        put("reductionPercent", nullable(reductionPercent))
        put("smokeFreeDays", nullable(smokeFreeDays))
        put("checkIns", nullable(checkIns))
        put("countedDays", nullable(countedDays))
    }
}

/** `LeagueAward` of the contract. */
data class AwardData(val rank: Int, val participants: Int, val xp: Int)

/** `League` of the contract. */
data class LeagueData(
    val type: String = "week",
    val period: String = "2026-W47",
    val startsOn: String = "2026-11-16",
    val endsOn: String = "2026-11-22",
    val final: Boolean = false,
    val entries: List<EntryData> = emptyList(),
    val award: AwardData? = null,
) {
    fun json(): JsonObject = buildJsonObject {
        put("type", type)
        put("period", period)
        put("startsOn", startsOn)
        put("endsOn", endsOn)
        put("final", final)
        put("entries", JsonArray(entries.map { it.json() }))
        put("award", award?.let { buildJsonObject { put("rank", it.rank); put("participants", it.participants); put("xp", it.xp) } } ?: JsonNull)
    }
}

/** The running week of leagues.test.tsx: Bob ahead, the user second with 50 %, Carol behind, Dave without a day. */
val RUNNING_LEAGUE = LeagueData(
    entries = listOf(
        EntryData(BOB, standing = "ahead"),
        EntryData(KIM, you = true, rank = 2, reductionPercent = 50),
        EntryData(CAROL, standing = "behind"),
        EntryData(DAVE, smokeFreeDays = null, checkIns = null, countedDays = null),
    ),
)

/** The final week before it: ranks, Carol over too few days for a percentage, Dave without a result. */
val FINAL_LEAGUE = LeagueData(
    period = "2026-W46",
    startsOn = "2026-11-09",
    endsOn = "2026-11-15",
    final = true,
    entries = listOf(
        EntryData(BOB, rank = 1, reductionPercent = 62, smokeFreeDays = 3, checkIns = 7, countedDays = 7),
        EntryData(KIM, you = true, rank = 2, reductionPercent = 50, smokeFreeDays = 1, checkIns = 7, countedDays = 7),
        EntryData(CAROL, rank = 3, reductionPercent = null, smokeFreeDays = 0, checkIns = 3, countedDays = 3),
        EntryData(DAVE, smokeFreeDays = null, checkIns = null, countedDays = null),
    ),
    award = AwardData(2, 3, 100),
)

/**
 * `GET /leagues` answers by the `period` asked for ([answers]: a league, or any answer), `league_not_found` for any
 * other; every query is noted in [asked] (`type=week&period=current`).
 */
class LeaguesServer(server: FakeServer, answers: Map<String, Any>) {
    @Volatile var answers: Map<String, Any> = answers
    val asked = CopyOnWriteArrayList<String>()

    init {
        server.on("GET", "/leagues") { request ->
            asked += request.query ?: ""
            val period = Regex("(?:^|&)period=([^&]*)").find(request.query ?: "")?.groupValues?.get(1) ?: ""
            when (val answer = this@LeaguesServer.answers[period]) {
                null -> problem(404, "league_not_found")
                is LeagueData -> json(answer.json())
                is MockResponse -> answer
                else -> error("Not an answer: $answer")
            }
        }
    }
}

fun FakeServer.givenLeagues(answers: Map<String, Any> = mapOf("current" to RUNNING_LEAGUE)): LeaguesServer = LeaguesServer(this, answers)

/** The value of a query parameter of a request, e.g. `type`. */
fun Received.queryParameter(name: String): String? = Regex("(?:^|&)$name=([^&]*)").find(query ?: "")?.groupValues?.get(1)

/** `XpLeague` as the server writes it; entries as (rank, user, you, xp). */
fun xpLeague(vararg entries: XpRow): MockResponse = json(buildJsonObject {
    put("period", "2026-W47")
    put("startsOn", "2026-11-16")
    put("endsOn", "2026-11-22")
    putJsonArray("entries") {
        entries.forEach { row ->
            add(buildJsonObject {
                put("rank", row.rank)
                put("user", userJson(row.user))
                put("you", row.you)
                put("xp", row.xp)
            })
        }
    }
})

data class XpRow(val rank: Int, val user: PublicUser, val you: Boolean, val xp: Int)

// --- the app and its screens ---

/**
 * Somebody with a plan ([me]) is signed in and the app has started at [Route.Home]. Nothing of the dashboard is asked:
 * the tests of slice 3 never make it.
 */
suspend fun Device.signedIn(me: Me = member()): AppModel {
    givenSomebodyIsSignedIn(me)
    val app = app()
    app.start().join()
    assertEquals(Route.Home, app.route.value)

    return app
}

/** The friends screen of [app], started (its lists loaded, a waiting invite answered). */
suspend fun Device.friendsOf(app: AppModel): FriendsModel = app.friends(scope).also { it.start().join() }

/** The duels screen of [app], started. */
suspend fun Device.duelsOf(app: AppModel): DuelsModel = app.duels(scope).also { it.start().join() }

/** The leagues screen of [app], started. */
suspend fun Device.leaguesOf(app: AppModel): LeaguesModel = app.leagues(scope).also { it.start().join() }

/**
 * Logs [me] in through the login screen of [app] (the web's typing of address and password and "Log in"); `GET /me`
 * must answer [me] already.
 */
suspend fun Device.logIn(app: AppModel, me: Me) {
    server.on("POST", "/auth/login") { sessionAnswer(tokenFor(me.id), "refresh-1") }
    val login = LoginModel(services, app, scope)
    login.setEmail("anna@example.org")
    login.setPassword("correct horse battery")
    login.submit().join()
}

/** Every body of `POST` [path], as JSON. */
fun FakeServer.bodies(path: String): List<JsonElement?> = requests("POST", path).map { it.json }

/** `{"userId": …}` of [user]: what every request about another user sends (HLD §4.7). */
fun userReference(user: PublicUser): JsonElement = parse("""{"userId":"${user.userId}"}""")

/** `{"duelId": …}` (HLD §4.8). */
fun duelReference(number: Int): JsonElement = parse("""{"duelId":"${duelId(number)}"}""")

// --- words ---

/**
 * The words the UI would show for [text] in [language], from :app's strings.xml (the plural rule of English and German:
 * `one` for 1), with the arguments of slice 3 written as the UI must write them: [DayAndMonth] "30 November" /
 * "30. November", [DayMonthAndYear] "22 November 2026" / "22. November 2026", [Amount] "1,250" / "1.250", [Ordinal]
 * by the ordinal rules of the language ("2nd" / "2.").
 */
fun wordsOf(text: Text?, language: String = "en"): String? {
    if (text == null) return null
    val xml = AndroidStrings.of(language)
    val locale = if (language == "de") Locale.GERMAN else Locale.UK

    fun argument(value: Any): Any = when (value) {
        is Text -> wordsOf(value, language)!!
        is DayAndMonth -> LocalDate.parse(value.date).format(DateTimeFormatter.ofPattern(if (language == "de") "d. MMMM" else "d MMMM", locale))
        is DayMonthAndYear -> LocalDate.parse(value.date).format(DateTimeFormatter.ofPattern(if (language == "de") "d. MMMM yyyy" else "d MMMM yyyy", locale))
        is Amount -> NumberFormat.getIntegerInstance(locale).format(value.value)
        is Ordinal -> wordsOf(Text.Str(ordinalKey(value.rank, language), listOf(value.rank)), language)!!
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

/** The ordinal rule of CLDR for English (German has `other` only): what `PluralRules` of type ORDINAL answers. */
private fun ordinalKey(rank: Int, language: String): StringKey {
    if (language != "en") return StringKey.LeaguesOrdinalOther
    val ten = rank % 10
    val hundred = rank % 100

    return when {
        ten == 1 && hundred != 11 -> StringKey.LeaguesOrdinalOne
        ten == 2 && hundred != 12 -> StringKey.LeaguesOrdinalTwo
        ten == 3 && hundred != 13 -> StringKey.LeaguesOrdinalFew
        else -> StringKey.LeaguesOrdinalOther
    }
}

// --- what a state holds ---

/**
 * Every value a state holds, with its path (`running[0].own.args[0]`): the fields of the data classes of the screens
 * (by Java reflection, no kotlin-reflect), lists, sets, maps, and the arguments of texts, down to the plain values
 * (numbers, strings, booleans, enums). For the privacy tests: what is not in here is not held.
 */
fun leavesOf(value: Any?, path: String = "state"): List<Pair<String, Any?>> = when {
    value == null -> listOf(path to null)
    value is Iterable<*> -> value.flatMapIndexed { index, item -> leavesOf(item, "$path[$index]") }
    value is Map<*, *> -> value.entries.flatMap { (key, item) -> leavesOf(key, "$path.key") + leavesOf(item, "$path[$key]") }
    value is Number || value is String || value is Boolean || value is Char || value is Enum<*> -> listOf(path to value)
    value.javaClass.name.startsWith("org.smokedetector.") -> {
        var type: Class<*>? = value.javaClass
        val fields = mutableListOf<java.lang.reflect.Field>()
        while (type != null && type != Any::class.java) {
            fields += type.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            type = type.superclass
        }
        if (fields.isEmpty()) listOf(path to value) else fields.flatMap { field ->
            field.isAccessible = true
            leavesOf(field.get(value), "$path.${field.name}")
        }
    }
    else -> listOf(path to value)
}

/** The leaves of [value] that are the number [number] (an `Int`, or a `Long`), with their paths. */
fun numbersIn(value: Any?, number: Int): List<String> =
    leavesOf(value).filter { (_, leaf) -> (leaf is Int && leaf == number) || (leaf is Long && leaf == number.toLong()) }.map { it.first }

/** Whether [number] stands in [text] as a number of its own (not as a part of a longer one). */
fun mentions(text: String, number: Int): Boolean = Regex("(?<![0-9])$number(?![0-9])").containsMatchIn(text)
