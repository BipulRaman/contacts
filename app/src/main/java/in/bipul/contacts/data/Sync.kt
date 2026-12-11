package `in`.bipul.contacts.data

import java.util.TreeMap

/** A contact as the backup file carries it: with its photo. */
class SyncedContact(val contact: Contact, val photo: ByteArray?)

/**
 * Everything one phone has, as the backup file carries it to the others: every contact (Trash too),
 * the labels, and what was deleted for good, with when (versions before 1.6 sync by it).
 * [generation] counts the file's saves (each save carries the highest on), so a file older than the
 * one a phone last synced shows up; [writer] and [written] say which phone saved it last, and when.
 */
class SyncSnapshot(
    val contacts: List<SyncedContact>,
    /** Contacts deleted for good: uid → when. */
    val gone: Map<String, Long>,
    /** Label names → when each was created (0: before the app kept track). */
    val labels: Map<String, Long>,
    /** Deleted labels → when. */
    val goneLabels: Map<String, Long>,
    val generation: Long = 0,
    val writer: String = "",
    val written: Long = 0,
) {
    /** No contacts (Trash included) and no labels: nothing a sync could lose. */
    val isEmpty: Boolean get() = contacts.isEmpty() && labels.isEmpty()

    /** The same contacts, saved by [writer] at [written] as save number [generation]. */
    fun saved(generation: Long, writer: String, written: Long) = SyncSnapshot(contacts, gone, labels, goneLabels, generation, writer, written)

    companion object {
        /** Label names compare as the app shows them: "Work" and "work" are one label. */
        fun labelMap(): TreeMap<String, Long> = TreeMap(String.CASE_INSENSITIVE_ORDER)
    }
}
