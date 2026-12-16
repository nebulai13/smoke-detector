package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.NetworkError

// What went wrong, in the words of the app (FR-I18N-01), ported from the web's `app/problems.ts`: the one place that
// turns a failure of a request into a text. Decided by the status, the `type` and the `code` of a field, never by the
// server's `title`, `message` or `detail` (English, for developers, and possibly telling more than a user should read).

/** The words for a failure: [message] for the alert of the screen (`null` when the fields say it all), [fields] per field. */
internal class Explained(val message: Text?, val fields: Map<String, Text>)

internal fun words(key: StringKey, vararg args: Any): Text = Text.Str(key, args.toList())

/** Whole minutes to wait, rounded up, at least one. */
internal fun minutesToWait(retryAfterSeconds: Long): Int = maxOf(1L, (retryAfterSeconds + 59) / 60).toInt()

/**
 * The longest wait the limits of one device can ask for (the contract's note "Login limits"): 15 minutes. A longer
 * `Retry-After` on a login comes from the limit per address over all devices: the address is locked for everybody.
 */
internal const val DEVICE_LIMIT_SECONDS: Long = 15 * 60

/** Whether a refused login means "this address is locked for everybody for now" (see [DEVICE_LIMIT_SECONDS]). */
internal fun isAddressLocked(error: Throwable): Boolean =
    error is ApiProblem && error.status == 429 && (error.retryAfterSeconds ?: 0) > DEVICE_LIMIT_SECONDS

/** The words of the app for a field error of the contract, by the field and its `code`. */
internal fun fieldWords(field: String, code: String): Text = words(
    when (field) {
        "email" -> when (code) {
            "required" -> StringKey.FieldEmailRequired
            "invalid_format" -> StringKey.FieldEmailInvalidFormat
            "too_long" -> StringKey.FieldEmailTooLong
            else -> StringKey.FieldOther
        }
        "displayName" -> when (code) {
            "required" -> StringKey.FieldDisplayNameRequired
            "too_short" -> StringKey.FieldDisplayNameTooShort
            "too_long" -> StringKey.FieldDisplayNameTooLong
            "invalid_format" -> StringKey.FieldDisplayNameInvalidFormat
            else -> StringKey.FieldOther
        }
        "password" -> when (code) {
            "required" -> StringKey.FieldPasswordRequired
            "too_short" -> StringKey.FieldPasswordTooShort
            "too_long" -> StringKey.FieldPasswordTooLong
            "invalid_format" -> StringKey.FieldPasswordInvalidFormat
            else -> StringKey.FieldOther
        }
        "startingBaseline" -> when (code) {
            "required" -> StringKey.FieldStartingBaselineRequired
            "wrong_type", "out_of_range" -> StringKey.FieldStartingBaselineOutOfRange
            "baseline_already_set" -> StringKey.FieldStartingBaselineAlreadySet
            else -> StringKey.FieldOther
        }
        "target" -> when (code) {
            "required" -> StringKey.FieldTargetRequired
            "wrong_type" -> StringKey.FieldTargetWrongType
            "out_of_range", "must_be_below_baseline" -> StringKey.FieldTargetMustBeBelowBaseline
            "goal_target_mismatch" -> StringKey.FieldTargetGoalTargetMismatch
            else -> StringKey.FieldOther
        }
        else -> StringKey.FieldOther
    },
)

/**
 * The words for a failure of a request (the web's `explain`). [fields] names the fields the screen shows: a field error
 * of the server on any other field is said in the alert instead, in general words. Anything that is not a failure of a
 * request (the device storage, a bug) is "something unexpected".
 */
internal fun explain(error: Throwable, fields: Set<String> = emptySet()): Explained {
    if (error is NetworkError) return Explained(words(StringKey.ProblemNoConnection), emptyMap())
    if (error !is ApiProblem) return Explained(words(StringKey.ProblemUnexpected), emptyMap())
    if (error.status == 429 || error.type == "rate_limited") {
        val wait = error.retryAfterSeconds
        val message = if (wait == null) words(StringKey.ProblemRateLimitedLater) else Text.Plural(PluralKey.ProblemRateLimited, minutesToWait(wait))
        return Explained(message, emptyMap())
    }
    if (error.type == "invalid_credentials") return Explained(words(StringKey.ProblemInvalidCredentials), emptyMap())
    if (error.status >= 500) return Explained(words(StringKey.ProblemServer), emptyMap())
    val errors = error.errors.orEmpty()
    if (error.status == 422 && errors.isNotEmpty()) {
        val shown = LinkedHashMap<String, Text>()
        var elsewhere = false
        for (fieldError in errors) {
            if (fieldError.field in fields) {
                shown.putIfAbsent(fieldError.field, fieldWords(fieldError.field, fieldError.code))
            } else {
                elsewhere = true
            }
        }
        return Explained(words(if (elsewhere) StringKey.ProblemUnexpected else StringKey.ProblemCheckFields), shown)
    }

    return Explained(words(StringKey.ProblemUnexpected), emptyMap())
}

/**
 * Runs a request of a screen and hands its failure to [onFailure]. A `CancellationException` is passed on when the
 * screen's scope is cancelled (the screen is gone), and otherwise taken as "nothing happened": the core throws one for a
 * login whose answer came too late and was dropped (the session then says what holds).
 */
internal suspend inline fun <T> request(onFailure: (Throwable) -> Unit, block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    if (!currentCoroutineContext().isActive) throw e
    null
} catch (e: Exception) {
    onFailure(e)
    null
}

/** Reads answers of the contract; members a later version of the server adds are ignored. */
internal val contractJson: Json = Json { ignoreUnknownKeys = true }

/**
 * A text that is a whole number written with digits only (no sign, no point, no spaces inside), `null` otherwise. One too
 * large for a [Long] is [Long.MAX_VALUE]: it is a whole number all the same, just an absurd one (the web says "more than
 * you smoke now" for such a target, not "not a whole number").
 */
internal fun wholeNumber(text: String): Long? = text.trim()
    .takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
    ?.let { it.toLongOrNull() ?: Long.MAX_VALUE }

// --- slice 3: the words of the friends, duels and leagues screens (the web's `explainFriends`, `explainNudge`,
// `explainDuels`, `explainLeagues`, `isStaleFriends`, `isStaleDuels`) ---

/** A failure of a request of the friends screen: its own problem types, [explain] for everything else. */
internal fun explainFriends(error: Throwable, name: String = ""): Text {
    if (error is ApiProblem) {
        when (error.type) {
            "invite_not_found" -> return words(StringKey.FriendsProblemInviteNotFound)
            "own_invite" -> return words(StringKey.FriendsProblemOwnInvite)
            "already_friends" -> return words(StringKey.FriendsProblemAlreadyFriends)
            "friend_limit_reached" -> return words(StringKey.FriendsProblemLimit)
            "friend_not_found" -> return words(StringKey.FriendsProblemFriendGone, name)
            "friend_request_not_found" -> return words(StringKey.FriendsProblemRequestGone)
            "block_not_found" -> return words(StringKey.FriendsProblemBlockGone, name)
        }
    }

    return explain(error).message ?: words(StringKey.ProblemUnexpected)
}

/** The lists of the friends screen are out of date: somebody else changed them. */
internal fun isStaleFriends(error: Throwable): Boolean =
    error is ApiProblem && error.type in setOf("friend_not_found", "friend_request_not_found", "block_not_found")

/** A nudge that was not taken: a 429 is the daily limit of reactions and nudges (FR-SOC-04), not a wait in minutes. */
internal fun explainNudge(error: Throwable, name: String): Text =
    if (error is ApiProblem && error.status == 429) words(StringKey.SocialLimit) else explainFriends(error, name)

/** A failure of a request of the duels screen: its own problem types, [explain] for everything else. */
internal fun explainDuels(error: Throwable): Text {
    if (error is ApiProblem) {
        when (error.type) {
            "duel_exists" -> return words(StringKey.DuelsProblemExists)
            "duel_limit_reached" -> return words(StringKey.DuelsProblemLimit)
            "friend_not_found" -> return words(StringKey.DuelsProblemNotFriends)
            "duel_not_open" -> return words(StringKey.DuelsProblemNotOpen)
            "duel_not_found" -> return words(StringKey.DuelsProblemNotFound)
            "plan_required" -> return words(StringKey.DuelsProblemPlanRequired)
        }
    }

    return explain(error).message ?: words(StringKey.ProblemUnexpected)
}

/** The lists of the duels screen are out of date. */
internal fun isStaleDuels(error: Throwable): Boolean =
    error is ApiProblem && error.type in setOf("duel_exists", "duel_limit_reached", "friend_not_found", "duel_not_open", "duel_not_found")

/** A league that could not be loaded: `plan_required` in words of its own (`league_not_found` is no failure). */
internal fun explainLeagues(error: Throwable): Text =
    if (error is ApiProblem && error.type == "plan_required") {
        words(StringKey.LeaguesProblemPlanRequired)
    } else {
        explain(error).message ?: words(StringKey.ProblemUnexpected)
    }
