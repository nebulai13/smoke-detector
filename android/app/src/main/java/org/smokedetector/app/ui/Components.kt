package org.smokedetector.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.smokedetector.app.R
import org.smokedetector.screens.Text as ScreenText

// The few building blocks every screen uses, so that the rules hold everywhere: the title is a heading and the pane's
// title (TalkBack says it when the screen opens, and it has the focus then), a form scrolls and stays above the keyboard,
// a field reads its label, its hint and its problem, buttons are at least 48 dp, and a status or an alert is a live
// region. After a button the focus goes where Focus.kt says.

/** A screen: [title] as heading and pane title, the content in a column that scrolls, at most 560 dp wide. */
@Composable
fun Screen(title: String, content: @Composable ColumnScope.() -> Unit) = FocusRegion {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .semantics { paneTitle = title },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.titleSpot(),
                )
                content()
            }
        }
    }
}

/** Plain words of the screen. */
@Composable
fun Paragraph(text: String, muted: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground,
    )
}

/**
 * A text field with its label, an optional hint, and its problem (read by TalkBack as the field's error). The keyboard's
 * action key moves to the next field; with [onSubmit] (the last field of a form) it is "Done" and sends the form.
 */
@Composable
fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: ScreenText?,
    keyboardType: KeyboardType,
    contentType: ContentType?,
    hint: String? = null,
    password: Boolean = false,
    enabled: Boolean = true,
    onSubmit: (() -> Unit)? = null,
) {
    val problem = error?.let { words(it) }
    val spot = rememberSpot(SpotKind.Field, problem = problem != null)
    OutlinedTextField(
        value = value,
        onValueChange = {
            spot.group?.typed()
            onValueChange(it)
        },
        label = { Text(label) },
        supportingText = (problem ?: hint)?.let { { Text(it) } },
        isError = problem != null,
        enabled = enabled,
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (onSubmit != null) ImeAction.Done else ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = onSubmit?.let { submit -> { spot.asks { submit() } } }),
        modifier = Modifier
            .fillMaxWidth()
            .then(spot.modifier)
            .semantics {
                if (contentType != null) this.contentType = contentType
                if (problem != null) error(problem)
            },
    )
}

/** The alert of a screen: a problem that belongs to no field. Read at once when it appears; after a button it has the focus. */
@Composable
fun Alert(text: ScreenText?) {
    if (text == null) return
    AlertWords(words(text))
}

/** [Alert] of words put together by the screen (a lead and the problem's words). */
@Composable
fun AlertWords(text: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .semantics { liveRegion = LiveRegionMode.Assertive }
                .then(rememberSpot(SpotKind.Alert).modifier)
                .focusable(),
        )
    }
}

/**
 * A status that changes (a link is on its way, a count): read when it changes, without interrupting. [live] false: the
 * region around it is the live one. [locale]: the language tag of words that are not in the UI's language (TalkBack
 * reads them in theirs).
 */
@Composable
fun Status(text: String, live: Boolean = true, locale: String? = null) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
        Text(
            text = if (locale == null) AnnotatedString(text) else AnnotatedString(text, SpanStyle(localeList = LocaleList(locale))),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .semantics { if (live) liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** The main action of a screen. While [busy], it is disabled and shows that it works. */
@Composable
fun MainButton(text: String, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val spot = rememberSpot(SpotKind.Button, busy = busy)
    Button(
        onClick = { spot.asks(act = onClick) },
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(spot.modifier),
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
        }
        Text(text)
    }
}

/** A secondary action, shown as a link. [works] false: it only opens something, the focus stays where it is. */
@Composable
fun LinkButton(text: String, busy: Boolean = false, works: Boolean = true, onClick: () -> Unit) {
    val spot = rememberSpot(SpotKind.Button, busy = busy)
    TextButton(
        onClick = { if (works) spot.asks(act = onClick) else onClick() },
        enabled = !busy,
        modifier = Modifier.heightIn(min = 48.dp).then(spot.modifier),
    ) {
        Text(text)
    }
}

/** A group of choices of which one is chosen (announced as radio buttons; the whole row chooses). */
@Composable
fun <T> Choices(label: String, options: List<T>, chosen: T, name: @Composable (T) -> String, onChoose: (T) -> Unit, enabled: Boolean = true) {
    Text(label, style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup()) {
        for (option in options) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = option == chosen, enabled = enabled, role = Role.RadioButton) { onChoose(option) },
            ) {
                RadioButton(selected = option == chosen, onClick = null, enabled = enabled)
                Spacer(Modifier.size(12.dp))
                Text(name(option), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** A checkbox with its whole text; the whole row ticks it. [problem] is read with it. */
@Composable
fun CheckRow(text: String, checked: Boolean, problem: String?, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val spot = rememberSpot(SpotKind.Field, problem = problem != null)
    Column {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(spot.modifier)
                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
                .semantics { if (problem != null) error(problem) },
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
            Spacer(Modifier.size(12.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
        if (problem != null) {
            Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** "Loading…" in the middle of the screen; TalkBack reads it. */
@Composable
fun Loading(text: String) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * A region that could not be loaded: [lead] ("The settings could not be loaded.") with the problem's words as one alert,
 * and "Try again" for this region alone. While nothing was loaded and nothing failed: "Loading…". A [FocusRegion] of its
 * own, so that no other button of the screen leads to a load error nobody asked for.
 */
@Composable
fun RegionLoad(lead: String, loaded: Boolean, error: ScreenText?, retrying: Boolean, retry: () -> Unit) = FocusRegion {
    if (error != null) {
        AlertWords("$lead ${words(error)}")
        MainButton(stringResource(R.string.common_tryAgain), busy = retrying) { retry() }
    } else if (!loaded) {
        Status(stringResource(R.string.common_loading))
    }
}

/**
 * A switch with its words; the whole row switches it (at least 48 dp), read as a switch with its state. [description]
 * is shown under it and is read with it (what "off" means).
 */
@Composable
fun SwitchRow(text: String, checked: Boolean, description: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * A choice from a long list (a time zone, a time of day): the row shows [label] and the value chosen and opens a dialog
 * with the options as a radio group that scrolls (lazily: there are some 600 zones), the chosen one in view; with
 * [searchable] a field above it narrows the list (the letters anywhere in the option, ignoring case). Choosing closes
 * the dialog; the button "Close" under the list, the back button and a tap outside close it without a change (a visible
 * way out for whoever does not know the gestures, and for TalkBack). [problem] is read as the row's error.
 * Closed, the row has the focus back (with a keyboard or TalkBack). With a [spot] of its own the screen can move the focus to the row (after "Use this
 * device's time zone").
 */
@Composable
internal fun PickerField(
    label: String,
    value: String,
    options: List<String>,
    onChoose: (String) -> Unit,
    problem: ScreenText? = null,
    hint: String? = null,
    enabled: Boolean = true,
    searchable: Boolean = false,
    spot: Spot = rememberSpot(SpotKind.Field, problem = problem != null),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val error = problem?.let { words(it) }
    fun close() {
        open = false
        spot.group?.to(spot)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(spot.modifier)
            .clickable(enabled = enabled, role = Role.DropdownList, onClickLabel = label) { open = true }
            .semantics(mergeDescendants = true) { if (error != null) error(error) }
            .padding(vertical = 4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
        (error ?: hint)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (open) {
        var filter by rememberSaveable { mutableStateOf("") }
        val shown = remember(options, filter) {
            if (filter.isBlank()) options else options.filter { it.contains(filter.trim(), ignoreCase = true) }
        }
        val list = rememberLazyListState(initialFirstVisibleItemIndex = options.indexOf(value).coerceAtLeast(0))
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text(label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (searchable) {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            label = { Text(stringResource(R.string.picker_filter)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    LazyColumn(state = list, modifier = Modifier.heightIn(max = 360.dp).selectableGroup()) {
                        items(shown, key = { it }) { option ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(selected = option == value, role = Role.RadioButton) {
                                        close()
                                        onChoose(option)
                                    },
                            ) {
                                RadioButton(selected = option == value, onClick = null)
                                Spacer(Modifier.size(12.dp))
                                Text(option, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = ::close, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.picker_close))
                }
            },
        )
    }
}
