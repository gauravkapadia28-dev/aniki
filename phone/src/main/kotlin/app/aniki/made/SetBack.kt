package app.aniki.made

import app.aniki.engine.find.Found
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand

/** Findings that stood, and went back on trial on [date] because more questions shared the limit from then on. */
class SetBack(val date: Long, val ids: List<String>) {
    companion object {
        /** What the night that found [now] set back from what stood [before] it, or null. */
        fun between(before: Found?, now: Found): SetBack? {
            if (before == null || now.asked <= before.asked) return null
            // What the open search finds has no share in the limit, and one that goes the other way by now isn't the same finding.
            fun those(found: Found, state: Stand) = found.links.filter { it.state == state && it.origin != Origin.SEARCH }.map { it.id to it.sign } + found.cases.filter { it.state == state }.map { it.id to it.sign }
            val trial = those(now, Stand.TRIAL).toSet()
            return those(before, Stand.STANDS).filter { it in trial }.takeIf { it.isNotEmpty() }?.let { some -> SetBack(now.finished + 1, some.map { it.first }) }
        }
    }
}
