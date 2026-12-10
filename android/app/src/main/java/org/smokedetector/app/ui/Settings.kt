package org.smokedetector.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.smokedetector.app.R
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.app.export.ExportFiles
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.DataExportModel
import org.smokedetector.screens.DeleteAccountModel
import org.smokedetector.screens.GoalMode
import org.smokedetector.screens.Language
import org.smokedetector.screens.MilestoneSharing
import org.smokedetector.screens.NotificationKind
import org.smokedetector.screens.NotificationSettingsModel
import org.smokedetector.screens.NotificationsModel
import org.smokedetector.screens.PlanSettingsModel
import org.smokedetector.screens.PrivacyModel
import org.smokedetector.screens.ProfileModel
import org.smokedetector.screens.PushStatus
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.TaperSpeed
import org.smokedetector.screens.nameKey
import org.smokedetector.screens.Text as ScreenText

// Slice 4: the settings (HLD §6.2 "The settings screen", "Deleting the account", "Notifications in this browser" for a
// phone). Seven regions, each a heading and the state of its own model, each saved with its own button; a region that
// could not be loaded shows no form, only its problem and "Try again".

/** The settings ([org.smokedetector.screens.Route.Settings]) of [accountId]. */
@Composable
fun SettingsScreen(app: SmokeDetectorApp, accountId: String) {
    val model = viewModel(key = "settings-$accountId") { SettingsViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    Screen(stringResource(R.string.settings_title)) {
        ProfileRegion(model.profile)
        Divider()
        PlanRegion(model.plan)
        Divider()
        PrivacyRegion(model.privacy)
        Divider()
        NotificationSettingsRegion(model.notifications)
        Divider()
        PushRegion(model.push)
        Divider()
        DataRegion(app, model.data)
        Divider()
        DeleteRegion(model.delete)
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}

// --- profile ---

@Composable
private fun ProfileRegion(model: ProfileModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val zoneFocus = remember { FocusRequester() }
    Heading(stringResource(R.string.settings_profile_title))
    Field(
        state.displayName, model::typeName, stringResource(R.string.settings_profile_displayName), state.nameError,
        KeyboardType.Text, null, hint = stringResource(R.string.settings_profile_displayNameHint), enabled = !state.working,
        onSubmit = { model.save() },
    )
    Choices(
        stringResource(R.string.settings_profile_avatar), state.avatars, state.avatar,
        { avatar -> words(ScreenText.Str(StringKey.SettingsProfileAvatarNumber, listOf(state.avatars.indexOf(avatar) + 1))) },
        model::chooseAvatar, enabled = !state.working,
    )
    Choices(
        stringResource(R.string.settings_profile_language), Language.entries, state.language,
        { words(ScreenText.Str(if (it == Language.De) StringKey.SettingsLanguageDe else StringKey.SettingsLanguageEn)) },
        model::chooseLanguage, enabled = !state.working,
    )
    PickerField(
        label = stringResource(R.string.settings_profile_timeZone),
        value = state.timeZone,
        options = state.zones,
        onChoose = model::chooseZone,
        problem = state.zoneError,
        hint = stringResource(R.string.settings_profile_timeZoneHint),
        enabled = !state.working,
        searchable = true,
        focus = zoneFocus,
    )
    state.deviceZoneOffer?.let { offer ->
        LinkButton(words(offer), busy = state.working) {
            model.useDeviceZone()
            try {
                zoneFocus.requestFocus()
            } catch (_: IllegalStateException) {
                // Not attached in this frame: the focus stays on the button.
            }
        }
    }
    Column {
        Text(stringResource(R.string.settings_profile_email), style = MaterialTheme.typography.labelLarge)
        Text(state.email, style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.settings_profile_emailHint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    state.status?.let { Status(words(it)) }
    Alert(state.message)
    MainButton(stringResource(R.string.settings_profile_save), busy = state.working) { model.save() }
}

// --- your plan ---

@Composable
private fun PlanRegion(model: PlanSettingsModel) {
    val state by model.state.collectAsStateWithLifecycle()
    Heading(stringResource(R.string.settings_plan_title))
    state.baseline?.let { Paragraph(words(it)) }
    state.limit?.let { Paragraph(words(it)) }
    state.pending?.let { Status(words(it)) }
    Choices(
        stringResource(R.string.onboarding_goal), GoalMode.entries, state.goalMode,
        { words(ScreenText.Str(if (it == GoalMode.Reduce) StringKey.OnboardingReduce else StringKey.OnboardingQuit)) },
        model::chooseGoal, enabled = !state.working,
    )
    if (state.askTarget) {
        Field(
            state.target, model::typeTarget, stringResource(R.string.onboarding_target), state.targetError,
            KeyboardType.Number, null, hint = stringResource(R.string.onboarding_targetHint), enabled = !state.working,
            onSubmit = { model.save() },
        )
    }
    Choices(
        stringResource(R.string.onboarding_pace), TaperSpeed.entries, state.taperSpeed,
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
        model::choosePace, enabled = !state.working,
    )
    Choices(
        stringResource(R.string.onboarding_product), ProductType.entries, state.product,
        { words(ScreenText.Str(it.nameKey)) }, model::chooseProduct, enabled = !state.working,
    )
    state.status?.let { Status(words(it)) }
    Alert(state.message)
    MainButton(stringResource(R.string.settings_plan_save), busy = state.working) { model.save() }
}

// --- what friends see ---

@Composable
private fun PrivacyRegion(model: PrivacyModel) {
    val state by model.state.collectAsStateWithLifecycle()
    Heading(stringResource(R.string.settings_privacy_title))
    RegionLoad(stringResource(R.string.settings_failed), state.loaded, state.loadError, state.working) { model.retry() }
    if (!state.loaded) return
    state.unknownNote?.let { Paragraph(words(it), muted = true) }
    // A radio group whose choice may be none (a stored value this version does not know): each option with what
    // friends see with it.
    Text(stringResource(R.string.settings_privacy_milestones), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup()) {
        for (option in MilestoneSharing.entries) {
            val chosen = option == state.sharing
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = chosen, enabled = !state.working, role = Role.RadioButton) { model.chooseSharing(option) },
            ) {
                RadioButton(selected = chosen, onClick = null, enabled = !state.working)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(words(ScreenText.Str(option.label)), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        words(ScreenText.Str(option.hint)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    SwitchRow(
        stringResource(R.string.settings_privacy_feed), state.showInFeed,
        description = stringResource(R.string.settings_privacy_feedHint), enabled = !state.working,
    ) { model.showInFeed(it) }
    state.status?.let { Status(words(it)) }
    Problem(state.message, state.reason)
    MainButton(stringResource(R.string.settings_save), busy = state.working) { model.save() }
}

/** An alert with the problem's words after it ("Not saved: what was set before still counts. No connection."). */
@Composable
private fun Problem(message: ScreenText?, reason: ScreenText?) {
    if (message == null) return
    AlertWords(listOfNotNull(words(message), reason?.let { words(it) }).joinToString(" "))
}

// --- notifications (the account's settings) ---

@Composable
private fun NotificationSettingsRegion(model: NotificationSettingsModel) {
    val state by model.state.collectAsStateWithLifecycle()
    Heading(stringResource(R.string.settings_notifications_title))
    RegionLoad(stringResource(R.string.settings_failed), state.loaded, state.loadError, state.working) { model.retry() }
    if (!state.loaded) return
    for (kind in NotificationKind.entries) {
        SwitchRow(words(ScreenText.Str(kind.label)), state.on[kind] == true, enabled = !state.working) { model.turn(kind, it) }
        if (kind == NotificationKind.CheckInReminder) {
            PickerField(
                label = stringResource(R.string.settings_notifications_reminderTime),
                value = state.reminderTime,
                options = state.times,
                onChoose = model::chooseReminderTime,
                problem = state.fieldErrors["reminderTime"],
                enabled = !state.working,
            )
        }
    }
    Text(stringResource(R.string.settings_notifications_quietHours), style = MaterialTheme.typography.titleMedium)
    PickerField(
        label = stringResource(R.string.settings_notifications_quietFrom),
        value = state.quietFrom,
        options = state.times,
        onChoose = model::chooseQuietFrom,
        problem = state.fieldErrors["quietHours.from"],
        enabled = !state.working,
    )
    PickerField(
        label = stringResource(R.string.settings_notifications_quietUntil),
        value = state.quietUntil,
        options = state.times,
        onChoose = model::chooseQuietUntil,
        problem = state.fieldErrors["quietHours.until"],
        enabled = !state.working,
    )
    state.noQuietHours?.let { Paragraph(words(it)) }
    Paragraph(stringResource(R.string.settings_notifications_quietNote), muted = true)
    state.status?.let { Status(words(it)) }
    Problem(state.message, state.reason)
    MainButton(stringResource(R.string.settings_save), busy = state.working) { model.save() }
}

// --- notifications on this device ---

@Composable
private fun PushRegion(model: NotificationsModel) {
    val state by model.state.collectAsStateWithLifecycle()
    Heading(stringResource(R.string.push_title))
    Paragraph(stringResource(R.string.settings_push_about), muted = true)
    val status = state.status
    if (status == null) {
        Status(stringResource(R.string.common_loading))
        return
    }
    state.words?.let { Status(words(it)) }
    Problem(state.message, state.reason)
    when (status) {
        PushStatus.Off -> MainButton(stringResource(R.string.push_turnOn), busy = state.working) { model.turnOn() }
        PushStatus.On -> MainButton(stringResource(R.string.push_turnOff), busy = state.working) { model.turnOff() }
        PushStatus.Unavailable, PushStatus.Denied -> Unit
    }
}

// --- your data ---

/**
 * "Download my data": the model fetches the export; once it is there, it is written to the one file of the export
 * folder and handed to the share sheet ([ExportFiles]); the model is told at once ([DataExportModel.handedOver]: it
 * drops the bytes) or, when the file cannot be written or no app takes it, [DataExportModel.handOverFailed]. The file is
 * deleted when the share sheet comes back (on the process's scope, so also when the screen went meanwhile).
 */
@Composable
private fun DataRegion(app: SmokeDetectorApp, model: DataExportModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val title = stringResource(R.string.settings_data_title)
    val share = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        app.scope.launch { ExportFiles.clean(app) }
    }
    val export = state.export
    LaunchedEffect(export) {
        if (export == null) return@LaunchedEffect
        val intent = try {
            ExportFiles.shareIntent(context, export, title)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            model.handOverFailed()
            return@LaunchedEffect
        }
        try {
            share.launch(intent)
            model.handedOver()
        } catch (_: ActivityNotFoundException) {
            app.scope.launch { ExportFiles.clean(app) }
            model.handOverFailed()
        }
    }
    Heading(title)
    Paragraph(stringResource(R.string.settings_data_about))
    state.status?.let { Status(words(it)) }
    Alert(state.message)
    MainButton(stringResource(R.string.settings_data_download), busy = state.working) { model.download() }
}

// --- deleting the account ---

/**
 * The last region: what deleting means, the password (hidden, the password keyboard, autofill "password" and never
 * "new password", Done deletes), the box and the button. The password lives in the model's state only.
 */
@Composable
private fun DeleteRegion(model: DeleteAccountModel) {
    val state by model.state.collectAsStateWithLifecycle()
    Heading(stringResource(R.string.settings_delete_title))
    Paragraph(stringResource(R.string.settings_delete_about))
    Paragraph(stringResource(R.string.settings_delete_keep), muted = true)
    Field(
        state.password, model::typePassword, stringResource(R.string.settings_delete_password), state.passwordError,
        KeyboardType.Password, ContentType.Password, hint = stringResource(R.string.settings_delete_passwordHint),
        password = true, enabled = !state.working, onSubmit = { model.delete() },
    )
    CheckRow(
        text = stringResource(R.string.settings_delete_confirm),
        checked = state.confirmed,
        problem = state.confirmError?.let { words(it) },
        enabled = !state.working,
    ) { model.confirm(it) }
    Alert(state.message)
    MainButton(stringResource(R.string.settings_delete_submit), busy = state.working) { model.delete() }
}
