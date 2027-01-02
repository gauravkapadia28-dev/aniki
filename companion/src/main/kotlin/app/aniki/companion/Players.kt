package app.aniki.companion

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import app.aniki.core.Playing
import app.aniki.core.Plays
import app.aniki.hand.Tally

/**
 * Follows what plays, by what players tell Android for the lock screen and for headphones. The sound itself never comes
 * near this app.
 */
class Players(context: Context, private val tally: Tally) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val plays = Plays(Aide::zone)
    private val followed = HashMap<MediaSession.Token, Follower>()
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }

    var withoutApps: Set<String> by plays::withoutApps

    fun start(ears: ComponentName) {
        manager.addOnActiveSessionsChangedListener(changed, ears, handler)
        // Logged even if nothing plays, and at once, as in Ears.
        tally.looked()
        tally.close()
        follow(manager.getActiveSessions(ears))
    }

    fun stop() {
        manager.removeOnActiveSessionsChangedListener(changed)
        followed.values.forEach { it.leave() }
        followed.clear()
    }

    private fun follow(there: List<MediaController>) {
        val tokens = there.map { it.sessionToken }.toSet()
        for (gone in followed.keys - tokens) followed.remove(gone)?.leave()
        for (one in there) if (one.sessionToken !in followed) followed[one.sessionToken] = Follower(one).apply { join() }
    }

    private inner class Follower(private val player: MediaController) : MediaController.Callback() {
        private var since: Long? = null
        private val settled = Runnable {
            val at = since ?: return@Runnable
            since = null
            state()?.let { say(it, at) }
        }

        fun join() {
            player.registerCallback(this, handler)
            soon()
        }

        fun leave() {
            handler.removeCallbacks(settled)
            runCatching { player.unregisterCallback(this) }
            say(Plays.STOPPED, System.currentTimeMillis())
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) = soon()

        override fun onMetadataChanged(metadata: MediaMetadata?) = soon()

        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = soon()

        /** A player changes several things one after the other. They are looked at together, a moment later. */
        private fun soon() {
            if (since != null) return
            since = System.currentTimeMillis()
            handler.postDelayed(settled, A_MOMENT)
        }

        /** Null while it is getting ready, which says nothing yet. */
        private fun state(): String? = when (player.playbackState?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING -> Plays.PLAYS
            PlaybackState.STATE_PAUSED -> Plays.PAUSED
            PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR -> Plays.STOPPED
            else -> null
        }

        private fun say(state: String, at: Long) {
            val about = player.metadata
            fun words(vararg names: String) = names.firstNotNullOfOrNull { about?.getString(it)?.trim()?.ifEmpty { null } }
            val now = Playing(
                player.packageName, state,
                title = words(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                by = words(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_AUTHOR, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                album = words(MediaMetadata.METADATA_KEY_ALBUM),
                lengthMs = about?.getLong(MediaMetadata.METADATA_KEY_DURATION),
                atMs = player.playbackState?.position,
                elsewhere = player.playbackInfo?.let { it.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE },
            )
            tally.heard(listOfNotNull(plays.said(now, at)))
        }
    }

    private companion object {
        const val A_MOMENT = 1_000L
    }
}
