package `in`.bipul.contacts.ui

import android.text.format.DateFormat
import `in`.bipul.contacts.data.PartialDate
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.GregorianCalendar
import java.util.Locale

/** Dates as the user's language writes them: "15 January 1990", or "15 January" without a year. */
fun formatDate(d: PartialDate, locale: Locale = Locale.getDefault()): String {
    val year = d.year
    if (year != null) {
        return LocalDate.of(year, d.month, d.day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
    }
    val pattern = DateFormat.getBestDateTimePattern(locale, "dMMMM")
    return SimpleDateFormat(pattern, locale).format(GregorianCalendar(2000, d.month - 1, d.day).time)
}

/** Age on [today] for a date with a year (a birthday), else null. */
fun ageOn(d: PartialDate, today: LocalDate = LocalDate.now()): Int? {
    val year = d.year ?: return null
    val born = LocalDate.of(year, d.month, minOf(d.day, java.time.YearMonth.of(year, d.month).lengthOfMonth()))
    return Period.between(born, today).years.takeIf { it >= 0 && !born.isAfter(today) }
}

fun formatDay(millis: Long, locale: Locale = Locale.getDefault()): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
