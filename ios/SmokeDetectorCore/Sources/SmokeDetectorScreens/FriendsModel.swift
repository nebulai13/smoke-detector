import Foundation
import Observation
import SmokeDetectorCore

/// The friends screen (slice 3; SRS FR-FRND-01 to FR-FRND-04, FR-GAME-09, FR-SOC-03, FR-SOC-04, NFR-09; HLD §4.7,
/// §6.2 "The friends screen", "The invite link", "Changed after the audits" 7; web: `web/src/app/useFriends.ts`,
/// `invite.ts`, `achievements.ts`, `web/src/screens/FriendsScreen.tsx`, `web/src/screens/friends/*`). The screen of
/// `Route.friends`. The view makes it when `AppModel.route` is `.friends`, for `app.account` (a new one for every visit
/// and every account), and calls `open()` once. The tests in `FriendsTests`, `FriendsAuditTests`, `FriendsSeenTests`,
/// `FriendsNudgeTests` and `InviteLinkTests` say exactly what it must do.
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
    public var code = "" {
        didSet { if code != oldValue { codeProblem = nil } }
    }
    /// What is wrong with the code (at the field); `nil` otherwise.
    public private(set) var codeProblem: Phrase?
    /// The question asked (an alert); `nil` when none is.
    public private(set) var question: FriendsQuestion?

    /// The number of the newest load (only its answer is shown) and of the changes made since the lists were shown (an
    /// answer asked before a change does not replace what the change did).
    @ObservationIgnored private var newestLoad = 0
    @ObservationIgnored private var changes = 0
    /// The friends nudged in this visit, and what was said in place of their button.
    @ObservationIgnored private var nudged: [String: Phrase] = [:]

    /// `nil` when no account is loaded (`app.account`): the friends screen is the screen of an account.
    public init?(app: AppModel) {
        guard let account = app.account else {
            return nil
        }
        self.app = app
        accountId = account.id
    }

    // MARK: - What the view shows

    /// An action is on its way: every other is disabled (questions too).
    public var isBusy: Bool {
        working != nil
    }

    /// The words of `question`: its title, its text, the safe answer and the one that acts.
    public var questionWords: QuestionWords? {
        switch question {
        case let .remove(_, name):
            return QuestionWords(
                title: Phrase(.friendsRemoveQuestion, .text(name)),
                text: Phrase(.friendsRemoveText, .text(name)),
                keep: Phrase(.friendsRemoveKeep, .text(name)),
                act: Phrase(.friendsRemove)
            )
        case let .block(_, name):
            return QuestionWords(
                title: Phrase(.friendsBlockQuestion, .text(name)),
                text: Phrase(.friendsBlockText, .text(name), .text(name)),
                keep: Phrase(.friendsBlockKeep),
                act: Phrase(.friendsBlock)
            )
        case .renewCode:
            return QuestionWords(title: Phrase(.friendsRenewQuestion), text: Phrase(.friendsRenewText), keep: Phrase(.friendsRenewKeep), act: Phrase(.friendsRenew))
        case let .sendInvite(code):
            return QuestionWords(title: Phrase(.friendsLinkQuestion), text: Phrase(.friendsLinkQuestionText, .text(code)), keep: Phrase(.friendsLinkKeep), act: Phrase(.friendsSend))
        case nil:
            return nil
        }
    }

    // MARK: - Actions

    public func open() async {
        // A new visit: a link kept unanswered on the last one may ask again (see `keep()`).
        app.inviteAnswered()
        await load()
        // The invite link the app was opened with, once: asked about, never sent without a yes (I3).
        askAboutHeldInvite()
    }

    /// "Try again" after the lists could not be loaded.
    public func tryAgain() async {
        await load()
    }

    public func accept(userId: String) async {
        guard begin(.accept(userId: userId)) else {
            return
        }
        defer { endWork() }
        do {
            let added = try await api.send(Endpoint(.post, "/friends/requests/accept", body: UserReference(userId: userId), as: Friend.self))
            change {
                incoming.removeAll { $0.userId == userId }
                friends.removeAll { $0.userId == userId }
                friends.append(card(of: added))
                friends.sort { $0.name.compare($1.name, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedAscending }
            }
            status = Phrase(.friendsNowFriends, .text(added.user.displayName))
        } catch {
            await refused(error, about: userId)
        }
    }

    public func decline(userId: String) async {
        await simple("/friends/requests/decline", .decline(userId: userId), userId: userId, done: .friendsDeclined) {
            $0.incoming.removeAll { $0.userId == userId }
        }
    }

    /// "Take back" an own request.
    public func withdraw(userId: String) async {
        await simple("/friends/requests/withdraw", .withdraw(userId: userId), userId: userId, done: .friendsWithdrawn) {
            $0.outgoing.removeAll { $0.userId == userId }
        }
    }

    public func unblock(userId: String) async {
        await simple("/friends/unblock", .unblock(userId: userId), userId: userId, done: .friendsUnblocked) {
            $0.blocked.removeAll { $0.userId == userId }
        }
    }

    public func nudge(userId: String) async {
        guard begin(.nudge(userId: userId)) else {
            return
        }
        defer { endWork() }
        let name = nameOf(userId)
        do {
            _ = try await api.send(Endpoint(.post, "/friends/nudge", body: UserReference(userId: userId), as: NoContent.self))
            // That it was sent, never that it arrived (the server does not say, on purpose).
            setNudgeNote(Phrase(.friendsNudged, .text(name), .text(name)), of: userId)
        } catch let problem as APIProblem where problem.type == "already_nudged" {
            setNudgeNote(Phrase(.friendsAlreadyNudged, .text(name)), of: userId)
        } catch let problem as APIProblem where problem.status == 429 {
            // The daily limit of reactions and nudges, not a wait in minutes. The nudge stays offered.
            message = Phrase(.socialLimit)
        } catch {
            await refused(error, about: userId)
        }
    }

    /// "Remove <name>": asks first.
    public func askToRemove(userId: String) {
        guard !isBusy, let friend = friends.first(where: { $0.userId == userId }) else {
            return
        }
        question = .remove(userId: userId, name: friend.name)
    }

    /// "Block <name>" (a friend, or somebody with a request in either direction): asks first.
    public func askToBlock(userId: String) {
        guard !isBusy else {
            return
        }
        let name = friends.first { $0.userId == userId }?.name
            ?? incoming.first { $0.userId == userId }?.name
            ?? outgoing.first { $0.userId == userId }?.name
        guard let name else {
            return
        }
        question = .block(userId: userId, name: name)
    }

    /// "Get a new code": asks first.
    public func askForNewCode() {
        guard !isBusy else {
            return
        }
        question = .renewCode
    }

    /// The safe answer to `question` ("Keep Bob", "Do not block", "Keep the code"), also when it is dismissed.
    ///
    /// Not sending drops the invite, and its code is put nowhere. Until the screen is opened again the same link
    /// delivered once more asks nothing: SwiftUI's alert clears the question through its binding BEFORE the button that
    /// sends runs (`confirm(_:)`), and a second delivery of the link in between must not ask twice (G8). An invite
    /// that arrived while another question was open is asked about now.
    public func keep() {
        question = nil
        askAboutHeldInvite()
    }

    /// Sets the question (only `askAboutHeldInvite` and the `ask…` actions do).
    func ask(_ asked: FriendsQuestion) {
        question = asked
    }

    /// Takes the invite the app holds (once) and asks about it (I3); a broken link says so and asks nothing.
    func askAboutHeldInvite() {
        guard question == nil, !isBusy, let held = app.takeInvite() else {
            return
        }
        guard let invited = held.code else {
            message = Phrase(.friendsLinkBroken)
            return
        }
        question = .sendInvite(code: invited)
    }

    /// The answer that acts ("Remove", "Block", "Get a new code").
    public func confirm() async {
        guard let asked = question else {
            return
        }
        await confirm(asked)
    }

    /// The answer that acts, for the question the alert showed. The view takes the question when its button is
    /// tapped (the alert's binding may already have cleared `question` by the time a task runs).
    public func confirm(_ asked: FriendsQuestion) async {
        question = nil
        switch asked {
        case let .remove(userId, _):
            await simple("/friends/remove", .remove(userId: userId), userId: userId, done: .friendsRemoved) {
                $0.friends.removeAll { $0.userId == userId }
            }
        case let .block(userId, name):
            guard begin(.block(userId: userId)) else {
                return
            }
            defer { endWork() }
            do {
                _ = try await api.send(Endpoint(.post, "/friends/block", body: UserReference(userId: userId), as: NoContent.self))
                change {
                    friends.removeAll { $0.userId == userId }
                    incoming.removeAll { $0.userId == userId }
                    outgoing.removeAll { $0.userId == userId }
                }
                status = Phrase(.friendsBlocked, .text(name))
                // The list of blocks is the server's.
                await load(asWork: false)
            } catch {
                await refused(error, about: userId)
            }
        case .renewCode:
            guard begin(.renew) else {
                return
            }
            defer { endWork() }
            do {
                let renewed = try await api.send(Endpoint(.post, "/me/invite", as: Invite.self))
                change { invite = renewed }
                status = Phrase(.friendsRenewed)
            } catch {
                await refused(error, about: nil)
            }
        case let .sendInvite(invited):
            // Confirmed by the user (I3): sent as a typed code is; one that could not be sent stays in the field.
            app.inviteAnswered()
            code = invited
            await send()
        }
    }

    /// "Send the request" with `code`.
    public func send() async {
        guard !isBusy else {
            return
        }
        let normalized = InviteCode.normalize(code)
        if let problem = InviteCode.check(normalized) {
            message = nil
            status = nil
            codeProblem = Self.words(of: problem)
            return
        }
        guard begin(.send) else {
            return
        }
        defer { endWork() }
        do {
            let sent = try await api.send(Endpoint(.post, "/friends/requests", body: InviteCodeRequest(code: normalized), as: FriendRequestSent.self))
            let name = sent.user.displayName
            status = sent.status == "accepted" ? Phrase(.friendsNowFriends, .text(name)) : Phrase(.friendsRequestSent, .text(name), .text(name))
            code = ""
            await load(asWork: false)
        } catch let problem as APIProblem where problem.status == 422 && (problem.errors ?? []).contains(where: { $0.field == "code" }) {
            codeProblem = Phrase(.friendsCodeFormat)
        } catch {
            await refused(error, about: nil)
        }
    }

    // MARK: - Inside

    private var api: API {
        app.services.api(for: accountId)
    }

    /// Starts an action when none is on its way; a new action clears what the last one said.
    private func begin(_ work: FriendsWork) -> Bool {
        guard working == nil else {
            return false
        }
        working = work
        message = nil
        status = nil
        return true
    }

    /// Ends the action on its way; an invite link that arrived meanwhile is asked about now (G8).
    private func endWork() {
        working = nil
        askAboutHeldInvite()
    }

    /// A change of the lists after an answer that says what changed.
    private func change(_ body: () -> Void) {
        if isLoaded {
            changes += 1
        }
        body()
    }

    /// A request about one user that answers 204, and what it changes.
    private func simple(_ path: String, _ work: FriendsWork, userId: String, done: TextKey, _ apply: (FriendsModel) -> Void) async {
        guard begin(work) else {
            return
        }
        defer { endWork() }
        let name = nameOf(userId)
        do {
            _ = try await api.send(Endpoint(.post, path, body: UserReference(userId: userId), as: NoContent.self))
            change { apply(self) }
            status = Phrase(done, .text(name))
        } catch {
            await refused(error, about: userId)
        }
    }

    /// Loads all three lists together; only the newest load is shown, and not when the lists changed meanwhile.
    private func load(asWork: Bool = true) async {
        newestLoad += 1
        let number = newestLoad
        let changesBefore = changes
        let started = asWork && working == nil
        if started {
            working = .load
        }
        defer {
            if started, working == .load {
                working = nil
            }
        }
        let api = self.api
        do {
            async let overview = api.send(Endpoint(.get, "/friends", as: FriendOverview.self))
            async let own = api.send(Endpoint(.get, "/me/invite", as: Invite.self))
            async let blocks = api.send(Endpoint(.get, "/friends/blocked", as: BlockedUserList.self))
            let (lists, invited, blockedList) = try await (overview, own, blocks)
            guard number == newestLoad else {
                return
            }
            loadProblem = nil
            guard changesBefore == changes else {
                return
            }
            // Turned into what the screen shows at once: nothing else of another user is kept.
            incoming = lists.incoming.map { PersonRow(userId: $0.user.userId, name: $0.user.displayName, line: Phrase(.friendsIncoming, .text($0.user.displayName))) }
            friends = lists.friends.map(card(of:))
            outgoing = lists.outgoing.map { PersonRow(userId: $0.user.userId, name: $0.user.displayName, line: Phrase(.friendsOutgoing, .text($0.user.displayName))) }
            blocked = blockedList.blocked.map { PersonRow(userId: $0.user.userId, name: $0.user.displayName, line: nil) }
            invite = invited
            isLoaded = true
        } catch {
            guard number == newestLoad else {
                return
            }
            if !isLoaded {
                loadProblem = Problems.explain(error).message ?? Phrase(.problemUnexpected)
            }
        }
    }

    /// The card of a friend: what it shows and nothing more.
    private func card(of friend: Friend) -> FriendCard {
        let badges = BadgeKey.allCases.filter { friend.badges.contains($0.rawValue) }
        let milestones = HealthMilestoneKey.allCases.filter { friend.healthMilestones.contains($0.rawValue) }
        return FriendCard(
            userId: friend.user.userId,
            name: friend.user.displayName,
            level: Phrase(.friendsLevel, .number(friend.level)),
            xp: Phrase(.friendsXp, .number(friend.xp)),
            checkInStreak: Phrase(.friendsCheckInStreak, .number(friend.checkInStreak.current)),
            underLimitStreak: Phrase(.friendsUnderLimitStreak, .number(friend.underLimitStreak.current)),
            badgeCount: Phrase(.friendsBadges, .number(badges.count)),
            badges: badges,
            milestones: milestones,
            nudgeNote: nudged[friend.user.userId]
        )
    }

    private func setNudgeNote(_ note: Phrase, of userId: String) {
        nudged[userId] = note
        if let index = friends.firstIndex(where: { $0.userId == userId }) {
            friends[index].nudgeNote = note
        }
    }

    /// The name of somebody in one of the lists.
    private func nameOf(_ userId: String) -> String {
        friends.first { $0.userId == userId }?.name
            ?? incoming.first { $0.userId == userId }?.name
            ?? outgoing.first { $0.userId == userId }?.name
            ?? blocked.first { $0.userId == userId }?.name
            ?? ""
    }

    /// A refusal in the words of the app; the refusals that say the lists are out of date load them again.
    private func refused(_ error: any Error, about userId: String?) async {
        let name = userId.map(nameOf) ?? ""
        switch (error as? APIProblem)?.type {
        case "invite_not_found":
            message = Phrase(.friendsProblemInviteNotFound)
        case "own_invite":
            message = Phrase(.friendsProblemOwnInvite)
        case "already_friends":
            message = Phrase(.friendsProblemAlreadyFriends)
        case "friend_limit_reached":
            message = Phrase(.friendsProblemLimit)
        case "friend_not_found":
            message = Phrase(.friendsProblemFriendGone, .text(name))
            await load(asWork: false)
        case "friend_request_not_found":
            message = Phrase(.friendsProblemRequestGone)
            await load(asWork: false)
        case "block_not_found":
            message = Phrase(.friendsProblemBlockGone, .text(name))
            await load(asWork: false)
        default:
            message = Problems.explain(error).message ?? Phrase(.problemUnexpected)
        }
    }

    private static func words(of problem: InviteCode.Problem) -> Phrase {
        switch problem {
        case .required: Phrase(.friendsCodeRequired)
        case .format: Phrase(.friendsCodeFormat)
        case .ambiguous: Phrase(.friendsCodeAmbiguous)
        }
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

    /// The characters a code is made of.
    private static let alphabet = Set("23456789ABCDEFGHJKLMNPQRSTUVWXYZ")

    /// Without the spaces a chat program adds and the dashes a careful friend puts in (anywhere, of any kind), in
    /// capitals.
    public static func normalize(_ typed: String) -> String {
        var kept = String.UnicodeScalarView()
        for scalar in typed.unicodeScalars {
            let isDash = scalar.properties.generalCategory == .dashPunctuation || scalar == "\u{2212}"
            if isDash || scalar.properties.isWhitespace {
                continue
            }
            kept.append(scalar)
        }
        return String(kept).uppercased()
    }

    /// `nil` when the code can be sent.
    public static func check(_ code: String) -> Problem? {
        if code.isEmpty {
            return .required
        }
        let lettersAndDigits = code.unicodeScalars.allSatisfy { ("A"..."Z").contains($0) || ("0"..."9").contains($0) }
        guard code.unicodeScalars.count == 10, lettersAndDigits else {
            return .format
        }
        return code.allSatisfy(alphabet.contains) ? nil : .ambiguous
    }

    /// The code of an invite link (`https://<app>/invite#K7M2QX9RTB`, or the app's own scheme
    /// `smokedetector://invite#K7M2QX9RTB`): `.some(code)` for a link to `/invite` whose fragment is a code that can be
    /// sent, `.some(nil)` for a link to `/invite` without one (broken), `nil` for a link that is no invite link.
    public static func code(ofLink url: URL) -> String?? {
        let components = URLComponents(url: url, resolvingAgainstBaseURL: false)
        let path = components?.path ?? ""
        let isInvite: Bool
        switch components?.scheme?.lowercased() {
        case "https":
            isInvite = path == "/invite" || path == "/invite/"
        case "smokedetector":
            isInvite = components?.host?.lowercased() == "invite" && (path.isEmpty || path == "/")
        default:
            isInvite = false
        }
        guard isInvite else {
            return nil
        }
        let fragment = (components?.fragment ?? "").removingPercentEncoding ?? ""
        let code = normalize(fragment)
        return .some(check(code) == nil ? code : nil)
    }
}

extension BadgeKey {
    /// `badges.name.<key>`.
    public var nameKey: TextKey {
        TextKey(rawValue: "badges.name.\(rawValue)") ?? .commonLoading
    }
}

extension HealthMilestoneKey {
    /// `milestones.time.<key>`: the time alone ("2 weeks"), nothing about the body (LEG-04).
    public var timeKey: TextKey {
        TextKey(rawValue: "milestones.time.\(rawValue)") ?? .commonLoading
    }
}
