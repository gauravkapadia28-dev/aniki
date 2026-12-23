package app.aniki

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Hidden
import app.aniki.record.sources.Noted
import app.aniki.record.sources.Photos
import app.aniki.record.sources.Shot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Y2: of a photo the ledger keeps when and where, and nothing of what is on it. */
class PhotosTest {
    private val now = 1_800_000_000_000L
    private val t = now - 86_400_000L
    private fun shot(folder: String = "DCIM/Camera/", video: Boolean = false, taken: Long = t) = Shot(7, "one.jpg", folder, video, taken, 12_300, 99)
    private fun kept(shot: Shot, noted: Noted?, hidden: List<Hidden> = emptyList()) = Photos.entry(shot, noted, { 60 }, hidden, now)
    private fun said(e: Entry?) = Json.fields(Entry.text(e!!.enc, e.body)).mapValues { (_, v) -> if (v is Number) v.toDouble() else v }

    @Test
    fun whenAndWhere() {
        val one = kept(shot(), Noted(10.1234567, 20.7654321, Photos.minutes("+09:30")))!!
        assertEquals(mapOf("kind" to "photo", "latitude" to 10.12346, "longitude" to 20.76543), said(one))
        assertEquals("the time on the wall is the camera's", listOf(t, t, 570L), listOf(one.t0, one.t1, one.zone.toLong()))
        assertEquals("one.jpg@$t", one.key)
        val film = kept(shot(video = true), null)!!
        assertEquals(mapOf("kind" to "video", "seconds" to 12.0), said(film))
        assertEquals("without the camera's word it is the phone's", listOf(12_300L, 60L), listOf(film.t1 - film.t0, film.zone.toLong()))
    }

    @Test
    fun whatIsNotKnownIsLeftOut() {
        assertEquals("a zero is no place", mapOf("kind" to "photo"), said(kept(shot(), Noted(0.0, 0.0, null))))
        assertEquals(mapOf("kind" to "screenshot"), said(kept(shot("DCIM/Screenshots/"), Noted(10.0, 20.0, null))))
        assertEquals("nobody knows when", listOf(null, null), listOf(kept(shot(taken = 0), null), kept(shot(taken = now + 3 * 86_400_000L), null)))
        for (no in listOf("", "09:30x", "Z5")) assertEquals(null, Photos.minutes(no))
    }

    /** T5 */
    @Test
    fun aPlaceThatIsLeftOutIsNotTold() {
        val hidden = listOf(Hidden(10.0, 20.0, emptySet(), "Nowhere"))
        assertEquals(mapOf("kind" to "photo"), said(kept(shot(), Noted(10.0005, 20.0, null), hidden)))
        assertEquals(10.01, said(kept(shot(), Noted(10.01, 20.0, null), hidden))["latitude"])
    }
}
