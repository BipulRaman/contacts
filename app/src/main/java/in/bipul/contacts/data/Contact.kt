package `in`.bipul.contacts.data

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** A date that may have no year: birthdays are often saved as just a day and a month. */
data class PartialDate(val year: Int?, val month: Int, val day: Int) {

    /** ISO 8601 (and vCard 3) style: 1990-01-15, or --01-15 without a year. */
    fun iso(): String = if (year != null) {
        String.format(Locale.ROOT, "%04d-%02d-%02d", year, month, day)
    } else {
        String.format(Locale.ROOT, "--%02d-%02d", month, day)
    }

    /** Its next occurrence on or after [today]; 29 February falls on the 28th in other years. */
    fun nextOccurrence(today: LocalDate): LocalDate {
        fun inYear(y: Int) = LocalDate.of(y, month, minOf(day, YearMonth.of(y, month).lengthOfMonth()))
        val thisYear = inYear(today.year)
        return if (thisYear.isBefore(today)) inYear(today.year + 1) else thisYear
    }

    companion object {
        /** A valid date, or null; 29 February is accepted without a year. */
        fun of(year: Int?, month: Int, day: Int): PartialDate? {
            if (month !in 1..12 || day < 1 || (year != null && year !in 1..9999)) return null
            val days = YearMonth.of(year ?: 2000, month).lengthOfMonth() // 2000 was a leap year.
            return if (day <= days) PartialDate(year, month, day) else null
        }

        private val FULL = Regex("""^(\d{4})-?(\d{2})-?(\d{2})(?:$|T)""")
        private val NO_YEAR = Regex("""^--(\d{2})-?(\d{2})$""")

        /** ISO dates as files carry them: 1990-01-15, 19900115, --01-15, --0115, 1990-01-15T00:00:00Z. */
        fun parseIso(text: String): PartialDate? {
            val t = text.trim()
            NO_YEAR.find(t)?.let { return of(null, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            FULL.find(t)?.let { return of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
            return null
        }
    }
}

/**
 * Field labels. The standard ones are stored as these keys; anything else is a custom label,
 * stored exactly as typed (or as the file had it).
 */
object Labels {
    const val MOBILE = "mobile"
    const val HOME = "home"
    const val WORK = "work"
    const val MAIN = "main"
    const val HOME_FAX = "home_fax"
    const val WORK_FAX = "work_fax"
    const val PAGER = "pager"
    const val OTHER = "other"
    const val PROFILE = "profile"
    const val BLOG = "blog"
    const val HOMEPAGE = "homepage"
    const val BIRTHDAY = "birthday"
    const val ANNIVERSARY = "anniversary"
    const val SPOUSE = "spouse"
    const val CHILD = "child"
    const val MOTHER = "mother"
    const val FATHER = "father"
    const val PARENT = "parent"
    const val BROTHER = "brother"
    const val SISTER = "sister"
    const val FRIEND = "friend"
    const val RELATIVE = "relative"
    const val MANAGER = "manager"
    const val ASSISTANT = "assistant"
    const val REFERRED_BY = "referred_by"
    const val PARTNER = "partner"
    const val DOMESTIC_PARTNER = "domestic_partner"

    val PHONE = listOf(MOBILE, WORK, HOME, MAIN, WORK_FAX, HOME_FAX, PAGER, OTHER)
    val EMAIL = listOf(HOME, WORK, OTHER)
    val ADDRESS = listOf(HOME, WORK, OTHER)
    val WEBSITE = listOf(PROFILE, BLOG, HOMEPAGE, WORK, OTHER)
    val EVENT = listOf(ANNIVERSARY, OTHER)
    val RELATION = listOf(
        SPOUSE, CHILD, MOTHER, FATHER, PARENT, BROTHER, SISTER, FRIEND, RELATIVE,
        MANAGER, ASSISTANT, REFERRED_BY, PARTNER, DOMESTIC_PARTNER,
    )

    private val NAMES = mapOf(
        MOBILE to "Mobile", HOME to "Home", WORK to "Work", MAIN to "Main", HOME_FAX to "Home fax",
        WORK_FAX to "Work fax", PAGER to "Pager", OTHER to "Other", PROFILE to "Profile", BLOG to "Blog",
        HOMEPAGE to "Home page", BIRTHDAY to "Birthday", ANNIVERSARY to "Anniversary", SPOUSE to "Spouse",
        CHILD to "Child", MOTHER to "Mother", FATHER to "Father", PARENT to "Parent", BROTHER to "Brother",
        SISTER to "Sister", FRIEND to "Friend", RELATIVE to "Relative", MANAGER to "Manager",
        ASSISTANT to "Assistant", REFERRED_BY to "Referred by", PARTNER to "Partner",
        DOMESTIC_PARTNER to "Domestic partner",
    )

    private val SYNONYMS: Map<String, String> = buildMap {
        for ((key, name) in NAMES) {
            put(squash(name), key)
            put(squash(key), key)
        }
        put("cell", MOBILE)
        put("cellular", MOBILE)
        put("cellphone", MOBILE)
        put("mobilephone", MOBILE)
        put("iphone", MOBILE)
        put("business", WORK)
        put("office", WORK)
        put("personal", HOME)
        put("fax", WORK_FAX)
        put("faxwork", WORK_FAX)
        put("businessfax", WORK_FAX)
        put("faxhome", HOME_FAX)
        put("website", HOMEPAGE)
        put("reference", REFERRED_BY)
        put("husband", SPOUSE)
        put("wife", SPOUSE)
    }

    private fun squash(text: String) = text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /** How a label reads: "Mobile", or a custom label as typed. */
    fun name(label: String): String = NAMES[label] ?: label

    /** Whether [label] is one of the standard keys (not a custom label). */
    fun isStandard(label: String): Boolean = label in NAMES

    /** A label read from a file or typed: known names ("cell", "Work Fax"…) become their key, anything else stays. */
    fun parse(text: String?, fallback: String): String {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return fallback
        return SYNONYMS[squash(trimmed)] ?: trimmed
    }
}

data class Phone(val number: String, val label: String = Labels.MOBILE, val primary: Boolean = false)

data class Email(val address: String, val label: String = Labels.HOME, val primary: Boolean = false)

data class Address(
    val street: String = "",
    val poBox: String = "",
    val neighborhood: String = "",
    val city: String = "",
    val region: String = "",
    val postcode: String = "",
    val country: String = "",
    val label: String = Labels.HOME,
) {
    val isBlank: Boolean
        get() = listOf(street, poBox, neighborhood, city, region, postcode, country).all { it.isBlank() }

    /** Postal style, one line each: street, PO box, neighbourhood, "city, region postcode", country. */
    fun formatted(): String {
        val box = poBox.trim().let { if (it.isNotEmpty() && it.all(Char::isDigit)) "PO Box $it" else it }
        val regionLine = listOf(region, postcode).filter { it.isNotBlank() }.joinToString(" ")
        val cityLine = listOf(city, regionLine).filter { it.isNotBlank() }.joinToString(", ")
        return listOf(street, box, neighborhood, cityLine, country).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    internal fun trimmed() = copy(
        street = street.trim(), poBox = poBox.trim(), neighborhood = neighborhood.trim(), city = city.trim(),
        region = region.trim(), postcode = postcode.trim(), country = country.trim(), label = label.trim(),
    )
}

data class Website(val url: String, val label: String = Labels.HOMEPAGE)

data class Event(val date: PartialDate, val label: String = Labels.BIRTHDAY)

data class Relation(val name: String, val label: String = Labels.SPOUSE)

/** One contact. Everything but [id] is saved; [id] is its row in the database. */
data class Contact(
    val id: Long = 0,
    val uid: String = "",
    val prefix: String = "",
    val givenName: String = "",
    val middleName: String = "",
    val familyName: String = "",
    val suffix: String = "",
    val phoneticGiven: String = "",
    val phoneticMiddle: String = "",
    val phoneticFamily: String = "",
    val nickname: String = "",
    val company: String = "",
    val department: String = "",
    val jobTitle: String = "",
    val phones: List<Phone> = emptyList(),
    val emails: List<Email> = emptyList(),
    val addresses: List<Address> = emptyList(),
    val websites: List<Website> = emptyList(),
    val events: List<Event> = emptyList(),
    val relations: List<Relation> = emptyList(),
    val notes: String = "",
    val labels: List<String> = emptyList(),
    val starred: Boolean = false,
    /**
     * Kept from other apps: only in this app. A contact that isn't (an open one) is also published to
     * the phone's address book, where WhatsApp and every app allowed to read contacts can see it.
     */
    val hidden: Boolean = false,
    /** When its photo (photos/<uid>.jpg) was last set; 0 without a photo. */
    val photo: Long = 0,
    val created: Long = 0,
    val updated: Long = 0,
    /** When it went to Trash; 0 for a normal contact. */
    val deleted: Long = 0,
) {
    val inTrash: Boolean get() = deleted != 0L

    val hasName: Boolean
        get() = listOf(prefix, givenName, middleName, familyName, suffix).any { it.isNotBlank() }

    /** "Dr Ada M Lovelace, PhD": the name in first-name-first order; empty without one. */
    val fullName: String
        get() {
            val name = listOf(prefix, givenName, middleName, familyName).filter { it.isNotBlank() }.joinToString(" ")
            return if (suffix.isBlank()) name else if (name.isEmpty()) suffix else "$name, $suffix"
        }

    /**
     * [name] whole in the first name, as Settings → "Full name in First name" saves it: no prefix, middle
     * or last name, or suffix split out, and the phonetic name in one piece too.
     */
    fun withWholeName(name: String = fullName): Contact = copy(
        prefix = "", givenName = name.trim(), middleName = "", familyName = "", suffix = "",
        phoneticGiven = listOf(phoneticGiven, phoneticMiddle, phoneticFamily).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" "),
        phoneticMiddle = "", phoneticFamily = "",
    )

    /** The name as the list shows it, or (without a name) the nickname, company, email or number. */
    fun displayName(lastNameFirst: Boolean = false): String {
        if (lastNameFirst && familyName.isNotBlank()) {
            val rest = listOf(prefix, givenName, middleName).filter { it.isNotBlank() }.joinToString(" ")
            val name = if (rest.isEmpty()) familyName else "$familyName, $rest"
            return if (suffix.isBlank()) name else "$name, $suffix"
        }
        return fullName.ifEmpty {
            nickname.ifBlank { company.ifBlank { emails.firstOrNull()?.address ?: phones.firstOrNull()?.number ?: "" } }
        }
    }

    val birthday: Event? get() = events.firstOrNull { it.label == Labels.BIRTHDAY }

    /** The number one-tap Call dials: the default one, else the first. */
    val callPhone: Phone? get() = phones.firstOrNull { it.primary } ?: phones.firstOrNull()

    /** The number one-tap WhatsApp opens: the default one, else the first mobile, else the first. */
    val whatsAppPhone: Phone?
        get() = phones.firstOrNull { it.primary } ?: phones.firstOrNull { it.label == Labels.MOBILE } ?: phones.firstOrNull()

    /** Nothing worth keeping (a new contact left blank). */
    val isEmpty: Boolean
        get() = !hasName && nickname.isBlank() && company.isBlank() && jobTitle.isBlank() && department.isBlank() &&
            phones.isEmpty() && emails.isEmpty() && addresses.isEmpty() && websites.isEmpty() &&
            events.isEmpty() && relations.isEmpty() && notes.isBlank()

    /** As saved: text trimmed, blank entries dropped, at most one default number and email. */
    fun cleaned(): Contact {
        var defaultPhone = false
        var defaultEmail = false
        return copy(
            prefix = prefix.trim(), givenName = givenName.trim(), middleName = middleName.trim(),
            familyName = familyName.trim(), suffix = suffix.trim(), phoneticGiven = phoneticGiven.trim(),
            phoneticMiddle = phoneticMiddle.trim(), phoneticFamily = phoneticFamily.trim(),
            nickname = nickname.trim(), company = company.trim(), department = department.trim(),
            jobTitle = jobTitle.trim(),
            phones = phones.filter { it.number.isNotBlank() }.map {
                val primary = it.primary && !defaultPhone
                if (primary) defaultPhone = true
                Phone(it.number.trim(), it.label.trim().ifEmpty { Labels.MOBILE }, primary)
            },
            emails = emails.filter { it.address.isNotBlank() }.map {
                val primary = it.primary && !defaultEmail
                if (primary) defaultEmail = true
                Email(it.address.trim(), it.label.trim().ifEmpty { Labels.HOME }, primary)
            },
            addresses = addresses.map { it.trimmed() }.filter { !it.isBlank }.map { it.copy(label = it.label.ifEmpty { Labels.HOME }) },
            websites = websites.filter { it.url.isNotBlank() }.map { Website(it.url.trim(), it.label.trim().ifEmpty { Labels.HOMEPAGE }) },
            events = events.map { it.copy(label = it.label.trim().ifEmpty { Labels.OTHER }) }.distinct(),
            relations = relations.filter { it.name.isNotBlank() }.map { Relation(it.name.trim(), it.label.trim().ifEmpty { Labels.RELATIVE }) },
            notes = notes.trim(),
            labels = labels.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() },
        )
    }
}
