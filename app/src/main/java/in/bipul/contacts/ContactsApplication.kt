package `in`.bipul.contacts

import android.app.Application
import android.content.Context
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.Settings

/** Holds the one contact store and settings shared by the activity and the Caller ID service. */
class ContactsApplication : Application() {

    val settings: Settings by lazy { Settings(getSharedPreferences("settings", MODE_PRIVATE)) }

    val store: ContactStore by lazy { ContactStore(this) }

    /** The country for numbers saved without a country code (Settings, else SIM / network / language). */
    fun country(): String = PhoneNumbers.defaultCountry(this, settings.current.country)
}

val Context.contactsApp: ContactsApplication get() = applicationContext as ContactsApplication
