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

    /**
     * A number as it's saved: with its country code, "+91 98765 43210". [region] is the country picked
     * for it, used unless the number starts with "+" and a code of its own. Extensions and pauses stay;
     * short and service codes (121, 1912, *123#) stay as typed, as they're only dialled that way.
     */
    fun withCountryCode(number: String, region: String): String {
        val n = number.trim()
        val main = main(n)
        if (main.isEmpty() || main.startsWith("*") || main.startsWith("#")) return n
        val rest = n.substring(main.length)
        val split = CallingCodes.split(main)
        if (split == null && main.startsWith("+")) return format(main, region) + rest
        val country = split?.let { CallingCodes.region(it.first, region) } ?: region.uppercase(Locale.ROOT)
        val national = split?.second ?: main
        val international = e164(national, country) ?: when {
            digits(national).length < MIN_DIGITS -> return national + rest
            else -> {
                val code = CallingCodes.of(country) ?: return n
                // "+44 07700…": the 0 is only dialled at home.
                val local = national.trim().let { if (CallingCodes.hasTrunkZero(country)) it.removePrefix("0").trimStart() else it }
                "+$code $local"
            }
        }
        return format(international, country) + rest
    }

    /** How the editor shows a number: its country (from its "+code", else [default]) and what follows the code. */
    fun parts(number: String, default: String): Pair<String, String> {
        val split = CallingCodes.split(number) ?: return default.uppercase(Locale.ROOT) to number
        return (CallingCodes.region(split.first, default) ?: default.uppercase(Locale.ROOT)) to split.second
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

    /**
     * Like [key], but numbers with different extensions or pauses ("ext 23", ",,1234#") stay apart: for
     * telling whether two saved numbers are the same entry, so combining them never drops one.
     */
    fun fullKey(number: String, country: String): String? {
        val n = number.trim()
        val base = key(n, country) ?: return null
        val rest = n.removePrefix(main(n)).filter { it.isDigit() || it in ",;#*" }
        return if (rest.isEmpty()) base else "$base|$rest"
    }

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

    /** The country for numbers saved without a code: the setting, else the SIM's or the network's, else India. */
    fun defaultCountry(context: Context, setting: String): String =
        setting.uppercase(Locale.ROOT).takeIf { it.length == 2 } ?: detectedCountry(context)

    /** The SIM's country, else the network's; India on a phone or tablet without either (the language says little about it). */
    fun detectedCountry(context: Context): String {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        return sequenceOf(
            runCatching { telephony?.simCountryIso }.getOrNull(),
            runCatching { telephony?.networkCountryIso }.getOrNull(),
        ).map { it.orEmpty().uppercase(Locale.ROOT) }.firstOrNull { it.length == 2 } ?: FALLBACK_COUNTRY
    }

    const val FALLBACK_COUNTRY = "IN"

    /** Fewer digits than this, and not a valid number: a short or service code (121, 1912). */
    private const val MIN_DIGITS = 6
}
