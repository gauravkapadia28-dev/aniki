package app.aniki.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kotlin.random.Random

/** L12: what is locked stays shut without the key, and common tools can open it with the key. */
class AgeTest {
    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun locked(data: ByteArray, lock: (OutputStream) -> OutputStream) = ByteArrayOutputStream().also { out -> lock(out).use { it.write(data) } }.toByteArray()

    private fun why(open: () -> InputStream): Age.Why = try {
        open().use { it.readBytes() }
        throw AssertionError("it opened")
    } catch (e: Age.Refused) {
        e.why
    }

    @Test
    fun theCurveGivesTheNumbersOfItsStandard() {
        assertArrayEquals(
            hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552"),
            Curve25519.times(hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"), hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")),
        )
        assertArrayEquals(
            hex("95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957"),
            Curve25519.times(hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d"), hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493")),
        )
        var k = Curve25519.BASE
        var u = Curve25519.BASE
        repeat(1000) { i ->
            val next = Curve25519.times(k, u)
            u = k
            k = next
            if (i == 0) assertArrayEquals(hex("422c8e7a6227d7bca1350b3e2bb7279f7897b87bb6854b783c60e80311ae3079"), k)
        }
        assertArrayEquals(hex("684cf59ba83309552800ef566f2f4d3c1c3887c49360e3875f2eb94d99532c51"), k)
    }

    @Test
    fun thePassphraseGivesTheKeyOfItsStandard() {
        assertArrayEquals(
            hex("77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906"),
            Scrypt.key(ByteArray(0), ByteArray(0), 16, 1, 64),
        )
        assertArrayEquals(
            hex("7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887"),
            Scrypt.key("pleaseletmein".toByteArray(), "SodiumChloride".toByteArray(), 16384, 8, 64),
        )
    }

    /** The test files that the makers of the format publish: https://github.com/C2SP/CCTV, for free use. */
    @Test
    fun thePublishedTestFilesOpenOrStayShutAsTheyShould() {
        var files = 0
        ZipInputStream(javaClass.getResourceAsStream("/age-vectors.zip")).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                files++
                val all = zip.readBytes()
                val split = (0 until all.size - 1).first { all[it] == '\n'.code.toByte() && all[it + 1] == '\n'.code.toByte() }
                val said = String(all, 0, split, Charsets.ISO_8859_1).lines().groupBy({ it.substringBefore(": ") }, { it.substringAfter(": ") })
                val body = all.copyOfRange(split + 2, all.size)
                val file = if ("compressed" in said) InflaterInputStream(body.inputStream()) else body.inputStream()
                val opened = ByteArrayOutputStream()
                val end = try {
                    val words = said["passphrase"]
                    val input = if (words != null) Age.openWith(file, words.first()) else Age.openBy(file, said["identity"].orEmpty())
                    input.copyTo(opened)
                    "success"
                } catch (e: Age.Refused) {
                    mapOf(Age.Why.FORMAT to "header failure", Age.Why.KEY to "no match", Age.Why.HEADER to "HMAC failure", Age.Why.BODY to "payload failure")[e.why]
                }
                assertEquals(entry.name, said.getValue("expect").single(), end)
                said["payload"]?.let {
                    assertEquals("what came out of ${entry.name}", it.single(), MessageDigest.getInstance("SHA-256").digest(opened.toByteArray()).joinToString("") { b -> "%02x".format(b) })
                }
            }
        }
        assertEquals(92, files)
    }

    @Test
    fun whatIsLockedComesBackWhateverItsSize() {
        val keys = Age.keys()
        for (size in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 200_000)) {
            val data = Random(size).nextBytes(size)
            val one = locked(data) { Age.lockFor(it, keys.locks) }
            assertArrayEquals("$size", data, Age.openBy(one.inputStream(), listOf(keys.opens)).readBytes())
            // It makes no difference in which bites it is written or read.
            val bites = ByteArrayOutputStream()
            Age.lockFor(bites, keys.locks).use { out -> data.toList().chunked(40_000).forEach { out.write(it.toByteArray()) } }
            val slow = object : InputStream() {
                val from = bites.toByteArray().inputStream()
                override fun read() = from.read()
                override fun read(b: ByteArray, off: Int, len: Int) = from.read(b, off, minOf(len, 777))
            }
            assertArrayEquals("$size in bites", data, Age.openBy(slow, listOf(keys.opens)).readBytes())
        }
    }

    @Test
    fun aPassphraseOpensWhatItLockedAndNothingElseDoes() {
        val data = "a small secret".toByteArray()
        val file = locked(data) { Age.lockWith(it, "grün, lang und leicht", cost = 10) }
        assertArrayEquals(data, Age.openWith(file.inputStream(), "grün, lang und leicht").readBytes())
        assertEquals(Age.Why.KEY, why { Age.openWith(file.inputStream(), "grün, lang und schwer") })
        assertEquals(Age.Why.KEY, why { Age.openBy(file.inputStream(), listOf(Age.keys().opens)) })
        assertTrue("nothing of it can be read", "secret" !in String(file, Charsets.ISO_8859_1))
    }

    @Test
    fun aFileForOneOwnerStaysShutForAnother() {
        val mine = Age.keys()
        val file = locked(ByteArray(100)) { Age.lockFor(it, mine.locks) }
        assertEquals(Age.Why.KEY, why { Age.openBy(file.inputStream(), listOf(Age.keys().opens)) })
        assertArrayEquals(ByteArray(100), Age.openBy(file.inputStream(), listOf(Age.keys().opens, mine.opens)).readBytes())
        assertEquals(mine.locks, Age.locksOf(mine.opens))
        assertNotEquals("no two files are alike", file.toList(), locked(ByteArray(100)) { Age.lockFor(it, mine.locks) }.toList())
    }

    @Test
    fun aFileThatWasChangedOrCutShortIsRefused() {
        val keys = Age.keys()
        val file = locked(Random(1).nextBytes(150_000)) { Age.lockFor(it, keys.locks) }
        val body = file.size - 150_000
        for (at in listOf(body, body + 70_000, file.size - 1)) {
            val changed = file.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertEquals("a byte changed at $at", Age.Why.BODY, why { Age.openBy(changed.inputStream(), listOf(keys.opens)) })
        }
        for (size in listOf(file.size - 1, file.size - 20_000, file.size - 150_000 % 65_536 - 16)) {
            assertEquals("cut to $size", Age.Why.BODY, why { Age.openBy(file.copyOf(size).inputStream(), listOf(keys.opens)) })
        }
        assertEquals(Age.Why.BODY, why { Age.openBy((file + 0).inputStream(), listOf(keys.opens)) })
    }

    @Test
    fun aMistypedKeyIsNoKey() {
        val keys = Age.keys()
        val at = keys.locks.length / 2
        val typo = keys.locks.replaceRange(at, at + 1, if (keys.locks[at] == 'q') "p" else "q")
        assertNull(Bech32.read("age", typo))
        assertNull(Bech32.read("age", keys.opens.lowercase()))
        for (wrong in listOf(typo, "", "age1", keys.opens)) {
            try {
                Age.lockFor(ByteArrayOutputStream(), wrong)
                fail("it took \"$wrong\" for a key")
            } catch (e: Age.Refused) {
                assertEquals(Age.Why.KEY, e.why)
            }
        }
        assertEquals("a gap at its end does no harm", keys.locks, Age.locksOf(keys.opens + "\n"))
    }

    @Test
    fun noBytesAreLeftOverInAFileThatOpens() {
        val keys = Age.keys()
        val input = ByteArrayInputStream(locked(ByteArray(10)) { Age.lockFor(it, keys.locks) })
        assertEquals(10, Age.openBy(input, listOf(keys.opens)).readBytes().size)
        assertEquals(-1, input.read())
    }
}
