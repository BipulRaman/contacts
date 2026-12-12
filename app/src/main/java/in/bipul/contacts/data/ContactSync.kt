package `in`.bipul.contacts.data

import java.security.MessageDigest

/**
 * Syncing phones through one backup file, three ways: the file as this phone last wrote or synced it
 * (the base), this phone's contacts, and the file as it is now (changed on another phone). Each
 * contact's change is worked out on its own: made on the other phone (incoming), made here
 * (outgoing), or made differently on both (a conflict the user settles). Without a base (the first
 * sync with a file), nothing can be told deleted, so everything on either side is kept.
 *
 * Nothing here changes the contacts: [analyze] says what's different, for the user to review, and
 * [merge] builds the result the user agreed to.
 */
object ContactSync {

    enum class Side { THIS_PHONE, OTHER }

    enum class ChangeType { ADDED, EDITED, TRASHED, RESTORED, DELETED }

    /** What a change touched. */
    enum class Field { NAME, PHONE, EMAIL, ADDRESS, WORK, WEBSITE, DATES, RELATION, NOTES, LABELS, FAVORITE, HIDDEN, PHOTO }

    /** A contact changed on one side: [contact] as it is after the change (before it, for [ChangeType.DELETED]). */
    class Change(val uid: String, val type: ChangeType, val contact: Contact, val fields: Set<Field>)

    /**
     * A contact changed differently on both sides since the last sync; null: deleted for good on that
     * side. [olderThere]: the file is an older copy, and its version predates this phone's.
     */
    class Conflict(val uid: String, val local: SyncedContact?, val remote: SyncedContact?, private val olderThere: Boolean = false) {
        val contact: Contact get() = (local ?: remote!!).contact

        /** The newer edit; an edit always beats a deletion, except one from an older copy of the file. */
        val suggested: Side
            get() = when {
                olderThere -> Side.THIS_PHONE
                local == null -> Side.OTHER
                remote == null -> Side.THIS_PHONE
                remote.contact.updated > local.contact.updated -> Side.OTHER
                else -> Side.THIS_PHONE
            }
    }

    class Analysis(
        /** Made on the other phone: syncing brings them here. */
        val incoming: List<Change>,
        /** Made on this phone and not in the file yet: syncing writes them to it. */
        val outgoing: List<Change>,
        val conflicts: List<Conflict>,
        /** The other phone created or deleted labels. */
        val labelsChanged: Boolean,
        /** False on the first sync with a file: deletions can't be told from additions, so nothing is deleted. */
        val hasBase: Boolean,
        /**
         * The file isn't newer than the one this phone last synced, yet it's different: it was put back
         * to an older copy, or both phones saved it at once. Either way, it may lack this phone's last
         * changes: where it has an older version of a contact, or one deleted here for good, that's a
         * conflict (this phone's version suggested), not a change.
         */
        val rollback: Boolean,
        /** Contacts (not in Trash) here that syncing would move to the Trash or delete. */
        val removals: Int,
        val activeHere: Int,
        /** The same contact new on both phones under different uids: the file's uid → this phone's. Syncing takes the file's. */
        val twins: Map<String, String> = emptyMap(),
    ) {
        /** Anything the other phone did, or did differently: the user decides before it's applied. */
        val needsReview: Boolean get() = incoming.isNotEmpty() || conflicts.isNotEmpty() || labelsChanged || rollback

        /** Syncing would remove a large share of this phone's contacts: a sign of a damaged or reset file. */
        val massRemoval: Boolean get() = removals >= MASS_REMOVAL_MIN && removals * 100 >= activeHere * MASS_REMOVAL_PERCENT
    }

    const val MASS_REMOVAL_MIN = 5
    const val MASS_REMOVAL_PERCENT = 20

    fun analyze(base: SyncSnapshot?, local: SyncSnapshot, remote: SyncSnapshot): Analysis {
        val b = base?.contacts?.associateBy { it.contact.uid }
        val l = local.contacts.associateBy { it.contact.uid }
        val r = remote.contacts.associateBy { it.contact.uid }
        val rollback = base != null && remote.generation in 1..base.generation
        val twins = twins(b, l, r)
        val incoming = mutableListOf<Change>()
        val outgoing = mutableListOf<Change>()
        val conflicts = mutableListOf<Conflict>()
        val uids = LinkedHashSet<String>().apply {
            addAll(l.keys)
            addAll(r.keys)
            b?.let { addAll(it.keys) }
        }
        for (uid in uids) {
            if (uid in twins.keys || uid in twins.values) continue
            val li = l[uid]
            val ri = r[uid]
            if (b != null) {
                val bi = b[uid]
                val here = !same(li, bi)
                val there = !same(ri, bi)
                // An older copy's version of a contact this phone has synced since (or deleted for good): never
                // taken without the user's choice.
                val stale = rollback && (older(ri, bi) || (bi == null && li == null && uid in local.gone))
                when {
                    !here && !there -> Unit
                    !there -> outgoing += change(uid, bi, li)
                    !here && stale -> conflicts += Conflict(uid, li, ri, olderThere = true)
                    !here -> incoming += change(uid, bi, ri)
                    same(li, ri) -> Unit
                    else -> conflicts += Conflict(uid, li, ri, olderThere = stale)
                }
            } else {
                when {
                    same(li, ri) -> Unit
                    ri == null -> outgoing += change(uid, null, li)
                    li == null -> incoming += change(uid, null, ri)
                    else -> conflicts += Conflict(uid, li, ri)
                }
            }
        }
        val removals = incoming.count { c ->
            (c.type == ChangeType.TRASHED || c.type == ChangeType.DELETED) && l[c.uid]?.contact?.inTrash == false
        }
        val byName = compareBy<Change> { it.contact.displayName().lowercase() }.thenBy { it.uid }
        return Analysis(
            incoming = incoming.sortedWith(byName),
            outgoing = outgoing.sortedWith(byName),
            conflicts = conflicts.sortedWith(compareBy<Conflict> { it.contact.displayName().lowercase() }.thenBy { it.uid }),
            labelsChanged = !sameLabels(mergedLabels(base, local, remote), local.labels),
            hasBase = base != null,
            rollback = rollback,
            removals = removals,
            activeHere = local.contacts.count { !it.contact.inTrash },
            twins = twins,
        )
    }

    /**
     * This phone's contacts with the other phone's changes the user agreed to: every incoming change,
     * and for each conflict the side in [choices] (else [Conflict.suggested]). This phone's own changes
     * stay; a contact new on both phones takes the file's uid, so the other phone sees no change.
     */
    fun merge(base: SyncSnapshot?, local: SyncSnapshot, remote: SyncSnapshot, choices: Map<String, Side> = emptyMap()): SyncSnapshot {
        val analysis = analyze(base, local, remote)
        val r = remote.contacts.associateBy { it.contact.uid }
        val result = LinkedHashMap<String, SyncedContact>()
        local.contacts.forEach { result[it.contact.uid] = it }
        for (c in analysis.incoming) {
            val theirs = r[c.uid]
            if (theirs == null) result.remove(c.uid) else result[c.uid] = theirs
        }
        for (k in analysis.conflicts) {
            if ((choices[k.uid] ?: k.suggested) != Side.OTHER) continue
            if (k.remote == null) result.remove(k.uid) else result[k.uid] = k.remote
        }
        for ((theirs, mine) in analysis.twins) {
            result.remove(mine)
            result[theirs] = r.getValue(theirs)
        }
        return SyncSnapshot(
            contacts = result.values.toList(),
            gone = local.gone,
            labels = mergedLabels(base, local, remote),
            goneLabels = local.goneLabels,
            generation = maxOf(local.generation, remote.generation),
        )
    }

    /** What differs between two versions of one contact. */
    fun fields(a: SyncedContact, b: SyncedContact): Set<Field> {
        val fields = fields(a.contact, b.contact)
        return if (a.photo.contentEquals(b.photo)) fields else fields + Field.PHOTO
    }

    fun fields(a: Contact, b: Contact): Set<Field> = buildSet {
        val name = a.prefix != b.prefix || a.givenName != b.givenName || a.middleName != b.middleName ||
            a.familyName != b.familyName || a.suffix != b.suffix || a.nickname != b.nickname ||
            a.phoneticGiven != b.phoneticGiven || a.phoneticMiddle != b.phoneticMiddle || a.phoneticFamily != b.phoneticFamily
        if (name) add(Field.NAME)
        if (a.phones != b.phones) add(Field.PHONE)
        if (a.emails != b.emails) add(Field.EMAIL)
        if (a.addresses != b.addresses) add(Field.ADDRESS)
        if (a.company != b.company || a.department != b.department || a.jobTitle != b.jobTitle) add(Field.WORK)
        if (a.websites != b.websites) add(Field.WEBSITE)
        if (a.events != b.events) add(Field.DATES)
        if (a.relations != b.relations) add(Field.RELATION)
        if (a.notes != b.notes) add(Field.NOTES)
        if (labelSet(a) != labelSet(b)) add(Field.LABELS)
        if (a.starred != b.starred) add(Field.FAVORITE)
        if (a.hidden != b.hidden) add(Field.HIDDEN)
    }

    /** Whether [a] and [b] hold the same contacts (dates aside), photos and labels. */
    fun sameContents(a: SyncSnapshot, b: SyncSnapshot): Boolean {
        if (a.contacts.size != b.contacts.size || !sameLabels(a.labels, b.labels)) return false
        val theirs = b.contacts.associateBy { it.contact.uid }
        return a.contacts.all { same(it, theirs[it.contact.uid]) }
    }

    /** A digest of the contacts as the user sees them (dates aside): equal for the same contacts, photos and labels. */
    fun fingerprint(s: SyncSnapshot): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (item in s.contacts.sortedBy { it.contact.uid }) {
            val c = item.contact
            val plain = c.copy(id = 0, photo = 0, created = 0, updated = 0, deleted = if (c.inTrash) 1 else 0, labels = labelSet(c).sorted())
            digest.update(ContactJson.toJson(plain).toString().toByteArray())
            item.photo?.let(digest::update)
            digest.update(0)
        }
        for (name in s.labels.keys.map { it.lowercase() }.sorted()) {
            digest.update(name.toByteArray())
            digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** The same contact as the user sees it (dates aside), in or out of the Trash alike. */
    private fun same(a: SyncedContact?, b: SyncedContact?): Boolean = when {
        a == null || b == null -> a == null && b == null
        else -> a.contact.inTrash == b.contact.inTrash && fields(a, b).isEmpty()
    }

    /** [theirs] is an earlier version of [synced] (the contact as this phone last synced it), or lacks it. */
    private fun older(theirs: SyncedContact?, synced: SyncedContact?): Boolean =
        synced != null && (theirs == null || theirs.contact.updated < synced.contact.updated)

    private fun change(uid: String, from: SyncedContact?, to: SyncedContact?): Change = when {
        to == null -> Change(uid, ChangeType.DELETED, from!!.contact, emptySet())
        from == null -> Change(uid, ChangeType.ADDED, to.contact, emptySet())
        !from.contact.inTrash && to.contact.inTrash -> Change(uid, ChangeType.TRASHED, to.contact, fields(from, to))
        from.contact.inTrash && !to.contact.inTrash -> Change(uid, ChangeType.RESTORED, to.contact, fields(from, to))
        else -> Change(uid, ChangeType.EDITED, to.contact, fields(from, to))
    }

    /**
     * New contacts on each side that are really the same (the same file imported on both phones gives
     * them different uids): other side's uid → this phone's uid, so they aren't doubled.
     */
    private fun twins(b: Map<String, SyncedContact>?, l: Map<String, SyncedContact>, r: Map<String, SyncedContact>): Map<String, String> {
        fun key(c: Contact) = c.displayName().lowercase() + "|" + c.phones.joinToString(",") { it.number }
        val newHere = l.values
            .filter { it.contact.uid !in r && (b == null || it.contact.uid !in b) }
            .groupByTo(HashMap()) { key(it.contact) }
        val pairs = LinkedHashMap<String, String>()
        for (theirs in r.values) {
            if (theirs.contact.uid in l || (b != null && theirs.contact.uid in b)) continue
            val candidates = newHere[key(theirs.contact)] ?: continue
            val mine = candidates.firstOrNull { same(it, theirs) } ?: continue
            candidates.remove(mine)
            pairs[theirs.contact.uid] = mine.contact.uid
        }
        return pairs
    }

    /**
     * Labels on both sides, less those deleted on either since the last sync; without a base, all of
     * them. Label names compare as the app shows them: "Work" and "work" are one label.
     */
    private fun mergedLabels(base: SyncSnapshot?, local: SyncSnapshot, remote: SyncSnapshot): Map<String, Long> {
        val out = SyncSnapshot.labelMap()
        out.putAll(remote.labels)
        out.putAll(local.labels)
        if (base != null) {
            val here = local.labels.keys.mapTo(HashSet()) { it.lowercase() }
            val there = remote.labels.keys.mapTo(HashSet()) { it.lowercase() }
            for (name in base.labels.keys) if (name.lowercase() !in here || name.lowercase() !in there) out.remove(name)
        }
        return out
    }

    private fun sameLabels(a: Map<String, Long>, b: Map<String, Long>): Boolean =
        a.keys.mapTo(HashSet()) { it.lowercase() } == b.keys.mapTo(HashSet()) { it.lowercase() }

    private fun labelSet(c: Contact): Set<String> = c.labels.mapTo(HashSet()) { it.lowercase() }
}
