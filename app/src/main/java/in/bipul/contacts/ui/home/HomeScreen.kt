package `in`.bipul.contacts.ui.home

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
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
import `in`.bipul.contacts.ui.AppState
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.calls.CallsTab
import `in`.bipul.contacts.ui.components.ContactRow
import `in`.bipul.contacts.ui.components.EmptyState
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.MergeNameDialog
import `in`.bipul.contacts.ui.components.SwipeRow
import `in`.bipul.contacts.ui.components.rememberSwipeRows
import `in`.bipul.contacts.ui.components.swipeActions
import `in`.bipul.contacts.ui.screens.BackupAlert
import `in`.bipul.contacts.ui.screens.SettingsTab
import `in`.bipul.contacts.ui.screens.rememberRestore
import `in`.bipul.contacts.ui.theme.Depth

private enum class Tab(@StringRes val title: Int, @DrawableRes val icon: Int) {
    CALLS(R.string.tab_calls, R.drawable.ic_call),
    CONTACTS(R.string.tab_contacts, R.drawable.ic_person),
    ORGANISE(R.string.tab_organise, R.drawable.ic_tune),
    SETTINGS(R.string.settings, R.drawable.ic_settings),
}

/** Which contacts the Contacts tab lists: everyone, the phone's own (open to other apps), or the hidden ones. */
enum class ContactsView(@StringRes val title: Int, @DrawableRes val icon: Int) {
    ALL(R.string.view_all, R.drawable.ic_people),
    OPEN(R.string.view_open, R.drawable.ic_visibility),
    HIDDEN(R.string.view_hidden, R.drawable.ic_visibility_off),
}

/** What the Contacts list is filtered to: contacts in any of [labels], in none ([untagged]) or in several ([multiple]). */
data class LabelFilter(val labels: List<String> = emptyList(), val untagged: Boolean = false, val multiple: Boolean = false) {
    val isEmpty: Boolean get() = labels.isEmpty() && !untagged && !multiple

    /** How many filters are ticked. */
    val size: Int get() = labels.size + (if (untagged) 1 else 0) + (if (multiple) 1 else 0)

    /** Whether [c] passes any of the filters (without one, everyone does); [state] knows the labels there are. */
    fun matches(c: Contact, state: ContactsState): Boolean {
        if (isEmpty) return true
        if (c.labels.any { l -> labels.any { it.equals(l, ignoreCase = true) } }) return true
        if (!untagged && !multiple) return false
        val n = state.labelCount(c)
        return (untagged && n == 0) || (multiple && n >= 2)
    }
}

/** The app's page in Android's Settings, where permissions Android stopped asking for can be allowed. */
internal fun appSettings(packageName: String): Intent =
    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    var tab by rememberSaveable { mutableStateOf(Tab.CONTACTS) }
    var view by rememberSaveable { mutableStateOf(ContactsView.ALL) }
    val selection = remember { mutableStateListOf<Long>() }
    // What the Contacts list is filtered to: labels (contacts in any of them; a label deleted since drops
    // out), Untagged and Multiple tagged.
    var chosenLabels by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var untagged by rememberSaveable { mutableStateOf(false) }
    var multiple by rememberSaveable { mutableStateOf(false) }
    val filter = remember(chosenLabels, untagged, multiple, state.labels) {
        LabelFilter(state.labels.filter { l -> chosenLabels.any { it.equals(l, ignoreCase = true) } }, untagged, multiple)
    }
    // Kept here, not in their tabs, so each search stays as typed while you look at another tab.
    val search = rememberTextFieldState()
    val callSearch = rememberTextFieldState()
    val tabSearch = when (tab) {
        Tab.CONTACTS -> search
        Tab.CALLS -> callSearch
        else -> null
    }
    val searching = tabSearch != null && tabSearch.text.isNotEmpty()
    // Back puts the keyboard away first, leaving what's typed; then it ends a selection, clears the tab's
    // search, and goes back to Contacts. One handler, as Android gives Back to whichever was set up last:
    // the app's, or the keyboard's.
    val keyboardUp = WindowInsets.isImeVisible
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    BackHandler(enabled = keyboardUp || selection.isNotEmpty() || searching || tab != Tab.CONTACTS) {
        when {
            keyboardUp -> {
                keyboard?.hide()
                focus.clearFocus()
            }
            selection.isNotEmpty() -> selection.clear()
            searching -> tabSearch?.clearText()
            else -> tab = Tab.CONTACTS
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        bottomBar = {
            if (selection.isEmpty()) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Glyph(t.icon, null) },
                            label = { Text(stringResource(t.title)) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.CALLS) {
                FloatingActionButton(onClick = { app.actions.open(Intent(Intent.ACTION_DIAL)) }) {
                    Glyph(R.drawable.ic_dialpad, stringResource(R.string.keypad))
                }
            }
            if (tab == Tab.CONTACTS && selection.isEmpty() && state.contacts.isNotEmpty()) {
                // Filtered to one label, a new contact goes in it (as in Google Contacts); made on Hidden, it's hidden.
                FloatingActionButton(onClick = { app.nav.push(Screen.Edit(0, label = filter.labels.singleOrNull(), hidden = view == ContactsView.HIDDEN)) }) {
                    Glyph(R.drawable.ic_add, stringResource(R.string.create_contact))
                }
            }
        },
    ) { padding ->
        when (tab) {
            Tab.CALLS -> CallsTab(state, prefs, padding, callSearch)
            Tab.CONTACTS -> ContactsTab(state, search, view, { view = it }, prefs, selection, padding, filter) { f ->
                chosenLabels = f.labels
                untagged = f.untagged
                multiple = f.multiple
            }
            Tab.ORGANISE -> OrganiseTab(state, prefs, padding)
            Tab.SETTINGS -> SettingsTab(prefs, padding)
        }
    }
}

/** A card at the top of the list about the phone's contacts: allowing access, or moving the rest in. */
private enum class PhoneBanner { ACCESS, MOVE_IN }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactsTab(
    state: ContactsState,
    search: TextFieldState,
    view: ContactsView,
    onView: (ContactsView) -> Unit,
    prefs: Preferences,
    selection: SnapshotStateList<Long>,
    padding: PaddingValues,
    filter: LabelFilter,
    onFilter: (LabelFilter) -> Unit,
) {
    val app = LocalAppState.current
    val query = search.text.toString()
    val country = remember(prefs.country) { app.country() }
    val hiddenEntries = remember(state.contacts, prefs.sortByLastName, prefs.lastNameFirst) { Directory.build(state.contacts.filter { it.hidden }, prefs) }
    val openEntries = remember(state.contacts, prefs.sortByLastName, prefs.lastNameFirst) { Directory.build(state.contacts.filter { !it.hidden }, prefs) }
    val allEntries = remember(hiddenEntries, openEntries) { Directory.merge(hiddenEntries, openEntries) }
    val entries = when (view) {
        ContactsView.ALL -> allEntries
        ContactsView.OPEN -> openEntries
        ContactsView.HIDDEN -> hiddenEntries
    }
    val q = remember(query) { Query(query) }
    val visible = remember(entries, q, filter, state.labels) { entries.filter { it.matches(q) && filter.matches(it.contact, state) } }
    val favourites = remember(visible, query) { if (query.isBlank()) visible.filter { it.contact.starred } else emptyList() }
    // A search finds people in the other list too: say so, rather than leave them out of sight.
    val elsewhere = remember(view, q, filter, hiddenEntries, openEntries) {
        val other = when (view) {
            ContactsView.ALL -> emptyList()
            ContactsView.OPEN -> hiddenEntries
            ContactsView.HIDDEN -> openEntries
        }
        if (q.isEmpty) 0 else other.count { it.matches(q) && filter.matches(it.contact, state) }
    }
    val listState = rememberLazyListState()
    var filtering by rememberSaveable { mutableStateOf(false) }
    val backup by app.app.backup.states.collectAsState()
    val phone by app.app.phone.states.collectAsState()
    // Dismissed before access was given: should it be lost later (taken back, or reset by Android), it shows again.
    LaunchedEffect(phone.access) {
        if (phone.access && prefs.accessBannerDismissed) app.settings.update { it.copy(accessBannerDismissed = false) }
    }
    val restore = rememberRestore()
    val banner = when {
        view == ContactsView.HIDDEN || selection.isNotEmpty() || !phone.loaded -> null
        phone.access && phone.others > 0 && !prefs.moveBannerDismissed -> PhoneBanner.MOVE_IN
        !phone.access && !prefs.accessBannerDismissed -> PhoneBanner.ACCESS
        else -> null
    }

    // A banner turning up while the list is at the top is shown, rather than slipping in just above it.
    LaunchedEffect(banner) {
        if (banner != null && listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
    }
    // A row swiped open closes as the list scrolls.
    val rows = rememberSwipeRows()
    LaunchedEffect(listState) { snapshotFlow { listState.isScrollInProgress }.collect { if (it) rows.open = null } }

    fun toggle(id: Long) {
        if (id in selection) selection.remove(id) else selection.add(id)
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        if (selection.isEmpty()) {
            SearchPill(search, filtered = filter.size, onFilter = { filtering = true })
        } else {
            SelectionBar(state, selection, all = visible.map { it.contact.id }, prefs.lastNameFirst)
        }
        ViewTabs(
            view,
            onView,
            counts = mapOf(
                ContactsView.ALL to allEntries.size,
                ContactsView.OPEN to openEntries.size,
                ContactsView.HIDDEN to hiddenEntries.size,
            ),
        )
        if (selection.isEmpty()) {
            if (!filter.isEmpty) FilterChips(filter, onFilter)
            BackupAlert()
        }
        when {
            !state.loaded -> Unit
            entries.isEmpty() -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = padding.calculateBottomPadding()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (banner != null) PhoneBannerCard(banner, phone.others)
                EmptyList(view, showRestore = !backup.on, restore = restore)
            }
            visible.isEmpty() -> Column(
                Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (query.isBlank()) {
                    // Only the label filter can leave nobody to show.
                    Text(stringResource(R.string.filter_empty, filterNames(filter).joinToString(", ")), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = { onFilter(LabelFilter()) }) { Text(stringResource(R.string.clear_filter)) }
                } else {
                    Text(stringResource(R.string.no_results, query), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    if (elsewhere > 0) {
                        Spacer(Modifier.height(16.dp))
                        Elsewhere(view, elsewhere) { onView(ContactsView.ALL) }
                    }
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = {
                        app.nav.push(Screen.Edit(0, label = filter.labels.singleOrNull(), prefill = query.trim(), hidden = view == ContactsView.HIDDEN))
                    }) {
                        Text(stringResource(R.string.create_contact))
                    }
                }
            }
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 88.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (banner != null) item(key = "banner") { PhoneBannerCard(banner, phone.others) }
                fun row(entry: Entry, keyPrefix: String) {
                    item(key = keyPrefix + entry.contact.id, contentType = "contact") {
                        val c = entry.contact
                        val subtitle = remember(c, country) { subtitle(c, country) }
                        SwipeRow(
                            key = keyPrefix + c.id,
                            rows = rows,
                            actions = if (selection.isEmpty()) swipeActions(c, entry.name, prefs.swipeActions) else emptyList(),
                        ) {
                            ContactRow(
                                contact = c,
                                name = entry.name,
                                subtitle = subtitle,
                                selected = c.id in selection,
                                hidden = view == ContactsView.ALL && c.hidden,
                                // With a row swiped open, a tap only closes it.
                                onClick = { if (!rows.close()) if (selection.isEmpty()) app.open(c) else toggle(c.id) },
                                onLongClick = {
                                    rows.close()
                                    toggle(c.id)
                                },
                            )
                        }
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
                if (elsewhere > 0) {
                    item(key = "elsewhere") {
                        Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                            Elsewhere(view, elsewhere) { onView(ContactsView.ALL) }
                        }
                    }
                }
                item(key = "count") {
                    Text(
                        pluralStringResource(R.plurals.contacts_count, visible.size, visible.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
    if (filtering) {
        val count = { label: String -> entries.count { e -> e.contact.labels.any { it.equals(label, ignoreCase = true) } } }
        val untagged = remember(entries, state.labels) { entries.count { state.labelCount(it.contact) == 0 } }
        val multiple = remember(entries, state.labels) { entries.count { state.labelCount(it.contact) >= 2 } }
        LabelFilterDialog(state.labels, count, untagged, multiple, filter, onFilter) { filtering = false }
    }
}

/** What the row shows under the name: the number one-tap Call dials, else the email or company. */
private fun subtitle(c: Contact, country: String): String? =
    c.callPhone?.let { PhoneNumbers.format(it.number, country) }
        ?: c.emails.firstOrNull()?.address
        ?: c.company.takeIf { it.isNotBlank() && c.hasName }

/** All, Open and Hidden, each with how many contacts it holds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewTabs(view: ContactsView, onView: (ContactsView) -> Unit, counts: Map<ContactsView, Int>) {
    PrimaryTabRow(
        selectedTabIndex = view.ordinal,
        containerColor = Color.Transparent,
        divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) },
    ) {
        ContactsView.entries.forEach { v ->
            val selected = v == view
            Tab(
                selected = selected,
                onClick = { onView(v) },
                selectedContentColor = if (v == ContactsView.HIDDEN) Depth.Hidden else MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(v.icon, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(v.title), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    counts[v]?.let { n ->
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = CircleShape,
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                n.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "3 more in Hidden · Show all": people a search found in the list that isn't shown. */
@Composable
private fun Elsewhere(view: ContactsView, count: Int, onShowAll: () -> Unit) {
    val text = pluralStringResource(if (view == ContactsView.OPEN) R.plurals.search_more_hidden else R.plurals.search_more_open, count, count)
    OutlinedButton(onClick = onShowAll) {
        Glyph(if (view == ContactsView.OPEN) R.drawable.ic_visibility_off else R.drawable.ic_visibility, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text + " · " + stringResource(R.string.search_show_all))
    }
}

/** Nobody in this list yet: how to fill it. */
@Composable
private fun EmptyList(view: ContactsView, showRestore: Boolean, restore: () -> Unit) {
    val app = LocalAppState.current
    val (title, text) = when (view) {
        ContactsView.ALL -> R.string.empty_title to R.string.empty_text
        ContactsView.OPEN -> R.string.open_empty_title to R.string.open_empty_text
        ContactsView.HIDDEN -> R.string.hidden_empty_title to R.string.hidden_empty_text
    }
    EmptyState(stringResource(title), stringResource(text), art = view == ContactsView.ALL) {
        Button(onClick = { app.nav.push(Screen.Edit(0, hidden = view == ContactsView.HIDDEN)) }) { Text(stringResource(R.string.create_contact)) }
        if (view != ContactsView.HIDDEN) {
            Spacer(Modifier.height(8.dp))
            // The contacts in the phone's contact list (a Google account…), moved in to be kept here.
            FilledTonalButton(onClick = { app.phone.askMoveIn() }) { Text(stringResource(R.string.move_in_phone)) }
        }
        if (view == ContactsView.ALL) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { app.transfer.pickImport() }) { Text(stringResource(R.string.import_from_file)) }
            // A new phone, or a reinstall: the backup file brings them back, and is backed up to from then on.
            if (showRestore) TextButton(onClick = restore) { Text(stringResource(R.string.backup_restore)) }
        }
    }
}

/** A big glossy disc with a glyph: the picture of a screen that's waiting for the user. */
@Composable
internal fun GlossyMark(@DrawableRes icon: Int, color: Color) {
    Box(
        Modifier
            .size(96.dp)
            .shadow(14.dp, CircleShape, ambientColor = color, spotColor = color)
            .clip(CircleShape)
            .background(Depth.gradient(color)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().background(Depth.gloss))
        Glyph(icon, null, Modifier.size(46.dp), tint = Color.White)
    }
}

/**
 * At the top of All and Open: without contacts access, other apps can't see the open contacts yet
 * (Allow); with it, contacts still in the phone's contact list can be moved in. "Not now" puts it away.
 */
@Composable
private fun PhoneBannerCard(banner: PhoneBanner, others: Int) {
    val app = LocalAppState.current
    val activity = LocalActivity.current
    // Turned down for good: Android won't ask again, so Settings is the way.
    val settings = banner == PhoneBanner.ACCESS && app.phone.denied &&
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) == false
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(if (banner == PhoneBanner.ACCESS) R.drawable.ic_visibility else R.drawable.ic_download, null, Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    if (banner == PhoneBanner.ACCESS) {
                        Text(stringResource(R.string.access_banner_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(if (settings) R.string.access_banner_denied else R.string.access_banner_text), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(pluralStringResource(R.plurals.move_banner_title, others, others), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.move_banner_text), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Row(Modifier.align(Alignment.End)) {
                TextButton(onClick = {
                    app.settings.update { if (banner == PhoneBanner.ACCESS) it.copy(accessBannerDismissed = true) else it.copy(moveBannerDismissed = true) }
                }) { Text(stringResource(R.string.not_now)) }
                when {
                    banner == PhoneBanner.MOVE_IN -> TextButton(onClick = { app.phone.askMoveIn() }) { Text(stringResource(R.string.move_in_action)) }
                    settings -> TextButton(onClick = { app.actions.open(appSettings(app.app.packageName)) }) { Text(stringResource(R.string.open_settings)) }
                    else -> TextButton(onClick = { app.phone.requestAccess() }) { Text(stringResource(R.string.allow)) }
                }
            }
        }
    }
}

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

/** Google Contacts' search pill: search icon, the query, then clear (while typing) and, given [onFilter], the label filter. */
@Composable
internal fun SearchPill(search: TextFieldState, @StringRes hint: Int = R.string.search_hint, filtered: Int = 0, onFilter: (() -> Unit)? = null) {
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
                        stringResource(hint),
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
            if (onFilter != null) IconButton(onClick = onFilter) {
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

/** The names of what the list is filtered to: Untagged and Multiple tagged first, then the labels. */
@Composable
private fun filterNames(filter: LabelFilter): List<String> = buildList {
    if (filter.untagged) add(stringResource(R.string.untagged))
    if (filter.multiple) add(stringResource(R.string.multiple_tagged))
    addAll(filter.labels)
}

/** What the list is filtered to, as chips: tapping one takes it off the filter. */
@Composable
private fun FilterChips(filter: LabelFilter, onChange: (LabelFilter) -> Unit) {
    val untagged = stringResource(R.string.untagged)
    val multiple = stringResource(R.string.multiple_tagged)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
    ) {
        if (filter.untagged) item(key = "untagged") { FilterChip(untagged, R.drawable.ic_label_off) { onChange(filter.copy(untagged = false)) } }
        if (filter.multiple) item(key = "multiple") { FilterChip(multiple, R.drawable.ic_labels) { onChange(filter.copy(multiple = false)) } }
        items(filter.labels, key = { "label-$it" }) { label ->
            FilterChip(label, R.drawable.ic_label) { onChange(filter.copy(labels = filter.labels - label)) }
        }
        if (filter.size > 1) item(key = "clear") { TextButton(onClick = { onChange(LabelFilter()) }) { Text(stringResource(R.string.clear_filter)) } }
    }
}

@Composable
private fun FilterChip(text: String, @DrawableRes icon: Int, onRemove: () -> Unit) {
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Glyph(icon, null, Modifier.size(18.dp)) },
        trailingIcon = { Glyph(R.drawable.ic_close, stringResource(R.string.cd_remove_filter, text), Modifier.size(18.dp)) },
    )
}

/**
 * Picks what the Contacts list shows: Untagged (in no label), Multiple tagged (in several), and labels;
 * contacts passing any of them show. Each tick applies straight away.
 */
@Composable
private fun LabelFilterDialog(
    labels: List<String>,
    count: (String) -> Int,
    untagged: Int,
    multiple: Int,
    chosen: LabelFilter,
    onChange: (LabelFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_filter)) },
        text = {
            if (labels.isEmpty()) {
                Text(stringResource(R.string.filter_no_labels), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    item(key = "untagged") {
                        FilterOption(stringResource(R.string.untagged), untagged, chosen.untagged) { onChange(chosen.copy(untagged = it)) }
                    }
                    item(key = "multiple") {
                        FilterOption(stringResource(R.string.multiple_tagged), multiple, chosen.multiple) { onChange(chosen.copy(multiple = it)) }
                    }
                    item(key = "divider") { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
                    items(labels, key = { "label-$it" }) { label ->
                        val n = remember(label, count) { count(label) }
                        FilterOption(label, n, chosen.labels.any { it.equals(label, ignoreCase = true) }) { tick ->
                            onChange(chosen.copy(labels = if (tick) chosen.labels + label else chosen.labels.filterNot { it.equals(label, ignoreCase = true) }))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
        dismissButton = {
            if (!chosen.isEmpty) {
                TextButton(onClick = {
                    onChange(LabelFilter())
                    onDismiss()
                }) { Text(stringResource(R.string.clear_filter)) }
            }
        },
    )
}

/** One choice of the filter: ticked or not, with how many contacts it has. */
@Composable
private fun FilterOption(text: String, count: Int, on: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = on, role = Role.Checkbox, onValueChange = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.size(48.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/**
 * The top bar while contacts are selected (long-press): Hide (open ones) and Unhide (hidden ones), with
 * Undo; then delete, and share, star, label, export and merge in the menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(state: ContactsState, selection: SnapshotStateList<Long>, all: List<Long>, lastNameFirst: Boolean) {
    val app = LocalAppState.current
    var menu by remember { mutableStateOf(false) }
    var labelPicker by remember { mutableStateOf(false) }
    // Merging contacts with different names: which name to keep, asked first.
    var naming by remember { mutableStateOf<List<Contact>?>(null) }
    val ids = selection.toList()
    val chosen = remember(state.contacts, ids) { state.contacts.filter { it.id in selection } }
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
            if (chosen.any { !it.hidden }) {
                IconButton(onClick = {
                    app.setHidden(chosen.map { it.id }, hidden = true)
                    selection.clear()
                }) { Glyph(R.drawable.ic_visibility_off, stringResource(R.string.action_hide), tint = Depth.Hidden) }
            }
            if (chosen.any { it.hidden }) {
                IconButton(onClick = {
                    app.setHidden(chosen.map { it.id }, hidden = false)
                    selection.clear()
                }) { Glyph(R.drawable.ic_visibility, stringResource(R.string.action_unhide)) }
            }
            IconButton(onClick = {
                val gone = selection.toList()
                selection.clear()
                app.launch {
                    val n = app.store.moveToTrash(gone)
                    app.undoable(
                        app.app.resources.getQuantityString(R.plurals.moved_to_trash, n, n),
                        app.app.getString(R.string.undo),
                    ) { app.store.restore(gone) }
                }
            }) { Glyph(R.drawable.ic_delete, stringResource(R.string.action_delete)) }
            Box {
                IconButton(onClick = { menu = true }) { Glyph(R.drawable.ic_more_vert, stringResource(R.string.cd_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_share)) },
                        leadingIcon = { Glyph(R.drawable.ic_share, null) },
                        onClick = {
                            menu = false
                            app.actions.share(chosen)
                        },
                    )
                    val allStarred = chosen.isNotEmpty() && chosen.all { it.starred }
                    DropdownMenuItem(
                        text = { Text(stringResource(if (allStarred) R.string.action_remove_favourite else R.string.action_add_favourite)) },
                        leadingIcon = { Glyph(if (allStarred) R.drawable.ic_star_outline else R.drawable.ic_star, null) },
                        onClick = {
                            menu = false
                            val starred = selection.toList()
                            selection.clear()
                            app.launch { app.store.setStarred(starred, !allStarred) }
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
                                val names = Duplicates.names(chosen)
                                if (names.size >= 2) naming = names else merge(app, selection, nameFrom = null)
                            },
                        )
                    }
                }
            }
        },
    )
    naming?.let { names ->
        MergeNameDialog(
            names,
            lastNameFirst,
            onMerge = { name ->
                naming = null
                merge(app, selection, name.id)
            },
            onDismiss = { naming = null },
        )
    }
    if (labelPicker) {
        LabelPickerDialog(state.labels, onDismiss = { labelPicker = false }) { label ->
            val labelled = selection.toList()
            selection.clear()
            app.launch {
                app.store.setLabel(labelled, label, member = true)
                app.say(app.app.getString(R.string.added_to_label, label))
            }
        }
    }
}

/** Merges the selected contacts, under contact [nameFrom]'s name, and opens the result. */
private fun merge(app: AppState, selection: SnapshotStateList<Long>, nameFrom: Long?) {
    val merging = selection.toList()
    selection.clear()
    app.launch {
        app.store.merge(merging, app.country(), nameFrom)?.let { merged ->
            app.say(app.app.resources.getQuantityString(R.plurals.merged, 1, 1))
            app.nav.push(Screen.Details(merged.id))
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
    AlertDialog(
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
