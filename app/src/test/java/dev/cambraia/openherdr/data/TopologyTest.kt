package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.Agent
import dev.cambraia.openherdr.protocol.AgentStatus
import dev.cambraia.openherdr.protocol.Pane
import dev.cambraia.openherdr.protocol.TabInfo
import dev.cambraia.openherdr.protocol.Workspace
import dev.cambraia.openherdr.protocol.Worktree
import dev.cambraia.openherdr.ui.describePanes
import dev.cambraia.openherdr.ui.expandHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shaped like the live session the feature was built against: agents in w1, a tunnel in w3. */
class TopologyTest {
    private fun pane(id: String, tab: String, agent: String? = null, label: String? = null, cwd: String = "/home/user/app") =
        Pane(id = id, workspaceId = id.substringBefore(':'), tabId = tab, agent = agent, label = label, cwd = cwd, foregroundCwd = cwd)

    private fun agent(id: String, tab: String, status: AgentStatus, name: String = "claude") =
        Agent(paneId = id, workspaceId = id.substringBefore(':'), tabId = tab, terminalId = "t", status = status, agent = name, terminalTitle = "Fix login")

    private val snapshot = Snapshot(
        agents = listOf(agent("w1:p1", "w1:t1", AgentStatus.Working), agent("w1:p2", "w1:t2", AgentStatus.Blocked, "pi")),
        workspaces = listOf(Workspace("w3", number = 2, label = "redapro"), Workspace("w1", number = 1, label = "~")),
        tabs = listOf(
            TabInfo("w1:t2", "w1", number = 2, label = "PI"),
            TabInfo("w1:t1", "w1", number = 1, label = "1"),
            TabInfo("w3:t1", "w3", number = 1, label = "tunnel"),
        ),
        panes = listOf(
            pane("w1:p1", "w1:t1", agent = "claude"),
            pane("w1:p2", "w1:t2", agent = "pi"),
            pane("w3:p1", "w3:t1"),
            pane("w3:p2", "w3:t1", cwd = "/home/user"),
        ),
        commands = mapOf("w3:p1" to "just qa-tunnel", "w3:p2" to null),
        home = "/home/user",
        loaded = true,
    )

    @Test
    fun `workspaces and tabs follow herdr's numbering and plain panes are included`() {
        val tree = Topology.build(snapshot)
        assertEquals(listOf("~", "redapro"), tree.map { it.title })
        assertEquals(listOf("Tab 1", "PI"), tree[0].tabs.map { it.title })
        assertEquals(listOf("w3:p1", "w3:p2"), tree[1].tabs.single().panes.map { it.id })
    }

    @Test
    fun `plain panes are named by their command, or Shell at the prompt`() {
        val tunnel = Topology.build(snapshot)[1].tabs.single().panes
        assertEquals("just qa-tunnel", tunnel[0].title)
        assertNull(tunnel[0].agent)
        assertEquals("Shell", tunnel[1].title)
    }

    @Test
    fun `an explicit pane name wins and the command moves to the detail line`() {
        val named = snapshot.copy(panes = snapshot.panes.map { if (it.id == "w3:p1") it.copy(label = "tunnel") else it })
        val node = Topology.find(Topology.build(named), "w3:p1")!!
        assertEquals("tunnel", node.title)
        assertEquals("just qa-tunnel", node.detail)
    }

    @Test
    fun `what a program waits for takes the detail line`() {
        val agent = snapshot.agents.first().copy(title = "Fix the login", waitingFor = "git push waits for an approval")
        assertEquals("git push waits for an approval", PaneNode(snapshot.panes.first(), agent, null).detail)
    }

    @Test
    fun `agents keep their status and the workspace reports the most urgent one`() {
        val tree = Topology.build(snapshot)
        assertEquals(AgentStatus.Blocked, tree[0].status)
        assertNull(tree[1].status)
        assertEquals(listOf("w1:p2"), Topology.needsYou(tree).map { it.id })
        assertEquals("Fix login", Topology.find(tree, "w1:p1")!!.detail)
    }

    @Test
    fun `a pane whose tab or workspace is not listed yet still appears`() {
        val racing = snapshot.copy(panes = snapshot.panes + pane("w9:p1", "w9:t1"))
        val tree = Topology.build(racing)
        assertEquals(listOf("w9:p1"), tree.single { it.workspace.id == "w9" }.panes.map { it.id })
        assertEquals("Tab ?", tree.single { it.workspace.id == "w9" }.tabs.single().title)
    }

    private fun checkout(number: Int, label: String, repo: String? = null, linked: Boolean = false) =
        Workspace("w$number", number, label, worktree = repo?.let { Worktree("/src/$it/.git", linked) })

    /** The workspaces of a real herdr session, with a blocked agent in one of apollo's worktrees. */
    private val checkouts = Snapshot(
        workspaces = listOf(
            checkout(1, "zebra-fix", "zebra", linked = true), checkout(2, "plain"),
            checkout(3, "apollo-fix", "apollo", linked = true), checkout(4, "apollo", "apollo"),
            checkout(5, "apollo-feat"), checkout(6, "zebra-feat"),
            checkout(7, "newone", "apollo", linked = true), checkout(8, "zebra", "zebra"), checkout(9, "apollo2"),
        ),
        panes = listOf(pane("w4:p1", "w4:t1", agent = "claude"), pane("w7:p1", "w7:t1", agent = "claude")),
        agents = listOf(agent("w4:p1", "w4:t1", AgentStatus.Working), agent("w7:p1", "w7:t1", AgentStatus.Blocked)),
    )

    private fun shape(tree: List<WorkspaceNode>) = tree.map { ws -> ws.title to ws.worktrees.map { it.title } }

    @Test
    fun `linked worktrees sit in their main checkout, at the place of the repository's first workspace`() {
        assertEquals(
            listOf(
                "zebra" to listOf("zebra-fix"), "plain" to emptyList(), "apollo" to listOf("apollo-fix", "newone"),
                "apollo-feat" to emptyList(), "zebra-feat" to emptyList(), "apollo2" to emptyList(),
            ),
            shape(Topology.build(checkouts)),
        )
    }

    @Test
    fun `a blocked agent in a worktree shows on the main checkout without joining its own panes`() {
        val tree = Topology.build(checkouts)
        val apollo = tree.single { it.title == "apollo" }
        assertEquals(AgentStatus.Blocked, apollo.status)
        assertEquals(listOf("w4:p1"), apollo.panes.map { it.id })
        assertEquals(listOf("w7:p1"), Topology.needsYou(tree).map { it.id })
        assertEquals("w7:p1", Topology.find(tree, "w7:p1")?.id)
    }

    @Test
    fun `a worktree without its main checkout and a second main checkout stay at the top`() {
        val workspaces = listOf(
            checkout(1, "orphan", "zebra", linked = true), checkout(2, "main", "apollo"),
            checkout(3, "again", "apollo"), checkout(4, "fix", "apollo", linked = true),
        )
        assertEquals(
            listOf("orphan" to emptyList(), "main" to listOf("fix"), "again" to emptyList()),
            shape(Topology.build(Snapshot(workspaces = workspaces))),
        )
    }

    private fun matching(text: String, from: Snapshot = snapshot, field: FilterField? = null) =
        Topology.matching(Topology.build(from), SessionFilter(text, field), from.home)

    @Test
    fun `a filter finds panes by anything the list shows for them`() {
        assertEquals("workspace", setOf("w3:p1", "w3:p2"), matching("redapro"))
        assertEquals("tab", setOf("w3:p1", "w3:p2"), matching("tunnel"))
        assertEquals("title", setOf("w3:p2"), matching("shell"))
        assertEquals("agent title", setOf("w1:p1", "w1:p2"), matching("login"))
        assertEquals("command", setOf("w3:p1"), matching("just"))
        assertEquals("directory", setOf("w1:p1", "w1:p2", "w3:p1"), matching("~/app"))
        assertEquals("directory as the list writes it", emptySet<String>(), matching("/home/user"))
    }

    @Test
    fun `renamed panes are still found by their agent and command`() {
        val named = snapshot.copy(
            agents = snapshot.agents.map { if (it.paneId == "w1:p1") it.copy(name = "reviewer") else it },
            panes = snapshot.panes.map { if (it.id == "w1:p1" || it.id == "w3:p1") it.copy(label = "renamed") else it },
        )
        assertEquals(setOf("w1:p1", "w3:p1"), matching("renamed", named))
        assertEquals(setOf("w1:p1"), matching("reviewer", named))
        assertEquals(setOf("w1:p1"), matching("claude", named))
        assertEquals(setOf("w3:p1"), matching("qa-tunnel", named))
    }

    @Test
    fun `a filter ignores case and needs every term, each anywhere`() {
        assertEquals(setOf("w3:p1", "w3:p2"), matching("RedaPRO"))
        assertEquals(setOf("w1:p1", "w1:p2"), matching("fix LOGIN"))
        assertEquals(setOf("w3:p1"), matching("  just \t redapro "))
        assertEquals(setOf("w1:p1"), matching("login claude"))
        assertEquals(emptySet<String>(), matching("redapro claude"))
    }

    @Test
    fun `one term does not run from one text into the next`() {
        listOf("redaprotunnel", "tunneljust", "claudefix", "login~/app").forEach { assertEquals(it, emptySet<String>(), matching(it)) }
    }

    @Test
    fun `a worktree is found by its own name and by its main checkout's`() {
        assertEquals(setOf("w7:p1"), matching("newone", checkouts))
        assertEquals(setOf("w4:p1", "w7:p1"), matching("apollo", checkouts))
    }

    @Test
    fun `a blank filter filters nothing and an unknown one finds nothing`() {
        assertNull(matching(""))
        assertNull(matching("  \t"))
        assertEquals(emptySet<String>(), matching("nowhere"))
    }

    /** A main checkout with a worktree beside a plain workspace, each with one tab. */
    private val foldable = Topology.build(Snapshot(
        workspaces = listOf(checkout(1, "apollo", "apollo"), checkout(2, "fix", "apollo", linked = true), checkout(3, "plain")),
        panes = listOf(pane("w1:p1", "w1:t1"), pane("w2:p1", "w2:t1"), pane("w3:p1", "w3:t1")),
    ))

    @Test
    fun `fold all folds workspaces and worktrees and leaves tab folds and other servers alone`() {
        assertEquals(setOf("w1", "w2", "w3"), Topology.foldAll(foldable, emptyList()))
        assertEquals(setOf("w1", "w2", "w3", "w1:t1", "other"), Topology.foldAll(foldable, listOf("w1:t1", "other", "w3")))
    }

    @Test
    fun `everything is folded only once each workspace and worktree is`() {
        assertFalse(Topology.allFolded(foldable, emptyList()))
        assertFalse("worktree open", Topology.allFolded(foldable, listOf("w1", "w3", "w1:t1", "w2:t1", "w3:t1")))
        assertTrue("tabs do not count", Topology.allFolded(foldable, listOf("w1", "w2", "w3", "other")))
    }

    @Test
    fun `unfold all opens workspaces, worktrees and tabs of this server only`() {
        val folded = listOf("w1", "w2", "w3", "w1:t1", "w2:t1", "other", "other:t1")
        assertEquals(setOf("other", "other:t1"), Topology.unfoldAll(foldable, folded))
    }

    /** Each field's word is in that field of one session and in no other field of any. */
    private val worded = Snapshot(
        workspaces = listOf(Workspace("w1", number = 1, label = "harbor"), Workspace("w2", number = 2, label = "plain")),
        tabs = listOf(TabInfo("w1:t1", "w1", number = 1, label = "logs"), TabInfo("w2:t1", "w2", number = 1, label = "notes")),
        panes = listOf(
            pane("w1:p1", "w1:t1", agent = "codex", label = "deploy", cwd = "/home/user/billing"),
            pane("w2:p1", "w2:t1", cwd = "/srv"),
        ),
        agents = listOf(agent("w1:p1", "w1:t1", AgentStatus.Working, "codex")),
        home = "/home/user",
    )

    @Test
    fun `a filter on one field finds only what that field shows`() {
        val words = mapOf(
            "deploy" to FilterField.Name, "login" to FilterField.Name, "harbor" to FilterField.Workspace,
            "logs" to FilterField.Tab, "codex" to FilterField.Agent, "~/billing" to FilterField.Directory,
        )
        assertEquals(FilterField.entries.toSet(), words.values.toSet())
        words.forEach { (word, home) ->
            FilterField.entries.forEach { field ->
                assertEquals("$word in $field", if (field == home) setOf("w1:p1") else emptySet(), matching(word, worded, field))
            }
            assertEquals("$word anywhere", setOf("w1:p1"), matching(word, worded))
        }
    }

    @Test
    fun `a filter on one field needs every term in that field`() {
        assertEquals(setOf("w1:p1"), matching("login deploy", worded, FilterField.Name))
        assertEquals(setOf("w1:p1"), matching("deploy harbor", worded))
        assertEquals(emptySet<String>(), matching("deploy harbor", worded, FilterField.Name))
        assertEquals(emptySet<String>(), matching("deploy harbor", worded, FilterField.Workspace))
    }

    @Test
    fun `a filter on the workspace finds a worktree by its main checkout`() {
        assertEquals(setOf("w4:p1", "w7:p1"), matching("apollo", checkouts, FilterField.Workspace))
        assertEquals(setOf("w7:p1"), matching("apollo newone", checkouts, FilterField.Workspace))
        assertEquals(emptySet<String>(), matching("apollo", checkouts, FilterField.Tab))
    }

    @Test
    fun `a field without text filters nothing`() {
        FilterField.entries.forEach { assertNull(it.label, matching(" ", field = it)) }
    }

    @Test
    fun `a filter on statuses finds the agents in any of them`() {
        val tree = Topology.build(checkouts)
        fun found(text: String, vararg statuses: AgentStatus) =
            Topology.matching(tree, SessionFilter(text, statuses = statuses.toSet()), checkouts.home)
        assertEquals(setOf("w7:p1"), found("", AgentStatus.Blocked))
        assertEquals(setOf("w4:p1"), found("", AgentStatus.Working))
        assertEquals(setOf("w4:p1", "w7:p1"), found("", AgentStatus.Blocked, AgentStatus.Working))
        assertEquals("text and status together", setOf("w7:p1"), found("apollo", AgentStatus.Blocked))
        assertEquals("text of another status", emptySet<String>(), found("newone", AgentStatus.Working))
        assertEquals(emptySet<String>(), found("", AgentStatus.Done))
    }

    @Test
    fun `a filter on done finds the agent that finished`() {
        val finished = checkouts.copy(agents = checkouts.agents.map { if (it.paneId == "w4:p1") it.copy(status = AgentStatus.Done) else it })
        assertEquals(setOf("w4:p1"), Topology.matching(Topology.build(finished), SessionFilter(statuses = setOf(AgentStatus.Done)), null))
    }

    @Test
    fun `a filter on statuses leaves out plain terminals`() {
        val done = Snapshot(panes = listOf(pane("w1:p1", "w1:t1").copy(status = AgentStatus.Done)))
        assertEquals(emptySet<String>(), Topology.matching(Topology.build(done), SessionFilter(statuses = setOf(AgentStatus.Done)), null))
    }

    @Test
    fun `paths under home are shown with a tilde`() {
        assertEquals("~/app", Topology.tilde("/home/user/app", "/home/user"))
        assertEquals("~", Topology.tilde("/home/user", "/home/user"))
        assertEquals("/home/username/x", Topology.tilde("/home/username/x", "/home/user"))
        assertEquals("/tmp", Topology.tilde("/tmp", null))
        assertEquals("/etc", Topology.tilde("/etc", "/"))
    }

    @Test
    fun `commands drop the directory of the program only`() {
        assertEquals("node server.js --port 3000", Topology.shortCommand("/usr/bin/node server.js --port 3000"))
        assertEquals("just qa-tunnel", Topology.shortCommand("just qa-tunnel"))
    }

    @Test
    fun `typed directories expand the home tilde`() {
        assertEquals("/home/user/app", expandHome("~/app", "/home/user"))
        assertEquals("/home/user", expandHome("~", "/home/user"))
        assertEquals("/srv", expandHome("/srv", "/home/user"))
        assertNull(expandHome("", "/home/user"))
        assertEquals("~/app", expandHome("~/app", null))
    }

    @Test
    fun `close confirmations list what each pane is and where`() {
        val tunnel = Topology.build(snapshot)[1].panes
        assertEquals(listOf("just qa-tunnel · ~/app", "Shell · ~"), describePanes(tunnel, "/home/user"))
    }
}
