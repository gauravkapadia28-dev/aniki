package app.aniki.engine

import app.aniki.core.Json

/**
 * Every idea of the plan, each once, as `register/ideas.json` lists it (E37). An idea is either in the register file of
 * a task, part of another idea, left out, open, in another build, waiting for days or a source, or not built yet.
 */
object Ideas {
    /** Parts of build 6 that are finished. No idea of one of them may still be `later`. */
    val finishedParts: Set<String> = emptySet()

    /** The builds before this one, whose ideas are already in the app. */
    private val BUILT = setOf("5b", "5c")

    val entries: List<Map<String, Any?>> by lazy {
        val text = Ideas::class.java.getResourceAsStream("/register/ideas.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("register/ideas.json is missing")
        val list = Json.fields(text)["ideas"] as? List<*> ?: error("register/ideas.json has no list of ideas")
        list.map { row -> @Suppress("UNCHECKED_CAST") (row as? Map<String, Any?>) ?: error("an idea can't be read") }
    }

    private val all: Map<String, Map<String, Any?>> by lazy {
        entries.associate { entry ->
            val id = entry["id"] as? String ?: error("an idea has no id")
            id to entry
        }
    }

    val ids: Set<String> get() = all.keys

    fun entry(id: String): Map<String, Any?> = all[id] ?: error("there is no idea $id")

    /** What is known of [id]: `runs`, `waits`, `lacks`, `with`, `out`, `open` or `later`. */
    fun state(id: String): String = state(id, Register.own)

    internal fun state(id: String, register: Register): String {
        val entry = entry(id)
        return when {
            entry["with"] != null -> "with"
            entry["out"] == true -> "out"
            entry["open"] == true -> "open"
            entry["waits"] == true -> "waits"
            entry["lacks"] == true -> "lacks"
            entry["build"] != null -> if ("${entry["build"]}" in BUILT) "runs" else "later"
            entry["in"] != null -> if (namedBy(id, register)) "runs" else "later"
            else -> error("idea $id says nothing of its state")
        }
    }

    private fun namedBy(id: String, register: Register): Boolean = listOf(
        register.measures.map { it.idea }, register.methods.map { it.idea }, register.questions.map { it.idea },
        register.cases.map { it.idea }, register.tools.map { it.idea },
    ).any { some -> some.any { text -> text?.split(' ')?.contains(id) == true } }
}
