package app.aniki.engine.find

import app.aniki.core.Json
import app.aniki.engine.Register

/** A link that was suspected before anybody looked at the days (E12). */
class Question(val x: String, val y: String, val lag: Int, val sign: Int, val origin: String)

/** The links that are asked of every set of days. */
object Asked {
    private val FIELDS = setOf("x", "y", "lag", "sign", "origin")

    fun of(text: String, register: Register): List<Question> {
        val all = Json.fields(text)
        require((all.keys - "questions").isEmpty()) { "nobody knows what \"${(all.keys - "questions").first()}\" is" }
        val entries = all["questions"] as? List<*> ?: throw IllegalArgumentException("\"questions\" is no list")
        val seen = HashSet<Pair<String, String>>()
        return entries.mapIndexed { i, raw ->
            val entry = raw as? Map<*, *> ?: throw IllegalArgumentException("question ${i + 1} is no object")
            val label = "question ${i + 1} ($entry)"
            require(entry.keys.all { it in FIELDS }) { "$label has a word nobody knows" }
            fun text(name: String): String = entry[name] as? String ?: throw IllegalArgumentException("$label names no \"$name\"")
            fun whole(name: String): Int {
                val n = entry[name] as? Number ?: throw IllegalArgumentException("$label names no \"$name\"")
                require(n.toDouble() == n.toInt().toDouble()) { "$label: \"$name\" is no whole number" }
                return n.toInt()
            }
            val x = text("x")
            val y = text("y")
            val lag = whole("lag")
            val sign = whole("sign")
            val origin = text("origin")
            require(register.measure(x) != null) { "$label: nobody measures \"$x\"" }
            require(register.measure(y) != null) { "$label: nobody measures \"$y\"" }
            require(x != y) { "$label: x and y are both \"$x\"" }
            require(lag in 0..LAGS) { "$label: lag $lag is not 0 to $LAGS" }
            require(sign == 1 || sign == -1) { "$label: sign $sign is not 1 or -1" }
            require(origin.isNotBlank()) { "$label: its origin is empty" }
            val pair = if (x < y) x to y else y to x
            require(seen.add(pair)) { "$label: this pair comes twice" }
            Question(x, y, lag, sign, origin)
        }
    }

    /** The questions that come with the app. */
    val own: List<Question> by lazy {
        val text = Asked::class.java.getResourceAsStream("/register/questions.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("the app has no questions")
        of(text, Register.own)
    }
}
