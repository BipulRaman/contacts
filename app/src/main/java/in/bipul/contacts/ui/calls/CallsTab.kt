package `in`.bipul.contacts.ui.calls

import android.text.format.DateFormat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.calls.CallHistory
import `in`.bipul.contacts.calls.CallKind
import `in`.bipul.contacts.calls.CallRecord
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Directory
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.data.Query
import `in`.bipul.contacts.data.searchKey
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.BadgedAvatar
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.GlossyAction
import `in`.bipul.contacts.ui.components.QuickButton
import `in`.bipul.contacts.ui.components.SectionHeader
import `in`.bipul.contacts.ui.components.TabTitle
import `in`.bipul.contacts.ui.formatDay
import `in`.bipul.contacts.ui.formatWhen
import `in`.bipul.contacts.ui.home.GlossyMark
import `in`.bipul.contacts.ui.home.SearchPill
import `in`.bipul.contacts.ui.home.appSettings
import `in`.bipul.contacts.ui.phone.ContactStatus
import `in`.bipul.contacts.ui.theme.Depth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

private enum class CallFilter(@StringRes val title: Int, @DrawableRes val icon: Int) {
    ALL(R.string.view_all, R.drawable.ic_call),
    MISSED(R.string.calls_missed, R.drawable.ic_call_missed),
    HIDDEN(R.string.view_hidden, R.drawable.ic_visibility_off),
}

/** Calls with the same phone one after another on one day: one row, as phone apps show them. */
private class CallGroup(val calls: List<CallRecord>, val contact: Contact?) {
    val latest: CallRecord get() = calls.first()

    /** What a search looks through: the contact's names and details (as the Contacts search does), else the phone's name for the number. */
    private val text by lazy { contact?.let { Directory.searchText(it) } ?: searchKey(latest.cachedName) }
    private val digits by lazy { listOf(PhoneNumbers.digits(latest.number)) }

    fun matches(query: Query): Boolean = query.matches(text, digits)
}

/** The list as each filter shows it, and every call with each number (for the details sheet). */
private class CallList(val groups: Map<CallFilter, List<CallGroup>>, val byKey: Map<String, List<CallRecord>>)

/** Who each number belongs to: hidden contacts first (the phone's own apps can't name them), then open ones. */
internal fun callers(contacts: List<Contact>, country: String): Map<String, Contact> {
    val index = HashMap<String, Contact>()
    for (c in contacts.sortedByDescending { it.hidden }) {
        for (p in c.phones) {
            val key = CallHistory.keyOf(p.number, country)
            if (key.isNotEmpty()) index.putIfAbsent(key, c)
        }
    }
    return index
}

private fun dayOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

private fun group(calls: List<CallRecord>, callers: Map<String, Contact>, zone: ZoneId): List<CallGroup> {
    val out = ArrayList<CallGroup>()
    var run = ArrayList<CallRecord>()
    var day: LocalDate? = null
    for (call in calls) {
        val d = dayOf(call.date, zone)
        if (run.isNotEmpty() && (run[0].key != call.key || d != day)) {
            out += CallGroup(run, callers[run[0].key])
            run = ArrayList()
        }
        day = d
        run += call
    }
    if (run.isNotEmpty()) out += CallGroup(run, callers[run[0].key])
    return out
}

private fun callList(calls: List<CallRecord>, contacts: List<Contact>, country: String): CallList {
    val index = callers(contacts, country)
    val zone = ZoneId.systemDefault()
    return CallList(
        groups = mapOf(
            CallFilter.ALL to group(calls, index, zone),
            CallFilter.MISSED to group(calls.filter { it.missed }, index, zone),
            CallFilter.HIDDEN to group(calls.filter { index[it.key]?.hidden == true }, index, zone),
        ),
        byKey = calls.groupBy { it.key },
    )
}

/**
 * The Calls tab: the phone's call history with names put to the numbers, hidden contacts' too (the
 * phone's own app shows only their numbers), searched by name or number with [search]. One tap calls
 * back or opens WhatsApp; tapping a row shows the call's details and every call with that number.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CallsTab(state: ContactsState, prefs: Preferences, padding: PaddingValues, search: TextFieldState) {
    val app = LocalAppState.current
    val history by app.app.calls.states.collectAsState()
    var filter by rememberSaveable { mutableStateOf(CallFilter.ALL) }
    var details by rememberSaveable { mutableStateOf<Long?>(null) }
    val country = remember(prefs.country) { app.country() }
    val list by produceState<CallList?>(null, history.calls, state.contacts, country) {
        value = withContext(Dispatchers.Default) { callList(history.calls, state.contacts, country) }
    }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val query = search.text.toString()
    val q = remember(query) { Query(query) }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        if (history.access) SearchPill(search, hint = R.string.search_calls_hint) else TabTitle(stringResource(R.string.tab_calls))
        val all = list?.groups?.get(filter)
        val groups = remember(all, q) { if (q.isEmpty) all else all?.filter { it.matches(q) } }
        when {
            !history.loaded -> Unit
            !history.access -> CallsAccess(padding)
            groups == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> {
                Filters(filter) { filter = it }
                if (groups.isEmpty()) {
                    Text(
                        when {
                            !q.isEmpty -> stringResource(R.string.calls_no_results, query.trim())
                            filter == CallFilter.MISSED -> stringResource(R.string.calls_missed_empty)
                            filter == CallFilter.HIDDEN -> stringResource(R.string.calls_hidden_empty)
                            else -> stringResource(R.string.calls_empty)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 88.dp),
                    ) {
                        var day: LocalDate? = null
                        for (g in groups) {
                            val d = dayOf(g.latest.date, zone)
                            if (d != day) {
                                day = d
                                stickyHeader(key = "day-$d", contentType = "header") { DayHeader(d, today) }
                            }
                            item(key = "call-" + g.latest.id, contentType = "call") {
                                CallRow(g, prefs, country) { details = g.latest.id }
                            }
                        }
                    }
                }
            }
        }
    }
    val shown = details?.let { id -> list?.groups?.get(CallFilter.ALL)?.firstOrNull { g -> g.calls.any { it.id == id } } }
    if (shown != null) {
        CallSheet(shown, list?.byKey?.get(shown.latest.key).orEmpty(), prefs, country) { details = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filters(filter: CallFilter, onFilter: (CallFilter) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CallFilter.entries.forEach { f ->
            val accent = when (f) {
                CallFilter.ALL -> MaterialTheme.colorScheme.primary
                CallFilter.MISSED -> Depth.Missed
                CallFilter.HIDDEN -> Depth.Hidden
            }
            FilterChip(
                selected = f == filter,
                onClick = { onFilter(f) },
                label = { Text(stringResource(f.title)) },
                leadingIcon = { Glyph(f.icon, null, Modifier.size(18.dp)) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accent.copy(alpha = 0.14f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    selectedLeadingIconColor = accent,
                ),
            )
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate) {
    val locale = LocalConfiguration.current.locales[0]
    val text = when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> if (day.year == today.year) {
            SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant()))
        } else {
            formatDay(day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), locale)
        }
    }
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** A stand-in for the avatar of a number nobody has: the phone's name for it, if it had one. */
private fun stranger(call: CallRecord) = Contact(uid = "call:" + call.key, givenName = call.cachedName)

/** Who the call was with: the contact (hidden or open), else the name the phone had, else the number. */
@Composable
private fun callerName(group: CallGroup, prefs: Preferences, country: String): String {
    val call = group.latest
    return when {
        group.contact != null -> group.contact.displayName(prefs.lastNameFirst).ifBlank { PhoneNumbers.format(call.number, country) }
        call.withheld -> stringResource(R.string.withheld_number)
        call.cachedName.isNotBlank() -> call.cachedName
        else -> PhoneNumbers.format(call.number, country)
    }
}

/** Which of the contact's numbers it was ("Mobile"); for someone not saved, the number itself under the phone's name for it. */
private fun numberLabel(contact: Contact?, call: CallRecord, country: String): String? = when {
    call.withheld -> null
    contact != null -> contact.phones.firstOrNull { CallHistory.keyOf(it.number, country) == call.key }?.let { Labels.name(it.label) }
    call.cachedName.isNotBlank() -> PhoneNumbers.format(call.number, country)
    else -> null
}

@Composable
private fun CallRow(group: CallGroup, prefs: Preferences, country: String, onClick: () -> Unit) {
    val app = LocalAppState.current
    val context = LocalContext.current
    val call = group.latest
    val contact = group.contact
    val title = callerName(group, prefs, country)
    val label = remember(group, country) { numberLabel(contact, call, country) }
    val time = remember(call.date) { DateFormat.getTimeFormat(context).format(Date(call.date)) }
    val avatar = remember(group) { contact ?: stranger(call) }
    val titleColor = if (call.missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgedAvatar(avatar, title, 44.dp, hidden = contact?.hidden == true)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (group.calls.size > 1) Text(" (${group.calls.size})", style = MaterialTheme.typography.bodyLarge, color = titleColor)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (c in group.calls.take(3)) KindIcon(c.kind, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(label, time).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!call.withheld) {
            Spacer(Modifier.width(8.dp))
            QuickButton(R.drawable.ic_call, stringResource(R.string.cd_call, title), Depth.Call, onClick = { app.actions.call(call.number) })
            Spacer(Modifier.width(8.dp))
            QuickButton(R.drawable.ic_whatsapp, stringResource(R.string.cd_whatsapp, title), Depth.WhatsApp, onClick = { app.actions.whatsApp(call.number) })
        }
    }
}

/** A call's details: who, where they're kept, one-tap actions, saving a new number, and every call with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallSheet(group: CallGroup, history: List<CallRecord>, prefs: Preferences, country: String, onDismiss: () -> Unit) {
    val app = LocalAppState.current
    val call = group.latest
    val contact = group.contact
    val title = callerName(group, prefs, country)
    val number = if (call.withheld) null else PhoneNumbers.format(call.number, country)
    val label = remember(group, country) { contact?.let { numberLabel(it, call, country) } }
    val avatar = remember(group) { contact ?: stranger(call) }
    val enabled = !call.withheld
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val glow = Depth.avatarColor(avatar.uid)
                    BadgedAvatar(
                        avatar, title, 80.dp, hidden = contact?.hidden == true,
                        modifier = Modifier.shadow(10.dp, CircleShape, ambientColor = glow, spotColor = glow),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    if (number != null && number != title) {
                        Text(
                            listOfNotNull(label, number).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    ContactStatus(contact)
                }
            }
            item(key = "actions") {
                Row(Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlossyAction(R.drawable.ic_call, stringResource(R.string.call), Depth.Call, enabled, onClick = { app.actions.call(call.number) })
                    GlossyAction(R.drawable.ic_whatsapp, stringResource(R.string.whatsapp), Depth.WhatsApp, enabled, onClick = { app.actions.whatsApp(call.number) })
                    GlossyAction(R.drawable.ic_message, stringResource(R.string.message), Depth.Message, enabled, onClick = { app.actions.message(call.number) })
                }
            }
            item(key = "buttons") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (contact != null) {
                        FilledTonalButton(onClick = {
                            onDismiss()
                            app.open(contact)
                        }, modifier = Modifier.fillMaxWidth()) {
                            Glyph(R.drawable.ic_person, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.view_contact))
                        }
                    } else if (enabled) {
                        Button(onClick = {
                            onDismiss()
                            app.nav.push(Screen.Edit(0, prefill = call.number))
                        }, modifier = Modifier.fillMaxWidth()) {
                            Glyph(R.drawable.ic_add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.create_contact))
                        }
                        OutlinedButton(onClick = {
                            onDismiss()
                            app.nav.push(Screen.Edit(0, prefill = call.number, hidden = true))
                        }, modifier = Modifier.fillMaxWidth()) {
                            Glyph(R.drawable.ic_visibility_off, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.create_hidden_contact))
                        }
                    }
                    if (enabled) {
                        TextButton(onClick = {
                            onDismiss()
                            app.actions.block(call.number)
                        }, modifier = Modifier.fillMaxWidth()) {
                            Glyph(R.drawable.ic_block, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.block_number), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item(key = "history-title") { SectionHeader(stringResource(R.string.call_history)) }
            items(history.take(MAX_HISTORY), key = { it.id }) { CallLine(it) }
        }
    }
}

/** At most this many past calls in a call's details: the phone's own app has the rest. */
private const val MAX_HISTORY = 50

/** One call in a history: what kind, when and how long ("Incoming call", "Today, 2:14 PM · 3 min 5 sec"). */
@Composable
fun CallLine(call: CallRecord, modifier: Modifier = Modifier, detail: String? = null) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(40.dp)) { KindIcon(call.kind, Modifier.size(20.dp)) }
        Column(Modifier.weight(1f)) {
            Text(stringResource(kindName(call.kind)), style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(detail, formatWhen(call.date), duration(call.duration)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun duration(seconds: Long): String? = when {
    seconds <= 0 -> null
    seconds < 60 -> stringResource(R.string.duration_seconds, seconds.toInt())
    else -> stringResource(R.string.duration_minutes, (seconds / 60).toInt(), (seconds % 60).toInt())
}

@StringRes
private fun kindName(kind: CallKind): Int = when (kind) {
    CallKind.INCOMING -> R.string.call_incoming
    CallKind.OUTGOING -> R.string.call_outgoing
    CallKind.MISSED -> R.string.call_missed
    CallKind.DECLINED -> R.string.call_declined
    CallKind.BLOCKED -> R.string.call_blocked
    CallKind.VOICEMAIL -> R.string.call_voicemail
}

@Composable
private fun KindIcon(kind: CallKind, modifier: Modifier) {
    val (icon, color) = when (kind) {
        CallKind.INCOMING -> R.drawable.ic_call_received to Depth.Incoming
        CallKind.OUTGOING -> R.drawable.ic_call_made to Depth.Call
        CallKind.MISSED, CallKind.DECLINED -> R.drawable.ic_call_missed to Depth.Missed
        CallKind.BLOCKED -> R.drawable.ic_block to Depth.Missed
        CallKind.VOICEMAIL -> R.drawable.ic_voicemail to Depth.Incoming
    }
    Glyph(icon, stringResource(kindName(kind)), modifier, tint = color)
}

/** Without access to the call history: what it's for, and the button that asks (or Settings, once Android stops asking). */
@Composable
private fun CallsAccess(padding: PaddingValues) {
    val app = LocalAppState.current
    val activity = LocalActivity.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        app.app.calls.checkAccess()
    }
    val settings = denied && activity?.shouldShowRequestPermissionRationale(CallHistory.PERMISSION) == false
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlossyMark(R.drawable.ic_call_received, Depth.Incoming)
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.calls_access_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (settings) R.string.calls_access_denied else R.string.calls_access_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (settings) {
            Button(onClick = { app.actions.open(appSettings(app.app.packageName)) }) { Text(stringResource(R.string.open_settings)) }
        } else {
            Button(onClick = { ask.launch(CallHistory.PERMISSION) }) { Text(stringResource(R.string.open_access_allow)) }
        }
    }
}
