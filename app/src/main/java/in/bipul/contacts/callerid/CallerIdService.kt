package `in`.bipul.contacts.callerid

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import `in`.bipul.contacts.contactsApp
import kotlin.concurrent.thread

/**
 * Android hands this service each incoming call from a number that isn't in the phone's own
 * contacts, once Private Contacts is the Caller ID & spam app. It names private contacts in a
 * notification and always lets the call through untouched.
 */
class CallerIdService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val app = contactsApp
        // The lookup reads the database, so it runs off the main thread; Android allows a few seconds.
        thread(name = "CallerId") {
            try {
                val incoming = Build.VERSION.SDK_INT < 29 || callDetails.callDirection == Call.Details.DIRECTION_INCOMING
                val number = callDetails.handle?.schemeSpecificPart
                val settings = app.settings.current
                if (incoming && !number.isNullOrBlank() && settings.callerId) {
                    app.store.loadBlocking()
                    val country = app.country()
                    CallerId.lookup(app.store.current.contacts, number, country)?.let { (contact, phone) ->
                        CallerId.announce(this, contact, phone, country, settings.lastNameFirst, app.store.photos)
                    }
                }
            } finally {
                respondToCall(callDetails, CallResponse.Builder().build())
            }
        }
    }
}
