package org.smokedetector.app.ui

import android.icu.text.PluralRules
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.smokedetector.app.R
import org.smokedetector.screens.Amount
import org.smokedetector.screens.DayAndMonth
import org.smokedetector.screens.DayMonthAndYear
import org.smokedetector.screens.OneDecimal
import org.smokedetector.screens.Ordinal
import org.smokedetector.screens.PluralKey
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.Text
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// The words of a screen model's Text, in the language the UI speaks (FR-I18N-01). An explicit `when` from each key to
// its resource, written from the entries of Text.kt; the compiler checks that every key has its case
// (so that lint and the resource shrinker see every resource as used, and nothing is looked up by its name).

/**
 * The text of [text], its arguments first: an argument may itself be a [Text] (the name of a product), a [DayAndMonth]
 * or a [DayMonthAndYear] (a day of the user, written as the web's `dayAndMonth` / `dayMonthAndYear` do), an [Amount]
 * (grouped for the language: "1,250" / "1.250"), an [Ordinal] ("2nd" / "2.") or a [OneDecimal] ("7.4" / "7,4").
 */
@Composable
fun words(text: Text): String = when (text) {
    is Text.Str -> {
        val args = text.args.map { arg ->
            when (arg) {
                is Text -> words(arg)
                is DayAndMonth -> dayAndMonth(arg)
                is DayMonthAndYear -> dayMonthAndYear(arg)
                is Amount -> amount(arg)
                is Ordinal -> ordinal(arg)
                is OneDecimal -> oneDecimal(arg)
                else -> arg
            }
        }.toTypedArray()
        stringResource(text.key.res, *args)
    }
    is Text.Plural -> pluralStringResource(text.key.res, text.count, text.count)
}

/** The language the UI speaks (the account's, or the device's): the first locale of the composition's configuration. */
@Composable
private fun uiLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.ENGLISH

/**
 * A local day of the user (the server's `YYYY-MM-DD`) with the day and the month in the language the UI speaks, without
 * a year: "30 November" (the British order) and "30. November". The date is read as it is (a calendar day, so in UTC by
 * construction): the device's clock and zone play no part.
 */
@Composable
fun dayAndMonth(day: DayAndMonth): String = localDay(day.date, withYear = false)

/** As [dayAndMonth], with the year: "22 November 2026" and "22. November 2026". */
@Composable
fun dayMonthAndYear(day: DayMonthAndYear): String = localDay(day.date, withYear = true)

@Composable
private fun localDay(text: String, withYear: Boolean): String {
    val locale = uiLocale()
    val german = locale.language == "de"
    val pattern = when {
        withYear && german -> "d. MMMM yyyy"
        withYear -> "d MMMM yyyy"
        german -> "d. MMMM"
        else -> "d MMMM"
    }
    val date = runCatching { LocalDate.parse(text) }.getOrNull() ?: return text

    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
}

/** A whole number grouped for the language the UI speaks: "1,250" in English, "1.250" in German (the web's `number`). */
@Composable
fun amount(value: Amount): String {
    val locale = uiLocale()
    val format = remember(locale) { NumberFormat.getIntegerInstance(locale) }

    return format.format(value.value)
}

/**
 * A number with at most one decimal place for the language the UI speaks (the web's `Intl.NumberFormat(locale,
 * {maximumFractionDigits: 1})`): "7.4" in English, "7,4" in German, "7" for 7.0. Grouped like [amount].
 */
@Composable
fun oneDecimal(value: OneDecimal): String {
    val locale = uiLocale()
    val format = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 1
        }
    }

    return format.format(value.value)
}

/**
 * A rank as an ordinal, picked by the ordinal plural rules of the language the UI speaks (`android.icu.text.PluralRules`
 * of type ORDINAL, the web's `Intl.PluralRules({ type: "ordinal" })`): English "1st", "2nd", "3rd", "4th", "11th",
 * "21st"; German has `other` only, "2.".
 */
@Composable
fun ordinal(value: Ordinal): String {
    val locale = uiLocale()
    val rules = remember(locale) { PluralRules.forLocale(locale, PluralRules.PluralType.ORDINAL) }
    val key = when (rules.select(value.rank.toDouble())) {
        PluralRules.KEYWORD_ONE -> StringKey.LeaguesOrdinalOne
        PluralRules.KEYWORD_TWO -> StringKey.LeaguesOrdinalTwo
        PluralRules.KEYWORD_FEW -> StringKey.LeaguesOrdinalFew
        else -> StringKey.LeaguesOrdinalOther
    }

    return stringResource(key.res, value.rank)
}

@get:StringRes
val StringKey.res: Int
    get() = when (this) {
        StringKey.CommonLoading -> R.string.common_loading
        StringKey.CommonTryAgain -> R.string.common_tryAgain
        StringKey.CommonEmail -> R.string.common_email
        StringKey.CommonPassword -> R.string.common_password
        StringKey.CommonPasswordHint -> R.string.common_passwordHint
        StringKey.CommonPasswordTooShort -> R.string.common_passwordTooShort
        StringKey.CommonPasswordTooLong -> R.string.common_passwordTooLong
        StringKey.ProblemInvalidCredentials -> R.string.problem_invalidCredentials
        StringKey.ProblemRateLimitedLater -> R.string.problem_rateLimitedLater
        StringKey.ProblemNoConnection -> R.string.problem_noConnection
        StringKey.ProblemServer -> R.string.problem_server
        StringKey.ProblemUnexpected -> R.string.problem_unexpected
        StringKey.ProblemCheckFields -> R.string.problem_checkFields
        StringKey.FieldEmailRequired -> R.string.field_email_required
        StringKey.FieldEmailInvalidFormat -> R.string.field_email_invalid_format
        StringKey.FieldEmailTooLong -> R.string.field_email_too_long
        StringKey.FieldDisplayNameRequired -> R.string.field_displayName_required
        StringKey.FieldDisplayNameTooShort -> R.string.field_displayName_too_short
        StringKey.FieldDisplayNameTooLong -> R.string.field_displayName_too_long
        StringKey.FieldDisplayNameInvalidFormat -> R.string.field_displayName_invalid_format
        StringKey.FieldPasswordRequired -> R.string.field_password_required
        StringKey.FieldPasswordTooShort -> R.string.field_password_too_short
        StringKey.FieldPasswordTooLong -> R.string.field_password_too_long
        StringKey.FieldPasswordInvalidFormat -> R.string.field_password_invalid_format
        StringKey.FieldStartingBaselineRequired -> R.string.field_startingBaseline_required
        StringKey.FieldStartingBaselineOutOfRange -> R.string.field_startingBaseline_out_of_range
        StringKey.FieldStartingBaselineAlreadySet -> R.string.field_startingBaseline_baseline_already_set
        StringKey.FieldTargetRequired -> R.string.field_target_required
        StringKey.FieldTargetWrongType -> R.string.field_target_wrong_type
        StringKey.FieldTargetTooLow -> R.string.field_target_too_low
        StringKey.FieldTargetMustBeBelowBaseline -> R.string.field_target_must_be_below_baseline
        StringKey.FieldTargetGoalTargetMismatch -> R.string.field_target_goal_target_mismatch
        StringKey.FieldOther -> R.string.field_other
        StringKey.StartFailedTitle -> R.string.start_failedTitle
        StringKey.OfflineTitle -> R.string.offline_title
        StringKey.OfflineAbout -> R.string.offline_about
        StringKey.OfflineProduct -> R.string.offline_product
        StringKey.OfflineStillOffline -> R.string.offline_stillOffline
        StringKey.AccountLogOut -> R.string.account_logOut
        StringKey.ProductCigarette -> R.string.product_cigarette
        StringKey.ProductRolled -> R.string.product_rolled
        StringKey.ProductCigar -> R.string.product_cigar
        StringKey.ProductPipe -> R.string.product_pipe
        StringKey.ProductShisha -> R.string.product_shisha
        StringKey.ProductVape -> R.string.product_vape
        StringKey.ProductHeatedTobacco -> R.string.product_heated_tobacco
        StringKey.ProductOther -> R.string.product_other
        StringKey.OnboardingTitle -> R.string.onboarding_title
        StringKey.OnboardingIntro -> R.string.onboarding_intro
        StringKey.OnboardingBaseline -> R.string.onboarding_baseline
        StringKey.OnboardingBaselineHint -> R.string.onboarding_baselineHint
        StringKey.OnboardingGoal -> R.string.onboarding_goal
        StringKey.OnboardingReduce -> R.string.onboarding_reduce
        StringKey.OnboardingQuit -> R.string.onboarding_quit
        StringKey.OnboardingTarget -> R.string.onboarding_target
        StringKey.OnboardingTargetHint -> R.string.onboarding_targetHint
        StringKey.OnboardingPace -> R.string.onboarding_pace
        StringKey.OnboardingGentle -> R.string.onboarding_gentle
        StringKey.OnboardingNormal -> R.string.onboarding_normal
        StringKey.OnboardingFast -> R.string.onboarding_fast
        StringKey.OnboardingProduct -> R.string.onboarding_product
        StringKey.OnboardingSubmit -> R.string.onboarding_submit
        StringKey.OnboardingDisclaimer -> R.string.onboarding_disclaimer
        StringKey.DashboardLog -> R.string.dashboard_log
        StringKey.DashboardUndo -> R.string.dashboard_undo
        StringKey.LoginTitle -> R.string.login_title
        StringKey.LoginIntro -> R.string.login_intro
        StringKey.LoginSubmit -> R.string.login_submit
        StringKey.LoginForgot -> R.string.login_forgot
        StringKey.LoginNewHere -> R.string.login_newHere
        StringKey.LoginRegister -> R.string.login_register
        StringKey.LoginResend -> R.string.login_resend
        StringKey.LoginResent -> R.string.login_resent
        StringKey.LoginLockedForEverybody -> R.string.login_lockedForEverybody
        StringKey.LoginSetNewPassword -> R.string.login_setNewPassword
        StringKey.RegisterTitle -> R.string.register_title
        StringKey.RegisterIntro -> R.string.register_intro
        StringKey.RegisterDisplayName -> R.string.register_displayName
        StringKey.RegisterDisplayNameHint -> R.string.register_displayNameHint
        StringKey.RegisterConsentsTitle -> R.string.register_consentsTitle
        StringKey.RegisterConsentMissing -> R.string.register_consentMissing
        StringKey.RegisterPrivacyPending -> R.string.register_privacyPending
        StringKey.RegisterSubmit -> R.string.register_submit
        StringKey.RegisterHaveAccount -> R.string.register_haveAccount
        StringKey.RegisterOutdatedApp -> R.string.register_outdatedApp
        StringKey.ConsentAge18 -> R.string.consent_age18
        StringKey.ConsentArt9 -> R.string.consent_art9
        StringKey.ConsentPrivacy -> R.string.consent_privacy
        StringKey.MailNothingArrived -> R.string.mail_nothingArrived
        StringKey.MailSpam -> R.string.mail_spam
        StringKey.MailNewLinkCost -> R.string.mail_newLinkCost
        StringKey.MailOpensInBrowser -> R.string.mail_opensInBrowser
        StringKey.InboxTitle -> R.string.inbox_title
        StringKey.InboxSentTo -> R.string.inbox_sentTo
        StringKey.InboxValidity -> R.string.inbox_validity
        StringKey.InboxPassword -> R.string.inbox_password
        StringKey.InboxResend -> R.string.inbox_resend
        StringKey.InboxResent -> R.string.inbox_resent
        StringKey.ForgotTitle -> R.string.forgot_title
        StringKey.ForgotIntro -> R.string.forgot_intro
        StringKey.ForgotSubmit -> R.string.forgot_submit
        StringKey.ForgotSent -> R.string.forgot_sent
        StringKey.ForgotNotConfirmed -> R.string.forgot_notConfirmed
        StringKey.ForgotAskAgain -> R.string.forgot_askAgain
        StringKey.ForgotBackToLogin -> R.string.forgot_backToLogin
        StringKey.DashboardTitle -> R.string.dashboard_title
        StringKey.DashboardCountTitle -> R.string.dashboard_countTitle
        StringKey.DashboardCount -> R.string.dashboard_count
        StringKey.DashboardAtLimit -> R.string.dashboard_atLimit
        StringKey.DashboardOver -> R.string.dashboard_over
        StringKey.DashboardSmokeFree -> R.string.dashboard_smokeFree
        StringKey.DashboardOther -> R.string.dashboard_other
        StringKey.DashboardCheckIn -> R.string.dashboard_checkIn
        StringKey.DashboardCheckedIn -> R.string.dashboard_checkedIn
        StringKey.DashboardDayClosed -> R.string.dashboard_dayClosed
        StringKey.DashboardCannotCheckIn -> R.string.dashboard_cannotCheckIn
        StringKey.DashboardCannotKeepLogs -> R.string.dashboard_cannotKeepLogs
        StringKey.DashboardCelebration -> R.string.dashboard_celebration
        StringKey.DashboardOpenTitle -> R.string.dashboard_openTitle
        StringKey.DashboardOpenYesterday -> R.string.dashboard_openYesterday
        StringKey.DashboardOpenDay -> R.string.dashboard_openDay
        StringKey.DashboardCheckInYesterday -> R.string.dashboard_checkInYesterday
        StringKey.DashboardCheckInDay -> R.string.dashboard_checkInDay
        StringKey.DashboardStreakEndedYesterday -> R.string.dashboard_streakEndedYesterday
        StringKey.DashboardStreakEndedDay -> R.string.dashboard_streakEndedDay
        StringKey.DashboardOk -> R.string.dashboard_ok
        StringKey.DashboardNudgesTitle -> R.string.dashboard_nudgesTitle
        StringKey.DashboardNudgedBy -> R.string.dashboard_nudgedBy
        StringKey.EventCheckedIn -> R.string.event_checked_in
        StringKey.EventSmokeFreeDay -> R.string.event_smoke_free_day
        StringKey.EventFreezeEarned -> R.string.event_freeze_earned
        StringKey.EventFreezeUsed -> R.string.event_freeze_used
        StringKey.EventStreakBroken -> R.string.event_streak_broken
        StringKey.EventLevelUp -> R.string.event_level_up
        StringKey.RejectionDayFinalized -> R.string.rejection_day_finalized
        StringKey.RejectionInFuture -> R.string.rejection_in_future
        StringKey.RejectionBeforeStart -> R.string.rejection_before_start
        StringKey.RejectionDayFull -> R.string.rejection_day_full
        StringKey.RejectionNotYours -> R.string.rejection_not_yours
        StringKey.RejectionUnknown -> R.string.rejection_unknown
        StringKey.ProgressTitle -> R.string.progress_title
        StringKey.ProgressCheckInStreak -> R.string.progress_checkInStreak
        StringKey.ProgressUnderLimitStreak -> R.string.progress_underLimitStreak
        StringKey.ProgressFreezes -> R.string.progress_freezes
        StringKey.ProgressLevel -> R.string.progress_level
        StringKey.ProgressXp -> R.string.progress_xp
        StringKey.ProgressToNextLevel -> R.string.progress_toNextLevel
        StringKey.ProgressToNextLevelValue -> R.string.progress_toNextLevelValue
        StringKey.ProgressProvisional -> R.string.progress_provisional
        StringKey.LogoutQuestion -> R.string.logout_question
        StringKey.LogoutAnyway -> R.string.logout_anyway
        StringKey.LogoutStay -> R.string.logout_stay
        // slice 3
        StringKey.NavLabel -> R.string.nav_label
        StringKey.NavToday -> R.string.nav_today
        StringKey.NavFriends -> R.string.nav_friends
        StringKey.NavDuels -> R.string.nav_duels
        StringKey.NavLeagues -> R.string.nav_leagues
        StringKey.NavFeed -> R.string.nav_feed
        StringKey.NavProgress -> R.string.nav_progress
        StringKey.NavSettings -> R.string.nav_settings
        StringKey.NavMore -> R.string.nav_more
        StringKey.MoreTitle -> R.string.more_title
        StringKey.MoreFeed -> R.string.more_feed
        StringKey.MoreProgress -> R.string.more_progress
        StringKey.MoreSettings -> R.string.more_settings
        StringKey.LoginInvite -> R.string.login_invite
        StringKey.FriendsTitle -> R.string.friends_title
        StringKey.FriendsListTitle -> R.string.friends_listTitle
        StringKey.FriendsNone -> R.string.friends_none
        StringKey.FriendsLevel -> R.string.friends_level
        StringKey.FriendsXp -> R.string.friends_xp
        StringKey.FriendsBadgesLead -> R.string.friends_badgesLead
        StringKey.FriendsMilestonesLead -> R.string.friends_milestonesLead
        StringKey.FriendsBadgesOf -> R.string.friends_badgesOf
        StringKey.FriendsMilestonesOf -> R.string.friends_milestonesOf
        StringKey.FriendsRemove -> R.string.friends_remove
        StringKey.FriendsRemoveName -> R.string.friends_removeName
        StringKey.FriendsBlock -> R.string.friends_block
        StringKey.FriendsBlockName -> R.string.friends_blockName
        StringKey.FriendsIncomingTitle -> R.string.friends_incomingTitle
        StringKey.FriendsIncoming -> R.string.friends_incoming
        StringKey.FriendsAccept -> R.string.friends_accept
        StringKey.FriendsAcceptName -> R.string.friends_acceptName
        StringKey.FriendsDecline -> R.string.friends_decline
        StringKey.FriendsDeclineName -> R.string.friends_declineName
        StringKey.FriendsOutgoingTitle -> R.string.friends_outgoingTitle
        StringKey.FriendsOutgoing -> R.string.friends_outgoing
        StringKey.FriendsWithdraw -> R.string.friends_withdraw
        StringKey.FriendsWithdrawName -> R.string.friends_withdrawName
        StringKey.FriendsInviteTitle -> R.string.friends_inviteTitle
        StringKey.FriendsInviteCode -> R.string.friends_inviteCode
        StringKey.FriendsInviteText -> R.string.friends_inviteText
        StringKey.FriendsCopy -> R.string.friends_copy
        StringKey.FriendsCopied -> R.string.friends_copied
        StringKey.FriendsRenew -> R.string.friends_renew
        StringKey.FriendsRenewQuestion -> R.string.friends_renewQuestion
        StringKey.FriendsRenewText -> R.string.friends_renewText
        StringKey.FriendsRenewKeep -> R.string.friends_renewKeep
        StringKey.FriendsRenewed -> R.string.friends_renewed
        StringKey.FriendsAddTitle -> R.string.friends_addTitle
        StringKey.FriendsCode -> R.string.friends_code
        StringKey.FriendsCodeHint -> R.string.friends_codeHint
        StringKey.FriendsSend -> R.string.friends_send
        StringKey.FriendsCodeRequired -> R.string.friends_codeRequired
        StringKey.FriendsCodeFormat -> R.string.friends_codeFormat
        StringKey.FriendsCodeAmbiguous -> R.string.friends_codeAmbiguous
        StringKey.FriendsLinkBroken -> R.string.friends_linkBroken
        StringKey.FriendsRequestSent -> R.string.friends_requestSent
        StringKey.FriendsNowFriends -> R.string.friends_nowFriends
        StringKey.FriendsDeclined -> R.string.friends_declined
        StringKey.FriendsWithdrawn -> R.string.friends_withdrawn
        StringKey.FriendsRemoveQuestion -> R.string.friends_removeQuestion
        StringKey.FriendsRemoveText -> R.string.friends_removeText
        StringKey.FriendsRemoveKeep -> R.string.friends_removeKeep
        StringKey.FriendsRemoved -> R.string.friends_removed
        StringKey.FriendsBlockQuestion -> R.string.friends_blockQuestion
        StringKey.FriendsBlockText -> R.string.friends_blockText
        StringKey.FriendsBlockKeep -> R.string.friends_blockKeep
        StringKey.FriendsBlocked -> R.string.friends_blocked
        StringKey.FriendsBlockedTitle -> R.string.friends_blockedTitle
        StringKey.FriendsBlockedText -> R.string.friends_blockedText
        StringKey.FriendsUnblock -> R.string.friends_unblock
        StringKey.FriendsUnblockName -> R.string.friends_unblockName
        StringKey.FriendsUnblocked -> R.string.friends_unblocked
        StringKey.FriendsNudge -> R.string.friends_nudge
        StringKey.FriendsNudgeName -> R.string.friends_nudgeName
        StringKey.FriendsNudged -> R.string.friends_nudged
        StringKey.FriendsAlreadyNudged -> R.string.friends_alreadyNudged
        StringKey.FriendsProblemInviteNotFound -> R.string.friends_problem_inviteNotFound
        StringKey.FriendsProblemOwnInvite -> R.string.friends_problem_ownInvite
        StringKey.FriendsProblemAlreadyFriends -> R.string.friends_problem_alreadyFriends
        StringKey.FriendsProblemLimit -> R.string.friends_problem_limit
        StringKey.FriendsProblemFriendGone -> R.string.friends_problem_friendGone
        StringKey.FriendsProblemRequestGone -> R.string.friends_problem_requestGone
        StringKey.FriendsProblemBlockGone -> R.string.friends_problem_blockGone
        StringKey.FriendsShare -> R.string.friends_share
        StringKey.FriendsConfirmInvite -> R.string.friends_confirmInvite
        StringKey.FriendsInviteDismiss -> R.string.friends_inviteDismiss
        StringKey.BadgeFirstCheckIn -> R.string.badges_name_first_check_in
        StringKey.BadgeFirstSmokeFreeDay -> R.string.badges_name_first_smoke_free_day
        StringKey.BadgeCheckInStreak7 -> R.string.badges_name_check_in_streak_7
        StringKey.BadgeCheckInStreak30 -> R.string.badges_name_check_in_streak_30
        StringKey.BadgeCheckInStreak100 -> R.string.badges_name_check_in_streak_100
        StringKey.BadgeCheckInStreak365 -> R.string.badges_name_check_in_streak_365
        StringKey.BadgeUnderLimitStreak7 -> R.string.badges_name_under_limit_streak_7
        StringKey.BadgeUnderLimitStreak30 -> R.string.badges_name_under_limit_streak_30
        StringKey.BadgeLimitHalved -> R.string.badges_name_limit_halved
        StringKey.BadgeTargetReached -> R.string.badges_name_target_reached
        StringKey.BadgeFirstDuelWon -> R.string.badges_name_first_duel_won
        StringKey.BadgeFiveDuelsWon -> R.string.badges_name_five_duels_won
        StringKey.BadgeLeagueChampionWeek -> R.string.badges_name_league_champion_week
        StringKey.BadgeLeagueChampionMonth -> R.string.badges_name_league_champion_month
        StringKey.BadgeLeagueChampionQuarter -> R.string.badges_name_league_champion_quarter
        StringKey.BadgeLeagueChampionHalfYear -> R.string.badges_name_league_champion_half_year
        StringKey.BadgeCheerleader -> R.string.badges_name_cheerleader
        StringKey.MilestoneTimeHeartRate -> R.string.milestones_time_heart_rate
        StringKey.MilestoneTimeCarbonMonoxide -> R.string.milestones_time_carbon_monoxide
        StringKey.MilestoneTimeCirculation -> R.string.milestones_time_circulation
        StringKey.MilestoneTimeBreathing -> R.string.milestones_time_breathing
        StringKey.MilestoneTimeHeartDiseaseHalved -> R.string.milestones_time_heart_disease_halved
        StringKey.MilestoneTimeStroke -> R.string.milestones_time_stroke
        StringKey.MilestoneTimeLungCancerHalved -> R.string.milestones_time_lung_cancer_halved
        StringKey.MilestoneTimeHeartDiseaseGone -> R.string.milestones_time_heart_disease_gone
        StringKey.SocialLimit -> R.string.social_limit
        StringKey.DuelsTitle -> R.string.duels_title
        StringKey.DuelsNone -> R.string.duels_none
        StringKey.DuelsPeriod7 -> R.string.duels_period7
        StringKey.DuelsPeriod30 -> R.string.duels_period30
        StringKey.DuelsPeriod90 -> R.string.duels_period90
        StringKey.DuelsPeriod180 -> R.string.duels_period180
        StringKey.DuelsFormerFriend -> R.string.duels_formerFriend
        StringKey.DuelsIncomingTitle -> R.string.duels_incomingTitle
        StringKey.DuelsIncoming -> R.string.duels_incoming
        StringKey.DuelsAnswerUntil -> R.string.duels_answerUntil
        StringKey.DuelsAccept -> R.string.duels_accept
        StringKey.DuelsAcceptName -> R.string.duels_acceptName
        StringKey.DuelsDecline -> R.string.duels_decline
        StringKey.DuelsDeclineName -> R.string.duels_declineName
        StringKey.DuelsAccepted -> R.string.duels_accepted
        StringKey.DuelsAcceptedNoDate -> R.string.duels_acceptedNoDate
        StringKey.DuelsDeclined -> R.string.duels_declined
        StringKey.DuelsOutgoingTitle -> R.string.duels_outgoingTitle
        StringKey.DuelsOutgoing -> R.string.duels_outgoing
        StringKey.DuelsWithdraw -> R.string.duels_withdraw
        StringKey.DuelsWithdrawName -> R.string.duels_withdrawName
        StringKey.DuelsWithdrawn -> R.string.duels_withdrawn
        StringKey.DuelsRunningTitle -> R.string.duels_runningTitle
        StringKey.DuelsAgainst -> R.string.duels_against
        StringKey.DuelsDates -> R.string.duels_dates
        StringKey.DuelsYouLess -> R.string.duels_youLess
        StringKey.DuelsYouMore -> R.string.duels_youMore
        StringKey.DuelsTheyLess -> R.string.duels_theyLess
        StringKey.DuelsTheyMore -> R.string.duels_theyMore
        StringKey.DuelsCountedOne -> R.string.duels_counted_one
        StringKey.DuelsCountedOther -> R.string.duels_counted_other
        StringKey.DuelsAhead -> R.string.duels_ahead
        StringKey.DuelsBehind -> R.string.duels_behind
        StringKey.DuelsLevel -> R.string.duels_level
        StringKey.DuelsNoDayYet -> R.string.duels_noDayYet
        StringKey.DuelsStandingLater -> R.string.duels_standingLater
        StringKey.DuelsRunningNote -> R.string.duels_runningNote
        StringKey.DuelsShowDays -> R.string.duels_showDays
        StringKey.DuelsShowDaysName -> R.string.duels_showDaysName
        StringKey.DuelsDaysTable -> R.string.duels_daysTable
        StringKey.DuelsDay -> R.string.duels_day
        StringKey.DuelsYou -> R.string.duels_you
        StringKey.DuelsDayLevelSmokeFree -> R.string.duels_dayLevel_smoke_free
        StringKey.DuelsDayLevelWellUnder -> R.string.duels_dayLevel_well_under
        StringKey.DuelsDayLevelUnder -> R.string.duels_dayLevel_under
        StringKey.DuelsDayLevelNotUnder -> R.string.duels_dayLevel_not_under
        StringKey.DuelsStillOpen -> R.string.duels_stillOpen
        StringKey.DuelsNotFinal -> R.string.duels_notFinal
        StringKey.DuelsFinishedTitle -> R.string.duels_finishedTitle
        StringKey.DuelsWon -> R.string.duels_won
        StringKey.DuelsLost -> R.string.duels_lost
        StringKey.DuelsDraw -> R.string.duels_draw
        StringKey.DuelsWonAnonymous -> R.string.duels_wonAnonymous
        StringKey.DuelsLostAnonymous -> R.string.duels_lostAnonymous
        StringKey.DuelsDrawAnonymous -> R.string.duels_drawAnonymous
        StringKey.DuelsXp -> R.string.duels_xp
        StringKey.DuelsDeclinedByThem -> R.string.duels_declinedByThem
        StringKey.DuelsDeclinedAnonymous -> R.string.duels_declinedAnonymous
        StringKey.DuelsExpiredMine -> R.string.duels_expiredMine
        StringKey.DuelsExpiredMineAnonymous -> R.string.duels_expiredMineAnonymous
        StringKey.DuelsExpiredTheirs -> R.string.duels_expiredTheirs
        StringKey.DuelsExpiredTheirsAnonymous -> R.string.duels_expiredTheirsAnonymous
        StringKey.DuelsCancelled -> R.string.duels_cancelled
        StringKey.DuelsForfeited -> R.string.duels_forfeited
        StringKey.DuelsNewTitle -> R.string.duels_newTitle
        StringKey.DuelsWhom -> R.string.duels_whom
        StringKey.DuelsPeriod -> R.string.duels_period
        StringKey.DuelsChallenge -> R.string.duels_challenge
        StringKey.DuelsChallenged -> R.string.duels_challenged
        StringKey.DuelsNoFriends -> R.string.duels_noFriends
        StringKey.DuelsToFriends -> R.string.duels_toFriends
        StringKey.DuelsProblemExists -> R.string.duels_problem_exists
        StringKey.DuelsProblemLimit -> R.string.duels_problem_limit
        StringKey.DuelsProblemNotFriends -> R.string.duels_problem_notFriends
        StringKey.DuelsProblemNotOpen -> R.string.duels_problem_notOpen
        StringKey.DuelsProblemNotFound -> R.string.duels_problem_notFound
        StringKey.DuelsProblemPlanRequired -> R.string.duels_problem_planRequired
        StringKey.LeaguesTitle -> R.string.leagues_title
        StringKey.LeaguesWhich -> R.string.leagues_which
        StringKey.LeaguesWeek -> R.string.leagues_week
        StringKey.LeaguesMonth -> R.string.leagues_month
        StringKey.LeaguesQuarter -> R.string.leagues_quarter
        StringKey.LeaguesHalfYear -> R.string.leagues_halfYear
        StringKey.LeaguesXpOfWeek -> R.string.leagues_xpOfWeek
        StringKey.LeaguesDates -> R.string.leagues_dates
        StringKey.LeaguesStandings -> R.string.leagues_standings
        StringKey.LeaguesYou -> R.string.leagues_you
        StringKey.LeaguesRank -> R.string.leagues_rank
        StringKey.LeaguesLess -> R.string.leagues_less
        StringKey.LeaguesMore -> R.string.leagues_more
        StringKey.LeaguesAhead -> R.string.leagues_ahead
        StringKey.LeaguesLevel -> R.string.leagues_level
        StringKey.LeaguesBehind -> R.string.leagues_behind
        StringKey.LeaguesNotCompared -> R.string.leagues_notCompared
        StringKey.LeaguesNoDayYet -> R.string.leagues_noDayYet
        StringKey.LeaguesNoDayCounted -> R.string.leagues_noDayCounted
        StringKey.LeaguesTooFewDays -> R.string.leagues_tooFewDays
        StringKey.LeaguesAlone -> R.string.leagues_alone
        StringKey.LeaguesAddFriends -> R.string.leagues_addFriends
        StringKey.LeaguesRunning -> R.string.leagues_running
        StringKey.LeaguesOverNotFinal -> R.string.leagues_overNotFinal
        StringKey.LeaguesAward -> R.string.leagues_award
        StringKey.LeaguesAwardNoXp -> R.string.leagues_awardNoXp
        StringKey.LeaguesOrdinalOne -> R.string.leagues_ordinalOne
        StringKey.LeaguesOrdinalTwo -> R.string.leagues_ordinalTwo
        StringKey.LeaguesOrdinalFew -> R.string.leagues_ordinalFew
        StringKey.LeaguesOrdinalOther -> R.string.leagues_ordinalOther
        StringKey.LeaguesBefore -> R.string.leagues_before
        StringKey.LeaguesCurrent -> R.string.leagues_current
        StringKey.LeaguesNotFound -> R.string.leagues_notFound
        StringKey.LeaguesXp -> R.string.leagues_xp
        StringKey.LeaguesXpNote -> R.string.leagues_xpNote
        StringKey.LeaguesProblemPlanRequired -> R.string.leagues_problem_planRequired
        // slice 4
        StringKey.FeedTitle -> R.string.feed_title
        StringKey.FeedList -> R.string.feed_list
        StringKey.FeedEmpty -> R.string.feed_empty
        StringKey.FeedLoadFailed -> R.string.feed_loadFailed
        StringKey.FeedLevelUp -> R.string.feed_levelUp
        StringKey.FeedLevelUpMine -> R.string.feed_levelUpMine
        StringKey.FeedBadge -> R.string.feed_badge
        StringKey.FeedBadgeMine -> R.string.feed_badgeMine
        StringKey.FeedDuelWon -> R.string.feed_duelWon
        StringKey.FeedDuelWonMine -> R.string.feed_duelWonMine
        StringKey.FeedDuelWonAnonymous -> R.string.feed_duelWonAnonymous
        StringKey.FeedDuelWonAnonymousMine -> R.string.feed_duelWonAnonymousMine
        StringKey.FeedDuelDraw -> R.string.feed_duelDraw
        StringKey.FeedDuelDrawMine -> R.string.feed_duelDrawMine
        StringKey.FeedDuelDrawAnonymous -> R.string.feed_duelDrawAnonymous
        StringKey.FeedDuelDrawAnonymousMine -> R.string.feed_duelDrawAnonymousMine
        StringKey.FeedMilestone -> R.string.feed_milestone
        StringKey.FeedMilestoneMine -> R.string.feed_milestoneMine
        StringKey.FeedYourReaction -> R.string.feed_yourReaction
        StringKey.FeedReactions -> R.string.feed_reactions
        StringKey.FeedReactionCheer -> R.string.feed_reaction_cheer
        StringKey.FeedReactionStrong -> R.string.feed_reaction_strong
        StringKey.FeedReactionKeepGoing -> R.string.feed_reaction_keep_going
        StringKey.FeedReactedCheer -> R.string.feed_reacted_cheer
        StringKey.FeedReactedStrong -> R.string.feed_reacted_strong
        StringKey.FeedReactedKeepGoing -> R.string.feed_reacted_keep_going
        StringKey.FeedEarned -> R.string.feed_earned
        StringKey.FeedProblemEntryGone -> R.string.feed_problem_entryGone
        StringKey.FeedProblemOwnEntry -> R.string.feed_problem_ownEntry
        StringKey.BadgeAboutFirstCheckIn -> R.string.badges_about_first_check_in
        StringKey.BadgeAboutFirstSmokeFreeDay -> R.string.badges_about_first_smoke_free_day
        StringKey.BadgeAboutCheckInStreak7 -> R.string.badges_about_check_in_streak_7
        StringKey.BadgeAboutCheckInStreak30 -> R.string.badges_about_check_in_streak_30
        StringKey.BadgeAboutCheckInStreak100 -> R.string.badges_about_check_in_streak_100
        StringKey.BadgeAboutCheckInStreak365 -> R.string.badges_about_check_in_streak_365
        StringKey.BadgeAboutUnderLimitStreak7 -> R.string.badges_about_under_limit_streak_7
        StringKey.BadgeAboutUnderLimitStreak30 -> R.string.badges_about_under_limit_streak_30
        StringKey.BadgeAboutLimitHalved -> R.string.badges_about_limit_halved
        StringKey.BadgeAboutTargetReached -> R.string.badges_about_target_reached
        StringKey.BadgeAboutFirstDuelWon -> R.string.badges_about_first_duel_won
        StringKey.BadgeAboutFiveDuelsWon -> R.string.badges_about_five_duels_won
        StringKey.BadgeAboutLeagueChampionWeek -> R.string.badges_about_league_champion_week
        StringKey.BadgeAboutLeagueChampionMonth -> R.string.badges_about_league_champion_month
        StringKey.BadgeAboutLeagueChampionQuarter -> R.string.badges_about_league_champion_quarter
        StringKey.BadgeAboutLeagueChampionHalfYear -> R.string.badges_about_league_champion_half_year
        StringKey.BadgeAboutCheerleader -> R.string.badges_about_cheerleader
        StringKey.MilestoneNameHeartRate -> R.string.milestones_name_heart_rate
        StringKey.MilestoneNameCarbonMonoxide -> R.string.milestones_name_carbon_monoxide
        StringKey.MilestoneNameCirculation -> R.string.milestones_name_circulation
        StringKey.MilestoneNameBreathing -> R.string.milestones_name_breathing
        StringKey.MilestoneNameHeartDiseaseHalved -> R.string.milestones_name_heart_disease_halved
        StringKey.MilestoneNameStroke -> R.string.milestones_name_stroke
        StringKey.MilestoneNameLungCancerHalved -> R.string.milestones_name_lung_cancer_halved
        StringKey.MilestoneNameHeartDiseaseGone -> R.string.milestones_name_heart_disease_gone
        StringKey.MilestoneAfterHeartRate -> R.string.milestones_after_heart_rate
        StringKey.MilestoneAfterCarbonMonoxide -> R.string.milestones_after_carbon_monoxide
        StringKey.MilestoneAfterCirculation -> R.string.milestones_after_circulation
        StringKey.MilestoneAfterBreathing -> R.string.milestones_after_breathing
        StringKey.MilestoneAfterHeartDiseaseHalved -> R.string.milestones_after_heart_disease_halved
        StringKey.MilestoneAfterStroke -> R.string.milestones_after_stroke
        StringKey.MilestoneAfterLungCancerHalved -> R.string.milestones_after_lung_cancer_halved
        StringKey.MilestoneAfterHeartDiseaseGone -> R.string.milestones_after_heart_disease_gone
        StringKey.MilestoneSummaryHeartRate -> R.string.milestones_summary_heart_rate
        StringKey.MilestoneSummaryCarbonMonoxide -> R.string.milestones_summary_carbon_monoxide
        StringKey.MilestoneSummaryCirculation -> R.string.milestones_summary_circulation
        StringKey.MilestoneSummaryBreathing -> R.string.milestones_summary_breathing
        StringKey.MilestoneSummaryHeartDiseaseHalved -> R.string.milestones_summary_heart_disease_halved
        StringKey.MilestoneSummaryStroke -> R.string.milestones_summary_stroke
        StringKey.MilestoneSummaryLungCancerHalved -> R.string.milestones_summary_lung_cancer_halved
        StringKey.MilestoneSummaryHeartDiseaseGone -> R.string.milestones_summary_heart_disease_gone
        StringKey.ProgressScreenTitle -> R.string.progressScreen_title
        StringKey.ProgressScreenBadges -> R.string.progressScreen_badges
        StringKey.ProgressScreenBadgesFailed -> R.string.progressScreen_badgesFailed
        StringKey.ProgressScreenWhenAwarded -> R.string.progressScreen_whenAwarded
        StringKey.ProgressScreenEarnedCount -> R.string.progressScreen_earnedCount
        StringKey.ProgressScreenEarnedOn -> R.string.progressScreen_earnedOn
        StringKey.ProgressScreenNotYet -> R.string.progressScreen_notYet
        StringKey.ProgressScreenNew -> R.string.progressScreen_new
        StringKey.ProgressScreenNewBadgeLabel -> R.string.progressScreen_newBadgeLabel
        StringKey.ProgressScreenNewBadge -> R.string.progressScreen_newBadge
        StringKey.ProgressScreenHealth -> R.string.progressScreen_health
        StringKey.ProgressScreenHealthFailed -> R.string.progressScreen_healthFailed
        StringKey.ProgressScreenSince -> R.string.progressScreen_since
        StringKey.ProgressScreenNothingYet -> R.string.progressScreen_nothingYet
        StringKey.ProgressScreenLead -> R.string.progressScreen_lead
        StringKey.ProgressScreenReached -> R.string.progressScreen_reached
        StringKey.ProgressScreenDue -> R.string.progressScreen_due
        StringKey.ProgressScreenVaping -> R.string.progressScreen_vaping
        StringKey.ProgressScreenDisclaimer -> R.string.progressScreen_disclaimer
        StringKey.ProgressScreenSources -> R.string.progressScreen_sources
        StringKey.FieldTimeZoneInvalidValue -> R.string.field_timeZone_invalid_value
        StringKey.FieldReminderTimeInvalidFormat -> R.string.field_reminderTime_invalid_format
        StringKey.FieldQuietTimeInvalidFormat -> R.string.field_quietTime_invalid_format
        StringKey.SettingsTitle -> R.string.settings_title
        StringKey.SettingsFailed -> R.string.settings_failed
        StringKey.SettingsNotSaved -> R.string.settings_notSaved
        StringKey.SettingsSave -> R.string.settings_save
        StringKey.SettingsProfileTitle -> R.string.settings_profile_title
        StringKey.SettingsProfileDisplayName -> R.string.settings_profile_displayName
        StringKey.SettingsProfileDisplayNameHint -> R.string.settings_profile_displayNameHint
        StringKey.SettingsProfileNameRequired -> R.string.settings_profile_nameRequired
        StringKey.SettingsProfileAvatar -> R.string.settings_profile_avatar
        StringKey.SettingsProfileAvatarNumber -> R.string.settings_profile_avatarNumber
        StringKey.SettingsProfileLanguage -> R.string.settings_profile_language
        StringKey.SettingsProfileTimeZone -> R.string.settings_profile_timeZone
        StringKey.SettingsProfileTimeZoneHint -> R.string.settings_profile_timeZoneHint
        StringKey.SettingsProfileUseDeviceZone -> R.string.settings_profile_useDeviceZone
        StringKey.SettingsProfileEmail -> R.string.settings_profile_email
        StringKey.SettingsProfileEmailHint -> R.string.settings_profile_emailHint
        StringKey.SettingsProfileSave -> R.string.settings_profile_save
        StringKey.SettingsProfileSaved -> R.string.settings_profile_saved
        StringKey.SettingsProfileUnchanged -> R.string.settings_profile_unchanged
        StringKey.SettingsLanguageEn -> R.string.settings_language_en
        StringKey.SettingsLanguageDe -> R.string.settings_language_de
        StringKey.SettingsPrivacyTitle -> R.string.settings_privacy_title
        StringKey.SettingsPrivacyMilestones -> R.string.settings_privacy_milestones
        StringKey.SettingsPrivacyFromTwoWeeks -> R.string.settings_privacy_from_two_weeks
        StringKey.SettingsPrivacyFromTwoWeeksHint -> R.string.settings_privacy_from_two_weeksHint
        StringKey.SettingsPrivacyPrivate -> R.string.settings_privacy_private
        StringKey.SettingsPrivacyPrivateHint -> R.string.settings_privacy_privateHint
        StringKey.SettingsPrivacyAll -> R.string.settings_privacy_all
        StringKey.SettingsPrivacyAllHint -> R.string.settings_privacy_allHint
        StringKey.SettingsPrivacyUnknown -> R.string.settings_privacy_unknown
        StringKey.SettingsPrivacyChoose -> R.string.settings_privacy_choose
        StringKey.SettingsPrivacyFeed -> R.string.settings_privacy_feed
        StringKey.SettingsPrivacyFeedHint -> R.string.settings_privacy_feedHint
        StringKey.SettingsPrivacySaved -> R.string.settings_privacy_saved
        StringKey.SettingsNotificationsTitle -> R.string.settings_notifications_title
        StringKey.SettingsNotificationsCheckInReminder -> R.string.settings_notifications_checkInReminder
        StringKey.SettingsNotificationsReminderTime -> R.string.settings_notifications_reminderTime
        StringKey.SettingsNotificationsStreakAtRisk -> R.string.settings_notifications_streakAtRisk
        StringKey.SettingsNotificationsDuels -> R.string.settings_notifications_duels
        StringKey.SettingsNotificationsLeagues -> R.string.settings_notifications_leagues
        StringKey.SettingsNotificationsReactions -> R.string.settings_notifications_reactions
        StringKey.SettingsNotificationsNudges -> R.string.settings_notifications_nudges
        StringKey.SettingsNotificationsBadges -> R.string.settings_notifications_badges
        StringKey.SettingsNotificationsQuietHours -> R.string.settings_notifications_quietHours
        StringKey.SettingsNotificationsQuietFrom -> R.string.settings_notifications_quietFrom
        StringKey.SettingsNotificationsQuietUntil -> R.string.settings_notifications_quietUntil
        StringKey.SettingsNotificationsQuietNote -> R.string.settings_notifications_quietNote
        StringKey.SettingsNotificationsNoQuietHours -> R.string.settings_notifications_noQuietHours
        StringKey.SettingsNotificationsSaved -> R.string.settings_notifications_saved
        StringKey.SettingsPushAbout -> R.string.settings_push_about
        StringKey.SettingsPushNotOn -> R.string.settings_push_notOn
        StringKey.SettingsPushNotOff -> R.string.settings_push_notOff
        StringKey.SettingsDataTitle -> R.string.settings_data_title
        StringKey.SettingsDataAbout -> R.string.settings_data_about
        StringKey.SettingsDataDownload -> R.string.settings_data_download
        StringKey.SettingsDeleteTitle -> R.string.settings_delete_title
        StringKey.SettingsDeleteAbout -> R.string.settings_delete_about
        StringKey.SettingsDeleteKeep -> R.string.settings_delete_keep
        StringKey.SettingsDeletePassword -> R.string.settings_delete_password
        StringKey.SettingsDeletePasswordHint -> R.string.settings_delete_passwordHint
        StringKey.SettingsDeletePasswordRequired -> R.string.settings_delete_passwordRequired
        StringKey.SettingsDeleteConfirm -> R.string.settings_delete_confirm
        StringKey.SettingsDeleteConfirmRequired -> R.string.settings_delete_confirmRequired
        StringKey.SettingsDeleteSubmit -> R.string.settings_delete_submit
        StringKey.SettingsDeleteWrongPassword -> R.string.settings_delete_wrongPassword
        StringKey.SettingsDeleteTooManyLater -> R.string.settings_delete_tooManyLater
        StringKey.SettingsDeleteServerFailed -> R.string.settings_delete_serverFailed
        StringKey.SettingsDeleteDone -> R.string.settings_delete_done
        StringKey.PushTitle -> R.string.push_title
        StringKey.PushUnavailable -> R.string.push_unavailable
        StringKey.PushDenied -> R.string.push_denied
        StringKey.PushOff -> R.string.push_off
        StringKey.PushOn -> R.string.push_on
        StringKey.PushTurnOn -> R.string.push_turnOn
        StringKey.PushTurnOff -> R.string.push_turnOff
        StringKey.PushNotAnswered -> R.string.push_notAnswered
        StringKey.PushNotRegistered -> R.string.push_notRegistered
        StringKey.SettingsDataHandedOver -> R.string.settings_data_handedOver
        StringKey.SettingsDeleteNoAnswer -> R.string.settings_delete_noAnswer
        StringKey.SettingsPlanTitle -> R.string.settings_plan_title
        StringKey.SettingsPlanBaseline -> R.string.settings_plan_baseline
        StringKey.SettingsPlanLimit -> R.string.settings_plan_limit
        StringKey.SettingsPlanPending -> R.string.settings_plan_pending
        StringKey.SettingsPlanSave -> R.string.settings_plan_save
        StringKey.SettingsPlanSaved -> R.string.settings_plan_saved
        StringKey.SettingsPlanUnchanged -> R.string.settings_plan_unchanged
        StringKey.PickerClose -> R.string.picker_close
        StringKey.PickerFilter -> R.string.picker_filter
    }

@get:PluralsRes
val PluralKey.res: Int
    get() = when (this) {
        PluralKey.ProblemRateLimited -> R.plurals.problem_rateLimited
        PluralKey.OfflineLogged -> R.plurals.offline_logged
        PluralKey.DashboardLeft -> R.plurals.dashboard_left
        PluralKey.DashboardWaiting -> R.plurals.dashboard_waiting
        PluralKey.EventUnderLimitDay -> R.plurals.event_under_limit_day
        PluralKey.EventStreakExtended -> R.plurals.event_streak_extended
        PluralKey.EventStreakMilestone -> R.plurals.event_streak_milestone
        PluralKey.ProgressDays -> R.plurals.progress_days
        PluralKey.LogoutLost -> R.plurals.logout_lost
        // slice 3
        PluralKey.LeaguesSmokeFree -> R.plurals.leagues_smokeFree
        PluralKey.LeaguesCheckIns -> R.plurals.leagues_checkIns
        PluralKey.LeaguesCounted -> R.plurals.leagues_counted
        PluralKey.FriendsCheckInStreak -> R.plurals.friends_checkInStreak
        PluralKey.FriendsUnderLimitStreak -> R.plurals.friends_underLimitStreak
        PluralKey.FriendsBadges -> R.plurals.friends_badges
        // slice 4
        PluralKey.SettingsDataLimit -> R.plurals.settings_data_limit
        PluralKey.SettingsDeleteTooMany -> R.plurals.settings_delete_tooMany
    }
