package app.aniki.ui

import app.aniki.engine.View
import app.aniki.made.Verdict

/** The sentences with which Portrait begins, and the picture that belongs to the first of them. */
class Opening(val some: List<Learned>, val chart: Columns?)

/** So many sentences stand on top. */
private const val FIRST = 3

/** From here on a sentence is sure enough to be shown with its picture. */
private const val SHOWN = 0.7

/**
 * Picks the sentences on top from [all]: the surest first, and each from another part of life as far as there are enough.
 * [pictures] has what can be drawn, by the method, and [view] says over which days a method looks.
 */
fun opening(all: List<Learned>, pictures: Map<String, Columns>, view: (String) -> View?): Opening {
    val there = all.filter { it.found && it.verdict != Verdict.WRONG }
    val thinks = there.filter { it.ground == Ground.THINKS && view(it.id) != View.NONE }.sortedByDescending { it.sure ?: -1.0 }
    val drawn = thinks.firstOrNull { it.id in pictures && (it.sure ?: 0.0) >= SHOWN }
    val some = listOfNotNull(drawn ?: thinks.firstOrNull()).toMutableList()
    for (from in listOf(thinks, there.filter { it.ground == Ground.SEEN })) {
        while (some.size < FIRST) {
            val left = from.filter { it !in some }
            some += left.firstOrNull { one -> some.none { it.part == one.part } } ?: left.firstOrNull() ?: break
        }
    }
    return Opening(some, drawn?.let { pictures[it.id] })
}
