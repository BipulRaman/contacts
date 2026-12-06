package `in`.bipul.contacts.actions

import android.content.Context
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import java.util.Locale

/**
 * Phone number helpers on top of Android's own copy of libphonenumber (PhoneNumberUtils), so the
 * app needs no number library of its own.
 */
object PhoneNumbers {

    private val EXTENSION = Regex("""(?i)\s*(?:ext\.?|x)\s*\d+\s*$""")

    fun digits(number: String): String = number.filter { it in '0'..'9' }

    /** The dialable part: pauses and extensions (after "," ";" "x" or "ext") left out. */
    private fun main(number: String): String =
        number.substringBefore(',').substringBefore(';').replace(EXTENSION, "").trim()

    /** "+<country code><number>", or null when the number isn't valid for [country] (or, with a +, anywhere). */
    fun e164(number: String, country: String): String? {
        val n = main(number)
        if (n.isEmpty()) return null
        runCatching { PhoneNumberUtils.formatNumberToE164(n, country.uppercase(Locale.ROOT)) }.getOrNull()?.let { return it }
        val d = digits(n)
        return when {
            n.startsWith("+") && d.length in 7..15 -> "+$d"
            n.startsWith("00") && d.length in 9..17 -> "+" + d.substring(2)
            else -> null
        }
    }

    /** What WhatsApp's links take: the full international number as digits, no +. */
    fun whatsApp(number: String, country: String): String? =
        e164(number, country)?.substring(1) ?: digits(main(number)).takeIf { it.length >= 7 }

    /** For display, grouped the way the number's country writes it: "+91 98765 43210", "(650) 253-0000". */
    fun format(number: String, country: String): String {
        val n = number.trim()
        if (n.isEmpty()) return n
        return runCatching { PhoneNumberUtils.formatNumber(n, country.uppercase(Locale.ROOT)) }.getOrNull() ?: n
    }

    /** Equal for numbers that reach the same phone: the E.164 form when known, else the last 10 digits. */
    fun key(number: String, country: String): String? =
        e164(number, country) ?: digits(main(number)).takeIf { it.length >= 6 }?.takeLast(10)

    /** Whether two numbers reach the same phone, written with or without the country code, spaced differently… */
    fun same(a: String, b: String, country: String): Boolean {
        val ea = e164(a, country)
        val eb = e164(b, country)
        if (ea != null && eb != null) return ea == eb
        val da = digits(main(a))
        val db = digits(main(b))
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return true
        val n = minOf(da.length, db.length, 10)
        return n >= 8 && da.takeLast(n) == db.takeLast(n)
    }

    /** The country for numbers saved without a code: the setting, else the SIM's, the network's or the language's. */
    fun defaultCountry(context: Context, setting: String): String =
        setting.uppercase(Locale.ROOT).takeIf { it.length == 2 } ?: detectedCountry(context)

    fun detectedCountry(context: Context): String {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        return sequenceOf(
            runCatching { telephony?.simCountryIso }.getOrNull(),
            runCatching { telephony?.networkCountryIso }.getOrNull(),
            Locale.getDefault().country,
        ).map { it.orEmpty().uppercase(Locale.ROOT) }.firstOrNull { it.length == 2 } ?: "US"
    }
}
