package `in`.bipul.contacts.data

import java.util.TreeMap

/** A contact as the sync file carries it: with its photo. */
class SyncedContact(val contact: Contact, val photo: ByteArray?)

/**
 * Everything one phone has, as the sync file carries it to the others: every contact (Trash too),
 * and what was deleted for good, with when, so another phone's older copy can't bring it back.
 */
class SyncSnapshot(
    val contacts: List<SyncedContact>,
    /** Contacts deleted for good: uid → when. */
    val gone: Map<String, Long>,
    /** Label names → when each was created (0: before the app kept track). */
    val labels: Map<String, Long>,
    /** Deleted labels → when. */
    val goneLabels: Map<String, Long>,
) {
    companion object {
        /** Label names compare as the app shows them: "Work" and "work" are one label. */
        fun labelMap(): TreeMap<String, Long> = TreeMap(String.CASE_INSENSITIVE_ORDER)
    }
}
