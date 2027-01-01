package app.aniki.ui

import app.aniki.Aniki
import app.aniki.core.Streams
import app.aniki.engine.Numbers
import app.aniki.engine.Tie
import app.aniki.made.Meant
import app.aniki.record.RecorderService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Something that can be erased: what it is called, what goes with it, and how many entries that are. [forecasts] go along with them. */
class Doomed(val title: String, val about: String, val entries: Int, val meant: Meant, val forecasts: Boolean)

/** What came of it: how many entries are gone, which backup files still hold them, and how many copies lie beside the ledger. */
class Gone(val entries: Int, val files: List<String>, val aside: Int)

/** The hours of a day to choose from. [says] writes a time out. */
class Hours(val title: String, val from: Long, val to: Long, val says: (Long) -> String)

/** Erases what the owner names, by the same names as the pages (L6). */
class Erasing(private val app: Aniki, private val story: Story, private val finder: Finder) {
    suspend fun hours(day: Long): Hours? = story.hours(day)

    /** Counts what [what] stands for: `source:calls`, `place:3`, `tie:PERSON:Robin`, or a day with the time [from] and [to]. */
    suspend fun doomed(what: String, from: Long = 0, to: Long = 0): Doomed? = withContext(Dispatchers.IO) {
        val name = what.substringAfter(':')
        val (title, about, meant) = when (what.substringBefore(':')) {
            "source" -> Triple(
                "Everything from \"${app.recorder.state.value.sources.firstOrNull { it.source.id == name }?.source?.title ?: name}\"",
                "All that this source has brought since the beginning. A note stays that nothing is known of it until today. The source stays switched on. If nothing new is to come either, switch it off as well.", Meant.Source(name),
            )
            "place" -> Triple(
                "Where \"${story.place(name.toInt())?.title ?: return@withContext null}\" is",
                "Positions near it, its Wi-Fi, the mobile cells while you were there, the weather of those days, and the name you gave it. That you were somewhere for those hours can still be told, and what you did on the phone meanwhile, but not where.",
                Meant.Place(name.toInt()),
            )
            "table" -> Triple(
                "\"${Streams.describe(name).title}\" from your files", "Every row of this kind, from all the files that you added. The files themselves stay where they are, and you can add them again.", Meant.Stream(name),
            )
            "tie" -> finder.tie(Tie.valueOf(name.substringBefore(':')), name.substringAfter(':'))?.let { tie ->
                val all = app.erasure.goesBy(tie.keys)
                val besides = besides(tie.title, all)
                val too = if (besides.isEmpty()) "" else " They also go by ${besides.joinToString(", ")}. Everything with those is erased too."
                Triple("\"${tie.title}\"", "Every call, text message, message and notification with them, and what it said.$too What others wrote about them stays.", Meant.Person(all, exactly = true))
            } ?: return@withContext null
            else -> {
                val hours = story.hours(name.toLong()) ?: return@withContext null
                Triple("${hours.title}, ${hours.says(from)} to ${hours.says(to)}", "Everything that every source recorded in this time. What the recorder says about itself stays, with a note that nothing is known of this time any more.", Meant.Stretch(from, to))
            }
        }
        val picked = app.erasure.picked(meant)
        Doomed(title, about, picked.numbers.size, meant, picked.forecasts)
    }

    /** Erases it. The recorder stands still meanwhile and then goes on. */
    suspend fun erase(doomed: Doomed): Gone = withContext(Dispatchers.IO + NonCancellable) {
        app.still = true
        RecorderService.end(app)
        try {
            // What it was just holding is written on the way out, and erased with the rest.
            delay(1_500)
            val note = app.erasure.erase(doomed.meant)
            Gone(note.count, note.files, app.erasure.aside().size)
        } finally {
            app.still = false
            RecorderService.ensure(app, "went on after something was erased")
        }
    }

    suspend fun renew(gone: Gone) = withContext(Dispatchers.IO + NonCancellable) { app.erasure.renew(gone.files) }
}

/** What is in [all] and isn't [title] itself, names first and each number once. It can't be undone, so the page names every one of them. */
internal fun besides(title: String, all: Set<String>): List<String> {
    val out = ArrayList<String>()
    for (name in all) if ((out + title).none { it == name || Numbers.isOne(it) && Numbers.isOne(name) && Numbers.same(it, name) }) out += name
    return out.sortedWith(compareBy({ Numbers.isOne(it) }, { it.lowercase() }))
}
