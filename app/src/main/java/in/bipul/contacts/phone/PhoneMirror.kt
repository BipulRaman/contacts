package `in`.bipul.contacts.phone

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.KnownContacts
import `in`.bipul.contacts.formats.ParsedContact
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/** Where the open contacts stand in the phone's address book. */
data class PhoneState(
    /** Whether the user allowed the app to read and change the phone's contacts. */
    val access: Boolean = false,
    val loaded: Boolean = false,
    /** Open contacts published there, which WhatsApp and other apps see. */
    val published: Int = 0,
    /** Contacts the user saved there before (in their Google account, on the phone…), waiting to be moved in. */
    val others: Int = 0,
    /** The last publishing failed (the account couldn't be added, a change was refused). */
    val failed: Boolean = false,
)

/** What moving the phone's contacts in came to; [published] false: nothing was removed from the phone. */
class MoveInResult(val moved: Int, val published: Boolean, val stillThere: Int)

/**
 * Keeps the phone's address book in step with the app: every open contact published there, under the
 * app's own account, a moment after it changes; hidden ones never (hiding one removes it from there).
 * And moves in the contacts the user saved there before, so the app keeps them all.
 */
class PhoneMirror(
    private val context: Context,
    private val book: PhoneBook,
    private val store: ContactStore,
    private val scope: CoroutineScope,
    private val country: () -> String,
    /** Names kept whole in First name (Settings), as for imports. */
    private val wholeNames: () -> Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val state = MutableStateFlow(PhoneState())
    val states: StateFlow<PhoneState> = state.asStateFlow()
    val current: PhoneState get() = state.value
    private val lock = Mutex()
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var started = false
    private var watching = false

    /** Publishes once the contacts are read and whenever they change, and when something else changes the address book. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            store.contacts.filter { it.loaded }.map { it.all }.distinctUntilChanged().debounce(DELAY).collect { sync() }
        }
        scope.launch { changes.debounce(DELAY).collect { sync() } }
    }

    /** Back in the app: publishes if access was given or taken back meanwhile. */
    fun checkAccess() {
        if (book.hasAccess() != current.access || !current.loaded) scope.launch { sync() }
    }

    /** Publishes the open contacts now, and counts the contacts still to move in. */
    suspend fun sync() = lock.withLock { syncLocked() }

    private suspend fun syncLocked() {
        if (!book.hasAccess()) {
            // Without access the published contacts can't be kept in step (a contact hidden now would stay
            // visible): they leave the address book with the app's account, and come back with access.
            // Not while the app has no contacts of its own (its storage cleared, which takes its permissions
            // too): nothing's hidden then, and what's published may be all that's left, to read back.
            if (store.current.loaded && !store.isBlank()) withContext(io) { book.removeAccount() }
            state.value = PhoneState(access = false, loaded = true)
            return
        }
        // Never before the contacts are read: publishing none would take every one off the phone.
        if (!store.current.loaded) return
        watch()
        state.value = withContext(io) {
            try {
                recoverIfLost()
                if (!book.ensureAccount()) {
                    PhoneState(access = true, loaded = true, others = book.countOthers(), failed = true)
                } else {
                    val published = book.publish(store.current.contacts) { c -> if (c.photo != 0L) store.photos.read(c.uid) else null }
                    PhoneState(access = true, loaded = true, published = published, others = book.countOthers())
                }
            } catch (e: SecurityException) {
                PhoneState(access = book.hasAccess(), loaded = true, failed = true)
            } catch (e: IOException) {
                PhoneState(access = true, loaded = true, failed = true)
            } catch (e: IllegalArgumentException) {
                PhoneState(access = true, loaded = true, failed = true)
            } catch (e: UnsupportedOperationException) {
                PhoneState(access = true, loaded = true, failed = true)
            }
        }
    }

    /**
     * The app's own list lost (its storage cleared, say) while what it published stayed: read that back
     * rather than take it all off the phone, where it may be the only copy left. A list emptied by the
     * user (contacts deleted for good) isn't blank, so its published contacts do go.
     */
    private suspend fun recoverIfLost() {
        if (store.current.all.isNotEmpty() || !book.hasPublished() || !store.isBlank()) return
        val back = book.readPublished(country()).map { (contact, photo) -> ParsedContact(contact.copy(hidden = false), photo) }
        store.import(back, emptyList(), skipDuplicates = false, country())
    }

    /**
     * Moves the contacts the user saved in the phone's address book before into the app, as open contacts:
     * each with every detail, photo and label, combined with anyone here who's the same person (hidden
     * stays hidden). They're published first, and only then removed from the phone and its accounts, so
     * WhatsApp never goes without their names and nothing is lost if anything fails.
     */
    suspend fun moveIn(): MoveInResult = lock.withLock {
        val country = country()
        val others = withContext(io) { book.readOthers(country) }
        if (others.isEmpty()) {
            syncLocked()
            return@withLock MoveInResult(0, published = true, stillThere = current.others)
        }
        val whole = wholeNames()
        val parsed = withContext(io) {
            others.map { o ->
                val c = o.contact.copy(uid = UUID.randomUUID().toString(), photo = 0, hidden = false)
                val photo = if (o.contact.photo != 0L) book.photo(o.id, large = true) else null
                ParsedContact(c, photo).let { if (whole) it.withWholeName() else it }
            }
        }
        // Who each one is here already, if anyone (or another of these): combined, not doubled.
        val known = KnownContacts(store.current.contacts, country)
        val into = LinkedHashMap<String, String>()
        for (p in parsed) {
            known.find(p.contact)?.let { match -> into[p.contact.uid] = into[match.uid] ?: match.uid }
            known.add(p.contact)
        }
        store.import(parsed, parsed.flatMap { it.contact.labels }.distinctBy { it.lowercase() }, skipDuplicates = false, country)
        for ((target, members) in into.entries.groupBy({ it.value }, { it.key })) {
            val ids = (listOf(target) + members).mapNotNull { store.current.findByUid(it)?.id }.distinct()
            // Only the same name (or none) is combined: the one already here keeps how it's written.
            if (ids.size >= 2) store.merge(ids, country, nameFrom = ids.first())
        }
        syncLocked()
        if (current.failed || !current.access) return@withLock MoveInResult(others.size, published = false, stillThere = others.size)
        withContext(io) { book.deleteRaws(others.flatMap { it.entries }) }
        syncLocked()
        MoveInResult(others.size, published = true, stillThere = current.others)
    }

    private fun watch() {
        if (watching) return
        watching = true
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                changes.tryEmit(Unit)
            }
        }
        context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
    }

    private companion object {
        /** Changes come in bursts (typing in the editor, a sync, an import): published once they settle. */
        const val DELAY = 1500L
    }
}
