package org.smokedetector.app.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Where the focus goes (NFR-09), as on the web (`web/src/app/hooks.ts`, `Notice.tsx`, `Question.tsx`): TalkBack and a
// keyboard follow it. A screen that opens: its title. After a button, once its work is over: the first field with a
// problem, else the alert, else the button, or the nearest heading above it when it is gone. Only what the person did
// moves it: a problem nobody asked for is read by its live region alone.
//
// The building blocks (Components.kt) register themselves as a [Spot] of the [FocusGroup] around them, a button tells the
// group that it was used ([Spot.asks]), and the group looks at the spots once the work is over. The state of a model is
// not watched: the very same problem twice is no change of it.

internal enum class SpotKind { Heading, Alert, Field, Button }

/** Something that may be given the focus. [modifier] goes before what makes it focusable (`clickable`, `focusable`). */
internal class Spot(val kind: SpotKind, private val accessibility: AccessibilityManager?) {
    /** A field: it shows a problem. */
    var problem by mutableStateOf(false)

    /** A button: its work is on its way. */
    var busy by mutableStateOf(false)
    var group: FocusGroup? = null

    private val requester = FocusRequester()
    private var focused = false
    private var taking = false
    private var allowed by mutableStateOf(false)
    private var coordinates: LayoutCoordinates? = null

    val place: Offset?
        get() = coordinates?.takeIf { it.isAttached }?.positionInRoot()

    val modifier: Modifier = Modifier
        .focusRequester(requester)
        .onFocusChanged {
            if (focused && !it.isFocused) allowed = false
            // The person went to a field: the focus stays there, also when something asked for before ends only now.
            if (!focused && it.isFocused && !taking && kind == SpotKind.Field) group?.typed()
            focused = it.isFocused
        }
        .onPlaced { coordinates = it }
        .focusProperties {
            // A heading and an alert are no stops of the Tab key: they can have the focus only while it is given to them.
            if (allowed) canFocus = true else if (kind == SpotKind.Heading || kind == SpotKind.Alert) canFocus = false
        }

    /**
     * Gives it the focus; `false` when it cannot have it. What can be tapped refuses it in touch mode (a tap would leave a
     * focus mark on it), but not while TalkBack explores by touch, nor with [anyway]: for a problem, which is to be seen.
     */
    fun take(anyway: Boolean = false): Boolean {
        if (anyway || kind == SpotKind.Heading || accessibility?.isTouchExplorationEnabled == true) allowed = true
        taking = true
        val taken = try {
            requester.requestFocus()
        } catch (_: IllegalStateException) {
            // Not attached (any more, or not yet).
            false
        } finally {
            taking = false
        }
        if (!taken && !focused) allowed = false
        return taken
    }

    /** The person used it: does [act], and once that is over the focus goes by the rules, to [to] instead of back to it. */
    fun asks(to: Spot = this, act: () -> Unit) {
        val group = group ?: return act()
        group.asked(this, to, act)
    }
}

/** The fields, alerts, headings and buttons that belong together: a screen, or a part of one that keeps to itself ([FocusRegion]). */
internal class FocusGroup(private val parent: FocusGroup?, private val scope: CoroutineScope) {
    private class Asked(val group: FocusGroup, val from: Spot, val to: Spot, val headings: List<Spot>)

    private val screen: FocusGroup = parent?.screen ?: this
    private val spots = mutableStateListOf<Spot>()

    // Of the screen's group only: one move at a time, the last thing the person did counts.
    private var moving: Job? = null
    private var last: Asked? = null
    private var work: Job? = null

    fun add(spot: Spot) {
        spots += spot
        spot.group = this
    }

    fun remove(spot: Spot) {
        spots -= spot
    }

    fun asked(from: Spot, to: Spot, act: () -> Unit) {
        val asked = Asked(this, from, to, headingsAbove(from))
        screen.last = asked
        screen.work = null
        act()
        move { asked.group.settle(asked) }
    }

    /** Called while the person's action runs: its work is [job], for an action whose button does not show that it is busy. */
    fun during(job: Job) {
        screen.work = job
    }

    /** A question opened: the focus is in its dialog now. */
    fun questionOpened() {
        screen.moving?.cancel()
    }

    // [byItself]: no button opened the question (an invite link did). Then the focus goes back to nothing in particular,
    // and only a problem moves it.

    /** The safe answer: back to the button that asked. */
    fun questionKept(byItself: Boolean) {
        if (!byItself) screen.last?.let { to(it.to) }
    }

    /** The other answer ([act]): as if the button that asked had done it. */
    fun questionDone(byItself: Boolean, act: () -> Unit) {
        screen.work = null
        act()
        val asked = screen.last.takeIf { !byItself }
        move { if (asked != null) asked.group.settle(asked) else settle(null) }
    }

    /** Gives [spot] the focus once the screen shows what just changed, whatever problems there are. */
    fun to(spot: Spot) = move {
        frames()
        spot.take()
    }

    /** The person is in a field or types in it: the focus stays there, also when something asked for before ends only now. */
    fun typed() {
        screen.moving?.cancel()
    }

    private fun move(block: suspend () -> Unit) {
        screen.moving?.cancel()
        screen.moving = screen.scope.launch { block() }
    }

    private suspend fun settle(asked: Asked?) {
        frames()
        val worker = spots.firstOrNull { it.busy }
        screen.work?.join()
        snapshotFlow { spots.none { it.busy } }.first { it }
        frames()
        val problem = first { it.kind == SpotKind.Field && it.problem } ?: alert()
        if (problem != null) {
            problem.take(anyway = true)
            return
        }
        if (asked == null) return
        // "Done" on the keyboard: the button that did the work stands for it.
        val target = if (asked.to.kind == SpotKind.Field && worker != null) worker else asked.to
        if (target.isThere) target.take() else asked.headings.firstOrNull { it.isThere }?.take()
    }

    private val Spot.isThere: Boolean
        get() = group?.spots?.contains(this) == true

    /** A part without an alert of its own may have it at the top of the screen (the friends' code). */
    private fun alert(): Spot? = first { it.kind == SpotKind.Alert } ?: parent?.alert()

    private fun first(which: (Spot) -> Boolean): Spot? = spots.filter(which).minWithOrNull(inOrder)

    /** The headings above [spot], the nearest first; also those of the groups around this one (the screen's title). */
    private fun headingsAbove(spot: Spot): List<Spot> {
        val from = spot.place ?: return emptyList()
        return generateSequence(this) { it.parent }
            .flatMap { it.spots }
            .filter { it.kind == SpotKind.Heading && (it.place?.y ?: Float.MAX_VALUE) <= from.y }
            .sortedWith(inOrder.reversed())
            .toList()
    }

    private companion object {
        /** The order on the screen: from the top down, side by side from the left. */
        val inOrder: Comparator<Spot> = compareBy({ it.place?.y ?: Float.MAX_VALUE }, { it.place?.x ?: Float.MAX_VALUE })

        /** The state of a tap is drawn: the models change it at once, the composition and the layout follow within these frames. */
        suspend fun frames() = repeat(3) { withFrameNanos { } }
    }
}

/** `null` outside a [Screen] (a building block alone in a test): then nothing moves the focus. */
internal val LocalFocusGroup = staticCompositionLocalOf<FocusGroup?> { null }

/** A part of a screen that keeps to itself: its buttons look only at its own fields, and at its own alerts first. */
@Composable
internal fun FocusRegion(content: @Composable () -> Unit) {
    val parent = LocalFocusGroup.current
    val scope = rememberCoroutineScope()
    val group = remember(parent) { FocusGroup(parent, scope) }
    CompositionLocalProvider(LocalFocusGroup provides group, content = content)
}

/** A spot that belongs to no group: the safe answer of a dialog. */
@Composable
internal fun rememberFreeSpot(kind: SpotKind): Spot {
    val context = LocalContext.current
    return remember { Spot(kind, context.getSystemService(AccessibilityManager::class.java)) }
}

@Composable
internal fun rememberSpot(kind: SpotKind, problem: Boolean = false, busy: Boolean = false): Spot {
    val spot = rememberFreeSpot(kind)
    val group = LocalFocusGroup.current
    SideEffect {
        spot.problem = problem
        spot.busy = busy
    }
    DisposableEffect(group) {
        group?.add(spot)
        onDispose { group?.remove(spot) }
    }
    return spot
}

/** Makes a text a heading: TalkBack's heading navigation finds it, and it can be given the focus. */
@Composable
internal fun Modifier.headingSpot(): Modifier = this.semantics { heading() }.then(rememberSpot(SpotKind.Heading).modifier).focusable()

/** [headingSpot] of a screen's title: it has the focus when the screen opens, once (a rotation does not open it again). */
@Composable
internal fun Modifier.titleSpot(): Modifier {
    val title = rememberSpot(SpotKind.Heading)
    val group = LocalFocusGroup.current
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened) group?.to(title)
        opened = true
    }
    return this.semantics { heading() }.then(title.modifier).focusable()
}
