package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.record.Looks
import app.aniki.record.sources.ExportReader
import app.aniki.record.sources.Files
import app.aniki.store.Ledger
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Exports in the layout of Samsung Health, with invented content. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportReaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = 1_797_922_800_000L // 22 December 2026, 07:00 UTC
    private val ledger = Ledger(context, "phone", "Test phone", "0.1", name = "export.db") { now }
    private val top = File(context.cacheDir, "Samsung Health").apply { deleteRecursively() }

    private inner class OnDisk(private val folder: File) : Files {
        val opened = ArrayList<String>()
        override val top: String get() = folder.path
        override fun inside(folder: String) = File(folder).listFiles().orEmpty().map { Files.Item(it.path, it.name, it.isDirectory, it.lastModified()) }
        override fun open(file: String) = File(file).inputStream().also { opened += File(file).name }
    }

    private fun write(export: String, path: String, text: String) = File(top, "$export/$path").apply { parentFile!!.mkdirs() }.writeText(text)

    private fun night(day: Int, updated: String = "2026-12-$day 21:30:00.000") =
        "2026-12-$day 13:30:00.000,v$day.binning_data.json,$updated,UTC+0930,2026-12-$day 21:00:00.000,v$day,\n"

    private fun export(code: String, days: IntRange, tail: String = "") {
        val name = "samsunghealth_someone_$code"
        val rows = days.joinToString("") { night(it) } + tail
        write(name, "com.samsung.health.hrv.$code.csv", "\uFEFFcom.samsung.health.hrv,6310010,6\nstart_time,binning_data,update_time,time_offset,end_time,datauuid\n$rows")
        for (day in days) write(name, "jsons/com.samsung.health.hrv/v/v$day.binning_data.json", """[{"rmssd":${20 + day}.5,"start_time":1797800000000}]""")
        write(name, "com.samsung.new.thing.$code.csv", "com.samsung.new.thing,1,1\nflavour,\nsweet,\n")
        write(name, "readme.html", "nothing to read")
        File(top, name).setLastModified(now - 3_600_000)
    }

    private fun read(files: Files = OnDisk(top)) = ExportReader(ledger, Looks(ledger, { now }, { "the folder you chose" }), files, { 570 }, now).all()

    private fun report() = ledger.newest("samsung.export")!!.entry.let { JSONObject(Entry.text(it.enc, it.body)) }

    @After
    fun close() = ledger.close()

    @Test
    fun anExportIsReadOnceWithItsFinerDetail() {
        export("20261222063000", 19..21)
        assertEquals(4, read())
        val nights = ledger.read("samsung.health.hrv", 0, now)
        assertEquals(3, nights.size)
        val last = JSONObject(Entry.text(nights.last().entry.enc, nights.last().entry.body))
        assertEquals("""[{"rmssd":41.5,"start_time":1797800000000}]""", last.getJSONObject("detail").getString("binning_data"))
        assertEquals("v21", last.getJSONObject("columns").getString("datauuid"))
        assertEquals(570, nights.last().entry.zone)
        assertEquals("what nobody knows yet is kept too", 1, ledger.read("samsung.new.thing", 0, now).size)

        val found = report()
        assertEquals("22 December, 06:30 at +09:30", 1_797_886_800_000L, found.getLong("made"))
        assertEquals(3, found.getJSONObject("rows").getInt("com.samsung.health.hrv"))
        assertEquals("readme.html", found.getJSONArray("unread").getString(0))
        assertEquals(nights.first().entry.t0, found.getLong("from"))
        assertEquals(nights.last().entry.t1, found.getLong("to"))

        val log = ledger.reads("export").associateBy { it.about }
        assertEquals("each table is a look of its own", setOf("the folder", "com.samsung.health.hrv", "com.samsung.new.thing", "the export as a whole"), log.keys)
        assertEquals(listOf(3L, 3L), log.getValue("com.samsung.health.hrv").run { listOf(seen, kept) })
        assertEquals(log.getValue("com.samsung.health.hrv").id, nights.last().read)

        val again = OnDisk(top)
        assertEquals(0, read(again))
        assertEquals("not even opened", emptyList<String>(), again.opened)
    }

    @Test
    fun aLaterExportAddsOnlyWhatIsNewOrChanged() {
        export("20261221063000", 17..19)
        read()
        export("20261222063000", 17..21, tail = night(18, updated = "2026-12-21 09:00:00.000"))
        val files = OnDisk(top)
        assertEquals("two nights and one that Samsung has changed", 3, read(files))
        assertEquals(6, ledger.read("samsung.health.hrv", 0, now).size)
        assertEquals(setOf("v18.binning_data.json", "v20.binning_data.json", "v21.binning_data.json"), files.opened.filter { it.endsWith(".json") }.toSet())
        assertEquals(2, ledger.read("samsung.export", 0, now).size)
    }

    @Test
    fun anExportWithHolesGivesWhatItHas() {
        export("20261222063000", 20..21)
        File(top, "samsunghealth_someone_20261222063000/jsons/com.samsung.health.hrv/v/v20.binning_data.json").delete()
        write("samsunghealth_someone_20261222063000", "com.samsung.shealth.stress.20261222063000.csv", "")
        assertEquals(3, read())
        val bare = ledger.read("samsung.health.hrv", 0, now).first().entry
        assertFalse(JSONObject(Entry.text(bare.enc, bare.body)).has("detail"))
        assertEquals(0, report().getJSONObject("rows").getInt("com.samsung.shealth.stress"))
    }

    @Test
    fun theFolderOfASingleExportWillDoToo() {
        export("20261222063000", 20..21)
        assertEquals(3, read(OnDisk(File(top, "samsunghealth_someone_20261222063000"))))
        assertEquals(0, read(OnDisk(File(top, "samsunghealth_someone_20261222063000"))))
    }

    @Test
    fun oneThatIsStillBeingWrittenIsReadAgain() {
        export("20261222063000", 20..20)
        File(top, "samsunghealth_someone_20261222063000").setLastModified(now - 30_000)
        assertEquals(2, read())
        assertEquals(emptyList<Any>(), ledger.read("samsung.export", 0, now))
        write("samsunghealth_someone_20261222063000", "com.samsung.health.weight.20261222063000.csv", "com.samsung.health.weight,1,1\nstart_time,weight,datauuid\n2026-12-20 01:00:00.000,70.5,w1,\n")
        File(top, "samsunghealth_someone_20261222063000").setLastModified(now - 600_000)
        assertEquals(1, read())
        assertTrue(report().getJSONObject("rows").has("com.samsung.health.weight"))
    }
}
