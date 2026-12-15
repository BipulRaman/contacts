package `in`.bipul.contacts.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import `in`.bipul.contacts.formats.ParsedContact
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Everything saved, as the UI sees it. */
data class ContactsState(
    val loaded: Boolean = false,
    val all: List<Contact> = emptyList(),
    /** Label names, sorted. */
    val labels: List<String> = emptyList(),
) {
    val contacts: List<Contact> by lazy { all.filter { !it.inTrash } }
    val trash: List<Contact> by lazy { all.filter { it.inTrash }.sortedByDescending { it.deleted } }
    private val byId by lazy { all.associateBy { it.id } }

    fun find(id: Long): Contact? = byId[id]

    fun findByUid(uid: String): Contact? = all.firstOrNull { it.uid == uid }

    fun withLabel(label: String): List<Contact> = contacts.filter { c -> c.labels.any { it.equals(label, ignoreCase = true) } }

    private val labelKeys: Set<String> by lazy { labels.mapTo(HashSet()) { it.lowercase() } }

    /** How many of the labels [c] is in. */
    fun labelCount(c: Contact): Int = c.labels.mapTo(HashSet()) { it.lowercase() }.count { it in labelKeys }

    /** Contacts in none of the labels. */
    val untagged: List<Contact> by lazy { contacts.filter { labelCount(it) == 0 } }
}

sealed interface PhotoChange {
    data object Keep : PhotoChange
    data object Remove : PhotoChange
    class Set(val jpeg: ByteArray) : PhotoChange
}

data class ImportSummary(val added: Int, val skipped: Int)

/**
 * Every contact: a SQLite database in the app's own storage (one JSON row per contact plus the label
 * names), mirrored in memory as [contacts] for the UI. Other apps can't read it; the open contacts
 * (not hidden) are also published to the phone's address book by
 * [PhoneMirror][in.bipul.contacts.phone.PhoneMirror], so WhatsApp and the phone app can name them.
 */
class ContactStore(
    context: Context,
    dbName: String? = DB_NAME,
    /** Where the database work runs (tests run it on their own scheduler). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val helper = Helper(context.applicationContext, dbName)
    val photos = Photos(File(context.applicationContext.filesDir, "photos"))
    private val mutex = Mutex()
    private val state = MutableStateFlow(ContactsState())
    val contacts: StateFlow<ContactsState> = state.asStateFlow()
    val current: ContactsState get() = state.value

    suspend fun load() {
        locked { }
    }

    /** No contacts, and none ever deleted: a new database (a new install, or the app's storage cleared). */
    suspend fun isBlank(): Boolean = locked { state.value.all.isEmpty() && readTimes(GONE, UID).isEmpty() }

    /** For Caller ID, which looks numbers up on a thread of its own. */
    fun loadBlocking() = runBlocking { load() }

    suspend fun save(contact: Contact, photo: PhotoChange = PhotoChange.Keep): Contact = locked {
        val t = now()
        var c = contact.cleaned()
        if (c.uid.isEmpty()) c = c.copy(uid = newUid())
        c = c.copy(created = c.created.takeIf { it != 0L } ?: t, updated = t)
        when (photo) {
            is PhotoChange.Set -> {
                photos.write(c.uid, photo.jpeg)
                c = c.copy(photo = t)
            }
            PhotoChange.Remove -> {
                photos.delete(c.uid)
                c = c.copy(photo = 0)
            }
            PhotoChange.Keep -> Unit
        }
        c = put(c)
        replace(listOf(c))
        c
    }

    suspend fun setStarred(ids: Collection<Long>, starred: Boolean) = locked { update(ids) { it.copy(starred = starred) }.size }

    /** Hides contacts from other apps (kept only here), or opens them to other apps again. Returns how many changed. */
    suspend fun setHidden(ids: Collection<Long>, hidden: Boolean): Int = locked {
        val set = ids.toSet()
        update(state.value.all.filter { it.id in set && it.hidden != hidden }.map { it.id }) { it.copy(hidden = hidden) }.size
    }

    suspend fun moveToTrash(ids: Collection<Long>): Int = locked {
        val t = now()
        update(ids) { it.copy(deleted = t) }.size
    }

    suspend fun restore(ids: Collection<Long>): Int = locked { update(ids) { it.copy(deleted = 0) }.size }

    suspend fun deleteForever(ids: Collection<Long>): Int = locked {
        val set = ids.toSet()
        val gone = state.value.all.filter { it.id in set }
        deleteRows(gone)
        publish(state.value.all.filter { it.id !in set }, state.value.labels)
        gone.size
    }

    suspend fun emptyTrash(): Int = deleteForever(current.trash.map { it.id })

    suspend fun createLabel(name: String): Boolean = locked {
        val label = name.trim()
        if (label.isEmpty() || state.value.labels.any { it.equals(label, ignoreCase = true) }) return@locked false
        insertLabels(listOf(label))
        publish(state.value.all, state.value.labels + label)
        true
    }

    /** Renames a label on every contact; renaming it to another label's name merges the two. */
    suspend fun renameLabel(old: String, new: String): Boolean = locked {
        val label = new.trim()
        if (label.isEmpty()) return@locked false
        val holders = state.value.all.filter { c -> c.labels.any { it.equals(old, ignoreCase = true) } }.map { it.id }
        transaction {
            removeLabel(old, keepTrace = !old.equals(label, ignoreCase = true))
            insertLabels(listOf(label))
            update(holders, publish = false) { c ->
                c.copy(labels = c.labels.map { if (it.equals(old, ignoreCase = true)) label else it }.distinctBy { it.lowercase() })
            }
        }
        val labels = state.value.labels.filterNot { it.equals(old, ignoreCase = true) || it.equals(label, ignoreCase = true) } + label
        publish(state.value.all, labels)
        true
    }

    /** Deletes a label; its contacts stay, just without it. */
    suspend fun deleteLabel(name: String) = locked {
        val holders = state.value.all.filter { c -> c.labels.any { it.equals(name, ignoreCase = true) } }.map { it.id }
        transaction {
            removeLabel(name, keepTrace = true)
            update(holders, publish = false) { c -> c.copy(labels = c.labels.filterNot { it.equals(name, ignoreCase = true) }) }
        }
        publish(state.value.all, state.value.labels.filterNot { it.equals(name, ignoreCase = true) })
    }

    suspend fun setLabel(ids: Collection<Long>, label: String, member: Boolean) = locked {
        update(ids) { c ->
            val without = c.labels.filterNot { it.equals(label, ignoreCase = true) }
            c.copy(labels = if (member) without + label else without)
        }.size
    }

    /**
     * Merges contacts into the most complete one, under contact [nameFrom]'s name (the most complete
     * one's without it); the others go to Trash (so it can be undone).
     */
    suspend fun merge(ids: Collection<Long>, country: String, nameFrom: Long? = null): Contact? = locked {
        val group = Duplicates.rank(ids.mapNotNull { state.value.find(it) }.filter { !it.inTrash })
        if (group.size < 2) return@locked null
        val t = now()
        var merged = Duplicates.merge(group, country, group.firstOrNull { it.id == nameFrom && it.hasName }).cleaned().copy(updated = t)
        if (merged.photo == 0L) {
            val donor = group.firstOrNull { it.photo != 0L }
            if (donor != null && photos.copy(donor.uid, merged.uid)) merged = merged.copy(photo = t)
        }
        val trashed = group.drop(1).map { it.copy(deleted = t, updated = t) }
        transaction {
            put(merged)
            trashed.forEach(::put)
        }
        replace(listOf(merged) + trashed)
        merged
    }

    /**
     * Brings in contacts moved in from the phone's contact list. Someone here already (by uid, else as
     * [KnownContacts] matches people, or earlier among [items]) gets what the copy has that they don't,
     * and otherwise stays as they are: their name, uid, hidden or open. The rest are added. Nothing goes
     * to Trash.
     */
    suspend fun moveIn(items: List<ParsedContact>, country: String) = locked {
        val t = now()
        val here = state.value.all.associateBy { it.uid }
        val known = KnownContacts(state.value.contacts, country)
        // As they'll be saved, by uid: those here already that gain something, and the new ones.
        val result = LinkedHashMap<String, Contact>()
        val pictures = HashMap<String, ByteArray>()
        for (item in items) {
            val c = item.contact.cleaned()
            if (c.isEmpty) continue
            val match = known.find(c)?.let { result[it.uid] ?: here[it.uid] }
            if (match != null) {
                val merged = Duplicates.merge(listOf(match, c), country, name = match).cleaned()
                val picture = item.photo?.takeIf { match.photo == 0L && match.uid !in pictures }
                if (picture != null) pictures[match.uid] = picture
                if (picture != null || merged != match.cleaned()) {
                    result[match.uid] = merged
                    known.add(merged)
                }
            } else {
                var added = c
                if (added.uid.isEmpty() || added.uid in here || added.uid in result) added = added.copy(uid = newUid())
                added = added.copy(id = 0, deleted = 0, photo = 0, created = added.created.takeIf { it != 0L } ?: t)
                item.photo?.let { pictures[added.uid] = it }
                result[added.uid] = added
                known.add(added)
            }
        }
        if (result.isEmpty()) return@locked
        val written = ArrayList<Contact>()
        transaction {
            for (c in result.values) {
                var w = c.copy(updated = t)
                pictures[c.uid]?.let(Photos::prepare)?.let {
                    photos.write(c.uid, it)
                    w = w.copy(photo = t)
                }
                written += put(w)
            }
        }
        replace(written)
    }

    /**
     * Takes [lines] (by contact uid) out of contacts' notes: the paragraphs equal to one of them, the
     * rest kept as they are. Returns how many contacts changed.
     */
    suspend fun removeNoteLines(lines: Map<String, Set<String>>): Int = locked {
        val notes = HashMap<Long, String>()
        for (c in state.value.all) {
            val drop = lines[c.uid] ?: continue
            val paragraphs = c.notes.split("\n\n")
            val kept = paragraphs.filterNot { it.trim() in drop }
            if (kept.size != paragraphs.size) notes[c.id] = kept.joinToString("\n\n").trim()
        }
        if (notes.isEmpty()) 0 else update(notes.keys) { it.copy(notes = notes.getValue(it.id)) }.size
    }

    /** How many of [items] look like contacts already saved (as [import] with skipDuplicates sees them). */
    fun countKnown(items: List<ParsedContact>, country: String): Int {
        val known = KnownContacts(current.contacts, country)
        return items.count { item ->
            val c = item.contact.cleaned()
            known.matches(c).also { if (!it) known.add(c) }
        }
    }

    suspend fun import(
        items: List<ParsedContact>,
        labels: List<String>,
        skipDuplicates: Boolean,
        country: String,
    ): ImportSummary = locked {
        val t = now()
        val known = KnownContacts(state.value.contacts, country)
        val uids = state.value.all.mapTo(HashSet()) { it.uid }
        val added = ArrayList<Contact>()
        var skipped = 0
        transaction {
            for (item in items) {
                var c = item.contact.cleaned()
                if (c.isEmpty || (skipDuplicates && known.matches(c))) {
                    skipped++
                    continue
                }
                if (c.uid.isEmpty() || c.uid in uids) c = c.copy(uid = newUid())
                uids += c.uid
                c = c.copy(id = 0, deleted = 0, photo = 0, created = c.created.takeIf { it != 0L } ?: t, updated = t)
                item.photo?.let(Photos::prepare)?.let {
                    photos.write(c.uid, it)
                    c = c.copy(photo = t)
                }
                c = put(c)
                added += c
                known.add(c)
            }
        }
        val newLabels = (labels + added.flatMap { it.labels })
            .filter { l -> state.value.labels.none { it.equals(l, ignoreCase = true) } }
            .distinctBy { it.lowercase() }
        insertLabels(newLabels)
        publish(state.value.all + added, state.value.labels + newLabels)
        ImportSummary(added.size, skipped)
    }

    /** Days a contact in Trash has left before it's deleted for good. */
    fun trashDaysLeft(c: Contact): Int =
        (TRASH_DAYS - TimeUnit.MILLISECONDS.toDays(now() - c.deleted)).toInt().coerceIn(0, TRASH_DAYS.toInt())

    /** Everything here as the backup file carries it to the user's other phones (photos read from disk). */
    suspend fun syncSnapshot(): SyncSnapshot = locked { snapshot() }

    /**
     * Makes the contacts what [transform] returns for them as they are right now (a reviewed sync, or
     * undoing one), in one go, so nothing saved meanwhile is lost. Contacts left out of the result are
     * deleted for good, and labels follow the result's. The contacts before and after, or null if
     * [transform] returned null (nothing changed).
     */
    suspend fun applySync(transform: (SyncSnapshot) -> SyncSnapshot?): Pair<SyncSnapshot, SyncSnapshot>? = locked {
        val before = snapshot()
        val target = transform(before) ?: return@locked null
        val t = now()
        val mine = state.value.all.associateBy { it.uid }
        val photosHere = before.contacts.associate { it.contact.uid to it.photo }
        val kept = HashSet<String>()
        val result = ArrayList<Contact>()
        transaction {
            for (item in target.contacts) {
                val theirs = item.contact
                if (theirs.uid.isEmpty() || !kept.add(theirs.uid)) continue
                val here = mine[theirs.uid]
                val samePhoto = item.photo.contentEquals(photosHere[theirs.uid])
                if (here != null && samePhoto && here.copy(id = 0, photo = 0) == theirs.copy(id = 0, photo = 0)) {
                    result += here
                    continue
                }
                var c = theirs.copy(id = here?.id ?: 0, photo = here?.photo ?: 0)
                if (item.photo == null) {
                    photos.delete(c.uid)
                    c = c.copy(photo = 0)
                } else if (!samePhoto) {
                    photos.write(c.uid, item.photo)
                    c = c.copy(photo = t)
                }
                result += put(c)
            }
            deleteRows(state.value.all.filter { it.uid !in kept })
            val db = helper.writableDatabase
            val labels = readTimes(LABELS, NAME, CREATED)
            val wanted = target.labels.keys.mapTo(HashSet()) { it.lowercase() }
            for ((name, at) in target.labels) {
                if (name in labels) continue
                db.insertWithOnConflict(LABELS, null, ContentValues().apply { put(NAME, name); put(CREATED, at.takeIf { it > 0 } ?: t) }, SQLiteDatabase.CONFLICT_IGNORE)
                db.delete(GONE_LABELS, "$NAME = ?", arrayOf(name))
            }
            for (name in labels.keys) if (name.lowercase() !in wanted) removeLabel(name, keepTrace = true)
        }
        publish(result.sortedBy { it.id }, readTimes(LABELS, NAME, CREATED).keys.toList())
        before to snapshot()
    }

    private fun snapshot() = SyncSnapshot(
        contacts = state.value.all.map { SyncedContact(it, if (it.photo != 0L) photos.read(it.uid) else null) },
        gone = readTimes(GONE, UID),
        labels = readTimes(LABELS, NAME, CREATED),
        goneLabels = readTimes(GONE_LABELS, NAME),
    )

    private suspend fun <T> locked(block: () -> T): T = withContext(io) {
        mutex.withLock {
            if (!state.value.loaded) reload()
            block()
        }
    }

    private fun reload() {
        val all = ArrayList<Contact>()
        helper.writableDatabase.query(CONTACTS, arrayOf(ID, DATA), null, null, null, null, ID).use { cursor ->
            while (cursor.moveToNext()) {
                try {
                    all += ContactJson.fromJson(JSONObject(cursor.getString(1)), cursor.getLong(0))
                } catch (e: JSONException) {
                    // A damaged row is skipped rather than taking every other contact down with it.
                }
            }
        }
        val expired = all.filter { it.inTrash && now() - it.deleted > TimeUnit.DAYS.toMillis(TRASH_DAYS) }
        if (expired.isNotEmpty()) {
            deleteRows(expired)
            all.removeAll(expired.toSet())
        }
        val labels = helper.readableDatabase.query(LABELS, arrayOf(NAME), null, null, null, null, null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        publish(all, labels)
    }

    /** Publishes a new snapshot; labels used by contacts but not yet listed are added to the list. */
    private fun publish(all: List<Contact>, labels: List<String>) {
        val missing = all.asSequence().filter { !it.inTrash }.flatMap { it.labels }
            .filter { l -> labels.none { it.equals(l, ignoreCase = true) } }
            .distinctBy { it.lowercase() }.toList()
        insertLabels(missing)
        state.value = ContactsState(
            loaded = true,
            all = all,
            labels = (labels + missing).distinctBy { it.lowercase() }.sortedWith(String.CASE_INSENSITIVE_ORDER),
        )
    }

    private fun update(ids: Collection<Long>, publish: Boolean = true, transform: (Contact) -> Contact): List<Contact> {
        val set = ids.toSet()
        val t = now()
        val changed = state.value.all.filter { it.id in set }.map { transform(it).copy(updated = t) }
        transaction { changed.forEach(::put) }
        if (publish) replace(changed) else replaceQuietly(changed)
        return changed
    }

    private fun replace(changed: List<Contact>) {
        replaceQuietly(changed)
        publish(state.value.all, state.value.labels)
    }

    private fun replaceQuietly(changed: List<Contact>) {
        val byId = changed.associateBy { it.id }
        val old = state.value.all
        val oldIds = old.mapTo(HashSet()) { it.id }
        state.value = state.value.copy(all = old.map { byId[it.id] ?: it } + changed.filter { it.id !in oldIds })
    }

    private fun put(c: Contact): Contact {
        val values = ContentValues().apply { put(DATA, ContactJson.toJson(c).toString()) }
        val db = helper.writableDatabase
        if (c.id == 0L) {
            // Back after being deleted for good (an import, or a sync): it isn't gone any more.
            db.delete(GONE, "$UID = ?", arrayOf(c.uid))
            return c.copy(id = db.insertOrThrow(CONTACTS, null, values))
        }
        db.update(CONTACTS, values, "$ID = ?", arrayOf(c.id.toString()))
        return c
    }

    /** Deletes contacts for good, noting which and when, so syncing doesn't bring them back from another phone. */
    private fun deleteRows(contacts: List<Contact>) {
        val t = now()
        transaction {
            for (c in contacts) {
                helper.writableDatabase.delete(CONTACTS, "$ID = ?", arrayOf(c.id.toString()))
                photos.delete(c.uid)
                if (c.uid.isNotEmpty()) putTime(GONE, UID, c.uid, t)
            }
        }
    }

    private fun insertLabels(names: List<String>) {
        if (names.isEmpty()) return
        val db = helper.writableDatabase
        val t = now()
        for (name in names) {
            db.insertWithOnConflict(LABELS, null, ContentValues().apply { put(NAME, name); put(CREATED, t) }, SQLiteDatabase.CONFLICT_IGNORE)
            db.delete(GONE_LABELS, "$NAME = ?", arrayOf(name))
        }
    }

    /** Takes a label off the list; [keepTrace] notes when, so syncing removes it on other phones too. */
    private fun removeLabel(name: String, keepTrace: Boolean) {
        helper.writableDatabase.delete(LABELS, "$NAME = ?", arrayOf(name))
        if (keepTrace) putTime(GONE_LABELS, NAME, name, now())
    }

    /** Key → time from one of the tables; label names compare ignoring case. */
    private fun readTimes(table: String, key: String, time: String = AT): MutableMap<String, Long> {
        val out: MutableMap<String, Long> = if (key == NAME) SyncSnapshot.labelMap() else HashMap()
        helper.readableDatabase.query(table, arrayOf(key, time), null, null, null, null, null).use { cursor ->
            while (cursor.moveToNext()) out[cursor.getString(0)] = cursor.getLong(1)
        }
        return out
    }

    private fun putTime(table: String, key: String, value: String, at: Long) {
        helper.writableDatabase.insertWithOnConflict(
            table, null, ContentValues().apply { put(key, value); put(AT, at) }, SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private inline fun <T> transaction(block: () -> T): T {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            return block().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    private fun newUid() = UUID.randomUUID().toString()

    private class Helper(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE $CONTACTS ($ID INTEGER PRIMARY KEY AUTOINCREMENT, $DATA TEXT NOT NULL)")
            db.execSQL("CREATE TABLE $LABELS ($NAME TEXT PRIMARY KEY COLLATE NOCASE, $CREATED INTEGER NOT NULL DEFAULT 0)")
            createSyncTables(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE $LABELS ADD COLUMN $CREATED INTEGER NOT NULL DEFAULT 0")
                createSyncTables(db)
            }
        }

        /** What was deleted for good, and when: syncing passes it on rather than bringing it back. */
        private fun createSyncTables(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE $GONE ($UID TEXT PRIMARY KEY, $AT INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE $GONE_LABELS ($NAME TEXT PRIMARY KEY COLLATE NOCASE, $AT INTEGER NOT NULL)")
        }
    }

    companion object {
        const val DB_NAME = "contacts.db"
        const val TRASH_DAYS = 30L
        private const val CONTACTS = "contacts"
        private const val LABELS = "labels"
        private const val GONE = "deleted_contacts"
        private const val GONE_LABELS = "deleted_labels"
        private const val ID = "_id"
        private const val DATA = "data"
        private const val NAME = "name"
        private const val CREATED = "created"
        private const val UID = "uid"
        private const val AT = "at"
    }
}
