package app.aniki.record.sources

import android.content.ContentResolver
import android.content.ContentUris
import android.media.ExifInterface
import android.provider.MediaStore
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Hidden
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Way
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToLong

/** A photo or a video, as the phone's list has it. */
internal class Shot(val id: Long, val name: String, val folder: String, val video: Boolean, val taken: Long, val ms: Long, val number: Long)

/** What the camera wrote into a photo: where it was, and how far its clock was from UTC, in minutes. */
internal class Noted(val latitude: Double?, val longitude: Double?, val zone: Int?)

/**
 * When and where the owner took photos and videos (Y2). It goes by the phone's own list, and doesn't look at the
 * pictures: of a photo, only the lines are read in which the camera wrote down the place. The list reaches back to
 * before there was a recorder, so the first errand can take a while. It goes on where the last one ended.
 */
class Photos : Errand(
    "photos", "Photos you took", "When and where, from the camera's folder, also those from before Aniki. The pictures themselves aren't looked at, and none is copied.", Group.PLACES, Way.KEPT,
) {
    override val needs get() = listOf(PhoneNeed.PHOTOS)
    override val parts get() = listOf(Part.PLACE)
    override val heavy get() = true
    override val watched get() = 5 * 60_000L
    override val patience get() = 10 * 60_000L

    override fun run(r: Recording) {
        val version = MediaStore.getVersion(r.context, VOLUME)
        // Once Android has written its list anew, the numbers begin again. What is known is known by its name.
        val since = r.ledger.mark(MARK)?.split('|')?.takeIf { it[0] == version }?.get(1)?.toLong() ?: 0
        val hidden = r.without(Part.PLACE).map(Hidden::of)
        r.look(Doors.PHOTOS) { look ->
            val shots = r.context.ask(Doors.PHOTOS, MediaStore.Files.getContentUri(VOLUME), COLUMNS, WHERE, arrayOf("$since"), "${MediaStore.MediaColumns.GENERATION_ADDED}, ${MediaStore.MediaColumns._ID}") {
                Shot(getLong(0), text(1).orEmpty(), text(2).orEmpty(), getInt(3) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO, long(4) ?: 0, long(5) ?: 0, getLong(6))
            }
            look.saw(shots.size)
            for (some in shots.chunked(SOME)) {
                if (Thread.interrupted()) throw InterruptedException()
                look.keep(some.mapNotNull { entry(it, if (it.video) null else noted(r.context.contentResolver, it.id), r::zone, hidden, r.now()) }, MARK, "$version|${some.last().number}")
            }
        }
    }

    /** Without the right to see where a photo was taken, Android gives no original, and only the time is known. */
    private fun noted(resolver: ContentResolver, id: Long): Noted? = try {
        resolver.openFileDescriptor(MediaStore.setRequireOriginal(ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(VOLUME), id)), "r")?.use { file ->
            val lines = ExifInterface(file.fileDescriptor)
            val at = FloatArray(2)
            val known = lines.getLatLong(at)
            Noted(at[0].toDouble().takeIf { known }, at[1].toDouble().takeIf { known }, lines.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)?.let(::minutes))
        }
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) {
        // One that is damaged, or was deleted a moment ago, is no reason to leave out the others.
        null
    }

    internal companion object {
        private const val VOLUME = MediaStore.VOLUME_EXTERNAL_PRIMARY
        private const val MARK = "photos.until"
        private const val SOME = 200
        private const val YEAR_2000 = 946_684_800_000L
        private val COLUMNS = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.GENERATION_ADDED,
        )

        /** What others have sent lies elsewhere, and says nothing about where the owner was. */
        private const val WHERE = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE 'DCIM/%' AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN " +
            "(${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}) AND ${MediaStore.MediaColumns.GENERATION_ADDED} >= ?"

        /** What the ledger keeps of a [shot], or null when nobody knows when it was taken. At a place that is left out, it doesn't say where. */
        fun entry(shot: Shot, noted: Noted?, zone: (Long) -> Int, hidden: List<Hidden>, now: Long): Entry? {
            if (shot.taken !in YEAR_2000..now + 24 * 60 * 60_000L) return null
            val screen = "screen" in shot.folder.lowercase()
            val latitude = noted?.latitude
            val longitude = noted?.longitude
            // A camera that didn't know the place may write a zero.
            val there = if (latitude != null && longitude != null && !screen && (abs(latitude) > 0.001 || abs(longitude) > 0.001)) Fix(shot.taken, latitude, longitude, 0.0) else null
            val shown = there?.takeIf { fix -> hidden.none { it.holds(fix) } }
            return Entry.packed(
                "phone.photos", shot.taken, shot.taken + if (shot.video) shot.ms else 0, noted?.zone ?: zone(shot.taken), 1,
                Json.obj(
                    "kind" to if (screen) (if (shot.video) "screen recording" else "screenshot") else if (shot.video) "video" else "photo",
                    "latitude" to shown?.latitude?.let(::rounded), "longitude" to shown?.longitude?.let(::rounded), "seconds" to (shot.ms / 1000.0).roundToLong().takeIf { shot.video },
                ),
                "${shot.name}@${shot.taken}",
            )
        }

        /** To the metre. The camera doesn't know it better. */
        private fun rounded(x: Double) = (x * 100_000).roundToLong() / 100_000.0

        /** "+09:30" and the like. */
        fun minutes(offset: String): Int? = runCatching { ZoneOffset.of(offset.trim()).totalSeconds / 60 }.getOrNull()
    }
}
