import Foundation
import Observation
import SmokeDetectorCore

/// The feed (slice 4; SRS FR-SOC-01, FR-SOC-02, FR-SOC-04, FR-FRND-03, NFR-09; HLD §4.12, §4.13, §6.2 "The feed
/// screen"; web: `web/src/app/useFeed.ts`, `web/src/screens/FeedScreen.tsx`, `web/src/screens/feed/*`). The screen of
/// `Route.feed`. The view makes it when `AppModel.route` is `.feed`, for `app.account` (a new one for every visit and
/// every account), and calls `open()` once. The tests in `FeedTests` and `FeedAuditTests` say exactly what it must do.
/// NOT BUILT YET: the bodies below are placeholders.
///
/// Everything goes through `app.services.api(for: accountId)`. Words come from the app (`Phrase`), never from the
/// server. Of a friend the model keeps what a card says and nothing else: no time of anything (an entry has none), no
/// id but the entry's (for the reaction, never shown).
///
/// **Opening** (`open()`): `GET /feed`, returns once it answered or failed; `isLoaded` once it answered. Only the newest
/// load is shown, and not one that was asked before a reaction changed what is shown. If it fails: `loadProblem` is
/// `feed.loadFailed` and the words of `Problems.explain`, and "Try again" (`tryAgain()`, in the one lane); no entries.
///
/// **The entries** (`entries`, in the server's order): one `FeedCard` per entry this version can tell; left out: a
/// type, badge or milestone it does not know, an entry without the value its type needs (`level_up` without `level`,
/// whether it is `null` or missing). The sentence: `feed.levelUp` (name, level), `feed.badge` (name, `.key` of
/// `badges.name.<key>`), `feed.duelWon` / `feed.duelDraw` (name, opponent; without an opponent `…Anonymous` with the
/// name), `feed.milestone` (name, `.key` of `milestones.name.<key>`); an own entry (`mine`) speaks to the user
/// (`feed.levelUpMine`, …, without the name). Nothing left: an empty list (`feed.empty`, the view's).
///
/// **Reactions** (FR-SOC-02): an entry of somebody else offers the three of `ReactionKey` (`offers`), none chosen unless
/// `myReaction` is one this version knows (`chosen`). `react(entryId:_:)`: the reaction chosen already is not sent
/// again; otherwise `POST /feed/reactions {entryId, reaction}`, then `chosen` is what the answer says is stored (a
/// reaction this version does not know marks nothing), and `earned` is `feed.earned` with the XP when they are above
/// 0, in that entry (and only there; a new action clears it). One request at a time for the whole screen (`isBusy`,
/// `working`): meanwhile every reaction does nothing. Refusals in `message`, and nothing is marked: `429` is the daily
/// limit (`social.limit`), `feed_entry_not_found` is `feed.problem.entryGone` and loads the feed again (in the lane),
/// `own_feed_entry` is `feed.problem.ownEntry`, everything else the words of `Problems.explain`. A new action clears
/// `message`. An own entry offers nothing and lists who reacted (`reactedBy`: `feed.reacted.<reaction>` with the name,
/// the reaction for the view's emoji), only reactions this version knows; none: no list.
///
/// The view's job (hand checks, `ios/README.md`): the group of an entry's reaction buttons named with the entry's
/// sentence (VoiceOver says which entry they are for), the buttons as toggles with their selected state, the emoji
/// hidden from VoiceOver, `earned` announced, the focus back on the button after a reaction.
@MainActor
@Observable
public final class FeedModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this screen: the one loaded when it was made. Never shown.
    @ObservationIgnored public let accountId: String

    /// The feed has been loaded at least once in this visit.
    public private(set) var isLoaded = false
    /// The feed could not be loaded: `feed.loadFailed` and why; empty otherwise. "Try again" is offered.
    public private(set) var loadProblem: [Phrase] = []
    /// What the user and the friends reached, in the server's order.
    public private(set) var entries: [FeedCard] = []
    /// What went wrong at the last reaction (an alert); `nil` when nothing did.
    public private(set) var message: Phrase?
    /// The action on its way; `nil` when none is.
    public private(set) var working: FeedWork?

    /// `nil` when no account is loaded (`app.account`).
    public init?(app: AppModel) {
        // NOT BUILT YET: `nil` without `app.account`, the account's id otherwise.
        self.app = app
        accountId = ""
    }

    /// Something is on its way: every reaction is disabled.
    public var isBusy: Bool {
        false // NOT BUILT YET
    }

    public func open() async {
        // NOT BUILT YET
    }

    /// "Try again" after the feed could not be loaded.
    public func tryAgain() async {
        // NOT BUILT YET
    }

    /// A reaction button of the entry `entryId`.
    public func react(entryId: String, _ reaction: ReactionKey) async {
        // NOT BUILT YET
    }
}

/// One entry of the feed, and nothing more (no time: FR-FRND-03).
public struct FeedCard: Equatable, Sendable {
    /// For the reaction; never shown.
    public var id: String
    /// The entry's one sentence.
    public var sentence: Phrase
    public var mine: Bool
    /// The reactions offered: all of `ReactionKey`, in order, on an entry of somebody else; none on an own entry.
    public var offers: [ReactionKey]
    /// The user's reaction to it, if this version knows it.
    public var chosen: ReactionKey?
    /// On an own entry: who reacted, as the server sent it; empty otherwise.
    public var reactedBy: [ReactionLine]
    /// `feed.earned` after a reaction to this entry that earned XP; `nil` otherwise.
    public var earned: Phrase?

    public init(id: String, sentence: Phrase, mine: Bool, offers: [ReactionKey], chosen: ReactionKey?, reactedBy: [ReactionLine], earned: Phrase?) {
        self.id = id
        self.sentence = sentence
        self.mine = mine
        self.offers = offers
        self.chosen = chosen
        self.reactedBy = reactedBy
        self.earned = earned
    }
}

/// Who reacted to an own entry: the reaction (for its emoji) and the words ("Bob cheers").
public struct ReactionLine: Equatable, Sendable {
    public var reaction: ReactionKey
    public var words: Phrase

    public init(reaction: ReactionKey, words: Phrase) {
        self.reaction = reaction
        self.words = words
    }
}

/// The action of the feed on its way (its button is busy).
public enum FeedWork: Equatable, Sendable {
    case load
    case react(entryId: String, reaction: ReactionKey)
}
