package org.smokedetector.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.smokedetector.app.R
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.screens.BadgeView
import org.smokedetector.screens.FeedAction
import org.smokedetector.screens.FeedEntryView
import org.smokedetector.screens.FeedModel
import org.smokedetector.screens.FeedState
import org.smokedetector.screens.MilestoneView
import org.smokedetector.screens.ReactionKey
import org.smokedetector.screens.Text as ScreenText

// Slice 4: "More" and two of the screens behind it, the feed and the progress (HLD §6.2 "The main menu", "The feed
// screen", "The progress screen"). The settings are in Settings.kt. Everything shown is the model's state; the static
// words are the resources of the keys.

// --- more ---

/**
 * "More" ([org.smokedetector.screens.Route.More]): the links of [org.smokedetector.screens.MoreModel] (the feed, the
 * progress, the settings), each a button that reads its name and its line; [org.smokedetector.screens.MoreModel.open]
 * puts the screen right above "More". The model is made for the account loaded; without one (a logout racing the
 * screen) "Loading…" until the route changes. The logout is the dashboard's (as on the web).
 */
@Composable
fun MoreScreen(app: SmokeDetectorApp, accountId: String) {
    val model = remember(accountId) { madeForAccount { app.appModel.more() } }
        ?: return Loading(stringResource(R.string.common_loading))
    Screen(stringResource(R.string.more_title)) {
        Column(
            modifier = Modifier.semantics { collectionInfo = CollectionInfo(rowCount = model.links.size, columnCount = 1) },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (link in model.links) {
                MoreLinkRow(words(ScreenText.Str(link.title)), words(ScreenText.Str(link.line))) { model.open(link.route) }
            }
        }
    }
}

@Composable
private fun MoreLinkRow(title: String, line: String, open: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = open)
                .semantics(mergeDescendants = true) { }
                .padding(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// --- the feed ---

/** The feed ([org.smokedetector.screens.Route.Feed]) of [accountId]. */
@Composable
fun FeedScreen(app: SmokeDetectorApp, accountId: String) {
    val model = viewModel(key = "feed-$accountId") { FeedViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.feed_title)) {
        RegionLoad(stringResource(R.string.feed_loadFailed), state.loaded, state.loadError, state.working == FeedAction.Load) {
            model.retry()
        }
        Alert(state.message)
        state.empty?.let { Paragraph(words(it), muted = true) }
        if (state.entries.isNotEmpty()) {
            val name = stringResource(R.string.feed_list)
            Column(
                modifier = Modifier.semantics {
                    contentDescription = name
                    collectionInfo = CollectionInfo(rowCount = state.entries.size, columnCount = 1)
                },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (entry in state.entries) key(entry.id) { FeedEntry(model, state, entry) }
            }
        }
    }
}

/**
 * One entry: its sentence; on an own entry who reacted (a named list, the signs silent for TalkBack); on another's the
 * three reactions as toggles in a group named with the entry, the one given marked (bold and selected, not by colour
 * alone), all of them disabled while a request is on its way, and the XP the reaction earned as a polite status.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedEntry(model: FeedModel, state: FeedState, entry: FeedEntryView) {
    Card {
        Text(words(entry.sentence), style = MaterialTheme.typography.bodyLarge)
        if (entry.mine) {
            if (entry.reactedBy.isNotEmpty()) {
                val name = stringResource(R.string.feed_reactions)
                Column(
                    modifier = Modifier.semantics {
                        contentDescription = name
                        collectionInfo = CollectionInfo(rowCount = entry.reactedBy.size, columnCount = 1)
                    },
                ) {
                    for (reacted in entry.reactedBy) {
                        Row {
                            Text(reacted.reaction.emoji, modifier = Modifier.clearAndSetSemantics { })
                            Spacer(Modifier.size(6.dp))
                            Text(words(reacted.words), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        } else {
            val group = entry.reactionLabel?.let { words(it) }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.semantics {
                    isTraversalGroup = true
                    if (group != null) contentDescription = group
                },
            ) {
                for (reaction in ReactionKey.entries) {
                    val chosen = entry.chosen == reaction
                    val spot = rememberSpot(SpotKind.Button, busy = state.locked)
                    FilterChip(
                        selected = chosen,
                        enabled = !state.locked,
                        onClick = { spot.asks { model.react(entry.id, reaction) } },
                        modifier = Modifier.heightIn(min = 48.dp).then(spot.modifier),
                        colors = chipColors(),
                        label = {
                            Row {
                                Text(reaction.emoji, modifier = Modifier.clearAndSetSemantics { })
                                Spacer(Modifier.size(6.dp))
                                Text(words(ScreenText.Str(reaction.words)), fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
                            }
                        },
                    )
                }
            }
            entry.earned?.let { Status(words(it)) }
        }
    }
}

// --- the progress ---

/**
 * The progress ([org.smokedetector.screens.Route.Progress]) of [accountId]: the badges (each earned or not in words,
 * the gold edge only adding to them; new ones marked "New" and said once in a polite status), then the health
 * milestones between the disclaimer (first) and the sources (last), which stand there in every state (LEG-04). Once
 * the celebration was drawn, the model is told ([org.smokedetector.screens.ProgressModel.celebrationShown]).
 */
@Composable
fun ProgressScreen(app: SmokeDetectorApp, accountId: String) {
    val model = viewModel(key = "progress-$accountId") { ProgressViewModel(app) }.model
        ?: return Loading(stringResource(R.string.common_loading))
    val state by model.state.collectAsStateWithLifecycle()
    val badges = state.badges
    val health = state.health
    Screen(stringResource(R.string.progressScreen_title)) {
        Heading(stringResource(R.string.progressScreen_badges))
        Paragraph(stringResource(R.string.progressScreen_whenAwarded), muted = true)
        RegionLoad(stringResource(R.string.progressScreen_badgesFailed), badges.loaded, badges.loadError, badges.working) {
            model.retryBadges()
        }
        if (badges.celebration.isNotEmpty()) {
            Celebration(stringResource(R.string.progressScreen_newBadgeLabel), badges.celebration.map { words(it) })
            LaunchedEffect(badges.celebration) {
                // Drawn: the frame after this composition is on the screen.
                withFrameNanos { }
                model.celebrationShown()
            }
        }
        badges.count?.let { Paragraph(words(it)) }
        for (badge in badges.badges) BadgeCard(badge)

        Heading(stringResource(R.string.progressScreen_health))
        Paragraph(stringResource(R.string.progressScreen_disclaimer), muted = true)
        RegionLoad(stringResource(R.string.progressScreen_healthFailed), health.loaded, health.loadError, health.working) {
            model.retryHealth()
        }
        health.since?.let { Paragraph(words(it)) }
        health.nothingYet?.let { Paragraph(words(it)) }
        if (health.since != null) Paragraph(stringResource(R.string.progressScreen_lead))
        health.vapingNote?.let { Paragraph(words(it), muted = true) }
        for (milestone in health.milestones) MilestoneCard(milestone)
        Paragraph(stringResource(R.string.progressScreen_sources), muted = true)
    }
}

/** "New badge" with a line per new badge: one polite status, words and a quiet gold edge (no sound, no animation). */
@Composable
private fun Celebration(label: String, lines: List<String>) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(2.dp, gold()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            for (line in lines) Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun BadgeCard(badge: BadgeView) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        border = if (badge.isEarned) BorderStroke(2.dp, gold()) else null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp).semantics(mergeDescendants = true) { },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row {
                Text(
                    words(badge.name),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (badge.isNew) {
                    Text(
                        stringResource(R.string.progressScreen_new),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(words(badge.about), style = MaterialTheme.typography.bodyMedium)
            Text(
                words(badge.earned),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (badge.isEarned) FontWeight.Bold else FontWeight.Normal,
                color = if (badge.isEarned) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MilestoneCard(milestone: MilestoneView) {
    Card {
        Text(words(milestone.heading), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(words(milestone.summary), style = MaterialTheme.typography.bodyLarge)
        Text(
            words(milestone.line),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (milestone.reached) FontWeight.Bold else FontWeight.Normal,
        )
    }
}
