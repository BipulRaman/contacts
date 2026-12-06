package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactJson
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.util.Base64

/** The app's own full backup: every field, favourites, labels (even empty ones) and photos, restorable as is. */
object JsonBackup {

    const val FORMAT = "in.bipul.contacts.backup"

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
            .put("version", 1)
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
            val photo = o.optString("photoData").takeIf { it.isNotEmpty() }?.let {
                runCatching { Base64.getDecoder().decode(it) }.getOrNull()
            }
            ParsedContact(contact, photo)
        }
        return ImportFile(ImportFormat.BACKUP, contacts, labels)
    }
}
