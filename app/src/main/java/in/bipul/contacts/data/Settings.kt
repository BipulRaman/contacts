package `in`.bipul.contacts.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Which app the WhatsApp button opens when both WhatsApp and WhatsApp Business are installed. */
enum class WhatsAppApp { AUTO, WHATSAPP, BUSINESS }

data class Preferences(
    val sortByLastName: Boolean = false,
    val lastNameFirst: Boolean = false,
    /** Names are saved whole in First name: nothing split out as a prefix, middle or last name, or suffix. */
    val wholeNames: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** ISO country (e.g. IN) for numbers saved without a country code; empty = from the SIM or language. */
    val country: String = "",
    /** One-tap Call places the call itself; off, it opens the dialer with the number filled in. */
    val directCall: Boolean = true,
    val whatsApp: WhatsAppApp = WhatsAppApp.AUTO,
    val callerId: Boolean = false,
    /** Merge suggestions the user dismissed (sorted uids joined by '|'). */
    val dismissedDuplicates: Set<String> = emptySet(),
    /** Automatic backups save straight away on mobile data too; off, saves to the cloud wait for Wi-Fi. */
    val backupOverMobileData: Boolean = true,
)

/** The app's settings, kept in SharedPreferences and observable by the UI. */
class Settings(private val prefs: SharedPreferences) {

    private val state = MutableStateFlow(read())
    val values: StateFlow<Preferences> = state.asStateFlow()
    val current: Preferences get() = state.value

    fun update(change: (Preferences) -> Preferences) {
        synchronized(this) {
            val next = change(state.value)
            if (next == state.value) return
            write(next)
            state.value = next
        }
    }

    private fun read() = Preferences(
        sortByLastName = prefs.getBoolean(SORT_BY_LAST_NAME, false),
        lastNameFirst = prefs.getBoolean(LAST_NAME_FIRST, false),
        wholeNames = prefs.getBoolean(WHOLE_NAMES, false),
        theme = enumOr(prefs.getString(THEME, null), ThemeMode.SYSTEM),
        dynamicColor = prefs.getBoolean(DYNAMIC_COLOR, true),
        country = prefs.getString(COUNTRY, null).orEmpty(),
        directCall = prefs.getBoolean(DIRECT_CALL, true),
        whatsApp = enumOr(prefs.getString(WHATSAPP, null), WhatsAppApp.AUTO),
        callerId = prefs.getBoolean(CALLER_ID, false),
        dismissedDuplicates = prefs.getStringSet(DISMISSED, null).orEmpty().toSet(),
        backupOverMobileData = prefs.getBoolean(BACKUP_MOBILE_DATA, true),
    )

    private fun write(p: Preferences) {
        prefs.edit {
            putBoolean(SORT_BY_LAST_NAME, p.sortByLastName)
            putBoolean(LAST_NAME_FIRST, p.lastNameFirst)
            putBoolean(WHOLE_NAMES, p.wholeNames)
            putString(THEME, p.theme.name)
            putBoolean(DYNAMIC_COLOR, p.dynamicColor)
            putString(COUNTRY, p.country)
            putBoolean(DIRECT_CALL, p.directCall)
            putString(WHATSAPP, p.whatsApp.name)
            putBoolean(CALLER_ID, p.callerId)
            putStringSet(DISMISSED, p.dismissedDuplicates)
            putBoolean(BACKUP_MOBILE_DATA, p.backupOverMobileData)
        }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val SORT_BY_LAST_NAME = "sort_by_last_name"
        const val LAST_NAME_FIRST = "last_name_first"
        const val WHOLE_NAMES = "whole_names"
        const val THEME = "theme"
        const val DYNAMIC_COLOR = "dynamic_color"
        const val COUNTRY = "country"
        const val DIRECT_CALL = "direct_call"
        const val WHATSAPP = "whatsapp"
        const val CALLER_ID = "caller_id"
        const val DISMISSED = "dismissed_duplicates"
        const val BACKUP_MOBILE_DATA = "backup_mobile_data"
    }
}
