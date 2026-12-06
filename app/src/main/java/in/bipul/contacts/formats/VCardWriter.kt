package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import java.util.Base64
import java.util.Locale

enum class VCardVersion(val text: String) { V21("2.1"), V30("3.0"), V40("4.0") }

/**
 * Writes vCards. 3.0 is what Google Contacts, iPhone and Android exchange; 4.0 is the current
 * standard; 2.1 is for older phones and car kits. Custom labels use the item1.X-ABLabel grouping
 * that Google and Apple both read.
 */
object VCardWriter {

    fun write(contacts: List<Contact>, version: VCardVersion, photo: (Contact) -> ByteArray? = { null }): String =
        buildString { contacts.forEach { append(card(it, version, photo(it))) } }

    fun card(c: Contact, version: VCardVersion, photo: ByteArray? = null): String {
        val out = CardOut(version)
        out.line("BEGIN", "VCARD")
        out.line("VERSION", version.text)
        out.structured("N", listOf(c.familyName, c.givenName, c.middleName, c.prefix, c.suffix))
        out.text("FN", c.displayName())
        if (c.nickname.isNotBlank()) out.text("NICKNAME", c.nickname)
        if (c.phoneticGiven.isNotBlank()) out.text("X-PHONETIC-FIRST-NAME", c.phoneticGiven)
        if (c.phoneticMiddle.isNotBlank()) out.text("X-PHONETIC-MIDDLE-NAME", c.phoneticMiddle)
        if (c.phoneticFamily.isNotBlank()) out.text("X-PHONETIC-LAST-NAME", c.phoneticFamily)
        if (c.company.isNotBlank() || c.department.isNotBlank()) {
            out.structured("ORG", listOfNotNull(c.company, c.department.takeIf { it.isNotBlank() }))
        }
        if (c.jobTitle.isNotBlank()) out.text("TITLE", c.jobTitle)
        for (p in c.phones) {
            val types = phoneTypes(p.label)
            out.labelled("TEL", p.number, types.orEmpty(), p.label, p.primary, known = types != null)
        }
        for (e in c.emails) {
            val types = placeTypes(e.label)
            out.labelled("EMAIL", e.address, listOf("INTERNET") + types.orEmpty(), e.label, e.primary, known = types != null)
        }
        for (a in c.addresses) {
            val types = placeTypes(a.label)
            out.labelledStructured(
                "ADR", listOf(a.poBox, a.neighborhood, a.street, a.city, a.region, a.postcode, a.country),
                types.orEmpty(), a.label, known = types != null,
            )
        }
        for (w in c.websites) {
            if (w.label == Labels.HOMEPAGE) out.text("URL", w.url) else out.withItemLabel("URL", w.url, w.label)
        }
        for (e in c.events) {
            when {
                e.label == Labels.BIRTHDAY -> out.raw("BDAY", emptyList(), date(e.date, version))
                e.label == Labels.ANNIVERSARY && version == VCardVersion.V40 -> out.raw("ANNIVERSARY", emptyList(), date(e.date, version))
                else -> out.withItemLabel("X-ABDATE", date(e.date, version), e.label, rawValue = true)
            }
        }
        for (r in c.relations) out.withItemLabel("X-ABRELATEDNAMES", r.name, r.label)
        if (c.notes.isNotBlank()) out.text("NOTE", c.notes)
        val categories = c.labels + if (c.starred) listOf("starred") else emptyList()
        if (categories.isNotEmpty()) out.list("CATEGORIES", categories)
        if (photo != null) out.photo(photo)
        if (c.uid.isNotBlank()) out.text("UID", if (version == VCardVersion.V40) "urn:uuid:${c.uid}" else c.uid)
        out.line("END", "VCARD")
        return out.toString()
    }

    private fun phoneTypes(label: String): List<String>? = when (label) {
        Labels.MOBILE -> listOf("CELL")
        Labels.HOME -> listOf("HOME")
        Labels.WORK -> listOf("WORK")
        Labels.HOME_FAX -> listOf("HOME", "FAX")
        Labels.WORK_FAX -> listOf("WORK", "FAX")
        Labels.PAGER -> listOf("PAGER")
        Labels.OTHER -> listOf("OTHER")
        else -> null
    }

    private fun placeTypes(label: String): List<String>? = when (label) {
        Labels.HOME -> listOf("HOME")
        Labels.WORK -> listOf("WORK")
        Labels.OTHER -> listOf("OTHER")
        else -> null
    }

    /** vCard 4.0 writes dates in the basic form (19900115, --0115); older versions use 1990-01-15 / --01-15. */
    private fun date(d: PartialDate, version: VCardVersion): String =
        if (version == VCardVersion.V40) d.iso().replace("-", "").let { if (d.year == null) "--$it" else it } else d.iso()

    private class CardOut(private val version: VCardVersion) {
        private val sb = StringBuilder()
        private var items = 0

        override fun toString() = sb.toString()

        fun line(name: String, value: String) = emit(null, name, emptyList(), value)

        fun text(name: String, value: String, params: List<String> = emptyList(), group: String? = null) =
            value(group, name, params, escape(value))

        fun raw(name: String, params: List<String>, value: String, group: String? = null) = emit(group, name, params, value)

        fun structured(name: String, parts: List<String>, params: List<String> = emptyList(), group: String? = null) =
            value(group, name, params, parts.joinToString(";") { escape(it) })

        fun list(name: String, values: List<String>) = value(null, name, emptyList(), values.joinToString(",") { escape(it) })

        /** A typed value; a label with no vCard type of its own goes in an item group with X-ABLabel. */
        fun labelled(name: String, value: String, types: List<String>, label: String, primary: Boolean, known: Boolean) {
            val params = typeParams(types + if (primary) listOf("PREF") else emptyList())
            if (known) text(name, value, params) else withItemLabel(name, value, label, params = params)
        }

        fun labelledStructured(name: String, parts: List<String>, types: List<String>, label: String, known: Boolean) {
            if (known) {
                structured(name, parts, typeParams(types))
            } else {
                val group = "item${++items}"
                structured(name, parts, group = group)
                text("X-ABLabel", Labels.name(label), group = group)
            }
        }

        fun withItemLabel(name: String, value: String, label: String, params: List<String> = emptyList(), rawValue: Boolean = false) {
            val group = "item${++items}"
            if (rawValue) raw(name, params, value, group) else text(name, value, params, group)
            text("X-ABLabel", Labels.name(label), group = group)
        }

        fun photo(jpeg: ByteArray) {
            val data = Base64.getEncoder().encodeToString(jpeg)
            when (version) {
                VCardVersion.V40 -> emit(null, "PHOTO", emptyList(), "data:image/jpeg;base64,$data")
                VCardVersion.V30 -> emit(null, "PHOTO", listOf("ENCODING=b", "TYPE=JPEG"), data)
                VCardVersion.V21 -> {
                    // 2.1: base64 continued on indented lines, ended by a blank line.
                    sb.append("PHOTO;ENCODING=BASE64;JPEG:").append(data.take(48)).append(CRLF)
                    data.drop(48).chunked(76).forEach { sb.append(' ').append(it).append(CRLF) }
                    sb.append(CRLF)
                }
            }
        }

        private fun typeParams(types: List<String>): List<String> = when {
            types.isEmpty() -> emptyList()
            version == VCardVersion.V21 -> types
            version == VCardVersion.V40 -> {
                val pref = "PREF" in types
                val rest = types.filter { it != "PREF" && it != "INTERNET" }.map { it.lowercase(Locale.ROOT) }
                listOfNotNull(rest.takeIf { it.isNotEmpty() }?.let { "TYPE=" + it.joinToString(",") }, "PREF=1".takeIf { pref })
            }
            else -> listOf("TYPE=" + types.joinToString(","))
        }

        private fun escape(s: String): String = if (version == VCardVersion.V21) {
            s.replace("\\", "\\\\").replace(";", "\\;")
        } else {
            s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "").replace(",", "\\,").replace(";", "\\;")
        }

        /** 2.1 can't hold line breaks or non-ASCII text as is: such values are quoted-printable. */
        private fun value(group: String?, name: String, params: List<String>, value: String) {
            if (version == VCardVersion.V21 && value.any { it.code > 126 || it == '\n' || it == '\r' }) {
                val qpParams = params + listOf("CHARSET=UTF-8", "ENCODING=QUOTED-PRINTABLE")
                val head = header(group, name, qpParams)
                sb.append(head).append(':').append(quotedPrintable(value, head.length + 1)).append(CRLF)
            } else {
                emit(group, name, params, value)
            }
        }

        private fun header(group: String?, name: String, params: List<String>) = buildString {
            if (group != null) append(group).append('.')
            append(name)
            params.forEach { append(';').append(it) }
        }

        private fun emit(group: String?, name: String, params: List<String>, value: String) {
            val line = header(group, name, params) + ":" + value
            sb.append(if (version == VCardVersion.V21) line else fold(line)).append(CRLF)
        }

        /** Folds at 75 octets (RFC 6350), never inside a UTF-8 character. */
        private fun fold(line: String): String {
            if (line.length <= 75 && line.all { it.code < 128 }) return line
            val out = StringBuilder(line.length + line.length / 70 * 3)
            var octets = 0
            var i = 0
            while (i < line.length) {
                val cp = line.codePointAt(i)
                val size = when {
                    cp < 0x80 -> 1
                    cp < 0x800 -> 2
                    cp < 0x10000 -> 3
                    else -> 4
                }
                if (octets + size > 75) {
                    out.append(CRLF).append(' ')
                    octets = 1
                }
                out.appendCodePoint(cp)
                octets += size
                i += Character.charCount(cp)
            }
            return out.toString()
        }

        private fun quotedPrintable(value: String, firstLineUsed: Int): String {
            val out = StringBuilder()
            var used = firstLineUsed
            for (byte in value.replace("\r\n", "\n").replace("\n", "\r\n").toByteArray(Charsets.UTF_8)) {
                val code = byte.toInt() and 0xFF
                val piece = if (code in 33..126 && code != '='.code) code.toChar().toString() else String.format(Locale.ROOT, "=%02X", code)
                if (used + piece.length > 75) {
                    out.append('=').append(CRLF)
                    used = 0
                }
                out.append(piece)
                used += piece.length
            }
            return out.toString()
        }
    }

    private const val CRLF = "\r\n"
}
