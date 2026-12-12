package `in`.bipul.contacts.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog.Calls
import `in`.bipul.contacts.actions.PhoneNumbers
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class CallKind { INCOMING, OUTGOING, MISSED, DECLINED, BLOCKED, VOICEMAIL }

/** One call in the phone's call history. */
data class CallRecord(
    val id: Long,
    /** As the phone saved it; empty when the caller hid it. */
    val number: String,
    val kind: CallKind,
    val date: Long,
    /** In seconds. */
    val duration: Long,
    /** The name the phone's contacts had for the number at the time (never a hidden contact's). */
    val cachedName: String,
    /** Equal for calls with the same phone however its number was written ([PhoneNumbers.key]); empty when [withheld]. */
    val key: String = "",
) {
    /** The caller hid their number (private, unknown or payphone). */
    val withheld: Boolean get() = number.isBlank()

    val missed: Boolean get() = kind == CallKind.MISSED || kind == CallKind.DECLINED || kind == CallKind.BLOCKED
}

data class CallsState(val access: Boolean = false, val loaded: Boolean = false, val calls: List<CallRecord> = emptyList())

/**
 * The phone's call history, newest first: read once the user allows it, and again whenever it changes.
 * The app only reads it, to put names (hidden contacts' too) to the numbers; it never changes it.
 */
class CallHistory(
    private val context: Context,
    private val scope: CoroutineScope,
    /** The country for numbers without a country code, to tell which calls are with the same phone. */
    private val country: () -> String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val state = MutableStateFlow(CallsState())
    val states: StateFlow<CallsState> = state.asStateFlow()
    val current: CallsState get() = state.value
    private val loading = Mutex()
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var watching = false

    /** Access and country as last asked to read with: [checkAccess] reads again only when either changed. */
    @Volatile private var seen: Pair<Boolean, String>? = null

    fun hasAccess(): Boolean = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun refresh() {
        seen = hasAccess() to country()
        scope.launch { reload() }
    }

    /** Reads it, unless it's been read with today's access and country already (changes are watched). */
    fun checkAccess() {
        if (seen != hasAccess() to country()) refresh()
    }

    suspend fun reload() = loading.withLock {
        val calls = if (hasAccess()) {
            watch()
            withContext(io) {
                try {
                    read()
                } catch (e: SecurityException) {
                    null
                }
            }
        } else {
            null
        }
        state.value = CallsState(access = calls != null, loaded = true, calls = calls.orEmpty())
    }

    private fun read(): List<CallRecord> {
        val country = country()
        val uri = Calls.CONTENT_URI.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY, LIMIT.toString()).build()
        val projection = arrayOf(Calls._ID, Calls.NUMBER, Calls.TYPE, Calls.DATE, Calls.DURATION, Calls.CACHED_NAME, Calls.NUMBER_PRESENTATION)
        val out = ArrayList<CallRecord>()
        context.contentResolver.query(uri, projection, null, null, Calls.DATE + " DESC")?.use { c ->
            val id = c.getColumnIndexOrThrow(Calls._ID)
            val number = c.getColumnIndexOrThrow(Calls.NUMBER)
            val type = c.getColumnIndexOrThrow(Calls.TYPE)
            val date = c.getColumnIndexOrThrow(Calls.DATE)
            val duration = c.getColumnIndexOrThrow(Calls.DURATION)
            val name = c.getColumnIndexOrThrow(Calls.CACHED_NAME)
            val presentation = c.getColumnIndexOrThrow(Calls.NUMBER_PRESENTATION)
            while (c.moveToNext()) {
                val shown = c.isNull(presentation) || c.getInt(presentation) == Calls.PRESENTATION_ALLOWED
                val n = if (shown) c.getString(number).orEmpty().trim() else ""
                out += CallRecord(
                    id = c.getLong(id),
                    number = n,
                    kind = kind(c.getInt(type)),
                    date = c.getLong(date),
                    duration = if (c.isNull(duration)) 0 else c.getLong(duration),
                    cachedName = c.getString(name).orEmpty().trim(),
                    key = keyOf(n, country),
                )
            }
        }
        return out.sortedByDescending { it.date }
    }

    @OptIn(FlowPreview::class)
    private fun watch() {
        if (watching) return
        watching = true
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                changes.tryEmit(Unit)
            }
        }
        context.contentResolver.registerContentObserver(Calls.CONTENT_URI, true, observer)
        scope.launch { changes.debounce(CHANGE_DELAY).collect { reload() } }
    }

    companion object {
        const val PERMISSION = Manifest.permission.READ_CALL_LOG

        /** The newest calls are plenty for a call list; older ones stay in the phone's own history. */
        private const val LIMIT = 1000
        private const val CHANGE_DELAY = 500L

        /** A number's [CallRecord.key]: short codes (121) by their digits, as they're dialled. */
        fun keyOf(number: String, country: String): String =
            if (number.isBlank()) "" else PhoneNumbers.key(number, country) ?: PhoneNumbers.digits(number).ifEmpty { number.trim() }

        private fun kind(type: Int) = when (type) {
            Calls.OUTGOING_TYPE -> CallKind.OUTGOING
            Calls.MISSED_TYPE -> CallKind.MISSED
            Calls.REJECTED_TYPE -> CallKind.DECLINED
            Calls.BLOCKED_TYPE -> CallKind.BLOCKED
            Calls.VOICEMAIL_TYPE -> CallKind.VOICEMAIL
            else -> CallKind.INCOMING
        }
    }
}
