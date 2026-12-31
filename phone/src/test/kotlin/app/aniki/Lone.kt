package app.aniki

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.record.Errand
import app.aniki.record.Part
import app.aniki.record.Power
import app.aniki.record.Recorder
import app.aniki.record.Source
import app.aniki.record.Standing
import app.aniki.record.Time
import app.aniki.store.Ledger
import org.robolectric.Shadows.shadowOf

/** A recorder with one source and a ledger of its own, for the tests of that source. Its clock moves only when it is told to. */
class Lone(private val source: Source, private val without: (Part) -> Set<String> = { emptySet() }) {
    private class Hands(var wall: Long) : Time {
        override fun starts(context: Context): String? = null
        override fun now() = wall
        override fun up() = wall
    }

    private val hands = Hands(NOON)
    val app: Application = ApplicationProvider.getApplicationContext()
    val ledger = Ledger(app, "phone", "invented", "test", name = "lone.db") { hands.wall }
    val recorder = Recorder(app, ledger, listOf(source), "test", { true }, hands, { 50_000_000_000L }, { Power(90.0, charging = true, saver = false) }, leftOut = without)
    val now get() = hands.wall
    val standing: Standing get() = recorder.state.value.sources.single()

    fun start() {
        recorder.start("test")
        settle()
    }

    /** A round after [later], as the recorder makes it. With [asked], everything is due. */
    fun round(later: Long = 15 * 60_000L, asked: Boolean = false) {
        hands.wall += later
        recorder.visit(asked)
        settle()
    }

    fun settle() {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        shadowOf(recorder.handler.looper).idle()
        val until = System.currentTimeMillis() + 20_000
        while ((source as? Errand)?.busy == true && System.currentTimeMillis() < until) Thread.sleep(5)
        shadowOf(recorder.handler.looper).idle()
    }

    fun stop() {
        recorder.stop("test")
        settle()
    }

    fun entries(): List<Entry> = source.doors.flatMap { it.brings }.distinct().flatMap { ledger.read(it, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE) }.sortedBy { it.id }.map { it.entry }

    /** What it has stored, field by field. */
    fun kept(): List<Map<String, Any?>> = entries().map { Json.fields(Entry.text(it.enc, it.body)) }

    /** The same in words. */
    fun words(): List<String> = entries().map { e -> Plain({ "at $it" }) { it.substringAfterLast('.').replaceFirstChar(Char::uppercase) }.of(e).let { (listOf(it.title) + it.lines).joinToString(". ") } }

    companion object {
        const val NOON = 1_797_908_400_000L // 22 December 2026, 03:00 UTC
        const val DAY = 24 * 60 * 60_000L
    }
}
