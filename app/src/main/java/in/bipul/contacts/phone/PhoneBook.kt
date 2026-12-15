package `in`.bipul.contacts.phone

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.content.res.Resources
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.provider.ContactsContract.CommonDataKinds.Email as EmailKind
import android.provider.ContactsContract.CommonDataKinds.Event as EventKind
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Identity
import android.provider.ContactsContract.CommonDataKinds.Im
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone as PhoneKind
import android.provider.ContactsContract.CommonDataKinds.Photo as PhotoKind
import android.provider.ContactsContract.CommonDataKinds.Relation as RelationKind
import android.provider.ContactsContract.CommonDataKinds.SipAddress
import android.provider.ContactsContract.CommonDataKinds.StructuredName as Name
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal as Postal
import android.provider.ContactsContract.CommonDataKinds.Website as WebsiteKind
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactJson
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import java.io.IOException
import java.security.MessageDigest

/** An account contacts are saved in on this phone; [PHONE] is the phone itself (no account). */
data class PhoneAccount(val type: String?, val name: String?) {
    val isGoogle: Boolean get() = type == GOOGLE

    companion object {
        const val GOOGLE = "com.google"
        val PHONE = PhoneAccount(null, null)
    }
}

/** One entry (raw contact) of a contact in the address book, as it was read: deleting it checks it hasn't changed since. */
class RawRef(val id: Long, val version: Int)

/**
 * A contact in the phone's address book that this app didn't put there: one the user saved in their
 * Google account, on the phone or a SIM before. Moving it in brings it into the app, then removes [entries].
 */
class PhoneContact(
    val id: Long,
    val lookupKey: String,
    /** Everything it holds, from every account it's in, as the app's contact (its photo's id in [Contact.photo]). */
    val contact: Contact,
    /** The user's own accounts it's saved in: a Google account, the phone… */
    val accounts: List<PhoneAccount>,
    /** Its entries in the address book, other apps' copies (WhatsApp's) included; never the app's own. */
    val entries: List<RawRef>,
    /**
     * The contact here the phone has joined it with, by the uid the app published it under: the same
     * person (another contacts app saved a detail for them as a linked entry, say). Null if none.
     */
    val joinedTo: String? = null,
)

/**
 * The phone's address book (Android's contacts provider): what WhatsApp, the phone app and every app
 * allowed to read contacts see. The app publishes its open contacts there, under an account of its own
 * ([publish]), and never its hidden ones; and it moves in the contacts the user saved there before
 * ([readOthers], then [deleteRaws] once they're safely in the app).
 */
class PhoneBook(
    private val context: Context,
    /**
     * Whether an account type holds the user's own contacts, rather than another app's copies of them:
     * Google's, those whose contacts sync sends changes up (Samsung, Exchange…) and those with no contacts
     * sync at all (the phone, a SIM). Messaging apps (WhatsApp, Telegram…) sync read-only copies.
     */
    private val usersOwn: (String) -> Boolean = usersOwnAccountTypes(),
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** The account's display setting is written once a run: every write wakes the app's own watch on the address book. */
    @Volatile private var ungroupedShown = false

    /** Whether the user allowed the app to read and change the phone's contacts. */
    fun hasAccess(): Boolean = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    // Publishing the open contacts.

    /** The app's own account, which its published contacts are saved in; added when missing (Settings → Accounts shows it). */
    fun ensureAccount(): Boolean {
        val manager = AccountManager.get(context)
        val account = Account(ACCOUNT_NAME, ACCOUNT_TYPE)
        val ok = try {
            account in manager.getAccountsByType(ACCOUNT_TYPE) || manager.addAccountExplicitly(account, null, null)
        } catch (e: SecurityException) {
            false
        }
        if (ok && !ungroupedShown) {
            showUngrouped()
            ungroupedShown = true
        }
        return ok
    }

    /**
     * Removes the app's account, and with it every contact published there: Android deletes them. Needs no
     * contacts access (the app owns the account), so it's how published contacts leave the address book
     * once the app may no longer keep them in step there.
     */
    fun removeAccount(): Boolean {
        val manager = AccountManager.get(context)
        val account = Account(ACCOUNT_NAME, ACCOUNT_TYPE)
        return try {
            (account in manager.getAccountsByType(ACCOUNT_TYPE) && manager.removeAccountExplicitly(account)).also { if (it) ungroupedShown = false }
        } catch (e: SecurityException) {
            false
        }
    }

    /** Contacts apps, the dialer and apps that only list "visible" contacts show contacts in no group of the account. */
    private fun showUngrouped() {
        val settings = ContactsContract.Settings.CONTENT_URI.asApp()
        val values = ContentValues().apply {
            put(ContactsContract.Settings.ACCOUNT_NAME, ACCOUNT_NAME)
            put(ContactsContract.Settings.ACCOUNT_TYPE, ACCOUNT_TYPE)
            put(ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
        }
        val where = "${ContactsContract.Settings.ACCOUNT_NAME} = ? AND ${ContactsContract.Settings.ACCOUNT_TYPE} = ?"
        try {
            if (resolver.update(settings, values, where, arrayOf(ACCOUNT_NAME, ACCOUNT_TYPE)) == 0) resolver.insert(settings, values)
        } catch (e: IllegalArgumentException) {
            // Shown anyway on most phones; only some contact lists hide ungrouped contacts.
        } catch (e: UnsupportedOperationException) {
            // As above.
        }
    }

    /**
     * Makes the app's contacts in the address book exactly [contacts] (the open ones): new ones added,
     * changed ones rewritten, others (hidden since, or deleted) removed, removals first: a contact hidden
     * since leaves even if adding another fails. Each is matched by its uid and rewritten only when it
     * changed. Returns how many are published. Throws when the address book can't be changed (access
     * taken back…) or refused some contacts (once the others are done).
     */
    fun publish(contacts: List<Contact>, photo: (Contact) -> ByteArray?): Int {
        val there = HashMap<String, Published>()
        val strays = ArrayList<Long>()
        query(RawContacts.CONTENT_URI, PUBLISHED_COLUMNS, "${RawContacts.ACCOUNT_TYPE} = ?", arrayOf(ACCOUNT_TYPE)) { c ->
            if (c.string(RawContacts.ACCOUNT_TYPE) != ACCOUNT_TYPE) return@query
            val id = c.long(RawContacts._ID)
            val uid = c.string(RawContacts.SOURCE_ID)
            if (c.int(RawContacts.DELETED) != 0 || uid == null || uid in there) strays += id else there[uid] = Published(id, c.string(RawContacts.SYNC1))
        }
        val wanted = LinkedHashMap<String, Contact>()
        for (c in contacts) if (c.uid.isNotEmpty() && !c.hidden && !c.inTrash) wanted.putIfAbsent(c.uid, c)
        val removals = Batch()
        for ((uid, raw) in there) if (uid !in wanted) removals.add { listOf(deleteRaw(raw.id)) }
        for (raw in strays) removals.add { listOf(deleteRaw(raw)) }
        removals.flush()
        val batch = Batch()
        val prints = wanted.mapValues { fingerprint(it.value) }
        val changed = wanted.keys.mapNotNullTo(HashSet()) { uid -> there[uid]?.takeIf { it.print != prints[uid] }?.id }
        val oldRows = rowIds(changed)
        for (c in wanted.values) {
            val print = prints.getValue(c.uid)
            val have = there[c.uid]
            if (have != null && have.print == print) continue
            val picture = photo(c)
            batch.add(picture?.size ?: 0) { first ->
                val ops = ArrayList<ContentProviderOperation>()
                if (have == null) {
                    ops += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI.asApp())
                        .withValue(RawContacts.ACCOUNT_TYPE, ACCOUNT_TYPE)
                        .withValue(RawContacts.ACCOUNT_NAME, ACCOUNT_NAME)
                        .withValue(RawContacts.SOURCE_ID, c.uid)
                        .withValue(RawContacts.SYNC1, print)
                        .withValue(RawContacts.STARRED, if (c.starred) 1 else 0)
                        .build()
                    ops.addRows(null, first, c, picture)
                } else {
                    for (row in oldRows[have.id].orEmpty()) ops += ContentProviderOperation.newDelete(ContentUris.withAppendedId(Data.CONTENT_URI, row).asApp()).build()
                    ops += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(RawContacts.CONTENT_URI, have.id).asApp())
                        .withValue(RawContacts.SYNC1, print)
                        .withValue(RawContacts.STARRED, if (c.starred) 1 else 0)
                        .build()
                    ops.addRows(have.id, first, c, picture)
                }
                ops
            }
        }
        batch.flush()
        val refused = removals.refused + batch.refused
        if (refused > 0) throw IOException("The address book refused $refused contacts")
        return wanted.size
    }

    private fun deleteRaw(id: Long) = ContentProviderOperation.newDelete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, id).asApp()).build()

    /** The data rows of raw contacts [raws], by raw contact. */
    private fun rowIds(raws: Set<Long>): Map<Long, List<Long>> {
        if (raws.isEmpty()) return emptyMap()
        val out = HashMap<Long, MutableList<Long>>()
        query(Data.CONTENT_URI, arrayOf(Data._ID, Data.RAW_CONTACT_ID), "${Data.RAW_CONTACT_ID} IN (${raws.joinToString(",")})", null) { c ->
            val raw = c.long(Data.RAW_CONTACT_ID)
            if (raw in raws) out.getOrPut(raw) { ArrayList() } += c.long(Data._ID)
        }
        return out
    }

    /**
     * Operations applied in batches small enough for the provider, in operations and in bytes (a batch
     * crosses to the contacts provider in one go, which Android caps at about 1 MB; photos are most of
     * it). Each contact's go together: its rows refer back to its entry by position in the batch, which
     * [add] passes to [build] (made again for a new batch if it didn't fit). A batch the provider refuses
     * is tried again a contact at a time, so one it can't take doesn't hold up the rest; [refused] counts those.
     */
    private inner class Batch {
        private val ops = ArrayList<ContentProviderOperation>()
        private val contacts = ArrayList<(Int) -> List<ContentProviderOperation>>()
        private var bytes = 0
        var refused = 0
            private set

        fun add(size: Int = 0, build: (first: Int) -> List<ContentProviderOperation>) {
            var contact = build(ops.size)
            val weight = size + OP_BYTES * contact.size
            if (ops.isNotEmpty() && (ops.size + contact.size > BATCH || bytes + weight > MAX_BYTES)) {
                flush()
                contact = build(0)
            }
            ops += contact
            contacts += build
            bytes += weight
        }

        fun flush() {
            if (ops.isEmpty()) return
            if (!apply(ops)) {
                for (build in contacts) if (!apply(build(0))) refused++
            }
            ops.clear()
            contacts.clear()
            bytes = 0
        }

        private fun apply(list: List<ContentProviderOperation>): Boolean = try {
            resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(list))
            true
        } catch (e: RemoteException) {
            // TransactionTooLargeException among them.
            false
        } catch (e: OperationApplicationException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    // Moving in the contacts saved there before.

    /**
     * How many contacts the user saved in the address book themselves (not the app's own): exactly those
     * [readOthers] reads, so the count is what moving them in moves (one that could never be moved
     * would keep asking to be, for good).
     */
    fun countOthers(country: String): Int = readOthers(country).size

    /**
     * The contacts the user saved in the address book themselves (in their Google account, on the phone,
     * a SIM), with every detail of every account each is in: nothing is lost when they're moved in.
     * Details the app has no field for go to the notes. One with nothing the app keeps (only a photo)
     * isn't among them: it would come to nothing here, so it stays where it is.
     */
    fun readOthers(country: String): List<PhoneContact> {
        val published = HashMap<Long, String>()
        val entries = otherEntries(published)
        if (entries.isEmpty()) return emptyList()
        val raws = entries.values.flatten().mapTo(HashSet()) { it.id }
        val groups = userGroups()
        val rows = HashMap<Long, MutableList<Row>>()
        queryIn(Data.CONTENT_URI, DATA_COLUMNS, Data.RAW_CONTACT_ID, raws) { c ->
            val row = Row(c)
            rows.getOrPut(c.long(Data.CONTACT_ID)) { ArrayList() } += row
        }
        // Details only the user's own entries hold are kept; other apps' (WhatsApp's) extras aren't theirs.
        val own = entries.values.flatten().filter { isUsersOwn(it.account) }.mapTo(HashSet()) { it.id }
        val out = ArrayList<PhoneContact>()
        queryIn(Contacts.CONTENT_URI, CONTACT_COLUMNS, Contacts._ID, entries.keys) { c ->
            val id = c.long(Contacts._ID)
            val mine = entries[id] ?: return@queryIn
            val lookup = c.string(Contacts.LOOKUP_KEY) ?: return@queryIn
            val contact = toContact(rows[id].orEmpty(), own, c.long(Contacts.NAME_RAW_CONTACT_ID), c.int(Contacts.STARRED) != 0, c.long(Contacts.PHOTO_ID), groups, country)
            if (contact.cleaned().isEmpty) return@queryIn
            out += PhoneContact(id, lookup, contact, mine.map { it.account }.filter(::isUsersOwn).distinct(), mine.map { RawRef(it.id, it.version) }, published[id])
        }
        return out
    }

    /**
     * What earlier versions put in the notes of contacts here from other apps' copies of them. Android
     * hid most apps' contact syncs from the app, so their copies (Telegram's, Meet's…) looked like the
     * user's own and were moved in, their own kinds of details (a Telegram user id) going to the notes.
     * The lines that made, from the copies there are now, by the uid of the published contact each copy
     * is joined to: to take them back out.
     */
    fun otherAppsNotes(): Map<String, Set<String>> {
        val uids = HashMap<Long, String>()
        val copies = HashMap<Long, Long>()
        query(RawContacts.CONTENT_URI, COPY_COLUMNS) { c ->
            if (c.int(RawContacts.DELETED) != 0) return@query
            val type = c.string(RawContacts.ACCOUNT_TYPE)
            val contact = c.long(RawContacts.CONTACT_ID)
            if (type == ACCOUNT_TYPE) {
                c.string(RawContacts.SOURCE_ID)?.let { uids[contact] = it }
            } else if (!isUsersOwn(PhoneAccount(type, c.string(RawContacts.ACCOUNT_NAME)))) {
                copies[c.long(RawContacts._ID)] = contact
            }
        }
        val joined = copies.filterValues { it in uids }
        if (joined.isEmpty()) return emptyMap()
        val out = HashMap<String, MutableSet<String>>()
        queryIn(Data.CONTENT_URI, DATA_COLUMNS, Data.RAW_CONTACT_ID, joined.keys) { c ->
            val row = Row(c)
            if (row.mime in KEPT_KINDS || row.mime in SKIPPED_KINDS) return@queryIn
            val uid = joined[row.rawId]?.let(uids::get) ?: return@queryIn
            extra(row)?.let { out.getOrPut(uid) { HashSet() } += it }
        }
        return out
    }

    /** What apps call their accounts (Google, Outlook…), by account type. The phone's own storage and SIMs have none. */
    fun accountLabels(): Map<String, String> {
        val out = HashMap<String, String>()
        for (d in AccountManager.get(context).authenticatorTypes) {
            val label = try {
                context.packageManager.getResourcesForApplication(d.packageName).getString(d.labelId)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            } catch (e: Resources.NotFoundException) {
                null
            }
            if (!label.isNullOrBlank()) out[d.type] = label
        }
        return out
    }

    /** Whether the app has published contacts in the address book. */
    fun hasPublished(): Boolean {
        var found = false
        query(RawContacts.CONTENT_URI, PUBLISHED_COLUMNS, "${RawContacts.ACCOUNT_TYPE} = ?", arrayOf(ACCOUNT_TYPE)) { c ->
            if (c.string(RawContacts.ACCOUNT_TYPE) == ACCOUNT_TYPE && c.int(RawContacts.DELETED) == 0 && c.string(RawContacts.SOURCE_ID) != null) found = true
        }
        return found
    }

    /**
     * The contacts the app published, read back as they're there (with their uids, photos and stars, but
     * no labels, which aren't published): to rebuild the app's own list if it was lost (storage cleared)
     * while they stayed.
     */
    fun readPublished(country: String): List<Pair<Contact, ByteArray?>> {
        val raws = HashMap<Long, Pair<String, Boolean>>()
        val uids = HashSet<String>()
        query(RawContacts.CONTENT_URI, PUBLISHED_COLUMNS, "${RawContacts.ACCOUNT_TYPE} = ?", arrayOf(ACCOUNT_TYPE)) { c ->
            if (c.string(RawContacts.ACCOUNT_TYPE) != ACCOUNT_TYPE || c.int(RawContacts.DELETED) != 0) return@query
            val uid = c.string(RawContacts.SOURCE_ID) ?: return@query
            if (uids.add(uid)) raws[c.long(RawContacts._ID)] = uid to (c.int(RawContacts.STARRED) != 0)
        }
        if (raws.isEmpty()) return emptyList()
        val rows = HashMap<Long, MutableList<Row>>()
        query(Data.CONTENT_URI, DATA_COLUMNS, "${Data.RAW_CONTACT_ID} IN (${raws.keys.joinToString(",")})", null) { c ->
            val row = Row(c)
            if (row.rawId in raws) rows.getOrPut(row.rawId) { ArrayList() } += row
        }
        return raws.map { (raw, published) ->
            val contact = toContact(rows[raw].orEmpty(), raws.keys, raw, published.second, 0, emptyMap(), country)
            contact.copy(uid = published.first) to rawPhoto(raw)
        }
    }

    /** Raw contact [raw]'s photo, as big as it was saved, else the small one. */
    private fun rawPhoto(raw: Long): ByteArray? {
        val uri = ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw)
        try {
            resolver.openAssetFileDescriptor(Uri.withAppendedPath(uri, RawContacts.DisplayPhoto.CONTENT_DIRECTORY), "r")?.use { fd ->
                return fd.createInputStream().use { it.readBytes() }
            }
        } catch (e: IOException) {
            // No large photo: the small one below.
        } catch (e: IllegalArgumentException) {
            // As above.
        } catch (e: UnsupportedOperationException) {
            // As above.
        }
        var small: ByteArray? = null
        query(Data.CONTENT_URI, arrayOf(Data.RAW_CONTACT_ID, Data.MIMETYPE, PhotoKind.PHOTO), "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?", arrayOf(raw.toString(), PhotoKind.CONTENT_ITEM_TYPE)) { c ->
            if (c.long(Data.RAW_CONTACT_ID) == raw && c.string(Data.MIMETYPE) == PhotoKind.CONTENT_ITEM_TYPE) {
                val i = c.getColumnIndex(PhotoKind.PHOTO)
                if (i >= 0 && !c.isNull(i)) small = c.getBlob(i)
            }
        }
        return small
    }

    /**
     * The address book's entries other than the app's own, by contact, for contacts the user saved there
     * themselves. [published] gets the uid each contact holding one of the app's own entries has it under.
     */
    private fun otherEntries(published: MutableMap<Long, String>): Map<Long, List<Entry>> {
        val byContact = HashMap<Long, MutableList<Entry>>()
        query(RawContacts.CONTENT_URI, ENTRY_COLUMNS) { c ->
            if (c.int(RawContacts.DELETED) != 0) return@query
            val account = PhoneAccount(c.string(RawContacts.ACCOUNT_TYPE), c.string(RawContacts.ACCOUNT_NAME))
            if (account.type == ACCOUNT_TYPE) {
                c.string(RawContacts.SOURCE_ID)?.let { published[c.long(RawContacts.CONTACT_ID)] = it }
                return@query
            }
            byContact.getOrPut(c.long(RawContacts.CONTACT_ID)) { ArrayList() } += Entry(c.long(RawContacts._ID), account, c.int(RawContacts.VERSION))
        }
        // Only other apps' copies left (of a contact moved in already): nothing of the user's to move.
        return byContact.filterValues { list -> list.any { isUsersOwn(it.account) } }
    }

    private fun isUsersOwn(a: PhoneAccount) = a.type == null || a.isGoogle || usersOwn(a.type)

    /** Contact [id]'s photo: [large] as big as it was saved, else the small one lists show. Null without one. */
    fun photo(id: Long, large: Boolean): ByteArray? {
        val contact = ContentUris.withAppendedId(Contacts.CONTENT_URI, id)
        if (large) {
            try {
                resolver.openAssetFileDescriptor(Uri.withAppendedPath(contact, Contacts.Photo.DISPLAY_PHOTO), "r")?.use { fd ->
                    return fd.createInputStream().use { it.readBytes() }
                }
            } catch (e: IOException) {
                // No large photo: the small one below.
            } catch (e: SecurityException) {
                // Access taken back: the small one below fails too.
            } catch (e: IllegalArgumentException) {
                // Not a photo this phone keeps large.
            } catch (e: UnsupportedOperationException) {
                // Not a photo this phone keeps large.
            }
        }
        return try {
            resolver.query(Uri.withAppendedPath(contact, Contacts.Photo.CONTENT_DIRECTORY), arrayOf(PhotoKind.PHOTO), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getBlob(0) else null
            }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * Deletes [entries] from the address book (and so from their accounts, on every device), each only if
     * it's as it was read: one changed since (a sync brought an edit) stays, to be moved in again. Returns
     * how many were.
     */
    fun deleteRaws(entries: Collection<RawRef>): Int {
        var deleted = 0
        for (chunk in entries.distinctBy { it.id }.chunked(BATCH)) {
            val ops = chunk.mapTo(ArrayList()) {
                ContentProviderOperation.newDelete(RawContacts.CONTENT_URI)
                    .withSelection("${RawContacts._ID} = ? AND ${RawContacts.VERSION} = ?", arrayOf(it.id.toString(), it.version.toString()))
                    .build()
            }
            deleted += try {
                resolver.applyBatch(ContactsContract.AUTHORITY, ops).sumOf { it.count ?: 0 }
            } catch (e: RemoteException) {
                0
            } catch (e: OperationApplicationException) {
                0
            } catch (e: IllegalArgumentException) {
                0
            }
        }
        return deleted
    }

    /** The groups people make (labels), by id: Android's own ("My Contacts", "Starred in Android") left out. */
    private fun userGroups(): Map<Long, String> {
        val out = HashMap<Long, String>()
        query(Groups.CONTENT_URI, arrayOf(Groups._ID, Groups.TITLE, Groups.SYSTEM_ID, Groups.DELETED)) { c ->
            if (c.int(Groups.DELETED) != 0 || c.string(Groups.SYSTEM_ID) != null) return@query
            c.string(Groups.TITLE)?.takeIf { it.isNotBlank() }?.let { out[c.long(Groups._ID)] = it.trim() }
        }
        return out
    }

    /**
     * A contact as the app keeps it, from its rows in the address book (from one account or several). One
     * of each number, email…; where the accounts disagree on single things (name, work, nickname), the
     * others are kept in the notes, as are details the app has no field for (chat handles: Im and
     * SipAddress are deprecated, but contacts saved years ago still have them).
     */
    @Suppress("DEPRECATION")
    private fun toContact(rows: List<Row>, own: Set<Long>, nameRawId: Long, starred: Boolean, photoId: Long, groups: Map<Long, String>, country: String): Contact {
        val names = rows.filter { it.mime == Name.CONTENT_ITEM_TYPE && NAME_PARTS.any { p -> it[p] != null } }
        val name = names.firstOrNull { it.rawId == nameRawId } ?: names.firstOrNull()
        val split = name != null && NAME_PARTS.drop(1).any { name[it] != null }
        val phones = LinkedHashMap<String, Phone>()
        val emails = LinkedHashMap<String, Email>()
        val addresses = LinkedHashMap<String, Address>()
        val websites = LinkedHashMap<String, Website>()
        val events = LinkedHashSet<Event>()
        val relations = LinkedHashSet<Relation>()
        val notes = LinkedHashSet<String>()
        val labels = LinkedHashSet<String>()
        val nicknames = LinkedHashSet<String>()
        val jobs = LinkedHashSet<List<String>>()
        for (r in rows) {
            when (r.mime) {
                PhoneKind.CONTENT_ITEM_TYPE -> r[PhoneKind.NUMBER]?.let { n ->
                    // Messaging apps repeat the numbers they know: each number once, the default one marked.
                    val key = PhoneNumbers.fullKey(n, country) ?: n
                    val known = phones[key]
                    if (known == null) {
                        phones[key] = Phone(n, label(PHONE_TYPES, r.int(PhoneKind.TYPE), r[PhoneKind.LABEL], Labels.MOBILE), r.superPrimary)
                    } else if (r.superPrimary && !known.primary) {
                        phones[key] = known.copy(primary = true)
                    }
                }
                EmailKind.CONTENT_ITEM_TYPE -> r[EmailKind.ADDRESS]?.let { a ->
                    val known = emails[a.lowercase()]
                    if (known == null) {
                        emails[a.lowercase()] = Email(a, label(EMAIL_TYPES, r.int(EmailKind.TYPE), r[EmailKind.LABEL], Labels.HOME), r.superPrimary)
                    } else if (r.superPrimary && !known.primary) {
                        emails[a.lowercase()] = known.copy(primary = true)
                    }
                }
                Postal.CONTENT_ITEM_TYPE -> {
                    var a = Address(
                        street = r[Postal.STREET].orEmpty(), poBox = r[Postal.POBOX].orEmpty(), neighborhood = r[Postal.NEIGHBORHOOD].orEmpty(),
                        city = r[Postal.CITY].orEmpty(), region = r[Postal.REGION].orEmpty(), postcode = r[Postal.POSTCODE].orEmpty(),
                        country = r[Postal.COUNTRY].orEmpty(), label = label(ADDRESS_TYPES, r.int(Postal.TYPE), r[Postal.LABEL], Labels.HOME),
                    )
                    if (a.isBlank) a = a.copy(street = r[Postal.FORMATTED_ADDRESS].orEmpty())
                    if (!a.isBlank) addresses.putIfAbsent(a.formatted().lowercase(), a)
                }
                WebsiteKind.CONTENT_ITEM_TYPE -> r[WebsiteKind.URL]?.let { u ->
                    websites.putIfAbsent(u.lowercase(), Website(u, label(WEBSITE_TYPES, r.int(WebsiteKind.TYPE), r[WebsiteKind.LABEL], Labels.HOMEPAGE)))
                }
                EventKind.CONTENT_ITEM_TYPE -> r[EventKind.START_DATE]?.let { d ->
                    val label = label(EVENT_TYPES, r.int(EventKind.TYPE), r[EventKind.LABEL], Labels.OTHER)
                    // A date in a form the app doesn't read is kept in the notes rather than lost.
                    val date = PartialDate.parseIso(d)
                    if (date != null) events += Event(date, label) else notes += Labels.name(label) + ": " + d
                }
                RelationKind.CONTENT_ITEM_TYPE -> r[RelationKind.NAME]?.let { n ->
                    relations += Relation(n, label(RELATION_TYPES, r.int(RelationKind.TYPE), r[RelationKind.LABEL], Labels.RELATIVE))
                }
                Organization.CONTENT_ITEM_TYPE -> listOf(r[Organization.COMPANY], r[Organization.TITLE], r[Organization.DEPARTMENT])
                    .map { it.orEmpty() }.takeIf { job -> job.any { it.isNotEmpty() } }?.let { jobs += it }
                Nickname.CONTENT_ITEM_TYPE -> r[Nickname.NAME]?.let { nicknames += it }
                Note.CONTENT_ITEM_TYPE -> r[Note.NOTE]?.let { notes += it }
                GroupMembership.CONTENT_ITEM_TYPE -> r[GroupMembership.GROUP_ROW_ID]?.toLongOrNull()?.let(groups::get)?.let { labels += it }
                Im.CONTENT_ITEM_TYPE -> r[Data.DATA1]?.let { handle -> notes += (r[Data.DATA6] ?: "IM") + ": " + handle }
                SipAddress.CONTENT_ITEM_TYPE -> r[SipAddress.SIP_ADDRESS]?.let { notes += "SIP: $it" }
                // Names are read above; Android's own bookkeeping, and the photo, which comes separately.
                Name.CONTENT_ITEM_TYPE, in SKIPPED_KINDS -> Unit
                // A kind the app doesn't know (Google's custom fields, a phone maker's extras), in the user's own entries.
                else -> if (r.rawId in own) extra(r)?.let { notes += it }
            }
        }
        val job = jobs.firstOrNull() ?: listOf("", "", "")
        jobs.drop(1).forEach { other -> notes += "Work: " + listOf(other[1], other[0], other[2]).filter { it.isNotEmpty() }.joinToString(", ") }
        nicknames.drop(1).forEach { notes += "Nickname: $it" }
        val contact = Contact(
            prefix = name?.get(Name.PREFIX).orEmpty(),
            givenName = (if (split) name?.get(Name.GIVEN_NAME) else name?.get(Name.DISPLAY_NAME)).orEmpty(),
            middleName = name?.get(Name.MIDDLE_NAME).orEmpty(),
            familyName = name?.get(Name.FAMILY_NAME).orEmpty(),
            suffix = name?.get(Name.SUFFIX).orEmpty(),
            phoneticGiven = name?.get(Name.PHONETIC_GIVEN_NAME).orEmpty(),
            phoneticMiddle = name?.get(Name.PHONETIC_MIDDLE_NAME).orEmpty(),
            phoneticFamily = name?.get(Name.PHONETIC_FAMILY_NAME).orEmpty(),
            nickname = nicknames.firstOrNull().orEmpty(),
            company = job[0],
            jobTitle = job[1],
            department = job[2],
            phones = phones.values.toList(),
            emails = emails.values.toList(),
            addresses = addresses.values.toList(),
            websites = websites.values.toList(),
            events = events.toList(),
            relations = relations.toList(),
            labels = labels.toList(),
            starred = starred,
            photo = photoId,
        )
        // Saved under another name in another account: that name's kept too.
        val shown = contact.fullName
        val otherNames = names.filter { it !== name }.mapNotNull { n ->
            (n[Name.DISPLAY_NAME] ?: NAME_PARTS.drop(1).mapNotNull { n[it] }.joinToString(" ")).trim().takeIf { it.isNotEmpty() && !it.equals(shown, ignoreCase = true) }
        }.distinct()
        otherNames.forEach { notes += "Also saved as: $it" }
        return contact.copy(notes = notes.joinToString("\n\n")).cleaned()
    }

    /** Adds [c]'s details (and [photo]) as rows of raw contact [raw], or (null) of the one inserted at position [first] of the batch. */
    private fun ArrayList<ContentProviderOperation>.addRows(raw: Long?, first: Int, c: Contact, photo: ByteArray?) {
        fun add(mime: String, vararg values: Pair<String, Any?>) {
            val op = ContentProviderOperation.newInsert(Data.CONTENT_URI.asApp()).withValue(Data.MIMETYPE, mime)
            if (raw == null) op.withValueBackReference(Data.RAW_CONTACT_ID, first) else op.withValue(Data.RAW_CONTACT_ID, raw)
            for ((key, value) in values) if (value != null && value != "") op.withValue(key, value)
            this += op.build()
        }
        val phonetic = listOf(c.phoneticGiven, c.phoneticMiddle, c.phoneticFamily).any { it.isNotBlank() }
        if (c.hasName || phonetic) {
            add(
                Name.CONTENT_ITEM_TYPE, Name.PREFIX to c.prefix, Name.GIVEN_NAME to c.givenName, Name.MIDDLE_NAME to c.middleName,
                Name.FAMILY_NAME to c.familyName, Name.SUFFIX to c.suffix, Name.PHONETIC_GIVEN_NAME to c.phoneticGiven,
                Name.PHONETIC_MIDDLE_NAME to c.phoneticMiddle, Name.PHONETIC_FAMILY_NAME to c.phoneticFamily,
            )
        }
        if (c.nickname.isNotBlank()) add(Nickname.CONTENT_ITEM_TYPE, Nickname.NAME to c.nickname)
        if (listOf(c.company, c.jobTitle, c.department).any { it.isNotBlank() }) {
            add(
                Organization.CONTENT_ITEM_TYPE, Organization.COMPANY to c.company, Organization.TITLE to c.jobTitle,
                Organization.DEPARTMENT to c.department, Organization.TYPE to Organization.TYPE_WORK,
            )
        }
        for (p in c.phones) {
            val (type, label) = type(PHONE_TYPES, p.label)
            val primary = if (p.primary) 1 else null
            add(PhoneKind.CONTENT_ITEM_TYPE, PhoneKind.NUMBER to p.number, PhoneKind.TYPE to type, PhoneKind.LABEL to label, Data.IS_PRIMARY to primary, Data.IS_SUPER_PRIMARY to primary)
        }
        for (e in c.emails) {
            val (type, label) = type(EMAIL_TYPES, e.label)
            val primary = if (e.primary) 1 else null
            add(EmailKind.CONTENT_ITEM_TYPE, EmailKind.ADDRESS to e.address, EmailKind.TYPE to type, EmailKind.LABEL to label, Data.IS_PRIMARY to primary, Data.IS_SUPER_PRIMARY to primary)
        }
        for (a in c.addresses) {
            val (type, label) = type(ADDRESS_TYPES, a.label)
            add(
                Postal.CONTENT_ITEM_TYPE, Postal.STREET to a.street, Postal.POBOX to a.poBox, Postal.NEIGHBORHOOD to a.neighborhood,
                Postal.CITY to a.city, Postal.REGION to a.region, Postal.POSTCODE to a.postcode, Postal.COUNTRY to a.country,
                Postal.TYPE to type, Postal.LABEL to label,
            )
        }
        for (w in c.websites) {
            val (type, label) = type(WEBSITE_TYPES, w.label)
            add(WebsiteKind.CONTENT_ITEM_TYPE, WebsiteKind.URL to w.url, WebsiteKind.TYPE to type, WebsiteKind.LABEL to label)
        }
        for (e in c.events) {
            val (type, label) = type(EVENT_TYPES, e.label)
            add(EventKind.CONTENT_ITEM_TYPE, EventKind.START_DATE to e.date.iso(), EventKind.TYPE to type, EventKind.LABEL to label)
        }
        for (r in c.relations) {
            val (type, label) = type(RELATION_TYPES, r.label)
            add(RelationKind.CONTENT_ITEM_TYPE, RelationKind.NAME to r.name, RelationKind.TYPE to type, RelationKind.LABEL to label)
        }
        if (c.notes.isNotBlank()) add(Note.CONTENT_ITEM_TYPE, Note.NOTE to c.notes)
        if (photo != null) add(PhotoKind.CONTENT_ITEM_TYPE, PhotoKind.PHOTO to photo)
    }

    private inline fun query(uri: Uri, projection: Array<String>, selection: String? = null, args: Array<String>? = null, each: (Cursor) -> Unit) {
        resolver.query(uri, projection, selection, args, null)?.use { c -> while (c.moveToNext()) each(c) }
    }

    /** [query] for the rows whose [column] is one of [ids], a slice of them at a time (a query's length is limited). */
    private inline fun queryIn(uri: Uri, projection: Array<String>, column: String, ids: Collection<Long>, each: (Cursor) -> Unit) {
        for (slice in ids.distinct().chunked(BATCH)) {
            val wanted = slice.toHashSet()
            query(uri, projection, "$column IN (${slice.joinToString(",")})") { c -> if (c.long(column) in wanted) each(c) }
        }
    }

    /**
     * A detail of a kind the app has no field for, as a line of the notes: a Google custom field as
     * "Label: value", Google's other kinds named ("File as: …", "Hobby: …"), anything else as it is.
     */
    private fun extra(r: Row): String? {
        if (r.mime == GOOGLE_CUSTOM_FIELD) return r[Data.DATA2]?.let { value -> listOfNotNull(r[Data.DATA1], value).joinToString(": ") }
        // The main value is DATA1 by Android's convention; the rest, if that's empty.
        val value = r[Data.DATA1] ?: r.values().joinToString(" · ").ifEmpty { return null }
        if (!r.mime.startsWith(GOOGLE_KINDS)) return value
        val kind = r.mime.removePrefix(GOOGLE_KINDS).removePrefix("contact_").replace('_', ' ').replaceFirstChar(Char::uppercaseChar)
        return "$kind: $value"
    }

    /** One detail (a number, an email…) of a contact, as the provider keeps it: its kind and up to ten values. */
    private class Row(c: Cursor) {
        val rawId = c.long(Data.RAW_CONTACT_ID)
        val mime = c.string(Data.MIMETYPE).orEmpty()
        val superPrimary = c.int(Data.IS_SUPER_PRIMARY) != 0
        private val values = Array(DATA.size) { c.string(DATA[it]) }

        operator fun get(column: String): String? = values.getOrNull(DATA.indexOf(column))?.trim()?.takeIf { it.isNotEmpty() }

        fun int(column: String): Int? = get(column)?.toIntOrNull()

        /** What it holds, as text. */
        fun values(): List<String> = values.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
    }

    private class Entry(val id: Long, val account: PhoneAccount, val version: Int)

    private class Published(val id: Long, val print: String?)

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)

        /** The app's own account in the address book (also in res/xml/authenticator.xml). */
        const val ACCOUNT_TYPE = "in.bipul.contacts"
        const val ACCOUNT_NAME = "Private Contacts"

        /**
         * Operations per batch: the contacts provider allows 500 between yield points. Batches have none, so
         * each is all or nothing (Android may commit part of one at a yield), and a refused one can be tried again.
         */
        private const val BATCH = 400

        /** Bytes per batch, well under Android's 1 MB for one call to another process. */
        private const val MAX_BYTES = 300_000

        /** About what an operation without a photo takes. */
        private const val OP_BYTES = 400

        /** Kinds of details Google Contacts syncs that Android has none for (File as, Hobby…). */
        private const val GOOGLE_KINDS = "vnd.com.google.cursor.item/"

        /** Google Contacts' custom fields: a label and a value. */
        private const val GOOGLE_CUSTOM_FIELD = "${GOOGLE_KINDS}contact_user_defined_field"

        /** Bumped when contacts are published differently, so every one is written again. */
        private const val FORMAT = 1

        private val DATA = arrayOf(Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4, Data.DATA5, Data.DATA6, Data.DATA7, Data.DATA8, Data.DATA9, Data.DATA10)
        private val DATA_COLUMNS = arrayOf(Data.CONTACT_ID, Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.IS_SUPER_PRIMARY) + DATA

        /** Kinds of details the app keeps, from any entry of a contact. */
        private val KEPT_KINDS = setOf(
            Name.CONTENT_ITEM_TYPE, PhoneKind.CONTENT_ITEM_TYPE, EmailKind.CONTENT_ITEM_TYPE,
            Postal.CONTENT_ITEM_TYPE, WebsiteKind.CONTENT_ITEM_TYPE, EventKind.CONTENT_ITEM_TYPE,
            RelationKind.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE, Nickname.CONTENT_ITEM_TYPE,
            Organization.CONTENT_ITEM_TYPE, Im.CONTENT_ITEM_TYPE, SipAddress.CONTENT_ITEM_TYPE,
        )

        /** Kinds that are no detail of the contact's to keep: Android's bookkeeping, labels, the photo (it comes separately). */
        private val SKIPPED_KINDS = setOf(Identity.CONTENT_ITEM_TYPE, PhotoKind.CONTENT_ITEM_TYPE, GroupMembership.CONTENT_ITEM_TYPE)
        private val CONTACT_COLUMNS = arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.PHOTO_ID, Contacts.STARRED, Contacts.NAME_RAW_CONTACT_ID)
        private val ENTRY_COLUMNS = arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts.DELETED, RawContacts.VERSION, RawContacts.SOURCE_ID)
        private val PUBLISHED_COLUMNS = arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.SOURCE_ID, RawContacts.SYNC1, RawContacts.DELETED, RawContacts.STARRED)
        private val COPY_COLUMNS = arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts.DELETED, RawContacts.SOURCE_ID)
        private val NAME_PARTS = listOf(Name.DISPLAY_NAME, Name.PREFIX, Name.GIVEN_NAME, Name.MIDDLE_NAME, Name.FAMILY_NAME, Name.SUFFIX)

        private val PHONE_TYPES = mapOf(
            PhoneKind.TYPE_MOBILE to Labels.MOBILE, PhoneKind.TYPE_HOME to Labels.HOME, PhoneKind.TYPE_WORK to Labels.WORK,
            PhoneKind.TYPE_MAIN to Labels.MAIN, PhoneKind.TYPE_FAX_WORK to Labels.WORK_FAX, PhoneKind.TYPE_FAX_HOME to Labels.HOME_FAX,
            PhoneKind.TYPE_PAGER to Labels.PAGER, PhoneKind.TYPE_OTHER to Labels.OTHER,
            // Android's other kinds of number, named as Google Contacts names them.
            PhoneKind.TYPE_WORK_MOBILE to "Work mobile", PhoneKind.TYPE_WORK_PAGER to "Work pager", PhoneKind.TYPE_CALLBACK to "Callback",
            PhoneKind.TYPE_CAR to "Car", PhoneKind.TYPE_COMPANY_MAIN to "Company main", PhoneKind.TYPE_ISDN to "ISDN",
            PhoneKind.TYPE_OTHER_FAX to "Other fax", PhoneKind.TYPE_RADIO to "Radio", PhoneKind.TYPE_TELEX to "Telex",
            PhoneKind.TYPE_TTY_TDD to "TTY/TDD", PhoneKind.TYPE_ASSISTANT to "Assistant", PhoneKind.TYPE_MMS to "MMS",
        )
        private val EMAIL_TYPES = mapOf(
            EmailKind.TYPE_HOME to Labels.HOME, EmailKind.TYPE_WORK to Labels.WORK, EmailKind.TYPE_OTHER to Labels.OTHER, EmailKind.TYPE_MOBILE to Labels.MOBILE,
        )
        private val ADDRESS_TYPES = mapOf(Postal.TYPE_HOME to Labels.HOME, Postal.TYPE_WORK to Labels.WORK, Postal.TYPE_OTHER to Labels.OTHER)
        private val WEBSITE_TYPES = mapOf(
            WebsiteKind.TYPE_HOMEPAGE to Labels.HOMEPAGE, WebsiteKind.TYPE_BLOG to Labels.BLOG, WebsiteKind.TYPE_PROFILE to Labels.PROFILE,
            WebsiteKind.TYPE_HOME to Labels.HOME, WebsiteKind.TYPE_WORK to Labels.WORK, WebsiteKind.TYPE_FTP to "FTP", WebsiteKind.TYPE_OTHER to Labels.OTHER,
        )
        private val EVENT_TYPES = mapOf(EventKind.TYPE_BIRTHDAY to Labels.BIRTHDAY, EventKind.TYPE_ANNIVERSARY to Labels.ANNIVERSARY, EventKind.TYPE_OTHER to Labels.OTHER)
        private val RELATION_TYPES = mapOf(
            RelationKind.TYPE_ASSISTANT to Labels.ASSISTANT, RelationKind.TYPE_BROTHER to Labels.BROTHER, RelationKind.TYPE_CHILD to Labels.CHILD,
            RelationKind.TYPE_DOMESTIC_PARTNER to Labels.DOMESTIC_PARTNER, RelationKind.TYPE_FATHER to Labels.FATHER, RelationKind.TYPE_FRIEND to Labels.FRIEND,
            RelationKind.TYPE_MANAGER to Labels.MANAGER, RelationKind.TYPE_MOTHER to Labels.MOTHER, RelationKind.TYPE_PARENT to Labels.PARENT,
            RelationKind.TYPE_PARTNER to Labels.PARTNER, RelationKind.TYPE_REFERRED_BY to Labels.REFERRED_BY, RelationKind.TYPE_RELATIVE to Labels.RELATIVE,
            RelationKind.TYPE_SISTER to Labels.SISTER, RelationKind.TYPE_SPOUSE to Labels.SPOUSE,
        )

        /** A type and custom label as the app names them: Android's own types by key, custom ones as typed. */
        private fun label(types: Map<Int, String>, type: Int?, custom: String?, fallback: String): String =
            type?.let(types::get) ?: Labels.parse(custom, fallback)

        /** The reverse: Android's type for a label, else a custom type with the label's name. */
        private fun type(types: Map<Int, String>, label: String): Pair<Int, String?> =
            types.entries.firstOrNull { it.value.equals(label, ignoreCase = true) }?.let { it.key to null }
                ?: (CommonDataKinds.BaseTypes.TYPE_CUSTOM to Labels.name(label))

        /** As the app's own account changes it: no "changed" flag left for a sync, and deletions done at once. */
        private fun Uri.asApp(): Uri = buildUpon()
            .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(RawContacts.ACCOUNT_NAME, ACCOUNT_NAME)
            .appendQueryParameter(RawContacts.ACCOUNT_TYPE, ACCOUNT_TYPE)
            .build()

        /** What a published contact holds, in short: it's written again only when this changes. */
        private fun fingerprint(c: Contact): String {
            val json = ContactJson.toJson(c.copy(id = 0, created = 0, updated = 0, deleted = 0, hidden = false)).toString()
            val digest = MessageDigest.getInstance("SHA-256").digest("$FORMAT:$json".toByteArray())
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        private fun usersOwnAccountTypes(): (String) -> Boolean {
            val adapters by lazy { ContentResolver.getSyncAdapterTypes().filter { it.authority == ContactsContract.AUTHORITY } }
            return { type -> adapters.none { it.accountType == type } || adapters.any { it.accountType == type && it.supportsUploading() } }
        }
    }
}

private fun Cursor.string(column: String): String? {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) null else getString(i)
}

private fun Cursor.long(column: String): Long {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) 0L else getLong(i)
}

private fun Cursor.int(column: String): Int = long(column).toInt()
