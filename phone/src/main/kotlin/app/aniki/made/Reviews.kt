package app.aniki.made

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Leaning
import app.aniki.engine.find.REVIEW
import app.aniki.engine.find.Stand
import app.aniki.engine.find.Table
import app.aniki.engine.find.What
import app.aniki.engine.find.guessed
import app.aniki.engine.find.leanings
import app.aniki.store.Erased
import app.aniki.store.Ledger
import app.aniki.ui.Happenings

/** What one version gathered over the 28 days up to [date] (S10). It is only ever compared with, and nothing is worked out from it (E22). */
class Review(
    val side: Side, val date: Long, val from: Long,
    val standing: List<Standing>,
    val found: List<Named>, val faded: List<Named>,
    /** What stood at the review before and didn't come out again. It is taken back. */
    val back: List<Named>,
    val events: List<Happened>,
    /** Hours that nobody recorded. */
    val missed: Double,
    val check: Int?,
    /** Only with Guna: what the version alone doesn't have. */
    val brought: List<String>,
    val guesses: List<Guessing>,
    /** What the links that stood are worth without one source (E9). Reviews from before this was worked out have none. */
    val without: List<Leaning> = emptyList(),
) {
    class Named(val id: String, val sign: Int)
    class Standing(val id: String, val sign: Int, val sure: Double)
    class Happened(val kind: What, val lastBefore: Long, val firstAfter: Long)

    /** How often [by], [lag] days before, told on which side of usual the entry [id] would lie (V7). */
    class Guessing(val id: String, val right: Int, val judged: Int, val by: String, val lag: Int)

    fun json(): String {
        fun named(some: List<Named>) = some.map { mapOf("id" to it.id, "sign" to it.sign) }
        val all = linkedMapOf<String, Any?>(
            "side" to side.name, "date" to date, "from" to from,
            "standing" to standing.map { mapOf("id" to it.id, "sign" to it.sign, "sure" to it.sure) },
            "found" to named(found), "faded" to named(faded), "back" to named(back),
            "events" to events.map { mapOf("kind" to it.kind.name, "lastBefore" to it.lastBefore, "firstAfter" to it.firstAfter) },
            "missed" to missed, "check" to check,
            "without" to without.map { mapOf("id" to it.id, "source" to it.source, "whole" to it.whole, "less" to it.less) },
        )
        if (side == Side.WITH) {
            all["brought"] = brought
            all["guesses"] = guesses.map { mapOf("id" to it.id, "right" to it.right, "judged" to it.judged, "by" to it.by, "lag" to it.lag) }
        }
        return Json.write(all)
    }

    companion object {
        fun read(json: String): Review {
            val all = Json.fields(json)
            val side = Side.valueOf(all["side"] as String)
            fun Map<*, *>.text(name: String) = this[name] as String
            fun Map<*, *>.long(name: String) = (this[name] as Number).toLong()
            fun Map<*, *>.int(name: String) = (this[name] as Number).toInt()
            fun Map<*, *>.double(name: String) = (this[name] as Number).toDouble()
            fun <T> each(name: String, one: (Map<*, *>) -> T) = (all[name] as List<*>).map { one(it as Map<*, *>) }
            fun named(name: String) = each(name) { Named(it.text("id"), it.int("sign")) }
            val with = side == Side.WITH
            return Review(
                side, all.long("date"), all.long("from"),
                each("standing") { Standing(it.text("id"), it.int("sign"), it.double("sure")) },
                named("found"), named("faded"), named("back"),
                each("events") { Happened(What.valueOf(it.text("kind")), it.long("lastBefore"), it.long("firstAfter")) },
                all.double("missed"), (all["check"] as Number?)?.toInt(),
                if (with) (all["brought"] as List<*>).map { it as String } else emptyList(),
                if (with) each("guesses") { Guessing(it.text("id"), it.int("right"), it.int("judged"), it.text("by"), it.int("lag")) } else emptyList(),
                if ("without" in all) each("without") { Leaning(it.text("id"), it.text("source"), it.double("whole"), it.double("less")) } else emptyList(),
            )
        }
    }
}

object Reviews {
    const val STREAM = "made.review"

    /** A table has to begin this long before a review date. */
    private const val LEAST = 56
    private const val HOUR = 3_600_000.0

    /** [alone] is what the version alone found the same night, and [earlier] are the reviews of this version before [date], the newest first. */
    fun of(side: Side, date: Long, found: Found, alone: Found?, earlier: List<Review>, missed: Double, guesses: List<Review.Guessing>, without: List<Leaning> = emptyList()): Review {
        val from = date - REVIEW + 1
        fun standing(some: Found) = some.links.filter { it.state == Stand.STANDS && !it.held }
        fun named(link: FoundLink) = Review.Named(link.id, link.sign)
        fun FoundLink.last(to: Stand) = moves.lastOrNull { it.second == to }?.first
        val now = standing(found)
        val links = found.links.associateBy { it.id }
        val before = earlier.firstOrNull()
        val back = before?.standing.orEmpty().filter { old ->
            val link = links[old.id]
            // A link that is only held back did come out again.
            link?.state != Stand.STANDS && !(link?.state == Stand.FADED && link.moves.last().first > before!!.date)
        }
        val told = earlier.flatMapTo(HashSet()) { review -> review.events.map { it.kind to it.lastBefore } }
        val others = if (side == Side.WITH) alone?.let(::standing)?.mapTo(HashSet()) { it.id } else null
        return Review(
            side, date, from,
            now.map { Review.Standing(it.id, it.sign, it.sure) },
            now.filter { it.last(Stand.STANDS)?.let { day -> day in from..date } == true }.map(::named),
            found.links.filter { !it.held && it.moves.lastOrNull()?.let { (day, to) -> to == Stand.FADED && day in from..date } == true }.map(::named),
            back.map { Review.Named(it.id, it.sign) },
            found.events.filter { it.kind to it.lastBefore !in told }.map { Review.Happened(it.kind, it.lastBefore, it.firstAfter) },
            missed, found.check?.wrong,
            if (others == null) emptyList() else now.map { it.id }.filter { it !in others },
            if (side == Side.WITH) guesses else emptyList(),
            without,
        )
    }

    /** How well each entry with at least 28 days is guessed from what the version alone knows, so not from another entry (V7). */
    fun guesses(table: Table, go: () -> Unit = {}): List<Review.Guessing> {
        val series = table.finished()
        val (entered, others) = series.keys.partition { it.startsWith("told_") }
        return entered.sorted().mapNotNull { told ->
            if (table.raw.getValue(told).count { !it.isNaN() } < REVIEW) return@mapNotNull null
            go()
            guessed(series, told, others, table.first)?.let { Review.Guessing(told, it.right, it.judged, it.by, it.lag) }
        }
    }

    /**
     * Writes the review of the last review date for each version that has none, the version alone first. One that was
     * written is never written again, also when it was erased since. [go] throws when the time is up.
     */
    fun write(ledger: Ledger, made: Both, register: Register, now: Long, go: () -> Unit = {}) {
        for (side in listOf(Side.ALONE, Side.WITH)) {
            val kept = made.of(side)
            val found = kept.found() ?: continue
            val date = Math.floorDiv(found.finished, REVIEW.toLong()) * REVIEW
            if (date - found.first < LEAST) continue
            val key = "$side@$date"
            if (ledger.known(STREAM, listOf(key)).isNotEmpty() || ledger.mark(Erased.MARK + Erased.print(STREAM, key)) != null) continue
            go()
            val zones = kept.zones()
            val missed = Happenings.gaps(ledger, zones.time(date - REVIEW + 1, 0.0), zones.time(date + 1, 0.0), now).sumOf { it.length } / HOUR
            val with = side == Side.WITH
            val known = made.known(side)
            val table = Table.of(known, register.on(side).measures)
            val guesses = if (with) table?.let { guesses(it, go) }.orEmpty() else emptyList()
            val stood = found.links.filter { it.state == Stand.STANDS && !it.held }
            val without = table?.let { leanings(known, it, stood, date, go) }.orEmpty()
            val review = of(side, date, found, if (with) made.alone.found() else null, all(ledger, side).filter { it.date < date }, missed, guesses, without)
            ledger.append(listOf(Entry.packed(STREAM, now, now, zones.at(now), 1, review.json(), key)))
        }
    }

    /** The stored reviews of one version, the newest first. One that can't be read is left out. */
    fun all(ledger: Ledger, side: Side): List<Review> = ledger.read(STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE)
        .mapNotNull { runCatching { Review.read(Entry.text(it.entry.enc, it.entry.body)) }.getOrNull() }
        .filter { it.side == side }.sortedByDescending { it.date }
}
