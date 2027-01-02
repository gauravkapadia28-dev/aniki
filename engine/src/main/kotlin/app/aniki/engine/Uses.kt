package app.aniki.engine

import app.aniki.core.Streams

/** Something in the register that rests on a stream. [standing] is how it stands with a method, and null for everything else, and for a method that hasn't had its turn yet. */
class Use(val sort: Sort, val id: String, val title: String, val standing: Standing? = null) {
    enum class Sort { NUMBER, METHOD, QUESTION, CASE, TOOL }
}

/** What becomes of each stream (E37, T8): the numbers that read it, and whatever is made of these. */
class Uses(private val register: Register, private val results: Map<String, Result> = emptyMap()) {
    private val reached = HashMap<String, Set<String>>()
    private val measures = register.worked.associateBy { it.id }

    /** Everything that rests on [stream]: numbers first, then methods, questions, cases and tools. */
    fun of(stream: String): List<Use> =
        register.worked.filter { stream in measure(it.id) }.map { Use(Use.Sort.NUMBER, it.id, it.title) } +
            register.methods.filter { m -> m.reads.flatten().any { stream in measure(it) } || reads(m.of, stream) }.map { Use(Use.Sort.METHOD, it.id, it.title, results[it.id]?.standing) } +
            register.questions.filter { stream in measure(it.x) || stream in measure(it.y) }.map { Use(Use.Sort.QUESTION, "${it.x}>${it.y}>${it.lag}", "${title(it.x)}, ${title(it.y)}") }.distinctBy { it.id } +
            register.cases.filter { stream in measure(it.measure) || reads(it.of, stream) }.map { Use(Use.Sort.CASE, it.id, it.title) } +
            register.tools.filter { reads(it.of, stream) }.map { Use(Use.Sort.TOOL, it.id, it.title) }

    /** Those of all [streams] that nothing uses, and that have no reason to be recorded all the same. */
    fun without(streams: List<String> = Streams.all.map { it.name }): List<String> = streams.filter { reason(it) == null && of(it).isEmpty() }

    private fun title(measure: String) = measures[measure]?.title ?: measure
    private fun reads(of: List<String>, stream: String) = of.any { stream in reach(it) }

    private fun measure(id: String): Set<String> = reach("figures:$id")

    /** The streams below something that an entry reads, by the name that it has there. A plain name is that of a measure. */
    private fun reach(one: String): Set<String> = reached[one] ?: run {
        // One that goes round in a circle is refused by the register, yet nothing may hang here either.
        reached[one] = emptySet()
        val name = one.substringAfter(':')
        when (one.substringBefore(':', "figures")) {
            "figures" -> measures[name]?.ways.orEmpty().flatMapTo(LinkedHashSet()) { way ->
                way.reads + way.of.flatMap(::reach) + way.working?.streams.orEmpty().filter { it.startsWith(Gathers.ROWS) }.flatMap(::reach)
            }
            "rows" -> register.listed(name)?.flatMapTo(LinkedHashSet(), ::reach) ?: register.gathers.reach(name).streams
            "hours" -> Hours.STREAMS.getValue(name)
            "texts" -> Rows.written(name).toSet()
            // Whoever names spells, or the rest of what is known, names what it reads as well.
            else -> emptySet()
        }.also { reached[one] = it }
    }

    companion object {
        /** Why something is recorded that no calculation reads, or null. */
        fun reason(stream: String): String? = when {
            stream.startsWith("recorder.") || stream in RECORDER -> "for the recorder itself"
            stream.startsWith("made.") -> "what Aniki wrote down itself"
            stream.startsWith("said.") -> "your own word, which Aniki goes by"
            else -> null
        }

        private val RECORDER = setOf("phone.device", "phone.sensors", "phone.capacity")
    }
}
