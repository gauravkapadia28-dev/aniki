package app.aniki

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.record.Backup
import app.aniki.record.Power
import app.aniki.record.Prefs
import app.aniki.record.Restore
import app.aniki.record.Shelf
import app.aniki.store.Joined
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** L10 to L12: what goes into the folder, and that nobody can open it without the passphrase. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val noon = 1_797_908_400_000L // 22 December 2026
    private val day = 24 * 3_600_000L
    private val words = "a passphrase that only the owner knows"
    private lateinit var ledger: Ledger
    private lateinit var prefs: Prefs
    private lateinit var backup: Backup

    /** A plain folder, which can run full. */
    private inner class Plain : Shelf {
        override fun names() = folder.root.list()!!.toSet()
        override fun add(name: String, fill: (OutputStream) -> Unit): Long {
            val half = File(folder.root, name + Shelf.HALF)
            val room = room
            half.outputStream().use { out ->
                fill(object : OutputStream() {
                    var written = 0
                    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        written += len
                        if (written > room) throw IOException("no space left")
                        out.write(b, off, len)
                    }
                })
            }
            half.renameTo(File(folder.root, name))
            return File(folder.root, name).length()
        }
        override fun open(name: String) = File(folder.root, name).inputStream()
        override fun remove(name: String) {
            File(folder.root, name).delete()
        }
    }

    private var room = Int.MAX_VALUE

    @Before
    fun fill() {
        ledger = Ledger(context, "phone", "Test phone", "0.2", name = "backup.db") { noon }
        prefs = Prefs(context)
        prefs.backupFolder = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FAniki")
        backup = Backup(context, ledger, prefs, cost = 10) { Plain() }
        note(1, 2, 3)
    }

    private fun note(vararg ids: Int) = ledger.append(ids.map { Entry("phone.screen", noon + it, noon + it, 0, 1, Enc.JSON, """{"is":"rehearsal $it"}""".toByteArray()) })

    private fun files(end: String = ".age") = folder.root.list()!!.filter { it.endsWith(end) }.sorted()
    private fun backups() = files(".db.gz.age")
    private fun keys() = files("-key.age")

    @Test
    fun withoutAPassphraseThereIsNoBackup() {
        val power = Power(90.0, charging = true, saver = false)
        backup.ifDue(power, noon)
        assertEquals("nothing leaves the app unlocked", emptyList<String>(), files(""))
        assertThrows(IllegalStateException::class.java) { backup.piece(noon) }
        assertTrue(backup.trouble!!.contains("passphrase"))
        backup.lock(words, noon)
        backup.ifDue(power, noon)
        assertEquals(1, backups().size)
        assertNull("and the trouble is over", backup.trouble)
        backup.ifDue(power, noon + day / 2)
        note(4)
        assertEquals("one a day is enough", 1, backups().size)
        backup.ifDue(power, noon + day)
        assertEquals(2, backups().size)
    }

    private fun everything(l: Ledger) = (1..l.newestId).mapNotNull { l.record(it) }.map { s -> listOf(s.id, s.entry.stream, s.entry.t0, Entry.text(s.entry.enc, s.entry.body), s.entry.key, s.seen, s.read?.let { l.look(it)?.door }) }

    /** L7 and L11: on a new phone, which has some entries of its own by then. */
    @Test
    fun aNewPhoneBringsItAllBack() {
        val place = prefs.backupFolder!!
        val slept = Entry("health.sleep", noon - 8 * 3_600_000L, noon - 3_600_000L, 0, 1, Enc.JSON, """{"app":"a watch"}""".toByteArray(), "night")
        val look = ledger.opened("health", "health_connect", null, "sleep", noon)
        ledger.append(listOf(slept), look)
        ledger.alive(ledger.begin(noon, "test"), noon + 60_000)
        backup.lock(words, noon)
        backup.piece(noon)
        note(4, 5)
        backup.piece(noon + day)
        note(6)
        backup.piece(noon + 2 * day)
        val old = everything(ledger)

        val fresh = Ledger(context, "phone", "New phone", "0.3", name = "fresh.db") { noon + 3 * day }
        fresh.append(listOf(slept), fresh.opened("health", "health_connect", null, "sleep", noon + 3 * day))
        val own = fresh.opened("screen", "screen", null, null, noon + 3 * day)
        fresh.append(listOf(Entry("phone.screen", noon + 3 * day, noon + 3 * day, 0, 1, Enc.JSON, """{"is":"on the new one"}""".toByteArray())), own)
        fresh.alive(fresh.begin(noon + 3 * day, "test"), noon + 3 * day + 1)
        fresh.mark("apps.until", "5")
        val restore = Restore(context, fresh) { Plain() }
        val set = restore.sets(place).single()
        assertEquals(3, set.files.size)
        assertTrue(assertThrows(IllegalStateException::class.java) { restore.bring(place, set, "not these words") }.message!!.contains("passphrase"))
        val back = restore.bring(place, set, words)
        assertEquals("what both have imported is there once", old.size + 1L, back.entries)
        assertEquals(emptyList<LongRange>(), back.missing)
        fresh.close()
        assertTrue(Joined.takeOver(context, "fresh.db", noon))
        assertFalse("only once", Joined.takeOver(context, "fresh.db", noon))
        assertTrue("the other one is set aside", context.getDatabasePath("fresh-before-$noon.db").exists())

        val joined = Ledger(context, "phone", "New phone", "0.3", name = "fresh.db") { noon + 3 * day }
        assertEquals("entry for entry", old, everything(joined).take(old.size))
        val last = everything(joined).drop(old.size).single()
        assertTrue("$last", "on the new one" in "$last" && last.last() == "screen")
        assertEquals("both phones", 2, joined.lives("phone").size)
        assertEquals("the imports go on where they were", "5", joined.mark("apps.until"))
        joined.append(listOf(Entry("phone.screen", noon + 4 * day, noon + 4 * day, 0, 1, Enc.JSON, "{}".toByteArray())))
        assertEquals(last.first() as Long + 1, joined.newestId)
        joined.close()
        android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath("fresh.db").path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
            assertThrows("the past is safe again", android.database.sqlite.SQLiteException::class.java) { db.execSQL("DELETE FROM record WHERE id = 1") }
        }

        backups().first { it.endsWith("-5.db.gz.age") }.let { File(folder.root, it).delete() }
        val holes = Ledger(context, "phone", "Another", "0.3", name = "holes.db") { noon }.let { l -> Restore(context, l) { Plain() }.bring(place, Restore(context, l) { Plain() }.sets(place).single(), words) }
        assertEquals("a file that is missing is told", listOf(5L..6L), holes.missing)
    }

    @Test
    fun whatLiesInTheFolderOpensWithThePassphraseOnly() {
        backup.lock(words, noon)
        backup.piece(noon)
        note(4, 5)
        backup.piece(noon + day)
        assertEquals(listOf(1, 4), backups().map { it.removeSuffix(".db.gz.age").substringAfterLast('-').toInt() })
        assertEquals("the key is there once", 1, keys().size)
        for (file in folder.root.listFiles()!!) {
            val text = file.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(text.startsWith("age-encryption.org/v1\n"))
            for (secret in listOf("SQLite", "rehearsal", "AGE-SECRET", words)) assertFalse("${file.name} shows $secret", secret in text)
        }
        val opened = backup.tryOut(words)
        assertEquals(backups().last(), opened.name)
        assertEquals("the newest file holds what was new", 2L, opened.entries)
        assertEquals("this isn't the passphrase", assertThrows(IllegalStateException::class.java) { backup.tryOut("a passphrase that the owner made up") }.message)
        val kept = context.getSharedPreferences("choices", Context.MODE_PRIVATE).all.values.joinToString()
        for (secret in listOf(words, "AGE-SECRET")) assertFalse("the app keeps $secret", secret in kept)
    }

    @Test
    fun aLostKeyFileIsPutBack() {
        backup.lock(words, noon)
        backup.piece(noon)
        val key = File(folder.root, keys().single())
        val bytes = key.readBytes()
        for (harm in listOf<() -> Unit>({ key.delete() }, { key.writeText("spoilt") })) {
            harm()
            note(ledger.newestId.toInt() + 1)
            backup.piece(noon + day)
            assertEquals(bytes.toList(), key.readBytes().toList())
        }
    }

    @Test
    fun aNewPassphraseBeginsWithEverything() {
        backup.lock(words, noon)
        backup.piece(noon)
        note(4)
        backup.piece(noon + day)
        // On the same day even, so that only the key tells the files apart.
        backup.lock("another one, made up later", noon + day)
        assertNull("nothing is backed up yet under the new one", backup.last)
        backup.piece(noon + day)
        assertEquals(4L, backup.tryOut("another one, made up later").entries)
        assertEquals("the old files keep their own key", 2, keys().size)
        assertEquals(listOf(1, 1, 4), backups().map { it.removeSuffix(".db.gz.age").substringAfterLast('-').toInt() }.sorted())
    }

    @Test
    fun aFileThatWasWrittenButNotNotedIsWrittenAgain() {
        backup.lock(words, noon)
        backup.piece(noon)
        note(4)
        // As if Aniki had been ended between the file and the note about it.
        val through = ledger.mark("backup.through")!!
        backup.piece(noon + day)
        ledger.mark("backup.through", through)
        note(5)
        backup.piece(noon + day)
        assertEquals("not twice under two names", 2, backups().size)
        assertEquals(2L, backup.tryOut(words).entries)
    }

    @Test
    fun filesFromBeforeTheLockCanGoOnceTheLockedOnesAreThere() {
        // As build 1 left them: a plain file, and its marks in the ledger.
        val mark = "aniki-${ledger.device.uid.take(4)}-"
        val plain = File(folder.root, "${mark}2026-12-20-1.db.gz").apply { writeBytes(byteArrayOf(1)) }
        val others = listOf("aniki-zzzz-2026-12-20-1.db.gz", "holiday.gz").map { File(folder.root, it).apply { writeBytes(byteArrayOf(1)) } }
        ledger.mark("backup.folder", prefs.backupFolder.toString())
        ledger.mark("backup.through", "2")
        ledger.mark("backup.at", "${noon - day}")
        assertNull("the locked files don't go on from the open ones", backup.last)
        assertEquals("they are all there is", emptyList<String>(), backup.open())
        backup.lock(words, noon)
        backup.removeOpen()
        assertTrue(plain.exists())
        backup.piece(noon)
        assertEquals(3L, backup.tryOut(words).entries)
        assertEquals(listOf(plain.name), backup.open())
        backup.removeOpen()
        assertFalse(plain.exists())
        assertTrue("what isn't its own it leaves alone", others.all { it.exists() })
        assertEquals(emptyList<String>(), backup.open())
    }

    @Test
    fun aBackupThatIsCutOffLeavesNoHalfFile() {
        backup.lock(words, noon)
        backup.piece(noon)
        note(4, 5)
        room = 600
        assertThrows(IOException::class.java) { backup.piece(noon + day) }
        assertEquals("no space left", backup.trouble)
        assertEquals(1, backups().size)
        room = Int.MAX_VALUE
        backup.piece(noon + day)
        assertEquals("what was left behind is gone", emptyList<String>(), files(Shelf.HALF))
        assertEquals(2L, backup.tryOut(words).entries)
        assertNull(backup.trouble)
    }
}
