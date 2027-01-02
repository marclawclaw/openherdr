package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.HerdrException
import dev.cambraia.openherdr.protocol.SocketStream
import dev.cambraia.openherdr.protocol.TerminalLink
import dev.cambraia.openherdr.protocol.TerminalSize
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList

/** herdr-core's side of `terminal.attach`, which paints its name and keeps what it gets, in order. */
private class FakeCore(val name: String, private val log: MutableList<String>, private val instance: String = "core") {
    private val toPhone = PipedOutputStream()
    private val fromPhone = PipedInputStream(1 shl 16)
    private val phoneEnd = PipedOutputStream(fromPhone)
    private val phoneInput = PipedInputStream(toPhone, 1 shl 16)
    val stream = object : SocketStream {
        override val input: InputStream = phoneInput
        override val output = phoneEnd
        override fun close() { phoneEnd.close(); phoneInput.close() }
    }

    fun serve() = Thread {
        try {
            val input = DataInputStream(fromPhone)
            while (input.read() != '\n'.code) { }
            toPhone.write("""{"jsonrpc":"2.0","id":0,"result":{"generation":1,"core":{"id":"$instance"}}}""".toByteArray() + '\n'.code.toByte())
            while (true) {
                val head = ByteBuffer.wrap(ByteArray(9).also(input::readFully)).order(ByteOrder.LITTLE_ENDIAN)
                val channel = head.getInt()
                val kind = head.get().toInt()
                val body = ByteArray(head.getInt()).also(input::readFully)
                when {
                    channel == 0 -> {
                        val params = Json.parseToJsonElement(body.decodeToString()).jsonObject.getValue("params").jsonObject
                        log += "$name opens ${params["terminal"]!!.jsonPrimitive.content} ${params["cols"]}x${params["rows"]}"
                        send(0, 0, """{"jsonrpc":"2.0","id":1,"result":{"channel":1}}""".toByteArray())
                        send(1, 0, name.toByteArray())
                    }
                    kind == 0 -> log += "$name gets ${body.decodeToString()}"
                    kind == 1 -> log += "$name may send ${ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN).getInt()}"
                    kind == 2 -> { log += "$name closes"; return@Thread }
                }
            }
        } catch (_: IOException) { }
    }.apply { isDaemon = true; start() }

    fun send(channel: Int, kind: Int, body: ByteArray) {
        toPhone.write(ByteBuffer.allocate(9 + body.size).order(ByteOrder.LITTLE_ENDIAN).putInt(channel).put(kind.toByte()).putInt(body.size).put(body).array())
        toPhone.flush()
    }

    fun drop() = toPhone.close()
    fun link(size: TerminalSize): TerminalLink { serve(); return TerminalLink.open(stream, "core", "t1", size, 1_000) }
}

class LiveTerminalTest {
    private val log = CopyOnWriteArrayList<String>()
    private val cores = CopyOnWriteArrayList<FakeCore>()
    private val live = LiveTerminal { size -> FakeCore("link${cores.size + 1}", log).also { cores += it }.link(size) }
    private val sizes = MutableStateFlow(TerminalSize(45, 38))

    private fun attached(live: LiveTerminal = this.live, test: suspend CoroutineScope.() -> Unit) = runBlocking {
        withTimeout(10_000) {
            val running = launch(Dispatchers.Default) { live.run(sizes) }
            test()
            running.cancelAndJoin()
        }
    }
    private suspend fun shows(text: String) { live.screen.first { it?.text == text } }
    private suspend fun logged(line: String) { while (line !in log) delay(5) }

    @Test fun whatTheProgramCopiesIsPassedOn() = attached {
        shows("link1")
        cores[0].send(1, 0, "\u001b]52;c;aGVsbG8=\u0007".toByteArray())
        assertEquals("hello", live.copied.first())
    }

    @Test fun whatIsTypedReachesTheProgramAndLeavingGivesTheSizeBack() {
        attached {
            shows("link1")
            assertTrue(live.type("ls") && live.press("enter"))
            logged("link1 gets \r")
        }
        assertEquals(listOf("link1 opens t1 45x38", "link1 may send 5", "link1 gets ls", "link1 gets \r"), log.toList().take(4))
        runBlocking { withTimeout(2_000) { logged("link1 closes") } }
    }

    @Test fun aNewSizeOpensItsLinkBeforeTheOldOneCloses() = attached {
        shows("link1")
        sizes.value = TerminalSize(45, 20)
        shows("link2")
        logged("link1 closes")
        assertTrue(log.indexOf("link2 opens t1 45x20") in 0 until log.indexOf("link1 closes"))
        live.type("x")
        logged("link2 gets x")
        assertNull(live.problem.value)
    }

    @Test fun aLostConnectionIsSaidAndOpenedAgainWithoutWhatWasTypedMeanwhile() = attached {
        shows("link1")
        cores[0].drop()
        live.problem.first { it != null }
        assertFalse(live.type("rm -r old"))
        shows("link2")
        live.problem.first { it == null }
        live.type("y")
        logged("link2 gets y")
        assertTrue(log.none { "old" in it })
    }

    @Test fun aWholeLineIsSentOrSaidToBeLost() = attached {
        shows("link1")
        live.submit("make test", secret = false)
        logged("link1 gets make test\r")
        cores[0].drop()
        live.connected.first { !it }
        assertTrue(runCatching { live.submit("lost", secret = false) }.exceptionOrNull() is IOException)
    }

    @Test fun onlyOneLinkIsOpenedAfterManyTries() {
        val opened = CopyOnWriteArrayList<Int>()
        var down = true
        val live = LiveTerminal { size ->
            opened += size.rows
            if (down) throw IOException("no route")
            FakeCore("up", log).link(size)
        }
        attached(live) {
            live.problem.first { it != null }
            repeat(5) { live.takeOver(); delay(20) }
            down = false
            live.takeOver()
            live.connected.first { it }
            val tries = opened.size
            delay(2_000)
            assertEquals(tries, opened.size)
        }
    }

    @Test fun aTerminalThatIsGoneIsNotAskedForAgain() {
        var asked = 0
        val gone = LiveTerminal { asked++; throw HerdrException("not_found", "no terminal t1") }
        attached(gone) {
            assertEquals("This terminal has ended", gone.problem.first { it != null })
            delay(1_500)
        }
        assertEquals(1, asked)
    }

    @Test fun anotherCoreUnderTheSameAddressIsRefused() {
        val other = FakeCore("other", log, instance = "another")
        assertThrows(IOException::class.java) { other.link(TerminalSize(45, 38)) }
        assertTrue(log.isEmpty())
    }
}
