package app.aniki.record.sources

import android.os.Build
import app.aniki.core.Diary
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Way
import java.time.ZoneId

/**
 * What Android notes for itself since the last full charge; [Diary] says what is taken from it.
 *
 * It is a second witness beside the recorder's own, and the only one for hours in which the recorder was down. It
 * takes the right called DUMP, which only a computer can give, over the cable.
 */
class AndroidsDiary : Errand(
    "diary", "Android's own diary",
    "Screen, app in front, charger, sound, camera and torch since the last full charge, and what each app took from the battery. It also covers hours in which Aniki was down.",
    Group.PHONE, Way.KEPT,
) {
    override val needs get() = listOf(PhoneNeed.USAGE, PhoneNeed.DUMP)
    override val part get() = Part.APP
    override val heavy get() = true
    override val atCharge get() = true
    override val patience get() = 60_000L

    override fun run(r: Recording) = r.look(Doors.DIARY) { look ->
        val without = r.without(Part.APP)
        var head = ""
        val copy = StringBuilder()
        val diary = SystemReport.read(Doors.DIARY) { lines ->
            Diary.read(
                lines.onEach {
                    look.saw(1)
                    if (head.isBlank()) head = it.trim()
                    if (copy.length < ENOUGH) copy.append(it).append('\n')
                },
                ZoneId.systemDefault(),
            )
        }
        when {
            "Permission Denial" in head -> throw SecurityException("Android gave no answer: the right DUMP or usage access is missing")
            diary == null || diary.lines.isEmpty() -> {
                // One copy of each new form is kept, so that a later version can learn it. It can't be cleared of what was left out, so then there is none.
                val form = Build.DISPLAY
                if (without.isEmpty() && r.ledger.mark(UNREAD) != form) {
                    val t = r.now()
                    look.keep(listOf(Entry.packed("phone.diary", t, t, r.zone(t), 1, Json.obj("unread" to copy.toString()))), UNREAD, form)
                }
                error("Android's diary has a form that this version of Aniki can't read")
            }
            else -> {
                val told = diary.without(without)
                val (began, until) = r.ledger.mark(MARK)?.split('|')?.map { it.toLongOrNull() ?: 0 } ?: listOf(0L, 0L)
                val new = if (began == diary.began) told.lines.filter { it.t > until } else told.lines
                val last = diary.lines.last().t
                if (new.isNotEmpty()) {
                    val from = new.first().t
                    val to = maxOf(from, new.last().t)
                    val json = Json.obj("began" to diary.began, "rows" to new.map { listOf(it.t - from, it.level, it.said) }, "took" to told.took.mapValues { Math.round(it.value * 1000) / 1000.0 })
                    look.keep(listOf(Entry.packed("phone.diary", from, to, r.zone(from), new.size, json, "${diary.began}@$last")), MARK, "${diary.began}|$last")
                }
            }
        }
    }

    private companion object {
        const val MARK = "diary.until"
        const val UNREAD = "diary.unread"

        /** Characters of a report that can't be read. */
        const val ENOUGH = 500_000
    }
}

/** Asks the system for the one report that a door names. Nothing else in the app can ask it for any. */
object SystemReport {
    fun <T> read(door: Door, use: (Sequence<String>) -> T): T {
        val process = ProcessBuilder("dumpsys", checkNotNull(door.report)).redirectErrorStream(true).start()
        try {
            return process.inputStream.bufferedReader().useLines(use)
        } finally {
            process.destroy()
        }
    }
}
