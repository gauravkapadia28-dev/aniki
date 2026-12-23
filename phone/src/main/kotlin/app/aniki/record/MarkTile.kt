package app.aniki.record

import android.app.AlertDialog
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.DateFormat
import app.aniki.Aniki
import java.util.Date

/** One tap marks the moment. Then there are the words that were used before, for whoever wants to add one at once. */
class MarkTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val app = applicationContext as Aniki
        val at = app.marks.mark()
        val time = DateFormat.getTimeFormat(this).format(Date(at))
        qsTile?.apply {
            subtitle = "Marked $time"
            updateTile()
        }
        // On a locked phone nobody else needs to see the words.
        val words = if (isLocked) emptyList() else app.marks.words(8)
        if (words.isEmpty()) return
        showDialog(
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Marked at $time")
                .setItems(words.toTypedArray()) { _, i -> app.marks.call(at, words[i]) }.setNegativeButton("No word", null).create(),
        )
    }
}
