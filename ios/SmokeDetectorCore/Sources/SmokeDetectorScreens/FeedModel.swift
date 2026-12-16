import Foundation
import Observation
import SmokeDetectorCore

/// The feed (slice 4; SRS FR-SOC-01, FR-SOC-02, FR-SOC-04, FR-FRND-03, NFR-09; HLD §4.12, §4.13, §6.2 "The feed
/// screen"; web: `web/src/app/useFeed.ts`, `web/src/screens/FeedScreen.tsx`, `web/src/screens/feed/*`). The screen of
/// `Route.feed`. The view makes it when `AppModel.route` is `.feed`, for `app.account` (a new one for every visit and
/// every account), and calls `open()` once. The tests in `FeedTests` and `FeedAuditTests` say exactly what it must do.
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

    /// The number of the newest load, and of the reactions taken over since the feed was shown: an answer asked
    /// before either is not shown.
    @ObservationIgnored private var newestLoad = 0
    @ObservationIgnored private var changes = 0

    /// `nil` when no account is loaded (`app.account`).
    public init?(app: AppModel) {
        guard let account = app.account else {
            return nil
        }
        self.app = app
        accountId = account.id
    }

    /// Something is on its way: every reaction is disabled.
    public var isBusy: Bool {
        working != nil
    }

    public func open() async {
        await load()
    }

    /// "Try again" after the feed could not be loaded.
    public func tryAgain() async {
        guard working == nil else {
            return
        }
        await load()
    }

    /// A reaction button of the entry `entryId`.
    public func react(entryId: String, _ reaction: ReactionKey) async {
        guard working == nil, let index = entries.firstIndex(where: { $0.id == entryId }), !entries[index].mine else {
            return
        }
        // The reaction chosen already is not sent again.
        guard entries[index].chosen != reaction else {
            return
        }
        working = .react(entryId: entryId, reaction: reaction)
        defer { working = nil }
        message = nil
        clearEarned()
        do {
            let result = try await api.send(Endpoint(.post, "/feed/reactions", body: ReactionRequest(entryId: entryId, reaction: reaction), as: ReactionResult.self))
            guard let current = entries.firstIndex(where: { $0.id == entryId }) else {
                return
            }
            if isLoaded {
                changes += 1
            }
            // What the server stored; one this version does not know marks nothing.
            entries[current].chosen = ReactionKey(rawValue: result.reaction)
            entries[current].earned = result.xp > 0 ? Phrase(.feedEarned, .number(result.xp)) : nil
        } catch let problem as APIProblem where problem.status == 429 {
            // The daily limit of reactions and nudges, not a wait in minutes.
            message = Phrase(.socialLimit)
        } catch let problem as APIProblem where problem.type == "feed_entry_not_found" {
            message = Phrase(.feedProblemEntryGone)
            await load(inLane: false)
        } catch let problem as APIProblem where problem.type == "own_feed_entry" {
            message = Phrase(.feedProblemOwnEntry)
        } catch {
            message = Problems.explain(error).message ?? Phrase(.problemUnexpected)
        }
    }

    // MARK: - Inside

    private var api: API {
        app.services.api(for: accountId)
    }

    private func clearEarned() {
        for index in entries.indices where entries[index].earned != nil {
            entries[index].earned = nil
        }
    }

    /// `GET /feed`; only the newest load is shown, and not one asked before a reaction was taken over.
    private func load(inLane: Bool = true) async {
        newestLoad += 1
        let number = newestLoad
        let changesBefore = changes
        let started = inLane && working == nil
        if started {
            working = .load
        }
        defer {
            if started, working == .load {
                working = nil
            }
        }
        do {
            let feed = try await api.send(Endpoint(.get, "/feed", as: Feed.self))
            guard number == newestLoad else {
                return
            }
            loadProblem = []
            guard changesBefore == changes else {
                return
            }
            // Turned into what the screen says at once: nothing else of an entry is kept (no time, no other id).
            entries = feed.entries.compactMap(Self.card(of:))
            isLoaded = true
        } catch {
            guard number == newestLoad else {
                return
            }
            if !isLoaded {
                loadProblem = [Phrase(.feedLoadFailed)] + [Problems.explain(error).message ?? Phrase(.problemUnexpected)]
            }
        }
    }

    /// The card of an entry, `nil` for one this version cannot tell.
    private static func card(of entry: FeedEntry) -> FeedCard? {
        guard let sentence = sentence(of: entry) else {
            return nil
        }
        let reactedBy: [ReactionLine] = entry.mine ? entry.reactions.compactMap { reacted in
            ReactionKey(rawValue: reacted.reaction).map { ReactionLine(reaction: $0, words: Phrase($0.reactedKey, .text(reacted.user.displayName))) }
        } : []
        return FeedCard(
            id: entry.id,
            sentence: sentence,
            mine: entry.mine,
            offers: entry.mine ? [] : ReactionKey.allCases,
            chosen: entry.myReaction.flatMap(ReactionKey.init(rawValue:)),
            reactedBy: reactedBy,
            earned: nil
        )
    }

    private static func sentence(of entry: FeedEntry) -> Phrase? {
        let name = PhraseArgument.text(entry.user.displayName)
        let mine = entry.mine
        switch entry.type {
        case "level_up":
            guard let level = entry.level else {
                return nil
            }
            return mine ? Phrase(.feedLevelUpMine, .number(level)) : Phrase(.feedLevelUp, name, .number(level))
        case "badge_earned":
            guard let badge = entry.badge.flatMap(BadgeKey.init(rawValue:)) else {
                return nil
            }
            return mine ? Phrase(.feedBadgeMine, .key(badge.nameKey)) : Phrase(.feedBadge, name, .key(badge.nameKey))
        case "duel_won":
            if let opponent = entry.opponent?.displayName {
                return mine ? Phrase(.feedDuelWonMine, .text(opponent)) : Phrase(.feedDuelWon, name, .text(opponent))
            }
            return mine ? Phrase(.feedDuelWonAnonymousMine) : Phrase(.feedDuelWonAnonymous, name)
        case "duel_draw":
            if let opponent = entry.opponent?.displayName {
                return mine ? Phrase(.feedDuelDrawMine, .text(opponent)) : Phrase(.feedDuelDraw, name, .text(opponent))
            }
            return mine ? Phrase(.feedDuelDrawAnonymousMine) : Phrase(.feedDuelDrawAnonymous, name)
        case "health_milestone":
            guard let milestone = entry.milestone.flatMap(HealthMilestoneKey.init(rawValue:)) else {
                return nil
            }
            return mine ? Phrase(.feedMilestoneMine, .key(milestone.nameKey)) : Phrase(.feedMilestone, name, .key(milestone.nameKey))
        default:
            return nil
        }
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
