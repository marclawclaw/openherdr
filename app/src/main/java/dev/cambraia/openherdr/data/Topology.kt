package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.Agent
import dev.cambraia.openherdr.protocol.AgentStatus
import dev.cambraia.openherdr.protocol.Pane
import dev.cambraia.openherdr.protocol.TabInfo
import dev.cambraia.openherdr.protocol.Workspace

/** One pane with what is known about it: its agent, if any, and the command in its foreground. */
data class PaneNode(val pane: Pane, val agent: Agent?, val command: String?) {
    val id: String get() = pane.id
    val status: AgentStatus get() = agent?.status ?: pane.status
    val cwd: String? get() = pane.foregroundCwd ?: pane.cwd

    /** The pane's own name, else the agent, else what it runs, else "Shell". */
    val title: String
        get() = pane.label?.takeIf { it.isNotBlank() } ?: agent?.label ?: command?.let(Topology::shortCommand) ?: "Shell"

    /** A second line that adds something the title does not already say. */
    val detail: String?
        get() = when {
            agent != null -> agent.waitingFor ?: agent.title ?: agent.terminalTitle ?: pane.terminalTitle
            command != null && pane.label?.isNotBlank() == true -> command
            else -> pane.terminalTitle?.takeIf { it.isNotBlank() && it != title }
        }
}

data class TabNode(val tab: TabInfo, val panes: List<PaneNode>) {
    /** herdr names unlabeled tabs by their number ("1"); show that as "Tab 1". */
    val title: String
        get() = tab.label.takeIf { it.isNotBlank() && it != tab.number.toString() } ?: "Tab ${tab.number.takeIf { it > 0 } ?: "?"}"
}

/** [worktrees] are the linked git worktrees of the repository this workspace is the main checkout of. */
data class WorkspaceNode(val workspace: Workspace, val tabs: List<TabNode>, val worktrees: List<WorkspaceNode> = emptyList()) {
    val title: String get() = workspace.label.ifBlank { "Workspace ${workspace.number}" }
    val withWorktrees: List<WorkspaceNode> get() = listOf(this) + worktrees
    /** The workspace's own panes only: close plans are checked against them. */
    val panes: List<PaneNode> get() = tabs.flatMap { it.panes }
    val panesWithWorktrees: List<PaneNode> get() = panes + worktrees.flatMap { it.panes }

    /** The most urgent agent status inside, worktrees included, or null when no pane runs an agent. */
    val status: AgentStatus?
        get() = panesWithWorktrees.mapNotNull { it.agent?.status }.minByOrNull { it.attentionRank }
}

/** What the list shows about a session, by kind: a filter searches one of these or all of them. */
enum class FilterField(val label: String) {
    Name("Name"),
    Workspace("Workspace"),
    Tab("Tab"),
    Agent("Agent"),
    Directory("Directory"),
}

/** A null [field] searches every one, and no [statuses] keep them all. */
data class SessionFilter(val text: String = "", val field: FilterField? = null, val statuses: Set<AgentStatus> = emptySet())

object Topology {
    /**
     * Workspace → tab → pane, in herdr's own order. `pane.list` is authoritative for which panes
     * exist; tabs or workspaces missing from their lists (a race between reads) are synthesized
     * so no pane ever disappears from view. Linked worktrees sit inside their main checkout.
     */
    fun build(snapshot: Snapshot): List<WorkspaceNode> {
        val agents = snapshot.agents.associateBy { it.paneId }
        val panesByTab = snapshot.panes.groupBy { it.tabId }
        val tabs = (snapshot.tabs + snapshot.panes
            .filter { pane -> snapshot.tabs.none { it.id == pane.tabId } }
            .distinctBy { it.tabId }
            .map { TabInfo(id = it.tabId, workspaceId = it.workspaceId) })
            .groupBy { it.workspaceId }
        val workspaces = snapshot.workspaces + tabs.keys
            .filter { id -> snapshot.workspaces.none { it.id == id } }
            .map { Workspace(id = it) }

        val nodes = workspaces.sortedBy { it.number }.map { workspace ->
            WorkspaceNode(
                workspace,
                tabs[workspace.id].orEmpty().sortedBy { it.number }.map { tab ->
                    TabNode(tab, panesByTab[tab.id].orEmpty().map { PaneNode(it, agents[it.id], snapshot.commands[it.id]) })
                },
            )
        }
        return nestWorktrees(nodes)
    }

    /** A repository takes the place of its first listed checkout, as in herdr's own sidebar. */
    private fun nestWorktrees(nodes: List<WorkspaceNode>): List<WorkspaceNode> {
        val mains = nodes.filter { it.workspace.worktree?.linked == false }.groupBy { it.workspace.worktree?.repoKey }
        return nodes
            .groupBy { node -> node.workspace.worktree?.takeIf { it.linked }?.let { mains[it.repoKey]?.first() } ?: node }
            .map { (parent, members) -> parent.copy(worktrees = members - parent) }
    }

    /** Blocked agents across all workspaces: pinned above the tree. */
    fun needsYou(tree: List<WorkspaceNode>): List<PaneNode> =
        tree.flatMap { it.panesWithWorktrees }.filter { it.agent?.status == AgentStatus.Blocked }

    fun find(tree: List<WorkspaceNode>, paneId: String): PaneNode? =
        tree.firstNotNullOfOrNull { ws -> ws.panesWithWorktrees.firstOrNull { it.id == paneId } }

    /**
     * Ids of the panes [filter] finds, or null when it has neither text nor statuses. Every term must occur in
     * something the list shows for the pane, its tab, workspace and main checkout included. The tree is left whole
     * because closing and creating act on all of a group, not on the part the filter shows.
     */
    fun matching(tree: List<WorkspaceNode>, filter: SessionFilter, home: String?): Set<String>? {
        val terms = filter.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty() && filter.statuses.isEmpty()) return null
        val fields = filter.field?.let(::listOf) ?: FilterField.entries
        return buildSet {
            fun search(ws: WorkspaceNode, above: String?): Unit = ws.tabs.forEach { tab -> tab.panes.forEach { node ->
                val shown = fields.flatMap { field ->
                    when (field) {
                        // A pane's title and detail already show its command.
                        FilterField.Name -> listOf(node.title, node.detail)
                        FilterField.Workspace -> listOf(above, ws.title)
                        FilterField.Tab -> listOf(tab.title)
                        FilterField.Agent -> listOf(node.agent?.label, node.agent?.agent)
                        FilterField.Directory -> listOf(node.cwd?.let { tilde(it, home) })
                    }
                }.filterNotNull()
                val wanted = filter.statuses.isEmpty() || node.agent?.status in filter.statuses
                if (wanted && terms.all { term -> shown.any { it.contains(term, ignoreCase = true) } }) add(node.id)
            } }
            tree.forEach { ws ->
                search(ws, above = null)
                ws.worktrees.forEach { search(it, above = ws.title) }
            }
        }
    }

    private fun workspaceIds(tree: List<WorkspaceNode>) = tree.flatMap { it.withWorktrees }.map { it.workspace.id }.toSet()

    /** Whether every workspace and worktree of [tree] is folded; tabs do not count. */
    fun allFolded(tree: List<WorkspaceNode>, folded: Collection<String>): Boolean = folded.containsAll(workspaceIds(tree))

    /** [folded] with every workspace and worktree of [tree] added. Tabs keep their folds, so opening one workspace shows its panes. */
    fun foldAll(tree: List<WorkspaceNode>, folded: Collection<String>): Set<String> = folded.toSet() + workspaceIds(tree)

    /** [folded] without anything of [tree], tabs included; ids from other servers stay. */
    fun unfoldAll(tree: List<WorkspaceNode>, folded: Collection<String>): Set<String> =
        folded.toSet() - workspaceIds(tree) - tree.flatMap { it.withWorktrees }.flatMap { it.tabs }.map { it.tab.id }.toSet()

    /** `/usr/bin/node server.js --port 3000` → `node server.js --port 3000`. */
    fun shortCommand(cmdline: String): String {
        val parts = cmdline.trim().split(Regex("\\s+"))
        val head = parts.first().substringAfterLast('/')
        return (listOf(head) + parts.drop(1)).joinToString(" ")
    }

    /** Replaces the home prefix with `~`; other paths are returned unchanged. */
    fun tilde(path: String, home: String?): String = when {
        home.isNullOrEmpty() || home == "/" -> path
        path == home -> "~"
        path.startsWith("$home/") -> "~" + path.removePrefix(home)
        else -> path
    }
}
