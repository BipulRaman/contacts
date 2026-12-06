package `in`.bipul.contacts.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.PartialDate
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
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

/** When something happened: "Today, 2:14 PM", "Yesterday, 9:03 AM", "5 Dec, 2:14 PM", or "5 Dec 2025" in an earlier year. */
@Composable
fun formatWhen(millis: Long): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    // The phone's own 12- or 24-hour clock.
    val time = DateFormat.getTimeFormat(context).format(Date(millis))
    return when {
        day == today -> stringResource(R.string.today_at, time)
        day == today.minusDays(1) -> stringResource(R.string.yesterday_at, time)
        day.year == today.year -> stringResource(R.string.date_at, SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale).format(Date(millis)), time)
        else -> formatDay(millis, locale)
    }
}
