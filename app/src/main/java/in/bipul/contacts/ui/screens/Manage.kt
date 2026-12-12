package `in`.bipul.contacts.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Directory
import `in`.bipul.contacts.data.Duplicates
import `in`.bipul.contacts.data.Entry
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.data.Query
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.Avatar
import `in`.bipul.contacts.ui.components.ConfirmDialog
import `in`.bipul.contacts.ui.components.ContactRow
import `in`.bipul.contacts.ui.components.EmptyState
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.InfoCard
import `in`.bipul.contacts.ui.components.MergeNameDialog
import `in`.bipul.contacts.ui.components.SwipeRow
import `in`.bipul.contacts.ui.components.rememberSwipeRows
import `in`.bipul.contacts.ui.components.removeFromLabelAction
import `in`.bipul.contacts.ui.components.swipeActions
import `in`.bipul.contacts.ui.components.TextInputDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackBar(title: String, actions: @Composable () -> Unit = {}) {
    val app = LocalAppState.current
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = { app.nav.pop() }) { Glyph(R.drawable.ic_arrow_back, stringResource(R.string.cd_back)) } },
        actions = { actions() },
    )
}

/** A label's contacts: add or remove them, rename or delete the label, share or export them all. */
@Composable
fun LabelScreen(name: String, state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    if (state.loaded && state.labels.none { it.equals(name, ignoreCase = true) }) {
        LaunchedEffect(Unit) { app.nav.pop() }
        return
    }
    val members = remember(state.contacts, name, prefs) { Directory.build(state.withLabel(name), prefs) }
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            BackBar(name) {
                IconButton(onClick = { adding = true }) { Glyph(R.drawable.ic_add, stringResource(R.string.add_contacts)) }
                Box {
                    IconButton(onClick = { menu = true }) { Glyph(R.drawable.ic_more_vert, stringResource(R.string.cd_more)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.rename_label)) }, leadingIcon = { Glyph(R.drawable.ic_edit, null) }, onClick = {
                            menu = false
                            renaming = true
                        })
                        if (members.isNotEmpty()) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_share)) }, leadingIcon = { Glyph(R.drawable.ic_share, null) }, onClick = {
                                menu = false
                                app.actions.share(members.map { it.contact })
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_export)) }, leadingIcon = { Glyph(R.drawable.ic_upload, null) }, onClick = {
                                menu = false
                                app.transfer.export(members.map { it.contact })
                            })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_label)) }, leadingIcon = { Glyph(R.drawable.ic_delete, null) }, onClick = {
                            menu = false
                            deleting = true
                        })
                    }
                }
            }
        },
    ) { padding ->
        if (members.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.label_empty), "", art = false) {
                    Button(onClick = { adding = true }) { Text(stringResource(R.string.add_contacts)) }
                }
            }
        } else {
            MemberList(members, prefs, padding, label = name)
        }
    }
    if (renaming) {
        TextInputDialog(
            title = stringResource(R.string.rename_label),
            initial = name,
            hint = stringResource(R.string.label_hint),
            confirm = stringResource(R.string.rename),
            onConfirm = { new ->
                app.launch {
                    if (app.store.renameLabel(name, new)) app.nav.replace(Screen.Label(new))
                }
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.delete_label_title, name),
            text = stringResource(R.string.delete_label_text),
            confirm = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                app.nav.pop()
                app.launch { app.store.deleteLabel(name) }
            },
            onDismiss = { deleting = false },
        )
    }
    if (adding) {
        ContactPicker(
            title = stringResource(R.string.add_contacts),
            contacts = state.contacts.filter { c -> c.labels.none { it.equals(name, ignoreCase = true) } },
            prefs = prefs,
            onDismiss = { adding = false },
        ) { ids ->
            app.launch {
                app.store.setLabel(ids, name, member = true)
                app.say(app.app.getString(R.string.added_to_label, name))
            }
        }
    }
}

/** The contacts in no label: everyone the Labels list leaves out. */
@Composable
fun UntaggedScreen(state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    val members = remember(state.contacts, state.labels, prefs) { Directory.build(state.untagged, prefs) }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = { BackBar(stringResource(R.string.untagged)) },
    ) { padding ->
        if (members.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.untagged_empty), "", art = false)
            }
        } else {
            MemberList(members, prefs, padding, label = null)
        }
    }
}

/**
 * Contacts on a label's page or Untagged: a tap opens one; a swipe shows its buttons, and on a label's
 * page (given [label]) Remove from label, with Undo.
 */
@Composable
private fun MemberList(members: List<Entry>, prefs: Preferences, padding: PaddingValues, label: String?) {
    val app = LocalAppState.current
    val country = remember(prefs.country) { app.country() }
    val rows = rememberSwipeRows()
    val listState = rememberLazyListState()
    LaunchedEffect(listState) { snapshotFlow { listState.isScrollInProgress }.collect { if (it) rows.open = null } }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        items(members, key = { it.contact.id }) { e ->
            val c = e.contact
            val actions = swipeActions(c, e.name, prefs.swipeActions)
            SwipeRow(c.id, rows, if (label != null) actions + removeFromLabelAction(c, e.name, label) else actions) {
                ContactRow(
                    c, e.name, c.callPhone?.let { PhoneNumbers.format(it.number, country) },
                    // With a row swiped open, a tap only closes it.
                    onClick = { if (!rows.close()) app.nav.push(Screen.Details(c.id)) },
                )
            }
        }
    }
}

/** Ticks contacts off a searchable list. */
@Composable
private fun ContactPicker(title: String, contacts: List<Contact>, prefs: Preferences, onDismiss: () -> Unit, onDone: (List<Long>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val chosen = remember { mutableStateListOf<Long>() }
    val entries = remember(contacts, prefs) { Directory.build(contacts, prefs) }
    val shown = remember(entries, query) { Query(query).let { q -> entries.filter { it.matches(q) } } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Glyph(R.drawable.ic_search, null) },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.contact.id }) { e ->
                        val id = e.contact.id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { if (id in chosen) chosen.remove(id) else chosen.add(id) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = id in chosen, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Avatar(e.contact, e.name, 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                onDone(chosen.toList())
                onDismiss()
            }) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Deleted contacts, kept 30 days: restore them or delete them for good. */
@Composable
fun TrashScreen(state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    var chosen by remember { mutableStateOf<Contact?>(null) }
    var emptying by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            BackBar(stringResource(R.string.trash)) {
                if (state.trash.isNotEmpty()) TextButton(onClick = { emptying = true }) { Text(stringResource(R.string.empty_trash)) }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item { InfoCard(R.drawable.ic_info, stringResource(R.string.trash_info)) }
            if (state.trash.isEmpty()) {
                item { EmptyState(stringResource(R.string.trash_empty), "", art = false) }
            }
            items(state.trash, key = { it.id }) { c ->
                val days = app.store.trashDaysLeft(c)
                ContactRow(
                    c, c.displayName(prefs.lastNameFirst), pluralStringResource(R.plurals.days_left, days, days),
                    onClick = { chosen = c },
                )
            }
        }
    }
    chosen?.let { c ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(c.displayName(prefs.lastNameFirst)) },
            confirmButton = {
                TextButton(onClick = {
                    chosen = null
                    app.launch {
                        val n = app.store.restore(listOf(c.id))
                        app.say(app.app.resources.getQuantityString(R.plurals.restored, n, n))
                    }
                }) { Text(stringResource(R.string.restore)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    chosen = null
                    app.launch {
                        val n = app.store.deleteForever(listOf(c.id))
                        app.say(app.app.resources.getQuantityString(R.plurals.deleted_forever, n, n))
                    }
                }) { Text(stringResource(R.string.delete_forever), color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    if (emptying) {
        ConfirmDialog(
            title = stringResource(R.string.empty_trash_title),
            text = stringResource(R.string.empty_trash_text),
            confirm = stringResource(R.string.empty_trash),
            destructive = true,
            onConfirm = {
                app.launch {
                    val n = app.store.emptyTrash()
                    app.say(app.app.resources.getQuantityString(R.plurals.deleted_forever, n, n))
                }
            },
            onDismiss = { emptying = false },
        )
    }
}

/** Groups of contacts that look like the same person, to merge or dismiss. */
@Composable
fun MergeScreen(state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    val groups by produceState<List<List<Contact>>?>(null, state.contacts, prefs.dismissedDuplicates) {
        value = withContext(Dispatchers.Default) { Duplicates.groups(state.contacts, app.country(), prefs.dismissedDuplicates) }
    }
    val found = groups.orEmpty()
    // Merge all: the groups to merge, and those of them whose names differ, asked about one after another.
    var merging by remember { mutableStateOf<List<List<Contact>>>(emptyList()) }
    var asking by remember { mutableStateOf<List<List<Contact>>>(emptyList()) }
    var askingTotal by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }

    fun mergeAll(all: List<List<Contact>>, names: Map<String, Long>) {
        if (all.isEmpty()) return
        app.launch {
            all.forEach { g -> app.store.merge(g.map { it.id }, app.country(), names[Duplicates.key(g)]) }
            app.say(app.app.resources.getQuantityString(R.plurals.merged, all.size, all.size))
        }
    }

    fun next(group: List<Contact>, name: Long?) {
        if (name == null) merging = merging - setOf(group) else chosen = chosen + (Duplicates.key(group) to name)
        asking = asking.drop(1)
        if (asking.isEmpty()) {
            mergeAll(merging, chosen)
            merging = emptyList()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            BackBar(stringResource(R.string.merge_and_fix)) {
                if (found.size > 1) {
                    TextButton(onClick = {
                        val differing = found.filter { Duplicates.names(it).size >= 2 }
                        if (differing.isEmpty()) {
                            mergeAll(found, emptyMap())
                        } else {
                            merging = found
                            chosen = emptyMap()
                            asking = differing
                            askingTotal = differing.size
                        }
                    }) { Text(stringResource(R.string.merge_all)) }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            if (groups != null && found.isEmpty()) {
                item { EmptyState(stringResource(R.string.no_duplicates), stringResource(R.string.no_duplicates_text)) }
            }
            if (found.isNotEmpty()) item { InfoCard(R.drawable.ic_merge, stringResource(R.string.merge_info)) }
            items(found, key = { Duplicates.key(it) }) { group -> DuplicateCard(group, prefs) }
        }
    }
    asking.firstOrNull()?.let { group ->
        MergeNameDialog(
            Duplicates.names(group),
            prefs.lastNameFirst,
            step = stringResource(R.string.merge_step, askingTotal - asking.size + 1, askingTotal),
            onMerge = { next(group, it.id) },
            onSkip = { next(group, null) },
            onDismiss = {
                asking = emptyList()
                merging = emptyList()
            },
        )
    }
}

@Composable
private fun DuplicateCard(group: List<Contact>, prefs: Preferences) {
    val app = LocalAppState.current
    val country = remember(prefs.country) { app.country() }
    val names = remember(group) { Duplicates.names(group) }
    var naming by remember { mutableStateOf(false) }
    fun merge(nameFrom: Long?) {
        app.launch {
            app.store.merge(group.map { it.id }, app.country(), nameFrom)
            app.say(app.app.resources.getQuantityString(R.plurals.merged, 1, 1))
        }
    }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            for (c in group) {
                val details = (c.phones.map { PhoneNumbers.format(it.number, country) } + c.emails.map { it.address }).joinToString(" · ")
                ContactRow(c, c.displayName(prefs.lastNameFirst), details, onClick = { app.nav.push(Screen.Details(c.id)) })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(onClick = {
                    app.settings.update { it.copy(dismissedDuplicates = it.dismissedDuplicates + Duplicates.key(group)) }
                }) { Text(stringResource(R.string.dismiss)) }
                FilledTonalButton(onClick = { if (names.size >= 2) naming = true else merge(null) }) { Text(stringResource(R.string.merge)) }
            }
        }
    }
    if (naming) {
        MergeNameDialog(
            names,
            prefs.lastNameFirst,
            onMerge = {
                naming = false
                merge(it.id)
            },
            onDismiss = { naming = false },
        )
    }
}
