import SmokeDetectorCore

// The shapes of `api/openapi.yaml` the screens of this slice need and the core does not have, written by hand like
// the core's (`SmokeDetectorCore/Contract.swift`). Names and members as in the contract. The calls themselves
// (`GET /legal/consents`, `POST /auth/register`, `POST /auth/resend-verification`, `POST /auth/password-reset/request`,
// `GET /me`, `PUT /me/plan`) are `Endpoint`s of the core, sent with `API.send`.

/// `GoalMode`.
public enum GoalMode: String, Codable, Sendable, CaseIterable {
    case reduce
    case quit
}

/// `TaperSpeed`, in the order the onboarding offers them.
public enum TaperSpeed: String, Codable, Sendable, CaseIterable {
    case gentle
    case normal
    case fast
}

/// `CurrentPlan` (the members the app reads so far).
public struct CurrentPlan: Codable, Equatable, Sendable {
    public var goalMode: GoalMode
    public var target: Int
    public var taperSpeed: TaperSpeed
    public var defaultProduct: ProductType
    public var startDate: String
    public var baseline: Double
    public var dailyLimit: Int

    // slice 4: the plan in the settings (FR-PLAN-01, FR-GAME-09). Optional in the contract, `nil` when absent.
    /// The day of the last session before joining, if the user named one: a change of the plan sends it as it is
    /// (leaving it out would take it away).
    public var lastSessionBefore: String? = nil
    /// After a change of goal or pace that is not in force yet: the day from which it counts.
    public var pendingFrom: String? = nil

    public init(goalMode: GoalMode, target: Int, taperSpeed: TaperSpeed, defaultProduct: ProductType, startDate: String, baseline: Double, dailyLimit: Int) {
        self.goalMode = goalMode
        self.target = target
        self.taperSpeed = taperSpeed
        self.defaultProduct = defaultProduct
        self.startDate = startDate
        self.baseline = baseline
        self.dailyLimit = dailyLimit
    }
}

/// `Me`: the account. `plan` is there exactly when `onboardingComplete` is `true`.
public struct Me: Codable, Equatable, Sendable {
    public var id: String
    public var email: String
    public var displayName: String
    public var avatar: String
    public var locale: Language
    public var timeZone: String
    public var onboardingComplete: Bool
    public var plan: CurrentPlan?

    public init(id: String, email: String, displayName: String, avatar: String, locale: Language, timeZone: String, onboardingComplete: Bool, plan: CurrentPlan? = nil) {
        self.id = id
        self.email = email
        self.displayName = displayName
        self.avatar = avatar
        self.locale = locale
        self.timeZone = timeZone
        self.onboardingComplete = onboardingComplete
        self.plan = plan
    }
}

/// `PlanRequest` of the onboarding (`lastSessionBefore` is not asked yet, as on the web).
public struct PlanRequest: Codable, Equatable, Sendable {
    public var startingBaseline: Int
    public var goalMode: GoalMode
    public var target: Int
    public var taperSpeed: TaperSpeed
    public var defaultProduct: ProductType

    public init(startingBaseline: Int, goalMode: GoalMode, target: Int, taperSpeed: TaperSpeed, defaultProduct: ProductType) {
        self.startingBaseline = startingBaseline
        self.goalMode = goalMode
        self.target = target
        self.taperSpeed = taperSpeed
        self.defaultProduct = defaultProduct
    }
}

/// The three consents of a registration (SRS FR-ACC-02), in the order the registration shows them.
public enum ConsentKey: String, Codable, Sendable, CaseIterable {
    case age18
    case art9
    case privacy

    /// The words of the consent.
    public var text: TextKey {
        switch self {
        case .age18: .consentAge18
        case .art9: .consentArt9
        case .privacy: .consentPrivacy
        }
    }
}

/// The versions of the three consent texts this build of the app shows (SRS FR-ACC-02, LEG-03), the same as the web's
/// `CONSENT_TEXT_VERSIONS` (`web/src/app/consents.ts`): the texts are the same words. The registration sends each
/// consent with the version of its text, and the server refuses any version but the one in force (`outdated_version`).
///
/// DRAFT, as on the web: the texts of `draft-2` have not been reviewed; the owner and a lawyer must review them before
/// any release. A change of wording needs a new version here, on the web and on the server; `CatalogTests` holds a
/// fingerprint of each text (the web's) to catch a change without one.
public enum ConsentTexts {
    public static let versions: [ConsentKey: String] = [
        .age18: "draft-2",
        .art9: "draft-2",
        .privacy: "draft-2",
    ]
}

/// `ConsentVersions`: the versions in force (`GET /legal/consents`). Compared as opaque text.
public struct ConsentVersions: Codable, Equatable, Sendable {
    public var age18: String
    public var art9: String
    public var privacy: String

    public init(age18: String, art9: String, privacy: String) {
        self.age18 = age18
        self.art9 = art9
        self.privacy = privacy
    }
}

/// `GivenConsent`.
public struct GivenConsent: Codable, Equatable, Sendable {
    /// Always `true` (the contract allows nothing else).
    public var accepted: Bool
    public var version: String

    public init(accepted: Bool, version: String) {
        self.accepted = accepted
        self.version = version
    }
}

/// `RegisterRequest`.
public struct RegisterRequest: Codable, Equatable, Sendable {
    public struct Consents: Codable, Equatable, Sendable {
        public var age18: GivenConsent
        public var art9: GivenConsent
        public var privacy: GivenConsent

        public init(age18: GivenConsent, art9: GivenConsent, privacy: GivenConsent) {
            self.age18 = age18
            self.art9 = art9
            self.privacy = privacy
        }
    }

    public var email: String
    /// Exactly as typed: nothing is trimmed.
    public var password: String
    public var displayName: String
    public var avatar: String
    public var locale: Language
    public var timeZone: String
    public var consents: Consents

    public init(email: String, password: String, displayName: String, avatar: String, locale: Language, timeZone: String, consents: Consents) {
        self.email = email
        self.password = password
        self.displayName = displayName
        self.avatar = avatar
        self.locale = locale
        self.timeZone = timeZone
        self.consents = consents
    }

    /// Every new account starts with this preset, as on the web (`DEFAULT_AVATAR`); the settings will let the user
    /// choose another.
    public static let defaultAvatar = "avatar-01"
}

extension RegisterRequest: CustomStringConvertible, CustomDebugStringConvertible {
    /// Never the password (NFR-06).
    public var description: String {
        "RegisterRequest(email: \(email), password: <redacted>, displayName: \(displayName), locale: \(locale.rawValue))"
    }

    public var debugDescription: String { description }
}

/// `EmailRequest`: the body of `resend-verification` and `password-reset/request`.
public struct EmailRequest: Codable, Equatable, Sendable {
    public var email: String

    public init(email: String) {
        self.email = email
    }
}
