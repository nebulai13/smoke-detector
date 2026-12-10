package org.smokedetector.screens

import kotlinx.serialization.Serializable

// Slice 3: the shapes of `api/openapi.yaml` the friends, duels and leagues screens work with (`/me/invite`, `/friends…`,
// `/friends/nudge`, `/friends/block`, `/friends/unblock`, `/friends/blocked`, `/duels…`, `/leagues`, `/leagues/xp`).
// `PublicUser` and `Streak` are slice 2's (DashboardContract.kt). Members a later version of the server adds are ignored
// when an answer is read (`contractJson`). Values the contract says may grow (statuses, badge keys, levels) are kept as
// the server wrote them, and the screens leave out what this version does not know.
//
// These are what the server SENDS. What a screen model keeps in its state is less (FriendsState, DuelsState,
// LeaguesState): a time of anything, a running duel's figures of the friend and a running league's rank or percentage
// of a friend never reach a state, even when an answer holds them.

/** `Invite` of the contract: the user's own code and the link the server built (`<app>/invite#<code>`). */
@Serializable
public data class Invite(val code: String, val url: String)

/**
 * `Friend` of the contract (FR-FRND-03). [badges] are `BadgeKey`s and [healthMilestones] `HealthMilestoneKey`s as the
 * server wrote them (a later version may add keys). [since] is never shown (HLD §6.2 "Not built yet").
 */
@Serializable
public data class Friend(
    val user: PublicUser,
    val since: String,
    val level: Int,
    val xp: Int,
    val checkInStreak: Streak,
    val underLimitStreak: Streak,
    val badges: List<String>,
    val healthMilestones: List<String>,
)

/** `FriendRequest` of the contract. */
@Serializable
public data class FriendRequest(val user: PublicUser, val requestedAt: String)

/** `FriendOverview` of the contract (`GET /friends`). */
@Serializable
public data class FriendOverview(val friends: List<Friend>, val incoming: List<FriendRequest>, val outgoing: List<FriendRequest>)

/** One entry of `BlockedUserList`. */
@Serializable
public data class BlockedUser(val user: PublicUser, val blockedAt: String)

/** `BlockedUserList` of the contract (`GET /friends/blocked`). */
@Serializable
public data class BlockedUserList(val blocked: List<BlockedUser>)

/** `FriendRequestRequest` of the contract (`POST /friends/requests`). */
@Serializable
public data class FriendRequestRequest(val code: String)

/** `FriendRequestSent` of the contract: [status] `pending` or `accepted`. */
@Serializable
public data class FriendRequestSent(val status: String, val user: PublicUser)

/** `UserReference` of the contract: the other user, named in the body and never in a URL (HLD §4.7). */
@Serializable
public data class UserReference(val userId: String)

/** `DuelReference` of the contract: the duel, named in the body and never in a URL (HLD §4.8). */
@Serializable
public data class DuelReference(val duelId: String)

/** `DuelProposal` of the contract (`POST /duels`): [periodDays] 7, 30, 90 or 180. */
@Serializable
public data class DuelProposal(val opponentId: String, val periodDays: Int)

/** `DuelSide` of the contract. [reductionPercent] is `null` for the opponent while the duel runs. */
@Serializable
public data class DuelSide(val reductionPercent: Int?, val smokeFreeDays: Int, val checkIns: Int, val countedDays: Int)

/**
 * `Duel` of the contract. [status] (`DuelStatus`), [standing] (`Standing`) and [outcome] are kept as the server wrote
 * them. [opponent] and [theirs] are `null` when the two are not friends any more or the account is gone.
 */
@Serializable
public data class Duel(
    val id: String,
    val status: String,
    val periodDays: Int,
    val challenger: Boolean,
    val opponent: PublicUser?,
    val createdAt: String,
    val expiresAt: String,
    val startsOn: String?,
    val endsOn: String?,
    val mine: DuelSide?,
    val theirs: DuelSide?,
    val standing: String?,
    val outcome: String?,
    val xp: Int?,
    val provisional: Boolean,
)

/** `DuelList` of the contract (`GET /duels`), newest first. */
@Serializable
public data class DuelList(val duels: List<Duel>)

/** One day of `DuelDetail`: [mine] and [theirs] are `DuelDayLevel`s, `null` while the day does not count (yet). */
@Serializable
public data class DuelDay(val day: Int, val mine: String?, val theirs: String?)

/** `DuelDetail` of the contract (`POST /duels/show`). */
@Serializable
public data class DuelDetail(val duel: Duel, val days: List<DuelDay>)

/**
 * `LeagueEntry` of the contract. While the league is not final the server sends no [rank] and no [reductionPercent] of a
 * friend; the leagues model shows none even if one came.
 */
@Serializable
public data class LeagueEntry(
    val rank: Int?,
    val standing: String?,
    val user: PublicUser,
    val you: Boolean,
    val reductionPercent: Int?,
    val smokeFreeDays: Int?,
    val checkIns: Int?,
    val countedDays: Int?,
)

/** `LeagueAward` of the contract: the user's stored rank among [participants], and the XP it gave. */
@Serializable
public data class LeagueAward(val rank: Int, val participants: Int, val xp: Int)

/** `League` of the contract (`GET /leagues`). */
@Serializable
public data class League(
    val type: String,
    val period: String,
    val startsOn: String,
    val endsOn: String,
    val final: Boolean,
    val entries: List<LeagueEntry>,
    val award: LeagueAward?,
)

/** One entry of `XpLeague`. */
@Serializable
public data class XpEntry(val rank: Int, val user: PublicUser, val you: Boolean, val xp: Int)

/** `XpLeague` of the contract (`GET /leagues/xp`): the XP of the user's current ISO week. */
@Serializable
public data class XpLeague(val period: String, val startsOn: String, val endsOn: String, val entries: List<XpEntry>)
