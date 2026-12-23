package app.aniki.core

/**
 * What is new in a calendar. That a meeting is no longer there tells as much as that it was, and the calendar itself
 * doesn't say so. An entry's key is the event, `@` its beginning, `#` and a mark of its contents.
 */
object Plans {
    /**
     * What to store at time [now]: [there] are the events the calendar holds, and [stored] those of the ledger, in the
     * order in which they came. Whatever begins between [now] and [until] and is missing counts as gone, unless it is from
     * a calendar that is [left] out.
     */
    fun news(stored: List<Entry>, there: List<Entry>, now: Long, until: Long, left: Set<String> = emptySet()): List<Entry> {
        val last = LinkedHashMap<String, Entry>()
        for (e in stored) e.key?.let { last[event(it)] = e }
        val holds = there.mapNotNullTo(HashSet()) { it.key?.let(::event) }
        // An event that comes back is news, although the same words are in the ledger already.
        val again = there.map { e -> if (e.key?.let { last[event(it)] }?.let(::gone) == true) Entry(e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, "${e.key}@$now") else e }
        val missing = last.filter { (key, e) -> key !in holds && e.t0 > now && e.t0 < until && !gone(e) && Json.fields(Entry.text(e.enc, e.body))["calendar"] !in left }
            .map { (key, e) -> Entry.packed(e.stream, e.t0, e.t1, e.zone, 1, Json.obj("gone" to true), "$key#gone@$now") }
        return again + missing
    }

    private fun event(key: String) = key.substringBefore('#')
    private fun gone(e: Entry) = Json.fields(Entry.text(e.enc, e.body))["gone"] == true
}
