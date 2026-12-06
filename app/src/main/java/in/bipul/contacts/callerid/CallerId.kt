package `in`.bipul.contacts.callerid

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Photos

/**
 * Caller ID for private contacts: Android's dialer can't name them (they aren't in the phone's
 * contacts), so while Private Contacts is the "Caller ID & spam app" it shows who's calling in a
 * notification. Calls are never blocked, rejected or silenced.
 */
object CallerId {
    private const val CHANNEL = "caller_id"
    private const val TAG = "caller_id"

    /** Android 10+ lets an app other than the dialer see incoming calls (the call screening role). */
    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= 29

    /** The contact an incoming number belongs to, and which of their numbers it is. */
    fun lookup(contacts: List<Contact>, number: String, country: String): Pair<Contact, Phone>? {
        for (c in contacts) for (p in c.phones) if (PhoneNumbers.same(number, p.number, country)) return c to p
        return null
    }

    fun isRoleHeld(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 && context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true

    /** The system dialog that makes this app the Caller ID & spam app; null where there's no such role. */
    fun roleRequest(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < 29) return null
        val roles = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) return null
        return roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Posts "Ada Lovelace is calling" (Mobile · +44 …); tapping it opens the contact. Gone after a minute. */
    fun announce(context: Context, contact: Contact, phone: Phone, country: String, lastNameFirst: Boolean, photos: Photos) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.caller_id_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.caller_id_channel_description)
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(
            context,
            contact.uid.hashCode(),
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_CONTACT)
                .putExtra(MainActivity.EXTRA_CONTACT_UID, contact.uid)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // On a locked screen only "A private contact is calling" shows, unless the user allows more.
        val publicVersion = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.caller_id_public))
            .build()
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.caller_id_title, contact.displayName(lastNameFirst)))
            .setContentText(context.getString(R.string.caller_id_text, Labels.name(phone.label), PhoneNumbers.format(phone.number, country)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .apply { if (contact.photo != 0L) photos.bitmap(contact.uid, 256)?.let { setLargeIcon(Icon.createWithBitmap(it)) } }
            .build()
        manager.notify(TAG, 1, notification)
    }
}
