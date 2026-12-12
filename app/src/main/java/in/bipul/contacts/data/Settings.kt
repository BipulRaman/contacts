package `in`.bipul.contacts.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Which app the WhatsApp button opens when both WhatsApp and WhatsApp Business are installed. */
enum class WhatsAppApp { AUTO, WHATSAPP, BUSINESS }

/** The buttons a contact shows when swiped in a list, in this order. */
enum class SwipeAction { CALL, MESSAGE, WHATSAPP }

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
    /** What swiping a contact in a list shows (the rows themselves keep the whole name). */
    val swipeActions: Set<SwipeAction> = setOf(SwipeAction.CALL, SwipeAction.WHATSAPP),
    val callerId: Boolean = false,
    /** Merge suggestions the user dismissed (sorted uids joined by '|'). */
    val dismissedDuplicates: Set<String> = emptySet(),
    /** The user said "Not now" to allowing contacts access, which lets other apps see the open contacts. */
    val accessBannerDismissed: Boolean = false,
    /** The user said "Not now" to moving in the contacts kept in the phone's contact list. */
    val moveBannerDismissed: Boolean = false,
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
        swipeActions = prefs.getStringSet(SWIPE_ACTIONS, null)
            ?.mapNotNullTo(HashSet()) { name -> SwipeAction.entries.firstOrNull { it.name == name } }
            ?: Preferences().swipeActions,
        callerId = prefs.getBoolean(CALLER_ID, false),
        dismissedDuplicates = prefs.getStringSet(DISMISSED, null).orEmpty().toSet(),
        accessBannerDismissed = prefs.getBoolean(ACCESS_BANNER_DISMISSED, false),
        moveBannerDismissed = prefs.getBoolean(MOVE_BANNER_DISMISSED, false),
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
            putStringSet(SWIPE_ACTIONS, p.swipeActions.mapTo(HashSet()) { it.name })
            putBoolean(CALLER_ID, p.callerId)
            putStringSet(DISMISSED, p.dismissedDuplicates)
            putBoolean(ACCESS_BANNER_DISMISSED, p.accessBannerDismissed)
            putBoolean(MOVE_BANNER_DISMISSED, p.moveBannerDismissed)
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
        const val SWIPE_ACTIONS = "swipe_actions"
        const val CALLER_ID = "caller_id"
        const val DISMISSED = "dismissed_duplicates"
        const val ACCESS_BANNER_DISMISSED = "access_banner_dismissed"
        const val MOVE_BANNER_DISMISSED = "move_banner_dismissed"
    }
}
