package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/** Every value below is invented. */
class SamsungExportTest {
    private val made = 1_797_922_800_000L // 22 December 2026, 07:00 UTC

    private fun rows(text: String) = SamsungExport.rows(StringReader(text), made) { 570 }.toList()

    @Test
    fun csvWithEverythingItMayHold() {
        val csv = Csv(StringReader("\uFEFFa,b,c\r\n1,\"x, \"\"y\"\"\nz\",\r\n\n,,last"))
        assertEquals(listOf("a", "b", "c"), csv.row())
        assertEquals(listOf("1", "x, \"y\"\nz", ""), csv.row())
        assertEquals("an empty line is one empty field", listOf(""), csv.row())
        assertEquals(listOf("", "", "last"), csv.row())
        assertNull(csv.row())
        assertNull(Csv(StringReader("")).row())
    }

    @Test
    fun tablesAreKnownByTheirNames() {
        assertEquals("com.samsung.health.hrv", SamsungExport.kind("com.samsung.health.hrv.20261222070000.csv"))
        assertEquals("com.samsung.shealth.exercise.extension", SamsungExport.kind("com.samsung.shealth.exercise.extension.20261222070000.csv"))
        assertNull(SamsungExport.kind("com.samsung.health.hrv.csv"))
        assertNull(SamsungExport.kind("notes.txt"))
        assertEquals("samsung.shealth.tracker.heart_rate", SamsungExport.stream("com.samsung.shealth.tracker.heart_rate"))
    }

    @Test
    fun aRowKeepsItsTimesItsNameAndItsColumns() {
        val row = rows(
            "com.samsung.health.hrv,6310010,8\n" +
                "start_time,custom,binning_data,update_time,time_offset,end_time,datauuid\n" +
                "2026-12-21 14:10:00.000,,ab12.binning_data.json,2026-12-21 21:00:01.500,UTC+0930,2026-12-21 14:20:00.000,ab12,\n",
        ).single()
        assertEquals(1_797_862_200_000L, row.t0)
        assertEquals(row.t0 + 600_000, row.t1)
        assertEquals(570, row.zone)
        assertEquals("ab12@2026-12-21 21:00:01.500", row.key)
        assertEquals(mapOf("binning_data" to "ab12.binning_data.json"), row.details)
        assertTrue("an empty field is not known, so it is left out", "custom" !in row.columns)
        val entry = SamsungExport.entry("com.samsung.health.hrv", row, mapOf("binning_data" to """[{"rmssd":31.5,"sdnn":44.0}]"""))
        assertEquals("samsung.health.hrv", entry.stream)
        val text = Entry.text(entry.enc, entry.body)
        assertTrue(text, """"update_time":"2026-12-21 21:00:01.500"""" in text && """"detail":{"binning_data":"[{\"rmssd\":31.5,\"sdnn\":44.0}]"}""" in text)
    }

    @Test
    fun columnsWithTheTablesNameInFront() {
        val p = "com.samsung.health.sleep."
        val row = rows("com.samsung.shealth.sleep,1,2\n${p}start_time,${p}end_time,${p}time_offset,sleep_score,${p}datauuid\n2026-12-20 15:00:00.000,2026-12-20 22:30:00.000,UTC-0330,81,s1,\n").single()
        assertEquals(-210, row.zone)
        assertEquals(7.5 * 3_600_000, (row.t1 - row.t0).toDouble(), 0.0)
        assertEquals("s1@", row.key)
        assertEquals("81", row.columns["sleep_score"])
    }

    @Test
    fun aDayIsItsLocalDay() {
        val text = "com.samsung.shealth.activity.day_summary,1,2\nday_time,step_count,datauuid\n2026-12-21 00:00:00.000,8123,d1,\n1797811200000,8123,d2,\n"
        for (row in rows(text)) {
            assertEquals("midnight at +09:30", 1_797_811_200_000L - 570 * 60_000L, row.t0)
            assertEquals(24 * 3_600_000L - 1, row.t1 - row.t0)
        }
    }

    @Test
    fun whatHasNoTimeOrNameIsKeptAllTheSame() {
        val odd = rows("com.samsung.new.thing,1,2\nflavour,start_time\nsweet,1970-01-01 00:00:00.000\nsour\n")
        assertEquals(listOf(made, made), odd.map { it.t0 })
        assertEquals(listOf(570, 570), odd.map { it.zone })
        assertNotEquals("told apart by their content", odd[0].key, odd[1].key)
        assertEquals("and the same when read again", odd[0].key, rows("com.samsung.new.thing,1,2\nflavour,start_time\nsweet,1970-01-01 00:00:00.000\n").single().key)
        assertEquals(emptyList<SamsungExport.Row>(), rows("com.samsung.new.thing,1,2\n"))
        assertEquals(emptyList<SamsungExport.Row>(), rows(""))
    }

    @Test
    fun timesAndOffsetsInTheirSpellings() {
        assertEquals(1_797_922_800_000L, SamsungExport.time("2026-12-22 07:00:00.000"))
        assertEquals(1_797_922_800_000L, SamsungExport.time("2026-12-22 07:00"))
        assertEquals(1_797_922_800_000L, SamsungExport.time("1797922800000"))
        assertNull(SamsungExport.time("yesterday"))
        assertEquals(listOf(570, -210, 60, 0, null), listOf("UTC+0930", "UTC-0330", "GMT+1", "UTC+0000", "local").map(SamsungExport::offset))
    }
}
