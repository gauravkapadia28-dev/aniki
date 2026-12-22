package app.aniki.record

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.aniki.Aniki

/**
 * Takes orders from the computer: which sources there are, and which to switch off or on. The install script sends
 * them over the cable and prints what comes back.
 *
 * Android delivers them only from someone with the right called DUMP. That is the cable, and no app that wasn't
 * given that right over the cable itself.
 */
class Switchboard : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as Aniki
        val sources = app.recorder.state.value.sources.map { it.source }
        val named = intent.getStringExtra("source")
        val on = intent.action == ON
        resultData = when {
            intent.action == LIST -> (listOf(if (app.recording) "Aniki is recording." else "Aniki is paused.") + sources.map { "${if (app.prefs.isOn(it.id)) "on " else "off"}  ${it.id}: ${it.title}" }).joinToString("\n")
            named == EVERYTHING -> {
                if (on) app.go() else app.pause()
                if (on) "Aniki records again." else "Aniki is paused and reads nothing."
            }
            sources.none { it.id == named } -> "There is no source called ${named ?: "that"}. The list has their names."
            else -> {
                app.prefs.turn(named.orEmpty(), on)
                app.recorder.review()
                "${sources.first { it.id == named }.title} is ${if (on) "on" else "off"}."
            }
        }
    }

    companion object {
        const val LIST = "app.aniki.LIST"
        const val ON = "app.aniki.ON"
        const val OFF = "app.aniki.OFF"
        const val EVERYTHING = "everything"
    }
}
