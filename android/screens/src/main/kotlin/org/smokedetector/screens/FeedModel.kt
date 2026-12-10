package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

// Slice 4: the feed (SRS FR-SOC-01, FR-SOC-02, FR-SOC-04, FR-FRND-03; HLD §4.12, §4.13, §6.2 "The feed screen"; the
// web's `app/useFeed.ts`, `screens/FeedScreen.tsx`, `screens/feed/*`). Declarations only: not built yet.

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
    public val state: StateFlow<FeedState>
        get() = TODO("not built yet")

    /** Loads the feed. Called once, when the screen is shown. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: nothing more is sent or asked, no answer changes the state. */
    public fun close(): Unit = TODO("not built yet")

    /** "Try again" after [FeedState.loadError]. */
    public fun retry(): Job = TODO("not built yet")

    /** A reaction button of an entry of somebody else. */
    public fun react(entryId: String, reaction: ReactionKey): Job = TODO("not built yet")
}
