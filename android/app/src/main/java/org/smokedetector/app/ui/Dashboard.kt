package org.smokedetector.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import org.smokedetector.app.R
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.app.sync.BackgroundSyncSchedule
import org.smokedetector.screens.Celebration
import org.smokedetector.screens.DashboardModel
import org.smokedetector.screens.DashboardState
import org.smokedetector.screens.DayEventType
import org.smokedetector.screens.ProgressView
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.nameKey
import java.text.NumberFormat
import java.util.concurrent.atomic.AtomicBoolean
import org.smokedetector.screens.Text as ScreenText

// The dashboard ([org.smokedetector.screens.Route.Home]; HLD §6.2 "The dashboard"): the count, the big "+1", undo, what
// waits, the refused logs, the check-in and what it gives, the days still open, the nudges, the progress, and the logout
// with its question. Everything it shows is the model's state; the words are the resources of the keys.

@Composable
fun DashboardScreen(app: SmokeDetectorApp, accountId: String) {
    // Keyed by the account: a view model made for another account is never shown. Without an account with a plan in
    // that instant (a logout racing the screen), "Loading…" until the route changes.
    val model = viewModel(key = "dashboard-$accountId") { DashboardViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    DayChanges(model)
    // A sync of this visit ended with logs left waiting: the background sync sends them once there is a connection, also
    // when the app is closed by then (KEEP: one already scheduled stays as it is). Only when "N logs waiting" appears
    // (the model sets it after a sync), not for each change of N, and not again when the screen is composed again (a
    // rotation, coming back from another screen): the state found at that moment is skipped. Going to the background
    // with logs waiting schedules it too (SmokeDetectorApp).
    LaunchedEffect(model) {
        model.state.map { it.waiting != null }.distinctUntilChanged().drop(1).collect { waiting ->
            if (waiting) BackgroundSyncSchedule.logsWaiting(app)
        }
    }
    Screen(stringResource(R.string.dashboard_title)) {
        FocusRegion {
            val focus = LocalFocusGroup.current
            state.loadError?.let { problem ->
                Alert(problem)
                MainButton(stringResource(R.string.common_tryAgain)) { focus?.during(model.retry()) }
            }
        }
        Count(state)
        LogButtons(model, state)
        state.waiting?.let { Status(words(it)) }
        for (rejection in state.rejections) {
            key(rejection.id) {
                Note(words(rejection.text)) {
                    val focus = LocalFocusGroup.current
                    LinkButton(stringResource(R.string.dashboard_ok)) { focus?.during(model.dismiss(rejection.id)) }
                }
            }
        }
        CheckIn(model, state)
        state.celebration?.let { CelebrationStatus(it) }
        OpenDays(model, state)
        Nudges(state)
        state.progress?.let { ProgressSection(it) }
        Alert(state.message)
        LinkButton(stringResource(R.string.account_logOut), busy = state.loggingOut) { model.logOut() }
        state.logoutQuestion?.let { lost ->
            Question(
                title = stringResource(R.string.logout_question),
                text = words(lost),
                safe = stringResource(R.string.logout_stay),
                act = stringResource(R.string.logout_anyway),
                onSafe = { model.stayLoggedIn() },
                onAct = { model.logOutAnyway() },
            )
        }
    }
}

/**
 * Tells the model that the date may have changed: on the system's date, time and zone broadcasts while the dashboard is
 * in front (the receiver is registered at `ON_RESUME` and unregistered at `ON_PAUSE`, so a dashboard in the background
 * or behind another screen asks nothing), and when the screen comes back (every `ON_RESUME` but the first one:
 * [DashboardModel.start] has just asked; a day change while it was in the background is caught there). The model asks
 * the server; the device's clock decides nothing.
 */
@Composable
private fun DayChanges(model: DashboardModel) {
    val context = LocalContext.current.applicationContext
    val firstResume = remember(model) { AtomicBoolean(true) }
    LifecycleResumeEffect(model, context) {
        if (!firstResume.getAndSet(false)) model.dayMayHaveChanged()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                model.dayMayHaveChanged()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        // System broadcasts reach a receiver that is not exported; nothing else may send to it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
}

/** "Today's count": the count as one live region (read as a whole when it changes), and what it means. */
@Composable
private fun Count(state: DashboardState) {
    val count = state.count ?: return
    Text(stringResource(R.string.dashboard_countTitle), style = MaterialTheme.typography.titleMedium)
    Text(
        text = words(count),
        style = MaterialTheme.typography.displayMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    state.countWords?.let { Paragraph(words(it)) }
}

@Composable
private fun LogButtons(model: DashboardModel, state: DashboardState) {
    val haptics = LocalHapticFeedback.current
    val big = rememberSpot(SpotKind.Button)
    val other = rememberSpot(SpotKind.Button)
    // The back button closes the list of products first (the model's closeProducts), then the app model decides.
    BackHandler(enabled = state.productsOpen) {
        model.closeProducts()
        other.group?.to(other)
    }
    Button(
        onClick = {
            big.asks {
                model.log()
                logged(haptics)
            }
        },
        enabled = state.canLog,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).then(big.modifier),
    ) {
        Text(
            words(ScreenText.Str(StringKey.DashboardLog, listOf(ScreenText.Str(state.product.nameKey)))),
            style = MaterialTheme.typography.titleLarge,
        )
    }
    OutlinedButton(
        onClick = { model.toggleProducts() },
        enabled = state.canLog,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(other.modifier),
    ) {
        Text(stringResource(R.string.dashboard_other))
    }
    if (state.productsOpen) {
        Column {
            for (product in state.otherProducts) {
                val spot = rememberSpot(SpotKind.Button)
                TextButton(
                    onClick = {
                        spot.asks(to = big) {
                            model.log(product)
                            logged(haptics)
                        }
                    },
                    enabled = state.canLog,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(spot.modifier),
                ) {
                    Text(words(ScreenText.Str(StringKey.DashboardLog, listOf(ScreenText.Str(product.nameKey)))))
                }
            }
        }
    }
    if (state.canUndo) {
        val undo = rememberSpot(SpotKind.Button)
        OutlinedButton(
            onClick = { undo.asks(to = big) { model.undo() } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(undo.modifier),
        ) {
            Text(stringResource(R.string.dashboard_undo))
        }
    }
}

@Composable
private fun CheckIn(model: DashboardModel, state: DashboardState) {
    val today = state.today
    when {
        state.checkedIn -> Status(stringResource(R.string.dashboard_checkedIn))
        state.canCheckIn && today != null ->
            MainButton(stringResource(R.string.dashboard_checkIn), busy = state.checkingIn) { model.checkIn(today.date) }
    }
}

/** "Checked in" and what the check-in gave, one line per event, as a status that reads its lines; plays each event. */
@Composable
private fun CelebrationStatus(celebration: Celebration) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(celebration) { celebrate(celebration.events, haptics) }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.dashboard_celebration), style = MaterialTheme.typography.titleMedium)
            for (line in celebration.lines) Text(words(line), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun OpenDays(model: DashboardModel, state: DashboardState) {
    if (state.openDays.isEmpty()) return
    Heading(stringResource(R.string.dashboard_openTitle))
    for (day in state.openDays) {
        key(day.date) {
            Paragraph(words(day.text))
            val spot = rememberSpot(SpotKind.Button, busy = state.checkingIn)
            OutlinedButton(
                onClick = { spot.asks { model.checkIn(day.date) } },
                enabled = !state.checkingIn,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(spot.modifier),
            ) {
                Text(words(day.checkInLabel))
            }
        }
    }
}

@Composable
private fun Nudges(state: DashboardState) {
    if (state.nudges.isEmpty()) return
    Heading(stringResource(R.string.dashboard_nudgesTitle))
    for (nudge in state.nudges) Paragraph(words(nudge))
}

/** "Your progress", as the server has it; numbers formatted for the language the UI speaks ("12,500" / "12.500"). */
@Composable
private fun ProgressSection(progress: ProgressView) {
    val locale = LocalConfiguration.current.locales[0]
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    Heading(stringResource(R.string.progress_title))
    Pair(stringResource(R.string.progress_checkInStreak), words(progress.checkInStreak))
    Pair(stringResource(R.string.progress_underLimitStreak), words(progress.underLimitStreak))
    Pair(stringResource(R.string.progress_freezes), numbers.format(progress.freezes))
    Pair(stringResource(R.string.progress_level), numbers.format(progress.level))
    Pair(stringResource(R.string.progress_xp), numbers.format(progress.xp))
    val toNext = words(
        ScreenText.Str(
            StringKey.ProgressToNextLevelValue,
            listOf(numbers.format(progress.xpIntoLevel), numbers.format(progress.xpForNextLevel)),
        ),
    )
    Text(stringResource(R.string.progress_toNextLevel), style = MaterialTheme.typography.bodyLarge)
    LinearProgressIndicator(
        progress = { if (progress.xpForNextLevel <= 0) 0f else (progress.xpIntoLevel.toFloat() / progress.xpForNextLevel).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = toNext },
    )
    Text(toNext, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    progress.note?.let { Paragraph(words(it), muted = true) }
}

/** The heading of a section of a screen (TalkBack's heading navigation finds it). */
@Composable
fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.headingSpot())
}

@Composable
private fun Pair(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A note with an action (a refused log and its "OK"): polite, never an alert. */
@Composable
private fun Note(text: String, action: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            action()
        }
    }
}

/**
 * The subtle feedback of a log (FR-GAME-06). Going over the limit plays nothing negative (FR-LOG-06): this is the same
 * for every log.
 *
 * TODO(sound): play the subtle "+1" sound once the licensed assets exist (shared/assets, OQ-1); respect the system's
 *   sound settings.
 */
private fun logged(haptics: HapticFeedback) {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
}

/**
 * What a check-in gives, each event in the order of the answer (FR-GAME-06). For now one haptic tick per event.
 *
 * TODO(sound): one sound per [DayEventType] (checked in, under the limit, smoke-free, streak extended, milestone,
 *   freeze earned or used, level up; `StreakBroken` never sounds negative), in order, once the assets exist.
 * TODO(animation): the celebration overlay per event, simplified when the system's "remove animations" is on.
 */
private suspend fun celebrate(events: List<DayEventType>, haptics: HapticFeedback) {
    for (event in events) {
        if (event != DayEventType.StreakBroken) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        kotlinx.coroutines.delay(CELEBRATION_STEP_MS)
    }
}

private const val CELEBRATION_STEP_MS = 400L
