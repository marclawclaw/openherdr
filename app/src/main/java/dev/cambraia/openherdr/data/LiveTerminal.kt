package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.HerdrException
import dev.cambraia.openherdr.protocol.TerminalInput
import dev.cambraia.openherdr.protocol.TerminalLink
import dev.cambraia.openherdr.protocol.TerminalScreen
import dev.cambraia.openherdr.protocol.TerminalSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * A viewer on one terminal: shows its [screen] and sends what the user does straight to its program.
 * A new size attaches again, so herdr-core paints the whole screen for it. The old link stays until the new one is
 * there, or the program would be resized to the computer's window in between.
 */
class LiveTerminal(
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val open: suspend (TerminalSize) -> TerminalLink,
) {
    private val shown = MutableStateFlow<TerminalScreen?>(null)
    val screen: StateFlow<TerminalScreen?> = shown
    private val trouble = MutableStateFlow<String?>(null)
    /** Why there is no link, while it keeps trying. */
    val problem: StateFlow<String?> = trouble
    private val attempts = MutableStateFlow(0)
    private val input = Channel<Pair<TerminalLink, ByteArray>>(Channel.UNLIMITED)
    @Volatile private var link: TerminalLink? = null

    /** Gives the terminal this viewer's size again, after another one took it. */
    fun takeOver() { attempts.value++ }

    /** Attached for as long as it runs. Leaving gives the terminal back the size it had. */
    suspend fun run(sizes: Flow<TerminalSize>): Unit = coroutineScope {
        launch(io) {
            for ((target, bytes) in input) {
                // What was typed for a link that is gone is not sent to the next one: its screen may ask something else.
                if (target === link) try { target.send(bytes) } catch (e: java.io.IOException) { trouble.value = e.message }
            }
        }
        var reader: Job? = null
        var failures = 0
        try {
            combine(sizes, attempts) { size, _ -> size }.collect { size ->
                val next = try { open(size) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    val gone = e is HerdrException && e.code in GONE
                    trouble.value = if (gone) "This terminal has ended" else e.message ?: "Could not open the terminal"
                    if (!gone) launch { retry(++failures) }
                    return@collect
                }
                val old = link
                link = next
                reader?.cancel()
                old?.let { withContext(io) { it.close() } }
                reader = launch {
                    val end = try {
                        runInterruptible(io) { next.follow { shown.value = it; trouble.value = null; failures = 0 } }
                        "The terminal ended or its connection closed"
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message }
                    if (link === next) {
                        link = null
                        trouble.value = end
                        retry(++failures)
                    }
                }
            }
        } finally {
            val last = link
            link = null
            withContext(NonCancellable + io) { last?.close() }
        }
    }

    private suspend fun retry(failures: Int) {
        delay((500L shl failures.coerceAtMost(4)))
        attempts.value++
    }

    private fun send(bytes: ByteArray?): Boolean {
        val target = link ?: return false
        if (bytes == null) return false
        return bytes.isEmpty() || input.trySend(target to bytes).isSuccess
    }

    private val modes get() = screen.value?.modes

    /** False when the terminal has no bytes for the key, or there is no link. */
    fun press(key: String): Boolean = send(modes?.let { TerminalInput.key(key, it) })
    fun type(text: String): Boolean = send(text.toByteArray())
    fun paste(text: String): Boolean = send(modes?.let { TerminalInput.paste(text, it) })
    fun mouse(what: TerminalInput.Mouse, column: Int, row: Int): Boolean = send(modes?.let { TerminalInput.mouse(what, column, row, it) })

    private companion object {
        /** There is nothing to attach to, now or later. */
        val GONE = setOf("not_found", "finished", "machine_unknown")
    }
}
