package `in`.bipul.contacts

import android.app.Application
import android.content.Context
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.backup.AutoBackup
import `in`.bipul.contacts.backup.BackupStatus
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

    /** When the contacts were last backed up, by Android or to a file. */
    val backup: BackupStatus by lazy { BackupStatus(noBackupFilesDir) }

    val autoBackup: AutoBackup by lazy { AutoBackup(this, store, settings, backup, scope) }

    /** The country for numbers saved without a country code (Settings, else SIM / network / language). */
    fun country(): String = PhoneNumbers.defaultCountry(this, settings.current.country)
}

val Context.contactsApp: ContactsApplication get() = applicationContext as ContactsApplication
