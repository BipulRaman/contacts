package `in`.bipul.contacts.actions

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.FileUriExposedException
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Photos
import `in`.bipul.contacts.data.WhatsAppApp
import `in`.bipul.contacts.formats.VCardVersion
import `in`.bipul.contacts.formats.VCardWriter
import java.io.File

/** The intents behind the one-tap actions. None of them needs a contacts permission. */
object Intents {
    fun call(number: String) = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))

    fun dial(number: String) = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))

    fun sms(number: String) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))

    fun email(address: String) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null))

    fun map(address: String) = Intent(Intent.ACTION_VIEW, ("geo:0,0?q=" + Uri.encode(address.replace('\n', ' '))).toUri())

    fun web(url: String): Intent {
        val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(url.trim())) url.trim() else "https://${url.trim()}"
        return Intent(Intent.ACTION_VIEW, withScheme.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    }

    /** Opens the chat with [digits] (full international number, no +), whether or not they're in any contacts. */
    fun whatsApp(digits: String, packageName: String?) =
        Intent(Intent.ACTION_VIEW, "https://wa.me/$digits".toUri()).apply { if (packageName != null) setPackage(packageName) }

    fun whatsAppScheme(digits: String, packageName: String) =
        Intent(Intent.ACTION_VIEW, "whatsapp://send?phone=$digits".toUri()).setPackage(packageName)
}

object WhatsApp {
    const val MESSENGER = "com.whatsapp"
    const val BUSINESS = "com.whatsapp.w4b"

    fun installed(context: Context, packageName: String) =
        context.packageManager.getLaunchIntentForPackage(packageName) != null

    /** The app the WhatsApp button opens: the chosen one if installed, else whichever is; null if neither is. */
    fun app(context: Context, choice: WhatsAppApp): String? {
        val messenger = installed(context, MESSENGER)
        val business = installed(context, BUSINESS)
        return when {
            choice == WhatsAppApp.BUSINESS && business -> BUSINESS
            messenger -> MESSENGER
            business -> BUSINESS
            else -> null
        }
    }

    /**
     * Opens the chat in [packageName] (wa.me link, then the whatsapp: scheme), or — with neither app
     * installed — the wa.me page in the browser, which offers to install WhatsApp.
     */
    fun open(context: Context, digits: String, packageName: String?): Boolean {
        val attempts = buildList {
            if (packageName != null) {
                add(Intents.whatsApp(digits, packageName))
                add(Intents.whatsAppScheme(digits, packageName))
            }
            add(Intents.whatsApp(digits, null))
        }
        return attempts.any { start(context, it) }
    }
}

/** Starts [intent], reporting false instead of crashing when no app can handle it. */
fun start(context: Context, intent: Intent): Boolean = try {
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    false
} catch (e: FileUriExposedException) {
    // An imported website like file:///sdcard/x: Android refuses to hand file:// links to other apps.
    false
}

object ShareContacts {
    /**
     * A share sheet with the contacts as one .vcf file (vCard 3.0, photos included). The receiving
     * app gets a one-off read grant for that file only.
     */
    fun intent(context: Context, contacts: List<Contact>, photos: Photos, title: String): Intent {
        val dir = File(context.cacheDir, "shared").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val base = if (contacts.size == 1) contacts.first().displayName().ifBlank { "contact" } else "contacts"
        val file = File(dir, base.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(60) + ".vcf")
        file.writeText(VCardWriter.write(contacts, VCardVersion.V30) { photos.read(it.uid) })
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/x-vcard")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, uri)
        return Intent.createChooser(send, title)
    }
}
