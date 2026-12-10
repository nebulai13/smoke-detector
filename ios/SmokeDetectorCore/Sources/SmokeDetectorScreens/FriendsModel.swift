import Foundation
import Observation
import SmokeDetectorCore

/// The friends screen (slice 3; SRS FR-FRND-01 to FR-FRND-04, FR-GAME-09, FR-SOC-03, FR-SOC-04, NFR-09; HLD §4.7,
/// §6.2 "The friends screen", "The invite link", "Changed after the audits" 7; web: `web/src/app/useFriends.ts`,
/// `invite.ts`, `achievements.ts`, `web/src/screens/FriendsScreen.tsx`, `web/src/screens/friends/*`). The screen of
/// `Route.friends`. The view makes it when `AppModel.route` is `.friends`, for `app.account` (a new one for every visit
/// and every account), and calls `open()` once. The tests in `FriendsTests`, `FriendsAuditTests`, `FriendsSeenTests`,
/// `FriendsNudgeTests` and `InviteLinkTests` say exactly what it must do. NOT BUILT YET: the bodies below are
/// placeholders.
///
/// Everything goes through `app.services.api(for: accountId)`. Every request about another user names them in its
/// BODY (`UserReference`), never in its path. Words come from the app (`Phrase`), never from the server.
///
/// **Opening** (`open()`): loads `GET /friends`, `GET /me/invite` and `GET /friends/blocked` together and returns once
/// they have answered (or failed); `isLoaded` once all three answered. Only the newest load is shown: an older answer
/// that arrives late, or one that was asked before a change, does not replace what is shown. If they fail:
/// `loadProblem` (the words of `Problems.explain`) and "Try again" (`tryAgain()`); no lists. Then it takes the invite
/// link the app was opened with (`app.takeInvite()`, once): a broken one says `friends.linkBroken` in `message` and
/// sends nothing; a code is sent as by `send()`, and a code that was not sent (no connection, a refusal) is put into
/// `code`, to be sent again (nothing else has it now).
///
/// **The lists**: `incoming` ("<name> wants to be your friend.", `friends.incoming`), `friends` (`FriendCard`, in the
/// server's order), `outgoing` ("Waiting for <name>.", `friends.outgoing`), `blocked` (the name only); `invite` (the
/// user's own code and its link). An empty `friends` is "No friends yet…" (`friends.none`, the view's); an empty list
/// of requests or blocks is not shown at all.
///
/// **What a card holds** (`FriendCard`, FR-FRND-03, FR-GAME-09): the name, the level, the XP, the two CURRENT streaks,
/// the number of badges, the badges by key and the health milestones by key, each in the contract's order (`BadgeKey`,
/// `HealthMilestoneKey`) whatever order they arrive in, each once; a key this version does not know is left out, and
/// the number counts what is listed. Nothing else of a friend is kept by the model: not when the friendship began, not
/// the longest streaks, no time of anything (`FriendsSeenTests` looks at everything the model holds).
///
/// **Changes**, one at a time for the whole screen (`working` says which; `isBusy` while one is on its way, and then
/// every other action does nothing, a question cannot be asked either): `accept(userId:)` puts the friend of the
/// answer into `friends` by name (without regard to capitals) and takes the request out (`friends.nowFriends`);
/// `decline`, `withdraw` and `unblock` answer 204 and take the person out at once (`friends.declined`,
/// `friends.withdrawn`, `friends.unblocked` in `status`). Remove and block are asked first (`askToRemove(userId:)`,
/// `askToBlock(userId:)`; the question `question`, its words `questionWords`; `keep()` is the safe answer and what
/// dismissing it means, `confirm()` acts): remove takes the friend out (`friends.removed`); block takes the person out
/// of every list and loads all three lists again (the list of blocks is the server's; `friends.blocked`). "Get a new
/// code" is asked too (`askForNewCode()`): `POST /me/invite`, the new code replaces the old (`friends.renewed`).
/// Refusals in `message`: `invite_not_found`, `own_invite`, `already_friends`, `friend_limit_reached` (nothing
/// changes), `friend_not_found`, `friend_request_not_found`, `block_not_found` (the lists are loaded again), every other
/// error in the words of `Problems.explain`. A new action clears `message` and `status`.
///
/// **Adding by code** (`code`, `send()`): the code loses its spaces and dashes (any kind) and is put in capitals, then
/// checked before anything is sent, each problem with its own words in `codeProblem`: empty (`friends.codeRequired`),
/// not 10 letters and digits (`friends.codeFormat`), one of 0, 1, I or O (`friends.codeAmbiguous`). `pending` says
/// `friends.requestSent`, `accepted` `friends.nowFriends`, both in `status`; the lists are loaded again and `code` is
/// emptied. After a refusal the code stays. A 422 on the field `code` is said as `friends.codeFormat`.
///
/// **Nudging** (FR-SOC-03, FR-SOC-04): `nudge(userId:)`, `POST /friends/nudge`, in the one lane. 204: the card's
/// `nudgeNote` is `friends.nudged` (never that it arrived); `409 already_nudged`: `friends.alreadyNudged`; in both
/// cases no second nudge is offered in this visit (`nudgeNote` set). A 429 is the daily limit of reactions and nudges
/// (`social.limit`, not a wait in minutes) and the nudge stays offered; `friend_not_found` says so and loads the lists
/// again; no connection says so and the nudge stays offered. What was nudged is held for this visit only.
///
/// The view's job (hand checks, `ios/README.md`): the share sheet with `invite.url`, the alerts of `question`, the
/// focus (after a change whose button is gone on the heading "Your friends", after a nudge on its sentence, after a
/// refused code on the field), `friends.level` and `friends.xp` with `%lld` grouped (`1,250 XP`), the field's
/// keyboard (no autocorrection, capitals).
@MainActor
@Observable
public final class FriendsModel {
    @ObservationIgnored public let app: AppModel
    /// The account of this screen: the one loaded when it was made. Never shown.
    @ObservationIgnored public let accountId: String

    /// All three lists have been loaded at least once in this visit.
    public private(set) var isLoaded = false
    /// The lists could not be loaded: why. "Try again" is offered.
    public private(set) var loadProblem: Phrase?
    /// "Requests to you".
    public private(set) var incoming: [PersonRow] = []
    /// "Your friends".
    public private(set) var friends: [FriendCard] = []
    /// "Your requests".
    public private(set) var outgoing: [PersonRow] = []
    /// "Blocked".
    public private(set) var blocked: [PersonRow] = []
    /// "Your invite": the user's own code and its link (for the share sheet).
    public private(set) var invite: Invite?
    /// What went wrong at the last action (an alert); `nil` when nothing did.
    public private(set) var message: Phrase?
    /// What the last action did (the status region); `nil` otherwise.
    public private(set) var status: Phrase?
    /// The action on its way; `nil` when none is.
    public private(set) var working: FriendsWork?
    /// The field "Invite code of a friend". Changing it clears `codeProblem`.
    public var code = ""
    /// What is wrong with the code (at the field); `nil` otherwise.
    public private(set) var codeProblem: Phrase?
    /// The question asked (an alert); `nil` when none is.
    public private(set) var question: FriendsQuestion?

    /// `nil` when no account is loaded (`app.account`): the friends screen is the screen of an account.
    public init?(app: AppModel) {
        // NOT BUILT YET: `nil` without `app.account`, the account's id otherwise.
        self.app = app
        accountId = ""
    }

    // MARK: - What the view shows

    /// An action is on its way: every other is disabled (questions too).
    public var isBusy: Bool {
        false // NOT BUILT YET
    }

    /// The words of `question`: its title, its text, the safe answer and the one that acts.
    public var questionWords: QuestionWords? {
        nil // NOT BUILT YET
    }

    // MARK: - Actions

    public func open() async {
        // NOT BUILT YET
    }

    /// "Try again" after the lists could not be loaded.
    public func tryAgain() async {
        // NOT BUILT YET
    }

    public func accept(userId: String) async {
        // NOT BUILT YET
    }

    public func decline(userId: String) async {
        // NOT BUILT YET
    }

    /// "Take back" an own request.
    public func withdraw(userId: String) async {
        // NOT BUILT YET
    }

    public func unblock(userId: String) async {
        // NOT BUILT YET
    }

    public func nudge(userId: String) async {
        // NOT BUILT YET
    }

    /// "Remove <name>": asks first.
    public func askToRemove(userId: String) {
        // NOT BUILT YET
    }

    /// "Block <name>" (a friend, or somebody with a request in either direction): asks first.
    public func askToBlock(userId: String) {
        // NOT BUILT YET
    }

    /// "Get a new code": asks first.
    public func askForNewCode() {
        // NOT BUILT YET
    }

    /// The safe answer to `question` ("Keep Bob", "Do not block", "Keep the code"), also when it is dismissed.
    public func keep() {
        // NOT BUILT YET
    }

    /// The answer that acts ("Remove", "Block", "Get a new code").
    public func confirm() async {
        // NOT BUILT YET
    }

    /// "Send the request" with `code`.
    public func send() async {
        // NOT BUILT YET
    }
}

/// What a friend's card shows (FR-FRND-03, FR-GAME-09), and nothing more.
public struct FriendCard: Equatable, Sendable {
    /// For the actions; never shown.
    public var userId: String
    public var name: String
    /// `friends.level`.
    public var level: Phrase
    /// `friends.xp`.
    public var xp: Phrase
    /// `friends.checkInStreak` with the current streak.
    public var checkInStreak: Phrase
    /// `friends.underLimitStreak` with the current streak.
    public var underLimitStreak: Phrase
    /// `friends.badges` with the number of `badges`.
    public var badgeCount: Phrase
    /// The badges this version knows, in the contract's order, each once ("<name>’s badges": `friends.badgesOf`).
    public var badges: [BadgeKey]
    /// The milestones this version knows, in the contract's order, each once ("Health milestones <name> reached":
    /// `friends.milestonesOf`, each by its time only: `HealthMilestoneKey.timeKey`). Empty: nothing at all is said.
    public var milestones: [HealthMilestoneKey]
    /// `nil` while "Nudge" is offered; `friends.nudged` or `friends.alreadyNudged` in its place after a nudge.
    public var nudgeNote: Phrase?

    public init(userId: String, name: String, level: Phrase, xp: Phrase, checkInStreak: Phrase, underLimitStreak: Phrase, badgeCount: Phrase, badges: [BadgeKey], milestones: [HealthMilestoneKey], nudgeNote: Phrase?) {
        self.userId = userId
        self.name = name
        self.level = level
        self.xp = xp
        self.checkInStreak = checkInStreak
        self.underLimitStreak = underLimitStreak
        self.badgeCount = badgeCount
        self.badges = badges
        self.milestones = milestones
        self.nudgeNote = nudgeNote
    }
}

/// A person of "Requests to you", "Your requests" or "Blocked": the name and nothing else.
public struct PersonRow: Equatable, Sendable {
    /// For the actions; never shown.
    public var userId: String
    public var name: String
    /// `friends.incoming` or `friends.outgoing`; `nil` for a block (the name alone).
    public var line: Phrase?

    public init(userId: String, name: String, line: Phrase?) {
        self.userId = userId
        self.name = name
        self.line = line
    }
}

/// The action of the friends screen on its way (its button is busy).
public enum FriendsWork: Equatable, Sendable {
    case load
    case send
    case renew
    case accept(userId: String)
    case decline(userId: String)
    case withdraw(userId: String)
    case remove(userId: String)
    case block(userId: String)
    case unblock(userId: String)
    case nudge(userId: String)
}

/// A question of the friends screen.
public enum FriendsQuestion: Equatable, Sendable {
    case remove(userId: String, name: String)
    case block(userId: String, name: String)
    case renewCode
    // slice 4 (the audit of slice 3, I3): a friend request from a LINK is sent only after the user confirmed it (any
    // app or web page can open the app's link). Words: `friends.linkQuestion`, `friends.linkQuestionText` with the
    // code, `friends.linkKeep` (the safe answer: the invite is dropped), `friends.send` (sends it). See
    // `FriendsModel.inviteArrived()`.
    case sendInvite(code: String)
}

/// The words of a question (an alert): title, text, the safe answer, the answer that acts.
public struct QuestionWords: Equatable, Sendable {
    public var title: Phrase
    public var text: Phrase
    public var keep: Phrase
    public var act: Phrase

    public init(title: Phrase, text: Phrase, keep: Phrase, act: Phrase) {
        self.title = title
        self.text = text
        self.keep = keep
        self.act = act
    }
}

/// An invite link the app was opened with (`<app>/invite#<code>`), held in memory by `AppModel` until the friends
/// screen takes it. `code` is `nil` for a link whose code cannot be sent ("broken").
public struct HeldInvite: Equatable, Sendable {
    public var code: String?

    public init(code: String?) {
        self.code = code
    }
}

/// The invite code of a friend (FR-FRND-01; HLD §4.7; web: `invite.ts`): ten characters out of
/// `23456789ABCDEFGHJKLMNPQRSTUVWXYZ`.
public enum InviteCode {
    /// What is wrong with a (normalized) code.
    public enum Problem: Equatable, Sendable {
        case required
        case format
        case ambiguous
    }

    /// Without the spaces a chat program adds and the dashes a careful friend puts in (anywhere, of any kind), in
    /// capitals.
    public static func normalize(_ typed: String) -> String {
        typed // NOT BUILT YET
    }

    /// `nil` when the code can be sent.
    public static func check(_ code: String) -> Problem? {
        nil // NOT BUILT YET
    }

    /// The code of an invite link (`https://<app>/invite#K7M2QX9RTB`): `.some(code)` for a link to `/invite` whose
    /// fragment is a code that can be sent, `.some(nil)` for a link to `/invite` without one (broken), `nil` for a link
    /// that is no invite link.
    public static func code(ofLink url: URL) -> String?? {
        nil // NOT BUILT YET
    }
}

extension BadgeKey {
    /// `badges.name.<key>`.
    public var nameKey: TextKey {
        .commonLoading // NOT BUILT YET
    }
}

extension HealthMilestoneKey {
    /// `milestones.time.<key>`: the time alone ("2 weeks"), nothing about the body (LEG-04).
    public var timeKey: TextKey {
        .commonLoading // NOT BUILT YET
    }
}
