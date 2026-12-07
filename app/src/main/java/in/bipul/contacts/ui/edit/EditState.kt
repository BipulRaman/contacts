package `in`.bipul.contacts.ui.edit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactJson
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import org.json.JSONArray
import org.json.JSONObject

/** A date being typed: kept as text until saved, so "3" on the way to "31" isn't lost. */
data class EventDraft(val day: String = "", val month: Int = 0, val year: String = "", val label: String = Labels.BIRTHDAY) {
    val isBlank get() = day.isBlank() && month == 0 && year.isBlank()

    fun toEvent(): Event? {
        val y = year.trim()
        val yearValue = if (y.isEmpty()) null else y.toIntOrNull()?.takeIf { it in 1000..9999 } ?: return null
        val d = day.trim().toIntOrNull() ?: return null
        return PartialDate.of(yearValue, month, d)?.let { Event(it, label) }
    }

    companion object {
        fun of(e: Event) = EventDraft(e.date.day.toString(), e.date.month, e.date.year?.toString().orEmpty(), e.label)
    }
}

/** The contact being edited; it survives rotation and the app being killed in the background. */
@Stable
class EditState(contact: Contact, events: List<EventDraft>, moreFields: Boolean) {
    var contact by mutableStateOf(contact)
    val events = mutableStateListOf<EventDraft>().apply { addAll(events) }
    var moreFields by mutableStateOf(moreFields)
    var notesOpen by mutableStateOf(false)

    /**
     * What's on screen as a contact (blank rows and unfinished dates dropped by [Contact.cleaned]). Every
     * number gets its country code: its own "+code", else [region]'s.
     */
    fun result(region: String): Contact = contact.copy(
        phones = contact.phones.map { p ->
            val number = PhoneNumbers.parts(p.number, region).second
            p.copy(number = if (number.isBlank()) "" else PhoneNumbers.withCountryCode(p.number, region))
        },
        events = events.mapNotNull { it.toEvent() },
    ).cleaned()

    /** Rows with a date that doesn't exist (31 February…). */
    fun invalidDates(): List<Int> = events.indices.filter { !events[it].isBlank && events[it].toEvent() == null }

    companion object {
        /** A contact ready for the form: one empty phone and email row to type into, and ([wholeName]) its name in one piece. */
        fun of(c: Contact, wholeName: Boolean = false): EditState {
            val named = if (wholeName) c.withWholeName() else c
            return EditState(
                named.copy(
                    phones = named.phones.ifEmpty { listOf(Phone("")) },
                    emails = named.emails.ifEmpty { listOf(Email("")) },
                    events = emptyList(),
                ),
                named.events.map(EventDraft::of),
                moreFields = with(named) { listOf(prefix, middleName, suffix, phoneticGiven, phoneticMiddle, phoneticFamily, nickname, department) }
                    .any { it.isNotBlank() },
            )
        }

        val saver = Saver<EditState, String>(
            save = { s ->
                JSONObject()
                    .put("contact", ContactJson.toJson(s.contact).put("id", s.contact.id))
                    .put("events", JSONArray(s.events.map { JSONObject().put("d", it.day).put("m", it.month).put("y", it.year).put("l", it.label) }))
                    .put("more", s.moreFields)
                    .toString()
            },
            restore = { text ->
                val o = JSONObject(text)
                val c = o.getJSONObject("contact")
                val events = o.getJSONArray("events").let { a ->
                    (0 until a.length()).map { i -> a.getJSONObject(i).let { EventDraft(it.optString("d"), it.optInt("m"), it.optString("y"), it.optString("l")) } }
                }
                EditState(ContactJson.fromJson(c, c.optLong("id")), events, o.optBoolean("more"))
            },
        )
    }
}
