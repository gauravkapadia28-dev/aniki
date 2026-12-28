package app.aniki.neighbour

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Every word this app shows. All of it is invented. */
private object Words {
    val lines = listOf(
        "The hall is quiet and the lamps are on.",
        "A parcel waits by the door with no name on it.",
        "The clock on the wall runs a minute late.",
        "Your code is 482 913 for this visit.",
        "The card number 4111 1111 1111 1111 passes the test check.",
        "This note holds the word password in a sentence.",
        "The shelf has three jars and an empty cup.",
        "The trail bends twice before the gate.",
        "Two chairs sit facing the window.",
        "A bell rings once in the far room.",
    )

    /** A number in front, so that no two lines of a page are the same. */
    fun numbered(i: Int) = "Line ${i + 1}. ${lines[i % lines.size]}"

    const val SEND = "Send"
    const val WRITE = "Write a line"
    const val NAME = "Name"
    const val EMAIL = "E-mail"
    const val PASSWORD = "Password"
    const val SHOW = "Show"
    const val PIN = "PIN"
    const val CHECKING = "Checking the reader."
    const val OFF = "The reader is off, so this page stays."
    const val DIALOG = "Turn off accessibility services to go on."
    const val GO_ON = "Go on"
    const val NO_SCREEN = "No screen is called that."
    const val HIDDEN = "This line is hidden from the reader."
}

/**
 * Screens of another app, for a simulated phone.
 *
 * The cable opens one with
 * `am start -n app.aniki.neighbour/.Stage --es show chat`,
 * where the name is one of chat, article, form, pad, restless, objects, sends,
 * closes, hidden or other. Each order starts a new screen and closes nothing.
 */
class Stage : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var beat: Runnable? = null
    private var clock: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.getStringExtra("show")) {
            "chat" -> chat()
            "article" -> article()
            "form" -> form()
            "pad" -> pad()
            "restless" -> restless()
            "objects" -> ward("objects")
            "sends" -> ward("sends")
            "closes" -> ward("closes")
            "hidden" -> hidden()
            "other" -> setContentView(View(this))
            else -> setContentView(plain(Words.NO_SCREEN))
        }
    }

    override fun onStart() {
        super.onStart()
        beat?.let { handler.post(it) }
        clock?.let { handler.post(it) }
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
    }

    private fun plain(text: String): TextView = TextView(this).apply {
        this.text = text
        setPadding(32, 32, 32, 32)
    }

    private fun column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun scroll(child: View): ScrollView = ScrollView(this).apply { addView(child) }

    private fun chat() {
        val bubbles = column().apply { id = R.id.bubbles }
        for (i in 0 until 30) {
            bubbles.addView(TextView(this).apply {
                text = Words.numbered(i)
                setPadding(16, 8, 16, 8)
            })
        }
        val field = EditText(this).apply {
            id = R.id.field
            hint = Words.WRITE
        }
        val send = Button(this).apply {
            id = R.id.send
            text = Words.SEND
            setOnClickListener { field.setText("") }
        }
        val root = column()
        root.addView(scroll(bubbles), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(field)
        root.addView(send)
        setContentView(root)
    }

    private fun article() {
        val body = column()
        for (i in 0 until 200) {
            body.addView(TextView(this).apply { text = Words.numbered(i) })
        }
        val counter = TextView(this).apply { text = "0 s" }
        var seconds = 0
        val tick = object : Runnable {
            override fun run() {
                counter.text = "$seconds s"
                seconds += 1
                handler.postDelayed(this, 1000)
            }
        }
        clock = tick
        val root = column()
        root.addView(counter)
        root.addView(scroll(body), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun form() {
        val root = column()
        root.addView(EditText(this).apply {
            id = R.id.name
            hint = Words.NAME
            inputType = InputType.TYPE_CLASS_TEXT
        })
        root.addView(EditText(this).apply {
            id = R.id.email
            hint = Words.EMAIL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        })
        val password = EditText(this).apply {
            id = R.id.password
            hint = Words.PASSWORD
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val eye = Button(this).apply {
            id = R.id.eye
            text = Words.SHOW
            var shown = false
            setOnClickListener {
                shown = !shown
                password.inputType = if (shown) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                password.setSelection(password.text.length)
            }
        }
        val passwordRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        passwordRow.addView(password, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        passwordRow.addView(eye)
        root.addView(passwordRow)
        root.addView(EditText(this).apply {
            id = R.id.pin
            hint = Words.PIN
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        })
        val boxes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val ids = intArrayOf(R.id.box1, R.id.box2, R.id.box3, R.id.box4, R.id.box5, R.id.box6)
        val fields = mutableListOf<EditText>()
        for (id in ids) {
            val box = EditText(this).apply {
                this.id = id
                inputType = InputType.TYPE_CLASS_TEXT
                filters = arrayOf(InputFilter.LengthFilter(1))
            }
            fields.add(box)
            boxes.addView(box)
        }
        for ((i, box) in fields.withIndex()) {
            box.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (s?.length == 1 && i < fields.lastIndex) fields[i + 1].requestFocus()
                }
            })
        }
        root.addView(boxes)
        setContentView(scroll(root))
    }

    private fun pad() {
        val chosen = StringBuilder()
        val dots = TextView(this)
        val root = column()
        root.addView(dots)
        val digits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        var row: LinearLayout? = null
        for ((i, d) in digits.withIndex()) {
            if (i % 3 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                root.addView(row)
            }
            val button = Button(this).apply {
                text = d
                setOnClickListener {
                    chosen.append(d)
                    dots.text = "•".repeat(chosen.length)
                }
            }
            row?.addView(button)
        }
        setContentView(root)
    }

    private fun restless() {
        val page = plain(Words.lines[0])
        var n = 0
        val tick = object : Runnable {
            override fun run() {
                page.text = Words.lines[n % Words.lines.size]
                n += 1
                handler.postDelayed(this, 100)
            }
        }
        beat = tick
        setContentView(page)
    }

    /** Looks for the reader as an app does that objects to it: it asks to have it switched off, sends to the settings, or closes. */
    private fun ward(what: String) {
        setContentView(plain(Words.CHECKING))
        handler.postDelayed({
            if (!readerIsOn()) {
                setContentView(plain(Words.OFF))
                return@postDelayed
            }
            when (what) {
                "sends" -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                "closes" -> finish()
                else -> AlertDialog.Builder(this).setMessage(Words.DIALOG).setPositiveButton(Words.GO_ON) { d, _ -> d.dismiss() }.show()
                    .getButton(AlertDialog.BUTTON_POSITIVE).id = R.id.dialog_button
            }
        }, 500)
    }

    private fun readerIsOn(): Boolean {
        val raw = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val wanted = ComponentName("app.aniki.reader", "app.aniki.reader.Eyes")
        return raw.split(':').any { ComponentName.unflattenFromString(it) == wanted }
    }

    private fun hidden() {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val text = plain(Words.HIDDEN)
        text.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setContentView(text)
    }
}
