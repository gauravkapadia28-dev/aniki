package app.aniki.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Locks files and opens them again, in the age format (https://c2sp.org/age) that common tools know as well.
 *
 * A file can be locked for a pair of keys. The half that locks may be known to anyone, so the phone can lock a file
 * each day without being able to open it, and without knowing the passphrase. The half that opens is a short text,
 * and that text is kept in a file locked with the passphrase itself.
 *
 * The cipher and the hashes are Android's own. Only what Android 12 lacks is written here: [Curve25519] and [Scrypt].
 */
object Age {
    /** Two halves of a key: what was locked with [locks] is opened with [opens]. */
    class Keys internal constructor(val locks: String, val opens: String)

    enum class Why { FORMAT, KEY, HEADER, BODY }

    /** The file stays shut, and [why]. */
    class Refused(val why: Why, message: String) : IOException(message)

    /** The usual price of a try at a passphrase: 128 MB of memory for about a second. Each step less halves it. */
    const val COST = 17

    /** The dearest file that is opened at all, so that a strange file can't take all memory. */
    private const val DEAREST = 20

    private const val VERSION = "age-encryption.org/v1"
    private const val CHUNK = 64 * 1024
    private const val TAG = 16
    private const val FILE_KEY = 16
    private const val KEY = 32
    private const val LONGEST = 1 shl 20
    private const val LOCKS = "age"
    private const val OPENS = "age-secret-key-"
    private val NONE = ByteArray(12)
    private val DIGITS = Regex("[1-9][0-9]*")

    fun keys(): Keys = fresh(KEY).let { Keys(locks(it), Bech32.write(OPENS, it).uppercase()) }

    /** The half that locks, worked out from the half that opens. */
    fun locksOf(opens: String): String = locks(secret(opens))

    private fun locks(secret: ByteArray) = Bech32.write(LOCKS, Curve25519.times(secret, Curve25519.BASE))

    private fun secret(opens: String): ByteArray =
        opens.trim().takeIf { it == it.uppercase() }?.let { Bech32.read(OPENS, it.lowercase()) }?.takeIf { it.size == KEY } ?: refuse(Why.KEY, "this is no key")

    /** What is written to the stream comes out of [out] locked for the owner of [locks]. Only closing it completes the file. */
    fun lockFor(out: OutputStream, locks: String): OutputStream {
        val theirs = Bech32.read(LOCKS, locks)?.takeIf { it.size == KEY } ?: refuse(Why.KEY, "this is no key")
        val once = fresh(KEY)
        val share = Curve25519.times(once, Curve25519.BASE)
        val wrap = derive(Curve25519.times(once, theirs), share + theirs, "$VERSION/X25519")
        return begin(out) { Stanza(listOf("X25519", encode(share)), Seal(wrap).close(NONE, it)) }
    }

    /** The same, but locked with a [passphrase]. */
    fun lockWith(out: OutputStream, passphrase: String, cost: Int = COST): OutputStream {
        val salt = fresh(16)
        val wrap = wrap(passphrase, salt, cost)
        return begin(out) { Stanza(listOf("scrypt", encode(salt), "$cost"), Seal(wrap).close(NONE, it)) }
    }

    /** What is in a file that was locked for one of [opens]. */
    fun openBy(input: InputStream, opens: List<String>): InputStream {
        val secrets = opens.map(::secret)
        return open(input) { stanzas ->
            val shares = stanzas.filter { it.args[0] == "X25519" }.map { s ->
                val share = if (s.args.size == 2) decode(s.args[1]) else refuse(Why.FORMAT)
                if (share.size != KEY || s.body.size != FILE_KEY + TAG) refuse(Why.FORMAT)
                share to s.body
            }
            secrets.firstNotNullOfOrNull { secret ->
                val mine = Curve25519.times(secret, Curve25519.BASE)
                shares.firstNotNullOfOrNull { (share, body) ->
                    val shared = Curve25519.times(secret, share)
                    if (shared.all { it == 0.toByte() }) refuse(Why.FORMAT)
                    Seal(derive(shared, share + mine, "$VERSION/X25519")).open(NONE, body)
                }
            }
        }
    }

    /** What is in a file that was locked with this [passphrase]. */
    fun openWith(input: InputStream, passphrase: String): InputStream = open(input) { stanzas ->
        val s = stanzas.singleOrNull { it.args[0] == "scrypt" } ?: return@open null
        if (s.args.size != 3 || s.body.size != FILE_KEY + TAG || !DIGITS.matches(s.args[2])) refuse(Why.FORMAT)
        val salt = decode(s.args[1])
        val cost = s.args[2].toIntOrNull()
        if (salt.size != 16 || cost == null || cost > DEAREST) refuse(Why.FORMAT)
        Seal(wrap(passphrase, salt, cost)).open(NONE, s.body)
    }

    private fun wrap(passphrase: String, salt: ByteArray, cost: Int) = Scrypt.key(passphrase.encodeToByteArray(), "$VERSION/scrypt".encodeToByteArray() + salt, cost)

    // The header: who can open the file, and a mark over it that only the file's own key can make

    private class Stanza(val args: List<String>, val body: ByteArray)

    private fun begin(out: OutputStream, stanza: (ByteArray) -> Stanza): OutputStream {
        val key = fresh(FILE_KEY)
        val header = StringBuilder("$VERSION\n")
        val s = stanza(key)
        header.append("-> ").append(s.args.joinToString(" ")).append('\n')
        // The last line of a body is always shorter than the others, even if that leaves it empty.
        val body = encode(s.body)
        for (at in 0..body.length step 64) header.append(body, at, minOf(at + 64, body.length)).append('\n')
        header.append("---")
        val nonce = fresh(16)
        out.write("$header ${encode(mark(key, header.toString().encodeToByteArray()))}\n".encodeToByteArray())
        out.write(nonce)
        return Locking(out, derive(key, nonce, "payload"))
    }

    private fun open(input: InputStream, find: (List<Stanza>) -> ByteArray?): InputStream {
        val file = input.buffered()
        val read = ByteArrayOutputStream()
        fun line(): String {
            val line = StringBuilder()
            while (true) {
                val b = file.read()
                if (b < 0 || read.size() > LONGEST) refuse(Why.FORMAT)
                read.write(b)
                if (b == '\n'.code) return line.toString()
                line.append(b.toChar())
            }
        }
        if (line() != VERSION) refuse(Why.FORMAT)
        val stanzas = ArrayList<Stanza>()
        var line = line()
        while (line.startsWith("-> ")) {
            val args = line.substring(3).split(' ')
            if (args.any { a -> a.isEmpty() || a.any { it.code !in 33..126 } }) refuse(Why.FORMAT)
            val body = ByteArrayOutputStream()
            do {
                val part = line()
                if (part.length > 64) refuse(Why.FORMAT)
                body.write(decode(part))
            } while (part.length == 64)
            stanzas += Stanza(args, body.toByteArray())
            line = line()
        }
        if (stanzas.isEmpty() || !line.startsWith("--- ")) refuse(Why.FORMAT)
        val marked = read.toByteArray().let { it.copyOf(it.size - line.length - 1 + 3) }
        val mark = decode(line.substring(4))
        // A passphrase never shares a file with another way in.
        if (mark.size != KEY || (stanzas.size > 1 && stanzas.any { it.args[0] == "scrypt" })) refuse(Why.FORMAT)
        val key = find(stanzas) ?: refuse(Why.KEY, "it was locked with something else")
        if (!MessageDigest.isEqual(mark, mark(key, marked))) refuse(Why.HEADER, "it was changed after it was locked")
        val nonce = ByteArray(16)
        if (file.fill(nonce) != nonce.size) refuse(Why.FORMAT)
        return Opening(file, derive(key, nonce, "payload"))
    }

    // The body: pieces of 64 KB, each sealed by itself, numbered, and the last one marked as the last

    private fun number(count: Long, last: Boolean) = ByteArray(12).also { n ->
        for (i in 0 until 8) n[10 - i] = (count ushr 8 * i).toByte()
        if (last) n[11] = 1
    }

    private class Locking(private val out: OutputStream, key: ByteArray) : OutputStream() {
        private val seal = Seal(key)
        private val piece = ByteArray(CHUNK)
        private var size = 0
        private var count = 0L
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed) throw IOException("the file is closed")
            var at = off
            while (at < off + len) {
                // A full piece waits until another byte comes, because only then it isn't the last.
                if (size == CHUNK) put(last = false)
                val some = minOf(CHUNK - size, off + len - at)
                System.arraycopy(b, at, piece, size, some)
                size += some
                at += some
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            out.use { put(last = true) }
        }

        private fun put(last: Boolean) {
            out.write(seal.close(number(count++, last), piece, size))
            size = 0
        }
    }

    private class Opening(private val input: InputStream, key: ByteArray) : InputStream() {
        private val seal = Seal(key)
        private val sealed = ByteArray(CHUNK + TAG)
        private var piece = ByteArray(0)
        private var at = 0
        private var count = 0L
        private var last = false

        override fun read(): Int = if (at < piece.size || next()) piece[at++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (at == piece.size && !next()) return -1
            val some = minOf(len, piece.size - at)
            System.arraycopy(piece, at, b, off, some)
            at += some
            return some
        }

        override fun close() = input.close()

        private fun next(): Boolean {
            if (last) {
                if (input.read() >= 0) refuse(Why.BODY, "something was added at its end")
                return false
            }
            val size = input.fill(sealed)
            // Only an empty file has an empty last piece.
            if (size < TAG || (size == TAG && count > 0)) refuse(Why.BODY, "its end is missing")
            val whole = if (size == sealed.size) seal.open(number(count, false), sealed, size) else null
            last = whole == null
            piece = whole ?: seal.open(number(count, true), sealed, size) ?: refuse(Why.BODY, "it was changed or cut short after it was locked")
            count++
            at = 0
            return piece.isNotEmpty() || next()
        }
    }

    // Tools

    /** ChaCha20 with Poly1305, by the name that Android gives it or by that of other Javas. */
    private class Seal(key: ByteArray) {
        private val key = SecretKeySpec(key, "ChaCha20")
        private val cipher = try {
            Cipher.getInstance("ChaCha20/Poly1305/NoPadding")
        } catch (e: GeneralSecurityException) {
            Cipher.getInstance("ChaCha20-Poly1305")
        }

        fun close(number: ByteArray, open: ByteArray, size: Int = open.size): ByteArray {
            cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(number))
            return cipher.doFinal(open, 0, size)
        }

        fun open(number: ByteArray, sealed: ByteArray, size: Int = sealed.size): ByteArray? = try {
            cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(number))
            cipher.doFinal(sealed, 0, size)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    private fun mark(key: ByteArray, header: ByteArray) = hmac(derive(key, ByteArray(0), "header"), header)

    /** HKDF with SHA-256. One round of it gives the 32 bytes that are wanted here. */
    private fun derive(secret: ByteArray, salt: ByteArray, use: String) = hmac(hmac(salt, secret), use.encodeToByteArray() + 1)

    private fun fresh(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().withoutPadding().encodeToString(bytes)

    private fun decode(text: String): ByteArray {
        val bytes = try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            refuse(Why.FORMAT)
        }
        // The same bytes could be written in more than one way. Only one of them is allowed.
        return if (encode(bytes) == text) bytes else refuse(Why.FORMAT)
    }

    private fun refuse(why: Why, message: String = "it isn't a locked file, or not a whole one"): Nothing = throw Refused(why, message)

    /** Reads until [bytes] is full or nothing more comes, and returns how much that was. */
    private fun InputStream.fill(bytes: ByteArray): Int {
        var n = 0
        while (n < bytes.size) n += read(bytes, n, bytes.size - n).also { if (it < 0) return n }
        return n
    }
}

internal fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
    // Short keys are filled up with zeros anyway, and Java takes no empty one.
    init(SecretKeySpec(key.ifEmpty { ByteArray(1) }, "HmacSHA256"))
    doFinal(data)
}

private inline fun ByteArray.ifEmpty(other: () -> ByteArray) = if (isEmpty()) other() else this

/** A text for a key that shows a mistyped sign: https://github.com/bitcoin/bips/blob/master/bip-0173.mediawiki */
internal object Bech32 {
    private const val SIGNS = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val STEPS = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    fun write(kind: String, data: ByteArray): String {
        val fives = regroup(data.map { it.toInt() and 0xFF }, 8, 5, fill = true)!!
        val sum = sum(kind, fives + List(6) { 0 }) xor 1
        return kind + '1' + (fives + List(6) { sum ushr 5 * (5 - it) and 31 }).joinToString("") { "${SIGNS[it]}" }
    }

    /** The bytes in [text], or null if it isn't a text of this [kind] in small letters. */
    fun read(kind: String, text: String): ByteArray? {
        val fives = text.removePrefix("${kind}1").takeIf { it.length == text.length - kind.length - 1 && it.length >= 6 }?.map(SIGNS::indexOf) ?: return null
        if (-1 in fives || sum(kind, fives) != 1) return null
        return regroup(fives.dropLast(6), 5, 8, fill = false)?.let { bytes -> ByteArray(bytes.size) { bytes[it].toByte() } }
    }

    private fun sum(kind: String, fives: List<Int>): Int {
        var sum = 1
        for (v in kind.map { it.code shr 5 } + 0 + kind.map { it.code and 31 } + fives) {
            val top = sum ushr 25
            sum = (sum and 0x1ffffff shl 5) xor v
            for (i in 0 until 5) if (top ushr i and 1 == 1) sum = sum xor STEPS[i]
        }
        return sum
    }

    private fun regroup(from: List<Int>, wide: Int, narrow: Int, fill: Boolean): List<Int>? {
        val out = ArrayList<Int>()
        var held = 0
        var bits = 0
        for (v in from) {
            held = held shl wide or v and 0xFFF
            bits += wide
            while (bits >= narrow) {
                bits -= narrow
                out += held ushr bits and (1 shl narrow) - 1
            }
        }
        val rest = held shl narrow - bits and (1 shl narrow) - 1
        if (fill) {
            if (bits > 0) out += rest
        } else if (bits >= wide || rest != 0) {
            return null
        }
        return out
    }
}
