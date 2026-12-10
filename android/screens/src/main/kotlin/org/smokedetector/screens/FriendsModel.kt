package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

// Slice 3: the friends screen (SRS FR-FRND-01 to FR-FRND-04, FR-FRND-03 with FR-GAME-09, FR-SOC-03, FR-SOC-04; HLD §4.7,
// §6.2 "The friends screen", "The invite link"; the web's `app/useFriends.ts`, `app/invite.ts`,
// `screens/FriendsScreen.tsx` and `screens/friends/*`). Declarations only: not built yet.

/**
 * A friend's card: what friends see of each other (FR-FRND-03), and nothing more. No count, limit or baseline (the
 * contract has none), no time of anything (not "since", not when a badge was earned), no longest streak (not shown yet).
 *
 * @property name the display name. The buttons' spoken names are the UI's, from it: [StringKey.FriendsNudgeName],
 *   [StringKey.FriendsRemoveName], [StringKey.FriendsBlockName] (the button shows the verb alone).
 * @property level [StringKey.FriendsLevel] ("Level 4").
 * @property xp [StringKey.FriendsXp] with an [Amount] ("1,250 XP").
 * @property checkInStreak [PluralKey.FriendsCheckInStreak] with the current streak.
 * @property underLimitStreak [PluralKey.FriendsUnderLimitStreak] with the current streak.
 * @property badgeCount [PluralKey.FriendsBadges] with the number of [badges] (what is shown, so number and list agree).
 * @property badges the names ([BadgeKey.words]) of the badges the friend holds, each once, in the order of [BadgeKey]
 *   whatever order they arrive in (an order of arrival could say which came first); keys this version does not know are
 *   left out. Empty: the UI shows no list (its name is [StringKey.FriendsBadgesOf]).
 * @property milestones the time ([HealthMilestoneKey.time], "2 weeks") of each health milestone the friend lets friends
 *   see, each once, in the order of [HealthMilestoneKey], unknown keys left out. Empty: nothing at all is said about
 *   milestones (the screen cannot tell "none reached" from "kept private", FR-GAME-09).
 * @property nudged `null` while "Nudge" is offered; after a nudge of this visit [StringKey.FriendsNudged] ("Nudge sent to
 *   <name>. …", never that it arrived), after `already_nudged` [StringKey.FriendsAlreadyNudged]. Held for this visit of
 *   the screen only: loaded anew, the nudge is offered again.
 */
public data class FriendCard(
    val userId: String,
    val name: String,
    val avatar: String,
    val level: Text,
    val xp: Text,
    val checkInStreak: Text,
    val underLimitStreak: Text,
    val badgeCount: Text,
    val badges: List<Text>,
    val milestones: List<Text>,
    val nudged: Text?,
)

/**
 * Somebody of the other lists, of whom the user sees the name and the avatar only.
 *
 * @property line [StringKey.FriendsIncoming] ("<name> wants to be your friend.") for a request to the user,
 *   [StringKey.FriendsOutgoing] ("Waiting for <name>.") for the user's own; `null` for a block (the name alone).
 */
public data class PersonLine(val userId: String, val name: String, val avatar: String, val line: Text?)

/**
 * The user's own invite (FR-FRND-01): [code] to read out or type, [link] the link the server built, which the UI copies
 * ([StringKey.FriendsCopy]; "Copied." [StringKey.FriendsCopied] where the system does not confirm it itself) or hands
 * to the share sheet of the system ([StringKey.FriendsShare]). Nothing of the link is worked out by the app.
 */
public data class InviteView(val code: String, val link: String)

/** The change on its way (its button busy, every other action disabled): one at a time for the whole screen. */
public sealed interface FriendsAction {
    /** "Try again" after a load error. */
    public data object Load : FriendsAction

    /** The code of the field (or of an invite link) is being sent. */
    public data object Send : FriendsAction

    /** A new invite code. */
    public data object Renew : FriendsAction

    public data class Accept(val userId: String) : FriendsAction

    public data class Decline(val userId: String) : FriendsAction

    public data class Withdraw(val userId: String) : FriendsAction

    public data class Remove(val userId: String) : FriendsAction

    public data class Block(val userId: String) : FriendsAction

    public data class Unblock(val userId: String) : FriendsAction

    public data class Nudge(val userId: String) : FriendsAction
}

/**
 * What a question of the friends screen is about. [Invite]: a friend request with the code of an invite link the app was
 * opened with (decided for the native apps: any app or web page can fire the app's link, so a request from a link is
 * never sent without the user's yes; a code the user typed or pasted and sent needs no question).
 */
public enum class FriendsQuestionKind { Remove, Block, Renew, Invite }

/**
 * A question before a change (a modal dialog in the UI; the safe answer has the focus, the back button is the safe
 * answer, [FriendsModel.keep]). [userId] is the person it is about, `null` for [FriendsQuestionKind.Renew] and
 * [FriendsQuestionKind.Invite]. [code] is the invite code a link brought ([FriendsQuestionKind.Invite] only, shown with
 * the question), `null` otherwise.
 *
 * Remove: [title] [StringKey.FriendsRemoveQuestion], [text] [StringKey.FriendsRemoveText], [safe]
 * [StringKey.FriendsRemoveKeep], [act] [StringKey.FriendsRemove]. Block: [StringKey.FriendsBlockQuestion],
 * [StringKey.FriendsBlockText], [StringKey.FriendsBlockKeep], [StringKey.FriendsBlock]. Renew:
 * [StringKey.FriendsRenewQuestion], [StringKey.FriendsRenewText], [StringKey.FriendsRenewKeep], [StringKey.FriendsRenew].
 * Invite: [StringKey.FriendsConfirmInvite] ("Send a friend request with this invite code?"), no [text], [safe]
 * [StringKey.FriendsInviteDismiss], [act] [StringKey.FriendsSend]. [FriendsModel.confirm] sends it as "Send the request"
 * with the field does; [FriendsModel.keep] drops the invite (nothing is sent, the field is left as it was).
 */
public data class FriendsQuestion(
    val kind: FriendsQuestionKind,
    val userId: String?,
    val title: Text,
    val text: Text?,
    val safe: Text,
    val act: Text,
    val code: String? = null,
)

/**
 * The friends screen's state. Static words (the title, the headings of the lists, the labels of the field and of the
 * buttons, the sentence under "Blocked") are the UI's.
 *
 * @property loaded the lists have been loaded once in this visit: the UI shows them (each list of [incoming],
 *   [outgoing], [blocked] only when it has somebody in it). While neither [loaded] nor [loadError]: "Loading".
 * @property loadError the last load failed (the words of the problem; the UI shows it with "Try again",
 *   [FriendsModel.retry]); `null` after a load that succeeded.
 * @property friends by name, without regard to capitals (as the server sorts them; an accepted friend is put in place).
 * @property noFriends [StringKey.FriendsNone] when [loaded] and [friends] is empty, `null` otherwise.
 * @property incoming the requests to the user, oldest first.
 * @property outgoing the user's own requests, oldest first.
 * @property blocked the user's blocks, oldest first.
 * @property invite the user's own invite, `null` until loaded.
 * @property code what is in the field "Invite code of a friend" (the code of an invite link that could not be sent is
 *   put here, to be sent again; emptied once a code was sent).
 * @property codeError the problem of the field: [StringKey.FriendsCodeRequired], [StringKey.FriendsCodeFormat] (also for
 *   a 422 on `code`), [StringKey.FriendsCodeAmbiguous]. Set when sending was asked for; cleared when the field changes.
 * @property message an alert: a refusal in the app's words (`friends.problem.*`, [StringKey.SocialLimit]), the words of a
 *   problem, or [StringKey.FriendsLinkBroken].
 * @property status the notice (a live status the UI shows) after a change: [StringKey.FriendsRequestSent], [StringKey.FriendsNowFriends],
 *   [StringKey.FriendsDeclined], [StringKey.FriendsWithdrawn], [StringKey.FriendsRemoved], [StringKey.FriendsBlocked],
 *   [StringKey.FriendsUnblocked], [StringKey.FriendsRenewed].
 * @property question the question that is open, `null` when none is.
 * @property working the change on its way, `null` when none is.
 */
public data class FriendsState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val friends: List<FriendCard> = emptyList(),
    val noFriends: Text? = null,
    val incoming: List<PersonLine> = emptyList(),
    val outgoing: List<PersonLine> = emptyList(),
    val blocked: List<PersonLine> = emptyList(),
    val invite: InviteView? = null,
    val code: String = "",
    val codeError: Text? = null,
    val message: Text? = null,
    val status: Text? = null,
    val question: FriendsQuestion? = null,
    val working: FriendsAction? = null,
) {
    /** Something is on its way: every action (and every question) is disabled. */
    val locked: Boolean get() = working != null
}

/**
 * The friends screen of one account: [Route.Friends]. Made by [AppModel.friends], owned by the UI while it shows the
 * screen ([close] when it goes).
 *
 * **Loading.** [start] loads `GET /friends`, `GET /me/invite` and `GET /friends/blocked` together; only the newest load
 * is shown, and a load that was asked before a change does not replace what the change showed.
 *
 * **An invite link** ([AppModel.heldInvite]). Once the lists are loaded, and whenever a link arrives while the screen
 * is shown (not only at the next visit), the model takes the invite (once: a second friends screen finds none) and asks
 * first ([FriendsQuestionKind.Invite]); nothing is sent before [confirm]. A link that arrives again while its question is
 * open (the same link delivered twice) opens no second question: one question, one request. [confirm] sends the code as
 * [sendCode] does (the same statuses and refusals); a code that was not sent (no connection, a refusal) is put in
 * [FriendsState.code], to be sent again. [keep] drops it. A broken link says [StringKey.FriendsLinkBroken], asks nothing
 * and sends nothing.
 *
 * **One change at a time** (HLD §6.2): while [FriendsState.working] is set, every other action does nothing (it returns
 * a job that is done) and no question opens. A change clears [FriendsState.message] and [FriendsState.status] first.
 * Every request names the other user in its body (`{"userId": …}`), never in its URL (HLD §4.7); every request goes
 * through `services.apiFor(me.id)`. Words come from the app, never from the server.
 *
 * - [accept]: `POST /friends/requests/accept`, the answer's friend is put into [FriendsState.friends] by name and the
 *   request leaves [FriendsState.incoming]. [decline], [withdraw], [unblock]: 204, the person leaves the list.
 *   [confirm] of Remove: `POST /friends/remove`; of Block: `POST /friends/block`, the person leaves every list and all
 *   three are loaded again (the list of blocks is the server's); of Renew: `POST /me/invite` (no body), the new invite.
 * - `friend_not_found`, `friend_request_not_found`, `block_not_found` say so and load the lists again;
 *   `friend_limit_reached` says the limit and changes nothing.
 * - [nudge]: `POST /friends/nudge`. 204: [FriendCard.nudged] says it was sent; `already_nudged`: that it was today
 *   already; a 429 is the daily limit ([StringKey.SocialLimit], not minutes) and "Nudge" stays; `friend_not_found` says so
 *   and loads the lists again; anything else is said and "Nudge" stays.
 * - [sendCode]: the field loses its spaces and dashes (any kind) and is put in capitals; then checked: empty, not 10
 *   letters and digits, or one of 0, 1, I, O ([FriendsState.codeError], nothing is sent). A whole invite link pasted
 *   into the field counts as its code (the part after `#`). `POST /friends/requests {"code": …}`: `pending` says
 *   [StringKey.FriendsRequestSent], `accepted` [StringKey.FriendsNowFriends], the lists are loaded again and the field is
 *   emptied. `invite_not_found`, `own_invite`, `already_friends`, `friend_limit_reached` have words of their own and the
 *   code stays.
 *
 * Every action returns the job that does it; the UI may ignore it. [start] ends when the lists are loaded (or failed)
 * and a waiting invite has opened its question (or said that the link is broken); a change ends when its answer and the loads it asks for are done.
 */
public class FriendsModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val takeInvite: () -> HeldInvite?,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<FriendsState>
        get() = TODO("not built yet")

    /** Loads the lists, then answers an invite link that waits. Called once, when the screen is shown. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: nothing more is sent or asked, no answer changes the state. */
    public fun close(): Unit = TODO("not built yet")

    /** "Try again" after [FriendsState.loadError]. */
    public fun retry(): Job = TODO("not built yet")

    /** The field "Invite code of a friend" changed. */
    public fun typeCode(text: String): Unit = TODO("not built yet")

    /** "Send the request" with the code of the field. */
    public fun sendCode(): Job = TODO("not built yet")

    public fun accept(userId: String): Job = TODO("not built yet")

    public fun decline(userId: String): Job = TODO("not built yet")

    /** "Take back" of an own request. */
    public fun withdraw(userId: String): Job = TODO("not built yet")

    public fun unblock(userId: String): Job = TODO("not built yet")

    /** "Nudge" a friend (FR-SOC-03). */
    public fun nudge(userId: String): Job = TODO("not built yet")

    /** "Remove": opens its question (nothing while something is on its way). */
    public fun askRemove(userId: String): Unit = TODO("not built yet")

    /** "Block" a friend or somebody who asked: opens its question. */
    public fun askBlock(userId: String): Unit = TODO("not built yet")

    /** "Get a new code": opens its question. */
    public fun askRenew(): Unit = TODO("not built yet")

    /** The safe answer of the question (also the back button): it closes, nothing is sent. */
    public fun keep(): Unit = TODO("not built yet")

    /** The other answer of the question: it closes, and the change is made (for an invite link: the request is sent). */
    public fun confirm(): Job = TODO("not built yet")
}
