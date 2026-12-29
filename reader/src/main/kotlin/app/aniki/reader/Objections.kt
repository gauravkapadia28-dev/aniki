package app.aniki.reader

import android.content.SharedPreferences
import app.aniki.core.Objection
import java.util.Locale

/** What stands on the screen while an app objects. */
interface Notice {
    fun show(app: String)
    fun hide()
}

object NoNotice : Notice {
    override fun show(app: String) = Unit
    override fun hide() = Unit
}

/** What an app in front is, as far as signs go. */
enum class Role {
    APP,
    SETTINGS,
    HOME,

    /** Left out or never read. Nothing is noted about it. */
    APART,
}

/** [sign] is "text", "settings" or "closes". */
data class Sign(val app: String, val sign: String)

/**
 * Notices that an app objects. It knows no accessibility service and no clock: what happens and when comes in from
 * outside, and the signs go back to the caller. What the owner said holds through restarts, the rest is forgotten.
 */
class Objections(private val store: SharedPreferences, @Volatile var notice: Notice = NoNotice) {
    /** One time in front. [from]: the app that the settings were opened out of, until that is judged. */
    private class Stint(val app: String, val role: Role, val up: Long, var from: Stint?) {
        var spoke = false
    }

    private var stint: Stint? = null

    /** The app that the notice stands for, and since when another one has been in front. */
    private var shown: String? = null
    private var gone: Long? = null

    /** When each app was last in front and for how long, the app that was in front longest ago first. */
    private val visits = LinkedHashMap<String, List<Pair<Long, Long>>>(16, 0.75f, true)

    /** Aniki's list. What the reader added itself goes once Aniki has it. */
    var listed: Set<String> = emptySet()
        @Synchronized set(apps) {
            field = apps
            val own = added()
            if (own.any { it in apps }) store.edit().putStringSet(ADDED, own - apps).apply()
        }

    private fun added(): Set<String> = store.getStringSet(ADDED, emptySet()).orEmpty()

    @Synchronized
    fun add(app: String) {
        if (app !in listed) store.edit().putStringSet(ADDED, added() + app).apply()
    }

    /** Nothing is shown for [app] for a day from [at], by the wall clock, which goes on through a restart. */
    @Synchronized
    fun notNow(app: String, at: Long) {
        store.edit().putLong(NOT_NOW + app, at).apply()
        if (app == shown) unshown()
        notice.hide()
    }

    private fun show(app: String, at: At) {
        val since = at.wall - store.getLong(NOT_NOW + app, Long.MIN_VALUE / 2)
        if (since in 0 until DAY) return
        notice.show(app)
        shown = app
        gone = if (stint?.app == app) null else at.up
    }

    private fun unshown() {
        shown = null
        gone = null
    }

    /** When the notice is to go by the time alone, or null. */
    @Synchronized
    fun due(): Long? = gone?.let { it + MINUTE }

    @Synchronized
    fun tick(up: Long) {
        if (due().let { it == null || up < it }) return
        unshown()
        notice.hide()
    }

    /**
     * [app] is in front. It may be said again and again. [title] is the name Android gives its window, [page] the name
     * of Android's accessibility page. That title tells the page without anything that stands in the window, so it
     * works also where the settings aren't read, and it is in the language of the phone like [page].
     */
    @Synchronized
    fun front(app: String, role: Role, title: String?, page: String?, at: At): List<Sign> {
        val signs = mutableListOf<Sign>()
        val before = stint
        if (before?.app != app) {
            if (before != null && before.role == Role.APP) left(before, at, signs)
            stint = Stint(app, role, at.up, before?.takeIf { role == Role.SETTINGS && it.role == Role.APP })
            if (app in listed || app in added()) show(app, at)
            if (app == shown) gone = null else if (shown != null && gone == null) gone = at.up
        }
        val now = stint!!
        val from = now.from ?: return signs
        // Later than this, the owner may have found the page inside the settings.
        if (at.up - now.up > SOON) {
            now.from = null
        } else if (page != null && title?.trim()?.lowercase(Locale.ROOT) == page) {
            now.from = null
            if (Objection.wentToSettings(from.up, now.up)) {
                signs += Sign(from.app, "settings")
                show(from.app, at)
            }
        }
        return signs
    }

    private fun left(stint: Stint, at: At, signs: MutableList<Sign>) {
        val last = (visits[stint.app].orEmpty() + (stint.up to at.up - stint.up)).takeLast(3)
        visits[stint.app] = last
        if (visits.size > MANY) visits.remove(visits.keys.first())
        if (!Objection.closesItself(last)) return
        signs += Sign(stint.app, "closes")
        show(stint.app, at)
    }

    /** A window of [app] was read. [words] and what is compared with them are in small letters. */
    @Synchronized
    fun read(app: String, lines: List<String>, letters: Int, buttons: Int, title: String?, words: List<String>, at: At): List<Sign> {
        val now = stint ?: return emptyList()
        // Without a line the app hides its text, which games and videos do as well.
        if (now.app != app || now.role != Role.APP || now.spoke || lines.isEmpty()) return emptyList()
        val text = (listOfNotNull(title) + lines).joinToString("\n").lowercase(Locale.ROOT)
        if (!Objection.objects(text, letters, buttons, at.up - now.up, words)) return emptyList()
        now.spoke = true
        show(app, at)
        return listOf(Sign(app, "text"))
    }

    /** The screen went dark. What was in front didn't close by itself, so this time isn't counted. */
    @Synchronized
    fun dark() {
        stint = null
        gone = null
    }

    /** The pages aren't wanted any more. */
    @Synchronized
    fun stop() {
        forget()
        visits.clear()
        notice.hide()
    }

    /** What is in front, and what a notice stood for, is told anew from here on. */
    @Synchronized
    fun forget() {
        stint = null
        unshown()
    }

    private companion object {
        const val ADDED = "added"
        const val NOT_NOW = "not now "
        const val SOON = 2_000L
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * 60_000L
        const val MANY = 50
    }
}
