package app.aniki.core

/** Signs that another app objects to what Aniki does. A sign is not a proof. */
object Objection {
    fun objects(text: String, letters: Int, buttons: Int, since: Long, words: List<String>): Boolean =
        since <= 15_000L && letters <= 600 && buttons >= 1 && words.any { it in text }

    fun wentToSettings(appFront: Long, settingsFront: Long): Boolean {
        val gap = settingsFront - appFront
        return 0L <= gap && gap <= 60_000L
    }

    /** [visits] holds the beginning and length in milliseconds of the last times the app was in front, in order. */
    fun closesItself(visits: List<Pair<Long, Long>>): Boolean {
        val last = visits.takeLast(3)
        return last.size == 3 &&
            last.last().first - last.first().first <= 120_000L &&
            last.all { (_, length) -> length < 3_000L }
    }
}
