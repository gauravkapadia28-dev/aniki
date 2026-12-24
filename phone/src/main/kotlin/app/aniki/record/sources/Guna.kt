package app.aniki.record.sources

import android.content.Context
import android.database.Cursor
import android.net.Uri
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Recording
import app.aniki.record.Way
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * What the owner enters in Guna, another app of theirs. Guna hands it over when it is asked, and only once its owner
 * has said so there.
 *
 * Every version of an entry is stored once, withdrawals as well. All of it goes into streams of its own, `guna.*`: the
 * analysis that rests on the devices alone never looks into those.
 */
class Guna : Errand(
    "guna", "Guna", "What you enter there: food, mood, body signs, doses and more. Only the analysis with Guna uses it.",
    Group.ENTERED, Way.KEPT,
) {
    @Volatile override var word: String? = null
        private set
    override val heavy get() = true
    override val watched get() = 5 * 60_000L
    override val every get() = ONCE_A_DAY
    override val patience get() = 3 * 60_000L

    override fun missing(context: Context): String? = when {
        runCatching { context.packageManager.getPackageInfo(APP, 0) }.isFailure -> "Guna isn't on this phone"
        // Another app could give itself the same address.
        context.packageManager.resolveContentProvider(checkNotNull(Doors.GUNA.provider), 0)?.packageName != APP -> "This version of Guna hands nothing over yet"
        else -> null
    }

    override fun run(r: Recording) {
        word = try {
            read(r)
            null
        } catch (e: SecurityException) {
            "Guna doesn't let Aniki in yet. In its settings, switch on \"Let Aniki read my entries\""
        }
    }

    private class Info(val form: Int, val book: String, val newest: Long, val kinds: Set<String>)

    private fun read(r: Recording) {
        val info = r.look(Doors.GUNA, "what there is") { look ->
            r.context.ask(Doors.GUNA, at("info"), arrayOf("format", "db_id", "newest", "kinds")) {
                Info(getInt(0), getString(1), getLong(2), text(3).orEmpty().split(',').filter { it.isNotBlank() }.toSortedSet())
            }.also { look.saw(it.size) }.single()
        }
        check(info.form == FORM) { "this version of Guna hands over in a form that Aniki doesn't know" }
        val mark = r.ledger.mark(MARK)?.split('|')
        // After a restore in Guna, or when another kind was switched on there, everything is gone through once more.
        // What is here already isn't stored again.
        var after = if (mark?.size == 3 && mark[0] == info.book && mark[2].split(',').containsAll(info.kinds)) mark[1].toLong() else 0
        while (after < info.newest) {
            if (Thread.interrupted()) throw InterruptedException()
            after = r.look(Doors.GUNA, "entries") { look ->
                val rows = r.context.ask(Doors.GUNA, at("entries", "after" to after, "limit" to MANY), COLUMNS) { getLong(0) to entry(r) }
                look.saw(rows.size)
                // Beyond the last of fewer than were asked for, there is nothing that may be handed over.
                val top = if (rows.size < MANY) maxOf(info.newest, rows.lastOrNull()?.first ?: 0) else rows.last().first
                look.keep(rows.map { it.second }, MARK, "${info.book}|$top|${info.kinds.joinToString(",")}")
                top
            }
        }
    }

    private fun at(path: String, vararg wanted: Pair<String, Any>): Uri = Uri.Builder().scheme("content").authority(Doors.GUNA.provider).appendPath(path)
        .apply { for ((name, value) in wanted) appendQueryParameter(name, "$value") }.build()

    private fun Cursor.entry(r: Recording): Entry {
        val name = getString(3).takeIf { KIND.matches(it) } ?: "other"
        val from = OffsetDateTime.parse(getString(5)).toInstant()
        val to = OffsetDateTime.parse(getString(6)).toInstant()
        val zone = runCatching { ZoneId.of(getString(8)).rules.getOffset(from).totalSeconds / 60 }.getOrElse { r.zone(from.toEpochMilli()) }
        val content = Json.obj(
            "entry" to getString(1),
            "version" to getLong(2),
            "logged" to OffsetDateTime.parse(getString(9)).toInstant().toEpochMilli(),
            "precision" to text(7),
            "source" to text(10),
            "backfilled" to (getInt(11) == 1).takeIf { it },
            "withdrawn" to (getInt(12) == 1).takeIf { it },
            "ref" to text(13),
            // What can't be read isn't quoted, for this text reaches the report.
            "payload" to Json.Raw(runCatching { JSONObject(getString(4)).toString() }.getOrNull() ?: error("an entry of Guna can't be read")),
        )
        return Entry.packed("guna.$name", from.toEpochMilli(), maxOf(from, to).toEpochMilli(), zone, 1, content, "${getString(1)}@${getLong(2)}")
    }

    private companion object {
        const val APP = "app.guna.tracker"
        const val FORM = 1
        const val MARK = "guna.after"
        const val MANY = 500
        val KIND = Regex("[a-z][a-z0-9_]*")
        val COLUMNS = arrayOf("row", "entry", "version", "kind", "payload", "start", "end", "precision", "tz", "logged", "source", "backfilled", "retracted", "ref")
    }
}
