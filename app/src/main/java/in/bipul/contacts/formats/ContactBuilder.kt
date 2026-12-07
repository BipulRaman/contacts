package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import java.util.Locale

/**
 * A contact read from a file, with its photo (if the file carried one) as raw image bytes, and its name
 * in one piece as the file gave it ([nameAsGiven]: a vCard's FN, a "Name" column), if it had one.
 */
class ParsedContact(val contact: Contact, val photo: ByteArray? = null, val nameAsGiven: String = "") {
    /** The name whole in the first name: as the file gave it, else its parts joined. */
    fun withWholeName() = ParsedContact(contact.withWholeName(nameAsGiven.ifEmpty { contact.fullName }), photo, nameAsGiven)
}

/** Collects a contact field by field while a file is read, then [build]s it. */
internal class ContactBuilder {
    var uid = ""
    var prefix = ""
    var given = ""
    var middle = ""
    var family = ""
    var suffix = ""
    var phoneticGiven = ""
    var phoneticMiddle = ""
    var phoneticFamily = ""
    var nickname = ""
    var company = ""
    var department = ""
    var jobTitle = ""

    /** A one-piece name ("Ada Lovelace"), split into first and last name if no structured name comes. */
    var fullName = ""
    val phones = ArrayList<Phone>()
    val emails = ArrayList<Email>()
    val addresses = ArrayList<Address>()
    val websites = ArrayList<Website>()
    val events = ArrayList<Event>()
    val relations = ArrayList<Relation>()
    val notes = ArrayList<String>()
    val labels = LinkedHashSet<String>()
    var starred = false
    var photo: ByteArray? = null

    /** Reads a group/category name: favourites mark the contact starred, system groups are dropped. */
    fun addGroup(raw: String) {
        val name = raw.trim().removePrefix("*").trim()
        val key = name.lowercase(Locale.ROOT)
        when {
            name.isEmpty() -> Unit
            key in STARRED -> starred = true
            key in SYSTEM_GROUPS -> Unit
            else -> labels += name
        }
    }

    fun build(): ParsedContact? {
        val structured = listOf(prefix, given, middle, family, suffix).any { it.isNotBlank() }
        val full = fullName.trim()
        // Files without a name often repeat the number, email or company as the display name.
        val isDetail = full == company.trim() || full == nickname.trim() || !full.any(Char::isLetter) ||
            phones.any { it.number.trim() == full } || emails.any { it.address.trim().equals(full, ignoreCase = true) }
        val name = if (full.isNotEmpty() && !isDetail) full else ""
        if (!structured && name.isNotEmpty()) splitFullName(name)
        val contact = Contact(
            uid = uid.trim(), prefix = prefix, givenName = given, middleName = middle, familyName = family,
            suffix = suffix, phoneticGiven = phoneticGiven, phoneticMiddle = phoneticMiddle,
            phoneticFamily = phoneticFamily, nickname = nickname, company = company, department = department,
            jobTitle = jobTitle, phones = phones.toList(), emails = emails.toList(), addresses = addresses.toList(),
            websites = websites.toList(), events = events.toList(), relations = relations.toList(),
            notes = notes.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"),
            labels = labels.toList(), starred = starred,
        ).cleaned()
        return if (contact.isEmpty) null else ParsedContact(contact, photo, name)
    }

    /** "Lovelace, Ada" or "Ada King Lovelace": the last word is the last name, the rest the first name. */
    private fun splitFullName(name: String) {
        val comma = name.indexOf(',')
        if (comma > 0 && name.count { it == ',' } == 1) {
            family = name.substring(0, comma).trim()
            given = name.substring(comma + 1).trim()
            return
        }
        val words = name.split(Regex("\\s+"))
        if (words.size == 1) {
            given = name
        } else {
            given = words.dropLast(1).joinToString(" ")
            family = words.last()
        }
    }

    private companion object {
        val STARRED = setOf("starred", "starred in android", "favorites", "favourites", "favorite", "favourite")
        val SYSTEM_GROUPS = setOf(
            "mycontacts", "my contacts", "system group: my contacts", "contacts", "all contacts",
            "friends (google)", "family (google)", "coworkers (google)",
        )
    }
}
