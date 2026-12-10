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
 * (grouped for the language: "1,250" / "1.250") or an [Ordinal] ("2nd" / "2.").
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
    }
