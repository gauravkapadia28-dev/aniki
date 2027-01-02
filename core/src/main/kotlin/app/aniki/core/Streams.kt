package app.aniki.core

enum class Kind {
    /** Numbers over time, packed by [SeriesCodec]. */
    SERIES,

    /** Something that happened, as JSON. */
    EVENT,

    /** The state of something, stored when it changed. */
    SNAPSHOT,

    /** Read from another app's store; each item has a key. */
    IMPORT,
}

class Column(val name: String, val unit: String, val decimals: Int)

/** [title] is what the screens call it. */
class StreamSpec(val name: String, val title: String, val kind: Kind, val about: String, val columns: List<Column> = emptyList())

/**
 * Every stream the app can store. This list is the single place where a stream gets its name, its
 * columns and its meaning; the ledger keeps a copy, so a backup explains itself.
 *
 * A stream never changes its columns. When they must change, add a new stream.
 */
object Streams {
    private val axes = listOf(Column("x", "m/s²", 2), Column("y", "m/s²", 2), Column("z", "m/s²", 2))
    private val battery = listOf(
        Column("level", "%", 1), Column("temperature", "°C", 1), Column("voltage", "mV", 0),
        Column("current", "mA", 0), Column("plugged", "0 no, 1 mains, 2 USB, 4 wireless, 8 dock", 0),
        Column("screen", "0 off, 1 on", 0),
    )

    val all: List<StreamSpec> = listOf(
        // The recorder about itself.
        event("recorder.start", "Starts", "The recorder started: why, which app version, and what ended the last run"),
        event("recorder.source", "Sources", "A source changed state: working, waiting for a permission, missing, off or failing"),
        event("recorder.pace", "Pace", "The recorder slowed down or went back to its usual pace: why, and which sources are held back"),
        event("recorder.cost", "Cost", "What each source took from the battery since the last entry, by the recorder's own estimate, and what Android counted for the app"),
        event("recorder.note", "Notes", "Anything the recorder had to work around"),

        // What the owner says about what Aniki has made of it. No answer is ever asked for.
        event("recorder.erased", "Erased", "Something was taken out of the ledger by its owner. How many entries there were, their numbers, and prints by which an import is known again, but not what it was"),
        event("recorder.blank", "Time of which nothing is known", "From when to when nothing is known any more, of everything or of one `source`, because its owner erased it. Without it, silence while the recorder was up would read as nothing having happened"),
        event("said.mark", "Moments you marked", "A moment, with a word if there is one. Said again for the same moment, the last word holds. `gone` takes it back"),
        event("said.name", "Names you gave", "A name for a place, with where it is. It is a label and changes nothing that is worked out"),
        event("said.wrong", "What you called wrong", "A stretch of time that Aniki got wrong, by its kind and its beginning. `wrong` is false when that is taken back"),
        event("said.verdict", "What you said about a sentence", "The owner's word on a sentence of Aniki's. `of` names what it rests on, `says` is the sentence. `verdict` is `right`, `wrong`, `leave` for not looking into it any more, or missing when that is taken back"),
        event("said.question", "Questions you saved", "Two daily numbers that the owner wants to see tested together, with the days between them and the direction. `gone` takes it back"),
        event("made.forecast", "Forecasts", "What Aniki expected, written before its time and never changed. It is no reading. `side`, `view`, `from` and `to` say which version and which dates, and `all` holds one row for each method"),
        event("made.review", "Reviews", "What Aniki gathered at the end of four weeks, never changed afterwards. It is no reading"),
        event("made.looked", "Forecasts you looked at", "That a forecast was on the screen before its time, so that its score can be kept apart. It is no reading"),

        // Phone: about the instrument.
        snapshot("phone.device", "This phone", "Model, Android version, vendor version, security patch"),
        snapshot("phone.sensors", "List of sensors", "Every sensor the phone lists, with its limits"),
        import("phone.installed", "App versions", "Apps with version and update time; shows when an instrument changed"),
        event("phone.settings", "Settings", "Brightness, font size, dark mode, do-not-disturb and similar settings"),
        event("phone.clock", "Clock", "Time zone changes and corrections of the clock"),

        // Phone: sensors.
        series("phone.light", "Light", "Light falling on the phone, while the screen is on and once a round", Column("light", "lux", 1)),
        series("phone.pressure", "Air pressure", "Air pressure, once a round", Column("pressure", "hPa", 2)),
        series("phone.temperature", "Air temperature", "Air temperature, on phones that have the sensor", Column("temperature", "°C", 1)),
        series("phone.humidity", "Humidity", "Relative humidity, on phones that have the sensor", Column("humidity", "%", 0)),
        StreamSpec(
            "phone.hold", "How you hold it", Kind.SERIES, "How the phone is held and moves while the screen is on, per minute",
            axes + listOf(Column("spread", "m/s²", 3), Column("change", "m/s²", 2), Column("samples", "count", 0)),
        ),
        StreamSpec("phone.walk", "A minute of walking", Kind.SERIES, "The phone's full movement for a minute of a walk, fifty times a second", axes),
        series("phone.steps", "Steps", "Steps counted by the phone since it last started", Column("steps", "count", 0)),
        series("phone.near", "Something close", "Something close to the screen: an ear, a pocket, a table", Column("distance", "cm", 1)),

        // Phone: use.
        event("phone.screen", "Screen", "Screen on, screen off, unlocked"),
        StreamSpec("phone.battery", "Battery", Kind.SERIES, "Battery level and what drains it", battery),
        event("phone.power", "Charger and sleep", "Charger, battery saver, deep sleep, heat"),
        event("phone.capacity", "Battery wear", "What the full battery holds and how often it has been charged, as far as the phone tells"),
        event("phone.audio", "Listening", "What sound goes where: headphones, speaker, calls, volume. Never the sound itself"),
        event("phone.network", "Wi-Fi or mobile", "Wi-Fi or mobile, and which Wi-Fi"),
        event("phone.cells", "Mobile cells", "Mobile cells in reach"),
        event("phone.operator", "Mobile network", "The country of the mobile network that the phone is on, the country and the provider of its SIM, and whether it is `roaming`. What the phone doesn't name is missing"),
        event("phone.bluetooth", "Bluetooth", "Bluetooth devices that connect and disconnect. `charge` is how full the device is, 0 to 100, and is missing where nobody knows. It is told in one more entry a minute after a device joined, and as last known when it goes"),
        event("phone.wallpaper", "Wallpaper", "The `number` that Android gives the wallpaper, which is another one for each, and up to three main `colours`. Stored when the number has changed; the one that was there first is no change. Nothing is stored while it changes on more than 10 of 28 days"),
        event("phone.alarm", "The next alarm", "`at` is when the next alarm clock is set for, `by` the app that set it. Without `at`, none is set. Stored when it changes, so its own time is when it was set, or when the one before it had rung"),
        import("phone.light_day", "Light around the screen, by day", "For how long the lit screen was in how much light on one day, as Android counted it while its automatic brightness was on. `bounds` are the lower ends of the steps in lux, `seconds` the time in each. A day without any is missing"),
        event("phone.car", "On the car's screen", "`is` says whether the phone is on a car's screen: no, screen, or built_in for Android Auto that runs in the car itself. Stored when it changes"),
        event("phone.paired", "Paired devices", "The Bluetooth devices that the phone is paired with, each with its name, address and Android's number for its kind. Stored when one joins or goes. Nothing is stored while Bluetooth is off"),
        import("phone.apps", "App use", "Which app and screen came to the front, to the millisecond"),
        import("phone.app_totals", "Android's totals of app use", "How long each app was in front in one stretch, as Android counted it. `span` is day, week, month (30 days) or year (365 days), `until` its end, `rows` hold an app and its milliseconds. Stored at the beginning of the stretch. Never mixed with what Aniki saw itself."),
        import("phone.screen_totals", "Android's totals of the screen", "How often the screen went on and for how long in one stretch, and how often the lock was gone and for how long, as Android counted it. `span` is day, week, month (30 days) or year (365 days), `until` its end. What Android has no total of is missing. Stored at the beginning of the stretch. Never mixed with what Aniki saw itself."),
        import("phone.app_data", "The data of each app", "How many bytes each app received and sent in one stretch, as Android counted them. `rows` hold an app, `mobile` or `wifi`, the bytes received and the bytes sent. What was sent and to whom isn't known."),
        event("phone.app_sizes", "Room that apps take", "`free_mb` is what is free on the phone. `rows` hold an app, its own size, its data without the cache, and its cache, in MB. Only apps that are new here or have moved by over 5% and 10 MB since they were stored last"),
        import("phone.diary", "Android's diary", "Android's own battery diary: screen, app in front, charger, sound, camera and torch in its own words, and what each app took from the battery"),
        import("phone.calls", "Calls", "The phone's call list"),
        event("phone.contacts", "Names for numbers", "A name in the phone's contacts and the `numbers` that are its own, only of people that a call, a text or a notification came from or went to. A number that stands under two names is left out, because it may be a shared line; if it was this name's alone before, it stands under `shared`. Stored when it is new or has changed"),
        event("phone.notices", "Notifications", "Which app showed something, when, and who wrote. `kind` is what the app says it is. `own` marks the owner's own messages in a conversation"),
        event("phone.notice_words", "Words of notifications", "What notifications said, apart from who and when, so that it can be erased by itself. `of` names the entry in `phone.notices`. One-time codes, passwords and card numbers are taken out"),
        event("phone.notices_gone", "Notifications gone", "How a notification went away, and how many seconds after it came"),
        event("phone.playing", "Playing", "What a player says it plays: when a piece begins, stops and goes on. `at_s` is how far into the piece. `elsewhere` says whether it plays on another device, such as a television, and is missing where nobody knows"),
        import("phone.texts", "Text messages", "With whom a text message was exchanged, and when. `way` is `in` or `out`"),
        import("phone.text_words", "Words of text messages", "What text messages said, apart from who and when. `of` names the entry in `phone.texts`. One-time codes, passwords and card numbers are taken out"),
        import("phone.calendar", "Calendar", "Calendar events from yesterday to two weeks ahead, stored again when they change"),
        event("screen.pages", "What was on the screen", "One visit to a window: `app`, `title`, `address`, how many `lines` and `letters` were read, `whole` (no if a reading was cut off), `readings`, `taps`, `long_taps` and `scrolls`"),
        event("screen.text", "Words on the screen", "What stood on the screen during a visit, apart from where, so that it can be erased by itself. `of` is when the visit began, which with `app` names its entry in `screen.pages`. `lines` holds each line with the second at which it came. Codes, passwords and card numbers are taken out"),
        event("screen.reader", "What the reader did", "`what` is started, ended, work, room, battery, objects, paused or resumed. `app` and `sign` where an app is the reason, `seconds` for how long resuming took"),
        event("screen.typed", "What you typed", "A text as it stood when you had finished with it. `app`, `of` as in `screen.text`, `text`, and `into`, the field's hint if it has one. Password fields are left out, and codes, passwords and card numbers are taken out"),
        event("screen.keys", "How you typed", "When letters came and went, without the letters. `app`, and `changes`: three numbers each, for milliseconds since the first change, letters that came and letters that went"),
        event("phone.moves", "Setting off and resting", "When the phone began to move and when it came to rest, and what gave it away"),
        series(
            "phone.location", "Places", "Where the phone was",
            Column("latitude", "°", 6), Column("longitude", "°", 6), Column("accuracy", "m", 0),
            Column("altitude", "m", 0), Column("speed", "m/s", 1),
            Column("provider", "1 satellite, 2 network, 3 fused, 4 passive", 0),
        ),

        import("phone.photos", "Photos", "When the owner took a photo or a video, where as far as the camera wrote it down, and how long a video is. Of the picture itself nothing is kept"),
        import(
            "world.weather", "Weather and air",
            "A day in the city that was nearest: `low`, `high`, `night` (from ten to six before that day) and `dew_point` in °C, `rain` in mm and `rain_hours`, `pressure` and `pressure_range` in hPa, `gust` in m/s, " +
                "`sun` in MJ/m², `cloud` by day in %, `pm2_5`, `pm10`, `ozone` (the highest mean of eight hours) and `no2` in µg/m³, and the highest `uv`. Worked out by tools/weather.py from models of weather and air, not measured where the phone was",
        ),
        import("phone.recordings", "Recordings you made", "When the owner made a sound recording. `length_s` is how long it is in seconds, `app` what it was made with. Its time is when the file was last written, or when it came into the phone's list if that was earlier. Of what was said nothing is kept"),
        import("file.chat", "Conversations you added", "Who wrote when, in a conversation that a chat app wrote out. `with` is the other one of two, `chat` the name of a group, `own` marks the owner's messages"),
        import("file.chat_words", "Words of conversations you added", "What those messages said, apart from who and when. `of` names the entry in `file.chat`. One-time codes, passwords and card numbers are taken out"),
        event("samsung.export", "Samsung Health's export", "An export that was read: when it was made, how many rows of each kind it held, and what could not be read"),
    )

    private val byName = all.associateBy { it.name }

    /** Streams read from Health Connect are named after their record type and carry no list here. */
    const val HEALTH = "health."

    /** What the owner entered in Guna. The analysis that rests on the devices alone must never read a stream that begins like this. */
    const val GUNA = "guna."

    /** What came in with a file that the owner added. */
    const val FILE = "file."

    /** What the owner says inside the app. It comes through no door. */
    const val SAID = "said."

    /** What Aniki itself wrote before the time it describes. It is no reading and comes through no door. */
    const val MADE = "made."

    /** Whether [name] holds what the owner has entered, and not what a device has noticed (V3). */
    fun entered(name: String): Boolean = name.startsWith(GUNA) || name.startsWith(FILE) || name.startsWith(SAID)

    fun find(name: String): StreamSpec? = byName[name]

    operator fun get(name: String): StreamSpec = byName[name] ?: error("unknown stream $name")

    fun describe(name: String): StreamSpec = byName[name]
        ?: when {
            name.startsWith(HEALTH) -> {
                val what = name.removePrefix(HEALTH).replace('_', ' ')
                StreamSpec(name, what.replaceFirstChar { it.uppercase() }, Kind.IMPORT, "Health Connect: $what")
            }
            name.startsWith(SamsungExport.PREFIX) -> {
                val what = name.substringAfterLast('.').replace('_', ' ')
                StreamSpec(name, what.replaceFirstChar { it.uppercase() }, Kind.IMPORT, "Samsung Health's export: ${name.removePrefix(SamsungExport.PREFIX)}")
            }
            name.startsWith(GUNA) -> {
                val what = name.removePrefix(GUNA).replace('_', ' ')
                StreamSpec(name, "${what.replaceFirstChar { it.uppercase() }} (Guna)", Kind.IMPORT, "Entered in Guna: $what")
            }
            name.startsWith(FILE) -> {
                val what = name.removePrefix(FILE).replace('_', ' ')
                StreamSpec(name, what.replaceFirstChar { it.uppercase() }, Kind.IMPORT, "From a file of yours: $what")
            }
            else -> StreamSpec(name, name, Kind.EVENT, "")
        }

    /** docs/data.md is this text; a test keeps the two the same. */
    fun markdown(): String = buildString {
        appendLine("# What Aniki stores")
        appendLine()
        appendLine("Written from `Streams.kt`; change it there. Times are UTC milliseconds with the local offset beside them.")
        appendLine()
        appendLine("| Stream | Kind | What it is | Numbers |")
        appendLine("| --- | --- | --- | --- |")
        for (s in all) {
            val columns = s.columns.joinToString("; ") { "${it.name} (${it.unit})" }
            appendLine("| `${s.name}` | ${s.kind.name.lowercase()} | ${s.about} | $columns |")
        }
        appendLine("| `health.*` | import | One stream per Health Connect record type, with the app that wrote each record | |")
        appendLine("| `samsung.*` | import | One stream per kind of data in Samsung Health's export. `columns` holds a row under Samsung's own names, `detail` the text of the files it points to | |")
        appendLine("| `guna.*` | import | One stream per kind of entry in Guna. Each version of an entry is stored, withdrawals as well. `payload` holds what was entered, under Guna's own names. Medicines come as numbers | |")
    }

    private fun event(name: String, title: String, about: String) = StreamSpec(name, title, Kind.EVENT, about)
    private fun snapshot(name: String, title: String, about: String) = StreamSpec(name, title, Kind.SNAPSHOT, about)
    private fun import(name: String, title: String, about: String) = StreamSpec(name, title, Kind.IMPORT, about)
    private fun series(name: String, title: String, about: String, vararg columns: Column) =
        StreamSpec(name, title, Kind.SERIES, about, columns.asList())
}
