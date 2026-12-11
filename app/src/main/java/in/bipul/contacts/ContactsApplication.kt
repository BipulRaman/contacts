package `in`.bipul.contacts

import android.app.Application
import android.content.Context
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.backup.AutoBackup
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds the one contact store and settings shared by the activity and the Caller ID service. */
class ContactsApplication : Application() {

    /** Work that outlives a screen, like an automatic backup due a few seconds after a change. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings: Settings by lazy { Settings(getSharedPreferences("settings", MODE_PRIVATE)) }

    val store: ContactStore by lazy { ContactStore(this) }

    /** Automatic backup to a file the user picks, and syncing with their other phone through it. Its settings stay on this phone. */
    val backup: AutoBackup by lazy { AutoBackup(this, store, getSharedPreferences("backup", MODE_PRIVATE), scope) }

    /** The country for numbers saved without a country code (Settings, else SIM / network / language). */
    fun country(): String = PhoneNumbers.defaultCountry(this, settings.current.country)
}

val Context.contactsApp: ContactsApplication get() = applicationContext as ContactsApplication
