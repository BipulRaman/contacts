package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Website
import java.util.Base64
import java.util.Locale

/** LDIF address books (RFC 2849), as Thunderbird, Apple's Contacts and LDAP directories write them. */
object Ldif {

    fun read(text: String): List<ParsedContact> {
        val records = ArrayList<List<Pair<String, Any>>>()
        var record = ArrayList<Pair<String, Any>>()
        for (line in unfold(text)) {
            if (line.isBlank()) {
                if (record.isNotEmpty()) records += record
                record = ArrayList()
                continue
            }
            if (line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).substringBefore(';').trim().lowercase(Locale.ROOT)
            val rest = line.substring(colon + 1)
            val value: Any = when {
                rest.startsWith(":") -> runCatching { Base64.getMimeDecoder().decode(rest.substring(1).trim()) }.getOrNull() ?: continue
                rest.startsWith("<") -> continue // A URL to fetch: not followed, the app has no internet access.
                else -> rest.trim()
            }
            record += name to value
        }
        if (record.isNotEmpty()) records += record
        return records.mapNotNull(::contact)
    }

    private fun unfold(text: String): List<String> {
        val lines = ArrayList<String>()
        for (line in text.split("\r\n", "\n", "\r")) {
            if (line.startsWith(" ") && lines.isNotEmpty()) lines[lines.lastIndex] = lines.last() + line.substring(1) else lines += line
        }
        return lines
    }

    private fun contact(record: List<Pair<String, Any>>): ParsedContact? {
        fun text(v: Any) = if (v is ByteArray) String(v, Charsets.UTF_8) else v as String
        if (record.any { (k, v) -> k == "objectclass" && text(v).lowercase(Locale.ROOT).startsWith("groupof") }) return null
        if (record.none { it.first != "dn" && it.first != "objectclass" && it.first != "changetype" }) return null
        val b = ContactBuilder()
        val home = HashMap<String, String>()
        val work = HashMap<String, String>()
        var birthYear: Int? = null
        var birthMonth: Int? = null
        var birthDay: String? = null
        for ((key, raw) in record) {
            if (key == "jpegphoto" || key == "photo") {
                if (raw is ByteArray && b.photo == null) b.photo = raw
                continue
            }
            val v = text(raw).trim()
            if (v.isEmpty()) continue
            when (key) {
                "cn", "displayname" -> if (b.fullName.isEmpty()) b.fullName = v
                "givenname" -> b.given = v
                "sn", "surname" -> b.family = v
                "mozillanickname", "xmozillanickname", "nickname" -> b.nickname = v
                "mail" -> b.emails += Email(v, Labels.HOME)
                "mozillasecondemail", "xmozillasecondemail" -> b.emails += Email(v, Labels.OTHER)
                "telephonenumber" -> b.phones += Phone(v, Labels.WORK)
                "homephone" -> b.phones += Phone(v, Labels.HOME)
                "mobile", "cellphone", "mobiletelephonenumber" -> b.phones += Phone(v, Labels.MOBILE)
                "pager", "pagerphone" -> b.phones += Phone(v, Labels.PAGER)
                "facsimiletelephonenumber", "fax" -> b.phones += Phone(v, Labels.WORK_FAX)
                "mozillahomestreet", "homestreet" -> home.append("street", v)
                "mozillahomestreet2" -> home.append("street", v)
                "homepostaladdress" -> home.append("street", v.replace("$", "\n"))
                "mozillahomelocalityname" -> home["city"] = v
                "mozillahomestate" -> home["region"] = v
                "mozillahomepostalcode" -> home["postcode"] = v
                "mozillahomecountryname" -> home["country"] = v
                "street", "streetaddress" -> work.append("street", v)
                "mozillaworkstreet2" -> work.append("street", v)
                "postaladdress" -> if (work["street"].isNullOrEmpty()) work["street"] = v.replace("$", "\n")
                "postofficebox" -> work["poBox"] = v
                "l", "locality" -> work["city"] = v
                "st" -> work["region"] = v
                "postalcode" -> work["postcode"] = v
                "c", "co", "countryname" -> work["country"] = v
                "title" -> b.jobTitle = v
                "ou", "department" -> b.department = v
                "o", "company" -> b.company = v
                "mozillaworkurl", "workurl" -> b.websites += Website(v, Labels.WORK)
                "mozillahomeurl", "homeurl", "labeleduri", "url" -> b.websites += Website(v.substringBefore(' '), Labels.HOMEPAGE)
                "birthyear" -> birthYear = v.toIntOrNull()
                "birthmonth" -> birthMonth = v.toIntOrNull()
                "birthday" -> birthDay = v
                "description", "note", "notes" -> b.notes += v
                "mozillacustom1", "mozillacustom2", "mozillacustom3", "mozillacustom4" -> b.notes += "Custom ${key.last()}: $v"
            }
        }
        val day = birthDay
        val month = birthMonth
        if (day != null) {
            val date = if (month != null && day.toIntOrNull() != null) PartialDate.of(birthYear, month, day.toInt()) else Dates.parse(day)
            date?.let { b.events += Event(it, Labels.BIRTHDAY) }
        }
        listOf(home to Labels.HOME, work to Labels.WORK).forEach { (parts, label) ->
            if (parts.values.any { it.isNotBlank() }) {
                b.addresses += Address(
                    street = parts["street"].orEmpty(), poBox = parts["poBox"].orEmpty(), city = parts["city"].orEmpty(),
                    region = parts["region"].orEmpty(), postcode = parts["postcode"].orEmpty(),
                    country = parts["country"].orEmpty(), label = label,
                )
            }
        }
        // Thunderbird's dn and cn repeat the name; without givenName/sn the cn is split into first and last name.
        return b.build()
    }

    private fun HashMap<String, String>.append(key: String, value: String) {
        this[key] = listOfNotNull(this[key], value).filter { it.isNotBlank() }.joinToString("\n")
    }

    fun write(contacts: List<Contact>): String = buildString {
        for (c in contacts) {
            val name = c.displayName()
            val mail = c.emails.firstOrNull()?.address
            line("dn", "cn=" + dnValue(name) + (mail?.let { ",mail=" + dnValue(it) } ?: ""))
            for (cls in listOf("top", "person", "organizationalPerson", "inetOrgPerson", "mozillaAbPersonAlpha")) line("objectclass", cls)
            val extra = ArrayList<String>()
            attr("givenName", c.givenName)
            attr("sn", c.familyName)
            attr("cn", name)
            attr("mozillaNickname", c.nickname)
            c.emails.forEachIndexed { i, e ->
                when (i) {
                    0 -> attr("mail", e.address)
                    1 -> attr("mozillaSecondEmail", e.address)
                    else -> extra += "Email (${Labels.name(e.label)}): ${e.address}"
                }
            }
            val used = HashSet<String>()
            for (p in c.phones) {
                val key = when (p.label) {
                    Labels.WORK, Labels.MAIN -> "telephoneNumber"
                    Labels.HOME -> "homePhone"
                    Labels.MOBILE -> "mobile"
                    Labels.PAGER -> "pager"
                    Labels.WORK_FAX, Labels.HOME_FAX -> "facsimiletelephonenumber"
                    else -> null
                }
                if (key != null && used.add(key)) attr(key, p.number) else extra += "${Labels.name(p.label)}: ${p.number}"
            }
            var homeDone = false
            var workDone = false
            for (a in c.addresses) {
                val lines = listOf(a.street, a.poBox, a.neighborhood).flatMap { it.split("\n") }.filter { it.isNotBlank() }
                when {
                    a.label == Labels.HOME && !homeDone -> {
                        homeDone = true
                        attr("mozillaHomeStreet", lines.getOrElse(0) { "" })
                        attr("mozillaHomeStreet2", lines.drop(1).joinToString(", "))
                        attr("mozillaHomeLocalityName", a.city)
                        attr("mozillaHomeState", a.region)
                        attr("mozillaHomePostalCode", a.postcode)
                        attr("mozillaHomeCountryName", a.country)
                    }
                    a.label != Labels.HOME && !workDone -> {
                        workDone = true
                        attr("street", lines.getOrElse(0) { "" })
                        attr("mozillaWorkStreet2", lines.drop(1).joinToString(", "))
                        attr("l", a.city)
                        attr("st", a.region)
                        attr("postalCode", a.postcode)
                        attr("c", a.country)
                    }
                    else -> extra += "Address (${Labels.name(a.label)}): ${a.formatted().replace("\n", ", ")}"
                }
            }
            attr("title", c.jobTitle)
            attr("department", c.department)
            attr("company", c.company)
            c.websites.firstOrNull { it.label == Labels.WORK }?.let { attr("mozillaWorkUrl", it.url) }
            c.websites.firstOrNull { it.label != Labels.WORK }?.let { attr("mozillaHomeUrl", it.url) }
            c.websites.filter { it.label == Labels.WORK }.drop(1).forEach { extra += "Website: ${it.url}" }
            c.websites.filter { it.label != Labels.WORK }.drop(1).forEach { extra += "Website: ${it.url}" }
            c.birthday?.date?.let { d ->
                d.year?.let { attr("birthyear", it.toString()) }
                attr("birthmonth", String.format(Locale.ROOT, "%02d", d.month))
                attr("birthday", String.format(Locale.ROOT, "%02d", d.day))
            }
            c.events.filter { it.label != Labels.BIRTHDAY }.forEach { extra += "${Labels.name(it.label)}: ${it.date.iso()}" }
            c.relations.forEach { extra += "${Labels.name(it.label)}: ${it.name}" }
            attr("description", (listOf(c.notes) + extra).filter { it.isNotBlank() }.joinToString("\n"))
            append('\n')
        }
    }

    private fun StringBuilder.attr(name: String, value: String) {
        if (value.isNotBlank()) line(name, value)
    }

    /** Plain text as is; anything else (non-ASCII, line breaks, leading space or colon) base64-encoded. */
    private fun StringBuilder.line(name: String, value: String) {
        val safe = value.all { it.code in 32..126 } && !value.startsWith(" ") && !value.startsWith(":") &&
            !value.startsWith("<") && !value.endsWith(" ")
        val text = if (safe) "$name: $value" else "$name:: " + Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
        // Lines are folded at 76 characters; continuations start with a space.
        append(text.take(76))
        text.drop(76).chunked(75).forEach { append("\n ").append(it) }
        append('\n')
    }

    /** An RDN value with its special characters escaped (RFC 4514). */
    private fun dnValue(value: String): String = buildString {
        value.forEachIndexed { i, ch ->
            val special = ch in ",+\"\\<>;=" || (i == 0 && (ch == '#' || ch == ' ')) || (i == value.lastIndex && ch == ' ')
            if (special) append('\\')
            append(ch)
        }
    }
}
