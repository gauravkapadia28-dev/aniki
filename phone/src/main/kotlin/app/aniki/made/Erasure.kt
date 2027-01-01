package app.aniki.made

import android.content.Context
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.BLANK
import app.aniki.engine.Kind
import app.aniki.engine.Numbers
import app.aniki.engine.Span
import app.aniki.record.Backup
import app.aniki.record.Prefs
import app.aniki.store.Erased
import app.aniki.store.Ledger
import java.io.File

private const val DAY = 24 * 60 * 60_000L

/** What to erase. */
sealed interface Meant {
    class Stretch(val from: Long, val to: Long) : Meant
    class Source(val id: String) : Meant

    /** What came from one kind of file. */
    class Stream(val name: String) : Meant

    /** A place by its number across all chapters. */
    class Place(val site: Int) : Meant

    /** Somebody by names and numbers. With [exactly], these are all that they go by, and the contacts aren't asked again. */
    class Person(val names: Collection<String>, val exactly: Boolean = false) : Meant
}

/**
 * Erases for good what the owner names (L6): in the ledger, and in everything that was made of it. The backups are files
 * of the owner's; what they still hold is told, and [renew] replaces them.
 */
class Erasure(private val context: Context, private val ledger: Ledger, private val made: Both, private val scribe: Scribe, private val backup: Backup, private val zone: (Long) -> Int) {
    private val eraser = Eraser(ledger)

    /** Which entries it would take. Nothing happens yet. */
    fun picked(meant: Meant): Picked = eraser.withForecasts(named(meant))

    private fun named(meant: Meant): Picked = when (meant) {
        is Meant.Stretch -> eraser.stretch(meant.from, meant.to)
        is Meant.Source -> eraser.source(Doors.of(meant.id).flatMap { it.brings })
        is Meant.Stream -> eraser.source(listOf(meant.name) + if (meant.name == "file.chat") listOf("file.chat_words") else emptyList())
        is Meant.Person -> eraser.person(if (meant.exactly) meant.names.toSet() else goesBy(meant.names))
        is Meant.Place -> {
            val made = made.with
            val atlas = made.atlas()
            val here = made.places().filter { (chapter, place) -> atlas.site(chapter, place) == meant.site }
            val stays = here.flatMap { (chapter, place) -> made.stays(chapter, place) }.filter { it.episode.kind == Kind.STAY }.map { Span(it.episode.from, it.episode.to) }
            atlas.sites.getOrNull(meant.site - 1)?.let { eraser.place(it, stays) } ?: Picked(emptySet())
        }
    }

    /** Everything that somebody goes by whom a page knows as [who]. Whatever has one of these on it goes with them. */
    fun goesBy(who: Collection<String>): Set<String> = eraser.goesBy(alsoLeftOut(who))

    /** [who], and what else those of them go by who are left out. Of them the ledger has no contact. */
    private fun alsoLeftOut(who: Collection<String>): Set<String> {
        val out = who.toMutableSet()
        // A page can have a number as a text message wrote it, and the note as the contacts do.
        fun meant(name: String) = who.any { it == name || Numbers.isOne(it) && Numbers.isOne(name) && Numbers.same(it, name) }
        for ((one, others) in Prefs(context).alike) if ((others + one).any(::meant)) out += others + one
        return out
    }

    /** Copies of an earlier state of the ledger that lie beside it. */
    fun aside(): List<File> = context.databaseList().filter { ("-before-" in it || "-damaged-" in it) && it.endsWith(".db") }.map(context::getDatabasePath)

    /** Erases it. The recorder has to stand still meanwhile, or what it is just holding would come in afterwards. */
    fun erase(meant: Meant, now: Long = System.currentTimeMillis()): Erased = scribe.alone {
        val picked = picked(meant)
        // The recorder was up and its sources were on, so without a word the time would count as one in which nothing happened.
        val blank = when (meant) {
            is Meant.Stretch -> blank(meant.from, minOf(meant.to, now), null)
            is Meant.Source -> ledger.earliest(eraser.names(Doors.of(meant.id).flatMap { it.brings }), 0)?.let { blank(it, now, meant.id) }.orEmpty()
            else -> emptyList()
        }
        val note = ledger.erase(picked.numbers, picked.instead + blank.map { it to null }, backup.holding(picked.numbers), now, zone(now))
        // All of it is made anew from what is left.
        made.delete()
        note
    }

    /** One note for each day, because whoever reads the ledger looks no more than a day back for what began earlier. */
    private fun blank(from: Long, to: Long, source: String?): List<Entry> =
        (from..to step DAY).map { Entry.packed(BLANK, it, minOf(it + DAY - 1, to), zone(it), 1, Json.obj(*listOfNotNull(source?.let { "source" to it }).toTypedArray())) }

    /** Puts one new file in the place of the backups in [files], and drops the copies that lie beside the ledger. */
    fun renew(files: List<String>, now: Long = System.currentTimeMillis()) {
        if (files.isNotEmpty()) backup.renew(files, now)
        for (file in aside()) context.deleteDatabase(file.name)
    }
}
