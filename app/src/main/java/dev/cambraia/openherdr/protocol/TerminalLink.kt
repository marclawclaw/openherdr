package dev.cambraia.openherdr.protocol

import kotlinx.serialization.json.*
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A program's raw output and its input, over herdr-core's `terminal.attach`. Blocking. */
class TerminalLink private constructor(
    private val stream: SocketStream,
    private val input: InputStream,
    private val size: TerminalSize,
    private val channel: Int,
) : AutoCloseable {
    @Volatile private var closed = false

    /** Shows each new state of the screen until the terminal or the connection ends. [copied]: as [TerminalEmulator]'s. */
    fun follow(copied: (String) -> Unit = {}, show: (TerminalScreen) -> Unit) {
        val emulator = TerminalEmulator(size, copied = copied)
        var drawn = System.nanoTime()
        while (!closed) {
            val frame = try { readFrame(input) } catch (e: IOException) { if (closed) return else throw e }
            if (frame.channel != channel) continue
            when (frame.kind) {
                DATA -> {
                    emulator.feed(frame.body)
                    write(stream, channel, CREDIT, words(frame.body.size))
                    // A program that was killed halfway never says that its update is complete.
                    if (!emulator.updating || System.nanoTime() - drawn > 500_000_000) {
                        drawn = System.nanoTime()
                        show(emulator.screen())
                    }
                }
                CLOSE -> return
            }
        }
    }

    fun send(bytes: ByteArray) = write(stream, channel, DATA, bytes)

    /** Says goodbye first, which gives the terminal back the size of the viewer it had before. */
    override fun close() {
        if (closed) return
        closed = true
        runCatching { write(stream, channel, CLOSE, ByteArray(0)) }
        stream.close()
    }

    private class Frame(val channel: Int, val kind: Int, val body: ByteArray)

    companion object {
        private const val DATA = 0
        private const val CREDIT = 1
        private const val CLOSE = 2
        private const val LARGEST = 16 * 1024 * 1024

        internal fun open(stream: SocketStream, instance: String, address: String, size: TerminalSize, history: Int): TerminalLink {
            stream.output.write(CoreProtocol.request(0, "hello", buildJsonObject {
                put("generation", 1)
                put("framed", true)
            }).toByteArray())
            stream.output.flush()
            val input = BufferedInputStream(stream.input)
            val hello = CoreProtocol.result(readLine(input), 0)
            require(hello["generation"] == JsonPrimitive(1)) { "Unsupported core generation" }
            // As for every other request: another core could have a different program under this address.
            if ((hello["core"] as? JsonObject)?.string("id") != instance) throw IOException("Core instance changed")
            write(stream, 0, DATA, CoreProtocol.request(1, "terminal.attach", buildJsonObject {
                put("terminal", address)
                put("cols", size.columns)
                put("rows", size.rows)
                put("history", history)
            }).trimEnd().toByteArray())
            while (true) {
                val frame = readFrame(input)
                if (frame.channel != 0) continue
                val channel = (CoreProtocol.result(frame.body.decodeToString(), 1)["channel"] as? JsonPrimitive)?.intOrNull
                    ?: throw IOException("Missing terminal channel")
                return TerminalLink(stream, input, size, channel)
            }
        }

        private fun readLine(input: InputStream): String {
            val line = java.io.ByteArrayOutputStream()
            while (true) {
                when (val b = input.read()) {
                    -1 -> throw EOFException("Core closed the connection")
                    '\n'.code -> return line.toString("UTF-8")
                    else -> line.write(b)
                }
            }
        }

        private fun words(value: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

        private fun readFrame(input: InputStream): Frame {
            val head = ByteBuffer.wrap(readFully(input, 9)).order(ByteOrder.LITTLE_ENDIAN)
            val channel = head.getInt()
            val kind = head.get().toInt()
            val length = head.getInt()
            if (length !in 0..LARGEST) throw IOException("Invalid frame from core")
            return Frame(channel, kind, readFully(input, length))
        }

        private fun readFully(input: InputStream, count: Int): ByteArray {
            val bytes = ByteArray(count)
            try { DataInputStream(input).readFully(bytes) } catch (_: EOFException) { throw EOFException("Core closed the connection") }
            return bytes
        }

        private fun write(stream: SocketStream, channel: Int, kind: Int, body: ByteArray) {
            val frame = ByteBuffer.allocate(9 + body.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(channel).put(kind.toByte()).putInt(body.size).put(body).array()
            // Credit comes from the reader and keys from the user.
            synchronized(stream) {
                stream.output.write(frame)
                stream.output.flush()
            }
        }
    }
}
