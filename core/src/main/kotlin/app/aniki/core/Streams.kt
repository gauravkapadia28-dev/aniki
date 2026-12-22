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
    private val motion = listOf(
        Column("x", "m/s²", 2), Column("y", "m/s²", 2), Column("z", "m/s²", 2),
        Column("spread", "m/s²", 3), Column("change", "m/s²", 2), Column("samples", "count", 0),
    )
    private val battery = listOf(
        Column("level", "%", 1), Column("temperature", "°C", 1), Column("voltage", "mV", 0),
        Column("current", "mA", 0), Column("plugged", "0 no, 1 mains, 2 USB, 4 wireless, 8 dock", 0),
        Column("screen", "0 off, 1 on", 0),
    )

    val all: List<StreamSpec> = listOf(
        // The recorder about itself, from either device.
        event("recorder.start", "Starts", "The recorder started: why, which app version, and what ended the last run"),
        event("recorder.source", "Sources", "A source changed state: working, waiting for a permission, missing, off or failing"),
        event("recorder.rates", "Sensor rates", "Readings an hour per sensor, with the screen on and with it off"),
        event("recorder.note", "Notes", "Anything the recorder had to work around"),

        // Phone: about the instrument.
        snapshot("phone.device", "This phone", "Model, Android version, vendor version, security patch"),
        snapshot("phone.sensors", "List of sensors", "Every sensor the phone lists, with its limits"),
        import("phone.installed", "App versions", "Apps with version and update time; shows when an instrument changed"),
        event("phone.settings", "Settings", "Brightness, font size, dark mode, do-not-disturb and similar settings"),
        event("phone.clock", "Clock", "Time zone changes and corrections of the clock"),

        // Phone: sensors.
        series("phone.light", "Light", "Light falling on the phone", Column("light", "lux", 1)),
        series("phone.pressure", "Air pressure", "Air pressure, mean of ten seconds", Column("pressure", "hPa", 2)),
        series("phone.temperature", "Air temperature", "Air temperature, on phones that have the sensor", Column("temperature", "°C", 1)),
        series("phone.humidity", "Humidity", "Relative humidity, on phones that have the sensor", Column("humidity", "%", 0)),
        StreamSpec("phone.motion", "Movement", Kind.SERIES, "How the phone lies and moves, per ten seconds", motion),
        series("phone.steps", "Steps", "Steps counted by the phone since it last started", Column("steps", "count", 0)),
        series("phone.near", "Something close", "Something close to the screen: an ear, a pocket, a table", Column("distance", "cm", 1)),

        // Phone: use.
        event("phone.screen", "Screen", "Screen on, screen off, unlocked"),
        StreamSpec("phone.battery", "Battery", Kind.SERIES, "Battery level and what drains it", battery),
        event("phone.power", "Charger and sleep", "Charger, battery saver, deep sleep, heat"),
        event("phone.audio", "Listening", "What sound goes where: headphones, speaker, calls, volume. Never the sound itself"),
        event("phone.network", "Wi-Fi or mobile", "Wi-Fi or mobile, and which Wi-Fi"),
        event("phone.cells", "Mobile cells", "Mobile cells in reach"),
        event("phone.bluetooth", "Bluetooth", "Bluetooth devices that connect and disconnect"),
        import("phone.apps", "App use", "Which app and screen came to the front, to the millisecond"),
        import("phone.calls", "Calls", "The phone's call list"),
        import("phone.calendar", "Calendar", "Calendar events from yesterday to two weeks ahead, stored again when they change"),
        series(
            "phone.location", "Places", "Where the phone was",
            Column("latitude", "°", 6), Column("longitude", "°", 6), Column("accuracy", "m", 0),
            Column("altitude", "m", 0), Column("speed", "m/s", 1),
            Column("provider", "1 satellite, 2 network, 3 fused, 4 passive", 0),
        ),

        // Watch.
        snapshot("watch.device", "The watch", "Model and software of the watch"),
        snapshot("watch.sensors", "Its sensors", "Every sensor the watch lists, with its limits, and what Samsung's sensor kit offers"),
        series("watch.heart", "Heart rate", "Heart rate as the watch measures it for itself, or a minute in every round where it shares nothing", Column("rate", "bpm", 0), Column("quality", "-1 to 3", 0)),
        series(
            "watch.beats", "Heartbeats", "The time between heartbeats, from Samsung's sensor kit, each with the time of the reading that carried it. Minutes of beats can hang on one reading; `Beats.kt` puts them in their places. A reading without a beat has no interval",
            Column("interval", "ms", 0), Column("status", "0 good, -1 doubtful", 0),
            Column("rate", "bpm", 0), Column("rate_status", "1 good, others from Samsung's list", 0),
        ),
        series(
            "watch.sweat", "Skin conductance", "Skin conductance, from Samsung's sensor kit",
            Column("conductance", "µS", 3), Column("status", "from Samsung's list", 0),
        ),
        series(
            "watch.skin", "Skin temperature", "Skin temperature and the air beside it, from Samsung's sensor kit",
            Column("skin", "°C", 2), Column("ambient", "°C", 2), Column("status", "from Samsung's list", 0),
        ),
        StreamSpec("watch.motion", "Movement", Kind.SERIES, "How the wrist lies and moves, per ten seconds", motion),
        series("watch.steps", "Steps", "Steps counted by the watch since it last started", Column("steps", "count", 0)),
        series("watch.light", "Light", "Light falling on the watch", Column("light", "lux", 1)),
        series("watch.pressure", "Air pressure", "Air pressure at the watch, mean of ten seconds", Column("pressure", "hPa", 2)),
        event("watch.worn", "On or off the wrist", "Watch put on or taken off"),
        event("watch.state", "Asleep or exercising", "Asleep, exercising or neither, by the watch's own judgement, and since when"),
        StreamSpec("watch.battery", "Battery", Kind.SERIES, "Battery of the watch", battery),
        event("watch.power", "Charger and screen", "Charger, screen and battery saver of the watch"),
        event("watch.clock", "Clock against the phone", "How far the watch's clock is from the phone's, measured at each transfer"),
    )

    private val byName = all.associateBy { it.name }

    /** Streams read from Health Connect are named after their record type and carry no list here. */
    const val HEALTH = "health."

    fun find(name: String): StreamSpec? = byName[name]

    operator fun get(name: String): StreamSpec = byName[name] ?: error("unknown stream $name")

    fun describe(name: String): StreamSpec = byName[name]
        ?: if (name.startsWith(HEALTH)) {
            val what = name.removePrefix(HEALTH).replace('_', ' ')
            StreamSpec(name, what.replaceFirstChar { it.uppercase() }, Kind.IMPORT, "Health Connect: $what")
        } else {
            StreamSpec(name, name, Kind.EVENT, "")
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
    }

    private fun event(name: String, title: String, about: String) = StreamSpec(name, title, Kind.EVENT, about)
    private fun snapshot(name: String, title: String, about: String) = StreamSpec(name, title, Kind.SNAPSHOT, about)
    private fun import(name: String, title: String, about: String) = StreamSpec(name, title, Kind.IMPORT, about)
    private fun series(name: String, title: String, about: String, vararg columns: Column) =
        StreamSpec(name, title, Kind.SERIES, about, columns.asList())
}
