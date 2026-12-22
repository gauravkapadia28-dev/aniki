package app.aniki.watch

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.aniki.record.RecorderService
import app.aniki.record.Rounds
import app.aniki.record.State
import app.aniki.record.ownPage

/** One short page: whether it records, what the phone has, and the few choices there are. */
class MainActivity : Activity() {
    private val app get() = application as WatchApp
    private val main = Handler(Looper.getMainLooper())
    private lateinit var state: TextView
    private lateinit var phone: TextView
    private lateinit var kit: TextView
    private lateinit var allow: Button
    private lateinit var beats: Button
    private lateinit var pause: Button
    private var asked = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // Round screens cut the corners, so text starts lower and stays off the sides.
            val round = resources.configuration.isScreenRound
            val side = (resources.displayMetrics.widthPixels * if (round) 0.12 else 0.05).toInt()
            val top = (resources.displayMetrics.heightPixels * if (round) 0.16 else 0.06).toInt()
            setPadding(side, top, side, top * 2)
        }
        state = list.text(18f).apply { setTextColor(Color.WHITE) }
        phone = list.text(14f)
        kit = list.text(14f)
        allow = list.button { allow() }
        beats = list.button {
            app.choices.beats = app.choices.beats.next()
            Rounds.go(this, "started")
            show()
        }
        list.button { Rounds.go(this, "started") }.setText(R.string.hand_over)
        pause = list.button {
            app.choices.recording = !app.choices.recording
            if (app.choices.recording) RecorderService.ensure(this, "started") else RecorderService.end(this)
            show()
        }
        setContentView(ScrollView(this).apply { addView(list) })
    }

    override fun onResume() {
        super.onResume()
        RecorderService.ensure(this, "opened")
        app.recorder.review()
        main.post(refresh)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        app.recorder.review()
        show()
    }

    /** One dialog after another. When Android shows none, only the settings page is left. */
    private fun allow() {
        val next = WatchNeed.next(this)
        when {
            next.isEmpty() -> Unit
            asked && next.none { shouldShowRequestPermissionRationale(it) } -> startActivity(ownPage())
            else -> {
                asked = true
                requestPermissions(next.toTypedArray(), 1)
            }
        }
    }

    private val refresh = object : Runnable {
        override fun run() {
            show()
            main.postDelayed(this, 2_000)
        }
    }

    private fun show() {
        val board = app.recorder.state.value
        val working = board.sources.count { it.state == State.WORKING }
        state.text = if (board.recording) getString(R.string.recording_from, working) else getString(R.string.paused)
        val link = PhoneLink.last(app.ledger)
        phone.text = listOfNotNull(
            link.at?.let { getString(R.string.handed_over, DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), 0)) } ?: getString(R.string.never_handed_over),
            link.trouble,
        ).joinToString(": ")
        val why = app.beats.status
        kit.text = if (why.isEmpty()) getString(R.string.kit_works) else getString(R.string.no_beats, why)
        kit.visibility = if (why.isEmpty() && app.beats.kinds.isEmpty()) View.GONE else View.VISIBLE
        allow.visibility = if (WatchNeed.next(this).isEmpty()) View.GONE else View.VISIBLE
        allow.setText(R.string.allow)
        beats.text = getString(R.string.beats, app.choices.beats.title)
        pause.setText(if (app.choices.recording) R.string.pause else R.string.record)
    }

    private fun LinearLayout.text(size: Float) = TextView(context).also {
        it.textSize = size
        it.gravity = Gravity.CENTER
        it.setPadding(0, 0, 0, (6 * resources.displayMetrics.density).toInt())
        addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun LinearLayout.button(act: () -> Unit) = Button(context).also {
        it.isAllCaps = false
        it.setOnClickListener { act() }
        addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}
