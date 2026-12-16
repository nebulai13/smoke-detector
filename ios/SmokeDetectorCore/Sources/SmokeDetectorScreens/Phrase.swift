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
            TextKey.slice3ArgumentKinds[self] ?? TextKey.slice4ArgumentKinds[self] ?? []
        }
    }

    /// Whether the catalog has a plural form of the key (English and German: `one` and `other`), chosen by its
    /// `%lld` argument.
    public var isPlural: Bool {
        TextKey.plurals.contains(self) || TextKey.slice3Plurals.contains(self) || TextKey.slice4Plurals.contains(self)
    }

    /// The keys with plural forms.
    private static let plurals: Set<TextKey> = [
        .problemRateLimited, .offlineLogged,
        .dashboardLeft, .dashboardWaiting, .eventUnderLimitDay, .eventStreakExtended, .eventStreakMilestone, .progressDays, .logoutLost,
    ]

    /// The keys the web does not have: their words are the app's own.
    public static let appOnly: Set<TextKey> = TextKey.slice3AppOnly.union(TextKey.slice4AppOnly).union([
        .onboardingDisclaimer, .registerOutdatedApp, .inboxThenLogIn, .forgotLinkOpensWeb,
        .dashboardNotKept, .dashboardStreakEndedOn,
    ])

    // MARK: - slice 3: friends, duels, leagues, the main menu
    //
    // The words of the web (`friends.*`, `duels.*`, `leagues.*`, `nav.*`, `social.limit`, `login.invite`,
    // `badges.name.*`, `milestones.time.*`). Their placeholders are in `slice3ArgumentKinds`, their plurals in
    // `slice3Plurals`, the app's own in `slice3AppOnly` (read by `argumentKinds`, `isPlural` and `appOnly` above).
    // Left out on purpose: `friends.copy`, `friends.copied`, `friends.inviteLink`, `friends.inviteLinkHint` (the
    // browser's clipboard: the app shares the link with the share sheet, `friends.share`), `nav.label` (a tab bar has no
    // name), `leagues.ordinal*` (`OrdinalWords`).

    // the main menu
    case navToday = "nav.today"
    case navFriends = "nav.friends"
    case navDuels = "nav.duels"
    case navLeagues = "nav.leagues"
    case navMore = "nav.more"

    /// The login while an invite link waits.
    case loginInvite = "login.invite"
    /// The daily limit of reactions and nudges together (a 429 of `POST /friends/nudge`).
    case socialLimit = "social.limit"

    // the friends screen
    case friendsTitle = "friends.title"
    case friendsListTitle = "friends.listTitle"
    case friendsNone = "friends.none"
    /// `%lld`: the level.
    case friendsLevel = "friends.level"
    /// `%lld`: the XP.
    case friendsXp = "friends.xp"
    /// Plural, `%lld` days.
    case friendsCheckInStreak = "friends.checkInStreak"
    /// Plural, `%lld` days.
    case friendsUnderLimitStreak = "friends.underLimitStreak"
    /// Plural, `%lld` badges.
    case friendsBadges = "friends.badges"
    case friendsBadgesLead = "friends.badgesLead"
    case friendsMilestonesLead = "friends.milestonesLead"
    case friendsBadgesOf = "friends.badgesOf"
    case friendsMilestonesOf = "friends.milestonesOf"
    case friendsRemove = "friends.remove"
    case friendsRemoveName = "friends.removeName"
    case friendsBlock = "friends.block"
    case friendsBlockName = "friends.blockName"
    case friendsIncomingTitle = "friends.incomingTitle"
    case friendsIncoming = "friends.incoming"
    case friendsAccept = "friends.accept"
    case friendsAcceptName = "friends.acceptName"
    case friendsDecline = "friends.decline"
    case friendsDeclineName = "friends.declineName"
    case friendsOutgoingTitle = "friends.outgoingTitle"
    case friendsOutgoing = "friends.outgoing"
    case friendsWithdraw = "friends.withdraw"
    case friendsWithdrawName = "friends.withdrawName"
    case friendsInviteTitle = "friends.inviteTitle"
    case friendsInviteCode = "friends.inviteCode"
    case friendsInviteText = "friends.inviteText"
    /// The app's own: the button that opens the share sheet with the link (the web copies it to the clipboard).
    case friendsShare = "friends.share"
    case friendsRenew = "friends.renew"
    case friendsRenewQuestion = "friends.renewQuestion"
    case friendsRenewText = "friends.renewText"
    case friendsRenewKeep = "friends.renewKeep"
    case friendsRenewed = "friends.renewed"
    case friendsAddTitle = "friends.addTitle"
    case friendsCode = "friends.code"
    case friendsCodeHint = "friends.codeHint"
    case friendsSend = "friends.send"
    case friendsCodeRequired = "friends.codeRequired"
    case friendsCodeFormat = "friends.codeFormat"
    case friendsCodeAmbiguous = "friends.codeAmbiguous"
    case friendsLinkBroken = "friends.linkBroken"
    /// `%@ … %@`: the name, twice.
    case friendsRequestSent = "friends.requestSent"
    case friendsNowFriends = "friends.nowFriends"
    case friendsDeclined = "friends.declined"
    case friendsWithdrawn = "friends.withdrawn"
    case friendsRemoveQuestion = "friends.removeQuestion"
    case friendsRemoveText = "friends.removeText"
    case friendsRemoveKeep = "friends.removeKeep"
    case friendsRemoved = "friends.removed"
    case friendsBlockQuestion = "friends.blockQuestion"
    /// `%@ … %@`: the name, twice.
    case friendsBlockText = "friends.blockText"
    case friendsBlockKeep = "friends.blockKeep"
    case friendsBlocked = "friends.blocked"
    case friendsBlockedTitle = "friends.blockedTitle"
    case friendsBlockedText = "friends.blockedText"
    case friendsUnblock = "friends.unblock"
    case friendsUnblockName = "friends.unblockName"
    case friendsUnblocked = "friends.unblocked"
    case friendsNudge = "friends.nudge"
    case friendsNudgeName = "friends.nudgeName"
    /// `%@ … %@`: the name, twice.
    case friendsNudged = "friends.nudged"
    case friendsAlreadyNudged = "friends.alreadyNudged"
    case friendsProblemInviteNotFound = "friends.problem.inviteNotFound"
    case friendsProblemOwnInvite = "friends.problem.ownInvite"
    case friendsProblemAlreadyFriends = "friends.problem.alreadyFriends"
    case friendsProblemLimit = "friends.problem.limit"
    case friendsProblemFriendGone = "friends.problem.friendGone"
    case friendsProblemRequestGone = "friends.problem.requestGone"
    case friendsProblemBlockGone = "friends.problem.blockGone"

    // the names of the badges (`BadgeKey`)
    case badgeFirstCheckIn = "badges.name.first_check_in"
    case badgeFirstSmokeFreeDay = "badges.name.first_smoke_free_day"
    case badgeCheckInStreak7 = "badges.name.check_in_streak_7"
    case badgeCheckInStreak30 = "badges.name.check_in_streak_30"
    case badgeCheckInStreak100 = "badges.name.check_in_streak_100"
    case badgeCheckInStreak365 = "badges.name.check_in_streak_365"
    case badgeUnderLimitStreak7 = "badges.name.under_limit_streak_7"
    case badgeUnderLimitStreak30 = "badges.name.under_limit_streak_30"
    case badgeLimitHalved = "badges.name.limit_halved"
    case badgeTargetReached = "badges.name.target_reached"
    case badgeFirstDuelWon = "badges.name.first_duel_won"
    case badgeFiveDuelsWon = "badges.name.five_duels_won"
    case badgeLeagueChampionWeek = "badges.name.league_champion_week"
    case badgeLeagueChampionMonth = "badges.name.league_champion_month"
    case badgeLeagueChampionQuarter = "badges.name.league_champion_quarter"
    case badgeLeagueChampionHalfYear = "badges.name.league_champion_half_year"
    case badgeCheerleader = "badges.name.cheerleader"

    // the health milestones of a friend, by their time alone (`HealthMilestoneKey`)
    case milestoneTimeHeartRate = "milestones.time.heart_rate"
    case milestoneTimeCarbonMonoxide = "milestones.time.carbon_monoxide"
    case milestoneTimeCirculation = "milestones.time.circulation"
    case milestoneTimeBreathing = "milestones.time.breathing"
    case milestoneTimeHeartDiseaseHalved = "milestones.time.heart_disease_halved"
    case milestoneTimeStroke = "milestones.time.stroke"
    case milestoneTimeLungCancerHalved = "milestones.time.lung_cancer_halved"
    case milestoneTimeHeartDiseaseGone = "milestones.time.heart_disease_gone"

    // the duels screen
    case duelsTitle = "duels.title"
    case duelsNone = "duels.none"
    case duelsPeriod7 = "duels.period7"
    case duelsPeriod30 = "duels.period30"
    case duelsPeriod90 = "duels.period90"
    case duelsPeriod180 = "duels.period180"
    case duelsFormerFriend = "duels.formerFriend"
    case duelsIncomingTitle = "duels.incomingTitle"
    /// `%@ … %@`: the name, the period (`.key`).
    case duelsIncoming = "duels.incoming"
    /// `%@`: the day and the month.
    case duelsAnswerUntil = "duels.answerUntil"
    case duelsAccept = "duels.accept"
    case duelsAcceptName = "duels.acceptName"
    case duelsDecline = "duels.decline"
    case duelsDeclineName = "duels.declineName"
    /// `%@ … %@`: the name, the day and the month.
    case duelsAccepted = "duels.accepted"
    case duelsAcceptedNoDate = "duels.acceptedNoDate"
    case duelsDeclined = "duels.declined"
    case duelsOutgoingTitle = "duels.outgoingTitle"
    case duelsOutgoing = "duels.outgoing"
    case duelsWithdraw = "duels.withdraw"
    case duelsWithdrawName = "duels.withdrawName"
    case duelsWithdrawn = "duels.withdrawn"
    case duelsRunningTitle = "duels.runningTitle"
    case duelsAgainst = "duels.against"
    /// `%@, %@ to %@`: the period (`.key`), the two ends.
    case duelsDates = "duels.dates"
    // The four sentences with a percentage are the app's own keys: the web's words (`duels.youLess`, …) with the
    // percent sign escaped (`%%`), which a format string needs (`TextKey.percentKeysOfTheWeb`).
    /// `%lld`: the percentage.
    case duelsYouLess = "duels.percentYouLess"
    case duelsYouMore = "duels.percentYouMore"
    /// `%@: %lld`: the name, the percentage.
    case duelsTheyLess = "duels.percentTheyLess"
    case duelsTheyMore = "duels.percentTheyMore"
    /// Plural, `%@: %lld`: the name, the friend's counted days.
    case duelsCounted = "duels.counted"
    case duelsAhead = "duels.ahead"
    case duelsBehind = "duels.behind"
    case duelsLevel = "duels.level"
    case duelsNoDayYet = "duels.noDayYet"
    case duelsStandingLater = "duels.standingLater"
    case duelsRunningNote = "duels.runningNote"
    case duelsShowDays = "duels.showDays"
    case duelsShowDaysName = "duels.showDaysName"
    case duelsDaysTable = "duels.daysTable"
    case duelsDay = "duels.day"
    case duelsYou = "duels.you"
    case duelsDayLevelSmokeFree = "duels.dayLevel.smoke_free"
    case duelsDayLevelWellUnder = "duels.dayLevel.well_under"
    case duelsDayLevelUnder = "duels.dayLevel.under"
    case duelsDayLevelNotUnder = "duels.dayLevel.not_under"
    case duelsStillOpen = "duels.stillOpen"
    case duelsNotFinal = "duels.notFinal"
    case duelsFinishedTitle = "duels.finishedTitle"
    case duelsWon = "duels.won"
    case duelsLost = "duels.lost"
    case duelsDraw = "duels.draw"
    case duelsWonAnonymous = "duels.wonAnonymous"
    case duelsLostAnonymous = "duels.lostAnonymous"
    case duelsDrawAnonymous = "duels.drawAnonymous"
    /// `+%lld XP`.
    case duelsXp = "duels.xp"
    case duelsDeclinedByThem = "duels.declinedByThem"
    case duelsDeclinedAnonymous = "duels.declinedAnonymous"
    case duelsExpiredMine = "duels.expiredMine"
    case duelsExpiredMineAnonymous = "duels.expiredMineAnonymous"
    case duelsExpiredTheirs = "duels.expiredTheirs"
    case duelsExpiredTheirsAnonymous = "duels.expiredTheirsAnonymous"
    case duelsCancelled = "duels.cancelled"
    case duelsForfeited = "duels.forfeited"
    case duelsNewTitle = "duels.newTitle"
    case duelsWhom = "duels.whom"
    case duelsPeriod = "duels.period"
    case duelsChallenge = "duels.challenge"
    case duelsChallenged = "duels.challenged"
    case duelsNoFriends = "duels.noFriends"
    case duelsToFriends = "duels.toFriends"
    case duelsProblemExists = "duels.problem.exists"
    case duelsProblemLimit = "duels.problem.limit"
    case duelsProblemNotFriends = "duels.problem.notFriends"
    case duelsProblemNotOpen = "duels.problem.notOpen"
    case duelsProblemNotFound = "duels.problem.notFound"
    case duelsProblemPlanRequired = "duels.problem.planRequired"

    // the leagues screen
    case leaguesTitle = "leagues.title"
    case leaguesWhich = "leagues.which"
    case leaguesWeek = "leagues.week"
    case leaguesMonth = "leagues.month"
    case leaguesQuarter = "leagues.quarter"
    case leaguesHalfYear = "leagues.halfYear"
    case leaguesXpOfWeek = "leagues.xpOfWeek"
    /// `%@ to %@`: the two ends.
    case leaguesDates = "leagues.dates"
    case leaguesStandings = "leagues.standings"
    case leaguesYou = "leagues.you"
    /// `%lld.`
    case leaguesRank = "leagues.rank"
    /// `%lld %% less`: the app's own key, the web's `leagues.less` with the percent sign escaped.
    case leaguesLess = "leagues.percentLess"
    /// The web's `leagues.more` with the percent sign escaped.
    case leaguesMore = "leagues.percentMore"
    case leaguesAhead = "leagues.ahead"
    case leaguesLevel = "leagues.level"
    case leaguesBehind = "leagues.behind"
    case leaguesNotCompared = "leagues.notCompared"
    case leaguesNoDayYet = "leagues.noDayYet"
    case leaguesNoDayCounted = "leagues.noDayCounted"
    case leaguesTooFewDays = "leagues.tooFewDays"
    case leaguesAlone = "leagues.alone"
    case leaguesAddFriends = "leagues.addFriends"
    /// Plural, `%lld` smoke-free days.
    case leaguesSmokeFree = "leagues.smokeFree"
    /// Plural, `%lld` check-ins.
    case leaguesCheckIns = "leagues.checkIns"
    /// Plural, `%lld` days counted.
    case leaguesCounted = "leagues.counted"
    case leaguesRunning = "leagues.running"
    case leaguesOverNotFinal = "leagues.overNotFinal"
    /// `%@ of %lld … %lld XP`: the rank as an ordinal (`OrdinalWords`), the participants, the XP.
    case leaguesAward = "leagues.award"
    /// `%@ of %lld`.
    case leaguesAwardNoXp = "leagues.awardNoXp"
    case leaguesBefore = "leagues.before"
    case leaguesCurrent = "leagues.current"
    case leaguesNotFound = "leagues.notFound"
    /// `%lld XP`.
    case leaguesXp = "leagues.xp"
    case leaguesXpNote = "leagues.xpNote"
    case leaguesProblemPlanRequired = "leagues.problem.planRequired"

    /// The placeholders of the keys of slice 3 (`argumentKinds`); a key that is not here has none.
    static let slice3ArgumentKinds: [TextKey: [PhraseArgument.Kind]] = [
        .friendsLevel: [.number], .friendsXp: [.number], .friendsCheckInStreak: [.number], .friendsUnderLimitStreak: [.number],
        .friendsBadges: [.number],
        .friendsBadgesOf: [.text], .friendsMilestonesOf: [.text], .friendsRemoveName: [.text], .friendsBlockName: [.text],
        .friendsIncoming: [.text], .friendsAcceptName: [.text], .friendsDeclineName: [.text], .friendsOutgoing: [.text],
        .friendsWithdrawName: [.text], .friendsRequestSent: [.text, .text], .friendsNowFriends: [.text], .friendsDeclined: [.text],
        .friendsWithdrawn: [.text], .friendsRemoveQuestion: [.text], .friendsRemoveText: [.text], .friendsRemoveKeep: [.text],
        .friendsRemoved: [.text], .friendsBlockQuestion: [.text], .friendsBlockText: [.text, .text], .friendsBlocked: [.text],
        .friendsUnblockName: [.text], .friendsUnblocked: [.text], .friendsNudgeName: [.text], .friendsNudged: [.text, .text],
        .friendsAlreadyNudged: [.text], .friendsProblemFriendGone: [.text], .friendsProblemBlockGone: [.text],
        .duelsIncoming: [.text, .text], .duelsAnswerUntil: [.text], .duelsAcceptName: [.text], .duelsDeclineName: [.text],
        .duelsAccepted: [.text, .text], .duelsAcceptedNoDate: [.text], .duelsDeclined: [.text], .duelsOutgoing: [.text],
        .duelsWithdrawName: [.text], .duelsWithdrawn: [.text], .duelsAgainst: [.text], .duelsDates: [.text, .text, .text],
        .duelsYouLess: [.number], .duelsYouMore: [.number], .duelsTheyLess: [.text, .number], .duelsTheyMore: [.text, .number],
        .duelsCounted: [.text, .number], .duelsBehind: [.text], .duelsShowDaysName: [.text], .duelsDaysTable: [.text],
        .duelsWon: [.text], .duelsLost: [.text], .duelsDraw: [.text], .duelsXp: [.number], .duelsDeclinedByThem: [.text],
        .duelsExpiredMine: [.text], .duelsExpiredTheirs: [.text], .duelsChallenged: [.text],
        .leaguesDates: [.text, .text], .leaguesRank: [.number], .leaguesLess: [.number], .leaguesMore: [.number],
        .leaguesSmokeFree: [.number], .leaguesCheckIns: [.number], .leaguesCounted: [.number],
        .leaguesAward: [.text, .number, .number], .leaguesAwardNoXp: [.text, .number], .leaguesXp: [.number],
    ]

    /// The keys of slice 3 with plural forms (`isPlural`).
    static let slice3Plurals: Set<TextKey> = [
        .friendsCheckInStreak, .friendsUnderLimitStreak, .friendsBadges, .duelsCounted,
        .leaguesSmokeFree, .leaguesCheckIns, .leaguesCounted,
    ]

    /// The keys of slice 3 the web does not have (`appOnly`).
    static let slice3AppOnly: Set<TextKey> = [
        .friendsShare, .duelsYouLess, .duelsYouMore, .duelsTheyLess, .duelsTheyMore, .leaguesLess, .leaguesMore,
    ]

    /// The keys whose words are the web's with the percent sign escaped (`%` → `%%`), and the web's key of each.
    public static let percentKeysOfTheWeb: [TextKey: String] = [
        .duelsYouLess: "duels.youLess", .duelsYouMore: "duels.youMore", .duelsTheyLess: "duels.theyLess",
        .duelsTheyMore: "duels.theyMore", .leaguesLess: "leagues.less", .leaguesMore: "leagues.more",
    ]

    // MARK: - slice 4: the feed, the progress, the settings, "More", notifications on the device; the audit's keys
    //
    // The web's words (`feed.*`, `badges.about.*`, `milestones.name|after|summary.*`, `progressScreen.*`, `settings.*`,
    // `more.*`, `nav.feed|progress|settings`). Their placeholders are in `slice4ArgumentKinds`, their plurals in
    // `slice4Plurals`, the app's own in `slice4AppOnly` (read by `argumentKinds`, `isPlural` and `appOnly` above).
    // Left out on purpose: `feed.yourReaction` (a sentence inside a sentence, which a `Phrase` cannot hold: the view
    // names the group of an entry's reaction buttons with the entry's sentence), the browser's `settings.push.*` but
    // `about`, `notOn` and `notOff` (the device's words are the app's own, `settings.device.*`),
    // `settings.data.downloaded` (a share sheet, not a download: `settings.data.ready`), `settings.delete.noAnswer`
    // ("Load the page again": `settings.delete.noAnswerApp`), `progressScreen.newBadgeLabel` is kept (the name of the
    // celebration for VoiceOver).

    /// The app's own (the audit of the dashboard round): "Done" above the number pad.
    case commonDone = "common.done"
    /// The app's own (the audit, A5): logs that waited on the device could not be read and are lost.
    case dashboardLogsLost = "dashboard.logsLost"
    /// The app's own (the audit of slice 3, I3): the question before a friend request from a link.
    case friendsLinkQuestion = "friends.linkQuestion"
    /// `%@`: the invite code.
    case friendsLinkQuestionText = "friends.linkQuestionText"
    case friendsLinkKeep = "friends.linkKeep"

    // the main menu's page "More"
    case navFeed = "nav.feed"
    case navProgress = "nav.progress"
    case navSettings = "nav.settings"
    case moreTitle = "more.title"
    case moreFeed = "more.feed"
    case moreProgress = "more.progress"
    case moreSettings = "more.settings"

    // the feed
    case feedTitle = "feed.title"
    case feedList = "feed.list"
    case feedEmpty = "feed.empty"
    case feedLoadFailed = "feed.loadFailed"
    /// `%@ reached level %lld.`
    case feedLevelUp = "feed.levelUp"
    case feedLevelUpMine = "feed.levelUpMine"
    /// `%@`: the name, `%@`: the badge's name (`.key`).
    case feedBadge = "feed.badge"
    case feedBadgeMine = "feed.badgeMine"
    case feedDuelWon = "feed.duelWon"
    case feedDuelWonMine = "feed.duelWonMine"
    case feedDuelWonAnonymous = "feed.duelWonAnonymous"
    case feedDuelWonAnonymousMine = "feed.duelWonAnonymousMine"
    case feedDuelDraw = "feed.duelDraw"
    case feedDuelDrawMine = "feed.duelDrawMine"
    case feedDuelDrawAnonymous = "feed.duelDrawAnonymous"
    case feedDuelDrawAnonymousMine = "feed.duelDrawAnonymousMine"
    /// `%@`: the name, `%@`: the milestone's words (`milestones.name.*`, `.key`).
    case feedMilestone = "feed.milestone"
    case feedMilestoneMine = "feed.milestoneMine"
    case feedReactions = "feed.reactions"
    case feedReactionCheer = "feed.reaction.cheer"
    case feedReactionStrong = "feed.reaction.strong"
    case feedReactionKeepGoing = "feed.reaction.keep_going"
    case feedReactedCheer = "feed.reacted.cheer"
    case feedReactedStrong = "feed.reacted.strong"
    case feedReactedKeepGoing = "feed.reacted.keep_going"
    /// `+%lld XP for your reaction.`
    case feedEarned = "feed.earned"
    case feedProblemEntryGone = "feed.problem.entryGone"
    case feedProblemOwnEntry = "feed.problem.ownEntry"

    // what each badge is for (the progress screen)
    case badgeAboutFirstCheckIn = "badges.about.first_check_in"
    case badgeAboutFirstSmokeFreeDay = "badges.about.first_smoke_free_day"
    case badgeAboutCheckInStreak7 = "badges.about.check_in_streak_7"
    case badgeAboutCheckInStreak30 = "badges.about.check_in_streak_30"
    case badgeAboutCheckInStreak100 = "badges.about.check_in_streak_100"
    case badgeAboutCheckInStreak365 = "badges.about.check_in_streak_365"
    case badgeAboutUnderLimitStreak7 = "badges.about.under_limit_streak_7"
    case badgeAboutUnderLimitStreak30 = "badges.about.under_limit_streak_30"
    case badgeAboutLimitHalved = "badges.about.limit_halved"
    case badgeAboutTargetReached = "badges.about.target_reached"
    case badgeAboutFirstDuelWon = "badges.about.first_duel_won"
    case badgeAboutFiveDuelsWon = "badges.about.five_duels_won"
    case badgeAboutLeagueChampionWeek = "badges.about.league_champion_week"
    case badgeAboutLeagueChampionMonth = "badges.about.league_champion_month"
    case badgeAboutLeagueChampionQuarter = "badges.about.league_champion_quarter"
    case badgeAboutLeagueChampionHalfYear = "badges.about.league_champion_half_year"
    case badgeAboutCheerleader = "badges.about.cheerleader"

    // the health milestones: in the feed (`name`), on the progress screen (`after`, `summary`)
    case milestoneNameHeartRate = "milestones.name.heart_rate"
    case milestoneNameCarbonMonoxide = "milestones.name.carbon_monoxide"
    case milestoneNameCirculation = "milestones.name.circulation"
    case milestoneNameBreathing = "milestones.name.breathing"
    case milestoneNameHeartDiseaseHalved = "milestones.name.heart_disease_halved"
    case milestoneNameStroke = "milestones.name.stroke"
    case milestoneNameLungCancerHalved = "milestones.name.lung_cancer_halved"
    case milestoneNameHeartDiseaseGone = "milestones.name.heart_disease_gone"
    case milestoneAfterHeartRate = "milestones.after.heart_rate"
    case milestoneAfterCarbonMonoxide = "milestones.after.carbon_monoxide"
    case milestoneAfterCirculation = "milestones.after.circulation"
    case milestoneAfterBreathing = "milestones.after.breathing"
    case milestoneAfterHeartDiseaseHalved = "milestones.after.heart_disease_halved"
    case milestoneAfterStroke = "milestones.after.stroke"
    case milestoneAfterLungCancerHalved = "milestones.after.lung_cancer_halved"
    case milestoneAfterHeartDiseaseGone = "milestones.after.heart_disease_gone"
    case milestoneSummaryHeartRate = "milestones.summary.heart_rate"
    case milestoneSummaryCarbonMonoxide = "milestones.summary.carbon_monoxide"
    case milestoneSummaryCirculation = "milestones.summary.circulation"
    case milestoneSummaryBreathing = "milestones.summary.breathing"
    case milestoneSummaryHeartDiseaseHalved = "milestones.summary.heart_disease_halved"
    case milestoneSummaryStroke = "milestones.summary.stroke"
    case milestoneSummaryLungCancerHalved = "milestones.summary.lung_cancer_halved"
    case milestoneSummaryHeartDiseaseGone = "milestones.summary.heart_disease_gone"

    // the progress screen
    case progressScreenTitle = "progressScreen.title"
    case progressScreenBadges = "progressScreen.badges"
    case progressScreenBadgesFailed = "progressScreen.badgesFailed"
    case progressScreenWhenAwarded = "progressScreen.whenAwarded"
    /// `%lld of %lld earned`.
    case progressScreenEarnedCount = "progressScreen.earnedCount"
    /// `Earned on %@`: the day, month and year in the account's time zone.
    case progressScreenEarnedOn = "progressScreen.earnedOn"
    case progressScreenNotYet = "progressScreen.notYet"
    case progressScreenNew = "progressScreen.new"
    case progressScreenNewBadgeLabel = "progressScreen.newBadgeLabel"
    /// `New badge: %@` (the badge's name, `.key`).
    case progressScreenNewBadge = "progressScreen.newBadge"
    case progressScreenHealth = "progressScreen.health"
    case progressScreenHealthFailed = "progressScreen.healthFailed"
    /// `Counted from %@, %@.`: the date and the time (24 hours) in the account's time zone.
    case progressScreenSince = "progressScreen.since"
    case progressScreenNothingYet = "progressScreen.nothingYet"
    case progressScreenLead = "progressScreen.lead"
    case progressScreenReached = "progressScreen.reached"
    /// `This time is reached on %@, …`.
    case progressScreenDue = "progressScreen.due"
    case progressScreenVaping = "progressScreen.vaping"
    case progressScreenDisclaimer = "progressScreen.disclaimer"
    case progressScreenSources = "progressScreen.sources"

    // the settings
    case settingsTitle = "settings.title"
    case settingsFailed = "settings.failed"
    case settingsNotSaved = "settings.notSaved"
    case settingsSave = "settings.save"
    case settingsProfileTitle = "settings.profile.title"
    case settingsProfileDisplayName = "settings.profile.displayName"
    case settingsProfileDisplayNameHint = "settings.profile.displayNameHint"
    case settingsProfileNameRequired = "settings.profile.nameRequired"
    case settingsProfileAvatar = "settings.profile.avatar"
    /// `Avatar %lld`.
    case settingsProfileAvatarNumber = "settings.profile.avatarNumber"
    case settingsProfileLanguage = "settings.profile.language"
    case settingsProfileTimeZone = "settings.profile.timeZone"
    case settingsProfileTimeZoneHint = "settings.profile.timeZoneHint"
    /// `%@`: the device's zone.
    case settingsProfileUseDeviceZone = "settings.profile.useDeviceZone"
    case settingsProfileEmail = "settings.profile.email"
    case settingsProfileEmailHint = "settings.profile.emailHint"
    case settingsProfileSave = "settings.profile.save"
    case settingsProfileSaved = "settings.profile.saved"
    case settingsProfileUnchanged = "settings.profile.unchanged"
    case settingsLanguageEn = "settings.language.en"
    case settingsLanguageDe = "settings.language.de"
    case settingsPrivacyTitle = "settings.privacy.title"
    case settingsPrivacyMilestones = "settings.privacy.milestones"
    case settingsPrivacyFromTwoWeeks = "settings.privacy.from_two_weeks"
    case settingsPrivacyFromTwoWeeksHint = "settings.privacy.from_two_weeksHint"
    case settingsPrivacyPrivate = "settings.privacy.private"
    case settingsPrivacyPrivateHint = "settings.privacy.privateHint"
    case settingsPrivacyAll = "settings.privacy.all"
    case settingsPrivacyAllHint = "settings.privacy.allHint"
    case settingsPrivacyUnknown = "settings.privacy.unknown"
    case settingsPrivacyChoose = "settings.privacy.choose"
    case settingsPrivacyFeed = "settings.privacy.feed"
    case settingsPrivacyFeedHint = "settings.privacy.feedHint"
    case settingsPrivacySaved = "settings.privacy.saved"
    case settingsNotificationsTitle = "settings.notifications.title"
    case settingsNotificationsCheckInReminder = "settings.notifications.checkInReminder"
    case settingsNotificationsReminderTime = "settings.notifications.reminderTime"
    case settingsNotificationsStreakAtRisk = "settings.notifications.streakAtRisk"
    case settingsNotificationsDuels = "settings.notifications.duels"
    case settingsNotificationsLeagues = "settings.notifications.leagues"
    case settingsNotificationsReactions = "settings.notifications.reactions"
    case settingsNotificationsNudges = "settings.notifications.nudges"
    case settingsNotificationsBadges = "settings.notifications.badges"
    case settingsNotificationsQuietHours = "settings.notifications.quietHours"
    case settingsNotificationsQuietFrom = "settings.notifications.quietFrom"
    case settingsNotificationsQuietUntil = "settings.notifications.quietUntil"
    case settingsNotificationsQuietNote = "settings.notifications.quietNote"
    case settingsNotificationsNoQuietHours = "settings.notifications.noQuietHours"
    case settingsNotificationsSaved = "settings.notifications.saved"
    case settingsPushAbout = "settings.push.about"
    case settingsPushNotOn = "settings.push.notOn"
    case settingsPushNotOff = "settings.push.notOff"
    /// The app's own words for push on the device (the web's speak of a browser).
    case settingsDeviceTitle = "settings.device.title"
    case settingsDeviceOn = "settings.device.on"
    case settingsDeviceOff = "settings.device.off"
    case settingsDeviceTurnOn = "settings.device.turnOn"
    case settingsDeviceTurnOff = "settings.device.turnOff"
    case settingsDeviceDenied = "settings.device.denied"
    case settingsDeviceNotRegistered = "settings.device.notRegistered"
    case settingsDataTitle = "settings.data.title"
    case settingsDataAbout = "settings.data.about"
    case settingsDataDownload = "settings.data.download"
    /// Plural, `%lld` minutes until the next export.
    case settingsDataLimit = "settings.data.limit"
    /// The app's own: the file is ready for the share sheet (the web's says it was downloaded).
    case settingsDataReady = "settings.data.ready"
    case settingsDeleteTitle = "settings.delete.title"
    case settingsDeleteAbout = "settings.delete.about"
    case settingsDeleteKeep = "settings.delete.keep"
    case settingsDeletePassword = "settings.delete.password"
    case settingsDeletePasswordHint = "settings.delete.passwordHint"
    case settingsDeletePasswordRequired = "settings.delete.passwordRequired"
    case settingsDeleteConfirm = "settings.delete.confirm"
    case settingsDeleteConfirmRequired = "settings.delete.confirmRequired"
    case settingsDeleteSubmit = "settings.delete.submit"
    case settingsDeleteWrongPassword = "settings.delete.wrongPassword"
    /// Plural, `%lld` minutes.
    case settingsDeleteTooMany = "settings.delete.tooMany"
    case settingsDeleteTooManyLater = "settings.delete.tooManyLater"
    case settingsDeleteServerFailed = "settings.delete.serverFailed"
    case settingsDeleteDone = "settings.delete.done"
    /// The app's own: the web's `settings.delete.noAnswer` says "Load the page again".
    case settingsDeleteNoAnswerApp = "settings.delete.noAnswerApp"
    // Your plan (FR-PLAN-01, FR-PLAN-03). The web's words of the branch `dev/web-leftovers`, not on this branch's web
    // yet: the app's own until that branch is merged (then `CatalogTests` says to take them off `slice4AppOnly`).
    case settingsPlanTitle = "settings.plan.title"
    /// `%@`: the baseline with one decimal in the account's language ("7.4", "7,4").
    case settingsPlanBaseline = "settings.plan.baseline"
    /// `%lld`: today's limit.
    case settingsPlanLimit = "settings.plan.limit"
    /// `%@`: the day, month and year from which the change counts.
    case settingsPlanPending = "settings.plan.pending"
    case settingsPlanSave = "settings.plan.save"
    case settingsPlanSaved = "settings.plan.saved"
    case settingsPlanUnchanged = "settings.plan.unchanged"

    /// The placeholders of the keys of slice 4 (`argumentKinds`); a key that is not here has none.
    static let slice4ArgumentKinds: [TextKey: [PhraseArgument.Kind]] = [
        .feedLevelUp: [.text, .number], .feedLevelUpMine: [.number], .feedBadge: [.text, .text], .feedBadgeMine: [.text],
        .feedDuelWon: [.text, .text], .feedDuelWonMine: [.text], .feedDuelWonAnonymous: [.text],
        .feedDuelDraw: [.text, .text], .feedDuelDrawMine: [.text], .feedDuelDrawAnonymous: [.text],
        .feedMilestone: [.text, .text], .feedMilestoneMine: [.text],
        .feedReactedCheer: [.text], .feedReactedStrong: [.text], .feedReactedKeepGoing: [.text], .feedEarned: [.number],
        .progressScreenEarnedCount: [.number, .number], .progressScreenEarnedOn: [.text], .progressScreenNewBadge: [.text],
        .progressScreenSince: [.text, .text], .progressScreenDue: [.text],
        .settingsProfileAvatarNumber: [.number], .settingsProfileUseDeviceZone: [.text],
        .settingsDataLimit: [.number], .settingsDeleteTooMany: [.number],
        .settingsPlanBaseline: [.text], .settingsPlanLimit: [.number], .settingsPlanPending: [.text],
        .friendsLinkQuestionText: [.text],
    ]

    /// The keys of slice 4 with plural forms (`isPlural`).
    static let slice4Plurals: Set<TextKey> = [.settingsDataLimit, .settingsDeleteTooMany]

    /// The keys of slice 4 the web does not have (`appOnly`).
    static let slice4AppOnly: Set<TextKey> = [
        .commonDone, .dashboardLogsLost, .friendsLinkQuestion, .friendsLinkQuestionText, .friendsLinkKeep,
        .settingsDeviceTitle, .settingsDeviceOn, .settingsDeviceOff, .settingsDeviceTurnOn, .settingsDeviceTurnOff,
        .settingsDeviceDenied, .settingsDeviceNotRegistered, .settingsDataReady, .settingsDeleteNoAnswerApp,
        .settingsPlanTitle, .settingsPlanBaseline, .settingsPlanLimit, .settingsPlanPending, .settingsPlanSave,
        .settingsPlanSaved, .settingsPlanUnchanged,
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
