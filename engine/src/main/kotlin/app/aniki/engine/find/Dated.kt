package app.aniki.engine.find

/** What has a date of its own (E16). There is no search for dates on which something changed. */
enum class What { TRIP, HOME, WORK }

/**
 * Something that happened on a date, and what was different afterwards. All are dates. [explained] has, by measure, what
 * else could explain a difference.
 */
class Event(val kind: What, val lastBefore: Long, val firstAfter: Long, val changed: List<Changed>, val explained: Map<String, String>)

/** An update or a new device, in words. */
class Change(val date: Long, val what: String)
