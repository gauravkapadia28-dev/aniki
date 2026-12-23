package app.aniki.made

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.store.Ledger

/** What the screens call the apps. The names come from the ledger, so an app that is gone keeps its own. */
class Labels(private val ledger: Ledger) {
    private var of: Pair<Long?, Map<String, String>>? = null

    @Synchronized
    fun all(): Map<String, String> {
        val newest = ledger.newest("phone.installed")?.id
        of?.takeIf { it.first == newest }?.let { return it.second }
        return ledger.newestOfEach("phone.installed").mapNotNull { s ->
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            (o["name"] as? String)?.let { "${o["app"]}" to it }
        }.toMap().also { of = newest to it }
    }

    fun of(app: String): String = all()[app] ?: app
}
