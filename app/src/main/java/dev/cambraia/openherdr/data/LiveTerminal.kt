package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.HerdrException
import dev.cambraia.openherdr.protocol.TerminalInput
import dev.cambraia.openherdr.protocol.TerminalLink
import dev.cambraia.openherdr.protocol.TerminalScreen
import dev.cambraia.openherdr.protocol.TerminalSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * A viewer on one terminal: shows its [screen] and sends what the user does straight to its program.
 * A new size attaches again, so herdr-core paints the whole screen for it. The old link stays until the new one has
 * painted: no key is lost in between, and the program is not resized to the computer's window.
 */
class LiveTerminal(
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val open: suspend (TerminalSize) -> TerminalLink,
) {
    private class Input(val target: TerminalLink, val bytes: ByteArray, val sent: CompletableDeferred<Unit>? = null)

    private val shown = MutableStateFlow<TerminalScreen?>(null)
    val screen: StateFlow<TerminalScreen?> = shown
    private val current = MutableStateFlow<TerminalLink?>(null)
    /** Whether [screen] is what the terminal shows now, and not what it showed when the link was lost. */
    val connected: Flow<Boolean> = current.map { it != null }.distinctUntilChanged()
    private val trouble = MutableStateFlow<String?>(null)
    /** Why there is no link, while it keeps trying. */
    val problem: StateFlow<String?> = trouble
    private val copies = Channel<String>(Channel.CONFLATED)
    /** What the program puts on the clipboard, which is the phone's while it is shown there. */
    val copied: Flow<String> = copies.receiveAsFlow()
    private val attempts = MutableStateFlow(0)
    private val input = Channel<Input>(Channel.UNLIMITED)

    /** Gives the terminal this viewer's size again, after another one took it. */
    fun takeOver() { attempts.value++ }

    /** Attached for as long as it runs. Leaving gives the terminal back the size it had. */
    suspend fun run(sizes: Flow<TerminalSize>): Unit = coroutineScope {
        launch(io) {
            for (next in input) {
                // What was typed for a link that is gone is not sent to the next one: its screen may ask something else.
                val failure = if (next.target !== current.value) IOException(NOT_CONNECTED)
                    else runCatching { next.target.send(next.bytes) }.exceptionOrNull()
                if (failure == null) next.sent?.complete(Unit) else next.sent?.completeExceptionally(failure)
            }
        }
        var newest: TerminalLink? = null
        var retry: Job? = null
        val failures = AtomicInteger()
        fun failed(why: String?) {
            trouble.value = why ?: "Could not open the terminal"
            retry = launch {
                delay(500L shl failures.incrementAndGet().coerceAtMost(4))
                attempts.value++
            }
        }
        try {
            combine(sizes, attempts) { size, _ -> size }.collect { size ->
                retry?.cancel()
                // One that never painted has nothing to hand over.
                newest?.takeIf { it !== current.value }?.let { withContext(NonCancellable + io) { it.close() } }
                newest = null
                val next = try { open(size) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (e is HerdrException && e.code in GONE) trouble.value = "This terminal has ended" else failed(e.message)
                    return@collect
                }
                newest = next
                launch {
                    val end = try {
                        runInterruptible(io) {
                            next.follow({ copies.trySend(it) }) { screen ->
                                if (current.value !== next) current.getAndUpdate { next }?.close()
                                shown.value = screen
                                trouble.value = null
                                failures.set(0)
                            }
                        }
                        "The terminal ended or its connection closed"
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message }
                    current.compareAndSet(next, null)
                    if (newest === next) failed(end)
                }
            }
        } finally {
            val links = setOfNotNull(current.getAndUpdate { null }, newest)
            withContext(NonCancellable + io) { links.forEach { it.close() } }
        }
    }

    private fun send(bytes: ByteArray?): Boolean {
        val target = current.value ?: return false
        if (bytes == null) return false
        return bytes.isEmpty() || input.trySend(Input(target, bytes)).isSuccess
    }

    private val modes get() = screen.value?.modes

    /** False when the terminal has no bytes for the key, or there is no link. */
    fun press(key: String): Boolean = send(modes?.let { TerminalInput.key(key, it) })
    fun type(text: String): Boolean = send(text.toByteArray())
    fun paste(text: String): Boolean = send(modes?.let { TerminalInput.paste(text, it) })
    fun mouse(what: TerminalInput.Mouse, column: Int, row: Int): Boolean = send(modes?.let { TerminalInput.mouse(what, column, row, it) })

    /** Sends a whole line and Enter. Returns once it was written, and throws when it was not. A [secret] is typed, not pasted. */
    suspend fun submit(text: String, secret: Boolean) {
        val target = current.value
        val modes = modes
        if (target == null || modes == null) throw IOException(NOT_CONNECTED)
        val line = if (secret) text.toByteArray() else TerminalInput.paste(text, modes)
        val sent = CompletableDeferred<Unit>()
        input.trySend(Input(target, line + checkNotNull(TerminalInput.key("enter", modes)), sent))
        sent.await()
    }

    private companion object {
        const val NOT_CONNECTED = "The terminal is not connected"
        /** There is nothing to attach to, now or later. */
        val GONE = setOf("not_found", "finished", "machine_unknown")
    }
}
