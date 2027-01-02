package app.aniki.made

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.find.Saved
import app.aniki.store.Ledger

const val QUESTION = "said.question"
private const val MINUTE = 60_000L
private const val DAY = 24 * 60 * MINUTE

/** The questions that the owner saved and didn't take back (S8), each with the date from which it is asked. */
fun saved(ledger: Ledger): List<Saved> {
    if (QUESTION !in ledger.names()) return emptyList()
    val open = LinkedHashMap<String, Saved>()
    for (s in ledger.read(QUESTION, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }) {
        val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
        val x = o["x"] as? String ?: continue
        val y = o["y"] as? String ?: continue
        val lag = (o["lag"] as? Number)?.toInt() ?: continue
        val sign = (o["sign"] as? Number)?.toInt() ?: continue
        val id = "$x>$y>$lag"
        // Saved again while it is open, it keeps the days that it has.
        if (o["gone"] == true) open -= id else if (id !in open) open[id] = Saved(x, y, lag, sign, Math.floorDiv(s.entry.t0 + s.entry.zone * MINUTE, DAY))
    }
    return open.values.toList()
}
