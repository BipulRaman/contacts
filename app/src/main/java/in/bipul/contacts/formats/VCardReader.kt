package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale

/** One vCard property line: `group.NAME;PARAM=value:value`. */
internal class VProp(val group: String, val name: String, val params: Map<String, List<String>>, val value: String) {
    /** TYPE values, upper case. */
    val types: Set<String> = params["TYPE"].orEmpty().map { it.uppercase(Locale.ROOT) }.toSet()

    fun param(key: String): String? = params[key]?.firstOrNull()

    private val encoding = param("ENCODING")?.uppercase(Locale.ROOT)
    val isBase64 = encoding == "B" || encoding == "BASE64"

    private val charset: Charset = runCatching { Charset.forName(param("CHARSET") ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)

    /** The value with quoted-printable undone, still vCard-escaped. */
    val raw: String = if (encoding == "QUOTED-PRINTABLE") QuotedPrintable.decode(value, charset) else value

    fun text(): String = VCardText.unescape(raw).replace("\r\n", "\n")

    /** Structured values (N, ADR, ORG): split at ';', each part's comma lists joined with [join]. */
    fun parts(join: String = " "): List<String> =
        VCardText.split(raw, ';').map { part ->
            VCardText.split(part, ',').map { VCardText.unescape(it).replace("\r\n", "\n") }.filter { it.isNotBlank() }.joinToString(join)
        }

    /** List values (CATEGORIES, NICKNAME): split at ','. */
    fun list(): List<String> = VCardText.split(raw, ',').map { VCardText.unescape(it).replace("\r\n", "\n") }
}

internal object VCardText {
    fun unescape(s: String): String {
        if (s.indexOf('\\') < 0) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val next = s[i + 1]) {
                    'n', 'N' -> out.append('\n')
                    ',', ';', ':', '\\' -> out.append(next)
                    else -> out.append(c).append(next)
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** Splits at [separator]s that aren't backslash-escaped; parts stay escaped. */
    fun split(s: String, separator: Char): List<String> {
        val parts = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> {
                    current.append(c).append(s[i + 1])
                    i++
                }
                c == separator -> {
                    parts += current.toString()
                    current.setLength(0)
                }
                else -> current.append(c)
            }
            i++
        }
        parts += current.toString()
        return parts
    }
}

internal object QuotedPrintable {
    fun decode(s: String, charset: Charset): String {
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=' && i + 2 < s.length) {
                val hex = s.substring(i + 1, i + 3)
                if (hex.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }) {
                    bytes.write(hex.toInt(16))
                    i += 3
                    continue
                }
            }
            val cp = s.codePointAt(i)
            bytes.write(String(Character.toChars(cp)).toByteArray(charset))
            i += Character.charCount(cp)
        }
        return String(bytes.toByteArray(), charset)
    }
}

/** Reads vCard 2.1, 3.0 and 4.0 files, as exported by Google, Apple, Android, Outlook and others. */
object VCardReader {

    fun read(text: String): List<ParsedContact> {
        val contacts = ArrayList<ParsedContact>()
        var card: MutableList<VProp>? = null
        var depth = 0
        for (line in unfold(text)) {
            if (line.isBlank()) continue
            val prop = parseLine(line) ?: continue
            val isCard = prop.value.trim().equals("VCARD", ignoreCase = true)
            when {
                prop.name == "BEGIN" && isCard -> {
                    depth++
                    if (depth == 1) card = ArrayList()
                }
                prop.name == "END" && isCard -> {
                    if (depth == 1) card?.let { build(it) }?.let(contacts::add)
                    if (depth > 0) depth--
                    if (depth == 0) card = null
                }
                depth == 1 -> card?.add(prop)
            }
        }
        return contacts
    }

    /** Joins folded lines (leading space), quoted-printable soft breaks (trailing =) and 2.1 base64 runs. */
    internal fun unfold(text: String): List<String> {
        val lines = ArrayList<String>()
        for (line in text.split("\r\n", "\n", "\r")) {
            val last = lines.lastOrNull()
            when {
                last != null && last.endsWith("=") && header(last).contains("QUOTED-PRINTABLE", ignoreCase = true) ->
                    lines[lines.lastIndex] = last.dropLast(1) + line.trimStart()
                last != null && line.isNotEmpty() && (line[0] == ' ' || line[0] == '\t') ->
                    lines[lines.lastIndex] = last + line.substring(1)
                last != null && line.isNotEmpty() && ':' !in line && BASE64_LINE.matches(line) && isBase64Header(header(last)) ->
                    lines[lines.lastIndex] = last + line
                else -> lines += line
            }
        }
        return lines
    }

    private val BASE64_LINE = Regex("^[A-Za-z0-9+/=]+$")

    private fun header(line: String): String = line.substringBefore(':')

    private fun isBase64Header(header: String) =
        header.contains("BASE64", ignoreCase = true) || Regex("(?i)ENCODING=B\\b").containsMatchIn(header)

    internal fun parseLine(line: String): VProp? {
        var quoted = false
        var colon = -1
        for ((i, c) in line.withIndex()) {
            if (c == '"') quoted = !quoted else if (c == ':' && !quoted) {
                colon = i
                break
            }
        }
        if (colon <= 0) return null
        val head = splitParams(line.substring(0, colon))
        var name = head.first().trim()
        var group = ""
        val dot = name.lastIndexOf('.')
        if (dot >= 0) {
            group = name.substring(0, dot).uppercase(Locale.ROOT)
            name = name.substring(dot + 1)
        }
        val params = LinkedHashMap<String, MutableList<String>>()
        for (p in head.drop(1).map { it.trim() }.filter { it.isNotEmpty() }) {
            val upper = p.uppercase(Locale.ROOT)
            when {
                // Android 2.1 custom labels: X-CUSTOM(CHARSET=UTF-8,ENCODING=QUOTED-PRINTABLE,=E3=81=82)
                upper.startsWith("X-CUSTOM(") -> {
                    val inner = p.substring(9).removeSuffix(")").split(',')
                    val label = inner.last()
                    val decoded = if (inner.any { it.equals("ENCODING=QUOTED-PRINTABLE", true) }) QuotedPrintable.decode(label, Charsets.UTF_8) else label
                    params.getOrPut("X-CUSTOM-LABEL") { ArrayList() } += decoded
                }
                '=' !in p -> {
                    val key = if (upper in ENCODINGS) "ENCODING" else "TYPE"
                    params.getOrPut(key) { ArrayList() } += p
                }
                else -> {
                    val key = p.substringBefore('=').trim().uppercase(Locale.ROOT)
                    val value = p.substringAfter('=').trim().removeSurrounding("\"")
                    val values = if (key == "TYPE") value.split(',').map { it.trim().removeSurrounding("\"") } else listOf(value)
                    params.getOrPut(key) { ArrayList() } += values.filter { it.isNotEmpty() }
                }
            }
        }
        return VProp(group, name.uppercase(Locale.ROOT), params, line.substring(colon + 1))
    }

    private val ENCODINGS = setOf("QUOTED-PRINTABLE", "BASE64", "B", "8BIT", "7BIT")

    private fun splitParams(head: String): List<String> {
        val parts = ArrayList<String>()
        val current = StringBuilder()
        var quoted = false
        for (c in head) {
            when {
                c == '"' -> {
                    quoted = !quoted
                    current.append(c)
                }
                c == ';' && !quoted -> {
                    parts += current.toString()
                    current.setLength(0)
                }
                else -> current.append(c)
            }
        }
        parts += current.toString()
        return parts
    }

    private fun build(props: List<VProp>): ParsedContact? {
        if (props.any { (it.name == "KIND" || it.name == "X-ADDRESSBOOKSERVER-KIND") && it.text().trim().equals("group", true) }) {
            return null // A contact group, not a person.
        }
        // Apple-style labels: item1.TEL:… with item1.X-ABLabel:Custom (in any order).
        val itemLabels = props.filter { it.name == "X-ABLABEL" && it.group.isNotEmpty() }
            .associate { it.group to appleLabel(it.text()) }
        val b = ContactBuilder()
        var formattedName = ""
        for (p in props) {
            val itemLabel = itemLabels[p.group]
            when (p.name) {
                "FN" -> formattedName = p.text().trim()
                "N" -> {
                    val n = p.parts()
                    b.family = n.getOrElse(0) { "" }
                    b.given = n.getOrElse(1) { "" }
                    b.middle = n.getOrElse(2) { "" }
                    b.prefix = n.getOrElse(3) { "" }
                    b.suffix = n.getOrElse(4) { "" }
                }
                "NICKNAME" -> if (b.nickname.isEmpty()) b.nickname = p.list().filter { it.isNotBlank() }.joinToString(", ")
                "X-PHONETIC-FIRST-NAME" -> b.phoneticGiven = p.text()
                "X-PHONETIC-MIDDLE-NAME" -> b.phoneticMiddle = p.text()
                "X-PHONETIC-LAST-NAME" -> b.phoneticFamily = p.text()
                "ORG" -> {
                    val org = p.parts(", ")
                    b.company = org.getOrElse(0) { "" }
                    b.department = org.drop(1).filter { it.isNotBlank() }.joinToString(", ")
                }
                "TITLE" -> b.jobTitle = p.text()
                "ROLE" -> if (b.jobTitle.isBlank()) b.jobTitle = p.text()
                "TEL" -> {
                    val number = p.text().trim().removePrefix("tel:").replace(";ext=", ",")
                    if (number.isNotBlank()) b.phones += Phone(number, phoneLabel(p, itemLabel), isPreferred(p))
                }
                "EMAIL" -> {
                    val address = p.text().trim().removePrefix("mailto:")
                    if (address.isNotBlank()) b.emails += Email(address, simpleLabel(p, itemLabel, Labels.HOME), isPreferred(p))
                }
                "ADR" -> {
                    val a = p.parts(", ")
                    b.addresses += Address(
                        poBox = a.getOrElse(0) { "" }, neighborhood = a.getOrElse(1) { "" }, street = a.getOrElse(2) { "" },
                        city = a.getOrElse(3) { "" }, region = a.getOrElse(4) { "" }, postcode = a.getOrElse(5) { "" },
                        country = a.getOrElse(6) { "" }, label = simpleLabel(p, itemLabel, Labels.HOME),
                    )
                }
                "URL" -> b.websites += Website(p.text().trim(), simpleLabel(p, itemLabel, Labels.HOMEPAGE))
                "BDAY" -> date(p)?.let { b.events += Event(it, Labels.BIRTHDAY) }
                "ANNIVERSARY", "X-ANNIVERSARY", "X-EVOLUTION-ANNIVERSARY", "X-MS-ANNIVERSARY" ->
                    date(p)?.let { b.events += Event(it, Labels.ANNIVERSARY) }
                "X-ABDATE" -> date(p)?.let { b.events += Event(it, Labels.parse(itemLabel, Labels.OTHER)) }
                "RELATED" -> {
                    val name = p.text().trim()
                    val isUri = p.param("VALUE").equals("uri", true) || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(name)
                    if (!isUri && name.isNotEmpty()) b.relations += Relation(name, relatedLabel(p.types))
                }
                "X-ABRELATEDNAMES" -> b.relations += Relation(p.text(), Labels.parse(itemLabel, Labels.OTHER))
                "X-SPOUSE", "X-EVOLUTION-SPOUSE", "X-MS-SPOUSE", "X-KADDRESSBOOK-X-SPOUSENAME" ->
                    b.relations += Relation(p.text(), Labels.SPOUSE)
                "X-ASSISTANT", "X-EVOLUTION-ASSISTANT", "X-MS-ASSISTANT", "X-KADDRESSBOOK-X-ASSISTANTSNAME" ->
                    b.relations += Relation(p.text(), Labels.ASSISTANT)
                "X-MANAGER", "X-EVOLUTION-MANAGER", "X-MS-MANAGER", "X-KADDRESSBOOK-X-MANAGERSNAME" ->
                    b.relations += Relation(p.text(), Labels.MANAGER)
                "NOTE" -> b.notes += p.text()
                "CATEGORIES" -> p.list().forEach(b::addGroup)
                "X-ANDROID-CUSTOM" -> androidCustom(p, b)
                "PHOTO" -> if (b.photo == null) b.photo = photo(p)
                "UID" -> b.uid = p.text().trim().removePrefix("urn:uuid:")
            }
        }
        b.fullName = formattedName
        return b.build()
    }

    private fun isPreferred(p: VProp) = "PREF" in p.types || p.params.containsKey("PREF")

    private val APPLE_LABEL = Regex("^_\\\$!<(.*)>!\\\$_\$")

    /** Apple's built-in labels look like _$!<Mobile>!$_. */
    private fun appleLabel(text: String): String {
        val inner = APPLE_LABEL.matchEntire(text.trim())?.groupValues?.get(1) ?: return text.trim()
        return when (inner.lowercase(Locale.ROOT)) {
            "homefax" -> Labels.HOME_FAX
            "workfax" -> Labels.WORK_FAX
            "otherfax" -> "Other fax"
            "homepage" -> Labels.HOMEPAGE
            else -> inner
        }
    }

    private fun phoneLabel(p: VProp, itemLabel: String?): String {
        p.param("X-CUSTOM-LABEL")?.let { return Labels.parse(it, Labels.MOBILE) }
        if (itemLabel != null) return Labels.parse(itemLabel, Labels.MOBILE)
        val t = p.types
        return when {
            "FAX" in t && "HOME" in t -> Labels.HOME_FAX
            "FAX" in t -> Labels.WORK_FAX
            "PAGER" in t -> Labels.PAGER
            "CELL" in t || "MOBILE" in t || "IPHONE" in t -> Labels.MOBILE
            "MAIN" in t || "X-MAIN" in t -> Labels.MAIN
            "HOME" in t -> Labels.HOME
            "WORK" in t -> Labels.WORK
            "OTHER" in t -> Labels.OTHER
            "CAR" in t -> "Car"
            "ISDN" in t -> "ISDN"
            "CALLBACK" in t || "X-CALLBACK" in t -> "Callback"
            "RADIO" in t || "X-RADIO" in t -> "Radio"
            "TELEX" in t || "TLX" in t -> "Telex"
            "TTY" in t || "TEXTPHONE" in t || "X-TTY-TDD" in t -> "TTY/TDD"
            "ASSISTANT" in t || "X-ASSISTANT" in t -> "Assistant"
            else -> customType(p, Labels.MOBILE)
        }
    }

    private fun simpleLabel(p: VProp, itemLabel: String?, fallback: String): String {
        if (itemLabel != null) return Labels.parse(itemLabel, fallback)
        val t = p.types
        return when {
            "HOME" in t -> if (p.name == "URL") Labels.HOMEPAGE else Labels.HOME
            "WORK" in t -> Labels.WORK
            "OTHER" in t -> Labels.OTHER
            else -> customType(p, fallback)
        }
    }

    /** A custom TYPE such as X-Gym (2.1) → "Gym". */
    private fun customType(p: VProp, fallback: String): String {
        val custom = p.params["TYPE"].orEmpty().firstOrNull {
            it.startsWith("X-", ignoreCase = true) && it.length > 2 && !it.equals("X-INTERNET", true)
        } ?: return fallback
        return Labels.parse(custom.substring(2), fallback)
    }

    private fun relatedLabel(types: Set<String>): String = when {
        "SPOUSE" in types -> Labels.SPOUSE
        "CHILD" in types -> Labels.CHILD
        "PARENT" in types -> Labels.PARENT
        "SIBLING" in types -> "Sibling"
        "FRIEND" in types -> Labels.FRIEND
        "KIN" in types -> Labels.RELATIVE
        "SWEETHEART" in types || "DATE" in types -> Labels.PARTNER
        "CO-WORKER" in types || "COLLEAGUE" in types -> "Colleague"
        "EMERGENCY" in types -> "Emergency contact"
        else -> types.firstOrNull()?.let { t -> t.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) } } ?: Labels.OTHER
    }

    private fun date(p: VProp): PartialDate? {
        val text = p.text().trim()
        val parsed = PartialDate.parseIso(text) ?: Dates.parse(text) ?: return null
        // Apple marks a birthday without a year with a placeholder year: X-APPLE-OMIT-YEAR=1604.
        val omitted = p.param("X-APPLE-OMIT-YEAR")?.toIntOrNull()
        return if (omitted != null && parsed.year == omitted) parsed.copy(year = null) else parsed
    }

    /** Android's own 2.1/3.0 export: X-ANDROID-CUSTOM:vnd.android.cursor.item/<kind>;value;type;label… */
    private fun androidCustom(p: VProp, b: ContactBuilder) {
        val f = VCardText.split(p.raw, ';').map(VCardText::unescape)
        val value = f.getOrElse(1) { "" }
        val type = f.getOrElse(2) { "" }.toIntOrNull()
        val label = f.getOrElse(3) { "" }
        when (f.firstOrNull()) {
            "vnd.android.cursor.item/nickname" -> if (b.nickname.isEmpty()) b.nickname = value
            "vnd.android.cursor.item/relation" -> if (value.isNotBlank()) b.relations += Relation(value, ANDROID_RELATIONS[type] ?: Labels.parse(label, Labels.OTHER))
            "vnd.android.cursor.item/contact_event" -> {
                val date = PartialDate.parseIso(value) ?: Dates.parse(value) ?: return
                val eventLabel = when (type) {
                    1 -> Labels.ANNIVERSARY
                    3 -> Labels.BIRTHDAY
                    2 -> Labels.OTHER
                    else -> Labels.parse(label, Labels.OTHER)
                }
                b.events += Event(date, eventLabel)
            }
        }
    }

    private val ANDROID_RELATIONS = mapOf(
        1 to Labels.ASSISTANT, 2 to Labels.BROTHER, 3 to Labels.CHILD, 4 to Labels.DOMESTIC_PARTNER,
        5 to Labels.FATHER, 6 to Labels.FRIEND, 7 to Labels.MANAGER, 8 to Labels.MOTHER, 9 to Labels.PARENT,
        10 to Labels.PARTNER, 11 to Labels.REFERRED_BY, 12 to Labels.RELATIVE, 13 to Labels.SISTER, 14 to Labels.SPOUSE,
    )

    /** Inline photos only (base64 or data: URI); a photo URL is ignored, as the app has no internet access. */
    private fun photo(p: VProp): ByteArray? {
        val value = p.value.trim()
        return try {
            when {
                value.startsWith("data:", ignoreCase = true) -> {
                    val comma = value.indexOf(',')
                    if (comma > 0 && value.substring(0, comma).contains("base64", true)) {
                        Base64.getMimeDecoder().decode(value.substring(comma + 1))
                    } else {
                        null
                    }
                }
                p.isBase64 -> Base64.getMimeDecoder().decode(value)
                else -> null
            }
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
