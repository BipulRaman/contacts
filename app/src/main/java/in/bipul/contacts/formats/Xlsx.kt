package `in`.bipul.contacts.formats

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Excel workbooks (.xlsx), read and written directly (an .xlsx is a zip of XML files), so the app
 * needs no spreadsheet library. Only the first sheet is read; it's then imported like a CSV file.
 */
object Xlsx {

    const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private const val MAX_PART = 32 * 1024 * 1024

    fun isXlsx(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
            String(bytes, Charsets.ISO_8859_1).contains("xl/workbook.xml")

    /** The first sheet's rows, every cell as text (numbers without exponent, dates as 1990-01-15). */
    fun readRows(bytes: ByteArray): List<List<String>> {
        val parts = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.trimStart('/')
                if (!entry.isDirectory && name.startsWith("xl/") && (name.endsWith(".xml") || name.endsWith(".rels"))) {
                    parts[name] = readLimited(zip)
                }
            }
        }
        val sheet = parts[firstSheetPath(parts)] ?: parts.keys.filter { it.startsWith("xl/worksheets/") }.minOrNull()?.let(parts::get)
            ?: return emptyList()
        val strings = parts["xl/sharedStrings.xml"]?.let(::sharedStrings).orEmpty()
        val dateStyles = parts["xl/styles.xml"]?.let(::dateStyles).orEmpty()
        return cells(sheet, strings, dateStyles)
    }

    private fun readLimited(zip: ZipInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = zip.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            require(out.size() <= MAX_PART) { "Spreadsheet part too large" }
        }
        return out.toByteArray()
    }

    private fun parser(bytes: ByteArray): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setInput(ByteArrayInputStream(bytes), null)
    }

    private fun XmlPullParser.attr(localName: String): String? =
        (0 until attributeCount).firstOrNull { getAttributeName(it) == localName }?.let(::getAttributeValue)

    private fun firstSheetPath(parts: Map<String, ByteArray>): String? {
        val workbook = parts["xl/workbook.xml"] ?: return null
        var relationId: String? = null
        parser(workbook).run {
            while (next() != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && name == "sheet") {
                    relationId = attr("id")
                    break
                }
            }
        }
        val rels = parts["xl/_rels/workbook.xml.rels"] ?: return null
        parser(rels).run {
            while (next() != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && name == "Relationship" && attr("Id") == relationId) {
                    val target = attr("Target") ?: return null
                    return if (target.startsWith("/")) target.trimStart('/') else "xl/" + target.removePrefix("./")
                }
            }
        }
        return null
    }

    private fun sharedStrings(bytes: ByteArray): List<String> {
        val strings = ArrayList<String>()
        val current = StringBuilder()
        var inPhonetic = false
        parser(bytes).run {
            while (next() != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> when (name) {
                        "si" -> current.setLength(0)
                        "rPh" -> inPhonetic = true
                        "t" -> if (!inPhonetic) current.append(nextText())
                    }
                    XmlPullParser.END_TAG -> when (name) {
                        "si" -> strings += current.toString()
                        "rPh" -> inPhonetic = false
                    }
                }
            }
        }
        return strings
    }

    /** Indexes of cell styles that show numbers as dates (birthdays typed into Excel). */
    private fun dateStyles(bytes: ByteArray): Set<Int> {
        val customFormats = HashMap<Int, String>()
        val styles = ArrayList<Int>()
        var inCellXfs = false
        parser(bytes).run {
            while (next() != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> when (name) {
                        "numFmt" -> attr("numFmtId")?.toIntOrNull()?.let { customFormats[it] = attr("formatCode").orEmpty() }
                        "cellXfs" -> inCellXfs = true
                        "xf" -> if (inCellXfs) styles += attr("numFmtId")?.toIntOrNull() ?: 0
                    }
                    XmlPullParser.END_TAG -> if (name == "cellXfs") inCellXfs = false
                }
            }
        }
        return styles.indices.filter { i ->
            val id = styles[i]
            id in 14..22 || id in 27..36 || id in 45..47 || id in 50..58 ||
                customFormats[id]?.let { code ->
                    val bare = code.replace(Regex("\"[^\"]*\"|\\[[^]]*]"), "").lowercase(Locale.ROOT)
                    'd' in bare || 'y' in bare
                } == true
        }.toSet()
    }

    private fun cells(sheet: ByteArray, strings: List<String>, dateStyles: Set<Int>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        var column = 0
        var type = ""
        var style = 0
        var value: String? = null
        parser(sheet).run {
            while (next() != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> when (name) {
                        "row" -> {
                            row = ArrayList()
                            column = 0
                        }
                        "c" -> {
                            column = attr("r")?.let(::columnIndex) ?: column
                            type = attr("t").orEmpty()
                            style = attr("s")?.toIntOrNull() ?: 0
                            value = null
                        }
                        "v" -> value = nextText()
                        "t" -> if (type == "inlineStr") value = (value ?: "") + nextText()
                    }
                    XmlPullParser.END_TAG -> when (name) {
                        "c" -> {
                            val text = when (type) {
                                "s" -> value?.trim()?.toIntOrNull()?.let { strings.getOrNull(it) }
                                "b" -> if (value == "1") "TRUE" else "FALSE"
                                "e" -> null
                                "inlineStr", "str" -> value
                                else -> value?.let { number(it, style in dateStyles) }
                            }.orEmpty()
                            while (row.size < column) row += ""
                            row += text
                            column++
                        }
                        "row" -> if (row.any { it.isNotBlank() }) rows += row
                    }
                }
            }
        }
        return rows
    }

    /** Excel stores 9876543210 as 9.87654321E9 and dates as days since 1899-12-30. */
    private fun number(raw: String, isDate: Boolean): String {
        val n = raw.trim().toBigDecimalOrNull() ?: return raw
        if (isDate && n.signum() > 0 && n < BigDecimal(2958466)) {
            val days = n.toLong()
            val date = if (days < 60) LocalDate.of(1899, 12, 31).plusDays(days) else LocalDate.of(1899, 12, 30).plusDays(days)
            return date.toString()
        }
        return n.stripTrailingZeros().toPlainString()
    }

    /** "C7" → 2. */
    private fun columnIndex(reference: String): Int {
        var index = 0
        for (ch in reference) {
            if (!ch.isLetter()) break
            index = index * 26 + (ch.uppercaseChar() - 'A' + 1)
        }
        return index - 1
    }

    private fun columnName(index: Int): String {
        var n = index + 1
        val name = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            name.insert(0, 'A' + rem)
            n = (n - 1) / 26
        }
        return name.toString()
    }

    /** A workbook with one sheet: a bold, frozen header row, then every cell as text (so +91… and 007 stay as typed). */
    fun write(rows: List<List<String>>, sheetName: String = "Contacts"): ByteArray {
        val width = rows.maxOfOrNull { it.size } ?: 0
        val sheet = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
            if (width > 0) append("""<cols><col min="1" max="$width" width="20" customWidth="1"/></cols>""")
            append("<sheetData>")
            rows.forEachIndexed { r, row ->
                append("""<row r="${r + 1}">""")
                row.forEachIndexed { c, value ->
                    if (value.isNotEmpty()) {
                        val style = if (r == 0) """ s="1"""" else ""
                        val space = if (value.trim() != value || '\n' in value) """ xml:space="preserve"""" else ""
                        append("""<c r="${columnName(c)}${r + 1}" t="inlineStr"$style><is><t$space>${xml(value)}</t></is></c>""")
                    }
                }
                append("</row>")
            }
            append("</sheetData></worksheet>")
        }
        val files = linkedMapOf(
            "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""",
            "_rels/.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
            "xl/workbook.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${xml(sheetName)}" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""",
            "xl/styles.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""",
            "xl/worksheets/sheet1.xml" to sheet,
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** XML-escaped, without the control characters XML can't hold. */
    private fun xml(text: String): String = buildString(text.length) {
        for (ch in text) {
            when {
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                ch < ' ' && ch != '\n' && ch != '\t' -> Unit
                else -> append(ch)
            }
        }
    }
}
