package app.aniki.record

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** A switch in the phone's quick settings: on while Aniki records, off while it is paused. */
class PauseTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        if (host.recording) host.pause() else host.go()
        show()
    }

    private fun show() {
        val tile = qsTile ?: return
        tile.state = if (host.recording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (host.recording) "Recording" else "Paused"
        tile.updateTile()
    }

    companion object {
        /** After a pause that came another way. A phone without the tile doesn't mind. */
        fun refresh(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, PauseTile::class.java)) }
        }
    }
}
