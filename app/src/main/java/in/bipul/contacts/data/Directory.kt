package `in`.bipul.contacts.data

import `in`.bipul.contacts.actions.PhoneNumbers
import java.text.CollationKey
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

private val MARKS = Regex("\\p{Mn}+")

/** Lower case without accents, for searching and matching: "Élodie" → "elodie". */
fun searchKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

/** What the user typed in the search bar. */
class Query(raw: String) {
    val words: List<String> = searchKey(raw).split(SPACES).filter { it.isNotEmpty() }

    /** The digits of a query that looks like (part of) a phone number, leading zeros dropped. */
    val digits: String? = raw.trim()
        .takeIf { PHONE_LIKE.matches(it) }
        ?.let { PhoneNumbers.digits(it).trimStart('0') }
        ?.takeIf { it.length >= 2 }

    val isEmpty: Boolean get() = words.isEmpty()

    /** Every word appears in [text] (made with [searchKey]), or one of [numbers] (digits only) holds the digits. */
    fun matches(text: String, numbers: List<String>): Boolean {
        if (isEmpty) return true
        if (words.all { text.contains(it) }) return true
        val d = digits ?: return false
        return numbers.any { it.contains(d) }
    }

    private companion object {
        val SPACES = Regex("\\s+")
        val PHONE_LIKE = Regex("[+()\\d\\s.\\-]*\\d[+()\\d\\s.\\-]*")
    }
}

/** A contact as the list shows, sorts and searches it. */
class Entry internal constructor(
    val contact: Contact,
    val name: String,
    /** Its letter in the list ("#" for names starting with a digit or symbol). */
    val section: String,
    internal val sortKey: CollationKey,
    private val text: String,
    private val digits: List<String>,
) {
    /** Every word of the query appears somewhere in the contact, or the number contains its digits. */
    fun matches(query: Query): Boolean = query.matches(text, digits)
}

object Directory {
    const val OTHER_SECTION = "#"

    /** The contacts in list order: alphabetical (by first or last name), names starting with a digit or symbol last. */
    fun build(contacts: List<Contact>, prefs: Preferences, locale: Locale = Locale.getDefault()): List<Entry> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        return contacts.map { c ->
            val name = c.displayName(prefs.lastNameFirst)
            val sortName = sortName(c, prefs.sortByLastName).ifBlank { name }.trim()
            Entry(
                contact = c,
                name = name,
                section = section(sortName),
                sortKey = collator.getCollationKey(sortName),
                text = searchText(c, name),
                digits = c.phones.map { PhoneNumbers.digits(it.number) },
            )
        }.sortedWith(ORDER)
    }

    /** Two lists [build] made (with the same settings) as one, in list order: open and hidden contacts together. */
    fun merge(a: List<Entry>, b: List<Entry>): List<Entry> = when {
        a.isEmpty() -> b
        b.isEmpty() -> a
        else -> (a + b).sortedWith(ORDER)
    }

    private val ORDER = compareBy<Entry> { if (it.section == OTHER_SECTION) 1 else 0 }.thenBy { it.sortKey }.thenBy { it.contact.id }

    fun section(sortName: String): String {
        val first = sortName.trimStart().firstOrNull() ?: return OTHER_SECTION
        if (!first.isLetter()) return OTHER_SECTION
        return searchKey(first.toString()).uppercase(Locale.ROOT).firstOrNull()?.toString() ?: OTHER_SECTION
    }

    private fun sortName(c: Contact, byLastName: Boolean): String {
        val given = c.phoneticGiven.ifBlank { c.givenName }
        val middle = c.phoneticMiddle.ifBlank { c.middleName }
        val family = c.phoneticFamily.ifBlank { c.familyName }
        val parts = if (byLastName) listOf(family, given, middle) else listOf(given, middle, family)
        return parts.filter { it.isNotBlank() }.joinToString(" ")
    }

    /** What a search looks through for [c]: its names and details, as one text made with [searchKey]. */
    internal fun searchText(c: Contact, name: String = c.displayName()): String = searchKey(
        buildList {
            add(name)
            add(c.fullName)
            addAll(listOf(c.nickname, c.phoneticGiven, c.phoneticMiddle, c.phoneticFamily))
            addAll(listOf(c.company, c.department, c.jobTitle, c.notes))
            c.emails.forEach { add(it.address) }
            c.addresses.forEach { add(it.formatted()) }
            c.websites.forEach { add(it.url) }
            c.relations.forEach { add(it.name) }
            addAll(c.labels)
        }.filter { it.isNotBlank() }.joinToString("\n"),
    )
}

/** Finds contacts that look like the same person, and merges them. */
object Duplicates {

    /** Groups of 2+ contacts sharing a full name, a number or an email; richest contact first, dismissed ones left out. */
    fun groups(contacts: List<Contact>, country: String, dismissed: Set<String> = emptySet()): List<List<Contact>> {
        val parent = IntArray(contacts.size) { it }
        fun root(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        val owner = HashMap<String, Int>()
        contacts.forEachIndexed { i, c ->
            for (k in keys(c, country)) {
                val j = owner.putIfAbsent(k, i)
                if (j != null) parent[root(i)] = root(j)
            }
        }
        return contacts.indices.groupBy(::root).values
            .filter { it.size > 1 }
            .map { members -> rank(members.map { contacts[it] }) }
            .filter { key(it) !in dismissed }
    }

    /** Identifies a group (for dismissing it): its uids, sorted. */
    fun key(group: List<Contact>): String = group.map { it.uid }.sorted().joinToString("|")

    /** The most complete contact first: merging keeps that one and folds the others into it. */
    fun rank(group: List<Contact>): List<Contact> =
        group.sortedWith(compareByDescending<Contact> { richness(it) }.thenBy { it.created })

    /**
     * The names a merge of [group] can keep: one contact for each different name, the one [merge] keeps
     * unless told otherwise first. Contacts without a name (only a number, say) have none to offer.
     */
    fun names(group: List<Contact>): List<Contact> =
        rank(group).filter { it.hasName }.distinctBy { it.fullName.trim().replace(SPACES, " ") }

    private val SPACES = Regex("\\s+")

    private fun keys(c: Contact, country: String): Set<String> = buildSet {
        nameKey(c)?.let { add("n:$it") }
        c.phones.forEach { p -> PhoneNumbers.key(p.number, country)?.let { add("p:$it") } }
        c.emails.forEach { add("e:" + it.address.trim().lowercase(Locale.ROOT)) }
    }

    internal fun nameKey(c: Contact): String? = searchKey(c.fullName).filter { it.isLetterOrDigit() }.takeIf { it.length >= 3 }

    private fun richness(c: Contact): Int =
        listOf(c.givenName, c.familyName, c.nickname, c.company, c.jobTitle, c.notes).count { it.isNotBlank() } +
            c.phones.size + c.emails.size + c.addresses.size + c.websites.size + c.events.size + c.relations.size +
            c.labels.size + (if (c.photo != 0L) 2 else 0) + (if (c.starred) 1 else 0)

    /**
     * One contact holding everything in [group]; where they differ, the first contact's value wins, but
     * the name is [name]'s (one of [names], as the user picked it).
     */
    fun merge(group: List<Contact>, country: String, name: Contact? = null): Contact {
        val first = group.first()
        val named = name ?: group.firstOrNull { it.hasName } ?: first
        val employed = group.firstOrNull { it.company.isNotBlank() || it.jobTitle.isNotBlank() } ?: first
        fun pick(field: (Contact) -> String) = group.map(field).firstOrNull { it.isNotBlank() }.orEmpty()

        val phoneKeys = HashSet<String>()
        val phones = ArrayList<Phone>()
        for (p in group.flatMap { it.phones }) {
            if (phoneKeys.add(PhoneNumbers.fullKey(p.number, country) ?: p.number.trim())) {
                phones += p.copy(primary = p.primary && phones.none { it.primary })
            }
        }
        val emails = ArrayList<Email>()
        for (e in group.flatMap { it.emails }.distinctBy { it.address.trim().lowercase(Locale.ROOT) }) {
            emails += e.copy(primary = e.primary && emails.none { it.primary })
        }
        return first.copy(
            prefix = named.prefix, givenName = named.givenName, middleName = named.middleName,
            familyName = named.familyName, suffix = named.suffix,
            phoneticGiven = named.phoneticGiven, phoneticMiddle = named.phoneticMiddle, phoneticFamily = named.phoneticFamily,
            nickname = pick { it.nickname },
            company = employed.company, department = employed.department, jobTitle = employed.jobTitle,
            phones = phones,
            emails = emails,
            addresses = group.flatMap { it.addresses }.distinctBy { searchKey(it.formatted()) },
            websites = group.flatMap { it.websites }.distinctBy { it.url.trim().trimEnd('/').lowercase(Locale.ROOT) },
            events = group.flatMap { it.events }.distinctBy { if (it.label == Labels.BIRTHDAY) "birthday" else "${it.label}|${it.date}" },
            relations = group.flatMap { it.relations }.distinctBy { it.label + "|" + searchKey(it.name) },
            notes = group.map { it.notes.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n\n"),
            labels = group.flatMap { it.labels }.distinctBy { it.lowercase(Locale.ROOT) },
            starred = group.any { it.starred },
            // Hidden if any of them was: merging never shows someone to other apps.
            hidden = group.any { it.hidden },
        )
    }
}

/** The contacts already saved, indexed for an import's "is this someone I have?" check. */
class KnownContacts(contacts: List<Contact>, private val country: String) {
    private val uids = HashMap<String, Contact>()
    private val names = HashMap<String, MutableList<Contact>>()
    private val numbers = HashMap<String, Contact>()

    init {
        contacts.forEach(::add)
    }

    fun add(c: Contact) {
        if (c.uid.isNotEmpty()) uids[c.uid] = c
        Duplicates.nameKey(c)?.let { names.getOrPut(it) { ArrayList() } += c }
        c.phones.forEach { p -> PhoneNumbers.key(p.number, country)?.let { numbers.putIfAbsent(it, c) } }
    }

    /**
     * Same uid (a contact exported from here), or the same full name with a number or email in
     * common (or neither having any), or — without a name — a number already saved.
     */
    fun matches(c: Contact): Boolean = find(c) != null

    /** The contact saved already that [c] is (see [matches]), or null. */
    fun find(c: Contact): Contact? {
        if (c.uid.isNotEmpty()) uids[c.uid]?.let { return it }
        val keys = c.phones.mapNotNull { PhoneNumbers.key(it.number, country) }
        val name = Duplicates.nameKey(c) ?: return if (keys.isNotEmpty() && keys.all { it in numbers }) numbers[keys.first()] else null
        val sameName = names[name] ?: return null
        val emails = c.emails.map { it.address.trim().lowercase(Locale.ROOT) }.toSet()
        return sameName.firstOrNull { other ->
            val otherKeys = other.phones.mapNotNull { PhoneNumbers.key(it.number, country) }
            val otherEmails = other.emails.map { it.address.trim().lowercase(Locale.ROOT) }
            (keys.isEmpty() && emails.isEmpty()) || keys.any { it in otherKeys } || otherEmails.any { it in emails }
        }
    }
}
