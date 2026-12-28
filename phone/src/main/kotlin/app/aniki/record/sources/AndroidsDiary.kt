package app.aniki.record.sources

import app.aniki.core.Diary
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
    override val parts get() = listOf(Part.APP)
    override val heavy get() = true
    override val atCharge get() = true
    override val patience get() = 60_000L

    override fun run(r: Recording) = r.look(Doors.DIARY) { look ->
        val without = r.without(Part.APP)
        val diary = SystemReport.known(r, look, Doors.DIARY, "phone.diary") { lines ->
            Diary.read(lines, ZoneId.systemDefault())?.takeIf { it.lines.isNotEmpty() }
        }
        val (began, until) = r.ledger.mark(MARK)?.split('|')?.map { it.toLongOrNull() ?: 0 } ?: listOf(0L, 0L)
        val told = (if (began == diary.began) diary.after(until) else diary).without(without)
        val new = told.lines
        val last = diary.lines.last().t
        if (new.isNotEmpty()) {
            val from = new.minOf { it.t }
            val to = new.maxOf { it.t }
            val json = Json.obj("began" to diary.began, "rows" to new.map { listOf(it.t - from, it.level, it.said) }, "took" to told.took.mapValues { Math.round(it.value * 1000) / 1000.0 })
            look.keep(listOf(Entry.packed("phone.diary", from, to, r.zone(from), new.size, json, "${diary.began}@$last")), MARK, "${diary.began}|$last")
        }
    }

    private companion object {
        const val MARK = "diary.until"
    }
}
