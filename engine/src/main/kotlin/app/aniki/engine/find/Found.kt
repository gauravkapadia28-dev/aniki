package app.aniki.engine.find

/** How a link came to be asked: named in advance, by the open search, or saved by the owner. */
enum class Origin { ADVANCE, SEARCH, YOURS }

/** When a link is stronger: while [z] is [above] usual, or while it is not. [named] is a date. */
class FoundCondition(val z: String, val above: Boolean, val state: Stand, val sure: Double, val named: Long)

/** A link and what is known of it. [named] is the date on which it was first suspected, null for [Origin.ADVANCE]. [moves] are by date. */
class FoundLink(
    val x: String, val y: String, val lag: Int, val sign: Int, val origin: Origin, val yours: Boolean, val held: Boolean,
    val named: Long?,
    val state: Stand, val small: Double, val large: Double, val days: Int,
    val moves: List<Pair<Long, Stand>>,
    val size: Size?, val thirds: Thirds?, val rival: Rival?,
    val conditions: List<FoundCondition>,
) {
    val id get() = "$x>$y>$lag"
    val sure get() = small + large
}

/** Links that say nearly the same. The first speaks for all. */
class Group(val first: FoundLink, val also: List<FoundLink>)

/** The last weekly check on shuffled days: how many of the copies were [wrong], and [since] when there were too many. */
class Check(val week: Long, val wrong: Int, val since: Long?)

/** What one night found in one version. [asked] is how many questions share the limit of [followAll]. */
class Found(val first: Long, val finished: Long, val links: List<FoundLink>, val events: List<Event>, val check: Check?, val asked: Int)
