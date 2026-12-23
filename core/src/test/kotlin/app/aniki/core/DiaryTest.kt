package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Reports in the form that Android writes up to version 15 and in the one since, with invented apps and times. */
class DiaryTest {
    private val zone = ZoneId.of("Australia/Darwin")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private fun read(text: String) = Diary.read(text.lineSequence(), zone)
    private fun Diary.told() = lines.map { "${(it.t - began) / 1000.0} ${it.level} ${it.said}".trim() }

    private val older = """
        |Battery History (0% used, 4276 used of 4096KB, 43 strings using 5614):
        |                    0 (14) RESET:TIME: 2026-12-22-17-20-54
        |                    0 (2) 100 status=charging health=good plug=none temp=250 volt=5000 +running +wake_lock +sensor +screen brightness=medium +wifi top=1000:"com.example.settings"
        |                    0 (2) 100 user=0:"0"
        |               +606ms (1) 100 wifi_suppl=associating
        |             +1s558ms (2) 100 +job=u0a122:"com.example.mail/.Sync"
        |             +3s786ms (2) 100 -top=1000:"com.example.settings"
        |             +3s895ms (2) 100 +top=u0a72:"com.example.reader"
        |             +7s569ms (3) 100 -screen -fg=u0a131:"com.example.keys"
        |          +1m30s000ms (3) 099 +wifi_scan
        |          +2m30s000ms (3) 099 +camera +flashlight
        |       +1h02m03s004ms (9) SHUTDOWN
        |       +1h03m00s000ms (14) TIME: 2026-12-22-19-00-00
        |       +1h03m10s000ms (3) 097 +screen +audio
        |
        |Per-PID Stats:
        |  PID 1 wake time: +1s
        |
        |Statistics since last charge:
        |  System starts: 0, currently on battery: true
        |  Estimated power use (mAh):
        |    Capacity: 3000, Computed drain: 855, actual drain: 840-870
        |    Uid u0a72: 12.5 ( cpu=0.0000126 wake=0.0000214 ) Including smearing: 12.6 ( proportional=0.1 )
        |    Uid 1000: 3.25 ( cpu=0.1 )
        |    Uid u0a131: 0.00480 ( cpu=0.0000834 )
        |
        |  1000:
        |    Wake lock *alarm* realtime
        |    Apk com.example.keychain:
        |      (nothing executed)
        |    Apk android:
        |  u0a72:
        |    Apk com.example.reader:
    """.trimMargin()

    private val newer = """
        |Battery History [Format: 2] (0% used, 37KB used of 4096KB, 96 strings using 6159):
        |  12-31 23:59:58.607 RESET:TIME: 2026-12-31-23-59-58
        |  12-31 23:59:58.607 100 status=charging health=good plug=ac +running +wake_lock=-1:"screen" +sensor +screen +plugged brightness=medium +charging
        |  12-31 23:59:58.656 100
        |  12-31 23:59:59.099 100 +tmpwhitelist=u0a186:"d9a835a com.example.action.CHANGED/u-1"
        |  01-01 00:00:01.025 100 +top=u0a182:"com.example.home"
        |  01-01 00:00:02.124 100 -top=u0a182:"com.example.home"
        |  01-01 00:00:02.124 100 +top=u0a183:"com.example.private"
        |  01-01 00:00:27.308 100 -sensor -screen -state=1000:"sensor:0x0"
        |  01-01 00:03:03.797 071 -top=u0a183:"com.example.private" plug=none -plugged
        |
        |Statistics since last charge:
        |  Estimated power use (mAh):
        |    Capacity: 3000, Computed drain: 757, actual drain: 757
        |    Global
        |    screen: 0.955 apps: 0
        |  UID u0a183: 4.17 bg: 0.0612 (30s 106ms) fgs: 0.0464 (23s 921ms)
        |      cpu=0.000212 cpu:bg=0.000116
        |  UID u0a182: 0.117 bg: 0.0612 (30s 106ms)
        |
        |  u0a182:
        |    Apk com.example.home:
        |  u0a183:
        |    Apk com.example.private:
    """.trimMargin()

    @Test
    fun takesWhatItIsReadForAndNothingElse() {
        val diary = read(older)!!
        assertEquals(at("2026-12-22T17:20:54"), diary.began)
        assertEquals(
            listOf(
                """0.0 100 status=charging plug=none +screen top=1000:"com.example.settings"""",
                """3.786 100 -top=1000:"com.example.settings"""",
                """3.895 100 +top=u0a72:"com.example.reader"""",
                "7.569 100 -screen",
                "90.0 99",
                "150.0 99 +camera +flashlight",
                "3723.004 null SHUTDOWN",
                // The clock was set in between, and Android says to what.
                "5956.0 97 +screen +audio",
            ),
            diary.told(),
        )
        assertEquals("one app by its name, those that share an identity by its number, next to nothing not at all", mapOf("com.example.reader" to 12.5, "1000" to 3.25), diary.took)
        assertTrue("jobs and networks stay out", diary.lines.none { "job" in it.said || "wifi" in it.said || "keys" in it.said })
    }

    @Test
    fun readsTheFormWithClockTimesAcrossNewYear() {
        val diary = read(newer)!!
        assertEquals(at("2026-12-31T23:59:58"), diary.began)
        assertEquals(at("2027-01-01T00:00:01") + 25, diary.lines[1].t)
        assertEquals(at("2027-01-01T00:03:03") + 797, diary.lines.last().t)
        assertEquals("""-top=u0a183:"com.example.private" plug=none -plugged""", diary.lines.last().said)
        assertEquals(setOf("com.example.home", "com.example.private"), diary.took.keys)
    }

    @Test
    fun readAgainItGivesOnlyWhatIsNew() {
        val diary = read(older)!!
        assertEquals(listOf("SHUTDOWN", "+screen +audio"), diary.after(diary.lines[5].t).lines.map { it.said })
        assertEquals("nothing new", 0, diary.after(diary.lines.last().t).lines.size)
        assertEquals("a line that is no longer there", 2, diary.after(diary.lines[5].t + 1).lines.size)
        // The clock is set back by a day in between. What came after it is new all the same.
        val back = read(older.replace("TIME: 2026-12-22-19-00-00", "TIME: 2026-12-21-19-00-00"))!!
        assertTrue(back.lines.last().t < back.began)
        assertEquals(listOf("+screen +audio"), back.after(back.lines[back.lines.size - 2].t).lines.map { it.said })
    }

    @Test
    fun anAppThatIsLeftOutIsNotMentioned() {
        val diary = read(newer)!!.without(setOf("com.example.private"))
        assertTrue(diary.lines.none { "private" in it.said })
        assertEquals("what else the same line says stays", "plug=none -plugged", diary.lines.last().said)
        assertEquals(mapOf("com.example.home" to 0.117), diary.took)
    }

    /** Early after a charge the report has no list of apps yet, and only the lines before it name them. */
    @Test
    fun knowsAnAppByTheTimeItWasInFront() {
        val early = older.lines().filterNot { "Apk" in it }.joinToString("\n")
        assertEquals(mapOf("com.example.reader" to 12.5, "1000" to 3.25), read(early)!!.took)
    }

    @Test
    fun saysWhenItCannotReadIt() {
        assertNull(read("Permission Denial: can't dump BatteryStats from pid=1, uid=10146 due to missing android.permission.DUMP permission"))
        assertNull(read("A new kind of report\n  with lines of its own"))
    }
}
