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
            TextKey.slice3ArgumentKinds[self] ?? []
        }
    }

    /// Whether the catalog has a plural form of the key (English and German: `one` and `other`), chosen by its
    /// `%lld` argument.
    public var isPlural: Bool {
        TextKey.plurals.contains(self) || TextKey.slice3Plurals.contains(self)
    }

    /// The keys with plural forms.
    private static let plurals: Set<TextKey> = [
        .problemRateLimited, .offlineLogged,
        .dashboardLeft, .dashboardWaiting, .eventUnderLimitDay, .eventStreakExtended, .eventStreakMilestone, .progressDays, .logoutLost,
    ]

    /// The keys the web does not have: their words are the app's own.
    public static let appOnly: Set<TextKey> = TextKey.slice3AppOnly.union([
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
