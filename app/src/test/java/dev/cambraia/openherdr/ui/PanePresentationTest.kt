package dev.cambraia.openherdr.ui

import dev.cambraia.openherdr.data.BackendKind
import dev.cambraia.openherdr.protocol.AgentStatus
import dev.cambraia.openherdr.protocol.PaneRead
import org.junit.Assert.assertEquals
import org.junit.Test

class PanePresentationTest {
    @Test fun chatAndItsBackgroundTerminalReadsCannotAcknowledgeCoreTurn() {
        val read = PaneRead("pane", "last output")
        assertEquals(null, LoadedTurn.fromRead(read, 2, inTerminalView = false))
        assertEquals(LoadedTurn("pane", 2), LoadedTurn.fromRead(read, 2, inTerminalView = true))
    }

    @Test fun onlyAFinishedAgentCanBeMarkedAsUnread() {
        for (backend in BackendKind.entries) {
            assertEquals(listOf(AgentStatus.Idle, AgentStatus.Done), AgentStatus.entries.filter { canMarkUnread(it, backend, 1) })
            assertEquals("a plain shell", false, canMarkUnread(null, backend, 1))
        }
        assertEquals("a core terminal before its first turn", false, canMarkUnread(AgentStatus.Idle, BackendKind.Core, 0))
        assertEquals("Herdr's terminal server has no turns", true, canMarkUnread(AgentStatus.Idle, BackendKind.Tui, null))
    }

    @Test fun failedReadBackgroundAndStaleContentLeaveTurnUnseen() {
        val acknowledged = mutableListOf<Long>()
        fun render(loaded: LoadedTurn?, resumed: Boolean, pane: String = "opened") {
            loaded.visibleTurn(pane, 2, resumed)?.let(acknowledged::add)
        }
        render(null, true) // read failed, no content to present
        render(LoadedTurn("opened", 2), false)
        render(LoadedTurn("opened", 1), true)
        render(LoadedTurn("other", 2), true)
        assertEquals(emptyList<Long>(), acknowledged)
        render(LoadedTurn("opened", 2), true)
        assertEquals(listOf(2L), acknowledged)
    }
}
