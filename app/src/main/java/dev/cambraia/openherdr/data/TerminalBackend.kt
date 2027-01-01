package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder

enum class BackendKind(val title: String, val managesLayout: Boolean, val ansi: Boolean) {
    Tui("Terminal", true, true), Core("Desktop", false, false)
}

internal fun escapeId(value: String): String = URLEncoder.encode(value, "UTF-8")
internal fun unescapeId(value: String): String = URLDecoder.decode(value, "UTF-8")

/** Screen, notification and draft IDs round-trip without assigning meaning to a server's ID syntax. */
@kotlinx.serialization.Serializable
data class BackendId(val profile: String, val kind: BackendKind, val instance: String) {
    fun key(type: String, raw: String) = listOf(escapeId(profile), kind.name, escapeId(instance), type, escapeId(raw)).joinToString("/")
    companion object {
        fun parse(key: String, type: String): Pair<BackendId, String> {
            val parts = key.split('/')
            require(parts.size == 5 && parts[3] == type) { "Invalid $type reference" }
            return BackendId(unescapeId(parts[0]), BackendKind.valueOf(parts[1]), unescapeId(parts[2])) to unescapeId(parts[4])
        }
    }
}

internal fun Snapshot.qualified(id: BackendId): Snapshot {
    fun pane(raw: String) = id.key("pane", raw)
    fun tab(raw: String) = id.key("tab", raw)
    fun workspace(raw: String) = id.key("space", raw)
    return copy(
        panes = panes.map { it.copy(id = pane(it.id), tabId = tab(it.tabId), workspaceId = workspace(it.workspaceId)) },
        tabs = tabs.map { it.copy(id = tab(it.id), workspaceId = workspace(it.workspaceId)) },
        workspaces = workspaces.map { ws ->
            ws.copy(id = workspace(ws.id), worktree = ws.worktree?.let { it.copy(repoKey = id.key("repo", it.repoKey)) })
        },
        agents = agents.map { it.copy(paneId = pane(it.paneId), tabId = tab(it.tabId), workspaceId = workspace(it.workspaceId),
            terminalId = id.key("terminal", it.terminalId)) },
        commands = commands.mapKeys { pane(it.key) },
        spaceTargets = spaceTargets.mapKeys { workspace(it.key) },
        shellTargets = shellTargets.mapKeys { tab(it.key) },
        turns = turns.mapKeys { pane(it.key) },
        backends = setOf(id),
    )
}

/**
 * Herdr's terminal server has no request that makes an agent unseen, so this phone keeps those marks: pane key to the
 * agent's `state_change_seq` at the time. The agent's next state change ends the mark.
 */
interface UnreadStore {
    val unread: Map<String, Long>
    fun updateUnread(change: (Map<String, Long>) -> Map<String, Long>)
}

private fun Agent.keeps(mark: Long?) = mark == stateChangeSeq && (status == AgentStatus.Idle || status == AgentStatus.Done)

internal fun Snapshot.withUnread(marks: Map<String, Long>): Snapshot =
    copy(agents = agents.map { if (it.keeps(marks[it.paneId])) it.copy(status = AgentStatus.Done) else it })

/** [marks] without those that this snapshot of [id] ended; marks of other servers stay. */
internal fun Snapshot.liveUnread(id: BackendId, marks: Map<String, Long>): Map<String, Long> {
    val agents = agents.associateBy { it.paneId }
    return marks.filter { (pane, mark) -> BackendId.parse(pane, "pane").first != id || agents[pane]?.keeps(mark) == true }
}

internal interface TerminalBackend {
    val id: BackendId
    suspend fun snapshot(): Snapshot
    fun events(agents: Set<String>): Flow<Unit>
    suspend fun read(address: String, lines: Int): PaneRead
    suspend fun submit(address: String, text: String)
    suspend fun keys(address: String, keys: List<String>)
    suspend fun closePane(address: String, confirmed: Set<String>)
    /** Whether [attach] works, or only [read]. */
    val live: Boolean get() = false
    suspend fun attach(address: String, size: TerminalSize): TerminalLink = throw IOException("No live view of this terminal")
}

internal class TuiBackend(override val id: BackendId, val client: HerdrClient) : TerminalBackend {
    override suspend fun snapshot(): Snapshot {
        val agents = client.agents()
        val workspaces = client.workspaces()
        val tabs = client.tabs()
        val panes = client.panes()
        val commands = panes.filter { it.agent == null }.associate { pane ->
            pane.id to runCatching { client.processInfo(pane.id).command }.getOrNull()
        }
        return Snapshot(agents, workspaces, tabs, panes, commands)
    }
    override fun events(agents: Set<String>) = client.subscribe(agents).map { Unit }
    override suspend fun read(address: String, lines: Int) = client.read(address, lines, ansi = id.kind.ansi)
    override suspend fun submit(address: String, text: String) = client.submit(address, text)
    override suspend fun keys(address: String, keys: List<String>) = client.sendKeys(address, keys)
    override suspend fun closePane(address: String, confirmed: Set<String>) = client.closePane(address)
}
