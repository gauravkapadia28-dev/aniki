package app.aniki.made

import app.aniki.engine.find.Found
import app.aniki.engine.find.Stand

/** Findings that stood, and went back on trial on [date] because more questions shared the limit from then on. */
class SetBack(val date: Long, val ids: List<String>) {
    companion object {
        /** What the night that found [now] set back from what stood [before] it, or null. */
        fun between(before: Found?, now: Found): SetBack? {
            if (before == null || now.asked <= before.asked) return null
            val stood = before.links.filter { it.state == Stand.STANDS && !it.held }.map { it.id } + before.cases.filter { it.state == Stand.STANDS }.map { it.id }
            val trial = (now.links.filter { it.state == Stand.TRIAL }.map { it.id } + now.cases.filter { it.state == Stand.TRIAL }.map { it.id }).toSet()
            return stood.filter { it in trial }.takeIf { it.isNotEmpty() }?.let { SetBack(now.finished + 1, it) }
        }
    }
}
