package app.aniki

import android.app.AppOpsManager
import android.app.usage.StorageStats
import android.app.usage.StorageStatsManager
import android.os.Parcel
import android.os.Process
import android.os.storage.StorageManager
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.State
import app.aniki.record.sources.AppSize
import app.aniki.record.sources.AppSizes
import app.aniki.record.sources.movedSizes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 72.6, G3, T5: the room that invented apps take. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSizesTest {
    private var out = emptySet<String>()
    private val one: Lone by lazy { Lone(AppSizes { "phone.installed" in one.ledger.names() }) { if (it == Part.APP) out else emptySet() } }
    private val stats get() = shadowOf(one.app.getSystemService(StorageStatsManager::class.java))

    private fun installed(vararg apps: String) = one.ledger.append(apps.map { Entry.packed("phone.installed", 1, 1, 0, 1, Json.obj("app" to it), "$it@1@1") })

    /** Android has no way to make one but to unpack it. */
    private fun takes(app: String, own: Long, data: Long, cache: Long) {
        val parcel = Parcel.obtain()
        for (n in listOf(own, data + cache, cache)) parcel.writeLong(n * 1_000_000)
        repeat(8) { parcel.writeLong(0) }
        parcel.setDataPosition(0)
        stats.addStorageStats(StorageManager.UUID_DEFAULT, app, Process.myUserHandle(), StorageStats.CREATOR.createFromParcel(parcel))
    }

    private fun rows() = one.kept().map { o -> (o["rows"] as List<*>).map { row -> (row as List<*>).map { "$it" }.joinToString(" ") } }

    @Test
    fun onlyWhatMovedIsStored() {
        installed("com.example.maps", "com.example.notes", "com.example.gone")
        stats.setStorageDeviceFreeAndTotalBytes(StorageManager.UUID_DEFAULT, 40_000_000_000, 128_000_000_000)
        takes("com.example.maps", 100, 400, 50)
        takes("com.example.notes", 20, 5, 0)
        one.start()
        assertEquals("one that was removed since is passed over", listOf(listOf("com.example.maps 100 400 50", "com.example.notes 20 5 0")), rows())
        assertEquals("40 GB free on the phone. Maps: 100 MB, and 400 MB of data. Notes: 20 MB, and 5 MB of data", one.words().single())
        takes("com.example.maps", 100, 430, 900)
        takes("com.example.notes", 20, 14, 0)
        one.round(6 * Lone.DAY)
        assertEquals("not before a week is over", 1, rows().size)
        one.round(Lone.DAY)
        assertEquals("9 MB are too little, however much it is for a small app, and the cache counts for nothing", listOf("com.example.maps 100 430 900"), rows().last())
    }

    @Test
    fun itHasToBeOver5PercentAnd10Megabytes() {
        val before = mapOf("a" to AppSize("a", 100, 900, 0), "b" to AppSize("b", 10, 10, 0))
        fun moved(app: String, own: Long, data: Long) = movedSizes(listOf(AppSize(app, own, data, 0)), before).size
        assertEquals(listOf(0, 1, 1, 0, 1, 1), listOf(moved("a", 100, 950), moved("a", 100, 951), moved("a", 100, 849), moved("b", 10, 20), moved("b", 10, 21), moved("new", 1, 0)))
    }

    @Test
    fun anAppThatIsLeftOutIsNotKept() {
        installed("com.example.maps", "com.example.private")
        out = setOf("com.example.private")
        takes("com.example.maps", 1, 2, 3)
        takes("com.example.private", 1, 2, 3)
        one.start()
        assertEquals(listOf(listOf("com.example.maps 1 2 3")), rows())
    }

    @Test
    fun withoutTheListOrTheRightItWaits() {
        shadowOf(one.app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), one.app.packageName, AppOpsManager.MODE_ERRORED)
        one.start()
        assertEquals(State.MISSING to "The list of apps isn't read yet", one.standing.state to one.standing.detail)
        installed("com.example.maps")
        one.round()
        assertEquals(State.WAITING to PhoneNeed.USAGE, one.standing.state to one.standing.need)
        assertEquals(0, one.kept().size)
    }
}
