package app.aniki.core

/**
 * X25519 (RFC 7748): two sides that each know only their own secret and the other's [times] with [BASE] come to the
 * same number. Android has it only from version 13 on.
 *
 * After TweetNaCl (https://tweetnacl.cr.yp.to, public domain). It takes the same steps whatever the secret is. A number
 * is held in sixteen parts of sixteen bits, which may run over until [carry] sets them right.
 */
internal object Curve25519 {
    val BASE = ByteArray(32).also { it[0] = 9 }
    private val A24 = LongArray(16).also {
        it[0] = 0xDB41
        it[1] = 1
    }

    fun times(secret: ByteArray, point: ByteArray): ByteArray {
        val z = secret.copyOf()
        z[31] = (z[31].toInt() and 127 or 64).toByte()
        z[0] = (z[0].toInt() and 248).toByte()
        val x = LongArray(16) { (point[2 * it].toLong() and 0xFF) + (point[2 * it + 1].toLong() and 0xFF shl 8) }
        x[15] = x[15] and 0x7FFF
        val a = LongArray(16)
        val b = x.copyOf()
        val c = LongArray(16)
        val d = LongArray(16)
        val e = LongArray(16)
        val f = LongArray(16)
        a[0] = 1
        d[0] = 1
        for (i in 254 downTo 0) {
            val bit = (z[i shr 3].toInt() ushr (i and 7) and 1).toLong()
            swap(a, b, bit)
            swap(c, d, bit)
            add(e, a, c)
            subtract(a, a, c)
            add(c, b, d)
            subtract(b, b, d)
            multiply(d, e, e)
            multiply(f, a, a)
            multiply(a, c, a)
            multiply(c, b, e)
            add(e, a, c)
            subtract(a, a, c)
            multiply(b, a, a)
            subtract(c, d, f)
            multiply(a, c, A24)
            add(a, a, d)
            multiply(c, c, a)
            multiply(a, d, f)
            multiply(d, b, x)
            multiply(b, e, e)
            swap(a, b, bit)
            swap(c, d, bit)
        }
        // Divides a by c: c to the power of p - 2 is one over c.
        val over = c.copyOf()
        for (i in 253 downTo 0) {
            multiply(over, over, over)
            if (i != 2 && i != 4) multiply(over, over, c)
        }
        multiply(a, a, over)
        return pack(a)
    }

    private fun carry(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            if (i < 15) o[i + 1] += c - 1 else o[0] += 38 * (c - 1)
            o[i] -= c shl 16
        }
    }

    /** Swaps [p] and [q] if [bit] is one, and does as much work if it is zero. */
    private fun swap(p: LongArray, q: LongArray, bit: Long) {
        val mask = -bit
        for (i in 0 until 16) {
            val t = mask and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun add(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] + b[i]
    }

    private fun subtract(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] - b[i]
    }

    private fun multiply(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until 16) {
            val ai = a[i]
            for (j in 0 until 16) t[i + j] += ai * b[j]
        }
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        System.arraycopy(t, 0, o, 0, 16)
        carry(o)
        carry(o)
    }

    private fun pack(n: LongArray): ByteArray {
        val t = n.copyOf()
        val m = LongArray(16)
        repeat(3) { carry(t) }
        repeat(2) {
            m[0] = t[0] - 0xFFED
            for (i in 1 until 15) {
                m[i] = t[i] - 0xFFFF - (m[i - 1] shr 16 and 1)
                m[i - 1] = m[i - 1] and 0xFFFF
            }
            m[15] = t[15] - 0x7FFF - (m[14] shr 16 and 1)
            val below = m[15] shr 16 and 1
            m[14] = m[14] and 0xFFFF
            swap(t, m, 1 - below)
        }
        return ByteArray(32) { (t[it shr 1] shr 8 * (it and 1)).toByte() }
    }
}
