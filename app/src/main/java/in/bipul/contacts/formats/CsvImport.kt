package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import java.util.Locale

/**
 * Reads contacts from spreadsheet rows (CSV or Excel), whichever app wrote them — Google Contacts
 * (old and new), Outlook, Thunderbird, Yahoo or a hand-made sheet: the header row says what each
 * column holds. Unknown columns are kept in the notes; a sheet without a header is read by
 * recognising numbers and emails.
 */
object CsvImport {

    enum class Flavor { GOOGLE, OUTLOOK, OTHER }

    class Result(val flavor: Flavor, val contacts: List<ParsedContact>)

    fun read(rows: List<List<String>>): Result {
        if (rows.isEmpty()) return Result(Flavor.OTHER, emptyList())
        val header = rows.first()
        val columns = header.map(::column).toMutableList()
        val recognised = columns.count { it !is Column.Unknown }
        if (recognised == 0 || header.any { looksLikePhone(it) || EMAIL.matches(it.trim()) }) {
            return Result(Flavor.OTHER, readUntitled(rows))
        }
        val fields = columns.filterIsInstance<Column.Simple>().map { it.field }.toSet()
        // Thunderbird's "Birth Day" is the day of the month next to "Birth Month" and "Birth Year".
        if (Field.BIRTH_MONTH in fields || Field.BIRTH_YEAR in fields) {
            columns.replaceAll { if (it == Column.Simple(Field.BIRTHDAY)) Column.Simple(Field.BIRTH_DAY) else it }
        }
        // Outlook's "Title" is Mr/Ms… when the sheet also has a "Job Title".
        val titleIsPrefix = Field.JOB_TITLE in fields
        val contacts = rows.drop(1).mapNotNull { readRow(it, columns, titleIsPrefix) }
        return Result(flavor(header, columns), contacts)
    }

    private fun flavor(header: List<String>, columns: List<Column>): Flavor {
        val squashed = header.map(::squash).toSet()
        return when {
            columns.any { it is Column.Numbered } && ("labels" in squashed || "groupmembership" in squashed) -> Flavor.GOOGLE
            "emailaddress" in squashed && ("businessphone" in squashed || "mobilephone" in squashed) -> Flavor.OUTLOOK
            else -> Flavor.OTHER
        }
    }

    private enum class Field {
        GIVEN, MIDDLE, FAMILY, PREFIX, SUFFIX, NICKNAME, PHONETIC_GIVEN, PHONETIC_MIDDLE, PHONETIC_FAMILY,
        FULL_NAME, COMPANY, JOB_TITLE, DEPARTMENT, TITLE, NOTES, BIRTHDAY, ANNIVERSARY, BIRTH_YEAR,
        BIRTH_MONTH, BIRTH_DAY, LABELS, STARRED,
    }

    private enum class Part { STREET, PO_BOX, NEIGHBORHOOD, CITY, REGION, POSTCODE, COUNTRY }

    private enum class Kind { EMAIL, PHONE, ADDRESS, WEBSITE, RELATION, EVENT, CUSTOM, IM, ORGANIZATION }

    private sealed interface Column {
        data class Simple(val field: Field) : Column
        data class FixedPhone(val label: String, val primary: Boolean = false) : Column
        data class FixedEmail(val label: String) : Column
        data class FixedWebsite(val label: String) : Column
        data class FixedRelation(val label: String) : Column
        data class AddressPart(val label: String, val part: Part) : Column
        data class Numbered(val kind: Kind, val n: Int, val part: String) : Column
        data class Unknown(val header: String) : Column
        data object Skip : Column
    }

    private fun squash(header: String) = header.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private val NUMBERED = Regex(
        """^(e-?mail|phone|address|website|relation|event|custom field|im|organi[sz]ation) (\d+) - (.+)$""",
        RegexOption.IGNORE_CASE,
    )

    private fun column(header: String): Column {
        val trimmed = header.trim().removePrefix("\uFEFF")
        NUMBERED.matchEntire(trimmed)?.let { m ->
            val kind = when (m.groupValues[1].lowercase(Locale.ROOT).replace("-", "")) {
                "email" -> Kind.EMAIL
                "phone" -> Kind.PHONE
                "address" -> Kind.ADDRESS
                "website" -> Kind.WEBSITE
                "relation" -> Kind.RELATION
                "event" -> Kind.EVENT
                "custom field" -> Kind.CUSTOM
                "im" -> Kind.IM
                else -> Kind.ORGANIZATION
            }
            return Column.Numbered(kind, m.groupValues[2].toInt(), m.groupValues[3].trim().lowercase(Locale.ROOT))
        }
        val key = squash(trimmed)
        if (key.isEmpty()) return Column.Skip
        return KNOWN[key] ?: guess(key, trimmed)
    }

    /** Headers nobody standardised ("Mobile No.", "Email ID", "Customer Name"…), by the words in them. */
    private fun guess(key: String, header: String): Column {
        val work = listOf("work", "office", "business").any { it in key }
        return when {
            "fax" in key -> Column.FixedPhone(if ("home" in key) Labels.HOME_FAX else Labels.WORK_FAX)
            listOf("mobile", "cell", "phone", "whatsapp", "contactno", "number").any { it in key } ->
                Column.FixedPhone(if (work) Labels.WORK else if ("home" in key) Labels.HOME else Labels.MOBILE)
            "mail" in key -> Column.FixedEmail(if (work) Labels.WORK else Labels.HOME)
            "birth" in key || key == "dob" -> Column.Simple(Field.BIRTHDAY)
            "address" in key -> Column.AddressPart(if (work) Labels.WORK else Labels.HOME, Part.STREET)
            "company" in key || "organi" in key -> Column.Simple(Field.COMPANY)
            "firstname" in key || "givenname" in key -> Column.Simple(Field.GIVEN)
            "lastname" in key || "surname" in key -> Column.Simple(Field.FAMILY)
            "name" in key -> Column.Simple(Field.FULL_NAME)
            "note" in key || "remark" in key || "comment" in key -> Column.Simple(Field.NOTES)
            else -> Column.Unknown(header.trim())
        }
    }

    private val KNOWN: Map<String, Column> = buildMap {
        fun add(column: Column, vararg names: String) = names.forEach { put(it, column) }
        add(Column.Simple(Field.GIVEN), "firstname", "givenname", "first", "forename", "fname")
        add(Column.Simple(Field.MIDDLE), "middlename", "additionalname", "middle", "middlenames")
        add(Column.Simple(Field.FAMILY), "lastname", "familyname", "surname", "last", "lname")
        add(Column.Simple(Field.PREFIX), "nameprefix", "prefix", "salutation", "honorific")
        add(Column.Simple(Field.SUFFIX), "namesuffix", "suffix")
        add(Column.Simple(Field.NICKNAME), "nickname", "nick", "shortname")
        add(Column.Simple(Field.PHONETIC_GIVEN), "phoneticfirstname", "givennameyomi", "givenyomi", "firstnameyomi")
        add(Column.Simple(Field.PHONETIC_MIDDLE), "phoneticmiddlename", "additionalnameyomi", "middlenameyomi")
        add(Column.Simple(Field.PHONETIC_FAMILY), "phoneticlastname", "familynameyomi", "surnameyomi", "lastnameyomi")
        add(Column.Simple(Field.FULL_NAME), "name", "fullname", "displayname", "contactname", "contact", "naam")
        add(
            Column.Simple(Field.COMPANY), "organizationname", "organisationname", "organization", "organisation",
            "company", "companyname", "org", "employer",
        )
        add(
            Column.Simple(Field.JOB_TITLE), "organizationtitle", "organisationtitle", "jobtitle", "position",
            "designation", "occupation", "profession",
        )
        add(Column.Simple(Field.DEPARTMENT), "organizationdepartment", "organisationdepartment", "department", "dept")
        add(Column.Simple(Field.TITLE), "title")
        add(Column.Simple(Field.NOTES), "notes", "note", "comments", "comment", "description", "remarks", "remark", "memo")
        add(Column.Simple(Field.BIRTHDAY), "birthday", "birthdate", "dateofbirth", "dob", "bday")
        add(Column.Simple(Field.ANNIVERSARY), "anniversary", "weddinganniversary")
        add(Column.Simple(Field.BIRTH_YEAR), "birthyear")
        add(Column.Simple(Field.BIRTH_MONTH), "birthmonth")
        add(Column.Simple(Field.LABELS), "labels", "groupmembership", "categories", "category", "groups", "group", "tags")
        add(Column.Simple(Field.STARRED), "starred", "favorite", "favourite", "favorites", "favourites")
        add(
            Column.FixedPhone(Labels.MOBILE), "mobilephone", "mobile", "mobilenumber", "mobileno", "cell", "cellphone",
            "cellular", "cellnumber", "phone", "phonenumber", "phoneno", "telephone", "telephonenumber", "tel",
            "number", "contactnumber", "contactno", "whatsapp", "whatsappnumber", "whatsappno", "yahoophone",
        )
        add(Column.FixedPhone(Labels.HOME), "homephone", "homephone2", "homenumber", "home", "landline")
        add(Column.FixedPhone(Labels.WORK), "businessphone", "businessphone2", "workphone", "worknumber", "officephone", "work")
        add(Column.FixedPhone(Labels.MAIN, primary = true), "primaryphone", "primary")
        add(Column.FixedPhone(Labels.MAIN), "companymainphone", "mainphone")
        add(Column.FixedPhone(Labels.OTHER), "otherphone", "other")
        add(Column.FixedPhone(Labels.PAGER), "pager", "pagernumber")
        add(Column.FixedPhone(Labels.WORK_FAX), "businessfax", "workfax", "fax", "faxnumber")
        add(Column.FixedPhone(Labels.HOME_FAX), "homefax")
        add(Column.FixedPhone("Other fax"), "otherfax")
        add(Column.FixedPhone("Car"), "carphone")
        add(Column.FixedPhone("Assistant"), "assistantsphone", "assistantphone")
        add(Column.FixedPhone("Callback"), "callback")
        add(Column.FixedPhone("Radio"), "radiophone")
        add(Column.FixedPhone("Telex"), "telex")
        add(Column.FixedPhone("TTY/TDD"), "ttytddphone")
        add(Column.FixedPhone("ISDN"), "isdn")
        add(
            Column.FixedEmail(Labels.HOME), "email", "emailaddress", "mail", "primaryemail", "emailid", "homeemail",
            "personalemail", "email1",
        )
        add(
            Column.FixedEmail(Labels.OTHER), "email2address", "email3address", "secondaryemail", "otheremail",
            "email2", "email3", "alternateemail1", "alternateemail2", "alternateemail",
        )
        add(Column.FixedEmail(Labels.WORK), "workemail", "businessemail", "officeemail")
        add(
            Column.FixedWebsite(Labels.HOMEPAGE), "webpage", "website", "url", "web", "homepage", "personalwebpage",
            "personalwebsite", "webpage1",
        )
        add(Column.FixedWebsite(Labels.WORK), "businesswebpage", "businesswebsite", "workwebpage", "workurl", "webpage2")
        add(Column.FixedRelation(Labels.SPOUSE), "spouse", "spousename")
        add(Column.FixedRelation(Labels.PARTNER), "partner")
        add(Column.FixedRelation(Labels.CHILD), "children", "child")
        add(Column.FixedRelation(Labels.MANAGER), "managersname", "manager", "managername")
        add(Column.FixedRelation(Labels.ASSISTANT), "assistantsname", "assistant", "assistantname")
        add(Column.FixedRelation(Labels.REFERRED_BY), "referredby")
        for ((prefix, label) in listOf("home" to Labels.HOME, "business" to Labels.WORK, "work" to Labels.WORK, "other" to Labels.OTHER)) {
            add(
                Column.AddressPart(label, Part.STREET), "${prefix}street", "${prefix}street2", "${prefix}street3",
                "${prefix}address", "${prefix}address2", "${prefix}addressline1", "${prefix}addressline2",
            )
            add(Column.AddressPart(label, Part.PO_BOX), "${prefix}addresspobox", "${prefix}pobox")
            add(Column.AddressPart(label, Part.CITY), "${prefix}city", "${prefix}town")
            add(Column.AddressPart(label, Part.REGION), "${prefix}state", "${prefix}region", "${prefix}province", "${prefix}county")
            add(
                Column.AddressPart(label, Part.POSTCODE), "${prefix}postalcode", "${prefix}zipcode", "${prefix}zip",
                "${prefix}postcode",
            )
            add(Column.AddressPart(label, Part.COUNTRY), "${prefix}countryregion", "${prefix}country")
        }
        add(Column.AddressPart(Labels.WORK, Part.STREET), "officeaddress")
        add(
            Column.AddressPart(Labels.HOME, Part.STREET), "address", "street", "streetaddress", "address1",
            "addressline1", "address2", "addressline2",
        )
        add(Column.AddressPart(Labels.HOME, Part.NEIGHBORHOOD), "neighborhood", "neighbourhood", "area", "locality")
        add(Column.AddressPart(Labels.HOME, Part.CITY), "city", "town")
        add(Column.AddressPart(Labels.HOME, Part.REGION), "state", "province", "region", "county")
        add(Column.AddressPart(Labels.HOME, Part.POSTCODE), "zip", "zipcode", "postalcode", "postcode", "pincode", "pin")
        add(Column.AddressPart(Labels.HOME, Part.COUNTRY), "country", "countryregion")
        add(
            Column.Skip, "fileas", "photo", "emailtype", "email2type", "email3type", "emaildisplayname",
            "email2displayname", "email3displayname", "initials", "gender", "language", "priority", "private",
            "sensitivity", "mileage", "billinginformation", "directoryserver", "internetfreebusy", "keywords",
            "account", "user1", "user2", "user3", "user4", "governmentidnumber", "organizationalidnumber",
            "location", "officelocation", "schools", "screenname", "companyyomi", "distributionlists",
        )
    }

    private val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""")
    private val PHONE = Regex("""^\+?[\d\s().\-/]{6,}$""")
    private val PREFIX_LIKE = Regex(
        """^(mr|mrs|ms|miss|mx|dr|prof|sir|dame|rev|fr|shri|smt|sri|kumari|herr|frau|mme|mlle|sr|sra|srta)\.?$""",
        RegexOption.IGNORE_CASE,
    )
    private val TRUE = setOf("1", "true", "yes", "y", "x", "*", "starred")

    private fun looksLikePhone(text: String): Boolean {
        val t = text.trim()
        return PHONE.matches(t) && t.count(Char::isDigit) in 6..15
    }

    /** Google puts several values of one label in a cell, separated by " ::: ". */
    private fun values(cell: String?): List<String> =
        cell.orEmpty().split(":::").map { it.trim() }.filter { it.isNotEmpty() }

    private fun groups(cell: String): List<String> = when {
        ":::" in cell -> cell.split(":::")
        ";" in cell -> cell.split(";")
        else -> cell.split(",")
    }

    private fun readRow(row: List<String>, columns: List<Column>, titleIsPrefix: Boolean): ParsedContact? {
        val b = ContactBuilder()
        val numbered = LinkedHashMap<Pair<Kind, Int>, MutableMap<String, String>>()
        val addresses = LinkedHashMap<String, MutableMap<Part, MutableList<String>>>()
        var birthYear: Int? = null
        var birthMonth: Int? = null
        var birthDay: Int? = null
        for ((i, column) in columns.withIndex()) {
            val value = row.getOrNull(i)?.trim().orEmpty()
            if (value.isEmpty()) continue
            when (column) {
                is Column.Simple -> when (column.field) {
                    Field.GIVEN -> b.given = value
                    Field.MIDDLE -> b.middle = value
                    Field.FAMILY -> b.family = value
                    Field.PREFIX -> b.prefix = value
                    Field.SUFFIX -> b.suffix = value
                    Field.NICKNAME -> b.nickname = value
                    Field.PHONETIC_GIVEN -> b.phoneticGiven = value
                    Field.PHONETIC_MIDDLE -> b.phoneticMiddle = value
                    Field.PHONETIC_FAMILY -> b.phoneticFamily = value
                    Field.FULL_NAME -> if (b.fullName.isEmpty()) b.fullName = value
                    Field.COMPANY -> b.company = value
                    Field.JOB_TITLE -> b.jobTitle = value
                    Field.DEPARTMENT -> b.department = value
                    Field.TITLE -> if (titleIsPrefix || PREFIX_LIKE.matches(value)) b.prefix = value else b.jobTitle = value
                    Field.NOTES -> b.notes += value
                    Field.BIRTHDAY -> Dates.parse(value)?.let { b.events += Event(it, Labels.BIRTHDAY) }
                    Field.ANNIVERSARY -> Dates.parse(value)?.let { b.events += Event(it, Labels.ANNIVERSARY) }
                    Field.BIRTH_YEAR -> birthYear = value.toIntOrNull()
                    Field.BIRTH_MONTH -> birthMonth = value.toIntOrNull()
                    Field.BIRTH_DAY -> birthDay = value.toIntOrNull()
                    Field.LABELS -> groups(value).forEach(b::addGroup)
                    Field.STARRED -> if (value.lowercase(Locale.ROOT) in TRUE) b.starred = true
                }
                is Column.FixedPhone -> values(value).forEach { b.phones += Phone(it, column.label, column.primary) }
                is Column.FixedEmail -> values(value).forEach { b.emails += Email(it, column.label) }
                is Column.FixedWebsite -> values(value).forEach { b.websites += Website(it, column.label) }
                is Column.FixedRelation -> values(value).forEach { b.relations += Relation(it, column.label) }
                is Column.AddressPart -> addresses.getOrPut(column.label) { HashMap() }.getOrPut(column.part) { ArrayList() } += value
                is Column.Numbered -> numbered.getOrPut(column.kind to column.n) { HashMap() }[column.part] = value
                is Column.Unknown -> b.notes += "${column.header}: $value"
                Column.Skip -> Unit
            }
        }
        val month = birthMonth
        val day = birthDay
        if (month != null && day != null) PartialDate.of(birthYear, month, day)?.let { b.events += Event(it, Labels.BIRTHDAY) }
        for ((label, parts) in addresses) {
            fun part(p: Part) = parts[p].orEmpty().joinToString("\n")
            b.addresses += Address(
                street = part(Part.STREET), poBox = part(Part.PO_BOX), neighborhood = part(Part.NEIGHBORHOOD),
                city = part(Part.CITY), region = part(Part.REGION), postcode = part(Part.POSTCODE),
                country = part(Part.COUNTRY), label = label,
            )
        }
        numbered.entries.sortedWith(compareBy({ it.key.first.ordinal }, { it.key.second }))
            .forEach { (key, parts) -> addNumbered(b, key.first, parts) }
        return b.build()
    }

    /** Google's "Phone 1 - Label" / "Phone 1 - Value" pairs; "* Mobile" marks the default one. */
    private fun addNumbered(b: ContactBuilder, kind: Kind, parts: Map<String, String>) {
        val rawLabel = (parts["label"] ?: parts["type"])?.trim()
        val primary = rawLabel?.startsWith("*") == true
        val label = rawLabel?.removePrefix("*")?.trim()
        when (kind) {
            Kind.PHONE -> values(parts["value"]).forEach { b.phones += Phone(it, Labels.parse(label, Labels.MOBILE), primary) }
            Kind.EMAIL -> values(parts["value"]).forEach { b.emails += Email(it, Labels.parse(label, Labels.HOME), primary) }
            Kind.WEBSITE -> values(parts["value"]).forEach { b.websites += Website(it, Labels.parse(label, Labels.HOMEPAGE)) }
            Kind.RELATION -> values(parts["value"]).forEach { b.relations += Relation(it, Labels.parse(label, Labels.OTHER)) }
            Kind.EVENT -> values(parts["value"]).forEach { text ->
                Dates.parse(text)?.let { b.events += Event(it, Labels.parse(label, Labels.OTHER)) }
            }
            Kind.ADDRESS -> {
                val structured = listOf("street", "city", "po box", "region", "postal code", "country", "extended address")
                    .any { !parts[it].isNullOrBlank() }
                val address = if (structured) {
                    Address(
                        street = parts["street"].orEmpty(), poBox = parts["po box"].orEmpty(),
                        neighborhood = parts["extended address"].orEmpty(), city = parts["city"].orEmpty(),
                        region = parts["region"].orEmpty(), postcode = parts["postal code"].orEmpty(),
                        country = parts["country"].orEmpty(),
                    )
                } else {
                    Address(street = parts["formatted"].orEmpty())
                }
                b.addresses += address.copy(label = Labels.parse(label, Labels.HOME))
            }
            Kind.CUSTOM -> parts["value"]?.let { b.notes += listOfNotNull(label, it).joinToString(": ") }
            Kind.IM -> parts["value"]?.let { b.notes += "${parts["service"] ?: label ?: "IM"}: $it" }
            Kind.ORGANIZATION -> {
                parts["name"]?.let { if (b.company.isEmpty()) b.company = it }
                parts["title"]?.let { if (b.jobTitle.isEmpty()) b.jobTitle = it }
                parts["department"]?.let { if (b.department.isEmpty()) b.department = it }
            }
        }
    }

    /** No header: numbers and emails are recognised, the first other text is the name, the rest notes. */
    private fun readUntitled(rows: List<List<String>>): List<ParsedContact> {
        fun hasDetails(row: List<String>) = row.any { looksLikePhone(it) || EMAIL.matches(it.trim()) }
        // An unrecognised header row ("Naam, Mob") has no number or email while the data rows do.
        val data = if (!hasDetails(rows.first()) && rows.drop(1).any(::hasDetails)) rows.drop(1) else rows
        return data.mapNotNull { row ->
            val b = ContactBuilder()
            for (cell in row.map { it.trim() }.filter { it.isNotEmpty() }) {
                when {
                    EMAIL.matches(cell) -> b.emails += Email(cell)
                    looksLikePhone(cell) -> b.phones += Phone(cell)
                    b.fullName.isEmpty() -> b.fullName = cell
                    else -> b.notes += cell
                }
            }
            b.build()
        }
    }
}
