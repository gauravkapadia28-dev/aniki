package app.aniki.engine

private const val HOUR = 3_600_000L

/** One time the screen was on. [used] when it was unlocked or an app was in front, and not only lit up. */
class Look(
    val from: Long, val to: Long, val used: Boolean, val apps: List<Pair<String, Long>>, val entries: Set<Long>,
    /** When it was unlocked, if that was heard. */ val unlocked: Long? = null,
    /** The apps one after another, each for as long as it stayed in front. */ val uses: List<Pair<String, Span>> = emptyList(),
) {
    val span get() = Span(from, to)
}

/**
 * When the phone was looked at. Two witnesses tell of it: Android's log of app use, which also covers the hours in which
 * the recorder was down, and the recorder's own ears. The first is taken where it is there, the second for the rest.
 */
class Looks(val all: List<Look>, val known: List<Span>) {
    companion object {
        private const val RESUMED = 1L
        private const val PAUSED = 2L
        private const val LIT = 15L
        private const val DARK = 16L
        private const val UNLOCKED = 18L

        /** No look lasts longer. One that seems to has lost its end. */
        private const val LONGEST = 6 * HOUR

        /** So long another thing can lie between two screens of one app. */
        private const val GLANCE = 1_000L

        fun of(book: Book, from: Long, to: Long): Looks {
            val log = book.read("phone.apps", from, to)
            val blank = book.blank("apps", from, to)
            val covered = log.map { Span(it.t0, it.t1) }.merged(14 * HOUR).without(blank)
            val looks = ArrayList<Look>()
            val hand = Hand(looks)
            for (page in log) {
                @Suppress("UNCHECKED_CAST")
                val names = page.said["names"] as List<String>
                for (row in page.rows("rows")) {
                    val t = page.t0 + (row[0] as Number).toLong()
                    hand.reach(t, blank)
                    when ((row[1] as Number).toLong()) {
                        LIT -> hand.lit(t, page.id)
                        DARK -> hand.dark(t, page.id)
                        UNLOCKED -> hand.unlocked(t, page.id)
                        RESUMED -> hand.front(names[(row[2] as Number).toInt()].substringBefore('/'), t, page.id)
                        PAUSED -> hand.back(t)
                    }
                }
            }
            hand.end()
            val silent = book.blank("screen", from, to)
            for (page in book.read("phone.screen", from, to)) {
                if (covered.any { page.t0 >= it.from && page.t0 <= it.to }) continue
                hand.reach(page.t0, silent)
                when (page.text("is")) {
                    "on" -> hand.lit(page.t0, page.id)
                    "off" -> hand.dark(page.t0, page.id)
                    "unlocked" -> hand.unlocked(page.t0, page.id)
                }
            }
            hand.end()
            return Looks(looks.sortedBy { it.from }, (covered + book.listening("screen", from, to)).merged(60_000))
        }

        private class Hand(private val out: MutableList<Look>) {
            private var since: Long? = null
            private var last = 0L
            private var used = false
            private var app: Pair<String, Long>? = null
            private var unlocked: Long? = null
            private var uses = ArrayList<Pair<String, Span>>()
            private var times = LinkedHashMap<String, Long>()
            private var entries = LinkedHashSet<Long>()

            /** What was going on when something erased began is known up to there and no further. */
            fun reach(t: Long, blank: List<Span>) {
                if (since != null) blank.firstOrNull { it.from >= last && it.from < t }?.let {
                    back(it.from)
                    end()
                }
            }

            fun lit(t: Long, id: Long) {
                if (since != null && t - last > LONGEST) end()
                if (since == null) since = t
                note(t, id)
            }

            fun unlocked(t: Long, id: Long) {
                if (since == null) since = t
                used = true
                unlocked = unlocked ?: t
                note(t, id)
            }

            fun front(name: String, t: Long, id: Long) {
                // An app that comes to the front while the screen is dark only shows up for a moment.
                if (since == null) return
                back(t)
                app = name to t
                used = true
                note(t, id)
            }

            fun back(t: Long) {
                app?.let { (name, from) ->
                    val before = uses.lastOrNull()
                    // An app goes from one of its screens to the next without anybody having left it.
                    if (t > from) if (before?.first == name && from - before.second.to < GLANCE) uses[uses.size - 1] = name to Span(before.second.from, t) else uses += name to Span(from, t)
                    if (t > from) times.merge(name, t - from, Long::plus)
                }
                app = null
                last = maxOf(last, t)
            }

            fun dark(t: Long, id: Long) {
                if (since == null) return
                back(t)
                note(t, id)
                end()
            }

            private fun note(t: Long, id: Long) {
                last = maxOf(last, t)
                entries += id
            }

            fun end() {
                val from = since
                if (from != null && last > from) out += Look(from, last, used, times.map { it.key to it.value }.sortedByDescending { it.second }, entries, unlocked, uses)
                since = null
                used = false
                app = null
                unlocked = null
                uses = ArrayList()
                times = LinkedHashMap()
                entries = LinkedHashSet()
            }
        }
    }
}
