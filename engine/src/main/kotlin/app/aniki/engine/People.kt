package app.aniki.engine

import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * With whom the owner speaks on the phone. An entry says in `with`: `over` how many of the last days, the `least` number of
 * calls it takes, and the `words` for what came out. The days are those of the first measure that the entry reads.
 */
object People {
    /** A call that was taken. [out] is null when an app made it, because then nobody knows who called. */
    private class Call(val at: Long, val who: String?, val out: Boolean?)

    val computes = mapOf(
        /** How the calls that the owner made are spread over people, after Saramäki and others, 2014. */
        "callees" to Computation { work ->
            val days = work.only(recent(work, 0))
            val counts = ranked(enough(work, days.size, calls(work, days).filter { it.out == true && it.who != null }))
            val all = counts.sumOf { it.second }.toDouble()
            val three = counts.take(3).sumOf { it.second } / all
            val even = if (counts.size < 2) 0.0 else -counts.sumOf { (_, n) -> n / all * ln(n / all) } / ln(counts.size.toDouble())
            told(
                work, side(work, three), "first" to counts.first().first, "first_in_100" to hundred(counts.first().second / all), "three_in_100" to hundred(three),
                "people" to counts.size, "evenness" to even, "calls" to all.toInt(), "days" to days.size,
            )
        },

        /** Whether the people whom the owner calls are those of the same time before. */
        "circle" to Computation { work ->
            val late = recent(work, 0)
            val early = recent(work, 1)
            // A half that was hardly seen would make everybody in the other one new.
            for (half in listOf(late, early)) if (half.size < work.method.days / 2) throw NotYet(work.method.days / 2 - half.size)
            val (now, before) = listOf(late, early).map { half -> enough(work, half.size, calls(work, half).filter { it.out == true && it.who != null }).map { it.who!! }.toSet() }
            work.only(early + late)
            val both = (now intersect before).size
            val share = both / (now union before).size.toDouble()
            told(work, side(work, share), "people" to (now union before).size, "both" to both, "both_in_100" to hundred(share), "new" to (now - before).size, "no_longer" to (before - now).size, "days" to early.size + late.size)
        },

        /** Who calls whom, over all and with the one whom the owner speaks to most. */
        "starts" to Computation { work ->
            val days = work.only(recent(work, 0))
            val some = enough(work, days.size, calls(work, days).filter { it.out != null && it.who != null })
            val (first, often) = ranked(some).first()
            val yours = some.count { it.out == true }
            told(work, "one", "yours" to yours, "calls" to some.size, "yours_in_100" to hundred(yours / some.size.toDouble()), "first" to first, "with_first" to often, "yours_with_first" to some.count { it.out == true && it.who == first }, "days" to days.size)
        },

        /** In which quarter of the day the calls begin, as Aledavood and others, 2015, divide it. */
        "call_times" to Computation { work ->
            val days = work.only(recent(work, 0))
            val hours = enough(work, days.size, calls(work, days)).map { work.known.zones.hour(it.at) }
            val quarters = (0 until 4).map { q -> hours.count { (it / 6).toInt().coerceIn(0, 3) == q } / hours.size.toDouble() }
            val fullest = quarters.indices.maxBy { quarters[it] }
            told(
                work, "one", "fullest" to QUARTERS[fullest], "fullest_in_100" to hundred(quarters[fullest]), "night_in_100" to hundred(quarters[0]), "morning_in_100" to hundred(quarters[1]),
                "afternoon_in_100" to hundred(quarters[2]), "evening_in_100" to hundred(quarters[3]), "spread" to Rhythms.clock(hours).second, "calls" to hours.size, "days" to days.size,
            )
        },
    )

    private val QUARTERS = listOf("between midnight and six", "between six and noon", "between noon and six", "between six and midnight")

    /** The valid days of the last stretch, or of the one so many stretches [back]. */
    private fun recent(work: Work, back: Int): List<Figure> {
        val over = work.method.number("over", 84.0).toInt()
        val end = work.first.last().day - back * over
        return work.first.filter { it.day > end - over && it.day <= end }
    }

    /** All calls on [days], each with the name that its number has in any of the calls. */
    private fun calls(work: Work, days: List<Figure>): List<Call> {
        val valid = days.map { it.day }.toSet()
        val spans = work.known.days.filter { it.number in valid }.sortedBy { it.from }
        val all = work.known.episodes(Kind.CALL)
        val names = all.mapNotNull { c -> (c.detail["number"] as? String)?.let { n -> c.what?.takeIf { it != n }?.let { n to it } } }
        // Of a number that has had two names, the last one counts.
        val directory = Directory(listOf(names.reversed().distinctBy { it.first }.toMap()), all.mapNotNull { it.what })
        work.go()
        return all.filter { c -> spans.binarySearch { if (it.to <= c.from) -1 else if (it.from > c.from) 1 else 0 } >= 0 }
            .map { c -> Call(c.from, c.what?.let(directory::name), when (c.detail["way"]) { "out" -> true; "in" -> false; else -> null }) }
    }

    /** [some], if they are as many as the entry wants. Otherwise it says after how many days there should be, at the pace so far. */
    private fun enough(work: Work, days: Int, some: List<Call>): List<Call> {
        val least = work.method.number("least", 20.0)
        if (some.size >= least) return some
        throw NotYet(if (some.isEmpty()) work.method.days else ceil(days * (least / some.size - 1)).toInt().coerceAtLeast(1))
    }

    /** Everybody with how often, the most frequent first. */
    private fun ranked(some: List<Call>): List<Pair<String, Int>> = some.groupingBy { it.who!! }.eachCount().toList().sortedWith(compareBy({ -it.second }, { it.first }))

    private fun side(work: Work, share: Double): String {
        val numbers = requireNotNull(work.method.yardstick) { "it has nothing to compare with" }.numbers
        return if (share < numbers.getValue("low")) "below" else if (share > numbers.getValue("high")) "above" else "within"
    }

    private fun hundred(share: Double) = (share * 100).roundToInt()

    /** The result, and the sentence that the entry has for this [side], with the numbers filled in. */
    private fun told(work: Work, side: String, vararg says: Pair<String, Any?>): Map<String, Any?> {
        val out = linkedMapOf(*says)
        val words = requireNotNull((work.method.with["words"] as? Map<*, *>)?.get(side)) { "it has no words for \"$side\"" }
        out["in_words"] = HOLE.replace("$words") { hole -> "${requireNotNull(out[hole.groupValues[1]]) { "nothing is called ${hole.value}" }}" }
        return out
    }

    private val HOLE = Regex("\\{([a-z0-9_]+)\\}")
}
