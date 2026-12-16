package org.smokedetector.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.text.TextAutoSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.smokedetector.app.R
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DuelDaysView
import org.smokedetector.screens.DuelPeriod
import org.smokedetector.screens.DuelsAction
import org.smokedetector.screens.DuelsModel
import org.smokedetector.screens.DuelsState
import org.smokedetector.screens.FriendCard
import org.smokedetector.screens.FriendsAction
import org.smokedetector.screens.FriendsModel
import org.smokedetector.screens.FriendsQuestion
import org.smokedetector.screens.FriendsQuestionKind
import org.smokedetector.screens.FriendsState
import org.smokedetector.screens.InviteView
import org.smokedetector.screens.LeagueKind
import org.smokedetector.screens.MainTab
import org.smokedetector.screens.StandingRow
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.Text as ScreenText

// Slice 3: the main menu, the friends, duels and leagues screens (HLD §6.2 "The main menu", "The friends
// screen", "The invite link", "The duels screen", "The leagues screen"). Everything shown is the model's state; the
// static words are the resources of the keys. Nothing of another user is shown that the state does not hold.

// --- the main menu ---

/**
 * The signed-in area with its main menu: [content] above a bottom bar of the five entries of [MainTab]. The bar's
 * entries are tabs of one group ("Main"), the current one marked by more than colour (bold words and a bar under them)
 * and announced as selected; each is at least 56 dp high and 48 dp wide. With a large font a longer word gets more of the width, and
 * one that still does not fit is written smaller, not cut ("Freunde" at 200 % on a narrow phone). An entry calls
 * [AppModel.openMain]; the system back button is the app model's (from any entry to "Today", from "Today" out).
 */
@Composable
fun MainArea(model: AppModel, content: @Composable () -> Unit) {
    val tabs = remember(model) { model.mainTab }
    val tab by tabs.collectAsStateWithLifecycle()
    Scaffold(
        bottomBar = { MainBar(tab) { model.openMain(it) } },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { inner ->
        // The bar takes the navigation bar's inset; what it covers is consumed, so the screen above (Screen: safe
        // drawing and the keyboard) pads only for what is left: the status bar, and the keyboard beyond the bar.
        Box(Modifier.padding(inner).consumeWindowInsets(inner)) { content() }
    }
}

@Composable
private fun MainBar(current: MainTab?, open: (MainTab) -> Unit) {
    val label = stringResource(R.string.nav_label)
    val largeFont = LocalConfiguration.current.fontScale > 1.3f
    val style = MaterialTheme.typography.labelLarge
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp, shadowElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .selectableGroup()
                .semantics {
                    isTraversalGroup = true
                    contentDescription = label
                },
        ) {
            for (tab in MainTab.entries) {
                val selected = tab == current
                val name = words(ScreenText.Str(tab.words))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(if (largeFont) maxOf(name.length, 6).toFloat() else 1f)
                        .heightIn(min = 56.dp)
                        .selectable(selected = selected, role = Role.Tab) { open(tab) }
                        .padding(horizontal = 2.dp, vertical = 6.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = name,
                            style = style,
                            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.size(4.dp))
                        Box(
                            Modifier
                                .width(28.dp)
                                .height(3.dp)
                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.small),
                        )
                    }
                }
            }
        }
    }
}

// --- shared pieces ---

/**
 * A secondary action whose button shows [text] (the verb) and is read by TalkBack as [spoken] (with the person). [works]
 * false: it only hands something over (the clipboard), the focus stays where it is.
 */
@Composable
internal fun ActionButton(
    text: String,
    spoken: String? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    works: Boolean = true,
    onClick: () -> Unit,
) {
    val spot = rememberSpot(SpotKind.Button, busy = busy)
    OutlinedButton(
        onClick = { if (works) spot.asks(act = onClick) else onClick() },
        enabled = enabled && !busy,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .then(spot.modifier)
            .semantics { if (spoken != null) contentDescription = spoken },
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
        }
        Text(text)
    }
}

/** Buttons side by side, wrapping to the next line when they do not fit (font scaling, a narrow phone). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Actions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

/** A card of one person or one duel. */
@Composable
internal fun Card(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

/** A list with a name of its own for TalkBack ([name], e.g. "Bob's badges"); [lead] is the short word shown above it. */
@Composable
internal fun NamedList(lead: String, name: String, items: List<String>) {
    Text(lead, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics { })
    Column(
        modifier = Modifier.semantics {
            contentDescription = name
            collectionInfo = CollectionInfo(rowCount = items.size, columnCount = 1)
        },
    ) {
        for (item in items) Text("• $item", style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * A question of a model as a modal dialog: the safe answer ([safe]) has the focus (with a keyboard or TalkBack) and is the dismissal (also the back
 * button and a tap outside); [act] makes the change. After the safe answer the button that asked has the focus back, after
 * the other one it goes as after any button. [byItself]: no button asked (an invite link did). Stands inside [Screen].
 */
@Composable
internal fun Question(
    title: String,
    text: String?,
    safe: String,
    act: String,
    onSafe: () -> Unit,
    onAct: () -> Unit,
    byItself: Boolean = false,
) {
    val focus = LocalFocusGroup.current
    val keep = {
        onSafe()
        focus?.questionKept(byItself)
        Unit
    }
    LaunchedEffect(title) { focus?.questionOpened() }
    AlertDialog(
        onDismissRequest = keep,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(
                onClick = { if (focus != null) focus.questionDone(byItself, onAct) else onAct() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(act) }
        },
        dismissButton = {
            val spot = rememberFreeSpot(SpotKind.Button)
            TextButton(onClick = keep, modifier = Modifier.heightIn(min = 48.dp).then(spot.modifier)) { Text(safe) }
            LaunchedEffect(title) {
                // The dialog's window may not be attached yet on the first frames.
                repeat(DIALOG_FRAMES) {
                    withFrameNanos { }
                    if (spot.take()) return@LaunchedEffect
                }
            }
        },
    )
}

private const val DIALOG_FRAMES = 10

/** "Loading…", or the load error with "Try again", for a screen whose lists load (a [FocusRegion] as [RegionLoad]). */
@Composable
internal fun LoadLine(loaded: Boolean, error: ScreenText?, retrying: Boolean, retry: () -> Unit) = FocusRegion {
    if (error != null) {
        Alert(error)
        MainButton(stringResource(R.string.common_tryAgain), busy = retrying) { retry() }
    } else if (!loaded) {
        Status(stringResource(R.string.common_loading))
    }
}

// --- friends ---

/** The friends screen ([org.smokedetector.screens.Route.Friends]) of [accountId]. */
@Composable
fun FriendsScreen(app: SmokeDetectorApp, accountId: String) {
    val model = viewModel(key = "friends-$accountId") { FriendsViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.friends_title)) {
        LoadLine(state.loaded, state.loadError, state.working == FriendsAction.Load) { model.retry() }
        Alert(state.message)
        state.status?.let { Status(words(it)) }
        if (state.loaded) {
            FriendList(model, state)
            Requests(model, state)
            state.invite?.let { OwnInvite(model, state, it) }
            // The field's problem is its own button's: "Block" of a friend does not lead to it.
            FocusRegion { AddFriend(model, state) }
            Blocked(model, state)
        }
        state.question?.let { FriendsQuestionDialog(model, it) }
    }
}

@Composable
private fun FriendList(model: FriendsModel, state: FriendsState) {
    Heading(stringResource(R.string.friends_listTitle))
    state.noFriends?.let { Paragraph(words(it), muted = true) }
    for (card in state.friends) key(card.userId) { FriendCardView(model, state, card) }
}

@Composable
private fun FriendCardView(model: FriendsModel, state: FriendsState, card: FriendCard) {
    Card {
        Text(card.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.headingSpot())
        Text("${words(card.level)} · ${words(card.xp)}", style = MaterialTheme.typography.bodyLarge)
        Text(words(card.checkInStreak), style = MaterialTheme.typography.bodyMedium)
        Text(words(card.underLimitStreak), style = MaterialTheme.typography.bodyMedium)
        Text(words(card.badgeCount), style = MaterialTheme.typography.bodyMedium)
        if (card.badges.isNotEmpty()) {
            NamedList(
                stringResource(R.string.friends_badgesLead),
                words(ScreenText.Str(StringKey.FriendsBadgesOf, listOf(card.name))),
                card.badges.map { words(it) },
            )
        }
        // Nothing at all about milestones when there are none to show (none reached and kept private look the same).
        if (card.milestones.isNotEmpty()) {
            NamedList(
                stringResource(R.string.friends_milestonesLead),
                words(ScreenText.Str(StringKey.FriendsMilestonesOf, listOf(card.name))),
                card.milestones.map { words(it) },
            )
        }
        val nudged = card.nudged
        if (nudged != null) {
            Status(words(nudged))
        }
        Actions {
            if (nudged == null) {
                ActionButton(
                    stringResource(R.string.friends_nudge),
                    words(ScreenText.Str(StringKey.FriendsNudgeName, listOf(card.name))),
                    enabled = !state.locked,
                    busy = state.working == FriendsAction.Nudge(card.userId),
                ) { model.nudge(card.userId) }
            }
            ActionButton(
                stringResource(R.string.friends_remove),
                words(ScreenText.Str(StringKey.FriendsRemoveName, listOf(card.name))),
                enabled = !state.locked,
                busy = state.working == FriendsAction.Remove(card.userId),
            ) { model.askRemove(card.userId) }
            ActionButton(
                stringResource(R.string.friends_block),
                words(ScreenText.Str(StringKey.FriendsBlockName, listOf(card.name))),
                enabled = !state.locked,
                busy = state.working == FriendsAction.Block(card.userId),
            ) { model.askBlock(card.userId) }
        }
    }
}

@Composable
private fun Requests(model: FriendsModel, state: FriendsState) {
    if (state.incoming.isNotEmpty()) {
        Heading(stringResource(R.string.friends_incomingTitle))
        for (person in state.incoming) {
            key(person.userId) {
                Card {
                    person.line?.let { Text(words(it), style = MaterialTheme.typography.bodyLarge) }
                    Actions {
                        ActionButton(
                            stringResource(R.string.friends_accept),
                            words(ScreenText.Str(StringKey.FriendsAcceptName, listOf(person.name))),
                            enabled = !state.locked,
                            busy = state.working == FriendsAction.Accept(person.userId),
                        ) { model.accept(person.userId) }
                        ActionButton(
                            stringResource(R.string.friends_decline),
                            words(ScreenText.Str(StringKey.FriendsDeclineName, listOf(person.name))),
                            enabled = !state.locked,
                            busy = state.working == FriendsAction.Decline(person.userId),
                        ) { model.decline(person.userId) }
                        ActionButton(
                            stringResource(R.string.friends_block),
                            words(ScreenText.Str(StringKey.FriendsBlockName, listOf(person.name))),
                            enabled = !state.locked,
                            busy = state.working == FriendsAction.Block(person.userId),
                        ) { model.askBlock(person.userId) }
                    }
                }
            }
        }
    }
    if (state.outgoing.isNotEmpty()) {
        Heading(stringResource(R.string.friends_outgoingTitle))
        for (person in state.outgoing) {
            key(person.userId) {
                Card {
                    person.line?.let { Text(words(it), style = MaterialTheme.typography.bodyLarge) }
                    ActionButton(
                        stringResource(R.string.friends_withdraw),
                        words(ScreenText.Str(StringKey.FriendsWithdrawName, listOf(person.name))),
                        enabled = !state.locked,
                        busy = state.working == FriendsAction.Withdraw(person.userId),
                    ) { model.withdraw(person.userId) }
                }
            }
        }
    }
}

/**
 * The user's own invite: the code (selectable, to read out or type), the link copied to the clipboard ("Copied." where
 * the system does not confirm it itself, before Android 13) or handed to the share sheet as text, and "Get a new code".
 */
@Composable
private fun OwnInvite(model: FriendsModel, state: FriendsState, invite: InviteView) {
    val context = LocalContext.current
    var copied by rememberSaveable(invite.link) { mutableStateOf(false) }
    val clipLabel = stringResource(R.string.friends_inviteTitle)
    Heading(stringResource(R.string.friends_inviteTitle))
    Text(stringResource(R.string.friends_inviteCode), style = MaterialTheme.typography.labelLarge)
    SelectionContainer {
        // A code that does not fit in its line breaks without a hyphen: the hyphen would look like a part of it.
        Text(invite.code, style = MaterialTheme.typography.headlineSmall.copy(hyphens = Hyphens.None), fontFamily = FontFamily.Monospace)
    }
    Paragraph(stringResource(R.string.friends_inviteText), muted = true)
    Actions {
        ActionButton(stringResource(R.string.friends_copy), works = false) {
            copyLink(context, clipLabel, invite.link)
            copied = true
        }
        ActionButton(stringResource(R.string.friends_share), works = false) { shareLink(context, invite.link) }
        ActionButton(stringResource(R.string.friends_renew), enabled = !state.locked, busy = state.working == FriendsAction.Renew) {
            model.askRenew()
        }
    }
    if (copied && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Status(stringResource(R.string.friends_copied))
}

/**
 * The invite link to the clipboard, marked as sensitive: Android 13 and later then hide its text in the clipboard's
 * preview (and keyboards that honour the mark do not offer it as a suggestion). Before Android 13 the mark is set under
 * its string name and simply ignored.
 */
private fun copyLink(context: Context, label: String, link: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(label, link)
    val sensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else IS_SENSITIVE
    clip.description.extras = PersistableBundle().apply { putBoolean(sensitive, true) }
    clipboard.setPrimaryClip(clip)
}

/** `ClipDescription.EXTRA_IS_SENSITIVE` (API 33) by its value, for the versions before. */
private const val IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

/** The share sheet of the system with the link as text (`ACTION_SEND`, `text/plain`). */
private fun shareLink(context: Context, link: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, link)
    }
    try {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // No app can take text: copying stays.
    }
}

@Composable
private fun AddFriend(model: FriendsModel, state: FriendsState) {
    Heading(stringResource(R.string.friends_addTitle))
    Field(
        state.code, model::typeCode, stringResource(R.string.friends_code), state.codeError,
        // The password keyboard (the code stays visible): keyboards show no suggestions there and learn nothing from
        // it. Compose offers no IME_FLAG_NO_PERSONALIZED_LEARNING (PlatformImeOptions carries only privateImeOptions).
        KeyboardType.Password, null, hint = stringResource(R.string.friends_codeHint), enabled = !state.locked,
        onSubmit = { model.sendCode() },
    )
    MainButton(stringResource(R.string.friends_send), busy = state.working == FriendsAction.Send, enabled = !state.locked) {
        model.sendCode()
    }
}

@Composable
private fun Blocked(model: FriendsModel, state: FriendsState) {
    if (state.blocked.isEmpty()) return
    Heading(stringResource(R.string.friends_blockedTitle))
    Paragraph(stringResource(R.string.friends_blockedText), muted = true)
    for (person in state.blocked) {
        key(person.userId) {
            Card {
                Text(person.name, style = MaterialTheme.typography.bodyLarge)
                ActionButton(
                    stringResource(R.string.friends_unblock),
                    words(ScreenText.Str(StringKey.FriendsUnblockName, listOf(person.name))),
                    enabled = !state.locked,
                    busy = state.working == FriendsAction.Unblock(person.userId),
                ) { model.unblock(person.userId) }
            }
        }
    }
}

@Composable
private fun FriendsQuestionDialog(model: FriendsModel, question: FriendsQuestion) {
    // The question of an invite link shows the code it would send.
    val text = question.text?.let { words(it) } ?: question.code?.takeIf { question.kind == FriendsQuestionKind.Invite }
    val focus = LocalFocusGroup.current
    Question(
        title = words(question.title),
        text = text,
        safe = words(question.safe),
        act = words(question.act),
        onSafe = { model.keep() },
        onAct = { focus?.during(model.confirm()) },
        byItself = question.kind == FriendsQuestionKind.Invite,
    )
}

// --- duels ---

/** The duels screen ([org.smokedetector.screens.Route.Duels]) of [accountId]. */
@Composable
fun DuelsScreen(app: SmokeDetectorApp, accountId: String) {
    val model = viewModel(key = "duels-$accountId") { DuelsViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.duels_title)) {
        LoadLine(state.loaded, state.loadError, state.working == DuelsAction.Load) { model.retry() }
        Alert(state.message)
        state.status?.let { Status(words(it)) }
        if (state.loaded) {
            state.none?.let { Paragraph(words(it), muted = true) }
            Challenges(model, state)
            Running(model, state)
            Finished(model, state)
            NewDuel(app.appModel, model, state)
        }
    }
}

@Composable
private fun Challenges(model: DuelsModel, state: DuelsState) {
    if (state.incoming.isNotEmpty()) {
        Heading(stringResource(R.string.duels_incomingTitle))
        for (challenge in state.incoming) {
            key(challenge.duelId) {
                Card {
                    Text(words(challenge.line), style = MaterialTheme.typography.bodyLarge)
                    challenge.answerUntil?.let { Text(words(it), style = MaterialTheme.typography.bodyMedium) }
                    Actions {
                        ActionButton(
                            stringResource(R.string.duels_accept),
                            challenge.actions.getOrNull(0)?.let { words(it) },
                            enabled = !state.locked,
                            busy = state.working == DuelsAction.Accept(challenge.duelId),
                        ) { model.accept(challenge.duelId) }
                        ActionButton(
                            stringResource(R.string.duels_decline),
                            challenge.actions.getOrNull(1)?.let { words(it) },
                            enabled = !state.locked,
                            busy = state.working == DuelsAction.Decline(challenge.duelId),
                        ) { model.decline(challenge.duelId) }
                    }
                }
            }
        }
    }
    if (state.outgoing.isNotEmpty()) {
        Heading(stringResource(R.string.duels_outgoingTitle))
        for (challenge in state.outgoing) {
            key(challenge.duelId) {
                Card {
                    Text(words(challenge.line), style = MaterialTheme.typography.bodyLarge)
                    Text(words(challenge.period), style = MaterialTheme.typography.bodyMedium)
                    ActionButton(
                        stringResource(R.string.duels_withdraw),
                        challenge.actions.getOrNull(0)?.let { words(it) },
                        enabled = !state.locked,
                        busy = state.working == DuelsAction.Withdraw(challenge.duelId),
                    ) { model.withdraw(challenge.duelId) }
                }
            }
        }
    }
}

@Composable
private fun Running(model: DuelsModel, state: DuelsState) {
    if (state.running.isEmpty()) return
    Heading(stringResource(R.string.duels_runningTitle))
    Paragraph(stringResource(R.string.duels_runningNote), muted = true)
    for (duel in state.running) {
        key(duel.duelId) {
            Card {
                Text(words(duel.against), style = MaterialTheme.typography.titleMedium, modifier = Modifier.headingSpot())
                Text(words(duel.dates), style = MaterialTheme.typography.bodyMedium)
                Text(words(duel.standing), style = MaterialTheme.typography.bodyLarge)
                duel.own?.let { Text(words(it), style = MaterialTheme.typography.bodyMedium) }
                duel.theirCounted?.let { Text(words(it), style = MaterialTheme.typography.bodyMedium) }
                duel.showDays?.let { DaysToggle(model, state, duel.duelId, words(it)) }
            }
        }
    }
}

@Composable
private fun Finished(model: DuelsModel, state: DuelsState) {
    if (state.finished.isEmpty()) return
    Heading(stringResource(R.string.duels_finishedTitle))
    for (duel in state.finished) {
        key(duel.duelId) {
            Card {
                Text(words(duel.ending), style = MaterialTheme.typography.bodyLarge)
                Text(words(duel.dates), style = MaterialTheme.typography.bodyMedium)
                duel.own?.let { Text(words(it), style = MaterialTheme.typography.bodyMedium) }
                duel.theirs?.let { Text(words(it), style = MaterialTheme.typography.bodyMedium) }
                duel.xp?.let { Text(words(it), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold) }
                duel.showDays?.let { DaysToggle(model, state, duel.duelId, words(it)) }
            }
        }
    }
}

/** "Show the days": read with the friend's name and whether the table is open; the table below it when it is. */
@Composable
private fun DaysToggle(model: DuelsModel, state: DuelsState, duelId: String, spoken: String) {
    val table = state.days[duelId]
    val spot = rememberSpot(SpotKind.Button, busy = duelId in state.loadingDays)
    OutlinedButton(
        // Closing the table is no work that could fail: the focus stays.
        onClick = { if (table == null) spot.asks { model.toggleDays(duelId) } else model.toggleDays(duelId) },
        enabled = duelId !in state.loadingDays,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .then(spot.modifier)
            .semantics {
                contentDescription = spoken
                selected = table != null
            },
    ) {
        if (duelId in state.loadingDays) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
        }
        Text(stringResource(R.string.duels_showDays))
    }
    table?.let { DaysTable(it) }
}

/** The days of a duel as levels, never a number: a caption and three columns ("Day", "You", the friend). */
@Composable
private fun DaysTable(table: DuelDaysView) {
    val caption = words(table.caption)
    Column(
        modifier = Modifier.semantics {
            contentDescription = caption
            collectionInfo = CollectionInfo(rowCount = table.rows.size + 1, columnCount = 3)
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(caption, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics { })
        DayRow(stringResource(R.string.duels_day), stringResource(R.string.duels_you), table.opponent, header = true)
        for (row in table.rows) DayRow(row.day.toString(), words(row.mine), words(row.theirs), header = false)
    }
}

@Composable
private fun DayRow(day: String, mine: String, theirs: String, header: Boolean) {
    val weight = if (header) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(day, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
        Text(mine, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(theirs, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun NewDuel(appModel: AppModel, model: DuelsModel, state: DuelsState) {
    val form = state.newDuel ?: return
    Heading(stringResource(R.string.duels_newTitle))
    val noFriends = form.noFriends
    if (noFriends != null) {
        Paragraph(words(noFriends))
        LinkButton(stringResource(R.string.duels_toFriends)) { appModel.openMain(MainTab.Friends) }
        return
    }
    val names = form.friends.associate { it.userId to it.name }
    Choices(
        stringResource(R.string.duels_whom), form.friends.map { it.userId }, form.opponentId ?: "",
        { names[it] ?: it }, model::chooseOpponent, enabled = !state.locked,
    )
    Choices(
        stringResource(R.string.duels_period), DuelPeriod.entries, form.period,
        { words(ScreenText.Str(it.words)) }, model::choosePeriod, enabled = !state.locked,
    )
    MainButton(stringResource(R.string.duels_challenge), busy = state.working == DuelsAction.Challenge, enabled = !state.locked) {
        model.challenge()
    }
}

// --- leagues ---

/** The leagues screen ([org.smokedetector.screens.Route.Leagues]) of [accountId]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LeaguesScreen(app: SmokeDetectorApp, accountId: String) {
    val model = viewModel(key = "leagues-$accountId") { LeaguesViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.leagues_title)) {
        val focus = LocalFocusGroup.current
        // The toggles: one pressed at a time, each read with its state.
        Text(stringResource(R.string.leagues_which), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
            for (kind in LeagueKind.entries) {
                val spot = rememberSpot(SpotKind.Button)
                FilterChip(
                    selected = kind == state.kind,
                    onClick = { spot.asks { focus?.during(model.show(kind)) } },
                    modifier = spot.modifier,
                    colors = chipColors(),
                    label = { Text(words(ScreenText.Str(kind.words))) },
                )
            }
        }
        // One polite region, the same node across changes: the dates (or "no league in this period"), empty meanwhile.
        Text(
            text = state.announcement?.let { words(it) } ?: "",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (state.loading) Paragraph(stringResource(R.string.common_loading))
        state.loadError?.let {
            Alert(it)
            MainButton(stringResource(R.string.common_tryAgain)) { focus?.during(model.retry()) }
        }
        state.note?.let { Paragraph(words(it), muted = true) }
        state.award?.let { Status(words(it)) }
        if (state.rows.isNotEmpty()) {
            Heading(stringResource(R.string.leagues_standings))
            for (row in state.rows) Standing(row)
        }
        if (state.alone) {
            Paragraph(stringResource(R.string.leagues_alone))
            LinkButton(stringResource(R.string.leagues_addFriends)) { app.appModel.openMain(MainTab.Friends) }
        }
        Actions {
            if (state.canGoBefore) LinkButton(stringResource(R.string.leagues_before)) { focus?.during(model.before()) }
            if (state.canGoCurrent) LinkButton(stringResource(R.string.leagues_current)) { focus?.during(model.current()) }
        }
    }
}

/** One row of the standings, read as one; the user's own row marked (a background, bold, and "selected" for TalkBack). */
@Composable
private fun Standing(row: StandingRow) {
    val name = row.name ?: stringResource(R.string.leagues_you)
    val facts = row.facts.map { words(it) }.joinToString(" · ")
    Surface(
        color = if (row.you) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { if (row.you) selected = true },
    ) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.rank?.let { Text(words(it), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (row.you) FontWeight.Bold else FontWeight.Normal)
                if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(words(row.result), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
