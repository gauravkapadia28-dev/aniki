package app.aniki.engine.find

import app.aniki.core.Json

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
    /** What the tools say beside it, see [Beside]. */ val aside: Aside = Aside.NONE,
) {
    val id get() = "$x>$y>$lag"

    /** How sure it may be shown, and [believed] is how sure it is by itself. */
    val sure get() = aside.shown(believed)
    val believed get() = small + large
}

/**
 * A question about the days with something, after an event or before a start, and what is known of it. [outcome] is the measure
 * that is looked at, [cases] how many there were so far, and [middle] the median of how far they lay off, in spreads.
 */
class FoundCase(
    val id: String, val title: String, val outcome: String, val sign: Int,
    val state: Stand, val small: Double, val large: Double, val cases: Int,
    val moves: List<Pair<Long, Stand>>, val middle: Double?, val aside: Aside = Aside.NONE,
) {
    val sure get() = aside.shown(believed)
    val believed get() = small + large
}

/** Links that say nearly the same. The first speaks for all. */
class Group(val first: FoundLink, val also: List<FoundLink>)

/** The last weekly check on shuffled days: how many of the copies were [wrong], and [since] when there were too many. */
class Check(val week: Long, val wrong: Int, val since: Long?)

/** What one night found in one version. [asked] is how many questions share the limit of [followAll]. */
class Found(
    val first: Long, val finished: Long, val links: List<FoundLink>, val events: List<Event>, val check: Check?, val asked: Int,
    val cases: List<FoundCase> = emptyList(),
) {
    fun json(): String = Json.obj(
        "first" to first,
        "finished" to finished,
        "links" to links.map(::write),
        "events" to events.map(::write),
        "check" to check?.let { mapOf("week" to it.week, "wrong" to it.wrong, "since" to it.since) },
        "asked" to asked,
        "cases" to cases.map(::write),
    )

    companion object {
        /** Puts links together whose measures are of the same two families, with the same lag. */
        fun groups(links: List<FoundLink>, families: Map<String, String>): List<Group> =
            links.groupBy { Triple(families[it.x] ?: it.x, families[it.y] ?: it.y, it.lag) }
                .values.map { Group(it.first(), it.drop(1)) }

        fun of(json: String): Found {
            val all = Json.fields(json)
            return Found(
                all.long("first"), all.long("finished"), all.each("links", ::link), all.each("events", ::event),
                all.part("check")?.let { Check(it.long("week"), it.int("wrong"), (it["since"] as Number?)?.toLong()) },
                all.int("asked"),
                // What was found before there were any is read until the night has looked again.
                if (all["cases"] == null) emptyList() else all.each("cases", ::case),
            )
        }

        private fun write(link: FoundLink): Map<String, Any?> = with(link) {
            mapOf(
                "x" to x, "y" to y, "lag" to lag, "sign" to sign, "origin" to origin, "yours" to yours, "held" to held,
                "named" to named, "state" to state, "small" to small, "large" to large, "days" to days,
                "moves" to written(moves),
                "size" to size?.let { mapOf("r" to it.r, "low" to it.low, "high" to it.high, "days" to it.days) },
                "thirds" to thirds?.let { mapOf("few" to it.few, "many" to it.many) },
                "rival" to rival?.let { mapOf("kind" to it.kind, "other" to it.other) },
                "conditions" to conditions.map {
                    mapOf("z" to it.z, "above" to it.above, "state" to it.state, "sure" to it.sure, "named" to it.named)
                },
                "told" to told(aside.told), "limits" to limits(aside.limits),
            )
        }

        private fun write(case: FoundCase): Map<String, Any?> = with(case) {
            mapOf(
                "id" to id, "title" to title, "outcome" to outcome, "sign" to sign, "state" to state, "small" to small, "large" to large,
                "cases" to cases, "moves" to written(moves), "middle" to middle, "told" to told(aside.told), "limits" to limits(aside.limits),
            )
        }

        private fun told(told: List<Told>) = told.map { mapOf("tool" to it.tool, "on" to it.on, "version" to it.version, "line" to it.note?.line, "most" to it.note?.most, "half" to (it.note?.half == true), "cut" to it.cut) }
        private fun limits(limits: List<Limit>) = limits.map { listOf(it.from, it.to) }

        private fun aside(all: Map<*, *>): Aside = if (all["told"] == null) Aside.NONE else Aside(
            all.each("told") { Told(it.text("tool"), it.long("on"), (it["line"] as String?)?.let { line -> Note(line, (it["most"] as Number?)?.toDouble(), it["half"] as Boolean) }, it.int("version"), it["cut"] as Boolean) },
            (all["limits"] as List<*>).map { (it as List<*>).let { (from, to) -> Limit((from as Number).toLong(), (to as Number?)?.toLong()) } },
        )

        private fun written(moves: List<Pair<Long, Stand>>) = moves.map { listOf(it.first, it.second) }

        private fun write(event: Event): Map<String, Any?> = with(event) {
            mapOf(
                "kind" to kind, "lastBefore" to lastBefore, "firstAfter" to firstAfter,
                "changed" to changed.map {
                    mapOf("measure" to it.measure, "chance" to it.chance, "shift" to it.shift, "lasted" to it.lasted)
                },
                "explained" to explained,
            )
        }

        private fun link(all: Map<*, *>) = FoundLink(
            all.text("x"), all.text("y"), all.int("lag"), all.int("sign"), Origin.valueOf(all.text("origin")),
            all["yours"] as Boolean, all["held"] as Boolean, (all["named"] as Number?)?.toLong(),
            Stand.valueOf(all.text("state")), all.double("small"), all.double("large"), all.int("days"),
            moves(all),
            all.part("size")?.let { Size(it.double("r"), it.double("low"), it.double("high"), it.int("days")) },
            all.part("thirds")?.let { Thirds(it.double("few"), it.double("many")) },
            all.part("rival")?.let { Rival(Other.valueOf(it.text("kind")), it["other"] as String?) },
            all.each("conditions") {
                FoundCondition(it.text("z"), it["above"] as Boolean, Stand.valueOf(it.text("state")), it.double("sure"), it.long("named"))
            },
            aside(all),
        )

        private fun case(all: Map<*, *>) = FoundCase(
            all.text("id"), all.text("title"), all.text("outcome"), all.int("sign"),
            Stand.valueOf(all.text("state")), all.double("small"), all.double("large"), all.int("cases"), moves(all), (all["middle"] as Number?)?.toDouble(), aside(all),
        )

        private fun moves(all: Map<*, *>) = (all["moves"] as List<*>).map { (it as List<*>).let { (date, to) -> (date as Number).toLong() to Stand.valueOf(to as String) } }

        private fun event(all: Map<*, *>) = Event(
            What.valueOf(all.text("kind")), all.long("lastBefore"), all.long("firstAfter"),
            all.each("changed") { Changed(it.text("measure"), it.double("chance"), it.double("shift"), it["lasted"] as Boolean) },
            (all["explained"] as Map<*, *>).entries.associate { it.key as String to it.value as String },
        )

        private fun Map<*, *>.text(name: String) = this[name] as String
        private fun Map<*, *>.long(name: String) = (this[name] as Number).toLong()
        private fun Map<*, *>.int(name: String) = (this[name] as Number).toInt()
        private fun Map<*, *>.double(name: String) = (this[name] as Number).toDouble()
        private fun Map<*, *>.part(name: String) = this[name] as Map<*, *>?
        private fun <T> Map<*, *>.each(name: String, one: (Map<*, *>) -> T) = (this[name] as List<*>).map { one(it as Map<*, *>) }
    }
}
