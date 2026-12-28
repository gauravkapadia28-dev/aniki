package app.aniki.engine

import app.aniki.core.Json
import app.aniki.core.Streams
import java.security.MessageDigest

/** What a published source says about others (E8). [people] is whom it looked at, and [stands] where in the source the [numbers] are. */
class Yardstick(val source: String, val people: String, val year: Int, val stands: String, val numbers: Map<String, Double>)

/** How far ahead a method looks (E29). */
enum class View { DAY, WEEK, NONE }

/**
 * A method, as its entry in the register has it. [reads] are measures; each of them can have others that stand in for it,
 * the best first. [days] is how many valid days it needs, [expects] what later days would have to show, and [origin] where
 * it comes from. [version] goes up when the same readings would give something else.
 */
class Method(
    val id: String, val chapter: String, val title: String, val question: String, val reads: List<List<String>>, val compute: String, val view: View, val with: Map<String, Any?>, val days: Int,
    val yardstick: Yardstick?, val expects: String, val origin: String, val version: Int,
    /** Changes with every change of the entry. */
    val print: String,
) {
    /** A number of its own, or [other] when the entry doesn't say. */
    fun number(name: String, other: Double): Double = (with[name] as? Number)?.toDouble() ?: other
}

/** An entry that can't be used, and why. The others go on without it. */
class Refused(val chapter: String, val id: String, val why: String) {
    override fun toString() = "$chapter, $id: $why"
}

/**
 * All measures and methods (E6). They stand in files, one for each chapter, so a method is added without a change to the
 * app. An entry that is not in order is refused: one that doesn't say what it expects could never be contradicted (E25),
 * and a yardstick without its source, its people and its year can't be checked (E8).
 */
class Register private constructor(
    val measures: List<Measure>, val methods: List<Method>, val old: List<Method>, val refused: List<Refused>, /** Changes with every change of a measure. */ val print: String,
) {
    private val byName = measures.associateBy { it.id }
    fun measure(id: String): Measure? = byName[id]
    fun method(id: String): Method? = methods.firstOrNull { it.id == id }

    /** An old version of a method, or the present one, by its id and version (E34). */
    fun method(id: String, version: Int): Method? = methods.firstOrNull { it.id == id && it.version == version } ?: old.firstOrNull { it.id == id && it.version == version }

    /** The streams that its measures rest on. */
    val streams: Set<String> = measures.flatMap { m -> m.ways.flatMap { it.reads } }.toSet()

    companion object {
        /** Each has a file of its name, and a chapter without one is empty. `common` holds measures that several of them read. */
        val CHAPTERS = linkedMapOf(
            "common" to "For all chapters", "sleep" to "Sleep and rhythm", "heart" to "Heart, breathing and strain", "illness" to "When something is coming", "body" to "Body and movement", "food" to "Food and weight",
            "places" to "Places and surroundings", "attention" to "Attention, work and money", "people" to "People and words", "mind" to "Mind, habits and senses", "averages" to "Against the averages",
        )

        /** The one that comes with the app. */
        val own: Register by lazy {
            of(
                CHAPTERS.keys.mapNotNull { name -> Register::class.java.getResourceAsStream("/register/$name.json")?.use { name to it.readBytes().toString(Charsets.UTF_8) } }.toMap(),
                old = oldFiles(),
            )
        }

        /** Every old version in `register/old`, by its file name. */
        private fun oldFiles(): Map<String, String> {
            // An app has no entry for a folder, so the way there goes by a file beside it.
            val url = Register::class.java.getResource("/register/common.json") ?: return emptyMap()
            val found = LinkedHashMap<String, String>()
            when (url.protocol) {
                "file" -> java.io.File(url.toURI()).resolveSibling("old").listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { it.name }?.forEach { found[it.name] = it.readText() }
                "jar" -> {
                    val jar = (url.openConnection() as java.net.JarURLConnection).jarFile
                    jar.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("register/old/") && !it.name.removePrefix("register/old/").contains('/') && it.name.endsWith(".json") }
                        .sortedBy { it.name }.forEach { entry -> found[entry.name.removePrefix("register/old/")] = jar.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) } }
                }
            }
            return found
        }

        /** Reads the files of some chapters and old versions whose file names are `<id>@<version>.json` (E34). [computes] are the computations that a method can ask for. */
        fun of(files: Map<String, String>, computes: Set<String> = Computations.all.keys, old: Map<String, String> = emptyMap()): Register {
            val refused = ArrayList<Refused>()
            val measures = LinkedHashMap<String, Measure>()
            val methods = LinkedHashMap<String, Method>()
            val prints = ArrayList<String>()
            val chapters = files.mapNotNull { (chapter, text) ->
                try {
                    val file = Fields(Json.fields(text))
                    Triple(chapter, file.objects("measures"), file.objects("methods")).also { file.done() }
                } catch (e: IllegalArgumentException) {
                    refused += Refused(chapter, "the whole file", e.message ?: "it can't be read")
                    null
                }
            }
            fun each(chapter: String, some: List<Map<String, Any?>>, read: (Fields) -> Unit) = some.forEach { entry ->
                val fields = Fields(entry)
                try {
                    read(fields)
                    fields.done()
                } catch (e: IllegalArgumentException) {
                    refused += Refused(chapter, "${entry["id"]}", e.message ?: "it can't be read")
                }
            }
            // First all measures, because a method can read those of another chapter.
            for ((chapter, some, _) in chapters) each(chapter, some) { f ->
                val measure = measure(f)
                f.done()
                require(measure.id !in measures) { "another measure has this name" }
                measures[measure.id] = measure
                prints += Json.write(f.all)
            }
            for ((chapter, _, some) in chapters) each(chapter, some) { f ->
                val method = method(chapter, f)
                f.done()
                require(method.id !in methods) { "another method has this name" }
                method.reads.flatten().firstOrNull { it !in measures }?.let { throw IllegalArgumentException("nobody measures \"$it\"") }
                require(method.compute in computes) { "nothing computes \"${method.compute}\"" }
                methods[method.id] = method
            }
            val oldMethods = LinkedHashMap<String, Method>()
            for ((fileName, text) in old.toSortedMap()) {
                val base = fileName.substringAfterLast('/')
                try {
                    val method = oldMethod(fileName, text, measures, computes)
                    require(methods.values.none { it.id == method.id && it.version == method.version } && oldMethods.values.none { it.id == method.id && it.version == method.version }) { "another method has this id and version" }
                    oldMethods["${method.id}@${method.version}"] = method
                } catch (e: IllegalArgumentException) {
                    val entry = runCatching { Json.fields(text) }.getOrNull()
                    refused += Refused((entry?.get("chapter") as? String) ?: "old", (entry?.get("id") as? String) ?: base.substringBefore('@'), e.message ?: "it can't be read")
                }
            }
            return Register(measures.values.toList(), methods.values.toList(), oldMethods.values.toList(), refused, print(prints.joinToString("\n")))
        }

        private fun oldMethod(fileName: String, text: String, measures: Map<String, Measure>, computes: Set<String>): Method {
            val base = fileName.substringAfterLast('/')
            require(base.endsWith(".json")) { "its file is not named with .json" }
            val all = Json.fields(text)
            val chapter = (all["chapter"] as? String)?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("it names no \"chapter\"")
            val f = Fields(all - "chapter")
            val method = method(chapter, f)
            f.done()
            val expected = "${method.id}@${method.version}.json"
            require(base == expected) { "the file is named $base, not $expected" }
            method.reads.flatten().firstOrNull { it !in measures }?.let { throw IllegalArgumentException("nobody measures \"$it\"") }
            require(method.compute in computes) { "nothing computes \"${method.compute}\"" }
            return method
        }

        private fun method(chapter: String, f: Fields): Method {
            val yardstick = f.fields("yardstick")?.let { y ->
                val year = y.number("year")
                Yardstick(
                    y.need("source"), y.need("people"), requireNotNull(year) { "its yardstick has no year" }.toInt(), y.need("stands"),
                    y.map("numbers").mapValues { (name, v) -> requireNotNull((v as? Number)?.toDouble()) { "\"$name\" of its yardstick is no number" } },
                ).also { y.done() }
            }
            val reads = f.list("reads").map { r -> if (r is List<*>) r.map { "$it" } else listOf("$r") }
            require(reads.isNotEmpty() && reads.none { it.isEmpty() }) { "it reads nothing" }
            val days = f.number("days")?.toInt()
            require(days != null && days >= 1) { "it doesn't say how many days it needs" }
            return Method(
                f.name(), chapter, f.need("title"), f.need("question"), reads, f.need("compute"), f.one<View>("view"), f.map("with"), days, yardstick, f.need("expects"), f.need("origin"), f.number("version")?.toInt() ?: 1, print(Json.write(f.all)),
            )
        }

        private fun measure(f: Fields): Measure {
            val least = f.number("least")?.toDouble() ?: 0.5
            val ways = f.objects("ways").map { entry -> Fields(entry).let { w -> way(w, least).also { w.done() } } }
            require(ways.isNotEmpty()) { "it has no way" }
            require(ways.map { it.id }.distinct().size == ways.size) { "two of its ways have the same name" }
            return Measure(f.name(), f.need("title"), f.need("unit"), ways, f.list("words").map { "$it" })
        }

        private fun way(f: Fields, least: Double): Way {
            val from = f.one<From>("from")
            val stream = f.text("stream")
            require((from == From.ENTRIES || from == From.SERIES) == (stream != null)) { "a way through ${from.name.lowercase()} ${if (stream == null) "names its stream" else "has no stream"}" }
            val field = f.text("field")
            if (from == From.SERIES) require(Streams.find(stream!!)?.columns?.any { it.name == field } == true) { "$stream has no column \"$field\"" }
            val share = f.number("least")?.toDouble() ?: least
            require(share > 0 && share <= 1) { "\"least\" is a share of the day, above 0 and up to 1" }
            val seen = f.list("seen").map { s ->
                if (s is String) when (s) {
                    "phone" -> Seen.Phone
                    "value" -> Seen.Value
                    else -> throw IllegalArgumentException("nobody can see by \"$s\"")
                } else Fields(@Suppress("UNCHECKED_CAST") (s as? Map<String, Any?> ?: throw IllegalArgumentException("\"seen\" can't be read"))).let { v ->
                    val source = v.text("source")
                    val entries = v.text("entries")
                    when {
                        source != null -> Seen.Source(source)
                        entries != null -> Seen.Entries(entries, requireNotNull(v.number("minutes")) { "\"seen\" by entries needs its minutes" }.toLong())
                        else -> Seen.Episodes(v.list("episodes").map { kind("$it") }.toSet().also { require(it.isNotEmpty()) { "\"seen\" can't be read" } })
                    }.also { v.done() }
                }
            }
            require(seen.isNotEmpty()) { "it doesn't say how much of the day it saw" }
            val kind = f.text("kind")?.let(::kind)
            val tie = f.text("tie")?.let { name -> requireNotNull(Tie.entries.firstOrNull { it.name.lowercase() == name }) { "\"$name\" is no tie" } }
            require((from == From.EPISODES) == (kind != null)) { "only a way through episodes has their kind" }
            require((from == From.TIES) == (tie != null)) { "only a way through ties says which" }
            return Way(
                f.name(), f.need("title"), from, f.one("take"), seen, share, stream, kind, tie, field, f.text("role")?.also { r -> require(Role.entries.any { it.name.lowercase() == r }) { "\"$r\" is no role of a place" } }, f.map("where").mapValues { "${it.value}" }, f.map("unless").mapValues { "${it.value}" }, f.oneOf<During>("during") ?: During.DAY,
                f.number("times")?.toDouble() ?: 1.0, f.number("none")?.toDouble(),
            )
        }

        private fun kind(name: String): Kind = requireNotNull(Kind.entries.firstOrNull { it.name.lowercase() == name }) { "\"$name\" is no kind of episode" }

        internal fun print(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    /** An object of a file. It notes what it was asked for, because a word that nobody asks for is a mistake in the entry. */
    private class Fields(val all: Map<String, Any?>) {
        val asked = HashSet<String>()

        private fun get(name: String): Any? {
            asked += name
            return all[name]
        }

        fun text(name: String): String? = get(name)?.let { it as? String ?: throw IllegalArgumentException("\"$name\" is no text") }
        fun need(name: String): String = requireNotNull(text(name)?.takeIf { it.isNotBlank() }) { "it names no \"$name\"" }
        fun name(): String = need("id").also { require(it.matches(NAME)) { "a name has small letters, digits and _ only" } }
        fun number(name: String): Number? = get(name)?.let { it as? Number ?: throw IllegalArgumentException("\"$name\" is no number") }
        fun list(name: String): List<Any?> = get(name)?.let { it as? List<Any?> ?: throw IllegalArgumentException("\"$name\" is no list") }.orEmpty()

        @Suppress("UNCHECKED_CAST")
        fun map(name: String): Map<String, Any?> = get(name)?.let { it as? Map<String, Any?> ?: throw IllegalArgumentException("\"$name\" can't be read") }.orEmpty()

        fun fields(name: String): Fields? = if (name in all) Fields(map(name)) else null.also { asked += name }

        @Suppress("UNCHECKED_CAST")
        fun objects(name: String): List<Map<String, Any?>> = list(name).map { it as? Map<String, Any?> ?: throw IllegalArgumentException("\"$name\" can't be read") }

        inline fun <reified E : Enum<E>> oneOf(name: String): E? = text(name)?.let { said -> requireNotNull(enumValues<E>().firstOrNull { it.name.lowercase() == said }) { "\"$said\" is nothing that \"$name\" can be" } }
        inline fun <reified E : Enum<E>> one(name: String): E = requireNotNull(oneOf<E>(name)) { "it names no \"$name\"" }

        fun done() = (all.keys - asked).let { rest -> require(rest.isEmpty()) { "nobody knows what \"${rest.first()}\" is" } }

        private companion object {
            val NAME = Regex("[a-z][a-z0-9_]*")
        }
    }
}
