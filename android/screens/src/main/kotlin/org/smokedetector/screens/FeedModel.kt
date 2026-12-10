package org.smokedetector.screens

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem

// Slice 4: the feed (SRS FR-SOC-01, FR-SOC-02, FR-SOC-04, FR-FRND-03; HLD §4.12, §4.13, §6.2 "The feed screen"; the
// web's `app/useFeed.ts`, `screens/FeedScreen.tsx`, `screens/feed/*`).

/**
 * The three preset reactions of the contract (`ReactionKey`), in the order of the buttons. [words] is the button's name
 * ("Cheer"), [reacted] what an own entry says of who reacted ("Bob cheers", with the name), [emoji] the sign shown with
 * both (the same in every language, hidden from TalkBack; SRS FR-SOC-02). A reaction this version does not know is no
 * [ReactionKey]: it marks nothing.
 */
public enum class ReactionKey(public val wire: String, public val words: StringKey, public val reacted: StringKey, public val emoji: String) {
    Cheer("cheer", StringKey.FeedReactionCheer, StringKey.FeedReactedCheer, "👏"),
    Strong("strong", StringKey.FeedReactionStrong, StringKey.FeedReactedStrong, "💪"),
    KeepGoing("keep_going", StringKey.FeedReactionKeepGoing, StringKey.FeedReactedKeepGoing, "🔥"),
}

/** Who reacted to an own entry: [words] is [ReactionKey.reacted] with the friend's display name. */
public data class ReactedBy(val reaction: ReactionKey, val words: Text)

/**
 * One entry of the feed as the screen shows it: one sentence, and nothing of it that the screen does not show. No time
 * of anything (the contract has none, and a member a later server adds is not kept: FR-FRND-03), no user id of
 * anybody, no count, limit or baseline.
 *
 * @property id the entry's id (random, it says nothing about when): only to name the entry in the body of
 *   `POST /feed/reactions`.
 * @property sentence the words of the entry ([StringKey.FeedLevelUp], [StringKey.FeedBadge], [StringKey.FeedDuelWon],
 *   [StringKey.FeedDuelWonAnonymous], [StringKey.FeedDuelDraw], [StringKey.FeedDuelDrawAnonymous],
 *   [StringKey.FeedMilestone], and their `…Mine` forms for an own entry, which speak to the user). A badge is its
 *   [BadgeKey.words], a milestone its `milestones_name_*` words ([HealthMilestoneKey.nameWords]).
 * @property avatar the `AvatarKey` of whoever the entry is about.
 * @property mine an entry of the user: no reaction buttons, [reactedBy] instead.
 * @property reactionLabel the name of the group of reaction buttons, [StringKey.FeedYourReaction] with [sentence] (so
 *   that TalkBack says which entry the buttons are for); `null` for an own entry.
 * @property chosen the reaction the user gave, as the server last said (`myReaction`, or the answer of a reaction);
 *   `null` for none, for one this version does not know, and for an own entry.
 * @property reactedBy own entries only: who reacted, in the server's order (oldest first). Empty: no list.
 * @property earned [StringKey.FeedEarned] ("+2 XP for your reaction.") after a reaction of this visit that earned XP
 *   (`xp` above zero), in this entry only; `null` otherwise.
 */
public data class FeedEntryView(
    val id: String,
    val sentence: Text,
    val avatar: String,
    val mine: Boolean,
    val reactionLabel: Text?,
    val chosen: ReactionKey?,
    val reactedBy: List<ReactedBy>,
    val earned: Text?,
)

/** The request on its way (every reaction button disabled meanwhile): one at a time for the whole screen. */
public sealed interface FeedAction {
    /** "Try again" after a load error, or the load after `feed_entry_not_found`. */
    public data object Load : FeedAction

    public data class React(val entryId: String, val reaction: ReactionKey) : FeedAction
}

/**
 * The feed screen's state. Static words (the title [StringKey.FeedTitle], the list's name [StringKey.FeedList], the
 * name of the list of reactions [StringKey.FeedReactions]) are the UI's.
 *
 * @property loaded the entries were loaded once in this visit. While neither [loaded] nor [loadError]: "Loading".
 * @property loadError the last load failed: the words of the problem, which the UI shows after
 *   [StringKey.FeedLoadFailed] with "Try again" ([FeedModel.retry]); `null` after a load that succeeded.
 * @property entries what this version can tell, in the server's order (newest first); an entry of a type, badge or
 *   milestone it does not know, or without the value its type needs (a `level_up` without a level, `null` or missing),
 *   is left out.
 * @property empty [StringKey.FeedEmpty] when loaded and nothing is left to tell; `null` otherwise.
 * @property message an alert after a reaction that was not taken: [StringKey.FeedProblemEntryGone],
 *   [StringKey.FeedProblemOwnEntry], [StringKey.SocialLimit], or the words of the problem.
 * @property working the request on its way, `null` when none is.
 */
public data class FeedState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val entries: List<FeedEntryView> = emptyList(),
    val empty: Text? = null,
    val message: Text? = null,
    val working: FeedAction? = null,
) {
    /** Something is on its way: every reaction button is disabled. */
    val locked: Boolean get() = working != null
}

/**
 * The feed of one account: [Route.Feed]. Made by [AppModel.feed], owned by the UI while it shows the screen ([close]
 * when it goes).
 *
 * - [start] loads `GET /feed` once; only the newest load is shown, and a load asked before a reaction does not replace
 *   what the reaction showed.
 * - [react]: the reaction chosen already is not sent again (it changes nothing and counts towards the daily limit).
 *   Otherwise `POST /feed/reactions {"entryId", "reaction"}` (the id in the body, never in a URL) through
 *   `services.apiFor(me.id)`. The entry is marked with the reaction the ANSWER names (a reaction this version does not
 *   know marks nothing and breaks nothing); `xp` above zero is said in that entry ([FeedEntryView.earned]), a changed
 *   reaction earns nothing and says nothing. `feed_entry_not_found` says [StringKey.FeedProblemEntryGone] and loads the
 *   feed again; `own_feed_entry` [StringKey.FeedProblemOwnEntry]; a 429 is the daily limit of reactions and nudges
 *   ([StringKey.SocialLimit], not minutes); anything else the words of the problem. Nothing is marked after a failure.
 * - One request at a time: while [FeedState.working] is set every other reaction (and "Try again") does nothing and
 *   returns a job that is done. A new reaction clears [FeedState.message] and every [FeedEntryView.earned] first.
 *
 * Every action returns the job that does it. [start] ends when the first load has answered.
 */
public class FeedModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val scope: CoroutineScope,
) {
    // How it keeps its state: its fields under [lock], the whole state built from them in one step ([publish]). One
    // request at a time ([working]). A load's answer is shown only when it is the newest load and no reaction changed
    // an entry while it was on its way ([newest], [changes]: the web's `newest` and `changes`). The answer is mapped to
    // the views at once: no contract class, no time, no user id is kept. The work runs in [own], a child job of the
    // caller's scope that [close] cancels. Nothing but the state is changed under the lock: no request, no other model.
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val own = CoroutineScope(scope.coroutineContext + job + CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("FeedModel", error)
        failedUnexpectedly()
    })
    private val api = services.apiFor(me.id)

    // Guarded by `lock`.
    private var alive = true
    private var started = false
    private var newest = 0L
    private var changes = 0L
    private var loaded = false
    private var loadError: Text? = null
    private var entries: List<FeedEntryView> = emptyList()
    private var message: Text? = null
    private var working: FeedAction? = null

    private val _state = MutableStateFlow(FeedState())

    public val state: StateFlow<FeedState> = _state.asStateFlow()

    /** Loads the feed. Called once, when the screen is shown. */
    public fun start(): Job {
        if (synchronized(lock) { !alive || started.also { started = true } }) return doneJob()

        return own.launch { load() }
    }

    /** The screen is gone: nothing more is sent or asked, no answer changes the state. */
    public fun close() {
        synchronized(lock) { alive = false }
        job.cancel()
    }

    /** "Try again" after [FeedState.loadError]. */
    public fun retry(): Job {
        synchronized(lock) {
            if (!alive || working != null) return doneJob()
            working = FeedAction.Load
            publish()
        }

        return own.launch {
            try {
                load()
            } finally {
                synchronized(lock) {
                    if (working == FeedAction.Load) working = null
                    publish()
                }
            }
        }
    }

    /** A reaction button of an entry of somebody else. */
    public fun react(entryId: String, reaction: ReactionKey): Job {
        synchronized(lock) {
            if (!alive || working != null) return doneJob()
            val entry = entries.firstOrNull { it.id == entryId } ?: return doneJob()
            // An own entry offers no reaction; the one chosen already changes nothing (and would count towards the limit).
            if (entry.mine || entry.chosen == reaction) return doneJob()
            working = FeedAction.React(entryId, reaction)
            message = null
            entries = entries.map { if (it.earned == null) it else it.copy(earned = null) }
            publish()
        }

        return own.launch {
            val body = buildJsonObject {
                put("entryId", entryId)
                put("reaction", reaction.wire)
            }
            val answer = attempt { api.post("/feed/reactions", body).decodeAs(ReactionResult.serializer()) }
            if (answer == null) {
                // The core dropped the answer: nothing happened.
                synchronized(lock) {
                    working = null
                    publish()
                }
                return@launch
            }
            val reload = synchronized(lock) {
                if (!alive) return@launch
                answer.fold(
                    onSuccess = { result ->
                        changes += 1
                        // Marked with the reaction the server stored; one this version does not know marks nothing.
                        val stored = ReactionKey.entries.firstOrNull { it.wire == result.reaction }
                        val earned = if (result.xp > 0) words(StringKey.FeedEarned, result.xp) else null
                        entries = entries.map { if (it.id == entryId) it.copy(chosen = stored, earned = earned) else it }
                        working = null
                        publish()
                        false
                    },
                    onFailure = { error ->
                        message = reactionProblem(error)
                        val gone = isProblem(error, "feed_entry_not_found")
                        // The feed is out of date: loaded again, one request at a time as before.
                        working = if (gone) FeedAction.Load else null
                        publish()
                        gone
                    },
                )
            }
            if (reload) {
                try {
                    load()
                } finally {
                    synchronized(lock) {
                        if (working == FeedAction.Load) working = null
                        publish()
                    }
                }
            }
        }
    }

    /** `GET /feed`; shown only when it is the newest load and no reaction changed an entry meanwhile. */
    private suspend fun load() {
        val (number, seen) = synchronized(lock) { ++newest to changes }
        val answer = attempt { api.get("/feed").decodeAs(FeedPage.serializer()) } ?: return
        synchronized(lock) {
            if (!alive || number != newest || seen != changes) return
            answer.fold(
                onSuccess = { page ->
                    entries = page.entries.mapNotNull(::viewOf)
                    loaded = true
                    loadError = null
                },
                onFailure = { error -> loadError = explain(error).message ?: words(StringKey.ProblemUnexpected) },
            )
            publish()
        }
    }

    private fun failedUnexpectedly() = synchronized(lock) {
        if (!alive) return@synchronized
        working = null
        message = words(StringKey.ProblemUnexpected)
        publish()
    }

    /** Holding [lock]. */
    private fun publish() {
        _state.value = FeedState(
            loaded = loaded,
            loadError = loadError,
            entries = entries,
            empty = if (loaded && loadError == null && entries.isEmpty()) words(StringKey.FeedEmpty) else null,
            message = message,
            working = working,
        )
    }

    private companion object {
        /** A reaction that was not taken, in words. */
        fun reactionProblem(error: Throwable): Text = when {
            isProblem(error, "feed_entry_not_found") -> words(StringKey.FeedProblemEntryGone)
            isProblem(error, "own_feed_entry") -> words(StringKey.FeedProblemOwnEntry)
            // The daily limit of reactions and nudges (FR-SOC-04), not a wait in minutes.
            error is ApiProblem && error.status == 429 -> words(StringKey.SocialLimit)
            else -> explain(error).message ?: words(StringKey.ProblemUnexpected)
        }

        /** What the screen shows of an entry; `null` for one this version cannot tell. */
        fun viewOf(entry: FeedEntryWire): FeedEntryView? {
            val sentence = sentenceOf(entry) ?: return null

            return FeedEntryView(
                id = entry.id,
                sentence = sentence,
                avatar = entry.user.avatar,
                mine = entry.mine,
                reactionLabel = if (entry.mine) null else words(StringKey.FeedYourReaction, sentence),
                chosen = if (entry.mine) null else ReactionKey.entries.firstOrNull { it.wire == entry.myReaction },
                // Who reacted: on the user's own entries only (a server that sends it on a friend's is not followed).
                reactedBy = if (!entry.mine) {
                    emptyList()
                } else {
                    entry.reactions.mapNotNull { given ->
                        ReactionKey.entries.firstOrNull { it.wire == given.reaction }?.let { key -> ReactedBy(key, words(key.reacted, given.user.displayName)) }
                    }
                },
                earned = null,
            )
        }

        fun sentenceOf(entry: FeedEntryWire): Text? {
            val name = entry.user.displayName
            val mine = entry.mine

            return when (entry.type) {
                "level_up" -> entry.level?.let { level -> if (mine) words(StringKey.FeedLevelUpMine, level) else words(StringKey.FeedLevelUp, name, level) }
                "badge_earned" -> BadgeKey.entries.firstOrNull { it.wire == entry.badge }?.let { badge ->
                    val badgeWords = words(badge.words)
                    if (mine) words(StringKey.FeedBadgeMine, badgeWords) else words(StringKey.FeedBadge, name, badgeWords)
                }
                "duel_won" -> {
                    val opponent = entry.opponent?.displayName
                    when {
                        opponent == null && mine -> words(StringKey.FeedDuelWonAnonymousMine)
                        opponent == null -> words(StringKey.FeedDuelWonAnonymous, name)
                        mine -> words(StringKey.FeedDuelWonMine, opponent)
                        else -> words(StringKey.FeedDuelWon, name, opponent)
                    }
                }
                "duel_draw" -> {
                    val opponent = entry.opponent?.displayName
                    when {
                        opponent == null && mine -> words(StringKey.FeedDuelDrawAnonymousMine)
                        opponent == null -> words(StringKey.FeedDuelDrawAnonymous, name)
                        mine -> words(StringKey.FeedDuelDrawMine, opponent)
                        else -> words(StringKey.FeedDuelDraw, name, opponent)
                    }
                }
                "health_milestone" -> HealthMilestoneKey.entries.firstOrNull { it.wire == entry.milestone }?.let { milestone ->
                    val milestoneWords = words(milestone.nameWords)
                    if (mine) words(StringKey.FeedMilestoneMine, milestoneWords) else words(StringKey.FeedMilestone, name, milestoneWords)
                }
                else -> null
            }
        }
    }
}

// The shapes of the contract the feed reads (`GET /feed`, `POST /feed/reactions`). What the server sends; the state
// keeps only the views above. Members a later server adds are ignored; a value missing altogether is `null`.

@Serializable
private class FeedPage(val entries: List<FeedEntryWire>)

@Serializable
private class FeedEntryWire(
    val id: String,
    val type: String,
    val user: PublicUser,
    val mine: Boolean,
    val level: Int? = null,
    val badge: String? = null,
    val milestone: String? = null,
    val opponent: PublicUser? = null,
    val myReaction: String? = null,
    val reactions: List<ReactionWire> = emptyList(),
)

@Serializable
private class ReactionWire(val user: PublicUser, val reaction: String)

@Serializable
private class ReactionResult(val reaction: String, val xp: Int)
