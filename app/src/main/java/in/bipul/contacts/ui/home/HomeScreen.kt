package `in`.bipul.contacts.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Directory
import `in`.bipul.contacts.data.Entry
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.data.Query
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.ContactRow
import `in`.bipul.contacts.ui.components.EmptyState
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.screens.BackupAlert
import `in`.bipul.contacts.ui.screens.SettingsTab
import `in`.bipul.contacts.ui.screens.rememberRestore
import `in`.bipul.contacts.ui.theme.Depth

private enum class Tab(val title: Int, val icon: Int) {
    CONTACTS(R.string.tab_contacts, R.drawable.ic_person),
    HIGHLIGHTS(R.string.tab_highlights, R.drawable.ic_sparkle),
    ORGANISE(R.string.tab_organise, R.drawable.ic_tune),
    SETTINGS(R.string.settings, R.drawable.ic_settings),
}

/** Whether [c] is in any of [labels]; with none, everyone is. */
private fun inAnyLabel(c: Contact, labels: List<String>): Boolean =
    labels.isEmpty() || c.labels.any { l -> labels.any { it.equals(l, ignoreCase = true) } }

@Composable
fun HomeScreen(state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val selection = remember { mutableStateListOf<Long>() }
    // The labels the Contacts list is filtered to (contacts in any of them); a label deleted since drops out.
    var chosenLabels by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val filter = remember(chosenLabels, state.labels) { state.labels.filter { l -> chosenLabels.any { it.equals(l, ignoreCase = true) } } }
    BackHandler(enabled = tab != 0 && selection.isEmpty()) { tab = 0 }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        bottomBar = {
            if (selection.isEmpty()) {
                NavigationBar {
                    Tab.entries.forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Glyph(t.icon, null) },
                            label = { Text(stringResource(t.title)) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab == 0 && selection.isEmpty() && state.contacts.isNotEmpty()) {
                // Filtered to one label, a new contact goes in it (as in Google Contacts).
                FloatingActionButton(onClick = { app.nav.push(Screen.Edit(0, label = filter.singleOrNull())) }) {
                    Glyph(R.drawable.ic_add, stringResource(R.string.create_contact))
                }
            }
        },
    ) { padding ->
        when (Tab.entries[tab]) {
            Tab.CONTACTS -> ContactsTab(state, prefs, selection, padding, filter) { chosenLabels = it }
            Tab.HIGHLIGHTS -> HighlightsTab(state, prefs, padding)
            Tab.ORGANISE -> OrganiseTab(state, prefs, padding)
            Tab.SETTINGS -> SettingsTab(prefs, padding)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactsTab(
    state: ContactsState,
    prefs: Preferences,
    selection: SnapshotStateList<Long>,
    padding: PaddingValues,
    filter: List<String>,
    onFilter: (List<String>) -> Unit,
) {
    val app = LocalAppState.current
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val country = remember(prefs.country) { app.country() }
    val entries = remember(state.contacts, prefs.sortByLastName, prefs.lastNameFirst) { Directory.build(state.contacts, prefs) }
    val visible = remember(entries, query, filter) { Query(query).let { q -> entries.filter { it.matches(q) && inAnyLabel(it.contact, filter) } } }
    val favourites = remember(visible, query) { if (query.isBlank()) visible.filter { it.contact.starred } else emptyList() }
    val listState = rememberLazyListState()
    var moveHelp by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    val backup by app.app.backup.states.collectAsState()
    val restore = rememberRestore()

    BackHandler(enabled = selection.isNotEmpty()) { selection.clear() }
    BackHandler(enabled = selection.isEmpty() && query.isNotEmpty()) { search.clearText() }

    fun toggle(id: Long) {
        if (id in selection) selection.remove(id) else selection.add(id)
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        if (selection.isEmpty()) {
            SearchPill(search, filtered = filter.size, onFilter = { filtering = true })
            if (filter.isNotEmpty()) LabelChips(filter, onRemove = { label -> onFilter(filter - label) }, onClear = { onFilter(emptyList()) })
            BackupAlert()
        } else {
            SelectionBar(state, selection, all = visible.map { it.contact.id })
        }
        when {
            !state.loaded -> Unit
            state.contacts.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.empty_title), stringResource(R.string.empty_text)) {
                    Button(onClick = { app.nav.push(Screen.Edit(0)) }) { Text(stringResource(R.string.create_contact)) }
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { app.transfer.pickImport() }) { Text(stringResource(R.string.import_from_file)) }
                    // A new phone, or a reinstall: the backup file brings them back, and is backed up to from then on.
                    if (!backup.on) OutlinedButton(onClick = restore) { Text(stringResource(R.string.backup_restore)) }
                    TextButton(onClick = { moveHelp = true }) { Text(stringResource(R.string.move_from_phone)) }
                }
            }
            visible.isEmpty() -> Column(
                Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (query.isBlank()) {
                    // Only the label filter can leave nobody to show.
                    Text(stringResource(R.string.filter_empty, filter.joinToString(", ")), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = { onFilter(emptyList()) }) { Text(stringResource(R.string.clear_filter)) }
                } else {
                    Text(stringResource(R.string.no_results, query), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = { app.nav.push(Screen.Edit(0, label = filter.singleOrNull(), prefill = query.trim())) }) {
                        Text(stringResource(R.string.create_contact))
                    }
                }
            }
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 88.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                fun row(entry: Entry, keyPrefix: String) {
                    item(key = keyPrefix + entry.contact.id, contentType = "contact") {
                        val c = entry.contact
                        val subtitle = remember(c, country) { subtitle(c, country) }
                        ContactRow(
                            contact = c,
                            name = entry.name,
                            subtitle = subtitle,
                            actions = if (selection.isEmpty()) app.actions else null,
                            selected = c.id in selection,
                            onClick = { if (selection.isEmpty()) app.nav.push(Screen.Details(c.id)) else toggle(c.id) },
                            onLongClick = { toggle(c.id) },
                        )
                    }
                }
                if (favourites.isNotEmpty()) {
                    stickyHeader(key = "header-favourites", contentType = "header") {
                        ListHeader(stringResource(R.string.favourites), star = true)
                    }
                    favourites.forEach { row(it, "f") }
                }
                var section: String? = null
                for (entry in visible) {
                    if (entry.section != section) {
                        section = entry.section
                        val letter = entry.section
                        stickyHeader(key = "header-$letter", contentType = "header") { ListHeader(letter) }
                    }
                    row(entry, "c")
                }
                item(key = "count") {
                    Text(
                        pluralStringResource(R.plurals.contacts_count, visible.size, visible.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }
    if (moveHelp) MoveFromPhoneDialog { moveHelp = false }
    if (filtering) LabelFilterDialog(state, filter, onFilter) { filtering = false }
}

/** What the row shows under the name: the number one-tap Call dials, else the email or company. */
private fun subtitle(c: Contact, country: String): String? =
    c.callPhone?.let { PhoneNumbers.format(it.number, country) }
        ?: c.emails.firstOrNull()?.address
        ?: c.company.takeIf { it.isNotBlank() && c.hasName }

@Composable
private fun ListHeader(text: String, star: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (star) {
            Glyph(R.drawable.ic_star, null, Modifier.size(16.dp), tint = Depth.Star)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}

/** Google Contacts' search pill: search icon, the query, then clear (while typing) and the label filter. */
@Composable
private fun SearchPill(search: TextFieldState, filtered: Int, onFilter: () -> Unit) {
    val empty = search.text.isEmpty()
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(56.dp),
    ) {
        Row(Modifier.padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (empty) {
                    Text(
                        stringResource(R.string.search_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    state = search,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!empty) {
                IconButton(onClick = { search.clearText() }) { Glyph(R.drawable.ic_close, stringResource(R.string.cd_clear_search)) }
            }
            IconButton(onClick = onFilter) {
                val description = stringResource(R.string.action_filter)
                if (filtered > 0) {
                    BadgedBox(badge = { Badge { Text(filtered.toString()) } }) {
                        Glyph(R.drawable.ic_filter, description, tint = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    Glyph(R.drawable.ic_filter, description)
                }
            }
        }
    }
}

/** The labels the list is filtered to: tapping one takes it off the filter. */
@Composable
private fun LabelChips(labels: List<String>, onRemove: (String) -> Unit, onClear: () -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
    ) {
        items(labels, key = { it }) { label ->
            InputChip(
                selected = true,
                onClick = { onRemove(label) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Glyph(R.drawable.ic_label, null, Modifier.size(18.dp)) },
                trailingIcon = { Glyph(R.drawable.ic_close, stringResource(R.string.cd_remove_filter, label), Modifier.size(18.dp)) },
            )
        }
        if (labels.size > 1) item(key = "clear") { TextButton(onClick = onClear) { Text(stringResource(R.string.clear_filter)) } }
    }
}

/** Picks the labels the Contacts list shows (contacts in any of them); each tick applies straight away. */
@Composable
private fun LabelFilterDialog(state: ContactsState, chosen: List<String>, onChange: (List<String>) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_filter)) },
        text = {
            if (state.labels.isEmpty()) {
                Text(stringResource(R.string.filter_no_labels), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(state.labels, key = { it }) { label ->
                        val on = chosen.any { it.equals(label, ignoreCase = true) }
                        val count = remember(state.contacts, label) { state.withLabel(label).size }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .toggleable(value = on, role = Role.Checkbox) { tick ->
                                    onChange(if (tick) chosen + label else chosen.filterNot { it.equals(label, ignoreCase = true) })
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.size(48.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                count.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
        dismissButton = {
            if (chosen.isNotEmpty()) {
                TextButton(onClick = {
                    onChange(emptyList())
                    onDismiss()
                }) { Text(stringResource(R.string.clear_filter)) }
            }
        },
    )
}

/** The top bar while contacts are selected (long-press): share, delete and more for all of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(state: ContactsState, selection: SnapshotStateList<Long>, all: List<Long>) {
    val app = LocalAppState.current
    var menu by remember { mutableStateOf(false) }
    var labelPicker by remember { mutableStateOf(false) }
    val chosen = remember(state.contacts, selection.toList()) { state.contacts.filter { it.id in selection } }
    val count = selection.size
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = { selection.clear() }) { Glyph(R.drawable.ic_close, stringResource(R.string.cd_close)) }
        },
        title = { Text(pluralStringResource(R.plurals.selected_count, count, count)) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
        actions = {
            IconButton(onClick = {
                selection.clear()
                selection.addAll(all)
            }) { Glyph(R.drawable.ic_select_all, stringResource(R.string.action_select_all)) }
            IconButton(onClick = { app.actions.share(chosen) }) { Glyph(R.drawable.ic_share, stringResource(R.string.action_share)) }
            IconButton(onClick = {
                val ids = selection.toList()
                selection.clear()
                app.launch {
                    val n = app.store.moveToTrash(ids)
                    app.undoable(
                        app.app.resources.getQuantityString(R.plurals.moved_to_trash, n, n),
                        app.app.getString(R.string.undo),
                    ) { app.store.restore(ids) }
                }
            }) { Glyph(R.drawable.ic_delete, stringResource(R.string.action_delete)) }
            Box {
                IconButton(onClick = { menu = true }) { Glyph(R.drawable.ic_more_vert, stringResource(R.string.cd_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val allStarred = chosen.isNotEmpty() && chosen.all { it.starred }
                    DropdownMenuItem(
                        text = { Text(stringResource(if (allStarred) R.string.action_remove_favourite else R.string.action_add_favourite)) },
                        leadingIcon = { Glyph(if (allStarred) R.drawable.ic_star_outline else R.drawable.ic_star, null) },
                        onClick = {
                            menu = false
                            val ids = selection.toList()
                            app.launch { app.store.setStarred(ids, !allStarred) }
                            selection.clear()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_add_to_label)) },
                        leadingIcon = { Glyph(R.drawable.ic_label, null) },
                        onClick = {
                            menu = false
                            labelPicker = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_export)) },
                        leadingIcon = { Glyph(R.drawable.ic_upload, null) },
                        onClick = {
                            menu = false
                            app.transfer.export(chosen)
                            selection.clear()
                        },
                    )
                    if (count >= 2) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_merge)) },
                            leadingIcon = { Glyph(R.drawable.ic_merge, null) },
                            onClick = {
                                menu = false
                                val ids = selection.toList()
                                selection.clear()
                                app.launch {
                                    app.store.merge(ids, app.country())?.let { merged ->
                                        app.say(app.app.resources.getQuantityString(R.plurals.merged, 1, 1))
                                        app.nav.push(Screen.Details(merged.id))
                                    }
                                }
                            },
                        )
                    }
                }
            }
        },
    )
    if (labelPicker) {
        LabelPickerDialog(state.labels, onDismiss = { labelPicker = false }) { label ->
            val ids = selection.toList()
            selection.clear()
            app.launch {
                app.store.setLabel(ids, label, member = true)
                app.say(app.app.getString(R.string.added_to_label, label))
            }
        }
    }
}

/** Picks the label to add the selected contacts to, or creates a new one. */
@Composable
fun LabelPickerDialog(labels: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var creating by rememberSaveable { mutableStateOf(labels.isEmpty()) }
    if (creating) {
        `in`.bipul.contacts.ui.components.TextInputDialog(
            title = stringResource(R.string.create_label),
            initial = "",
            hint = stringResource(R.string.label_hint),
            confirm = stringResource(R.string.ok),
            onConfirm = onPick,
            onDismiss = onDismiss,
        )
        return
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_add_to_label)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(labels.size) { i ->
                    TextButton(onClick = {
                        onPick(labels[i])
                        onDismiss()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Glyph(R.drawable.ic_label, null)
                        Spacer(Modifier.width(12.dp))
                        Text(labels[i], modifier = Modifier.weight(1f))
                    }
                }
                item {
                    TextButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) {
                        Glyph(R.drawable.ic_new_label, null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.new_label), modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
