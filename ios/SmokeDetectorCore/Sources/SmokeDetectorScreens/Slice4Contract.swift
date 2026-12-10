import Foundation
import SmokeDetectorCore

// The shapes of `api/openapi.yaml` that slice 4 needs (the feed, the progress, the settings, the export, the deletion,
// the devices), written by hand like the others. Read leniently where the contract says a later server may send more:
// a type, a key or a reaction this version does not know is kept as text, so that the screen can leave it out
// instead of failing the whole answer. The calls are `Endpoint`s of the core, sent with `API.send` of the account
// (`Services.api(for:)`).

// MARK: - The feed

/// `ReactionKey`, in the order of the buttons.
public enum ReactionKey: String, Codable, Sendable, CaseIterable {
    case cheer
    case strong
    case keepGoing = "keep_going"
}

extension ReactionKey {
    /// The emoji the screen shows with the reaction (SRS FR-SOC-02): 👏, 💪, 🔥. The same in every language; hidden from
    /// VoiceOver (the name says it).
    public var emoji: String {
        switch self {
        case .cheer: "\u{1F44F}"
        case .strong: "\u{1F4AA}"
        case .keepGoing: "\u{1F525}"
        }
    }

    /// `feed.reaction.<key>`: the name of the button.
    public var nameKey: TextKey {
        TextKey(rawValue: "feed.reaction.\(rawValue)") ?? .commonLoading
    }

    /// `feed.reacted.<key>`: who reacted to an own entry ("Bob cheers").
    public var reactedKey: TextKey {
        TextKey(rawValue: "feed.reacted.\(rawValue)") ?? .commonLoading
    }
}

/// `FeedReaction`, the reaction as text (a newer server may send one this version does not know).
public struct FeedReaction: Codable, Equatable, Sendable {
    public var user: PublicUser
    public var reaction: String

    public init(user: PublicUser, reaction: String) {
        self.user = user
        self.reaction = reaction
    }
}

/// `FeedEntry`. It has no time on purpose (FR-FRND-03). `type`, `badge`, `milestone` and `myReaction` are text: a
/// value this version does not know is left out by the screen. A member that is missing reads as `nil`, like `null`.
public struct FeedEntry: Codable, Equatable, Sendable {
    public var id: String
    public var type: String
    public var user: PublicUser
    public var mine: Bool
    public var level: Int?
    public var badge: String?
    public var milestone: String?
    public var opponent: PublicUser?
    public var myReaction: String?
    public var reactions: [FeedReaction]

    public init(id: String, type: String, user: PublicUser, mine: Bool, level: Int?, badge: String?, milestone: String?, opponent: PublicUser?, myReaction: String?, reactions: [FeedReaction]) {
        self.id = id
        self.type = type
        self.user = user
        self.mine = mine
        self.level = level
        self.badge = badge
        self.milestone = milestone
        self.opponent = opponent
        self.myReaction = myReaction
        self.reactions = reactions
    }
}

/// `Feed`.
public struct Feed: Codable, Equatable, Sendable {
    public var entries: [FeedEntry]

    public init(entries: [FeedEntry]) {
        self.entries = entries
    }
}

/// `ReactionRequest`: the entry's id in the BODY, never in a path.
public struct ReactionRequest: Codable, Equatable, Sendable {
    public var entryId: String
    public var reaction: ReactionKey

    public init(entryId: String, reaction: ReactionKey) {
        self.entryId = entryId
        self.reaction = reaction
    }
}

/// `ReactionResult`: the reaction as stored now (as text: see `FeedEntry`), and what it earned.
public struct ReactionResult: Codable, Equatable, Sendable {
    public var reaction: String
    public var xp: Int

    public init(reaction: String, xp: Int) {
        self.reaction = reaction
        self.xp = xp
    }
}

// MARK: - The progress

/// `Badge`: a badge the user holds (`key` as text: a newer server may send one this version does not know).
public struct EarnedBadge: Codable, Equatable, Sendable {
    public var key: String
    public var awardedAt: String

    public init(key: String, awardedAt: String) {
        self.key = key
        self.awardedAt = awardedAt
    }
}

/// `Badges`.
public struct BadgeList: Codable, Equatable, Sendable {
    public var badges: [EarnedBadge]

    public init(badges: [EarnedBadge]) {
        self.badges = badges
    }
}

/// `HealthMilestone` (`key` as text).
public struct HealthMilestoneState: Codable, Equatable, Sendable {
    public var key: String
    public var reachedAt: String
    public var reached: Bool

    public init(key: String, reachedAt: String, reached: Bool) {
        self.key = key
        self.reachedAt = reachedAt
        self.reached = reached
    }
}

/// `HealthMilestones`.
public struct HealthMilestones: Codable, Equatable, Sendable {
    /// The last logged session; `nil` when there is nothing to count from.
    public var since: String?
    public var vapingOnly: Bool
    public var milestones: [HealthMilestoneState]

    public init(since: String?, vapingOnly: Bool, milestones: [HealthMilestoneState]) {
        self.since = since
        self.vapingOnly = vapingOnly
        self.milestones = milestones
    }
}

// MARK: - The settings

/// `MilestoneSharing`, in the order the screen offers them.
public enum MilestoneSharing: String, Codable, Sendable, CaseIterable {
    case fromTwoWeeks = "from_two_weeks"
    case `private`
    case all
}

extension MilestoneSharing {
    /// `settings.privacy.<value>`.
    public var labelKey: TextKey {
        TextKey(rawValue: "settings.privacy.\(rawValue)") ?? .commonLoading
    }

    /// `settings.privacy.<value>Hint`: what friends see with it.
    public var hintKey: TextKey {
        TextKey(rawValue: "settings.privacy.\(rawValue)Hint") ?? .commonLoading
    }
}

/// `Settings` of the contract (named so that it is not taken for SwiftUI's `Settings` in the app): what friends see.
/// `milestoneSharing` as text: a value this version does not know is never replaced by a guess.
public struct SharingSettings: Codable, Equatable, Sendable {
    public var milestoneSharing: String
    public var showInFriendsFeed: Bool

    public init(milestoneSharing: String, showInFriendsFeed: Bool) {
        self.milestoneSharing = milestoneSharing
        self.showInFriendsFeed = showInFriendsFeed
    }
}

/// `QuietHours`: local times `HH:MM`.
public struct QuietHours: Codable, Equatable, Sendable {
    public var from: String
    public var until: String

    public init(from: String, until: String) {
        self.from = from
        self.until = until
    }
}

/// `NotificationSettings`: every member is required, `PUT` replaces them all.
public struct NotificationSettings: Codable, Equatable, Sendable {
    public var checkInReminder: Bool
    public var reminderTime: String
    public var streakAtRisk: Bool
    public var duels: Bool
    public var leagues: Bool
    public var reactions: Bool
    public var nudges: Bool
    public var badges: Bool
    public var quietHours: QuietHours

    public init(checkInReminder: Bool, reminderTime: String, streakAtRisk: Bool, duels: Bool, leagues: Bool, reactions: Bool, nudges: Bool, badges: Bool, quietHours: QuietHours) {
        self.checkInReminder = checkInReminder
        self.reminderTime = reminderTime
        self.streakAtRisk = streakAtRisk
        self.duels = duels
        self.leagues = leagues
        self.reactions = reactions
        self.nudges = nudges
        self.badges = badges
        self.quietHours = quietHours
    }
}

/// The switches of `NotificationSettings`, in the contract's order (the order of the screen).
public enum NotificationKind: String, Sendable, CaseIterable {
    case checkInReminder
    case streakAtRisk
    case duels
    case leagues
    case reactions
    case nudges
    case badges

    /// `settings.notifications.<kind>`.
    public var labelKey: TextKey {
        TextKey(rawValue: "settings.notifications.\(rawValue)") ?? .commonLoading
    }
}

/// `UpdateMeRequest`: only the members that are set are sent.
public struct UpdateMeRequest: Codable, Equatable, Sendable {
    public var displayName: String?
    public var avatar: String?
    public var locale: Language?
    public var timeZone: String?

    public init(displayName: String? = nil, avatar: String? = nil, locale: Language? = nil, timeZone: String? = nil) {
        self.displayName = displayName
        self.avatar = avatar
        self.locale = locale
        self.timeZone = timeZone
    }
}

/// `PlanRequest` of a later change (FR-PLAN-01): without `startingBaseline` (it follows the weekly update), with
/// `lastSessionBefore` as the plan has it (left out, the plan would lose it).
public struct PlanChangeRequest: Codable, Equatable, Sendable {
    public var goalMode: GoalMode
    public var target: Int
    public var taperSpeed: TaperSpeed
    public var defaultProduct: ProductType
    public var lastSessionBefore: String?

    public init(goalMode: GoalMode, target: Int, taperSpeed: TaperSpeed, defaultProduct: ProductType, lastSessionBefore: String? = nil) {
        self.goalMode = goalMode
        self.target = target
        self.taperSpeed = taperSpeed
        self.defaultProduct = defaultProduct
        self.lastSessionBefore = lastSessionBefore
    }
}

/// `DeleteMeRequest`: the password exactly as typed. Never printed (NFR-06).
public struct DeleteMeRequest: Codable, Equatable, Sendable, CustomStringConvertible, CustomDebugStringConvertible {
    public var password: String

    public init(password: String) {
        self.password = password
    }

    public var description: String { "DeleteMeRequest(password: <redacted>)" }
    public var debugDescription: String { description }
}

/// The whole export (`AccountExport`), as the JSON document the server sent: it is not read, only handed on. Every
/// member is kept, also those this version does not know (re-encoded as JSON: the same document, not the same bytes).
public struct ExportDocument: Decodable, Sendable {
    public var json: Data

    public init(json: Data) {
        self.json = json
    }

    public init(from decoder: any Decoder) throws {
        json = try JSONEncoder().encode(AnyJSON(from: decoder))
    }
}

/// Any JSON value, for handing a document on without reading it.
private enum AnyJSON: Codable {
    case null
    case bool(Bool)
    case integer(Int64)
    case number(Double)
    case string(String)
    case array([AnyJSON])
    case object([String: AnyJSON])

    init(from decoder: any Decoder) throws {
        if let container = try? decoder.container(keyedBy: AnyKey.self) {
            var members: [String: AnyJSON] = [:]
            for key in container.allKeys {
                members[key.stringValue] = try container.decode(AnyJSON.self, forKey: key)
            }
            self = .object(members)
            return
        }
        if var container = try? decoder.unkeyedContainer() {
            var items: [AnyJSON] = []
            while !container.isAtEnd {
                items.append(try container.decode(AnyJSON.self))
            }
            self = .array(items)
            return
        }
        let value = try decoder.singleValueContainer()
        if value.decodeNil() {
            self = .null
        } else if let text = try? value.decode(String.self) {
            self = .string(text)
        } else if let flag = try? value.decode(Bool.self) {
            self = .bool(flag)
        } else if let whole = try? value.decode(Int64.self) {
            self = .integer(whole)
        } else {
            self = .number(try value.decode(Double.self))
        }
    }

    func encode(to encoder: any Encoder) throws {
        switch self {
        case .null:
            var container = encoder.singleValueContainer()
            try container.encodeNil()
        case let .bool(flag):
            var container = encoder.singleValueContainer()
            try container.encode(flag)
        case let .integer(whole):
            var container = encoder.singleValueContainer()
            try container.encode(whole)
        case let .number(number):
            var container = encoder.singleValueContainer()
            try container.encode(number)
        case let .string(text):
            var container = encoder.singleValueContainer()
            try container.encode(text)
        case let .array(items):
            var container = encoder.unkeyedContainer()
            for item in items {
                try container.encode(item)
            }
        case let .object(members):
            var container = encoder.container(keyedBy: AnyKey.self)
            for (name, member) in members {
                try container.encode(member, forKey: AnyKey(name))
            }
        }
    }

    private struct AnyKey: CodingKey {
        var stringValue: String
        var intValue: Int? { nil }

        init(_ name: String) {
            stringValue = name
        }

        init?(stringValue: String) {
            self.stringValue = stringValue
        }

        init?(intValue: Int) {
            nil
        }
    }
}

// MARK: - Devices

/// `DeviceRegistration` of an iPhone: `platform` `ios` and the APNs device token. The token is a credential for pushing
/// to the phone: never printed (NFR-06).
public struct DeviceRegistration: Codable, Equatable, Sendable, CustomStringConvertible, CustomDebugStringConvertible {
    public var deviceId: String
    public var platform: String
    public var token: String

    public init(deviceId: String, token: String) {
        self.deviceId = deviceId
        platform = "ios"
        self.token = token
    }

    public var description: String { "DeviceRegistration(deviceId: \(deviceId), platform: \(platform), token: <redacted>)" }
    public var debugDescription: String { description }
}

/// `DeviceReference`: the device's id in the BODY.
public struct DeviceReference: Codable, Equatable, Sendable {
    public var deviceId: String

    public init(deviceId: String) {
        self.deviceId = deviceId
    }
}
