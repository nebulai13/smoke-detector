package org.smokedetector.app.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.smokedetector.app.R
import org.smokedetector.screens.DayAndMonth
import org.smokedetector.screens.PluralKey
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.Text
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// The words of a screen model's Text, in the language the UI speaks (FR-I18N-01). An explicit `when` from each key to
// its resource, written from the entries of Text.kt; the compiler checks that every key has its case
// (so that lint and the resource shrinker see every resource as used, and nothing is looked up by its name).

/**
 * The text of [text], its arguments first: an argument may itself be a [Text] (the name of a product), or a
 * [DayAndMonth] (a day of the user, written as the web's `dayAndMonth` does).
 */
@Composable
fun words(text: Text): String = when (text) {
    is Text.Str -> {
        val args = text.args.map { arg ->
            when (arg) {
                is Text -> words(arg)
                is DayAndMonth -> dayAndMonth(arg)
                else -> arg
            }
        }.toTypedArray()
        stringResource(text.key.res, *args)
    }
    is Text.Plural -> pluralStringResource(text.key.res, text.count, text.count)
}

/**
 * A local day of the user (the server's `YYYY-MM-DD`) with the day and the month in the language the UI speaks, without
 * a year: "30 November" (the British order) and "30. November". The date is read as it is (a calendar day, so in UTC by
 * construction): the device's clock and zone play no part.
 */
@Composable
fun dayAndMonth(day: DayAndMonth): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ENGLISH
    val pattern = if (locale.language == "de") "d. MMMM" else "d MMMM"
    val date = runCatching { LocalDate.parse(day.date) }.getOrNull() ?: return day.date

    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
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
    }
