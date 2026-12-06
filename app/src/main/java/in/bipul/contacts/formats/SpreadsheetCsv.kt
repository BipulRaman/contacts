package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels

/** Google Contacts' CSV layout ("Google CSV"): what contacts.google.com exports and imports. */
object GoogleCsv {

    fun write(contacts: List<Contact>): String = Csv.write(rows(contacts))

    /** The header row plus one row per contact; the Excel export uses the same layout. */
    fun rows(contacts: List<Contact>): List<List<String>> {
        fun most(count: (Contact) -> Int) = contacts.maxOfOrNull(count) ?: 0
        val emails = maxOf(1, most { it.emails.size })
        val phones = maxOf(1, most { it.phones.size })
        val addresses = most { it.addresses.size }
        val websites = most { it.websites.size }
        val relations = most { it.relations.size }
        val events = most { c -> c.events.count { it.label != Labels.BIRTHDAY } }

        val header = arrayListOf(
            "First Name", "Middle Name", "Last Name", "Phonetic First Name", "Phonetic Middle Name",
            "Phonetic Last Name", "Name Prefix", "Name Suffix", "Nickname", "File As", "Organization Name",
            "Organization Title", "Organization Department", "Birthday", "Notes", "Photo", "Labels",
        )
        for (i in 1..emails) header += listOf("E-mail $i - Label", "E-mail $i - Value")
        for (i in 1..phones) header += listOf("Phone $i - Label", "Phone $i - Value")
        for (i in 1..addresses) {
            header += listOf(
                "Address $i - Label", "Address $i - Formatted", "Address $i - Street", "Address $i - City",
                "Address $i - PO Box", "Address $i - Region", "Address $i - Postal Code", "Address $i - Country",
                "Address $i - Extended Address",
            )
        }
        for (i in 1..websites) header += listOf("Website $i - Label", "Website $i - Value")
        for (i in 1..relations) header += listOf("Relation $i - Label", "Relation $i - Value")
        for (i in 1..events) header += listOf("Event $i - Label", "Event $i - Value")

        val rows = arrayListOf<List<String>>(header)
        for (c in contacts) {
            val row = arrayListOf(
                c.givenName, c.middleName, c.familyName, c.phoneticGiven, c.phoneticMiddle, c.phoneticFamily,
                c.prefix, c.suffix, c.nickname, "", c.company, c.jobTitle, c.department,
                c.birthday?.date?.iso().orEmpty(), c.notes, "", labels(c),
            )
            for (i in 0 until emails) {
                val e = c.emails.getOrNull(i)
                row += listOf(e?.let { label(it.label, it.primary) }.orEmpty(), e?.address.orEmpty())
            }
            for (i in 0 until phones) {
                val p = c.phones.getOrNull(i)
                row += listOf(p?.let { label(it.label, it.primary) }.orEmpty(), p?.number.orEmpty())
            }
            for (i in 0 until addresses) {
                val a = c.addresses.getOrNull(i)
                row += if (a == null) {
                    List(9) { "" }
                } else {
                    listOf(
                        Labels.name(a.label), a.formatted(), a.street, a.city, a.poBox, a.region, a.postcode,
                        a.country, a.neighborhood,
                    )
                }
            }
            for (i in 0 until websites) {
                val w = c.websites.getOrNull(i)
                row += listOf(w?.let { Labels.name(it.label) }.orEmpty(), w?.url.orEmpty())
            }
            for (i in 0 until relations) {
                val r = c.relations.getOrNull(i)
                row += listOf(r?.let { Labels.name(it.label) }.orEmpty(), r?.name.orEmpty())
            }
            val otherEvents = c.events.filter { it.label != Labels.BIRTHDAY }
            for (i in 0 until events) {
                val e = otherEvents.getOrNull(i)
                row += listOf(e?.let { Labels.name(it.label) }.orEmpty(), e?.date?.iso().orEmpty())
            }
            rows += row
        }
        return rows
    }

    /** "* Mobile" marks the default number or email, as in Google's own export. */
    private fun label(label: String, primary: Boolean) = (if (primary) "* " else "") + Labels.name(label)

    /** "* myContacts" keeps imported contacts out of Google's "Other contacts"; "* starred" is a favourite. */
    private fun labels(c: Contact): String =
        (listOf("* myContacts") + (if (c.starred) listOf("* starred") else emptyList()) + c.labels).joinToString(" ::: ")
}

/** Outlook's CSV layout (Outlook.com, Microsoft 365 and Outlook for Windows). */
object OutlookCsv {

    private val HEADER = listOf(
        "First Name", "Middle Name", "Last Name", "Title", "Suffix", "Nickname", "Given Yomi", "Surname Yomi",
        "E-mail Address", "E-mail 2 Address", "E-mail 3 Address", "Home Phone", "Home Phone 2", "Business Phone",
        "Business Phone 2", "Mobile Phone", "Car Phone", "Other Phone", "Primary Phone", "Pager", "Business Fax",
        "Home Fax", "Other Fax", "Company Main Phone", "Callback", "Radio Phone", "Telex", "TTY/TDD Phone",
        "IMAddress", "Job Title", "Department", "Company", "Office Location", "Manager's Name", "Assistant's Name",
        "Assistant's Phone", "Company Yomi", "Business Street", "Business City", "Business State",
        "Business Postal Code", "Business Country/Region", "Home Street", "Home City", "Home State",
        "Home Postal Code", "Home Country/Region", "Other Street", "Other City", "Other State", "Other Postal Code",
        "Other Country/Region", "Personal Web Page", "Spouse", "Schools", "Hobby", "Location", "Web Page",
        "Birthday", "Anniversary", "Notes", "Categories",
    )

    /** With a byte-order mark, so Outlook and Excel read the file as UTF-8. */
    fun write(contacts: List<Contact>): String = "\uFEFF" + Csv.write(listOf(HEADER) + contacts.map(::row))

    private fun row(c: Contact): List<String> {
        val cells = HashMap<String, String>()
        // Anything without a column of its own is kept in Notes rather than dropped.
        val extra = ArrayList<String>()
        fun put(column: String, value: String): Boolean {
            if (!cells[column].isNullOrEmpty()) return false
            cells[column] = value
            return true
        }
        put("First Name", c.givenName)
        put("Middle Name", c.middleName)
        put("Last Name", c.familyName)
        put("Title", c.prefix)
        put("Suffix", c.suffix)
        put("Nickname", c.nickname)
        put("Given Yomi", c.phoneticGiven)
        put("Surname Yomi", c.phoneticFamily)
        put("Job Title", c.jobTitle)
        put("Department", c.department)
        put("Company", c.company)
        c.emails.forEachIndexed { i, e ->
            val column = listOf("E-mail Address", "E-mail 2 Address", "E-mail 3 Address").getOrNull(i)
            if (column == null || !put(column, e.address)) extra += "Email (${Labels.name(e.label)}): ${e.address}"
        }
        for (p in c.phones) {
            val columns = when (p.label) {
                Labels.MOBILE -> listOf("Mobile Phone")
                Labels.HOME -> listOf("Home Phone", "Home Phone 2")
                Labels.WORK -> listOf("Business Phone", "Business Phone 2")
                Labels.MAIN -> listOf("Primary Phone", "Company Main Phone")
                Labels.HOME_FAX -> listOf("Home Fax")
                Labels.WORK_FAX -> listOf("Business Fax")
                Labels.PAGER -> listOf("Pager")
                "Car" -> listOf("Car Phone")
                "Assistant" -> listOf("Assistant's Phone")
                "Callback" -> listOf("Callback")
                "Radio" -> listOf("Radio Phone")
                "Telex" -> listOf("Telex")
                "TTY/TDD" -> listOf("TTY/TDD Phone")
                "Other fax" -> listOf("Other Fax")
                else -> emptyList()
            } + "Other Phone"
            if (columns.none { put(it, p.number) }) extra += "${Labels.name(p.label)}: ${p.number}"
        }
        for (a in c.addresses) {
            val prefix = when (a.label) {
                Labels.HOME -> "Home"
                Labels.WORK -> "Business"
                else -> "Other"
            }
            val box = a.poBox.takeIf { it.isNotBlank() }?.let { if (it.all(Char::isDigit)) "PO Box $it" else it }
            val street = listOfNotNull(a.street, box, a.neighborhood).filter { it.isNotBlank() }.joinToString("\n")
            val taken = listOf("Street", "City", "State", "Postal Code", "Country/Region").any { !cells["$prefix $it"].isNullOrEmpty() }
            if (taken) {
                extra += "Address (${Labels.name(a.label)}): ${a.formatted().replace("\n", ", ")}"
            } else {
                put("$prefix Street", street)
                put("$prefix City", a.city)
                put("$prefix State", a.region)
                put("$prefix Postal Code", a.postcode)
                put("$prefix Country/Region", a.country)
            }
        }
        for (w in c.websites) {
            val first = if (w.label == Labels.WORK || w.label == Labels.OTHER) "Web Page" else "Personal Web Page"
            val second = if (first == "Web Page") "Personal Web Page" else "Web Page"
            if (!put(first, w.url) && !put(second, w.url)) extra += "Website (${Labels.name(w.label)}): ${w.url}"
        }
        for (e in c.events) {
            val column = when (e.label) {
                Labels.BIRTHDAY -> "Birthday"
                Labels.ANNIVERSARY -> "Anniversary"
                else -> null
            }
            // ISO dates (1990-01-15) read the same whatever the PC's date format; Outlook needs a year.
            if (column == null || e.date.year == null || !put(column, e.date.iso())) {
                extra += "${Labels.name(e.label)}: ${e.date.iso()}"
            }
        }
        for (r in c.relations) {
            val column = when (r.label) {
                Labels.SPOUSE -> "Spouse"
                Labels.MANAGER -> "Manager's Name"
                Labels.ASSISTANT -> "Assistant's Name"
                else -> null
            }
            if (column == null || !put(column, r.name)) extra += "${Labels.name(r.label)}: ${r.name}"
        }
        cells["Notes"] = (listOf(c.notes) + extra).filter { it.isNotBlank() }.joinToString("\n")
        cells["Categories"] = c.labels.joinToString(";")
        return HEADER.map { cells[it].orEmpty() }
    }
}
