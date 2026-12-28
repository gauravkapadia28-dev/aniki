package app.aniki.made

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.store.Ledger

/** What the owner said about something that Aniki understood: that it is right, that it is wrong, or that it shouldn't be looked into. [says] is what stood there then. */
class Verdict(val says: String, val word: String) {
    companion object {
        const val STREAM = "said.verdict"
        const val RIGHT = "right"
        const val WRONG = "wrong"
        const val LEAVE = "leave"

        /** The last word on each. One that was taken back is gone. */
        fun all(ledger: Ledger): Map<String, Verdict> {
            val out = HashMap<String, Verdict>()
            if (STREAM in ledger.names()) for (s in ledger.read(STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }) {
                val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
                val of = o["of"] as? String ?: continue
                val word = o["verdict"] as? String
                if (word == null) out -= of else out[of] = Verdict(o["says"] as? String ?: "", word)
            }
            return out
        }

        /** What isn't to be looked into any more. */
        fun left(ledger: Ledger): Set<String> = all(ledger).filterValues { it.word == LEAVE }.keys

        /** How many last words were right and how many were wrong. "Don't look into this" counts for neither. */
        fun counted(some: Collection<Verdict>): Pair<Int, Int> = some.count { it.word == RIGHT } to some.count { it.word == WRONG }
    }
}
