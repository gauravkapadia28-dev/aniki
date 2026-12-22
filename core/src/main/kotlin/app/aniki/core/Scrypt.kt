package app.aniki.core

/** scrypt (RFC 7914) with one lane: a key from a passphrase, made dear in memory so that nobody can try many passphrases. */
internal object Scrypt {
    /** Takes 1 KB of memory times two to the power of [cost], and gives 32 bytes. */
    fun key(passphrase: ByteArray, salt: ByteArray, cost: Int): ByteArray = key(passphrase, salt, 1 shl cost, 8, 32)

    fun key(passphrase: ByteArray, salt: ByteArray, n: Int, r: Int, length: Int): ByteArray {
        val bytes = stretch(passphrase, salt, 128 * r)
        val x = IntArray(32 * r) { i -> (0..3).fold(0) { v, k -> v or (bytes[4 * i + k].toInt() and 0xFF shl 8 * k) } }
        mix(x, n, r)
        for (i in bytes.indices) bytes[i] = (x[i shr 2] ushr 8 * (i and 3)).toByte()
        return stretch(passphrase, bytes, length)
    }

    /** PBKDF2 with HMAC-SHA-256 and a single round. */
    private fun stretch(passphrase: ByteArray, salt: ByteArray, length: Int): ByteArray {
        val blocks = (length + 31) / 32
        return (1..blocks).fold(ByteArray(0)) { all, i -> all + hmac(passphrase, salt + ByteArray(4) { (i ushr 24 - 8 * it).toByte() }) }.copyOf(length)
    }

    private fun mix(x: IntArray, n: Int, r: Int) {
        val size = x.size
        // In parts of a megabyte, because so much memory is seldom free in one piece.
        val part = minOf(n, (1 shl 18) / size)
        val v = Array(n / part) { IntArray(part * size) }
        val y = IntArray(size)
        val s = IntArray(16)
        for (i in 0 until n) {
            System.arraycopy(x, 0, v[i / part], i % part * size, size)
            blocks(x, y, s, r)
        }
        repeat(n) {
            val j = x[size - 16] and n - 1
            val from = v[j / part]
            val at = j % part * size
            for (k in 0 until size) x[k] = x[k] xor from[at + k]
            blocks(x, y, s, r)
        }
    }

    private fun blocks(x: IntArray, y: IntArray, s: IntArray, r: Int) {
        System.arraycopy(x, x.size - 16, s, 0, 16)
        for (i in 0 until 2 * r) {
            for (k in 0 until 16) s[k] = s[k] xor x[16 * i + k]
            salsa(s)
            System.arraycopy(s, 0, y, 16 * (i / 2 + (i and 1) * r), 16)
        }
        System.arraycopy(y, 0, x, 0, x.size)
    }

    /** Salsa20 with eight rounds, on sixteen numbers. */
    private fun salsa(b: IntArray) {
        var x0 = b[0]; var x1 = b[1]; var x2 = b[2]; var x3 = b[3]
        var x4 = b[4]; var x5 = b[5]; var x6 = b[6]; var x7 = b[7]
        var x8 = b[8]; var x9 = b[9]; var x10 = b[10]; var x11 = b[11]
        var x12 = b[12]; var x13 = b[13]; var x14 = b[14]; var x15 = b[15]
        repeat(4) {
            x4 = x4 xor (x0 + x12).rotateLeft(7); x8 = x8 xor (x4 + x0).rotateLeft(9)
            x12 = x12 xor (x8 + x4).rotateLeft(13); x0 = x0 xor (x12 + x8).rotateLeft(18)
            x9 = x9 xor (x5 + x1).rotateLeft(7); x13 = x13 xor (x9 + x5).rotateLeft(9)
            x1 = x1 xor (x13 + x9).rotateLeft(13); x5 = x5 xor (x1 + x13).rotateLeft(18)
            x14 = x14 xor (x10 + x6).rotateLeft(7); x2 = x2 xor (x14 + x10).rotateLeft(9)
            x6 = x6 xor (x2 + x14).rotateLeft(13); x10 = x10 xor (x6 + x2).rotateLeft(18)
            x3 = x3 xor (x15 + x11).rotateLeft(7); x7 = x7 xor (x3 + x15).rotateLeft(9)
            x11 = x11 xor (x7 + x3).rotateLeft(13); x15 = x15 xor (x11 + x7).rotateLeft(18)
            x1 = x1 xor (x0 + x3).rotateLeft(7); x2 = x2 xor (x1 + x0).rotateLeft(9)
            x3 = x3 xor (x2 + x1).rotateLeft(13); x0 = x0 xor (x3 + x2).rotateLeft(18)
            x6 = x6 xor (x5 + x4).rotateLeft(7); x7 = x7 xor (x6 + x5).rotateLeft(9)
            x4 = x4 xor (x7 + x6).rotateLeft(13); x5 = x5 xor (x4 + x7).rotateLeft(18)
            x11 = x11 xor (x10 + x9).rotateLeft(7); x8 = x8 xor (x11 + x10).rotateLeft(9)
            x9 = x9 xor (x8 + x11).rotateLeft(13); x10 = x10 xor (x9 + x8).rotateLeft(18)
            x12 = x12 xor (x15 + x14).rotateLeft(7); x13 = x13 xor (x12 + x15).rotateLeft(9)
            x14 = x14 xor (x13 + x12).rotateLeft(13); x15 = x15 xor (x14 + x13).rotateLeft(18)
        }
        b[0] += x0; b[1] += x1; b[2] += x2; b[3] += x3
        b[4] += x4; b[5] += x5; b[6] += x6; b[7] += x7
        b[8] += x8; b[9] += x9; b[10] += x10; b[11] += x11
        b[12] += x12; b[13] += x13; b[14] += x14; b[15] += x15
    }
}
