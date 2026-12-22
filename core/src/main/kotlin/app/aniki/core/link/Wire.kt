package app.aniki.core.link

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32

class LinkException(message: String) : IOException(message)

internal class Frame(val type: Int, val body: ByteArray)

/** Sends and receives frames: a mark, a type, a length, a checksum and the body. */
internal class Wire(input: InputStream, output: OutputStream) {
    private val input = DataInputStream(BufferedInputStream(input, 32 * 1024))
    private val output = DataOutputStream(BufferedOutputStream(output, 32 * 1024))

    fun send(type: Int, body: ByteArray = ByteArray(0)) {
        output.writeShort(MARK)
        output.writeByte(type)
        output.writeInt(body.size)
        output.writeInt(checksum(type, body))
        output.write(body)
        output.flush()
    }

    fun receive(): Frame {
        if (input.readUnsignedShort() != MARK) throw LinkException("the other side is out of step")
        val type = input.readUnsignedByte()
        val size = input.readInt()
        val expected = input.readInt()
        if (size !in 0..LIMIT) throw LinkException("a frame of $size bytes")
        val body = ByteArray(size)
        input.readFully(body)
        if (checksum(type, body) != expected) throw LinkException("a damaged frame")
        return Frame(type, body)
    }

    fun receive(type: Int): ByteArray {
        val frame = receive()
        if (frame.type != type) throw LinkException("expected frame $type, got ${frame.type}")
        return frame.body
    }

    private fun checksum(type: Int, body: ByteArray): Int = CRC32().apply {
        update(type)
        update(body)
    }.value.toInt()

    companion object {
        private const val MARK = 0x414B
        private const val LIMIT = 16 * 1024 * 1024

        const val HELLO = 1
        const val WELCOME = 2
        const val PING = 3
        const val PONG = 4
        const val LIVES = 5
        const val ROWS = 6
        const val STORED = 7
        const val BYE = 8
    }
}
