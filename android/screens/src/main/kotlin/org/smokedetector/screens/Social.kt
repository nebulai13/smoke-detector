package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.api.ApiProblem
import java.net.URLDecoder
import java.text.Collator
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.Locale

// Slice 3: what the friends, duels and leagues screens share (SRS FR-FRND-01 to 04, FR-COMP-01 to 09, FR-GAME-09,
// FR-SOC-03; HLD §4.7 to §4.9, §6.2 "The main menu", "The friends screen", "The invite link", "The duels screen",
// "The leagues screen"). What the three models share is at the end of this file.

/**
 * A [Text] argument for a whole number the UI writes with the grouping of the language it speaks: "1,250" in English,
 * "1.250" in German (the web's `{{xp, number}}`). Used for XP, which pass a thousand; the counts inside sentences are
 * `%d` (android/README.md, slice 2: "Numbers inside sentences").
 */
public data class Amount(val value: Int)

/**
 * A [Text] argument for a local day (`YYYY-MM-DD`) with its year: "22 November 2026" in English (the British order),
 * "22. November 2026" in German, in UTC (the web's `dayMonthAndYear`). Never the device's clock or zone. The day without
 * the year is slice 2's [DayAndMonth].
 */
public data class DayMonthAndYear(val date: String)

/**
 * A [Text] argument for a rank said as an ordinal ("2nd", "2."). The UI picks the words by the ordinal plural rules of
 * the language it speaks (`android.icu.text.PluralRules.forLocale(locale, PluralType.ORDINAL)`, API 24):
 * [StringKey.LeaguesOrdinalOne] for `one`, [StringKey.LeaguesOrdinalTwo] for `two`, [StringKey.LeaguesOrdinalFew] for
 * `few`, [StringKey.LeaguesOrdinalOther] otherwise, each with [rank] (the web's `ordinal` in `screens/leagues/words.ts`).
 * English: 1st, 2nd, 3rd, 4th, 11th, 12th, 13th, 21st, 22nd; German has only `other`: "2.".
 */
public data class Ordinal(val rank: Int)

/**
 * The five entries of the main menu of the signed-in app (HLD §6.2 "The main menu", `nav.*`), in their order: "Today"
 * (the dashboard), "Friends", "Duels", "Leagues", "More". [words] is the entry's name; [route] the screen it opens.
 * The menu's own name is [StringKey.NavLabel] ("Main"). The onboarding has no menu.
 */
public enum class MainTab(public val route: Route, public val words: StringKey) {
    Today(Route.Home, StringKey.NavToday),
    Friends(Route.Friends, StringKey.NavFriends),
    Duels(Route.Duels, StringKey.NavDuels),
    Leagues(Route.Leagues, StringKey.NavLeagues),
    More(Route.More, StringKey.NavMore),
}

/**
 * An invite link that was opened (FR-FRND-01, HLD §6.2 "The invite link"), held in memory by [AppModel] (never on the
 * device's storage) until the friends screen sends it, once. [code] is `null` for a link whose code cannot be sent
 * ("This invite link is not complete…", [StringKey.FriendsLinkBroken]).
 */
public data class HeldInvite(val code: String?) {
    /** Whether a code is held, never the code (NFR-06). */
    override fun toString(): String = "HeldInvite(code=${code != null})"
}

/**
 * The badges this version has words for (`BadgeKey` of the contract, in its order: the order a friend's card shows
 * them in, whatever order the server sends). A key the server sends that is not here is left out (FR-FRND-03).
 */
public enum class BadgeKey(public val wire: String, public val words: StringKey) {
    FirstCheckIn("first_check_in", StringKey.BadgeFirstCheckIn),
    FirstSmokeFreeDay("first_smoke_free_day", StringKey.BadgeFirstSmokeFreeDay),
    CheckInStreak7("check_in_streak_7", StringKey.BadgeCheckInStreak7),
    CheckInStreak30("check_in_streak_30", StringKey.BadgeCheckInStreak30),
    CheckInStreak100("check_in_streak_100", StringKey.BadgeCheckInStreak100),
    CheckInStreak365("check_in_streak_365", StringKey.BadgeCheckInStreak365),
    UnderLimitStreak7("under_limit_streak_7", StringKey.BadgeUnderLimitStreak7),
    UnderLimitStreak30("under_limit_streak_30", StringKey.BadgeUnderLimitStreak30),
    LimitHalved("limit_halved", StringKey.BadgeLimitHalved),
    TargetReached("target_reached", StringKey.BadgeTargetReached),
    FirstDuelWon("first_duel_won", StringKey.BadgeFirstDuelWon),
    FiveDuelsWon("five_duels_won", StringKey.BadgeFiveDuelsWon),
    LeagueChampionWeek("league_champion_week", StringKey.BadgeLeagueChampionWeek),
    LeagueChampionMonth("league_champion_month", StringKey.BadgeLeagueChampionMonth),
    LeagueChampionQuarter("league_champion_quarter", StringKey.BadgeLeagueChampionQuarter),
    LeagueChampionHalfYear("league_champion_half_year", StringKey.BadgeLeagueChampionHalfYear),
    Cheerleader("cheerleader", StringKey.BadgeCheerleader),
}

/**
 * The health milestones this version knows (`HealthMilestoneKey`, in its order). Of a friend only the time is said
 * ([time], "2 weeks"), never what it means for the body (FR-GAME-09, LEG-04). A key not here is left out.
 */
public enum class HealthMilestoneKey(public val wire: String, public val time: StringKey) {
    HeartRate("heart_rate", StringKey.MilestoneTimeHeartRate),
    CarbonMonoxide("carbon_monoxide", StringKey.MilestoneTimeCarbonMonoxide),
    Circulation("circulation", StringKey.MilestoneTimeCirculation),
    Breathing("breathing", StringKey.MilestoneTimeBreathing),
    HeartDiseaseHalved("heart_disease_halved", StringKey.MilestoneTimeHeartDiseaseHalved),
    Stroke("stroke", StringKey.MilestoneTimeStroke),
    LungCancerHalved("lung_cancer_halved", StringKey.MilestoneTimeLungCancerHalved),
    HeartDiseaseGone("heart_disease_gone", StringKey.MilestoneTimeHeartDiseaseGone),
}

// --- what the three models share (internal) ---

/** A job that is done already: what an action returns when it does nothing (the screen is busy, or gone). */
internal fun doneJob(): Job = Job().apply { complete() }

/**
 * Runs a request of a screen. Its failure is [Result.failure]; `null` for a `CancellationException` that is not this
 * coroutine's own (the core dropped the answer: nothing happened). One of the coroutine's own is passed on.
 */
internal suspend inline fun <T> attempt(block: () -> T): Result<T>? = try {
    Result.success(block())
} catch (e: CancellationException) {
    if (!currentCoroutineContext().isActive) throw e
    null
} catch (e: Exception) {
    Result.failure(e)
}

/** An answer of the contract, read as [serializer]; an empty one or one that cannot be read is `unexpected_response`. */
internal fun <T> JsonElement?.decodeAs(serializer: KSerializer<T>): T {
    val element = this ?: throw ApiProblem(200, "unexpected_response", "Unexpected response")

    return contractJson.decodeFromJsonElement(serializer, element)
}

/** `{"userId": …}`: the other user, named in the body (HLD §4.7). */
internal fun userBody(userId: String): JsonElement = buildJsonObject { put("userId", userId) }

/** `{"duelId": …}`: the duel, named in the body (HLD §4.8). */
internal fun duelBody(duelId: String): JsonElement = buildJsonObject { put("duelId", duelId) }

/** Whether [error] is a problem of the contract of this [type]. */
internal fun isProblem(error: Throwable, type: String): Boolean = error is ApiProblem && error.type == type

/**
 * Orders by a name, without regard to capitals or accents (as the server sorts the friends; the web's `localeCompare`
 * with `sensitivity: 'base'`). Stable: equal names keep their order.
 */
internal fun <T> List<T>.sortedByName(name: (T) -> String): List<T> {
    val collator = Collator.getInstance(Locale.ROOT).apply { strength = Collator.PRIMARY }

    return sortedWith { a, b -> collator.compare(name(a), name(b)) }
}

/**
 * The ends of a period for "from … to …" (the web's `periodEnds`): the end with its year; the start without it when the
 * year is the same, with it otherwise ("28 December 2026 to 3 January 2027"). `null` for a date that cannot be read.
 */
internal fun periodEnds(startsOn: String, endsOn: String): Pair<Any, Any>? {
    val start = localDate(startsOn) ?: return null
    val end = localDate(endsOn) ?: return null

    return (if (start.year == end.year) DayAndMonth(startsOn) else DayMonthAndYear(startsOn)) to DayMonthAndYear(endsOn)
}

/** A local day `YYYY-MM-DD`, `null` when [text] is not one. */
internal fun localDate(text: String): LocalDate? = try {
    if (Regex("""\d{4}-\d{2}-\d{2}""").matches(text)) LocalDate.parse(text) else null
} catch (_: DateTimeParseException) {
    null
}

/** The local day of the moment [instant] (`2026-12-04T23:30:00Z`) in [timeZone]; a zone this JVM does not know is UTC. */
internal fun localDayAt(instant: String, timeZone: String): String? {
    val moment = try {
        OffsetDateTime.parse(instant).toInstant()
    } catch (_: DateTimeParseException) {
        return null
    }
    val zone = try {
        ZoneId.of(timeZone)
    } catch (_: Exception) {
        ZoneOffset.UTC
    }

    return moment.atZone(zone).toLocalDate().toString()
}

// The invite code of a friend (FR-FRND-01; HLD §4.7; the web's `app/invite.ts`): ten characters out of
// `23456789ABCDEFGHJKLMNPQRSTUVWXYZ`.

/** Every kind of space and dash (hyphen, non-breaking hyphen, en and em dash, minus sign, …). */
private val spacesAndDashes = Regex("""[\s\p{Z}\p{Pd}\u00AD\u2212]""")

/** The code as the app sends it: without spaces and dashes of any kind, in capitals. */
internal fun normalizeCode(typed: String): String = typed.replace(spacesAndDashes, "").uppercase(Locale.ROOT)

/** What is wrong with a normalized code: [StringKey.FriendsCodeRequired], …; `null` when it can be sent. */
internal fun codeProblem(code: String): StringKey? = when {
    code.isEmpty() -> StringKey.FriendsCodeRequired
    !Regex("[A-Z0-9]{10}").matches(code) -> StringKey.FriendsCodeFormat
    code.any { it in "01IO" } -> StringKey.FriendsCodeAmbiguous
    else -> null
}

/** What the user typed or pasted: a whole invite link counts as its code (the part after `#`), normalized. */
internal fun codeOfField(typed: String): String {
    val text = typed.trim()
    val part = if ('#' in text) decodedOrNull(text.substringAfter('#')) ?: text.substringAfter('#') else text

    return normalizeCode(part)
}

/** The code of an invite link (`…/invite#K7M2QX9RTB`), `null` when it holds none that can be sent. */
internal fun codeOfLink(link: String): String? {
    if ('#' !in link) return null
    val text = decodedOrNull(link.substringAfter('#')) ?: return null
    val code = normalizeCode(text)

    return code.takeIf { codeProblem(it) == null }
}

/** `%`-escapes decoded as UTF-8 (a `+` stays a `+`); `null` when they are broken. */
private fun decodedOrNull(text: String): String? = try {
    URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8)
} catch (_: IllegalArgumentException) {
    null
}
