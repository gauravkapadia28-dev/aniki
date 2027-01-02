package app.aniki.record.sources

import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import app.aniki.core.Contact
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.LeftOut
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Prefs
import app.aniki.record.Recording
import app.aniki.record.Way
import app.aniki.store.Ledger
import app.aniki.store.Stored
import java.util.Locale

/** Whether two numbers are the same, written with or without the code of the phone's own country. */
internal fun sameNumber(a: String, b: String): Boolean = PhoneNumberUtils.areSamePhoneNumber(a, b, Locale.getDefault().country)

/**
 * Which number belongs to which name (P2). Of the phone's contacts, only a name and its numbers are asked for, and only
 * those are kept whom the calls, texts and notifications know already. Of everybody else, only their count goes into the log.
 */
class Contacts(private val namesakes: Namesakes) : Errand(
    "contacts", "Names for numbers", "Which numbers belong to a name, from the phone's contacts. Only for people you had contact with, and nothing else about them.", Group.PEOPLE, Way.KEPT,
) {
    override val needs get() = listOf(PhoneNeed.CONTACTS)
    override val every get() = ONCE_A_DAY
    override val parts get() = listOf(Part.PERSON)
    override val patience get() = 3 * 60_000L
    private var heard = Heard(null)

    override fun run(r: Recording) {
        val erased = r.ledger.newest("recorder.erased")?.id
        // Whoever was erased is nobody that is known any more.
        if (heard.erased != erased) heard = Heard(erased)
        heard.listen(r.ledger, r.now())
        r.look(Doors.CONTACTS) { look ->
            val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
            val rows = r.context.ask(Doors.CONTACTS, ContactsContract.CommonDataKinds.Phone.CONTENT_URI, columns) { text(0) to text(1) }
            look.saw(rows.size)
            val all = Contact.of(rows.mapNotNull { (name, number) -> if (name == null || number == null) null else name to number }, ::sameNumber)
            namesakes.learn(all)
            val out = namesakes.leftOut()
            val stored = kept(r.ledger)
            val before = stored.mapTo(HashSet()) { it.name }
            val known = Contact.met(all, heard.names, heard.numbers, ::sameNumber).toSet() + all.filter { it.name in before }
            val news = Contact.news(known.filter { c -> c.name !in out && c.numbers.none { it in out } }, stored)
            val t = r.now()
            look.keep(news.map { Entry.packed(STREAM, t, t, r.zone(t), 1, Json.obj("name" to it.name, "numbers" to it.numbers, "shared" to it.shared.ifEmpty { null })) })
        }
    }

    /** The names and numbers in what is kept of calls, texts and notifications. The long way through all of it is gone once. */
    private class Heard(val erased: Long?) {
        val names = HashSet<String>()
        val numbers = HashSet<String>()
        private val last = HashMap<String, Long>()

        fun listen(ledger: Ledger, now: Long) {
            for (stream in listOf("phone.calls", "phone.texts", "phone.notices")) {
                val before = last[stream]
                val newest = ledger.lastOf(stream)
                if (before == null) all(ledger, stream, now) else {
                    // By their numbers and not by their times, because a list from long ago may come in late.
                    for (id in ledger.numbers(stream)) if (id > before) {
                        if (Thread.interrupted()) throw InterruptedException()
                        ledger.record(id)?.let(::hear)
                    }
                }
                last[stream] = newest
            }
            // An app that knows no name for somebody shows their number in its place.
            numbers += names
        }

        private fun all(ledger: Ledger, stream: String, now: Long) {
            var from = ledger.earliest(listOf(stream), Long.MIN_VALUE) ?: return
            while (from <= now) {
                if (Thread.interrupted()) throw InterruptedException()
                for (s in ledger.read(stream, from, from + SOME, Int.MAX_VALUE)) hear(s)
                from += SOME
            }
        }

        private fun hear(s: Stored) {
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            for (name in listOf("name", "from")) (o[name] as? String)?.let(names::add)
            (o["number"] as? String)?.let(numbers::add)
        }
    }

    internal companion object {
        const val STREAM = "phone.contacts"
        private const val SOME = 28 * 24 * 60 * 60_000L

        /** The contacts in the ledger, each as it was seen last. */
        fun kept(ledger: Ledger): List<Contact> = ledger.read(STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }
            .map { Json.fields(Entry.text(it.entry.enc, it.entry.body)) }.associateBy { "${it["name"]}" }
            .map { (name, o) -> Contact(name, (o["numbers"] as? List<*>).orEmpty().map { "$it" }, (o["shared"] as? List<*>).orEmpty().map { "$it" }) }
    }
}

/**
 * Whoever is left out by name is left out by number too, and the other way round (T5). What ties the two are the contacts:
 * those in the ledger, and for people who are left out, of whom nothing goes there, a note beside the owner's choice.
 */
class Namesakes(private val prefs: Prefs, private val ledger: Ledger) {
    private class Worked(val out: Set<String>, val newest: Long?, val alike: Map<String, Set<String>>, val all: Set<String>)

    private var worked: Worked? = null

    /** What the note said of those who were taken in again. It is never stored, and there for whoever changes their mind: the contacts are asked only once a day. */
    private var lately = emptyMap<String, Set<String>>()

    /** What is left out of the sources, people with everything they go by. */
    fun without(part: Part): Set<String> = prefs.without(part).let { if (part == Part.PERSON && it.isNotEmpty()) all(it) else it }

    fun leftOut() = LeftOut(without(Part.PERSON), ::sameNumber)

    /** Those of [who], one person's names and numbers, that are still theirs. A number can be somebody else's by now. */
    fun theirs(who: List<String>): List<String> = Contact.alike(who.toSet(), Contacts.kept(ledger), ::sameNumber).let { now -> who.filter { it in now } }

    /** Those of the owner's choices by which somebody in [who] is left out. All of them have to go before anything of theirs is kept again. */
    fun chosen(who: Collection<String>): Set<String> {
        val alike = prefs.alike
        return prefs.without(Part.PERSON).filterTo(HashSet()) { one -> LeftOut(alike[one].orEmpty() + one, ::sameNumber).let { out -> who.any { it in out } } }
    }

    @Synchronized
    private fun all(out: Set<String>): Set<String> {
        val newest = ledger.newest(Contacts.STREAM)?.id
        // The note goes when nobody is left out any more, and has to be written anew when somebody is again.
        worked?.takeIf { it.out == out && it.newest == newest && it.alike == prefs.alike }?.let { return it.all }
        return note(out, Contacts.kept(ledger)).also { worked = Worked(out, newest, prefs.alike, it) }
    }

    /** Takes from [contacts] by what else those go who are left out. */
    @Synchronized
    fun learn(contacts: List<Contact>) {
        val out = prefs.without(Part.PERSON)
        if (out.isEmpty() && prefs.alike.isEmpty()) return
        note(out, contacts)
        worked = null
    }

    private fun note(out: Set<String>, contacts: List<Contact>): Set<String> {
        val before = prefs.alike
        // Somebody who got another name in the contacts is still known by the number they had.
        val now = out.associateWith { who -> Contact.alike((before[who] ?: lately[who]).orEmpty() + who, contacts, ::sameNumber) - who }.filterValues { it.isNotEmpty() }
        lately = lately - out + now
        if (now != before) prefs.alike = now
        return out + now.values.flatten()
    }
}
