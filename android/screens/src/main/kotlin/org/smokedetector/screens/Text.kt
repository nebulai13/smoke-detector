package org.smokedetector.screens

// The words a screen shows (FR-I18N-01). A screen model never builds a sentence: it names a string resource of :app
// (`res/values/strings.xml`, `res/values-de/strings.xml`) and gives its arguments; the UI looks the words up in the
// language it speaks. Static words of a screen (labels, headings) are the UI's: the model returns only what changes.
//
// Every key a screen model can return is one of the entries below. `ScreensStringsTest` checks that each exists in both
// languages with exactly the placeholders declared here, and that the words of the keys that come from the web client
// (`web`) are the web's words (web/src/i18n/en.ts and de.ts): the three clients must not drift apart. The XML files are
// generated from the web files and these entries by `android/tools/gen_strings.py`.
//
// Keep each entry on one line in the form `Name("res_name", "web.key" or null, Arg.…)`: the generator reads them.

/** What a text of a screen is: a resource key and its arguments. */
public sealed interface Text {
    /**
     * A `<string>` with its arguments in order (`%1$s`, `%2$d`, …): a [String] for [Arg.Text], an [Int] for
     * [Arg.Number]. An argument may itself be a [Text] (a product's name in "+1 %1$s"): the UI looks it up first.
     */
    public data class Str(val key: StringKey, val args: List<Any> = emptyList()) : Text

    /** A `<plurals>` for [count]; its one placeholder `%1$d` is [count]. */
    public data class Plural(val key: PluralKey, val count: Int) : Text
}

/** The kind of a placeholder: `%n$s` or `%n$d`. */
public enum class Arg { Text, Number }

/**
 * The `<string>` resources the screen models name. [resName] is the name in `strings.xml` (the web key with `_` for
 * `.`); [web] is the key of the same sentence in the web client, `null` for words only a native app has.
 */
public enum class StringKey(public val resName: String, public val web: String?, public vararg val args: Arg) {
    CommonLoading("common_loading", "common.loading"),
    CommonTryAgain("common_tryAgain", "common.tryAgain"),
    CommonEmail("common_email", "common.email"),
    CommonPassword("common_password", "common.password"),
    CommonPasswordHint("common_passwordHint", "common.passwordHint"),
    CommonPasswordTooShort("common_passwordTooShort", "common.passwordTooShort"),
    CommonPasswordTooLong("common_passwordTooLong", "common.passwordTooLong"),

    ProblemInvalidCredentials("problem_invalidCredentials", "problem.invalidCredentials"),
    ProblemRateLimitedLater("problem_rateLimitedLater", "problem.rateLimitedLater"),
    ProblemNoConnection("problem_noConnection", "problem.noConnection"),
    ProblemServer("problem_server", "problem.server"),
    ProblemUnexpected("problem_unexpected", "problem.unexpected"),
    ProblemCheckFields("problem_checkFields", "problem.checkFields"),

    FieldEmailRequired("field_email_required", "field.email.required"),
    FieldEmailInvalidFormat("field_email_invalid_format", "field.email.invalid_format"),
    FieldEmailTooLong("field_email_too_long", "field.email.too_long"),
    FieldDisplayNameRequired("field_displayName_required", "field.displayName.required"),
    FieldDisplayNameTooShort("field_displayName_too_short", "field.displayName.too_short"),
    FieldDisplayNameTooLong("field_displayName_too_long", "field.displayName.too_long"),
    FieldDisplayNameInvalidFormat("field_displayName_invalid_format", "field.displayName.invalid_format"),
    FieldPasswordRequired("field_password_required", "field.password.required"),
    FieldPasswordTooShort("field_password_too_short", "field.password.too_short"),
    FieldPasswordTooLong("field_password_too_long", "field.password.too_long"),
    FieldPasswordInvalidFormat("field_password_invalid_format", "field.password.invalid_format"),
    FieldStartingBaselineRequired("field_startingBaseline_required", "field.startingBaseline.required"),
    FieldStartingBaselineOutOfRange("field_startingBaseline_out_of_range", "field.startingBaseline.out_of_range"),
    FieldStartingBaselineAlreadySet("field_startingBaseline_baseline_already_set", "field.startingBaseline.baseline_already_set"),
    FieldTargetRequired("field_target_required", "field.target.required"),
    FieldTargetWrongType("field_target_wrong_type", "field.target.wrong_type"),
    FieldTargetTooLow("field_target_too_low", "field.target.too_low"),
    FieldTargetMustBeBelowBaseline("field_target_must_be_below_baseline", "field.target.must_be_below_baseline"),
    FieldTargetGoalTargetMismatch("field_target_goal_target_mismatch", "field.target.goal_target_mismatch"),
    FieldOther("field_other", "field.other"),

    StartFailedTitle("start_failedTitle", "start.failedTitle"),

    OfflineTitle("offline_title", "offline.title"),
    OfflineAbout("offline_about", "offline.about"),
    OfflineProduct("offline_product", "offline.product"),
    OfflineStillOffline("offline_stillOffline", "offline.stillOffline"),

    AccountLogOut("account_logOut", "account.logOut"),

    ProductCigarette("product_cigarette", "product.cigarette"),
    ProductRolled("product_rolled", "product.rolled"),
    ProductCigar("product_cigar", "product.cigar"),
    ProductPipe("product_pipe", "product.pipe"),
    ProductShisha("product_shisha", "product.shisha"),
    ProductVape("product_vape", "product.vape"),
    ProductHeatedTobacco("product_heated_tobacco", "product.heated_tobacco"),
    ProductOther("product_other", "product.other"),

    OnboardingTitle("onboarding_title", "onboarding.title"),
    OnboardingIntro("onboarding_intro", "onboarding.intro"),
    OnboardingBaseline("onboarding_baseline", "onboarding.baseline"),
    OnboardingBaselineHint("onboarding_baselineHint", "onboarding.baselineHint"),
    OnboardingGoal("onboarding_goal", "onboarding.goal"),
    OnboardingReduce("onboarding_reduce", "onboarding.reduce"),
    OnboardingQuit("onboarding_quit", "onboarding.quit"),
    OnboardingTarget("onboarding_target", "onboarding.target"),
    OnboardingTargetHint("onboarding_targetHint", "onboarding.targetHint"),
    OnboardingPace("onboarding_pace", "onboarding.pace"),
    OnboardingGentle("onboarding_gentle", "onboarding.gentle"),
    OnboardingNormal("onboarding_normal", "onboarding.normal"),
    OnboardingFast("onboarding_fast", "onboarding.fast"),
    OnboardingProduct("onboarding_product", "onboarding.product"),
    OnboardingSubmit("onboarding_submit", "onboarding.submit"),
    /** SRS LEG-04. The web client has no such key on this branch: the words were given with the task. */
    OnboardingDisclaimer("onboarding_disclaimer", null),

    DashboardLog("dashboard_log", "dashboard.log", Arg.Text),
    DashboardUndo("dashboard_undo", "dashboard.undo"),

    LoginTitle("login_title", "login.title"),
    LoginIntro("login_intro", "login.intro"),
    LoginSubmit("login_submit", "login.submit"),
    LoginForgot("login_forgot", "login.forgot"),
    LoginNewHere("login_newHere", "login.newHere"),
    LoginRegister("login_register", "login.register"),
    LoginResend("login_resend", "login.resend"),
    LoginResent("login_resent", "login.resent"),
    LoginLockedForEverybody("login_lockedForEverybody", "login.lockedForEverybody", Arg.Number),
    LoginSetNewPassword("login_setNewPassword", "login.setNewPassword"),

    RegisterTitle("register_title", "register.title"),
    RegisterIntro("register_intro", "register.intro"),
    RegisterDisplayName("register_displayName", "register.displayName"),
    RegisterDisplayNameHint("register_displayNameHint", "register.displayNameHint"),
    RegisterConsentsTitle("register_consentsTitle", "register.consentsTitle"),
    RegisterConsentMissing("register_consentMissing", "register.consentMissing"),
    RegisterPrivacyPending("register_privacyPending", "register.privacyPending"),
    RegisterSubmit("register_submit", "register.submit"),
    RegisterHaveAccount("register_haveAccount", "register.haveAccount"),
    /** The web says "load the page again"; an app cannot reload its texts: it has to be updated (LEG-03). */
    RegisterOutdatedApp("register_outdatedApp", null),

    ConsentAge18("consent_age18", "consent.age18"),
    ConsentArt9("consent_art9", "consent.art9"),
    ConsentPrivacy("consent_privacy", "consent.privacy"),

    MailNothingArrived("mail_nothingArrived", "mail.nothingArrived"),
    MailSpam("mail_spam", "mail.spam"),
    MailNewLinkCost("mail_newLinkCost", "mail.newLinkCost"),
    /** The links of the mails open the web page; the app handles no mail links yet (android/README.md). */
    MailOpensInBrowser("mail_opensInBrowser", null),

    InboxTitle("inbox_title", "inbox.title"),
    InboxSentTo("inbox_sentTo", "inbox.sentTo", Arg.Text),
    InboxValidity("inbox_validity", "inbox.validity"),
    InboxPassword("inbox_password", "inbox.password"),
    InboxResend("inbox_resend", "inbox.resend"),
    InboxResent("inbox_resent", "inbox.resent"),

    ForgotTitle("forgot_title", "forgot.title"),
    ForgotIntro("forgot_intro", "forgot.intro"),
    ForgotSubmit("forgot_submit", "forgot.submit"),
    ForgotSent("forgot_sent", "forgot.sent"),
    ForgotNotConfirmed("forgot_notConfirmed", "forgot.notConfirmed"),
    ForgotAskAgain("forgot_askAgain", "forgot.askAgain"),
    ForgotBackToLogin("forgot_backToLogin", "forgot.backToLogin"),
}

/**
 * The `<plurals>` resources the screen models name, each with one placeholder `%1$d` (the count). [web] is the web key
 * without its `_one` / `_other` ending.
 */
public enum class PluralKey(public val resName: String, public val web: String?, public vararg val args: Arg) {
    ProblemRateLimited("problem_rateLimited", "problem.rateLimited", Arg.Number),
    OfflineLogged("offline_logged", "offline.logged", Arg.Number),
}
