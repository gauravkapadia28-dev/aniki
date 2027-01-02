package app.aniki.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** An entry in words: [title] says what it is, and [lines] the rest of it. */
class Worded(val title: String, val lines: List<String> = emptyList())

/**
 * Says any entry the way somebody would tell it. What is stored word for word is one tap behind that. [clock] writes a time
 * and [app] says what an app is called.
 */
class Plain(private val clock: (Long) -> String, private val app: (String) -> String = { it }) {
    fun of(e: Entry): Worded = try {
        if (e.enc == Enc.SERIES) series(e) else fields(e, Json.fields(Entry.text(e.enc, e.body)))
    } catch (e2: IllegalArgumentException) {
        // What can't be read as fields is still shown as it is.
        Worded(Streams.describe(e.stream).title, listOf(Entry.text(e.enc, e.body)))
    }

    private fun series(e: Entry): Worded {
        val s = SeriesCodec.decode(e.body, e.t0)
        return Worded(range(e.stream, listOf(s)) ?: Streams.describe(e.stream).title, Shown.series(e.stream, s, clock))
    }

    /** What some readings of one stream come to, or null when their numbers tell nobody anything. */
    fun range(stream: String, some: List<Series>): String? {
        val columns = Streams.describe(stream).columns
        fun all(name: String): List<Double> = columns.indexOfFirst { it.name == name }.let { c -> if (c < 0) emptyList() else some.flatMap { s -> s.channels[c].filterNot(Double::isNaN) } }
        fun span(name: String, unit: String, decimals: Int = 0): String? = all(name).takeIf { it.isNotEmpty() }?.let { between(it.min(), it.max(), unit, decimals) }
        return when (stream) {
            "phone.light" -> span("light", "lux")?.let { "Light, $it" }
            "phone.pressure" -> span("pressure", "hPa")?.let { "Air pressure, $it" }
            "phone.temperature" -> span("temperature", "°C", 1)?.let { "Air temperature, $it" }
            "phone.humidity" -> span("humidity", "%")?.let { "Humidity, $it" }
            "phone.battery" -> span("level", "%")?.let { "Battery, $it" }
            "phone.near" -> all("distance").takeIf { it.isNotEmpty() }?.let { v -> "Something close to the screen ${times(v.count { it < CLOSE })} of ${v.size}" }
            "phone.hold" -> {
                val (x, y, z) = listOf(all("x"), all("y"), all("z"))
                val held = z.indices.groupingBy { i -> if (abs(z[i]) > 8) (if (z[i] > 0) "lying flat" else "face down") else if (abs(y[i]) >= abs(x[i])) "upright" else "sideways" }.eachCount().entries.sortedByDescending { it.value }
                held.firstOrNull()?.let { "How you held it, mostly ${it.key}" }
            }
            "phone.walk" -> "A minute of how you walk"
            "phone.steps" -> "The step counter"
            "phone.location" -> some.sumOf { it.size }.let { if (it == 1) "A position" else "${count(it.toLong())} positions" }
            else -> null
        }
    }

    private fun fields(e: Entry, o: Map<String, Any?>): Worded {
        fun text(name: String) = (o[name] as? String)?.takeIf { it.isNotBlank() }
        fun long(name: String) = (o[name] as? Number)?.toLong()
        fun number(name: String) = (o[name] as? Number)?.toDouble()
        fun yes(name: String) = o[name] == true
        val spec = Streams.describe(e.stream)
        return when (e.stream) {
            "phone.screen" -> Worded(
                when (text("is")) {
                    "on" -> "The screen went on"
                    "off" -> "The screen went off"
                    "unlocked" -> "You unlocked the phone"
                    "screensaver" -> "The screensaver began"
                    "screensaver over" -> "The screensaver ended"
                    else -> spec.title
                },
            )
            "phone.power" -> Worded(
                when {
                    "charger" in o -> if (yes("charger")) "The charger was connected" else "The charger was taken off"
                    "saver" in o -> if (yes("saver")) "Battery saver went on" else "Battery saver went off"
                    "deep_sleep" in o -> if (yes("deep_sleep")) "The phone went into deep sleep" else "The phone woke from deep sleep"
                    "heat" in o -> HEAT[long("heat")?.toInt()] ?: "The phone's warmth changed"
                    else -> spec.title
                },
            )
            "phone.capacity" -> Worded(
                "The battery's condition",
                listOfNotNull(number("holds_mAh")?.let { "Holds about ${short(it)} mAh" }, number("new_mAh")?.let { "Held ${short(it)} mAh when new" }, long("cycles")?.let { "Charged about ${count(it)} times" }),
            )
            "phone.audio" -> sound(o).let { all -> Worded(all.firstOrNull() ?: spec.title, all.drop(1)) }
            "phone.network" -> Worded(network(o), listOfNotNull(if (yes("metered")) "Counts towards a data limit" else null))
            "phone.bluetooth" -> Worded("${text("name") ?: "A Bluetooth device"} ${if (yes("connected")) "connected" else "disconnected"}", listOfNotNull(long("charge")?.let { "$it% charged" }))
            "phone.paired" -> (o["devices"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }.let { all ->
                Worded(if (all.isEmpty()) "No device is paired" else if (all.size == 1) "One device is paired" else "${all.size} devices are paired", all.map { "${it["name"] ?: "A device without a name"}" })
            }
            "phone.cells" -> (o["cells"] as? List<*>).orEmpty().let { Worded(if (it.size == 1) "One mobile cell in reach" else "${it.size} mobile cells in reach") }
            "phone.operator" -> Worded(
                text("network_country")?.let { "On a mobile network in ${country(it)}" } ?: "On no mobile network",
                listOfNotNull(
                    if (yes("roaming")) "Roaming" else null,
                    text("sim_country").let { from -> text("provider").let { by -> if (from == null && by == null) "The phone names no SIM" else "The SIM is${from?.let { " from ${country(it)}" } ?: ""}${if (from != null && by != null) "," else ""}${by?.let { " by $it" } ?: ""}" } },
                ),
            )
            "phone.moves" -> Worded(if (yes("moving")) "The phone was moved" else "The phone came to rest", listOfNotNull(text("sign")?.let { "Noticed by: ${it.replace('_', ' ')}" }))
            "phone.settings" -> settings(o).let { Worded("The phone's settings", it) }
            "phone.wallpaper" -> Worded("A new wallpaper", listOfNotNull((o["colours"] as? List<*>)?.takeIf { it.isNotEmpty() }?.let { "Its main colours: ${it.joinToString(", ")}" }))
            "phone.alarm" -> Worded(long("at")?.let { "The next alarm is set for ${clock(it)}" } ?: "No alarm is set", listOfNotNull(text("by")?.let { "Set in ${app(it)}" }))
            "phone.light_day" -> lit(o) ?: Worded(spec.title)
            "phone.car" -> Worded(
                when (text("is")) {
                    "screen" -> "The phone was on the car's screen"
                    "built_in" -> "Android Auto ran in the car itself"
                    "no" -> "The phone was on no car's screen"
                    else -> spec.title
                },
            )
            "phone.clock" -> Worded(
                when (text("why")) {
                    "zone" -> "The time zone changed to ${place(text("zone"))}"
                    "clock" -> "The clock was set"
                    else -> "The time zone is ${place(text("zone"))}"
                },
            )
            "phone.installed" -> Worded(
                "${text("name") ?: text("app") ?: "An app"} ${if (long("installed")?.let { abs(it - e.t0) < 60_000 } == true) "was installed" else "was updated"}",
                listOfNotNull(text("version")?.let { "Version $it" }, text("app")?.let { "In Android it is called $it" }),
            )
            "phone.device" -> Worded("This phone", listOfNotNull(listOfNotNull(text("maker"), text("model")).joinToString(" ").ifEmpty { null }, text("android")?.let { "Android $it" }))
            "phone.sensors" -> Worded("The phone has ${(o["sensors"] as? List<*>)?.size ?: 0} sensors")
            "phone.calls" -> call(long("type")?.toInt(), text("name") ?: text("number") ?: "a hidden number", long("seconds") ?: 0).let { Worded(it, listOfNotNull(text("number")?.let { n -> "Number $n" })) }
            "phone.contacts" -> Worded(
                text("name")?.let { "$it is in your contacts" } ?: spec.title,
                (o["numbers"] as? List<*>).orEmpty().map { "Number $it" }.ifEmpty { if ("numbers" in o) listOf("Without a number that is only theirs") else emptyList() },
            )
            "phone.notices" -> Worded(notice(o), listOfNotNull(text("app")?.let { "In ${app(it)}" }, text("chat")?.takeIf { it != text("from") }?.let { "In the conversation $it" }, if (yes("lasting")) "It stays for as long as something goes on" else null))
            "phone.notice_words" -> Worded(text("title") ?: "What a notification said", listOfNotNull(text("text")))
            "phone.notices_gone" -> Worded(
                "A notification of ${text("app")?.let(app) ?: "an app"} ${GONE[text("how")] ?: "went away"}", listOfNotNull(long("after_s")?.let { "${Checks.span(it * 1000)} after it came" }),
            )
            "phone.playing" -> Worded(piece(o) ?: "Something in ${text("app")?.let(app) ?: "a player"}", listOfNotNull(
                PLAYS[text("state")]?.let { "$it in ${text("app")?.let(app) ?: "a player"}" }, if (o["elsewhere"] == true) "On another device" else null, text("album"), long("length_s")?.let { "${Checks.span(it * 1000)} long" }, long("at_s")?.takeIf { it > 0 }?.let { "${Checks.span(it * 1000)} into it" },
            ))
            "phone.texts" -> Worded((if (text("way") == "out") "A text message to " else "A text message from ") + (text("number") ?: "a hidden number"), listOfNotNull(long("length")?.let { "$it letters long" }))
            "phone.text_words", "file.chat_words" -> Worded("What a message said", listOfNotNull(text("text")))
            "screen.pages" -> {
                val taps = (long("taps") ?: 0) + (long("long_taps") ?: 0)
                val swipes = long("scrolls") ?: 0
                Worded(
                    text("app")?.let { a -> text("title")?.let { "$it in ${app(a)}" } ?: "${app(a)} on the screen" } ?: spec.title,
                    listOfNotNull(
                        text("address"), long("lines")?.let { if (it == 1L) "One line" else "${count(it)} lines" },
                        if (taps > 0 || swipes > 0) "$taps ${if (taps == 1L) "tap" else "taps"}, $swipes ${if (swipes == 1L) "swipe" else "swipes"}" else null,
                    ),
                )
            }
            "screen.text" -> Worded(
                text("app")?.let { "What was on the screen in ${app(it)}" } ?: spec.title,
                (o["lines"] as? List<*>).orEmpty().mapNotNull { (it as? List<*>)?.getOrNull(1) as? String },
            )
            "screen.typed" -> Worded(text("app")?.let { "You typed in ${app(it)}" } ?: spec.title, listOfNotNull(text("text"), text("into")?.let { "Into: $it" }))
            "screen.keys" -> Worded(text("app")?.let { "How you typed in ${app(it)}" } ?: spec.title)
            "screen.reader" -> reader(text("what"), text("app")?.let(app), long("seconds"), spec.title)
            "phone.calendar" -> plan(o, e.t0).let { Worded(text("title") ?: "A plan without a name", it) }
            "phone.photos" -> Worded("A ${text("kind") ?: "photo"}", listOfNotNull(if ("latitude" in o) "The camera noted where" else null, (e.t1 - e.t0).takeIf { it > 0 }?.let { "${Checks.span(it)} long" }))
            "phone.recordings" -> Worded(long("length_s")?.let { "You recorded ${Checks.span(it * 1000)} of sound" } ?: "You made a sound recording", listOfNotNull(text("app")?.let { "With ${app(it)}" }))
            "phone.apps" -> Worded("Apps in front of you", listOf((o["names"] as? List<*>).orEmpty().map { app("$it".substringBefore('/')) }.distinct().joinToString(", ")))
            "phone.screen_totals" -> Worded(
                PERIODS[text("span")]?.let { "Android's total of the screen for $it" } ?: spec.title,
                listOfNotNull(
                    long("on")?.let { n -> "The screen went on ${count(n)} ${if (n == 1L) "time" else "times"}${long("on_ms")?.let { ", ${Checks.span(it)} in all" } ?: ""}" },
                    long("unlocked")?.let { n -> "You unlocked the phone ${count(n)} ${if (n == 1L) "time" else "times"}${long("unlocked_ms")?.let { ", ${Checks.span(it)} in all" } ?: ""}" },
                ),
            )
            "phone.app_totals" -> {
                val period = PERIODS[text("span")]
                val rows = (o["rows"] as? List<*>).orEmpty().mapNotNull { row ->
                    val pair = row as? List<*> ?: return@mapNotNull null
                    val name = pair.getOrNull(0) as? String ?: return@mapNotNull null
                    val ms = (pair.getOrNull(1) as? Number)?.toLong() ?: return@mapNotNull null
                    name to ms
                }.filter { it.second > 0 }.sortedByDescending { it.second }
                val total = rows.sumOf { it.second }
                Worded(
                    if (period == null) spec.title else "Android's total for $period",
                    listOfNotNull(total.takeIf { it > 0 }?.let { "In all, ${Checks.span(it)}" }) + rows.take(5).map { "${app(it.first)}: ${Checks.span(it.second)}" },
                )
            }
            "phone.app_data" -> {
                val rows = (o["rows"] as? List<*>).orEmpty().mapNotNull { row ->
                    val pair = row as? List<*> ?: return@mapNotNull null
                    val name = pair.getOrNull(0) as? String ?: return@mapNotNull null
                    if (pair.getOrNull(1) !is String) return@mapNotNull null
                    val received = (pair.getOrNull(2) as? Number)?.toLong() ?: return@mapNotNull null
                    val sent = (pair.getOrNull(3) as? Number)?.toLong() ?: return@mapNotNull null
                    Triple(name, received, sent)
                }
                val apps = LinkedHashMap<String, LongArray>()
                var allReceived = 0L
                var allSent = 0L
                for ((name, received, sent) in rows) {
                    allReceived += received
                    allSent += sent
                    val sum = apps.getOrPut(name) { LongArray(2) }
                    sum[0] += received
                    sum[1] += sent
                }
                if (apps.isEmpty()) Worded(spec.title) else {
                    val top = apps.entries.sortedByDescending { it.value[0] + it.value[1] }.take(5)
                    Worded(
                        if (apps.size == 1) "Data of 1 app" else "Data of ${apps.size} apps",
                        listOf("In all, ${Checks.size(allReceived.toDouble())} received and ${Checks.size(allSent.toDouble())} sent") +
                            top.map { (name, sum) -> "${name.split('+').joinToString(" and ", transform = app)}: ${Checks.size(sum[0].toDouble())} received and ${Checks.size(sum[1].toDouble())} sent" },
                    )
                }
            }
            "phone.app_sizes" -> Worded(
                long("free_mb")?.let { "${Checks.size(it * 1e6)} free on the phone" } ?: spec.title,
                (o["rows"] as? List<*>).orEmpty().mapNotNull { row ->
                    val (name, own, data) = (row as? List<*>)?.takeIf { it.size >= 3 } ?: return@mapNotNull null
                    if (own !is Number || data !is Number) null else "${app("$name")}: ${Checks.size(own.toDouble() * 1e6)}, and ${Checks.size(data.toDouble() * 1e6)} of data"
                }.take(5),
            )
            "phone.diary" -> Worded("Android's own notes on the battery")
            "world.weather" -> Worded("Weather in ${text("city") ?: "the nearest city"}", listOfNotNull(
                number("low")?.let { low -> number("high")?.let { between(low, it, "°C") } }, number("rain")?.let { if (it < 0.5) "No rain" else "${short(it)} mm of rain" }, number("pm2_5")?.let { "${short(it)} µg/m³ of fine dust" },
            ))
            "samsung.export" -> Worded("Samsung Health's export was read", others(o))
            "said.mark" -> Worded(if (yes("gone")) "You took back a mark" else text("word") ?: "A moment you marked")
            "said.name" -> Worded(text("name")?.let { "You called a place $it" } ?: "You took back a place's name")
            "said.wrong" -> Worded(if (yes("wrong")) "You called something wrong" else "You said it was right after all", listOfNotNull(text("kind")?.let { "It was about: ${it.lowercase()}" }, long("from")?.let { "From ${clock(it)}" }))
            "said.verdict" -> Worded(
                when (text("verdict")) {
                    "right" -> "You said that's right"
                    "wrong" -> "You said that's wrong"
                    "leave" -> "You asked not to look into something"
                    else -> "You took back what you had said"
                },
                listOfNotNull(text("says")),
            )
            "said.question" -> Worded(if (yes("gone")) "You took back a question" else "You saved a question")
            "made.forecast" -> Worded("Aniki wrote down what it expects")
            "made.review" -> Worded("Aniki looked back on four weeks")
            "made.looked" -> Worded("You looked at what Aniki expects")
            "file.chat" -> Worded(if (yes("own")) "You wrote${text("with")?.let { " to $it" } ?: ""}" else "A message from ${text("from") ?: text("with") ?: "somebody"}", listOfNotNull(text("chat")?.let { "In the group $it" }))
            "recorder.start" -> Worded("Aniki started recording", listOfNotNull(text("reason")?.let { "Because ${told(it)}" }, text("last_end")?.let { "Before that it had stopped: ${told(it)}" }))
            "recorder.source" -> Worded("${words(text("source") ?: "a source").replaceFirstChar { it.uppercase() }}: ${STATES[text("state")] ?: "changed"}", listOfNotNull(text("detail")))
            "recorder.pace" -> Worded(
                when (text("pace")) {
                    "sparing" -> "Aniki slowed down to spare the battery"
                    "bare" -> "Aniki almost stopped, because the battery was nearly empty"
                    else -> "Aniki went back to its usual pace"
                },
                listOfNotNull(number("level")?.let { "The battery was at ${short(it)}%" }),
            )
            "recorder.cost" -> Worded("What Aniki took from the battery")
            "recorder.note" -> Worded("Aniki noted something", listOfNotNull(text("note")))
            "recorder.blank" -> Worded("Nothing is known of this time any more", listOfNotNull(text("source")?.let { "Of one source: ${words(it)}" }))
            "recorder.erased" -> Worded("You erased something for good", listOfNotNull(long("entries")?.let { "$it entries" }))
            else -> when {
                e.stream.startsWith(Streams.HEALTH) -> body(e, o)
                e.stream.startsWith(SamsungExport.PREFIX) -> samsung(e, o)
                e.stream.startsWith(Streams.GUNA) -> guna(e, o)
                else -> Worded(spec.title, others(o))
            }
        }
    }

    // The reader

    private fun reader(what: String?, app: String?, seconds: Long?, otherwise: String): Worded {
        val named = app ?: "an app"
        val first = named.replaceFirstChar { it.uppercase() }
        return Worded(
            when (what) {
                "started" -> "The reader started"
                "ended" -> "The reader ended"
                "work" -> "Reading less until midnight, to stay within its share of the battery"
                "room" -> "Reading less until midnight, to stay within its room for text"
                "battery" -> "Reading less, because the battery is low"
                "objects" -> "$first seems to object to the reader"
                "paused" -> "The reader was paused, because $named objected"
                "resumed" -> "The reader was resumed"
                else -> otherwise
            },
            listOfNotNull(seconds?.let { "It took ${Checks.span(it * 1000)} to start again" }),
        )
    }

    // The phone

    /** What an entry of `phone.audio` says, the most telling first. */
    fun sound(o: Map<String, Any?>): List<String> {
        val to = outputs(o)
        val volume = (o["volume"] as? Number)?.toInt()
        val most = (o["volume_max"] as? Number)?.toInt()
        return listOfNotNull(
            when ((o["mode"] as? Number)?.toInt()) {
                2, 3 -> "A call was on"
                1 -> "The phone was ringing"
                else -> null
            },
            if ((o["playing"] as? List<*>).orEmpty().isNotEmpty()) "Sound was playing${to.firstOrNull()?.let { " through $it" } ?: ""}" else null,
            to.takeIf { it.isNotEmpty() }?.let { "Connected: ${it.joinToString(", ")}" } ?: "Nothing connected to listen with",
            if (volume != null && most != null) "Volume $volume of $most" else null, RINGS[(o["ringer"] as? Number)?.toInt()],
        )
    }

    fun outputs(o: Map<String, Any?>): List<String> = (o["to"] as? List<*>).orEmpty().map { it.toString() }.map { one ->
        val name = one.substringAfter(':', "").trim()
        // The phone's own name stands where a plug has none.
        val kind = OUTPUTS[one.substringBefore(':').toIntOrNull()]
        if (kind != null && one.substringBefore(':').toIntOrNull() in PLUGS || name.isEmpty()) kind ?: "a device" else name
    }.distinct()

    /** For how long the screen was lit, and the step of light in which half of that time was over. */
    private fun lit(o: Map<String, Any?>): Worded? {
        val seconds = (o["seconds"] as? List<*>).orEmpty().map { (it as? Number)?.toLong() ?: 0 }
        val bounds = (o["bounds"] as? List<*>).orEmpty().map { (it as? Number)?.toDouble() ?: 0.0 }
        val all = seconds.sum()
        if (all <= 0) return null
        var so = 0L
        val middle = seconds.indexOfFirst { so += it; so * 2 >= all }
        fun lux(x: Double) = "${if (x < 10) short(x) else count(x.toLong())} lux"
        val half = bounds.getOrNull(middle + 1)?.let { "Half of that time it was darker than ${lux(it)} around it" } ?: bounds.getOrNull(middle)?.let { "Half of that time it was brighter than ${lux(it)} around it" }
        return Worded("The screen was lit for ${Checks.span(all * 1000)}", listOfNotNull(half, "Counted by Android, while its automatic brightness was on"))
    }

    fun network(o: Map<String, Any?>): String = when (o["over"]) {
        "wifi" -> (o["wifi"] as? String)?.let { "On the Wi-Fi $it" } ?: "On Wi-Fi"
        "mobile" -> "On mobile data"
        "none" -> "Without a connection"
        "vpn" -> "On a VPN"
        "cable" -> "On a cable"
        else -> "On another connection"
    }

    fun settings(o: Map<String, Any?>): List<String> = listOfNotNull(
        (o["do_not_disturb"] as? Number)?.let { if (it.toInt() == 0) "Do not disturb is off" else "Do not disturb is on" },
        (o["dark"] as? Boolean)?.let { if (it) "Dark mode is on" else "Dark mode is off" },
        (o["flight_mode"] as? Number)?.let { if (it.toInt() == 0) "Flight mode is off" else "Flight mode is on" },
        (o["brightness"] as? Number)?.let { "Brightness ${(it.toDouble() * 100 / 255).roundToLong().coerceAtMost(100)}%" },
        (o["auto_brightness"] as? Number)?.let { if (it.toInt() == 0) "Brightness is set by hand" else "Brightness follows the light" },
        (o["font_scale"] as? Number)?.let { "Letters at ${(it.toDouble() * 100).roundToLong()}% of their size" },
        (o["screen_timeout_ms"] as? Number)?.let { "The screen goes off after ${Checks.span(it.toLong())}" },
        (o["language"] as? String)?.let { "Language $it" },
    )

    /** What a call was, by Android's number for its [type]. */
    fun call(type: Int?, who: String, seconds: Long): String = when {
        type == 3 -> "$who called, and you missed it"
        type == 4 -> "$who left a voice message"
        type == 5 -> "You declined a call from $who"
        type == 6 -> "A blocked call from $who"
        type == 2 && seconds == 0L -> "You called $who, and nobody answered"
        type == 2 -> "You called $who, ${Checks.span(seconds * 1000)}"
        else -> "$who called, ${Checks.span(seconds * 1000)}"
    }

    fun notice(o: Map<String, Any?>): String {
        val from = o["from"] as? String ?: o["chat"] as? String
        val name = (o["app"] as? String)?.let(app) ?: "an app"
        return when {
            o["own"] == true -> "You wrote${(o["chat"] as? String)?.let { " to $it" } ?: ""}"
            o["kind"] == "msg" && from != null -> "A message from $from"
            o["kind"] == "email" -> if (from == null) "A mail" else "A mail from $from"
            o["kind"] == "missed_call" -> if (from == null) "A missed call" else "A missed call from $from"
            o["kind"] == "call" -> if (from == null) "A call" else "A call with $from"
            o["kind"] == "voicemail" -> if (from == null) "A voice message" else "A voice message from $from"
            from != null -> "$name, about $from"
            else -> "A notification from $name"
        }
    }

    fun piece(o: Map<String, Any?>): String? {
        val by = (o["by"] as? String)?.takeIf { it.isNotBlank() }
        return (o["title"] as? String)?.takeIf { it.isNotBlank() }?.let { if (by == null) it else "$it, by $by" } ?: by
    }

    private fun plan(o: Map<String, Any?>, t0: Long): List<String> = listOfNotNull(
        when {
            o["gone"] == true -> "It is no longer in the calendar"
            (o["status"] as? Number)?.toInt() == 2 -> "It was called off"
            (o["answer"] as? Number)?.toInt() == 2 -> "You declined it"
            else -> null
        },
        if (o["all_day"] == true) "All day" else (o["end"] as? Number)?.toLong()?.takeIf { it > t0 }?.let { Checks.span(it - t0) },
        (o["place"] as? String)?.takeIf { it.isNotBlank() }?.let { "At $it" }, (o["calendar"] as? String)?.let { "From the calendar $it" },
    )

    // The body

    private fun body(e: Entry, o: Map<String, Any?>): Worded {
        fun number(name: String) = (o[name] as? Number)?.toDouble()
        val kind = e.stream.removePrefix(Streams.HEALTH)
        val by = (o["device"] as? String)?.let { "From $it" } ?: (o["app"] as? String)?.let { "From ${app(it)}" }
        val long = Checks.span(e.t1 - e.t0)
        fun one(title: String, value: Double?, unit: String, decimals: Int = 0) = Worded(if (value == null) title else "$title ${fixed(value, decimals)}$unit", listOfNotNull(by))
        val samples = (o["samples"] as? List<*>).orEmpty().mapNotNull { ((it as? List<*>)?.getOrNull(1) as? Number)?.toDouble() }
        fun many(title: String, unit: String, decimals: Int = 0) = Worded(if (samples.isEmpty()) title else "$title ${between(samples.min(), samples.max(), unit, decimals)}", listOfNotNull(if (samples.size > 1) "${samples.size} readings in $long" else null, by))
        return when (kind) {
            "sleep" -> Worded("Asleep, $long", listOfNotNull(o["title"] as? String) + stages(o["stages"] as? List<*>) + listOfNotNull(by))
            "heart_rate" -> many("Pulse", "")
            "resting_heart_rate" -> one("Resting pulse", number("bpm"), "")
            "heart_rate_variability" -> one("Heart rate variability", number("rmssd_ms"), " ms")
            "oxygen_saturation" -> one("Blood oxygen", number("percent"), "%")
            "respiratory_rate" -> one("Breathing,", number("per_minute"), " breaths a minute", 1)
            "skin_temperature" -> many("Skin temperature against usual,", "°C", 1)
            "body_temperature", "basal_body_temperature" -> one("Body temperature", number("c"), " °C", 1)
            "blood_pressure" -> Worded("Blood pressure ${number("systolic_mmhg")?.let { fixed(it, 0) }} over ${number("diastolic_mmhg")?.let { fixed(it, 0) }}", listOfNotNull(by))
            "blood_glucose" -> one("Blood sugar", number("mmol_l"), " mmol/l", 1)
            "steps" -> Worded("${number("count")?.let { count(it.roundToLong()) } ?: "Some"} steps", listOfNotNull("In $long", by))
            "distance", "elevation" -> one(if (kind == "distance") "Distance" else "Climbed", number("m"), " m")
            "floors" -> one("Floors climbed:", number("count"), "")
            "active_calories", "total_calories" -> one(if (kind == "active_calories") "Used by moving:" else "Used in all:", number("kcal"), " kcal")
            "exercise" -> Worded((o["title"] as? String)?.takeIf { it.isNotBlank() } ?: WORKOUTS[number("type")?.toInt()] ?: "Workout", listOfNotNull(long, (o["notes"] as? String)?.takeIf { it.isNotBlank() }, by))
            "speed" -> many("Speed", " m/s", 1)
            "power" -> many("Power", " W")
            "steps_cadence", "cycling_cadence" -> many("Rhythm", " a minute")
            "vo2max" -> one("Fitness (VO2 max)", number("ml_kg_min"), "", 1)
            "weight" -> one("Weight", number("kg"), " kg", 1)
            "height" -> one("Height", number("m"), " m", 2)
            "body_fat" -> one("Body fat", number("percent"), "%", 1)
            "lean_mass", "bone_mass", "body_water" -> one(Streams.describe(e.stream).title, number("kg"), " kg", 1)
            "hydration" -> one("Drank", number("ml"), " ml")
            "nutrition" -> Worded("Ate ${o["name"] ?: "something"}", listOfNotNull(number("kcal")?.let { "${fixed(it, 0)} kcal" }, by))
            else -> Worded(Streams.describe(e.stream).title, others(o - HANDLING) + listOfNotNull(by))
        }
    }

    /** How a night went, stage by stage. Those numbers are Android's. */
    private fun stages(all: List<*>?): List<String> {
        val by = LinkedHashMap<String, Long>()
        for (row in all.orEmpty()) {
            val (from, to, stage) = (row as? List<*>)?.map { (it as? Number)?.toLong() }?.takeIf { it.size >= 3 } ?: continue
            if (from != null && to != null && stage != null) by.merge(STAGES[stage.toInt()] ?: continue, to - from, Long::plus)
        }
        return STAGES.values.distinct().mapNotNull { name -> by[name]?.let { "$name: ${Checks.span(it)}" } }
    }

    private fun samsung(e: Entry, o: Map<String, Any?>): Worded {
        val all = (o["columns"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}".substringAfterLast('.') to "${it.value}" }
        val title = Streams.describe(e.stream).title
        val main = MAIN.firstNotNullOfOrNull { name -> all[name]?.toDoubleOrNull()?.let { name to it } }
        val rest = all.filterKeys { it !in SAMSUNGS }.filterValues { !it.endsWith(".json") && it.length < 80 }.map { (name, value) -> "${words(name).replaceFirstChar { it.uppercase() }}: $value" }
        return Worded(if (main == null) title else "$title ${short(main.second)}", rest + "From Samsung Health's export")
    }

    /** The number that a row of Samsung's is about, if it is one of those. */
    fun main(o: Map<String, Any?>): Double? = (o["columns"] as? Map<*, *>)?.entries?.associate { "${it.key}".substringAfterLast('.') to "${it.value}" }?.let { all -> MAIN.firstNotNullOfOrNull { all[it]?.toDoubleOrNull() } }

    // What was entered

    private fun guna(e: Entry, o: Map<String, Any?>): Worded {
        val kind = GUNA[e.stream.removePrefix(Streams.GUNA)] ?: words(e.stream.removePrefix(Streams.GUNA)).replaceFirstChar { it.uppercase() }
        @Suppress("UNCHECKED_CAST")
        val payload = (o["payload"] as? Map<String, Any?>).orEmpty()
        // A thing by its name comes first: what was eaten, or what a note says.
        val named = NAMED.firstOrNull { payload[it] != null }
        val lines = payload.filterKeys { it != named && !it.endsWith("_keys") && !it.endsWith("_id") }.mapNotNull { (name, value) -> value(value)?.let { "${words(name).replaceFirstChar { c -> c.uppercase() }}: $it" } }
        val title = named?.let { value(payload[it]) }?.let { "$kind: $it" } ?: kind
        return Worded(
            if (o["withdrawn"] == true) "$title (taken back)" else title,
            lines + listOfNotNull(PRECISE[o["precision"]], (o["logged"] as? Number)?.toLong()?.takeIf { it - e.t0 > 60 * 60_000L }?.let { "Written down later" }, (o["version"] as? Number)?.toInt()?.takeIf { it > 1 }?.let { "Changed since you first wrote it" }, "You entered this in Guna"),
        )
    }

    // In words

    private fun others(o: Map<String, Any?>): List<String> = o.mapNotNull { (name, value) -> value(value)?.let { "${words(name).replaceFirstChar { c -> c.uppercase() }}: $it" } }

    private fun value(value: Any?): String? = when (value) {
        null -> null
        is Boolean -> if (value) "yes" else "no"
        is Number -> short(value.toDouble())
        is List<*> -> value.mapNotNull(::value).joinToString(", ").ifEmpty { null }
        is Map<*, *> -> value.entries.mapNotNull { (k, v) -> value(v)?.let { "${words("$k")} $it" } }.joinToString(", ").ifEmpty { null }
        else -> "$value".let { if (KEY.matches(it)) words(it) else it }.ifBlank { null }
    }

    companion object {
        private const val CLOSE = 3.0

        /** What a `span` of Android's totals comes to. */
        private val PERIODS = mapOf("day" to "1 day", "week" to "7 days", "month" to "30 days", "year" to "365 days")
        private val KEY = Regex("[a-z]+(_[a-z0-9]+)+")

        /** The name of a country, by the two letters for it. */
        fun country(code: String): String = Locale("", code).getDisplayCountry(Locale.ENGLISH).ifEmpty { code }.let { if (THE.containsMatchIn(it)) "the $it" else it }
        private val THE = Regex("^(United |Netherlands|Philippines|Bahamas|Maldives|Seychelles|Comoros|Gambia|Dominican Rep|Central African)|Islands$")

        fun words(name: String) = name.replace('_', ' ')

        /** What Android said about an end, to go on a sentence. */
        fun told(why: String) = why.replaceFirstChar { it.lowercase() }

        fun count(n: Long): String = String.format(Locale.getDefault(), "%,d", n)
        fun times(n: Int) = if (n == 1) "once" else if (n == 2) "twice" else "$n times"
        private fun fixed(x: Double, decimals: Int) = String.format(Locale.ROOT, "%.${decimals}f", x).let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }
        private fun short(x: Double) = fixed(x, if (abs(x) >= 100) 0 else if (abs(x) >= 10) 1 else 2)
        private fun between(low: Double, high: Double, unit: String, decimals: Int = 0): String {
            val (a, b) = fixed(low, decimals) to fixed(high, decimals)
            val gap = if (unit.isEmpty() || unit == "%" || unit.startsWith(" ")) unit else " $unit"
            return if (a == b) "$a$gap" else "$a to $b$gap"
        }

        /** The place in the name of a time zone, without its continent. */
        private fun place(zone: String?) = zone?.substringAfterLast('/')?.replace('_', ' ') ?: "unknown"

        /** "Chat, Maps and two others": the first [most] of [names], and how many more there are. */
        fun some(names: List<String>, most: Int = 2): String {
            if (names.size <= most + 1) return if (names.size < 2) names.joinToString() else "${names.dropLast(1).joinToString(", ")} and ${names.last()}"
            val more = names.size - most
            return "${names.take(most).joinToString(", ")} and ${few(more)} others"
        }

        /** Small numbers as words. */
        fun few(n: Int) = listOf("no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve").getOrNull(n) ?: "$n"

        private val STAGES = linkedMapOf(4 to "Light sleep", 5 to "Deep sleep", 6 to "Dreaming (REM)", 2 to "Asleep", 1 to "Awake", 7 to "Awake", 3 to "Out of bed")
        private val HEAT = mapOf(0 to "The phone cooled down", 1 to "The phone got warm", 2 to "The phone got warm", 3 to "The phone got hot", 4 to "The phone got very hot", 5 to "The phone got very hot", 6 to "The phone got too hot")
        private val RINGS = mapOf(0 to "Silent", 1 to "Vibrates only", 2 to "Rings aloud")
        private val PLUGS = setOf(3, 4, 5, 6, 11, 12, 22)
        private val OUTPUTS = mapOf(
            3 to "a headset with a cable", 4 to "headphones with a cable", 5 to "a cable", 6 to "a cable", 7 to "a Bluetooth headset", 8 to "a Bluetooth device", 9 to "a screen or television", 11 to "a USB device", 12 to "a USB accessory",
            13 to "a dock", 22 to "a USB headset", 23 to "a hearing aid", 26 to "a Bluetooth headset", 27 to "a Bluetooth speaker",
        )
        private val GONE = mapOf("opened" to "was opened", "dismissed" to "was dismissed", "cleared" to "was cleared with the others", "app" to "was taken away by the app", "group" to "went with its group", "snoozed" to "was put off", "timeout" to "ran out")
        private val PLAYS = mapOf("playing" to "Playing", "paused" to "Paused", "stopped" to "Stopped")
        private val STATES = mapOf("working" to "being recorded", "waiting" to "waiting for you to allow it", "missing" to "not on this phone", "off" to "switched off", "failing" to "not working at the moment", "idle" to "paused")
        private val HANDLING = setOf("app", "device", "how", "modified")

        /** The numbers that Samsung's rows are about, the most telling first. */
        private val MAIN = listOf("score", "spo2", "vitality_score", "sleep_score", "heart_rate", "average", "weight", "vo2_max", "count")
        private val SAMSUNGS = setOf("datauuid", "deviceuuid", "pkg_name", "create_time", "update_time", "create_sh_ver", "modify_sh_ver", "time_offset", "client_data_id", "client_data_ver", "start_time", "end_time", "day_time", "custom", "binning_data", "binning")

        /** Health Connect's numbers for the commonest kinds. */
        val WORKOUTS = mapOf(8 to "Cycling", 9 to "Indoor cycling", 37 to "Hike", 56 to "Run", 57 to "Run on a treadmill", 70 to "Strength training", 73 to "Swim", 74 to "Swim", 79 to "Walk", 83 to "Yoga")

        /** Guna's kinds, where the stored name isn't what somebody would say. */
        private val GUNA = mapOf(
            "mood_moment" to "Mood", "phase_rating" to "Phase of the day", "food_after" to "After a meal", "medicine_dose" to "A medicine", "measure_log" to "A measure", "ac_fan" to "Air conditioning or fan",
            "season_mark" to "A season began", "effect_check" to "How strongly it works", "hunch" to "A hunch", "hunch_outcome" to "How a hunch turned out", "note" to "Note", "stay" to "Away",
        )
        private val NAMED = listOf("items", "text", "substance", "type")
        private val PRECISE = mapOf("within_30min" to "Within half an hour of that", "part_of_day" to "Sometime in that part of the day", "day_span" to "Over whole days")
    }
}
