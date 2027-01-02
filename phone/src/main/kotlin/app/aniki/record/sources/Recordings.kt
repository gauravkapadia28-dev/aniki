package app.aniki.record.sources

import android.content.ContentResolver
import android.content.ContentUris
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Way
import kotlin.math.roundToLong

/** A recording, as the phone's list has it. */
internal class Taped(val id: Long, val added: Long, val ms: Long?, val app: String?, val written: Long) {
    /** Android may have put it on its list long after it was made. */
    val at get() = if (written in 1 until added) written else added
}

/**
 * When the owner recorded a voice note, how long it is and with which app (72.9). Android marks what a recorder wrote, and
 * nothing else is asked for. A file is only opened where the list has no length, and never for its sound.
 */
class Recordings : Errand(
    "recordings", "Recordings you made", "When you made a sound recording, how long it is and with which app, also those from before Aniki. Nobody listens to them, and Aniki never uses the microphone.", Group.PEOPLE, Way.KEPT,
) {
    private var newest: Long? = null
    private var quiet = false
    override val needs get() = listOf(PhoneNeed.RECORDINGS)
    override val parts get() = listOf(Part.APP)
    override val every get() = if (quiet) 7 * DAY - HOUR else ONCE_A_DAY
    override val apart get() = every.takeIf { quiet }
    override val word get() = if (!quiet) null else if (newest == null) "None so far" else "None in the last 28 days"
    override val patience get() = 2 * 60_000L

    override fun start(r: Recording) = told(r)

    /** The mark says when the newest one was made, so that a restart doesn't forget that there are none. */
    private fun told(r: Recording) {
        val last = r.ledger.mark(MARK)?.split('|')?.get(3)?.toLong() ?: return
        newest = last.takeIf { it > 0 }
        quiet = last < r.now() - 28 * DAY
    }

    override fun run(r: Recording) = r.look(Doors.RECORDINGS) { look ->
        // Once Android has written its list anew, everything in it has a new number and a new time. What was written to the
        // phone before the last look is known then, or the owner has erased it, and isn't taken again.
        val version = MediaStore.getVersion(r.context)
        val (before, floor, last) = r.ledger.mark(MARK)?.split('|') ?: listOf(version, "0", "0", "0")
        val since = if (before == version) floor.toLong() else last.toLong()
        val found = r.context.ask(Doors.RECORDINGS, LIST, COLUMNS, "${MediaStore.Audio.AudioColumns.IS_RECORDING} = 1", order = MediaStore.MediaColumns.DATE_ADDED) {
            Taped(getLong(0), (long(1) ?: 0) * 1000, long(2)?.takeIf { it > 0 }, text(3), (long(4) ?: 0) * 1000)
        }.filter { it.at in YEAR_2000..r.now() + DAY }
        look.saw(found.size)
        val hidden = r.without(Part.APP)
        // When an app is removed, Android forgets what it had written. So a file without an app may be one of an app that is left out.
        val meant = found.filter { if (it.app == null) hidden.isEmpty() else it.app !in hidden }
        val known = r.ledger.read(STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).mapTo(HashSet()) { it.entry.t0 }
        for (some in meant.filter { it.at !in known && (since == 0L || it.written > since) }.chunked(SOME)) {
            if (Thread.interrupted()) throw InterruptedException()
            look.keep(some.map { one -> entry(one, one.ms ?: length(r.context.contentResolver, one.id), r.zone(one.at)) })
        }
        look.keep(emptyList(), MARK, "$version|$since|${r.now()}|${meant.maxOfOrNull { it.at } ?: 0}")
        told(r)
    }

    private fun length(resolver: ContentResolver, id: Long): Long? = try {
        resolver.openFileDescriptor(ContentUris.withAppendedId(LIST, id), "r")?.use { file ->
            MediaMetadataRetriever().use { tape ->
                tape.setDataSource(file.fileDescriptor)
                tape.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
            }
        }
    } catch (e: Exception) {
        // One that is damaged, or was deleted a moment ago, is still a recording that was made.
        null
    }

    internal companion object {
        const val STREAM = "phone.recordings"
        private const val MARK = "recordings.list"
        private const val HOUR = 60 * 60_000L
        private const val DAY = 24 * HOUR
        private const val SOME = 200
        private const val YEAR_2000 = 946_684_800_000L
        private val LIST = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        private val COLUMNS = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.DATE_MODIFIED)

        fun entry(one: Taped, ms: Long?, zone: Int): Entry =
            Entry.packed(STREAM, one.at, one.at, zone, 1, Json.obj("length_s" to ms?.let { (it / 1000.0).roundToLong() }, "app" to one.app), "${one.id}@${one.added}")
    }
}
