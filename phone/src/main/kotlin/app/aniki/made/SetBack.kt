package app.aniki.made

import app.aniki.engine.find.Found
import app.aniki.engine.find.Origin
import app.aniki.engine.find.STANDS
import app.aniki.engine.find.Stand

/** Findings that stood, and went back on trial on [date] because more questions shared the limit from then on. */
class SetBack(val date: Long, val ids: List<String>) {
    companion object {
        /** What the night that found [now] set back from what stood [before] it, or null. */
        fun between(before: Found?, now: Found): SetBack? {
            if (before == null || now.asked <= before.asked) return null
            // What the open search finds has no share in the limit, and one that goes the other way by now isn't the same finding.
            fun those(found: Found, state: Stand) = found.links.filter { it.state == state && it.origin != Origin.SEARCH }.map { Triple(it.id, it.sign, it.aside) } + found.cases.filter { it.state == state }.map { Triple(it.id, it.sign, it.aside) }
            // One that something beside it keeps on trial is there for another reason.
            val trial = those(now, Stand.TRIAL).filter { (_, _, aside) -> aside.shown(1.0) >= STANDS }.map { (id, sign) -> id to sign }.toSet()
            return those(before, Stand.STANDS).map { (id, sign) -> id to sign }.filter { it in trial }.takeIf { it.isNotEmpty() }?.let { some -> SetBack(now.finished + 1, some.map { it.first }) }
        }
    }
}
