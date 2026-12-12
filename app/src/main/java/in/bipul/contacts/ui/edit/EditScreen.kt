package `in`.bipul.contacts.ui.edit

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.PhotoChange
import `in`.bipul.contacts.data.Photos
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.Avatar
import `in`.bipul.contacts.ui.components.ConfirmDialog
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.TextInputDialog
import `in`.bipul.contacts.ui.phone.HiddenSwitch
import `in`.bipul.contacts.ui.theme.Depth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormatSymbols

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(screen: Screen.Edit, state: ContactsState) {
    val app = LocalAppState.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val original = remember(screen.id) { if (screen.id == 0L) null else state.find(screen.id) }
    if (screen.id != 0L && original == null) {
        LaunchedEffect(Unit) { app.nav.pop() }
        return
    }
    // Settings → "Save full name as first name": one name field, saved whole.
    val wholeName = remember { app.settings.current.wholeNames }
    val start = remember(screen) { original ?: blankContact(screen, wholeName) }
    val form = rememberSaveable(saver = EditState.saver) { EditState.of(start, wholeName) }
    // Numbers typed without a country code get this one (Settings, else the SIM's, else India).
    val country = remember { app.country() }
    val unchanged = remember(start) { EditState.of(start, wholeName).result(country) }
    var photo by remember { mutableStateOf<PhotoChange>(PhotoChange.Keep) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var badDates by remember { mutableStateOf(emptyList<Int>()) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val dirty = photo != PhotoChange.Keep || form.result(country) != unchanged
    val phone by app.app.phone.states.collectAsState()

    val close: () -> Unit = { if (dirty) discard = true else app.nav.pop() }
    BackHandler { close() }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            app.launch {
                val jpeg = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()?.let(Photos::prepare)
                }
                if (jpeg == null) {
                    app.say(resources.getString(R.string.picture_failed))
                } else {
                    photo = PhotoChange.Set(jpeg)
                    preview = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap()
                }
            }
        }
    }

    fun save() {
        val bad = form.invalidDates()
        badDates = bad
        if (bad.isNotEmpty()) {
            app.say(resources.getString(R.string.invalid_date))
            return
        }
        val result = form.result(country)
        if (result.isEmpty) {
            app.say(resources.getString(R.string.empty_contact))
            return
        }
        val change = photo
        app.launch {
            val saved = app.store.save(result, change)
            if (screen.id == 0L) app.nav.replace(Screen.Details(saved.id)) else app.nav.pop()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = close) { Glyph(R.drawable.ic_close, stringResource(R.string.cd_close)) } },
                title = { Text(stringResource(if (screen.id == 0L) R.string.create_contact else R.string.edit_contact)) },
                actions = {
                    Button(onClick = ::save, modifier = Modifier.padding(end = 12.dp)) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            PhotoEditor(form.contact, preview, photo, onPick = {
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, onRemove = {
                photo = PhotoChange.Remove
                preview = null
            })
            // Kept from WhatsApp and other apps, or published to the phone's address book for them.
            HiddenSwitch(form.contact.hidden, published = phone.access, onChange = { form.contact = form.contact.copy(hidden = it) })
            NameFields(form, wholeName)
            WorkFields(form)
            PhoneFields(form, country)
            EmailFields(form)
            AddressFields(form)
            DateFields(form, badDates)
            WebsiteFields(form)
            RelationFields(form)
            NotesField(form)
            LabelFields(form, state.labels)
            AddMore(form)
        }
    }
    if (discard) {
        ConfirmDialog(
            title = stringResource(R.string.discard_title),
            text = stringResource(R.string.discard_text),
            confirm = stringResource(R.string.discard),
            destructive = true,
            dismiss = stringResource(R.string.keep_editing),
            onConfirm = { app.nav.pop() },
            onDismiss = { discard = false },
        )
    }
}

/**
 * A new contact, filled in from what was searched for ("Create contact" under no results), the label
 * it's created in, and whether it's hidden. A name searched for is split into first and last name,
 * unless names are kept [wholeName].
 */
internal fun blankContact(screen: Screen.Edit, wholeName: Boolean): Contact {
    val text = screen.prefill?.trim().orEmpty()
    val isPhone = text.count(Char::isDigit) >= 3 && text.all { it.isDigit() || it in "+-() ." }
    val isEmail = '@' in text
    val words = if (isPhone || isEmail) emptyList() else text.split(Regex("\\s+")).filter { it.isNotBlank() }
    val split = !wholeName && words.size > 1
    return Contact(
        givenName = if (split) words.dropLast(1).joinToString(" ") else words.joinToString(" "),
        familyName = if (split) words.last() else "",
        phones = if (isPhone) listOf(Phone(text)) else emptyList(),
        emails = if (isEmail) listOf(Email(text)) else emptyList(),
        labels = listOfNotNull(screen.label),
        hidden = screen.hidden,
    )
}

private fun <T> List<T>.replaced(i: Int, item: T): List<T> = toMutableList().also { it[i] = item }

private fun <T> List<T>.without(i: Int): List<T> = toMutableList().also { it.removeAt(i) }

/** A form section: its icon in the left column (Google Contacts' layout), fields on the right. */
@Composable
private fun Section(icon: Int?, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 12.dp)) {
        Box(Modifier.width(52.dp).padding(top = 18.dp), contentAlignment = Alignment.TopCenter) {
            if (icon != null) Glyph(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun Field(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    singleLine: Boolean = true,
    isError: Boolean = false,
    onRemove: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 6,
        isError = isError,
        keyboardOptions = keyboard,
        // Full width, or the share of a row a weight gives it.
        modifier = Modifier.fillMaxWidth().then(modifier),
        trailingIcon = onRemove?.let { remove -> { IconButton(onClick = remove) { Glyph(R.drawable.ic_close, stringResource(R.string.cd_remove)) } } },
    )
}

/** The label of an entry ("Mobile ▾"): the standard ones, or a custom label typed in. */
@Composable
private fun LabelChooser(label: String, options: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(Labels.name(label), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
            Glyph(R.drawable.ic_expand_more, null, Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(Labels.name(option)) }, onClick = {
                    onChange(option)
                    open = false
                })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.custom_label)) }, onClick = {
                open = false
                custom = true
            })
        }
    }
    if (custom) {
        TextInputDialog(
            title = stringResource(R.string.custom_label_title),
            initial = if (Labels.isStandard(label)) "" else label,
            hint = stringResource(R.string.label_hint),
            confirm = stringResource(R.string.ok),
            onConfirm = { onChange(Labels.parse(it, label)) },
            onDismiss = { custom = false },
        )
    }
}

@Composable
private fun AddButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Glyph(R.drawable.ic_add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun PhotoEditor(contact: Contact, preview: ImageBitmap?, change: PhotoChange, onPick: () -> Unit, onRemove: () -> Unit) {
    val hasPhoto = preview != null || (change == PhotoChange.Keep && contact.photo != 0L)
    var menu by remember { mutableStateOf(false) }
    val open = { if (hasPhoto) menu = true else onPick() }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Box(
                Modifier.size(112.dp).shadow(10.dp, CircleShape).clip(CircleShape).clickable(onClick = open),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    preview != null -> Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    hasPhoto -> Avatar(contact, contact.displayName(), 112.dp)
                    else -> Box(
                        Modifier.fillMaxSize().background(Depth.gradient(MaterialTheme.colorScheme.primary)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.matchParentSize().background(Depth.gloss))
                        Glyph(R.drawable.ic_add_photo, null, Modifier.size(40.dp), tint = Color.White)
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.change_picture)) }, onClick = {
                    menu = false
                    onPick()
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.remove_picture)) }, onClick = {
                    menu = false
                    onRemove()
                })
            }
        }
        TextButton(onClick = open) { Text(stringResource(if (hasPhoto) R.string.change_picture else R.string.add_picture)) }
    }
}

@Composable
private fun NameFields(form: EditState, wholeName: Boolean) {
    val c = form.contact
    fun set(change: Contact.() -> Contact) {
        form.contact = form.contact.change()
    }
    Section(R.drawable.ic_person_outline) {
        if (wholeName) {
            Field(c.givenName, { set { copy(givenName = it) } }, stringResource(R.string.full_name))
            if (form.moreFields) {
                Field(c.phoneticGiven, { set { copy(phoneticGiven = it) } }, stringResource(R.string.phonetic_name))
                Field(c.nickname, { set { copy(nickname = it) } }, stringResource(R.string.nickname))
            }
        } else {
            if (form.moreFields) Field(c.prefix, { set { copy(prefix = it) } }, stringResource(R.string.name_prefix))
            Field(c.givenName, { set { copy(givenName = it) } }, stringResource(R.string.first_name))
            if (form.moreFields) Field(c.middleName, { set { copy(middleName = it) } }, stringResource(R.string.middle_name))
            Field(c.familyName, { set { copy(familyName = it) } }, stringResource(R.string.last_name))
            if (form.moreFields) {
                Field(c.suffix, { set { copy(suffix = it) } }, stringResource(R.string.name_suffix))
                Field(c.phoneticGiven, { set { copy(phoneticGiven = it) } }, stringResource(R.string.phonetic_first))
                Field(c.phoneticMiddle, { set { copy(phoneticMiddle = it) } }, stringResource(R.string.phonetic_middle))
                Field(c.phoneticFamily, { set { copy(phoneticFamily = it) } }, stringResource(R.string.phonetic_last))
                Field(c.nickname, { set { copy(nickname = it) } }, stringResource(R.string.nickname))
            }
        }
        TextButton(onClick = { form.moreFields = !form.moreFields }) {
            Text(stringResource(if (form.moreFields) R.string.fewer_name_fields else R.string.more_name_fields))
            Glyph(if (form.moreFields) R.drawable.ic_expand_less else R.drawable.ic_expand_more, null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun WorkFields(form: EditState) {
    val c = form.contact
    Section(R.drawable.ic_business) {
        Field(c.company, { form.contact = form.contact.copy(company = it) }, stringResource(R.string.company))
        Field(c.jobTitle, { form.contact = form.contact.copy(jobTitle = it) }, stringResource(R.string.job_title))
        if (form.moreFields || c.department.isNotEmpty()) {
            Field(c.department, { form.contact = form.contact.copy(department = it) }, stringResource(R.string.department))
        }
    }
}

private fun nextLabel(used: List<String>, order: List<String>) = order.firstOrNull { it !in used } ?: Labels.OTHER

@Composable
private fun PhoneFields(form: EditState, country: String) {
    val phones = form.contact.phones
    Section(R.drawable.ic_call) {
        phones.forEachIndexed { i, p ->
            key(i) {
                Column {
                    PhoneNumberRow(
                        number = p.number,
                        defaultRegion = country,
                        onNumber = { form.contact = form.contact.copy(phones = phones.replaced(i, p.copy(number = it))) },
                        onRemove = {
                            form.contact = form.contact.copy(phones = if (phones.size == 1) listOf(Phone("")) else phones.without(i))
                        },
                    )
                    LabelChooser(p.label, Labels.PHONE) { form.contact = form.contact.copy(phones = phones.replaced(i, p.copy(label = it))) }
                }
            }
        }
        AddButton(stringResource(R.string.add_phone)) {
            form.contact = form.contact.copy(phones = phones + Phone("", nextLabel(phones.map { it.label }, listOf(Labels.MOBILE, Labels.WORK, Labels.HOME))))
        }
    }
}

@Composable
private fun EmailFields(form: EditState) {
    val emails = form.contact.emails
    Section(R.drawable.ic_email) {
        emails.forEachIndexed { i, e ->
            Column {
                Field(
                    e.address, { form.contact = form.contact.copy(emails = emails.replaced(i, e.copy(address = it.trim()))) },
                    stringResource(R.string.email),
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email),
                    onRemove = {
                        form.contact = form.contact.copy(emails = if (emails.size == 1) listOf(Email("")) else emails.without(i))
                    },
                )
                LabelChooser(e.label, Labels.EMAIL) { form.contact = form.contact.copy(emails = emails.replaced(i, e.copy(label = it))) }
            }
        }
        AddButton(stringResource(R.string.add_email)) {
            form.contact = form.contact.copy(emails = emails + Email("", nextLabel(emails.map { it.label }, listOf(Labels.HOME, Labels.WORK))))
        }
    }
}

@Composable
private fun AddressFields(form: EditState) {
    val addresses = form.contact.addresses
    if (addresses.isEmpty()) return
    Section(R.drawable.ic_place) {
        addresses.forEachIndexed { i, a ->
            fun set(changed: Address) {
                form.contact = form.contact.copy(addresses = addresses.replaced(i, changed))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(
                    a.street, { set(a.copy(street = it)) }, stringResource(R.string.street), singleLine = false,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    onRemove = { form.contact = form.contact.copy(addresses = addresses.without(i)) },
                )
                if (a.poBox.isNotEmpty()) Field(a.poBox, { set(a.copy(poBox = it)) }, stringResource(R.string.po_box))
                if (a.neighborhood.isNotEmpty()) Field(a.neighborhood, { set(a.copy(neighborhood = it)) }, stringResource(R.string.neighborhood))
                Field(a.city, { set(a.copy(city = it)) }, stringResource(R.string.city))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(a.region, { set(a.copy(region = it)) }, stringResource(R.string.region), Modifier.weight(1f))
                    Field(
                        a.postcode, { set(a.copy(postcode = it)) }, stringResource(R.string.postcode), Modifier.weight(1f),
                        keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    )
                }
                Field(a.country, { set(a.copy(country = it)) }, stringResource(R.string.country))
                LabelChooser(a.label, Labels.ADDRESS) { set(a.copy(label = it)) }
            }
        }
        AddButton(stringResource(R.string.add_address)) {
            form.contact = form.contact.copy(addresses = addresses + Address(label = nextLabel(addresses.map { it.label }, Labels.ADDRESS)))
        }
    }
}

@Composable
private fun DateFields(form: EditState, badDates: List<Int>) {
    if (form.events.isEmpty()) return
    val months = remember { DateFormatSymbols.getInstance().months.take(12) }
    Section(R.drawable.ic_cake) {
        form.events.forEachIndexed { i, e ->
            val error = i in badDates
            Column {
                Text(
                    if (e.label == Labels.BIRTHDAY) stringResource(R.string.birthday) else stringResource(R.string.significant_date),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MonthField(e.month, months, error, Modifier.weight(1.3f)) { form.events[i] = e.copy(month = it) }
                    Field(
                        e.day, { form.events[i] = e.copy(day = it.filter(Char::isDigit).take(2)) }, stringResource(R.string.day),
                        Modifier.weight(0.8f), keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), isError = error,
                    )
                    Field(
                        e.year, { form.events[i] = e.copy(year = it.filter(Char::isDigit).take(4)) }, stringResource(R.string.year_optional),
                        Modifier.weight(1.2f), keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), isError = error,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (e.label != Labels.BIRTHDAY) LabelChooser(e.label, Labels.EVENT) { form.events[i] = e.copy(label = it) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { form.events.removeAt(i) }) { Text(stringResource(R.string.cd_remove)) }
                }
            }
        }
    }
}

@Composable
private fun MonthField(month: Int, names: List<String>, error: Boolean, modifier: Modifier, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = names.getOrNull(month - 1).orEmpty(),
            onValueChange = {},
            readOnly = true,
            isError = error,
            singleLine = true,
            label = { Text(stringResource(R.string.month), maxLines = 1) },
            trailingIcon = { Glyph(R.drawable.ic_expand_more, null) },
            modifier = Modifier.fillMaxWidth(),
        )
        // The read-only field doesn't take taps itself; this layer opens the month list.
        Box(Modifier.matchParentSize().clip(MaterialTheme.shapes.extraSmall).clickable { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            names.forEachIndexed { i, name ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    onChange(i + 1)
                    open = false
                })
            }
        }
    }
}

@Composable
private fun WebsiteFields(form: EditState) {
    val websites = form.contact.websites
    if (websites.isEmpty()) return
    Section(R.drawable.ic_link) {
        websites.forEachIndexed { i, w ->
            Column {
                Field(
                    w.url, { form.contact = form.contact.copy(websites = websites.replaced(i, w.copy(url = it.trim()))) },
                    stringResource(R.string.website), keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    onRemove = { form.contact = form.contact.copy(websites = websites.without(i)) },
                )
                LabelChooser(w.label, Labels.WEBSITE) { form.contact = form.contact.copy(websites = websites.replaced(i, w.copy(label = it))) }
            }
        }
    }
}

@Composable
private fun RelationFields(form: EditState) {
    val relations = form.contact.relations
    if (relations.isEmpty()) return
    Section(R.drawable.ic_people) {
        relations.forEachIndexed { i, r ->
            Column {
                Field(
                    r.name, { form.contact = form.contact.copy(relations = relations.replaced(i, r.copy(name = it))) },
                    stringResource(R.string.relationship),
                    onRemove = { form.contact = form.contact.copy(relations = relations.without(i)) },
                )
                LabelChooser(r.label, Labels.RELATION) { form.contact = form.contact.copy(relations = relations.replaced(i, r.copy(label = it))) }
            }
        }
    }
}

@Composable
private fun NotesField(form: EditState) {
    if (!form.notesOpen && form.contact.notes.isEmpty()) return
    Section(R.drawable.ic_notes) {
        Field(
            form.contact.notes, { form.contact = form.contact.copy(notes = it) }, stringResource(R.string.notes), singleLine = false,
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelFields(form: EditState, all: List<String>) {
    var creating by remember { mutableStateOf(false) }
    val chosen = form.contact.labels
    val shown = (all + chosen).distinctBy { it.lowercase() }
    Section(R.drawable.ic_label) {
        Text(
            stringResource(R.string.labels),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 16.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (label in shown) {
                val on = chosen.any { it.equals(label, ignoreCase = true) }
                FilterChip(
                    selected = on,
                    onClick = {
                        form.contact = form.contact.copy(
                            labels = if (on) chosen.filterNot { it.equals(label, ignoreCase = true) } else chosen + label,
                        )
                    },
                    label = { Text(label) },
                    leadingIcon = if (on) {
                        { Glyph(R.drawable.ic_check, null, Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                )
            }
            AssistChip(
                onClick = { creating = true },
                label = { Text(stringResource(R.string.new_label)) },
                leadingIcon = { Glyph(R.drawable.ic_add, null, Modifier.size(18.dp)) },
            )
        }
    }
    if (creating) {
        TextInputDialog(
            title = stringResource(R.string.new_label),
            initial = "",
            hint = stringResource(R.string.label_hint),
            confirm = stringResource(R.string.ok),
            onConfirm = { name -> if (chosen.none { it.equals(name, ignoreCase = true) }) form.contact = form.contact.copy(labels = chosen + name) },
            onDismiss = { creating = false },
        )
    }
}

/** Chips for the fields not on the form yet: address, birthday, dates, website, relationship, notes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddMore(form: EditState) {
    val c = form.contact
    Section(null) {
        Text(
            stringResource(R.string.add_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (c.addresses.isEmpty()) {
                MoreChip(R.drawable.ic_place, R.string.add_address) { form.contact = c.copy(addresses = listOf(Address())) }
            }
            if (form.events.none { it.label == Labels.BIRTHDAY }) {
                MoreChip(R.drawable.ic_cake, R.string.add_birthday) { form.events.add(0, EventDraft(label = Labels.BIRTHDAY)) }
            }
            MoreChip(R.drawable.ic_event, R.string.add_event) { form.events.add(EventDraft(label = Labels.ANNIVERSARY)) }
            MoreChip(R.drawable.ic_link, R.string.add_website) { form.contact = c.copy(websites = c.websites + Website("")) }
            MoreChip(R.drawable.ic_people, R.string.add_relation) { form.contact = c.copy(relations = c.relations + Relation("")) }
            if (!form.notesOpen && c.notes.isEmpty()) {
                MoreChip(R.drawable.ic_notes, R.string.add_notes) { form.notesOpen = true }
            }
        }
    }
}

@Composable
private fun MoreChip(icon: Int, text: Int, onClick: () -> Unit) {
    AssistChip(onClick = onClick, label = { Text(stringResource(text)) }, leadingIcon = { Glyph(icon, null, Modifier.size(18.dp)) })
}
