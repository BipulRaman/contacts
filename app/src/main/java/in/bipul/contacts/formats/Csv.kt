package `in`.bipul.contacts.formats

/** RFC 4180 CSV, lenient on input (comma, semicolon or tab separated; quoted fields may span lines). */
object Csv {

    fun parse(text: String): List<List<String>> {
        val delimiter = delimiter(text)
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endField() {
            row += field.toString()
            field.setLength(0)
        }
        fun endRow() {
            endField()
            if (row.any { it.isNotBlank() }) rows += row
            row = ArrayList()
        }
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        quoted = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> if (field.isEmpty()) quoted = true else field.append(c)
                    delimiter -> endField()
                    '\r' -> {
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        endRow()
                    }
                    '\n' -> endRow()
                    '\uFEFF' -> if (rows.isNotEmpty() || row.isNotEmpty() || field.isNotEmpty()) field.append(c)
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /** The separator used on the first line (outside quotes): comma, semicolon or tab. */
    private fun delimiter(text: String): Char {
        val counts = IntArray(3)
        var quoted = false
        for (c in text) {
            if (c == '"') quoted = !quoted
            if (quoted) continue
            if (c == '\n' || c == '\r') break
            when (c) {
                ',' -> counts[0]++
                ';' -> counts[1]++
                '\t' -> counts[2]++
            }
        }
        return when {
            counts[2] > counts[0] && counts[2] >= counts[1] -> '\t'
            counts[1] > counts[0] -> ';'
            else -> ','
        }
    }

    fun write(rows: List<List<String>>): String = buildString {
        for (row in rows) {
            row.forEachIndexed { i, value ->
                if (i > 0) append(',')
                val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' } ||
                    value.startsWith(" ") || value.endsWith(" ")
                if (needsQuotes) append('"').append(value.replace("\"", "\"\"")).append('"') else append(value)
            }
            append("\r\n")
        }
    }
}
