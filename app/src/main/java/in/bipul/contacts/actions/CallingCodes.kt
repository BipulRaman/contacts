package `in`.bipul.contacts.actions

import java.util.Locale

/**
 * Country calling codes, from libphonenumber's metadata (v9.0.45): the code each region dials with and,
 * for a code several regions share (+1, +7, +44…), the main one. No code is the start of another, so
 * the digits after a "+" name a country as soon as they match one.
 */
object CallingCodes {

    /** Region and code, "IN91" for India. */
    private val TABLE = """
        AC247 AD376 AE971 AF93 AG1 AI1 AL355 AM374 AO244 AR54 AS1 AT43 AU61 AW297 AX358 AZ994 BA387 BB1
        BD880 BE32 BF226 BG359 BH973 BI257 BJ229 BL590 BM1 BN673 BO591 BQ599 BR55 BS1 BT975 BW267 BY375
        BZ501 CA1 CC61 CD243 CF236 CG242 CH41 CI225 CK682 CL56 CM237 CN86 CO57 CR506 CU53 CV238 CW599
        CX61 CY357 CZ420 DE49 DJ253 DK45 DM1 DO1 DZ213 EC593 EE372 EG20 EH212 ER291 ES34 ET251 FI358
        FJ679 FK500 FM691 FO298 FR33 GA241 GB44 GD1 GE995 GF594 GG44 GH233 GI350 GL299 GM220 GN224 GP590
        GQ240 GR30 GT502 GU1 GW245 GY592 HK852 HN504 HR385 HT509 HU36 ID62 IE353 IL972 IM44 IN91 IO246
        IQ964 IR98 IS354 IT39 JE44 JM1 JO962 JP81 KE254 KG996 KH855 KI686 KM269 KN1 KP850 KR82 KW965 KY1
        KZ7 LA856 LB961 LC1 LI423 LK94 LR231 LS266 LT370 LU352 LV371 LY218 MA212 MC377 MD373 ME382 MF590
        MG261 MH692 MK389 ML223 MM95 MN976 MO853 MP1 MQ596 MR222 MS1 MT356 MU230 MV960 MW265 MX52 MY60
        MZ258 NA264 NC687 NE227 NF672 NG234 NI505 NL31 NO47 NP977 NR674 NU683 NZ64 OM968 PA507 PE51
        PF689 PG675 PH63 PK92 PL48 PM508 PR1 PS970 PT351 PW680 PY595 QA974 RE262 RO40 RS381 RU7 RW250
        SA966 SB677 SC248 SD249 SE46 SG65 SH290 SI386 SJ47 SK421 SL232 SM378 SN221 SO252 SR597 SS211
        ST239 SV503 SX1 SY963 SZ268 TA290 TC1 TD235 TG228 TH66 TJ992 TK690 TL670 TM993 TN216 TO676 TR90
        TT1 TV688 TW886 TZ255 UA380 UG256 US1 UY598 UZ998 VA39 VC1 VE58 VG1 VI1 VN84 VU678 WF681 WS685
        XK383 YE967 YT262 ZA27 ZM260 ZW263
    """

    /** Regions where numbers are written at home with a leading 0 that isn't dialled from abroad (UK 07700… is +44 7700…). */
    private val TRUNK_ZERO = """
        AE AF AL AM AR AT AU AX AZ BA BD BE BG BL BO BR CC CD CH CN CO CU CX DE DZ EC EG EH ER ET FI FR
        GB GE GF GG GH GP HR ID IE IL IM IN IQ IR JE JO JP KE KG KH KI KP KR LA LB LI LK LR LT LY MA MC
        MD ME MF MG MK MM MN MQ MW MY NA NG NL NP NZ PE PH PK PM PS PY RE RO RS RW SA SD SE SI SK SL SO
        SS SY TH TR TW TZ UA UG UY VE VN XK YE YT ZA ZM ZW
    """

    /** For codes several regions share: the main region, "1US". */
    private const val MAIN = "1US 7RU 39IT 44GB 47NO 61AU 212MA 262RE 290SH 358FI 590GP 599CW"

    private val byRegion: Map<String, Int> by lazy {
        TABLE.trim().split(Regex("\\s+")).associate { it.substring(0, 2) to it.substring(2).toInt() }
    }
    private val byCode: Map<Int, List<String>> by lazy { byRegion.entries.groupBy({ it.value }, { it.key }) }
    private val mainRegion: Map<Int, String> by lazy {
        MAIN.split(' ').associate { entry -> entry.takeWhile(Char::isDigit).toInt() to entry.dropWhile(Char::isDigit) }
    }

    private val trunkZero: Set<String> by lazy { TRUNK_ZERO.trim().split(Regex("\\s+")).toSet() }

    /** Every region that has a calling code. */
    val regions: Set<String> get() = byRegion.keys

    /** The calling code of [region] (91 for IN), or null. */
    fun of(region: String): Int? = byRegion[region.uppercase(Locale.ROOT)]

    /** Whether [region]'s numbers start with a 0 at home only (India, the UK…), not in Italy, say, where it's dialled from abroad too. */
    fun hasTrunkZero(region: String): Boolean = region.uppercase(Locale.ROOT) in trunkZero

    /** The region for a calling code: [preferred] when it dials with this code too, else the code's main region. */
    fun region(code: Int, preferred: String? = null): String? {
        val regions = byCode[code] ?: return null
        val p = preferred?.uppercase(Locale.ROOT)
        return when {
            p != null && p in regions -> p
            regions.size == 1 -> regions[0]
            else -> mainRegion[code] ?: regions[0]
        }
    }

    /** "+44 7700 900123" as 44 and "7700 900123"; null when it doesn't start with "+" and a known code. */
    fun split(number: String): Pair<Int, String>? {
        val t = number.trim()
        if (!t.startsWith("+")) return null
        var code = 0
        for (i in 1 until minOf(t.length, 4)) {
            val digit = t[i].digitToIntOrNull() ?: return null
            code = code * 10 + digit
            if (code in byCode) return code to t.substring(i + 1).trimStart(' ', '-', '.', ')', '/')
        }
        return null
    }

    /** 🇮🇳 for IN: the two regional indicator letters every emoji font draws as the country's flag. */
    fun flag(region: String): String {
        val r = region.uppercase(Locale.ROOT)
        if (r.length != 2 || r.any { it !in 'A'..'Z' }) return ""
        return r.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    }
}
