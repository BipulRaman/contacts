package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.PartialDate
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Locale

/** Reads the many ways spreadsheets and address books write a date (birthdays, anniversaries). */
internal object Dates {

    private val NUMERIC = Regex("""^(\d{1,4})[/.\-](\d{1,2})(?:[/.\-](\d{2,4}))?$""")
    private val DAY_MONTH = Regex("""^(\d{1,2})(?:st|nd|rd|th)?\s+([^\d\s,.]+)\.?,?(?:\s+(\d{4}))?$""")
    private val MONTH_DAY = Regex("""^([^\d\s,.]+)\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?(?:\s+(\d{4}))?$""")

    /** Null for blanks and Outlook's "no date" (0/0/00). */
    fun parse(text: String, locale: Locale = Locale.getDefault()): PartialDate? {
        val t = text.trim()
        if (t.isEmpty() || t.all { it == '0' || !it.isLetterOrDigit() }) return null
        PartialDate.parseIso(t)?.let { return it }
        NUMERIC.matchEntire(t)?.let { m ->
            val (a, b, c) = m.destructured
            if (a.length == 4) return PartialDate.of(a.toInt(), b.toInt(), c.toIntOrNull() ?: return null)
            val year = c.takeIf { it.isNotEmpty() }?.let(::fullYear)
            val first = a.toInt()
            val second = b.toInt()
            // 15/01/1990 can only be day first; otherwise follow the language's own order.
            val monthFirst = if (first > 12) false else if (second > 12) true else monthFirst(locale)
            return if (monthFirst) PartialDate.of(year, first, second) else PartialDate.of(year, second, first)
        }
        DAY_MONTH.matchEntire(t)?.let { m ->
            val month = month(m.groupValues[2], locale) ?: return null
            return PartialDate.of(m.groupValues[3].toIntOrNull(), month, m.groupValues[1].toInt())
        }
        MONTH_DAY.matchEntire(t)?.let { m ->
            val month = month(m.groupValues[1], locale) ?: return null
            return PartialDate.of(m.groupValues[3].toIntOrNull(), month, m.groupValues[2].toInt())
        }
        return null
    }

    /** Two-digit years: up to this year's are 20xx, the rest 19xx. */
    private fun fullYear(text: String): Int {
        val y = text.toInt()
        if (text.length > 2) return y
        val now = LocalDate.now().year % 100
        return if (y <= now) 2000 + y else 1900 + y
    }

    private fun monthFirst(locale: Locale): Boolean {
        val pattern = (DateFormat.getDateInstance(DateFormat.SHORT, locale) as? SimpleDateFormat)?.toPattern() ?: return true
        val m = pattern.indexOf('M')
        val d = pattern.indexOf('d')
        return m < 0 || d < 0 || m < d
    }

    private fun month(name: String, locale: Locale): Int? {
        val key = name.lowercase(locale).trimEnd('.')
        if (key.length < 3) return null
        for (symbols in listOf(DateFormatSymbols.getInstance(Locale.ENGLISH), DateFormatSymbols.getInstance(locale))) {
            symbols.months.indexOfFirst { it.isNotEmpty() && it.lowercase(locale) == key }.takeIf { it >= 0 }?.let { return it + 1 }
            symbols.shortMonths.indexOfFirst { it.isNotEmpty() && it.lowercase(locale).trimEnd('.') == key }.takeIf { it >= 0 }?.let { return it + 1 }
            symbols.months.indexOfFirst { it.length > 3 && it.lowercase(locale).startsWith(key) }.takeIf { it >= 0 }?.let { return it + 1 }
        }
        return null
    }
}
