package org.smokedetector.screens

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import kotlin.coroutines.EmptyCoroutineContext

// Slice 3: the friends screen (SRS FR-FRND-01 to FR-FRND-04, FR-FRND-03 with FR-GAME-09, FR-SOC-03, FR-SOC-04; HLD §4.7,
// §6.2 "The friends screen", "The invite link"; the web's `app/useFriends.ts`, `app/invite.ts`,
// `screens/FriendsScreen.tsx` and `screens/friends/*`).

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
) {
    /** Keys, numbers of entries and flags only (NFR-06): no id and no name. */
    override fun toString(): String =
        "FriendCard(avatar=$avatar, level=$level, xp=$xp, checkInStreak=$checkInStreak, underLimitStreak=$underLimitStreak, " +
            "badgeCount=$badgeCount, badges=${badges.size}, milestones=${milestones.size}, nudged=$nudged)"
}

/**
 * Somebody of the other lists, of whom the user sees the name and the avatar only.
 *
 * @property line [StringKey.FriendsIncoming] ("<name> wants to be your friend.") for a request to the user,
 *   [StringKey.FriendsOutgoing] ("Waiting for <name>.") for the user's own; `null` for a block (the name alone).
 */
public data class PersonLine(val userId: String, val name: String, val avatar: String, val line: Text?) {
    /** The avatar's key and the line's key only (NFR-06): no id and no name. */
    override fun toString(): String = "PersonLine(avatar=$avatar, line=$line)"
}

/**
 * The user's own invite (FR-FRND-01): [code] to read out or type, [link] the link the server built, which the UI copies
 * ([StringKey.FriendsCopy]; "Copied." [StringKey.FriendsCopied] where the system does not confirm it itself) or hands
 * to the share sheet of the system ([StringKey.FriendsShare]). Nothing of the link is worked out by the app.
 */
public data class InviteView(val code: String, val link: String) {
    /** Neither the code nor the link (NFR-06). */
    override fun toString(): String = "InviteView"
}

/** The change on its way (its button busy, every other action disabled): one at a time for the whole screen. */
public sealed interface FriendsAction {
    /** "Try again" after a load error. */
    public data object Load : FriendsAction

    /** The code of the field (or of an invite link) is being sent. */
    public data object Send : FriendsAction

    /** A new invite code. */
    public data object Renew : FriendsAction

    // Each prints its type name only, never the id (NFR-06).

    public data class Accept(val userId: String) : FriendsAction {
        override fun toString(): String = "Accept"
    }

    public data class Decline(val userId: String) : FriendsAction {
        override fun toString(): String = "Decline"
    }

    public data class Withdraw(val userId: String) : FriendsAction {
        override fun toString(): String = "Withdraw"
    }

    public data class Remove(val userId: String) : FriendsAction {
        override fun toString(): String = "Remove"
    }

    public data class Block(val userId: String) : FriendsAction {
        override fun toString(): String = "Block"
    }

    public data class Unblock(val userId: String) : FriendsAction {
        override fun toString(): String = "Unblock"
    }

    public data class Nudge(val userId: String) : FriendsAction {
        override fun toString(): String = "Nudge"
    }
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
) {
    /** Keys and flags only (NFR-06): no id and no code. */
    override fun toString(): String =
        "FriendsQuestion(kind=$kind, userId=${userId != null}, title=$title, text=$text, safe=$safe, act=$act, code=${code != null})"
}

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

    /** Keys, numbers of entries and flags only (NFR-06): no name, no code, no id. */
    override fun toString(): String =
        "FriendsState(loaded=$loaded, loadError=$loadError, friends=${friends.size}, noFriends=$noFriends, incoming=${incoming.size}, " +
            "outgoing=${outgoing.size}, blocked=${blocked.size}, invite=${invite != null}, code=${code.isNotEmpty()}, codeError=$codeError, " +
            "message=$message, status=$status, question=${question?.kind}, working=${working?.javaClass?.simpleName})"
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
 * first ([FriendsQuestionKind.Invite]); nothing is sent before [confirm]. A link that arrives while that question is open
 * (the same link delivered twice, or a link with another code: any app can fire the app's link) is taken and dropped: it
 * neither opens a second question nor changes the code asked about, and [confirm] sends the code that was asked about.
 * One question, one request. [confirm] sends the code as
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
    scope: CoroutineScope,
    private val invites: StateFlow<HeldInvite?> = MutableStateFlow(null),
) {
    // How it keeps its state while several coroutines act at once (as the dashboard):
    // - Everything it knows is in the fields below, changed only under [lock], a plain monitor (no suspension inside,
    //   no call of the app or the session inside), and every change ends with [publish], which builds the whole
    //   [FriendsState] in one step. The fields hold only what the screen shows: an answer is mapped to cards and lines
    //   at once, its contract classes are never kept (no time of anything, HLD §4.7).
    // - Its work runs in [own], a child job of the caller's scope: [close] cancels it, and [alive] makes sure an answer
    //   still on its way changes nothing afterwards. Nothing escapes: an exception nobody expected is "something
    //   unexpected" on the screen.
    // - The invite is taken from the app ([takeInvite], the app's lock) without holding [lock]; one taken while the
    //   screen cannot ask (a change on its way, another question open) waits in [waitingInvite].
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val nothingEscapes = CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("FriendsModel", error)
        change { message = words(StringKey.ProblemUnexpected) }
    }
    private val own = CoroutineScope(scope.coroutineContext + job + nothingEscapes)

    // What catches an exception nobody expected in the work of a load (the start, "Try again"): logged, and a first load
    // that is still "Loading" says "something unexpected" with "Try again" (as the leagues).
    private val loadEscapes = CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("FriendsModel", error)
        change { stillLoadingFailed(null) }
    }
    private val api = services.apiFor(me.id)

    // Guarded by `lock`.
    private var alive = true
    private var started = false
    private var loaded = false
    private var loadError: Text? = null
    private var cards: List<FriendCard> = emptyList()
    private var incoming: List<PersonLine> = emptyList()
    private var outgoing: List<PersonLine> = emptyList()
    private var blocked: List<PersonLine> = emptyList()
    private var invite: InviteView? = null
    private var nudged: Map<String, Text> = emptyMap()
    private var code = ""
    private var codeError: Text? = null
    private var message: Text? = null
    private var status: Text? = null
    private var question: FriendsQuestion? = null
    private var questionName = ""
    private var working: FriendsAction? = null
    private var waitingInvite: HeldInvite? = null
    // The code of an invite link whose request is on its way: the same link delivered again meanwhile is no new question.
    private var linkInFlight: String? = null

    // The number of the newest load, and how many changes were made: a load's answer is shown only when it is the newest
    // and nothing was changed while it was on its way (it was asked before the change).
    private var newest = 0L
    private var changes = 0L

    private val _state = MutableStateFlow(FriendsState())

    public val state: StateFlow<FriendsState> = _state.asStateFlow()

    /** Loads the lists, then answers an invite link that waits. Called once, when the screen is shown. */
    public fun start(): Job {
        if (synchronized(lock) { started.also { started = true } }) return doneJob()

        return own.launch(loadEscapes) {
            // A link that arrives while the screen is shown is answered then; listening before the lists are asked.
            own.launch(start = CoroutineStart.UNDISPATCHED) {
                invites.collect { if (it != null) answerInvite() }
            }
            load()
            answerInvite()
        }
    }

    /** The screen is gone: nothing more is sent or asked, no answer changes the state. */
    public fun close() {
        synchronized(lock) { alive = false }
        job.cancel()
    }

    /** "Try again" after [FriendsState.loadError]. */
    public fun retry(): Job = act(FriendsAction.Load, quiet = true, handler = loadEscapes) { load() }

    /** The field "Invite code of a friend" changed. */
    public fun typeCode(text: String) {
        change {
            code = text
            codeError = null
        }
    }

    /** "Send the request" with the code of the field. */
    public fun sendCode(): Job {
        val sending = synchronized(lock) {
            if (!alive || working != null || question != null) return doneJob()
            val normalized = codeOfField(code)
            val problem = codeProblem(normalized)
            if (problem != null) {
                codeError = words(problem)
                publish()
                return doneJob()
            }
            code = normalized
            codeError = null
            normalized
        }

        return act(FriendsAction.Send) { send(sending, fromLink = false) }
    }

    public fun accept(userId: String): Job {
        val name = nameIn(incoming, userId) ?: return doneJob()

        return act(FriendsAction.Accept(userId)) {
            val answer = attempt { api.post("/friends/requests/accept", userBody(userId)).decodeAs(Friend.serializer()) } ?: return@act
            answer.fold(
                onSuccess = { friend ->
                    val card = cardOf(friend)
                    update {
                        without(userId)
                        cards = (cards + card).sortedByName { it.name }
                        status = words(StringKey.FriendsNowFriends, name)
                    }
                },
                onFailure = { refused(it, name) },
            )
        }
    }

    public fun decline(userId: String): Job {
        val name = nameIn(incoming, userId) ?: return doneJob()

        return done(FriendsAction.Decline(userId), "/friends/requests/decline", name) {
            without(userId)
            status = words(StringKey.FriendsDeclined, name)
        }
    }

    /** "Take back" of an own request. */
    public fun withdraw(userId: String): Job {
        val name = nameIn(outgoing, userId) ?: return doneJob()

        return done(FriendsAction.Withdraw(userId), "/friends/requests/withdraw", name) {
            without(userId)
            status = words(StringKey.FriendsWithdrawn, name)
        }
    }

    public fun unblock(userId: String): Job {
        val name = nameIn(blocked, userId) ?: return doneJob()

        return done(FriendsAction.Unblock(userId), "/friends/unblock", name) {
            blocked = blocked.filter { it.userId != userId }
            status = words(StringKey.FriendsUnblocked, name)
        }
    }

    /** "Nudge" a friend (FR-SOC-03). */
    public fun nudge(userId: String): Job {
        val name = synchronized(lock) { cards.firstOrNull { it.userId == userId }?.name } ?: return doneJob()

        return act(FriendsAction.Nudge(userId)) {
            val answer = attempt { api.post("/friends/nudge", userBody(userId)) } ?: return@act
            val error = answer.exceptionOrNull()
            when {
                error == null -> change { nudged = nudged + (userId to words(StringKey.FriendsNudged, name)) }
                isProblem(error, "already_nudged") -> change { nudged = nudged + (userId to words(StringKey.FriendsAlreadyNudged, name)) }
                else -> {
                    // At the daily limit (or without a connection) "Nudge" stays, to be tried again.
                    change { message = explainNudge(error, name) }
                    if (isStaleFriends(error)) load()
                }
            }
        }
    }

    /** "Remove": opens its question (nothing while something is on its way). */
    public fun askRemove(userId: String) {
        change {
            val name = cards.firstOrNull { it.userId == userId }?.name ?: return
            ask(FriendsQuestion(
                FriendsQuestionKind.Remove,
                userId,
                words(StringKey.FriendsRemoveQuestion, name),
                words(StringKey.FriendsRemoveText, name),
                words(StringKey.FriendsRemoveKeep, name),
                words(StringKey.FriendsRemove),
            ), name)
        }
    }

    /** "Block" a friend or somebody who asked: opens its question. */
    public fun askBlock(userId: String) {
        change {
            val name = cards.firstOrNull { it.userId == userId }?.name ?: nameIn(incoming, userId) ?: nameIn(outgoing, userId) ?: return
            ask(FriendsQuestion(
                FriendsQuestionKind.Block,
                userId,
                words(StringKey.FriendsBlockQuestion, name),
                words(StringKey.FriendsBlockText, name),
                words(StringKey.FriendsBlockKeep),
                words(StringKey.FriendsBlock),
            ), name)
        }
    }

    /** "Get a new code": opens its question. */
    public fun askRenew() {
        change {
            if (invite == null) return
            ask(FriendsQuestion(
                FriendsQuestionKind.Renew,
                null,
                words(StringKey.FriendsRenewQuestion),
                words(StringKey.FriendsRenewText),
                words(StringKey.FriendsRenewKeep),
                words(StringKey.FriendsRenew),
            ), "")
        }
    }

    /** The safe answer of the question (also the back button): it closes, nothing is sent. */
    public fun keep() {
        // An invite's question drops the invite (it was taken from the app already): the field stays as it was.
        val closed = synchronized(lock) {
            if (!alive || question == null) return
            question = null
            publish()
            true
        }
        if (closed) answerInvite()
    }

    /** The other answer of the question: it closes, and the change is made (for an invite link: the request is sent). */
    public fun confirm(): Job {
        val asked = synchronized(lock) { question } ?: return doneJob()
        val name = synchronized(lock) { questionName }
        val userId = asked.userId.orEmpty()

        return act(actionOf(asked), answering = asked) {
            when (asked.kind) {
                FriendsQuestionKind.Remove -> {
                    val answer = attempt { api.post("/friends/remove", userBody(userId)) } ?: return@act
                    answer.fold(
                        onSuccess = {
                            update {
                                without(userId)
                                status = words(StringKey.FriendsRemoved, name)
                            }
                        },
                        onFailure = { refused(it, name) },
                    )
                }
                FriendsQuestionKind.Block -> {
                    val answer = attempt { api.post("/friends/block", userBody(userId)) } ?: return@act
                    answer.fold(
                        onSuccess = {
                            update {
                                without(userId)
                                status = words(StringKey.FriendsBlocked, name)
                            }
                            // The list of blocks is the server's: loaded again, with the rest. A blocked person is in
                            // no other list (the server ends the friendship and the requests both ways): a reload that
                            // still has them (it raced the block) does not bring them back.
                            load()
                            change { without(userId) }
                        },
                        onFailure = { refused(it, name) },
                    )
                }
                FriendsQuestionKind.Renew -> {
                    val answer = attempt { api.post("/me/invite").decodeAs(Invite.serializer()) } ?: return@act
                    answer.fold(
                        onSuccess = { renewed ->
                            update {
                                invite = InviteView(renewed.code, renewed.url)
                                status = words(StringKey.FriendsRenewed)
                            }
                        },
                        onFailure = { refused(it) },
                    )
                }
                FriendsQuestionKind.Invite -> send(asked.code.orEmpty(), fromLink = true)
            }
        }
    }

    // --- the work ---

    /** `GET /friends`, `GET /me/invite` and `GET /friends/blocked` together; only the newest answer is shown. */
    private suspend fun load() {
        val (number, changesBefore) = synchronized(lock) { ++newest to changes }
        // Whatever ends it (the core dropped the answer, something nobody expected), the newest load does not leave the
        // screen "Loading".
        try {
            loadNumbered(number, changesBefore)
        } finally {
            change { stillLoadingFailed(number) }
        }
    }

    /**
     * Holding [lock]: the screen is still "Loading" (never loaded, no load error) after the load numbered [number] (or
     * the newest, for `null`) ended: "something unexpected", with "Try again".
     */
    private fun stillLoadingFailed(number: Long?) {
        if ((number == null || number == newest) && !loaded && loadError == null) loadError = words(StringKey.ProblemUnexpected)
    }

    private suspend fun loadNumbered(number: Long, changesBefore: Long) {
        val answer = attempt {
            coroutineScope {
                val overview = async { api.get("/friends").decodeAs(FriendOverview.serializer()) }
                val ownInvite = async { api.get("/me/invite").decodeAs(Invite.serializer()) }
                val blocks = async { api.get("/friends/blocked").decodeAs(BlockedUserList.serializer()) }
                // Mapped at once to what the screen shows: no time of anything is kept.
                Lists(
                    cards = overview.await().friends.map { cardOf(it) },
                    incoming = overview.await().incoming.map { lineOf(it.user, StringKey.FriendsIncoming) },
                    outgoing = overview.await().outgoing.map { lineOf(it.user, StringKey.FriendsOutgoing) },
                    blocked = blocks.await().blocked.map { lineOf(it.user, null) },
                    invite = ownInvite.await().let { InviteView(it.code, it.url) },
                )
            }
        } ?: return
        change {
            if (number != newest) return
            answer.fold(
                onSuccess = { lists ->
                    // A change made meanwhile is newer than this answer; but it did load: what failed is not said any more.
                    if (changesBefore == changes) {
                        cards = lists.cards
                        incoming = lists.incoming
                        outgoing = lists.outgoing
                        blocked = lists.blocked
                        invite = lists.invite
                        loaded = true
                    }
                    loadError = null
                },
                onFailure = { loadError = explain(it).message ?: words(StringKey.ProblemUnexpected) },
            )
        }
    }

    /** `POST /friends/requests` with [sending]; a code of an invite link that was not sent is put in the field. */
    private suspend fun send(sending: String, fromLink: Boolean) {
        val answer = attempt { api.post("/friends/requests", buildJsonObject { put("code", sending) }).decodeAs(FriendRequestSent.serializer()) }
        if (answer == null) {
            if (fromLink) change { code = sending }
            return
        }
        answer.fold(
            onSuccess = { sent ->
                val name = sent.user.displayName
                change { status = words(if (sent.status == "accepted") StringKey.FriendsNowFriends else StringKey.FriendsRequestSent, name) }
                load()
                if (!fromLink) change { code = "" }
            },
            onFailure = { error ->
                val badCode = error is ApiProblem && error.status == 422 && error.errors.orEmpty().any { it.field == "code" }
                change {
                    when {
                        badCode && fromLink -> message = words(StringKey.FriendsLinkBroken)
                        badCode -> codeError = words(StringKey.FriendsCodeFormat)
                        else -> message = explainFriends(error)
                    }
                    // Nothing else holds the code of a link any more: the field is where it survives.
                    if (fromLink) code = sending
                }
            },
        )
    }

    /** A change whose answer is a 204: [after] says what changed. */
    private fun done(action: FriendsAction, path: String, name: String, after: () -> Unit): Job = act(action) {
        val answer = attempt { api.post(path, userBody(userIdOf(action))) } ?: return@act
        answer.fold(onSuccess = { update(after) }, onFailure = { refused(it, name) })
    }

    /** A refusal in the words of the app; lists that were out of date are loaded again. */
    private suspend fun refused(error: Throwable, name: String = "") {
        change { message = explainFriends(error, name) }
        if (isStaleFriends(error)) load()
    }

    /**
     * One change at a time, for the whole screen: [task] runs with [working] set to [action], and every other action
     * meanwhile does nothing. A change clears the message and the status first (not "Try again", [quiet]). [answering]:
     * the question this change answers (it closes in the same step); without it nothing starts while a question is open.
     */
    private fun act(action: FriendsAction, quiet: Boolean = false, handler: CoroutineExceptionHandler? = null, answering: FriendsQuestion? = null, task: suspend () -> Unit): Job {
        synchronized(lock) {
            if (!alive || working != null) return doneJob()
            if (answering == null && question != null) return doneJob()
            if (answering != null && question !== answering) return doneJob()
            question = null
            if (answering?.kind == FriendsQuestionKind.Invite) linkInFlight = answering.code
            working = action
            if (!quiet) {
                message = null
                status = null
            }
            publish()
        }

        return own.launch(handler ?: EmptyCoroutineContext) {
            try {
                task()
            } finally {
                synchronized(lock) {
                    working = null
                    linkInFlight = null
                    if (alive) publish()
                }
            }
            answerInvite()
        }
    }

    /**
     * Answers an invite link that waits, once the lists are loaded and nothing is on its way: its question opens (the
     * same link once more while its question is open opens no second one); a broken link says so.
     */
    private fun answerInvite() {
        synchronized(lock) {
            if (!canAsk()) return
            waitingInvite?.let {
                waitingInvite = null
                answer(it)
                publish()
            }
        }
        val held = takeInvite() ?: return
        synchronized(lock) {
            if (!alive) return
            // A link while the question about an invite is open (the same link again, or another code from outside) is
            // dropped: the question stays as it was asked. The same link again while its request is on its way, too.
            if (held.code != null && (held.code == linkInFlight || question?.kind == FriendsQuestionKind.Invite)) return
            if (!canAsk()) {
                waitingInvite = held
                return
            }
            answer(held)
            publish()
        }
    }

    // --- the state; every function below is called holding [lock] ---

    private fun canAsk(): Boolean = alive && loaded && working == null && (question == null || question?.kind == FriendsQuestionKind.Invite)

    private fun answer(held: HeldInvite) {
        val linked = held.code
        if (linked == null) {
            message = words(StringKey.FriendsLinkBroken)
            return
        }
        // The question about an invite that is open stays as it was asked (another link never replaces its code).
        if (question?.kind == FriendsQuestionKind.Invite) return
        question = FriendsQuestion(
            FriendsQuestionKind.Invite,
            null,
            words(StringKey.FriendsConfirmInvite),
            null,
            words(StringKey.FriendsInviteDismiss),
            words(StringKey.FriendsSend),
            linked,
        )
        questionName = ""
    }

    private fun ask(asked: FriendsQuestion, name: String) {
        if (working != null || question != null) return
        question = asked
        questionName = name
    }

    /** The lists without anything about that user: no friendship, no request in either direction. */
    private fun without(userId: String) {
        cards = cards.filter { it.userId != userId }
        incoming = incoming.filter { it.userId != userId }
        outgoing = outgoing.filter { it.userId != userId }
    }

    /** A change of the lists an answer said: a load on its way was asked before it, and its answer is not shown. */
    private inline fun update(block: () -> Unit) = change {
        if (loaded) changes += 1
        block()
    }

    private inline fun change(block: () -> Unit) {
        synchronized(lock) {
            if (!alive) return
            block()
            publish()
        }
    }

    private fun publish() {
        _state.value = FriendsState(
            loaded = loaded,
            loadError = loadError,
            friends = cards.map { card -> nudged[card.userId]?.let { card.copy(nudged = it) } ?: card },
            noFriends = if (loaded && cards.isEmpty()) words(StringKey.FriendsNone) else null,
            incoming = incoming,
            outgoing = outgoing,
            blocked = blocked,
            invite = invite,
            code = code,
            codeError = codeError,
            message = message,
            status = status,
            question = question,
            working = working,
        )
    }

    private class Lists(
        val cards: List<FriendCard>,
        val incoming: List<PersonLine>,
        val outgoing: List<PersonLine>,
        val blocked: List<PersonLine>,
        val invite: InviteView,
    )

    private companion object {
        fun nameIn(lines: List<PersonLine>, userId: String): String? = lines.firstOrNull { it.userId == userId }?.name

        fun userIdOf(action: FriendsAction): String = when (action) {
            is FriendsAction.Decline -> action.userId
            is FriendsAction.Withdraw -> action.userId
            is FriendsAction.Unblock -> action.userId
            else -> error("No user in $action")
        }

        fun actionOf(question: FriendsQuestion): FriendsAction = when (question.kind) {
            FriendsQuestionKind.Remove -> FriendsAction.Remove(question.userId.orEmpty())
            FriendsQuestionKind.Block -> FriendsAction.Block(question.userId.orEmpty())
            FriendsQuestionKind.Renew -> FriendsAction.Renew
            FriendsQuestionKind.Invite -> FriendsAction.Send
        }

        fun lineOf(user: PublicUser, line: StringKey?): PersonLine =
            PersonLine(user.userId, user.displayName, user.avatar, line?.let { words(it, user.displayName) })

        /** What friends see of each other (FR-FRND-03, FR-GAME-09), and nothing more. */
        fun cardOf(friend: Friend): FriendCard {
            val badges = friend.badges.toSet().let { held -> BadgeKey.entries.filter { it.wire in held } }.map { words(it.words) }
            val milestones = friend.healthMilestones.toSet().let { held -> HealthMilestoneKey.entries.filter { it.wire in held } }.map { words(it.time) }

            return FriendCard(
                userId = friend.user.userId,
                name = friend.user.displayName,
                avatar = friend.user.avatar,
                level = words(StringKey.FriendsLevel, friend.level),
                xp = words(StringKey.FriendsXp, Amount(friend.xp)),
                checkInStreak = Text.Plural(PluralKey.FriendsCheckInStreak, friend.checkInStreak.current),
                underLimitStreak = Text.Plural(PluralKey.FriendsUnderLimitStreak, friend.underLimitStreak.current),
                badgeCount = Text.Plural(PluralKey.FriendsBadges, badges.size),
                badges = badges,
                milestones = milestones,
                nudged = null,
            )
        }
    }
}
