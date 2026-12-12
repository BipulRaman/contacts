package `in`.bipul.contacts.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Contact <-> JSON, used for the database rows, the JSON backup format and the edit screen's
 * saved draft. Empty fields are left out, so a row only holds what the contact has.
 */
object ContactJson {

    fun toJson(c: Contact): JSONObject = JSONObject().apply {
        text("uid", c.uid)
        text("prefix", c.prefix)
        text("given", c.givenName)
        text("middle", c.middleName)
        text("family", c.familyName)
        text("suffix", c.suffix)
        text("phoneticGiven", c.phoneticGiven)
        text("phoneticMiddle", c.phoneticMiddle)
        text("phoneticFamily", c.phoneticFamily)
        text("nickname", c.nickname)
        text("company", c.company)
        text("department", c.department)
        text("jobTitle", c.jobTitle)
        list("phones", c.phones) {
            JSONObject().put("number", it.number).put("label", it.label).apply { if (it.primary) put("primary", true) }
        }
        list("emails", c.emails) {
            JSONObject().put("address", it.address).put("label", it.label).apply { if (it.primary) put("primary", true) }
        }
        list("addresses", c.addresses) {
            JSONObject().apply {
                text("street", it.street)
                text("poBox", it.poBox)
                text("neighborhood", it.neighborhood)
                text("city", it.city)
                text("region", it.region)
                text("postcode", it.postcode)
                text("country", it.country)
                put("label", it.label)
            }
        }
        list("websites", c.websites) { JSONObject().put("url", it.url).put("label", it.label) }
        list("events", c.events) { JSONObject().put("date", it.date.iso()).put("label", it.label) }
        list("relations", c.relations) { JSONObject().put("name", it.name).put("label", it.label) }
        text("notes", c.notes)
        if (c.labels.isNotEmpty()) put("labels", JSONArray(c.labels))
        if (c.starred) put("starred", true)
        // Contacts saved before open ones existed were all hidden: only open ones are marked.
        if (!c.hidden) put("open", true)
        if (c.photo != 0L) put("photo", c.photo)
        if (c.created != 0L) put("created", c.created)
        if (c.updated != 0L) put("updated", c.updated)
        if (c.deleted != 0L) put("deleted", c.deleted)
    }

    fun fromJson(o: JSONObject, id: Long = 0): Contact = Contact(
        id = id,
        uid = o.optString("uid"),
        prefix = o.optString("prefix"),
        givenName = o.optString("given"),
        middleName = o.optString("middle"),
        familyName = o.optString("family"),
        suffix = o.optString("suffix"),
        phoneticGiven = o.optString("phoneticGiven"),
        phoneticMiddle = o.optString("phoneticMiddle"),
        phoneticFamily = o.optString("phoneticFamily"),
        nickname = o.optString("nickname"),
        company = o.optString("company"),
        department = o.optString("department"),
        jobTitle = o.optString("jobTitle"),
        phones = o.objects("phones").map {
            Phone(it.optString("number"), it.optString("label", Labels.MOBILE), it.optBoolean("primary"))
        },
        emails = o.objects("emails").map {
            Email(it.optString("address"), it.optString("label", Labels.HOME), it.optBoolean("primary"))
        },
        addresses = o.objects("addresses").map {
            Address(
                street = it.optString("street"), poBox = it.optString("poBox"),
                neighborhood = it.optString("neighborhood"), city = it.optString("city"),
                region = it.optString("region"), postcode = it.optString("postcode"),
                country = it.optString("country"), label = it.optString("label", Labels.HOME),
            )
        },
        websites = o.objects("websites").map { Website(it.optString("url"), it.optString("label", Labels.HOMEPAGE)) },
        events = o.objects("events").mapNotNull { e ->
            PartialDate.parseIso(e.optString("date"))?.let { Event(it, e.optString("label", Labels.OTHER)) }
        },
        relations = o.objects("relations").map { Relation(it.optString("name"), it.optString("label", Labels.RELATIVE)) },
        notes = o.optString("notes"),
        labels = o.optJSONArray("labels")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
        starred = o.optBoolean("starred"),
        hidden = !o.optBoolean("open"),
        photo = o.optLong("photo"),
        created = o.optLong("created"),
        updated = o.optLong("updated"),
        deleted = o.optLong("deleted"),
    )

    private fun JSONObject.text(key: String, value: String) {
        if (value.isNotEmpty()) put(key, value)
    }

    private fun <T> JSONObject.list(key: String, items: List<T>, toJson: (T) -> JSONObject) {
        if (items.isNotEmpty()) put(key, JSONArray().apply { items.forEach { put(toJson(it)) } })
    }

    private fun JSONObject.objects(key: String): List<JSONObject> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }
}
