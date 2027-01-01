package app.aniki.made

import android.content.Context
import app.aniki.core.Doors
import app.aniki.engine.Kind
import app.aniki.engine.Numbers
import app.aniki.engine.Span
import app.aniki.record.Backup
import app.aniki.record.Prefs
import app.aniki.store.Erased
import app.aniki.store.Ledger
import java.io.File

/** What to erase. */
sealed interface Meant {
    class Stretch(val from: Long, val to: Long) : Meant
    class Source(val id: String) : Meant

    /** What came from one kind of file. */
    class Stream(val name: String) : Meant

    /** A place by its number across all chapters. */
    class Place(val site: Int) : Meant

    /** Somebody by all the names and numbers they go by. */
    class Person(val names: List<String>) : Meant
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
        is Meant.Person -> eraser.person(alsoLeftOut(meant.names))
        is Meant.Place -> {
            val made = made.with
            val atlas = made.atlas()
            val here = made.places().filter { (chapter, place) -> atlas.site(chapter, place) == meant.site }
            val stays = here.flatMap { (chapter, place) -> made.stays(chapter, place) }.filter { it.episode.kind == Kind.STAY }.map { Span(it.episode.from, it.episode.to) }
            atlas.sites.getOrNull(meant.site - 1)?.let { eraser.place(it, stays) } ?: Picked(emptySet())
        }
    }

    /** By what else somebody goes whom a page knows as [who]. All of it is erased with them, and it can't be undone, so the page names it first. */
    fun besides(who: List<String>): List<String> {
        val out = ArrayList<String>()
        for (name in eraser.goesBy(alsoLeftOut(who))) if ((who + out).none { it == name || Numbers.isOne(it) && Numbers.isOne(name) && Numbers.same(it, name) }) out += name
        return out.sortedWith(compareBy({ Numbers.isOne(it) }, { it.lowercase() }))
    }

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
        val note = ledger.erase(picked.numbers, picked.instead, backup.holding(picked.numbers), now, zone(now))
        // All of it is made anew from what is left.
        made.delete()
        note
    }

    /** Puts one new file in the place of the backups in [files], and drops the copies that lie beside the ledger. */
    fun renew(files: List<String>, now: Long = System.currentTimeMillis()) {
        if (files.isNotEmpty()) backup.renew(files, now)
        for (file in aside()) context.deleteDatabase(file.name)
    }
}
