package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactJson
import `in`.bipul.contacts.data.SyncSnapshot
import `in`.bipul.contacts.data.SyncedContact
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.util.Base64

/** The app's own full backup: every field, favourites, labels (even empty ones) and photos, restorable as is. */
object JsonBackup {

    const val FORMAT = "in.bipul.contacts.backup"

    /**
     * The file format's version: a file of a higher one comes from a newer app, which this one never
     * overwrites. 2: contacts shown to other apps are marked "open"; unmarked ones are hidden, as every
     * contact of a version 1 file was (an older app writing the file would hide the open ones).
     */
    const val VERSION = 2

    /** [exported] is stamped into the file (automatic backups compare contents with a fixed one). */
    fun write(contacts: List<Contact>, labels: List<String>, photo: (Contact) -> ByteArray?, exported: Instant = Instant.now()): String {
        val list = JSONArray()
        for (c in contacts) {
            val o = ContactJson.toJson(c.copy(photo = 0, deleted = 0))
            photo(c)?.let { o.put("photoData", Base64.getEncoder().encodeToString(it)) }
            list.put(o)
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exported", exported.toString())
            .put("labels", JSONArray(labels))
            .put("contacts", list)
            .toString(2)
    }

    /** A backup, or a plain JSON array of contacts in the same shape. */
    fun read(text: String): ImportFile {
        val trimmed = text.trim()
        val (array, labels) = try {
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed) to emptyList()
            } else {
                val root = JSONObject(trimmed)
                val contacts = root.optJSONArray("contacts") ?: throw UnreadableFileException()
                val names = root.optJSONArray("labels")
                contacts to (0 until (names?.length() ?: 0)).map { names!!.optString(it) }.filter { it.isNotBlank() }
            }
        } catch (e: JSONException) {
            throw UnreadableFileException()
        }
        val contacts = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { o ->
            val contact = ContactJson.fromJson(o).copy(id = 0, photo = 0, deleted = 0).cleaned()
            if (contact.isEmpty) return@mapNotNull null
            ParsedContact(contact, photoData(o))
        }
        return ImportFile(ImportFormat.BACKUP, contacts, labels)
    }

    /**
     * The automatic backup file, which the user's phones also sync through: a full backup (Restore
     * takes its contacts like any backup's) that also carries Trash, what was deleted for good and
     * when, and which save of the file it is, by which phone. Written in a fixed order.
     */
    fun writeSync(s: SyncSnapshot, exported: Instant = Instant.now()): String {
        fun contacts(items: List<SyncedContact>) = JSONArray().apply {
            for (item in items.sortedBy { it.contact.uid }) {
                val o = ContactJson.toJson(item.contact.copy(photo = 0))
                item.photo?.let { o.put("photoData", Base64.getEncoder().encodeToString(it)) }
                put(o)
            }
        }
        fun times(m: Map<String, Long>) = JSONObject().apply {
            for (key in m.keys.sortedWith(String.CASE_INSENSITIVE_ORDER)) put(key, m.getValue(key))
        }
        val (trash, active) = s.contacts.partition { it.contact.inTrash }
        val sync = JSONObject().put("deleted", times(s.gone)).put("labels", times(s.labels)).put("deletedLabels", times(s.goneLabels))
        if (s.generation > 0) sync.put("generation", s.generation)
        if (s.writer.isNotEmpty()) sync.put("writer", s.writer)
        if (s.written > 0) sync.put("written", s.written)
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exported", exported.toString())
            .put("labels", JSONArray(s.labels.keys.sortedWith(String.CASE_INSENSITIVE_ORDER)))
            .put("contacts", contacts(active))
            .put("trash", contacts(trash))
            .put("sync", sync)
            .toString(2)
    }

    /**
     * A backup file, as automatic backup syncs with it. Any full backup reads as one (an export just
     * has no Trash, deletions or save count). [NewerBackupException]: a newer app version saved it.
     */
    fun readSync(text: String): SyncSnapshot {
        val root = try {
            JSONObject(text.trim())
        } catch (e: JSONException) {
            throw UnreadableFileException()
        }
        if (root.optString("format") != FORMAT) throw UnreadableFileException()
        if (root.optInt("version", VERSION) > VERSION) throw NewerBackupException()
        fun contacts(key: String, trash: Boolean): List<SyncedContact> {
            val array = root.optJSONArray(key) ?: return emptyList()
            return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { o ->
                val c = ContactJson.fromJson(o).copy(id = 0, photo = 0).let { if (trash) it else it.copy(deleted = 0) }
                if (c.uid.isEmpty()) null else SyncedContact(c, photoData(o))
            }
        }
        val sync = root.optJSONObject("sync")
        fun times(key: String, labels: Boolean): MutableMap<String, Long> {
            val out: MutableMap<String, Long> = if (labels) SyncSnapshot.labelMap() else HashMap()
            sync?.optJSONObject(key)?.let { o -> for (k in o.keys()) out[k] = o.optLong(k) }
            return out
        }
        val labels = times("labels", labels = true)
        root.optJSONArray("labels")?.let { names ->
            for (i in 0 until names.length()) names.optString(i).takeIf { it.isNotBlank() }?.let { labels.putIfAbsent(it, 0L) }
        }
        return SyncSnapshot(
            contacts = contacts("contacts", trash = false) + contacts("trash", trash = true),
            gone = times("deleted", false),
            labels = labels,
            goneLabels = times("deletedLabels", true),
            generation = sync?.optLong("generation")?.coerceAtLeast(0) ?: 0,
            writer = sync?.optString("writer").orEmpty().take(80),
            written = sync?.optLong("written")?.coerceAtLeast(0) ?: 0,
        )
    }

    private fun photoData(o: JSONObject): ByteArray? =
        o.optString("photoData").takeIf { it.isNotEmpty() }?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
}
