import SmokeDetectorCore

// The words of the screens (FR-I18N-01). A screen model never builds a sentence: it says WHICH words to show, as a
// key of the string catalog `ios/App/Resources/Localizable.xcstrings` plus its arguments (`Phrase`). The view looks
// the key up in the language of the app and fills in the arguments. The catalog has English and German for every
// key; `CatalogTests` checks that every `TextKey` is there in both languages with the placeholders it declares here.
//
// The keys and their words are the web client's (`web/src/i18n/en.ts`, `de.ts`) wherever the same sentence exists,
// so that the clients do not drift apart (`CatalogTests` compares them). A web placeholder `{{count}}` is `%lld`
// here, a `{{name}}` of text is `%@`. A few keys are the app's own (`TextKey.appOnly`).
//
// Which words come from the model and which from the view: what is always the same on a screen (a title, a label, a
// hint, the text of a button) the view takes from `TextKey` itself. What depends on what happened (a problem, a
// notice, a message at a field, a text with an argument) the model gives as a `Phrase`.

/// The language the app speaks. Signed out: the device's (German when German comes before English in the
/// preferred languages, as on the web); signed in: the account's `locale`.
public enum Language: String, Codable, Sendable, CaseIterable {
    case en
    case de
}

/// Words to show: a key of the string catalog and its arguments, in the order of the placeholders.
public struct Phrase: Hashable, Sendable, CustomStringConvertible {
    public var key: TextKey
    public var arguments: [PhraseArgument]

    public init(_ key: TextKey, _ arguments: PhraseArgument...) {
        self.key = key
        self.arguments = arguments
    }

    public init(_ key: TextKey, arguments: [PhraseArgument]) {
        self.key = key
        self.arguments = arguments
    }

    public var description: String {
        arguments.isEmpty ? key.rawValue : "\(key.rawValue)(\(arguments.map(\.description).joined(separator: ", ")))"
    }
}

/// One argument of a `Phrase`.
public enum PhraseArgument: Hashable, Sendable, CustomStringConvertible {
    /// A whole number, for a `%lld` placeholder; a plural key chooses its form by it.
    case number(Int)
    /// Text as it is (an e-mail address the user typed), for a `%@` placeholder.
    case text(String)
    /// The words of another key in the same language (the name of a product), for a `%@` placeholder.
    case key(TextKey)

    /// What kind of placeholder the argument fills.
    public enum Kind: String, Hashable, Sendable {
        /// `%lld`
        case number
        /// `%@`
        case text

        /// The placeholder in the catalog.
        public var placeholder: String {
            switch self {
            case .number: "%lld"
            case .text: "%@"
            }
        }
    }

    public var kind: Kind {
        switch self {
        case .number: .number
        case .text, .key: .text
        }
    }

    public var description: String {
        switch self {
        case let .number(value): "\(value)"
        case let .text(value): "\"\(value)\""
        case let .key(key): key.rawValue
        }
    }
}

/// Every key of the string catalog the screens of this slice use. The raw value is the key in the catalog (and on the
/// web, unless the key is in `appOnly`).
public enum TextKey: String, Hashable, Sendable, CaseIterable {
    // common
    case commonLoading = "common.loading"
    case commonTryAgain = "common.tryAgain"
    case commonEmail = "common.email"
    case commonPassword = "common.password"
    case commonPasswordHint = "common.passwordHint"
    case commonPasswordTooShort = "common.passwordTooShort"
    case commonPasswordTooLong = "common.passwordTooLong"

    // problems that belong to no field
    case problemInvalidCredentials = "problem.invalidCredentials"
    /// Plural, `%lld` minutes.
    case problemRateLimited = "problem.rateLimited"
    case problemRateLimitedLater = "problem.rateLimitedLater"
    case problemNoConnection = "problem.noConnection"
    case problemServer = "problem.server"
    case problemUnexpected = "problem.unexpected"
    case problemCheckFields = "problem.checkFields"

    // problems at a field, by the field and the `code` of the contract
    case fieldEmailRequired = "field.email.required"
    case fieldEmailInvalidFormat = "field.email.invalid_format"
    case fieldEmailTooLong = "field.email.too_long"
    case fieldDisplayNameRequired = "field.displayName.required"
    case fieldDisplayNameTooShort = "field.displayName.too_short"
    case fieldDisplayNameTooLong = "field.displayName.too_long"
    case fieldDisplayNameInvalidFormat = "field.displayName.invalid_format"
    case fieldPasswordRequired = "field.password.required"
    case fieldPasswordTooShort = "field.password.too_short"
    case fieldPasswordTooLong = "field.password.too_long"
    case fieldPasswordInvalidFormat = "field.password.invalid_format"
    case fieldStartingBaselineRequired = "field.startingBaseline.required"
    case fieldStartingBaselineOutOfRange = "field.startingBaseline.out_of_range"
    case fieldStartingBaselineAlreadySet = "field.startingBaseline.baseline_already_set"
    case fieldTargetRequired = "field.target.required"
    case fieldTargetWrongType = "field.target.wrong_type"
    case fieldTargetTooLow = "field.target.too_low"
    case fieldTargetMustBeBelowBaseline = "field.target.must_be_below_baseline"
    case fieldTargetGoalTargetMismatch = "field.target.goal_target_mismatch"
    case fieldOther = "field.other"

    // the start
    case startFailedTitle = "start.failedTitle"

    // starting without a connection
    case offlineTitle = "offline.title"
    case offlineAbout = "offline.about"
    /// Plural, `%lld` logs of this visit.
    case offlineLogged = "offline.logged"
    case offlineProduct = "offline.product"
    case offlineStillOffline = "offline.stillOffline"

    case accountLogOut = "account.logOut"

    // the products of the contract (`ProductType`)
    case productCigarette = "product.cigarette"
    case productRolled = "product.rolled"
    case productCigar = "product.cigar"
    case productPipe = "product.pipe"
    case productShisha = "product.shisha"
    case productVape = "product.vape"
    case productHeatedTobacco = "product.heated_tobacco"
    case productOther = "product.other"

    // the onboarding
    case onboardingTitle = "onboarding.title"
    case onboardingIntro = "onboarding.intro"
    case onboardingBaseline = "onboarding.baseline"
    case onboardingBaselineHint = "onboarding.baselineHint"
    case onboardingGoal = "onboarding.goal"
    case onboardingReduce = "onboarding.reduce"
    case onboardingQuit = "onboarding.quit"
    case onboardingTarget = "onboarding.target"
    case onboardingTargetHint = "onboarding.targetHint"
    case onboardingPace = "onboarding.pace"
    case onboardingGentle = "onboarding.gentle"
    case onboardingNormal = "onboarding.normal"
    case onboardingFast = "onboarding.fast"
    case onboardingProduct = "onboarding.product"
    case onboardingSubmit = "onboarding.submit"
    /// LEG-04: the app's own (the web's onboarding has no disclaimer yet). DRAFT: to be reviewed with the consent texts.
    case onboardingDisclaimer = "onboarding.disclaimer"

    /// `+1 %@`: the name of a product.
    case dashboardLog = "dashboard.log"
    case dashboardUndo = "dashboard.undo"

    // the dashboard (slice 2)
    case dashboardTitle = "dashboard.title"
    case dashboardCountTitle = "dashboard.countTitle"
    /// `%lld of %lld`: the count of today, the limit.
    case dashboardCount = "dashboard.count"
    /// Plural, `%lld` left for today.
    case dashboardLeft = "dashboard.left"
    case dashboardAtLimit = "dashboard.atLimit"
    case dashboardOver = "dashboard.over"
    case dashboardSmokeFree = "dashboard.smokeFree"
    case dashboardOther = "dashboard.other"
    /// Plural, `%lld` logs waiting to be sent.
    case dashboardWaiting = "dashboard.waiting"
    /// The app's own (the web's `dashboard.noStorage` speaks of a browser in private mode): the logbook of the device
    /// could not keep a log, so it is not counted.
    case dashboardNotKept = "dashboard.notKept"
    case dashboardOk = "dashboard.ok"
    case dashboardCheckIn = "dashboard.checkIn"
    case dashboardCheckedIn = "dashboard.checkedIn"
    case dashboardCelebration = "dashboard.celebration"
    case dashboardDayClosed = "dashboard.dayClosed"
    case dashboardCannotCheckIn = "dashboard.cannotCheckIn"
    case dashboardOpenTitle = "dashboard.openTitle"
    /// `%lld of %lld` of yesterday.
    case dashboardOpenYesterday = "dashboard.openYesterday"
    /// `%@: %lld of %lld`: the day and the month, the count, the limit.
    case dashboardOpenDay = "dashboard.openDay"
    case dashboardCheckInYesterday = "dashboard.checkInYesterday"
    /// `%@`: the day and the month.
    case dashboardCheckInDay = "dashboard.checkInDay"
    case dashboardStreakEndedYesterday = "dashboard.streakEndedYesterday"
    /// The app's own: the web's `dashboard.streakEndedDay` names the day twice in English and once in German, which a
    /// catalog entry with positional `%@` cannot say alike in both languages. `%@`: the day and the month.
    case dashboardStreakEndedOn = "dashboard.streakEndedOn"
    case dashboardNudgesTitle = "dashboard.nudgesTitle"
    /// `%@`: the name of the friend.
    case dashboardNudgedBy = "dashboard.nudgedBy"

    // what a check-in gives (`DayEventType`)
    case eventCheckedIn = "event.checked_in"
    /// Plural, `%lld` days in a row.
    case eventUnderLimitDay = "event.under_limit_day"
    case eventSmokeFreeDay = "event.smoke_free_day"
    /// Plural, `%lld` days.
    case eventStreakExtended = "event.streak_extended"
    /// Plural, `%lld` days.
    case eventStreakMilestone = "event.streak_milestone"
    case eventFreezeEarned = "event.freeze_earned"
    case eventFreezeUsed = "event.freeze_used"
    case eventStreakBroken = "event.streak_broken"
    /// `%lld`: the level reached.
    case eventLevelUp = "event.level_up"

    // the progress
    case progressTitle = "progress.title"
    case progressCheckInStreak = "progress.checkInStreak"
    case progressUnderLimitStreak = "progress.underLimitStreak"
    case progressFreezes = "progress.freezes"
    case progressLevel = "progress.level"
    case progressXp = "progress.xp"
    /// Plural, `%lld` days.
    case progressDays = "progress.days"
    case progressToNextLevel = "progress.toNextLevel"
    /// `%lld of %lld XP`.
    case progressToNextLevelValue = "progress.toNextLevelValue"
    case progressProvisional = "progress.provisional"

    // logs the server refused (`RejectReason`)
    case rejectionDayFinalized = "rejection.day_finalized"
    case rejectionInFuture = "rejection.in_future"
    case rejectionBeforeStart = "rejection.before_start"
    case rejectionDayFull = "rejection.day_full"
    case rejectionNotYours = "rejection.not_yours"
    case rejectionUnknown = "rejection.unknown"

    // logging out with logs waiting
    case logoutQuestion = "logout.question"
    /// Plural, `%lld` logs that would be lost.
    case logoutLost = "logout.lost"
    case logoutStay = "logout.stay"
    case logoutAnyway = "logout.anyway"

    // the login
    case loginTitle = "login.title"
    case loginIntro = "login.intro"
    case loginSubmit = "login.submit"
    case loginForgot = "login.forgot"
    case loginNewHere = "login.newHere"
    case loginRegister = "login.register"
    case loginResend = "login.resend"
    case loginResent = "login.resent"
    /// `%lld` minutes (always more than 15).
    case loginLockedForEverybody = "login.lockedForEverybody"
    case loginSetNewPassword = "login.setNewPassword"

    // the registration
    case registerTitle = "register.title"
    case registerIntro = "register.intro"
    case registerDisplayName = "register.displayName"
    case registerDisplayNameHint = "register.displayNameHint"
    case registerConsentsTitle = "register.consentsTitle"
    case registerConsentMissing = "register.consentMissing"
    case registerPrivacyPending = "register.privacyPending"
    case registerSubmit = "register.submit"
    case registerHaveAccount = "register.haveAccount"
    /// The app's own: a reload cannot bring newer consent texts into an app, an update can (LEG-03).
    case registerOutdatedApp = "register.outdatedApp"

    // the consent texts (their versions: `ConsentTexts.versions`)
    case consentAge18 = "consent.age18"
    case consentArt9 = "consent.art9"
    case consentPrivacy = "consent.privacy"

    // "Nothing arrived?"
    case mailNothingArrived = "mail.nothingArrived"
    case mailSpam = "mail.spam"
    case mailNewLinkCost = "mail.newLinkCost"

    // after the registration
    case inboxTitle = "inbox.title"
    /// `%@`: the address.
    case inboxSentTo = "inbox.sentTo"
    case inboxValidity = "inbox.validity"
    case inboxPassword = "inbox.password"
    /// The app's own: the link of the mail opens the web page, not the app (in this step).
    case inboxThenLogIn = "inbox.thenLogIn"
    case inboxResend = "inbox.resend"
    case inboxResent = "inbox.resent"

    // asking for a password reset
    case forgotTitle = "forgot.title"
    case forgotIntro = "forgot.intro"
    case forgotSubmit = "forgot.submit"
    case forgotSent = "forgot.sent"
    /// The app's own: the link of the mail opens the web page, not the app (in this step).
    case forgotLinkOpensWeb = "forgot.linkOpensWeb"
    case forgotNotConfirmed = "forgot.notConfirmed"
    case forgotAskAgain = "forgot.askAgain"
    case forgotBackToLogin = "forgot.backToLogin"

    /// The placeholders of the key, in order (none for most keys).
    public var argumentKinds: [PhraseArgument.Kind] {
        switch self {
        case .problemRateLimited, .offlineLogged, .loginLockedForEverybody:
            [.number]
        case .dashboardLeft, .dashboardWaiting, .eventUnderLimitDay, .eventStreakExtended, .eventStreakMilestone, .eventLevelUp,
             .progressDays, .logoutLost:
            [.number]
        case .dashboardCount, .dashboardOpenYesterday, .progressToNextLevelValue:
            [.number, .number]
        case .dashboardOpenDay:
            [.text, .number, .number]
        case .dashboardLog, .inboxSentTo, .dashboardCheckInDay, .dashboardStreakEndedOn, .dashboardNudgedBy:
            [.text]
        default:
            []
        }
    }

    /// Whether the catalog has a plural form of the key (English and German: `one` and `other`), chosen by its
    /// `%lld` argument.
    public var isPlural: Bool {
        TextKey.plurals.contains(self)
    }

    /// The keys with plural forms.
    private static let plurals: Set<TextKey> = [
        .problemRateLimited, .offlineLogged,
        .dashboardLeft, .dashboardWaiting, .eventUnderLimitDay, .eventStreakExtended, .eventStreakMilestone, .progressDays, .logoutLost,
    ]

    /// The keys the web does not have: their words are the app's own.
    public static let appOnly: Set<TextKey> = [
        .onboardingDisclaimer, .registerOutdatedApp, .inboxThenLogIn, .forgotLinkOpensWeb,
        .dashboardNotKept, .dashboardStreakEndedOn,
    ]
}

extension ProductType {
    /// The key of the product's name (`product.<type>`).
    public var nameKey: TextKey {
        switch self {
        case .cigarette: .productCigarette
        case .rolled: .productRolled
        case .cigar: .productCigar
        case .pipe: .productPipe
        case .shisha: .productShisha
        case .vape: .productVape
        case .heatedTobacco: .productHeatedTobacco
        case .other: .productOther
        }
    }
}
