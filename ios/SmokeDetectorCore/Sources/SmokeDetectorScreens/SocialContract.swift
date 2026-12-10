import SmokeDetectorCore

// The shapes of `api/openapi.yaml` the friends, duels and leagues screens need (slice 3), written by hand like the
// others (`Contract.swift`, `DashboardContract.swift`). Decoded only: a screen model turns them into what its screen
// shows at once and keeps nothing of another user that the screen must not show (see the models).
//
// The calls (every id of a person or a duel travels in the BODY, never in a path: HLD §4.7, §4.8):
// - Friends: `GET /friends` (`FriendOverview`), `GET /me/invite` and `POST /me/invite` (no body; `Invite`),
//   `GET /friends/blocked` (`BlockedUserList`), `POST /friends/requests` (`InviteCodeRequest`; `FriendRequestSent`),
//   `POST /friends/requests/accept` (`UserReference`; `Friend`), `POST /friends/requests/decline`,
//   `/friends/requests/withdraw`, `/friends/remove`, `/friends/block`, `/friends/unblock`, `/friends/nudge`
//   (`UserReference`; 204).
// - Duels: `GET /duels` (`DuelList`), `POST /duels` (`DuelProposal`; 201 `Duel`), `POST /duels/accept`
//   (`DuelReference`; `Duel`), `POST /duels/decline`, `/duels/cancel` (`DuelReference`; 204), `POST /duels/show`
//   (`DuelReference`; `DuelDetail`).
// - Leagues: `GET /leagues?type=<LeagueType>&period=<current|key>` (`League`; 404 `league_not_found`, 409
//   `plan_required`), `GET /leagues/xp` (`XpLeague`).
//
// Keys a newer server may add (badges, milestones, statuses, levels) are kept as text, so that an answer with one this
// version does not know still decodes; the screens leave such a key out.

// MARK: - Friends

/// `Friend`: a friend and the aggregates friends see of each other (FR-FRND-03), as stored when the friend's last day
/// became final.
public struct Friend: Codable, Equatable, Sendable {
    public var user: PublicUser
    /// When the friendship began. Not shown (HLD §6.2 "Not built yet").
    public var since: String
    public var level: Int
    public var xp: Int
    public var checkInStreak: Streak
    public var underLimitStreak: Streak
    /// `BadgeKey`s as text (a newer server may send one this version does not know).
    public var badges: [String]
    /// `HealthMilestoneKey`s as text, as far as the friend's setting lets friends see them (FR-GAME-09).
    public var healthMilestones: [String]
}

/// `FriendRequest`.
public struct FriendRequest: Codable, Equatable, Sendable {
    public var user: PublicUser
    public var requestedAt: String
}

/// `FriendOverview`: friends by name, requests oldest first.
public struct FriendOverview: Codable, Equatable, Sendable {
    public var friends: [Friend]
    public var incoming: [FriendRequest]
    public var outgoing: [FriendRequest]
}

/// `Invite`: the user's own invite code and the link the server built (`<app>/invite#<code>`).
public struct Invite: Codable, Equatable, Sendable {
    public var code: String
    public var url: String
}

/// An entry of `BlockedUserList`.
public struct BlockedUser: Codable, Equatable, Sendable {
    public var user: PublicUser
    public var blockedAt: String
}

/// `BlockedUserList`: only the one who blocked sees the block.
public struct BlockedUserList: Codable, Equatable, Sendable {
    public var blocked: [BlockedUser]
}

/// `FriendRequestSent`: `status` is `pending` or `accepted` (the other one had asked already).
public struct FriendRequestSent: Codable, Equatable, Sendable {
    public var status: String
    public var user: PublicUser
}

/// `FriendRequestRequest`: the body of `POST /friends/requests`.
public struct InviteCodeRequest: Codable, Equatable, Sendable {
    public var code: String

    public init(code: String) {
        self.code = code
    }
}

/// `UserReference`: the body of every request about another user.
public struct UserReference: Codable, Equatable, Sendable {
    public var userId: String

    public init(userId: String) {
        self.userId = userId
    }
}

/// `BadgeKey`, in the contract's order: the order in which a friend's badges are shown, whatever order they arrive in
/// (an order of arrival could say which came first).
public enum BadgeKey: String, Codable, Sendable, CaseIterable {
    case firstCheckIn = "first_check_in"
    case firstSmokeFreeDay = "first_smoke_free_day"
    case checkInStreak7 = "check_in_streak_7"
    case checkInStreak30 = "check_in_streak_30"
    case checkInStreak100 = "check_in_streak_100"
    case checkInStreak365 = "check_in_streak_365"
    case underLimitStreak7 = "under_limit_streak_7"
    case underLimitStreak30 = "under_limit_streak_30"
    case limitHalved = "limit_halved"
    case targetReached = "target_reached"
    case firstDuelWon = "first_duel_won"
    case fiveDuelsWon = "five_duels_won"
    case leagueChampionWeek = "league_champion_week"
    case leagueChampionMonth = "league_champion_month"
    case leagueChampionQuarter = "league_champion_quarter"
    case leagueChampionHalfYear = "league_champion_half_year"
    case cheerleader
}

/// `HealthMilestoneKey`, in the contract's order (by the time since the last session).
public enum HealthMilestoneKey: String, Codable, Sendable, CaseIterable {
    case heartRate = "heart_rate"
    case carbonMonoxide = "carbon_monoxide"
    case circulation
    case breathing
    case heartDiseaseHalved = "heart_disease_halved"
    case stroke
    case lungCancerHalved = "lung_cancer_halved"
    case heartDiseaseGone = "heart_disease_gone"
}

// MARK: - Duels

/// `DuelPeriod`: the four lengths of a duel, in days.
public enum DuelPeriod: Int, Codable, Sendable, CaseIterable {
    case week = 7
    case month = 30
    case quarter = 90
    case halfYear = 180
}

/// `Standing`: where the user stands against the other one, over the days final for both.
public enum Standing: String, Codable, Sendable, CaseIterable {
    case ahead
    case level
    case behind
}

/// `DuelDayLevel`: how a duel day went, never as a number.
public enum DuelDayLevel: String, Codable, Sendable, CaseIterable {
    case smokeFree = "smoke_free"
    case wellUnder = "well_under"
    case under
    case notUnder = "not_under"
}

/// `DuelSide`. Of the opponent while a duel runs `reductionPercent` is `null`; the screen shows of the opponent's side
/// only `countedDays` then (HLD §6.2 "What is shown of the other side").
public struct DuelSide: Codable, Equatable, Sendable {
    public var reductionPercent: Int?
    public var smokeFreeDays: Int
    public var checkIns: Int
    public var countedDays: Int
}

/// `Duel`. `status`, `standing` and `outcome` as text (`DuelStatus`, `Standing`, `won`/`draw`/`lost`).
public struct Duel: Codable, Equatable, Sendable {
    public var id: String
    public var status: String
    public var periodDays: Int
    /// `true` when the user proposed the duel.
    public var challenger: Bool
    /// `nil` when the two are not friends any more, or the account is gone.
    public var opponent: PublicUser?
    public var createdAt: String
    /// Until when a proposal can be accepted (an instant).
    public var expiresAt: String
    public var startsOn: String?
    public var endsOn: String?
    public var mine: DuelSide?
    public var theirs: DuelSide?
    public var standing: String?
    public var outcome: String?
    public var xp: Int?
    public var provisional: Bool
}

/// `DuelList`: newest first.
public struct DuelList: Codable, Equatable, Sendable {
    public var duels: [Duel]
}

/// A day of `DuelDetail.days`. The levels as text (`DuelDayLevel`); `nil` while the day does not count yet (own side)
/// or is not final (the opponent's).
public struct DuelDay: Codable, Equatable, Sendable {
    public var day: Int
    public var mine: String?
    public var theirs: String?
}

/// `DuelDetail`.
public struct DuelDetail: Codable, Equatable, Sendable {
    public var duel: Duel
    public var days: [DuelDay]
}

/// `DuelProposal`: the body of `POST /duels`.
public struct DuelProposal: Codable, Equatable, Sendable {
    public var opponentId: String
    public var periodDays: Int

    public init(opponentId: String, periodDays: Int) {
        self.opponentId = opponentId
        self.periodDays = periodDays
    }
}

/// `DuelReference`: the body of every request about one duel.
public struct DuelReference: Codable, Equatable, Sendable {
    public var duelId: String

    public init(duelId: String) {
        self.duelId = duelId
    }
}

// MARK: - Leagues

/// `LeaguePeriodType`: the value of the query parameter `type`.
public enum LeagueType: String, Codable, Sendable, CaseIterable {
    case week
    case month
    case quarter
    case halfYear = "half_year"
}

/// `LeagueEntry`. While the league is not `final`, a friend has a `standing` and neither a rank nor a percentage (and
/// the screen shows none even when one is sent).
public struct LeagueEntry: Codable, Equatable, Sendable {
    public var rank: Int?
    public var standing: String?
    public var user: PublicUser
    public var you: Bool
    public var reductionPercent: Int?
    public var smokeFreeDays: Int?
    public var checkIns: Int?
    public var countedDays: Int?
}

/// `LeagueAward`: the user's stored rank and reward.
public struct LeagueAward: Codable, Equatable, Sendable {
    public var rank: Int
    public var participants: Int
    public var xp: Int
}

/// `League`.
public struct League: Codable, Equatable, Sendable {
    public var type: String
    public var period: String
    public var startsOn: String
    public var endsOn: String
    public var final: Bool
    public var entries: [LeagueEntry]
    public var award: LeagueAward?
}

/// An entry of `XpLeague`.
public struct XpEntry: Codable, Equatable, Sendable {
    public var rank: Int
    public var user: PublicUser
    public var you: Bool
    public var xp: Int
}

/// `XpLeague`: the XP of the user's current ISO week, most first.
public struct XpLeague: Codable, Equatable, Sendable {
    public var period: String
    public var startsOn: String
    public var endsOn: String
    public var entries: [XpEntry]
}
