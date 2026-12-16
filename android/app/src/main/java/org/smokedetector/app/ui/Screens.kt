package org.smokedetector.app.ui

import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.smokedetector.app.R
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.ConsentKey
import org.smokedetector.screens.ConsentVersions
import org.smokedetector.screens.GoalMode
import org.smokedetector.screens.Language
import org.smokedetector.screens.OfflineStartModel
import org.smokedetector.screens.Route
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.TaperSpeed
import org.smokedetector.screens.TextIn
import org.smokedetector.screens.nameKey
import kotlinx.coroutines.delay
import java.time.ZoneId
import java.util.Locale
import org.smokedetector.screens.Text as ScreenText

/**
 * The whole UI: the screen of [AppModel.route] and nothing else, in the account's language when one is loaded. The
 * system back button asks the app model; when it has nowhere to go back to, [leave] closes the app.
 */
@Composable
fun SmokeDetectorUi(app: SmokeDetectorApp, leave: () -> Unit) {
    val model = app.appModel
    val language by model.language.collectAsStateWithLifecycle()
    InLanguage(language) {
        SmokeDetectorTheme {
            val route by model.route.collectAsStateWithLifecycle()
            BackHandler { if (!model.back()) leave() }
            val stores: ScreenStores = viewModel()
            CompositionLocalProvider(LocalViewModelStoreOwner provides stores.ownerFor(route.key)) {
                when (val shown = route) {
                    Route.Loading -> Loading(stringResource(R.string.common_loading))
                    is Route.CannotStart -> CannotStartScreen(shown, model)
                    is Route.OfflineStart -> OfflineStartScreen(shown, model)
                    Route.Login -> LoginScreen(app)
                    Route.Register -> RegisterScreen(app)
                    Route.ForgotPassword -> ForgotPasswordScreen(app)
                    Route.Onboarding -> OnboardingScreen(app)
                    // The signed-in area: each screen of the main menu above the bar of its entries.
                    Route.Home -> MainArea(model) { SignedIn(app) { DashboardScreen(app, it) } }
                    Route.Friends -> MainArea(model) { SignedIn(app) { FriendsScreen(app, it) } }
                    Route.Duels -> MainArea(model) { SignedIn(app) { DuelsScreen(app, it) } }
                    Route.Leagues -> MainArea(model) { SignedIn(app) { LeaguesScreen(app, it) } }
                    Route.More -> MainArea(model) { SignedIn(app) { MoreScreen(app, it) } }
                    // slice 4: the screens behind "More" (the menu marks "More" on them).
                    Route.Feed -> MainArea(model) { SignedIn(app) { FeedScreen(app, it) } }
                    Route.Progress -> MainArea(model) { SignedIn(app) { ProgressScreen(app, it) } }
                    Route.Settings -> MainArea(model) { SignedIn(app) { SettingsScreen(app, it) } }
                }
            }
        }
    }
}

/** The screen a route shows, for [ScreenStores]: the offline start's retries are the same screen. */
private val Route.key: String
    get() = when (this) {
        is Route.CannotStart -> "CannotStart"
        is Route.OfflineStart -> "OfflineStart"
        else -> toString()
    }

/**
 * The account's language for everything below (FR-I18N-01), `null`: the device's. Done with a configuration of its own
 * for the composition (context, configuration and resources), which works the same on every Android version and needs
 * neither appcompat nor a restart of the activity. What it does not change: system dialogs and the keyboard keep the
 * device's language.
 */
@Composable
private fun InLanguage(language: Language?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val base = LocalConfiguration.current
    val configuration = remember(language, base) {
        Configuration(base).apply { if (language != null) setLocale(Locale.forLanguageTag(language.tag)) }
    }
    val localized = remember(configuration, context) { context.createConfigurationContext(configuration) }
    CompositionLocalProvider(
        LocalContext provides localized,
        LocalConfiguration provides configuration,
        LocalResources provides localized.resources,
        content = content,
    )
}

internal val Language.tag: String
    get() = when (this) {
        Language.De -> "de"
        Language.En -> "en"
    }

/** The device's language as the registration sends it: German when the phone speaks German, English otherwise. */
private fun deviceLanguage(): Language =
    if (Resources.getSystem().configuration.locales[0].language == "de") Language.De else Language.En

@Composable
private fun productName(product: ProductType): String = words(ScreenText.Str(product.nameKey))

@Composable
private fun CannotStartScreen(route: Route.CannotStart, model: AppModel) {
    Screen(stringResource(R.string.start_failedTitle)) {
        val focus = LocalFocusGroup.current
        Alert(route.message)
        MainButton(stringResource(R.string.common_tryAgain)) { focus?.during(model.tryAgain()) }
    }
}

/**
 * A screen of the signed-in area for the account loaded (its id names the screen's view model, so one made for another
 * account is never shown); until an account with a plan is known, "Loading…". The home screen is the dashboard
 * (slice 2), the others are slice 3's.
 */
@Composable
private fun SignedIn(app: SmokeDetectorApp, screen: @Composable (accountId: String) -> Unit) {
    val me by app.appModel.account.collectAsStateWithLifecycle()
    val account = me?.takeIf { it.onboardingComplete } ?: return Loading(stringResource(R.string.common_loading))
    screen(account.id)
}

@Composable
private fun LoginScreen(app: SmokeDetectorApp) {
    val model = viewModel { LoginViewModel(app) }.model
    val state by model.state.collectAsStateWithLifecycle()
    val note by app.appModel.loginNote.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.login_title)) {
        DeletedNote(app.appModel)
        // An invite link waits: why the login comes first.
        note?.let { Status(words(it)) }
        Paragraph(stringResource(R.string.login_intro), muted = true)
        Field(
            state.email, model::setEmail, stringResource(R.string.common_email), state.emailError,
            KeyboardType.Email, ContentType.EmailAddress + ContentType.Username,
        )
        Field(
            state.password, model::setPassword, stringResource(R.string.common_password), state.passwordError,
            KeyboardType.Password, ContentType.Password, password = true, onSubmit = { model.submit() },
        )
        Alert(state.message)
        if (state.offerReset) LinkButton(stringResource(R.string.login_setNewPassword)) { model.forgotPassword() }
        if (state.offerResend) LinkButton(stringResource(R.string.login_resend), busy = state.resending) { model.resendLink() }
        if (state.resent) Status(stringResource(R.string.login_resent))
        MainButton(stringResource(R.string.login_submit), busy = state.busy) { model.submit() }
        LinkButton(stringResource(R.string.login_forgot)) { model.forgotPassword() }
        Paragraph(stringResource(R.string.login_newHere), muted = true)
        LinkButton(stringResource(R.string.login_register)) { model.createAccount() }
    }
}

/**
 * After the account was deleted here: "Your account was deleted." in the deleted account's language
 * ([AppModel.deletedNote], a [TextIn]), while the login speaks the device's. A polite live region that is on the screen
 * from the start, filled a moment after the screen appeared (TalkBack passes over a region that arrives filled), the
 * words marked with their language so that TalkBack reads them in it.
 */
@Composable
private fun DeletedNote(model: AppModel) {
    val deleted by model.deletedNote.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf<TextIn?>(null) }
    LaunchedEffect(deleted) {
        if (deleted != null) delay(DELETED_NOTE_DELAY_MS)
        shown = deleted
    }
    val note = shown
    Box(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        if (note != null) {
            InLanguage(note.language) {
                val text = words(note.text)
                Status(text, live = false, locale = note.language.tag)
            }
        }
    }
}

private const val DELETED_NOTE_DELAY_MS = 600L

@Composable
private fun RegisterScreen(app: SmokeDetectorApp) {
    val model = viewModel { RegisterViewModel(app, deviceLanguage(), ZoneId.systemDefault().id) }.model
    val state by model.state.collectAsStateWithLifecycle()
    val inbox = state.inbox
    if (inbox != null) {
        Screen(stringResource(R.string.inbox_title)) {
            Status(words(inbox.sentTo))
            Paragraph(stringResource(R.string.inbox_validity))
            Paragraph(stringResource(R.string.inbox_password))
            Paragraph(stringResource(R.string.mail_opensInBrowser))
            LinkButton(stringResource(R.string.mail_nothingArrived), works = false) { model.toggleNothingArrived() }
            if (inbox.nothingArrivedOpen) {
                Paragraph(stringResource(R.string.mail_spam), muted = true)
                Paragraph(stringResource(R.string.mail_newLinkCost), muted = true)
                MainButton(stringResource(R.string.inbox_resend), busy = inbox.busy) { model.resend() }
            }
            if (inbox.resent) Status(stringResource(R.string.inbox_resent))
            Alert(inbox.message)
            LinkButton(stringResource(R.string.register_haveAccount)) { model.haveAccount() }
        }
        return
    }
    Screen(stringResource(R.string.register_title)) {
        Paragraph(stringResource(R.string.register_intro), muted = true)
        when (val versions = state.versions) {
            ConsentVersions.Loading -> Paragraph(stringResource(R.string.common_loading))
            is ConsentVersions.Failed -> {
                val focus = LocalFocusGroup.current
                Alert(versions.message)
                MainButton(stringResource(R.string.common_tryAgain)) { focus?.during(model.load()) }
            }
            ConsentVersions.Outdated -> Alert(ScreenText.Str(StringKey.RegisterOutdatedApp))
            ConsentVersions.Ready -> {
                Field(
                    state.displayName, model::setDisplayName, stringResource(R.string.register_displayName), state.displayNameError,
                    KeyboardType.Text, ContentType.PersonFirstName, hint = stringResource(R.string.register_displayNameHint),
                )
                Field(
                    state.email, model::setEmail, stringResource(R.string.common_email), state.emailError,
                    KeyboardType.Email, ContentType.EmailAddress + ContentType.NewUsername,
                )
                Field(
                    state.password, model::setPassword, stringResource(R.string.common_password), state.passwordError,
                    KeyboardType.Password, ContentType.NewPassword, hint = stringResource(R.string.common_passwordHint), password = true,
                    // The last field: "Done" sends the form (consents not ticked yet are then named at each box).
                    onSubmit = { model.submit() },
                )
                Text(stringResource(R.string.register_consentsTitle), style = MaterialTheme.typography.titleMedium)
                for (consent in ConsentKey.entries) {
                    CheckRow(
                        text = words(ScreenText.Str(consent.text)),
                        checked = state.consents[consent] == true,
                        problem = if (consent in state.missingConsents) stringResource(R.string.register_consentMissing) else null,
                    ) { model.setConsent(consent, it) }
                }
                Paragraph(stringResource(R.string.register_privacyPending), muted = true)
                Alert(state.message)
                MainButton(stringResource(R.string.register_submit), busy = state.busy) { model.submit() }
            }
        }
        LinkButton(stringResource(R.string.register_haveAccount)) { model.haveAccount() }
    }
}

@Composable
private fun ForgotPasswordScreen(app: SmokeDetectorApp) {
    val model = viewModel { ForgotPasswordViewModel(app) }.model
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.forgot_title)) {
        if (!state.sent) {
            Paragraph(stringResource(R.string.forgot_intro), muted = true)
            Field(
                state.email, model::setEmail, stringResource(R.string.common_email), state.emailError,
                KeyboardType.Email, ContentType.EmailAddress + ContentType.Username, onSubmit = { model.submit() },
            )
            Alert(state.message)
            MainButton(stringResource(R.string.forgot_submit), busy = state.busy) { model.submit() }
        } else {
            Status(stringResource(R.string.forgot_sent))
            Paragraph(stringResource(R.string.mail_opensInBrowser))
            LinkButton(stringResource(R.string.mail_nothingArrived), works = false) { model.toggleNothingArrived() }
            if (state.nothingArrivedOpen) {
                Paragraph(stringResource(R.string.mail_spam), muted = true)
                Paragraph(stringResource(R.string.mail_newLinkCost), muted = true)
                LinkButton(stringResource(R.string.forgot_askAgain)) { model.askAgain() }
                Paragraph(stringResource(R.string.forgot_notConfirmed), muted = true)
                LinkButton(stringResource(R.string.login_resend), busy = state.resending) { model.resendConfirmation() }
                if (state.resent) Status(stringResource(R.string.login_resent))
                Alert(state.resendMessage)
            }
        }
        LinkButton(stringResource(R.string.forgot_backToLogin)) { model.backToLogin() }
    }
}

@Composable
private fun OnboardingScreen(app: SmokeDetectorApp) {
    val me by app.appModel.account.collectAsStateWithLifecycle()
    val account = me ?: return Loading(stringResource(R.string.common_loading))
    val model = viewModel { OnboardingViewModel(app, account) }.model
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.onboarding_title)) {
        Paragraph(stringResource(R.string.onboarding_intro), muted = true)
        Paragraph(stringResource(R.string.onboarding_disclaimer), muted = true)
        Field(
            state.baseline, model::setBaseline, stringResource(R.string.onboarding_baseline), state.baselineError,
            KeyboardType.Number, null, hint = stringResource(R.string.onboarding_baselineHint), enabled = !state.busy,
            onSubmit = if (state.showsTarget) null else ({ model.submit() }),
        )
        Choices(
            stringResource(R.string.onboarding_goal), GoalMode.entries, state.goal,
            { words(ScreenText.Str(if (it == GoalMode.Reduce) StringKey.OnboardingReduce else StringKey.OnboardingQuit)) },
            model::setGoal, enabled = !state.busy,
        )
        if (state.showsTarget) {
            Field(
                state.target, model::setTarget, stringResource(R.string.onboarding_target), state.targetError,
                KeyboardType.Number, null, hint = stringResource(R.string.onboarding_targetHint), enabled = !state.busy,
                onSubmit = { model.submit() },
            )
        }
        Choices(
            stringResource(R.string.onboarding_pace), TaperSpeed.entries, state.pace,
            {
                words(
                    ScreenText.Str(
                        when (it) {
                            TaperSpeed.Gentle -> StringKey.OnboardingGentle
                            TaperSpeed.Normal -> StringKey.OnboardingNormal
                            TaperSpeed.Fast -> StringKey.OnboardingFast
                        },
                    ),
                )
            },
            model::setPace, enabled = !state.busy,
        )
        Choices(stringResource(R.string.onboarding_product), state.products, state.product, { productName(it) }, model::setProduct, enabled = !state.busy)
        Alert(state.message)
        MainButton(stringResource(R.string.onboarding_submit), busy = state.busy) { model.submit() }
        LinkButton(stringResource(R.string.account_logOut)) { model.logOut() }
    }
}

@Composable
private fun OfflineStartScreen(route: Route.OfflineStart, appModel: AppModel) {
    val offline by appModel.offlineStart.collectAsStateWithLifecycle()
    val model: OfflineStartModel = offline ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.offline_title)) {
        Paragraph(stringResource(R.string.offline_about))
        Choices(stringResource(R.string.offline_product), state.products, state.product, { productName(it) }, model::chooseProduct)
        val focus = LocalFocusGroup.current
        val big = rememberSpot(SpotKind.Button)
        Button(
            onClick = { big.asks { focus?.during(model.log()) } },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).then(big.modifier),
        ) {
            Text(words(ScreenText.Str(StringKey.DashboardLog, listOf(ScreenText.Str(state.product.nameKey)))), style = MaterialTheme.typography.titleLarge)
        }
        if (state.canUndo) {
            val undo = rememberSpot(SpotKind.Button)
            OutlinedButton(
                onClick = { undo.asks(to = big) { focus?.during(model.undo()) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(undo.modifier),
            ) {
                Text(stringResource(R.string.dashboard_undo))
            }
        }
        state.status?.let { Status(words(it)) }
        Alert(state.message)
        Spacer(Modifier.size(8.dp))
        if (route.stillOffline) Status(stringResource(R.string.offline_stillOffline))
        MainButton(stringResource(R.string.common_tryAgain), busy = route.retrying) { appModel.tryAgain() }
    }
}
