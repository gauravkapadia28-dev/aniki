package app.aniki.core

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

object Zlib {
    fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream(bytes.size / 2 + 16)
            val buffer = ByteArray(4096)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /** Refuses to grow past [limit], so a damaged body can't fill the memory. */
    fun inflate(bytes: ByteArray, limit: Int = 64 * 1024 * 1024): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream(bytes.size * 4)
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                require(count > 0 || inflater.finished()) { "damaged zlib data" }
                out.write(buffer, 0, count)
                require(out.size() <= limit) { "zlib data larger than $limit bytes" }
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
