package `in`.bipul.contacts.phone

import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentUris
import android.content.ContentValues
import android.content.OperationApplicationException
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.TransactionTooLargeException
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts

/**
 * Android's contacts provider in miniature, for tests: contacts made of raw contacts (one per account)
 * holding data rows, and groups. Enough of it for [PhoneBook] to publish, read and delete. Batches are
 * all or nothing, as Android's are.
 */
class FakeContactsProvider : ContentProvider() {
    class Raw(
        val id: Long,
        val contactId: Long,
        val accountType: String?,
        val accountName: String?,
        var deleted: Boolean = false,
        val sourceId: String? = null,
        var sync1: String? = null,
        var starred: Boolean = false,
        /** Goes up with every change to it or its details, as Android's does. */
        var version: Int = 1,
    ) {
        fun copy() = Raw(id, contactId, accountType, accountName, deleted, sourceId, sync1, starred, version)
    }
    class Row(val id: Long, val rawId: Long, val mime: String, val values: Map<String, Any?>)
    class Group(val id: Long, val title: String, val accountType: String?, val accountName: String?, val systemId: String? = null)
    class Person(val id: Long, val lookupKey: String, var starred: Boolean)

    val raws = ArrayList<Raw>()
    val rows = ArrayList<Row>()
    val groups = ArrayList<Group>()
    private val people = ArrayList<Person>()
    private var next = 100L

    /** Contacts with these given names are refused, as Android refuses what it can't take. */
    val refuse = HashSet<String>()

    /** Photo bytes one batch may carry: more is too large a transaction, as for Android's 1 MB. */
    var maxBatchBytes = Int.MAX_VALUE
    private var batchBytes = 0

    /** Batches refused. */
    var refusedBatches = 0
        private set

    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> {
        val saved = Triple(raws.map { it.copy() }, ArrayList(rows), people.map { Person(it.id, it.lookupKey, it.starred) })
        val savedGroups = ArrayList(groups)
        val savedNext = next
        batchBytes = 0
        try {
            return super.applyBatch(operations)
        } catch (e: Exception) {
            refusedBatches++
            raws.clear()
            raws += saved.first
            rows.clear()
            rows += saved.second
            people.clear()
            people += saved.third
            groups.clear()
            groups += savedGroups
            next = savedNext
            throw e
        }
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    /** The contacts in the address book: those with a raw contact not deleted. */
    val contacts: List<Person> get() = people.filter { p -> raws.any { it.contactId == p.id && !it.deleted } }

    /** The data rows (details) of contact [id]'s raw contacts. */
    fun rowsOf(id: Long): List<Row> = rows.filter { r -> raws.any { it.id == r.rawId && it.contactId == id && !it.deleted } }

    /** The raw contacts in the app's own account, as published, by uid. */
    val published: Map<String, Raw> get() = raws.filter { it.accountType == PhoneBook.ACCOUNT_TYPE && !it.deleted }.associateBy { it.sourceId.orEmpty() }

    /** What a raw contact holds of one kind, as text (numbers, given names…). */
    fun values(raw: Raw, mime: String, column: String): List<String> =
        rows.filter { it.rawId == raw.id && it.mime == mime }.mapNotNull { it.values[column]?.toString() }

    fun accountsOf(id: Long): List<PhoneAccount> = raws.filter { it.contactId == id && !it.deleted }.map { PhoneAccount(it.accountType, it.accountName) }

    /** Adds a contact as an account's sync would; [linkedApp] adds that app's copy of it (WhatsApp's), repeating the numbers. */
    fun add(
        given: String,
        family: String = "",
        phones: List<String> = emptyList(),
        emails: List<String> = emptyList(),
        account: PhoneAccount = PhoneAccount.PHONE,
        labels: List<String> = emptyList(),
        starred: Boolean = false,
        photo: ByteArray? = null,
        other: List<Pair<String, Map<String, Any?>>> = emptyList(),
        linkedApp: String? = null,
    ): Person {
        val person = Person(next++, "lookup-$given-$next", starred)
        people += person
        val raw = Raw(next++, person.id, account.type, account.name)
        raws += raw
        fun data(rawId: Long, mime: String, values: Map<String, Any?>) {
            rows += Row(next++, rawId, mime, values)
        }
        val display = listOf(given, family).filter { it.isNotBlank() }.joinToString(" ")
        if (display.isNotEmpty()) {
            data(raw.id, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.DISPLAY_NAME to display, StructuredName.GIVEN_NAME to given, StructuredName.FAMILY_NAME to family.ifBlank { null }))
        }
        phones.forEach { data(raw.id, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to it, Phone.TYPE to Phone.TYPE_MOBILE)) }
        emails.forEach { data(raw.id, Email.CONTENT_ITEM_TYPE, mapOf(Email.ADDRESS to it, Email.TYPE to Email.TYPE_HOME)) }
        labels.forEach { title ->
            val group = groups.firstOrNull { it.title == title && it.accountType == account.type && it.accountName == account.name }
                ?: Group(next++, title, account.type, account.name).also { groups += it }
            data(raw.id, GroupMembership.CONTENT_ITEM_TYPE, mapOf(GroupMembership.GROUP_ROW_ID to group.id))
        }
        photo?.let { data(raw.id, Photo.CONTENT_ITEM_TYPE, mapOf(Photo.PHOTO to it)) }
        other.forEach { (mime, values) -> data(raw.id, mime, values) }
        if (linkedApp != null) {
            val copy = Raw(next++, person.id, linkedApp, linkedApp)
            raws += copy
            phones.filterNot { "ext" in it }.forEach { data(copy.id, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to it.filter { c -> c.isDigit() || c == '+' }, Phone.TYPE to Phone.TYPE_MOBILE)) }
        }
        return person
    }

    /** Adds another app's copy of contact [contactId] (as WhatsApp or Telegram keep one), joined to it, holding [rows]. */
    fun copyOf(contactId: Long, account: PhoneAccount, rows: List<Pair<String, Map<String, Any?>>>): Raw {
        val raw = Raw(next++, contactId, account.type, account.name)
        raws += raw
        rows.forEach { (mime, values) -> this.rows += Row(next++, raw.id, mime, values) }
        return raw
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val columns = projection ?: emptyArray()
        val cursor = MatrixCursor(columns)
        val path = uri.pathSegments
        when {
            path == listOf("raw_contacts") -> raws.forEach { r ->
                cursor.addRow(
                    columns.map {
                        when (it) {
                            RawContacts._ID -> r.id
                            RawContacts.CONTACT_ID -> r.contactId
                            RawContacts.ACCOUNT_TYPE -> r.accountType
                            RawContacts.ACCOUNT_NAME -> r.accountName
                            RawContacts.DELETED -> if (r.deleted) 1 else 0
                            RawContacts.SOURCE_ID -> r.sourceId
                            RawContacts.SYNC1 -> r.sync1
                            RawContacts.STARRED -> if (r.starred) 1 else 0
                            RawContacts.VERSION -> r.version
                            else -> null
                        }
                    },
                )
            }
            path == listOf("data") -> rows.forEach { d ->
                val raw = raws.first { it.id == d.rawId }
                if (raw.deleted) return@forEach
                cursor.addRow(
                    columns.map {
                        when (it) {
                            Data._ID -> d.id
                            Data.CONTACT_ID -> raw.contactId
                            Data.RAW_CONTACT_ID -> d.rawId
                            Data.MIMETYPE -> d.mime
                            Data.IS_SUPER_PRIMARY, Data.IS_PRIMARY -> d.values[it] ?: 0
                            else -> d.values[it]
                        }
                    },
                )
            }
            path == listOf("contacts") -> contacts.forEach { p ->
                cursor.addRow(
                    columns.map {
                        when (it) {
                            Contacts._ID -> p.id
                            Contacts.LOOKUP_KEY -> p.lookupKey
                            Contacts.PHOTO_ID -> photoRow(p.id)?.id
                            Contacts.STARRED -> if (p.starred || raws.any { r -> r.contactId == p.id && !r.deleted && r.starred }) 1 else 0
                            Contacts.NAME_RAW_CONTACT_ID -> rowsOf(p.id).firstOrNull { r -> r.mime == StructuredName.CONTENT_ITEM_TYPE }?.rawId
                            else -> null
                        }
                    },
                )
            }
            path == listOf("groups") -> groups.forEach { g ->
                cursor.addRow(
                    columns.map {
                        when (it) {
                            Groups._ID -> g.id
                            Groups.TITLE -> g.title
                            Groups.SYSTEM_ID -> g.systemId
                            Groups.DELETED -> 0
                            Groups.ACCOUNT_TYPE -> g.accountType
                            Groups.ACCOUNT_NAME -> g.accountName
                            else -> null
                        }
                    },
                )
            }
            path.size == 3 && path[0] == "contacts" && path[2] == Contacts.Photo.CONTENT_DIRECTORY -> {
                photoRow(path[1].toLong())?.let { row -> cursor.addRow(columns.map { if (it == Photo.PHOTO) row.values[Photo.PHOTO] else null }) }
            }
            else -> throw IllegalArgumentException("Unknown URI $uri")
        }
        return cursor
    }

    private fun photoRow(contactId: Long): Row? = rowsOf(contactId).firstOrNull { it.mime == Photo.CONTENT_ITEM_TYPE }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val v = values ?: ContentValues()
        val map = v.keySet().associateWith { v.get(it) }
        return when (uri.pathSegments) {
            listOf("raw_contacts") -> {
                val person = Person(next++, "lookup-new-$next", starred = false)
                people += person
                val raw = Raw(
                    next++, person.id, v.getAsString(RawContacts.ACCOUNT_TYPE), v.getAsString(RawContacts.ACCOUNT_NAME),
                    sourceId = v.getAsString(RawContacts.SOURCE_ID), sync1 = v.getAsString(RawContacts.SYNC1),
                    starred = v.getAsInteger(RawContacts.STARRED) == 1,
                )
                raws += raw
                ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw.id)
            }
            listOf("data") -> {
                val row = Row(next++, v.getAsLong(Data.RAW_CONTACT_ID), v.getAsString(Data.MIMETYPE), map)
                if (row.mime == StructuredName.CONTENT_ITEM_TYPE && v.getAsString(StructuredName.GIVEN_NAME) in refuse) {
                    throw OperationApplicationException("Refused ${v.getAsString(StructuredName.GIVEN_NAME)}")
                }
                batchBytes += (map[Photo.PHOTO] as? ByteArray)?.size ?: 0
                if (batchBytes > maxBatchBytes) throw TransactionTooLargeException("$batchBytes bytes")
                rows += row
                touch(row.rawId)
                ContentUris.withAppendedId(Data.CONTENT_URI, row.id)
            }
            listOf("groups") -> {
                val group = Group(next++, v.getAsString(Groups.TITLE), v.getAsString(Groups.ACCOUNT_TYPE), v.getAsString(Groups.ACCOUNT_NAME))
                groups += group
                ContentUris.withAppendedId(Groups.CONTENT_URI, group.id)
            }
            listOf("settings") -> uri
            else -> throw IllegalArgumentException("Unknown URI $uri")
        }
    }

    /** The contact a lookup URI (contacts/lookup/<key>/<id>) names, found by its key as Android does. */
    private fun lookup(uri: Uri): Person? {
        val path = uri.pathSegments
        require(path.size >= 3 && path[0] == "contacts" && path[1] == "lookup") { "Unknown URI $uri" }
        return contacts.firstOrNull { it.lookupKey == path[2] }
    }

    private fun touch(rawId: Long) {
        raws.firstOrNull { it.id == rawId }?.let { it.version++ }
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int {
        val path = uri.pathSegments
        // A sync adapter's deletion is done at once; anyone else's waits (flagged) for the account's sync.
        fun remove(raw: Raw) {
            if (uri.getQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER) == "true") {
                raws.remove(raw)
                rows.removeAll { it.rawId == raw.id }
            } else {
                raw.deleted = true
                raw.version++
            }
        }
        return when {
            path.size == 2 && path[0] == "raw_contacts" -> {
                val raw = raws.firstOrNull { it.id == path[1].toLong() && !it.deleted } ?: return 0
                remove(raw)
                1
            }
            path == listOf("raw_contacts") -> {
                require(selection == "${RawContacts._ID} = ? AND ${RawContacts.VERSION} = ?" && selectionArgs != null) { "Unsupported selection $selection" }
                val raw = raws.firstOrNull { it.id == selectionArgs[0].toLong() && it.version == selectionArgs[1].toInt() && !it.deleted } ?: return 0
                remove(raw)
                1
            }
            path.size == 2 && path[0] == "data" -> {
                val row = rows.firstOrNull { it.id == path[1].toLong() } ?: return 0
                rows.remove(row)
                touch(row.rawId)
                1
            }
            else -> {
                val person = lookup(uri) ?: return 0
                raws.filter { it.contactId == person.id }.forEach { it.deleted = true }
                1
            }
        }
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int {
        val path = uri.pathSegments
        if (path == listOf("settings")) return 0
        if (path.size == 2 && path[0] == "raw_contacts") {
            val raw = raws.firstOrNull { it.id == path[1].toLong() } ?: return 0
            values?.getAsString(RawContacts.SYNC1)?.let { raw.sync1 = it }
            values?.getAsInteger(RawContacts.STARRED)?.let { raw.starred = it == 1 }
            raw.version++
            return 1
        }
        val person = lookup(uri) ?: return 0
        values?.getAsInteger(Contacts.STARRED)?.let { person.starred = it == 1 }
        return 1
    }
}

/** The phone's call history in miniature, for tests. */
class FakeCallLogProvider : ContentProvider() {
    class Call(val id: Long, val number: String, val type: Int, val date: Long, val duration: Long, val cachedName: String?, val presentation: Int)

    val calls = ArrayList<Call>()
    private var next = 1L

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    fun add(number: String, type: Int, date: Long, duration: Long = 0, cachedName: String? = null, presentation: Int = Calls.PRESENTATION_ALLOWED) {
        calls += Call(next++, number, type, date, duration, cachedName, presentation)
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        require(uri.pathSegments == listOf("calls")) { "Unknown URI $uri" }
        val columns = projection ?: emptyArray()
        val cursor = MatrixCursor(columns)
        for (c in calls.sortedByDescending { it.date }) {
            cursor.addRow(
                columns.map {
                    when (it) {
                        Calls._ID -> c.id
                        Calls.NUMBER -> c.number
                        Calls.TYPE -> c.type
                        Calls.DATE -> c.date
                        Calls.DURATION -> c.duration
                        Calls.CACHED_NAME -> c.cachedName
                        Calls.NUMBER_PRESENTATION -> c.presentation
                        else -> null
                    }
                },
            )
        }
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException()
}
