package app.aniki.core

/** So many digits at the end are the same however a number is written. */
private const val TAIL = 5

private fun tail(number: String): String = number.filter { it.isDigit() }.takeLast(TAIL)

/** Whether [text] can be somebody's number. A short one, of a service, is compared as it stands. */
private fun isNumber(text: String): Boolean = text.none { it.isLetter() } && text.count { it.isDigit() } >= TAIL

/**
 * Somebody as the phone's contacts have them: a name, and the numbers that are theirs alone. Whether two numbers are the
 * same is for Android to say, which knows how each country writes them, so that comes in as `same`. Numbers that stand
 * under another name as well are [shared].
 */
data class Contact(val name: String, val numbers: List<String>, val shared: List<String> = emptyList()) {
    companion object {
        /** [rows] hold a name and a number each. A number that stands under two names may be a shared line. It says nothing about who is who, so nobody gets it. */
        fun of(rows: List<Pair<String, String>>, same: (String, String) -> Boolean): List<Contact> {
            val by = rows.groupBy { tail(it.second) }
            fun shared(name: String, number: String) = by.getValue(tail(number)).any { (other, its) -> other != name && (its == number || same(its, number)) }
            return rows.groupBy({ it.first }, { it.second }).map { (name, all) ->
                val each = ArrayList<String>()
                for (number in all) if (each.none { it == number || same(it, number) }) each += number
                val (both, own) = each.sorted().partition { shared(name, it) }
                Contact(name, own, both)
            }
        }

        /** Those of [all] who are known by name or number already. */
        fun met(all: List<Contact>, names: Set<String>, numbers: Collection<String>, same: (String, String) -> Boolean): List<Contact> {
            val by = numbers.filter(::isNumber).groupBy(::tail)
            return all.filter { c -> c.name in names || c.numbers.any { n -> by[tail(n)].orEmpty().any { it == n || same(it, n) } } }
        }

        /** What is new among [now], or has changed since it was [kept]. One without a number of their own ties nothing, and counts only if there was one before. Of what is shared, only that is told which was theirs alone. */
        fun news(now: List<Contact>, kept: Collection<Contact>): List<Contact> {
            val before = kept.associate { it.name to it.numbers }
            return now.filter { it.numbers != before[it.name].orEmpty() }.map { c -> c.copy(shared = c.shared.filter { it in before[c.name].orEmpty() }) }
        }

        /**
         * [who] without the numbers that are no longer theirs: those that a name in [who] had and has no more, and that are
         * somebody else's now, or shared with them. Whoever is known by nothing but a number keeps it.
         */
        private fun still(who: Set<String>, contacts: Collection<Contact>, same: (String, String) -> Boolean): List<String> {
            val (theirs, others) = contacts.partition { it.name in who }
            fun List<String>.has(number: String) = any { it == number || same(it, number) }
            return who.filterNot { n -> isNumber(n) && theirs.isNotEmpty() && theirs.none { it.numbers.has(n) } && (theirs.any { it.shared.has(n) } || others.any { it.numbers.has(n) }) }
        }

        /** All names and numbers by which somebody in [who] goes, as [contacts] tie them, each as it was seen last. */
        fun alike(who: Set<String>, contacts: Collection<Contact>, same: (String, String) -> Boolean): Set<String> {
            val out = LinkedHashSet(still(who, contacts, same))
            var rest = contacts.toList()
            do {
                val gone = LeftOut(out, same)
                val (more, others) = rest.partition { c -> c.name in out || c.numbers.any { it in gone } }
                for (c in more) out += listOf(c.name) + c.numbers
                rest = others
            } while (more.isNotEmpty())
            return out
        }

        /**
         * The numbers that the names in [who] had at any time, as [seen] has them, the oldest first. One that somebody else
         * had later, or had as well, is no longer theirs alone, and isn't among them.
         */
        fun former(who: Set<String>, seen: List<Contact>, same: (String, String) -> Boolean): Set<String> {
            val out = LinkedHashMap<String, Unit>()
            for (c in seen) {
                val lost = if (c.name in who) c.shared else c.numbers
                out.keys.removeAll { old -> lost.any { it == old || same(it, old) } }
                if (c.name in who) for (number in c.numbers) out[number] = Unit
            }
            return out.keys
        }
    }
}

/** The people that the owner has left out, by the names and numbers they go by. A number counts however it is written. */
class LeftOut(private val who: Set<String>, private val same: (String, String) -> Boolean) {
    private val numbers = who.filter(::isNumber).groupBy(::tail)

    operator fun contains(name: String?): Boolean =
        name != null && (name in who || isNumber(name) && numbers[tail(name)].orEmpty().any { same(it, name) })
}
