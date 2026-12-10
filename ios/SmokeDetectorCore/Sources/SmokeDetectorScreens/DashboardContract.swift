import SmokeDetectorCore

// The shapes of `api/openapi.yaml` the dashboard needs (slice 2), written by hand like the others
// (`Contract.swift`; `Day`, `LogItem` and `LogSyncResult` are the core's). The calls: `GET /me/dashboard`
// (`Dashboard`), `GET /days?from=&to=` (`DayList`), `POST /days/{date}/check-in` (no body; `CheckInResult`),
// `GET /nudges` (`NudgeList`). `POST /logs/sync` is the core's `Logbook`.

/// `Streak`.
public struct Streak: Codable, Equatable, Sendable {
    public var current: Int
    public var longest: Int

    public init(current: Int, longest: Int) {
        self.current = current
        self.longest = longest
    }
}

/// `Progress` of the contract: streaks, freezes, XP and level as the server has them (FR-GAME-06). The app never
/// works out XP itself. (Not named `Progress`: Foundation has a type of that name.)
public struct GameProgress: Codable, Equatable, Sendable {
    /// `Progress.level`.
    public struct Level: Codable, Equatable, Sendable {
        public var number: Int
        /// XP earned since this level was reached.
        public var xpIntoLevel: Int
        /// The whole distance from this level to the next one (at least 1).
        public var xpForNextLevel: Int

        public init(number: Int, xpIntoLevel: Int, xpForNextLevel: Int) {
            self.number = number
            self.xpIntoLevel = xpIntoLevel
            self.xpForNextLevel = xpForNextLevel
        }
    }

    public var checkInStreak: Streak
    public var underLimitStreak: Streak
    /// Streak freezes held.
    public var freezes: Int
    /// The XP total.
    public var xp: Int
    public var level: Level
    /// `true` while days that are not final yet are counted in and change something: the numbers can still move.
    public var provisional: Bool

    public init(checkInStreak: Streak, underLimitStreak: Streak, freezes: Int, xp: Int, level: Level, provisional: Bool) {
        self.checkInStreak = checkInStreak
        self.underLimitStreak = underLimitStreak
        self.freezes = freezes
        self.xp = xp
        self.level = level
        self.provisional = provisional
    }
}

/// `Dashboard`: the user's today (the server's local day of the user) and the progress.
public struct Dashboard: Codable, Equatable, Sendable {
    public var today: Day
    public var progress: GameProgress

    public init(today: Day, progress: GameProgress) {
        self.today = today
        self.progress = progress
    }
}

/// `DayList`: the days of a range, oldest first.
public struct DayList: Codable, Equatable, Sendable {
    public var days: [Day]

    public init(days: [Day]) {
        self.days = days
    }
}

/// `DayEventType`, in the order the server sends them (HLD §6 "Celebrations are server-driven"). New values may be
/// added by a newer server: an app ignores what it does not know, so `DayEvent.type` is kept as text.
public enum DayEventType: String, Codable, Sendable, CaseIterable {
    case checkedIn = "checked_in"
    case underLimitDay = "under_limit_day"
    case smokeFreeDay = "smoke_free_day"
    case streakExtended = "streak_extended"
    case streakMilestone = "streak_milestone"
    case freezeEarned = "freeze_earned"
    case freezeUsed = "freeze_used"
    case streakBroken = "streak_broken"
    case levelUp = "level_up"
}

/// `DayEvent`. `type` is text so that an answer with a type this version does not know still decodes (the contract:
/// "an app ignores what it does not know"); `kind` is `nil` for such a type.
public struct DayEvent: Codable, Equatable, Sendable {
    public var type: String
    /// Absent for the types that have none (`checked_in`, `smoke_free_day`).
    public var value: Int?

    public init(type: String, value: Int? = nil) {
        self.type = type
        self.value = value
    }

    /// The type, `nil` when this version does not know it.
    public var kind: DayEventType? {
        DayEventType(rawValue: type)
    }
}

/// `CheckInResult`: the day checked in, what it gives to celebrate (in the order to play it), and the progress.
public struct CheckInResult: Codable, Equatable, Sendable {
    public var day: Day
    public var events: [DayEvent]
    public var progress: GameProgress

    public init(day: Day, events: [DayEvent], progress: GameProgress) {
        self.day = day
        self.events = events
        self.progress = progress
    }
}

/// `PublicUser`: what one user sees of another.
public struct PublicUser: Codable, Equatable, Sendable {
    public var userId: String
    public var displayName: String
    public var avatar: String

    public init(userId: String, displayName: String, avatar: String) {
        self.userId = userId
        self.displayName = displayName
        self.avatar = avatar
    }
}

/// `Nudge`: who nudged the user today. A nudge has no time and no text.
public struct Nudge: Codable, Equatable, Sendable {
    public var user: PublicUser

    public init(user: PublicUser) {
        self.user = user
    }
}

/// `Nudges` of the contract (the answer of `GET /nudges`): the first one first; empty once today is checked in.
public struct NudgeList: Codable, Equatable, Sendable {
    public var nudges: [Nudge]

    public init(nudges: [Nudge]) {
        self.nudges = nudges
    }
}
