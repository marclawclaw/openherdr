package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.Workspace
import dev.cambraia.openherdr.protocol.Worktree
import dev.cambraia.openherdr.transcript.RemoteFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Real repositories, so the answers are compared with git's own. */
class CheckoutsTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var root: File
    private var reachable = true

    private val disk = object : RemoteFiles {
        override val home get() = root.path
        override fun size(path: String) = File(path).takeIf { it.isFile }?.length()
        override fun read(path: String, offset: Long, maxBytes: Int) = File(path).readBytes().drop(offset.toInt()).take(maxBytes).toByteArray()
        override fun list(dir: String) = File(dir).list().orEmpty().sorted()
        override fun realPath(path: String): String {
            if (!reachable) throw java.io.IOException("SSH is gone")
            return File(path).canonicalPath
        }
    }

    private fun git(dir: File, vararg args: String): String {
        val process = ProcessBuilder("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "protocol.file.allow=always", *args)
            .directory(dir).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        check(process.waitFor() == 0) { "git ${args.joinToString(" ")}: $output" }
        return output
    }

    @Before fun repository() {
        root = temp.root.canonicalFile
        val app = File(root, "app").apply { mkdir() }
        git(app, "init", "-q")
        git(app, "commit", "-q", "--allow-empty", "-m", "first")
        git(app, "worktree", "add", "-q", "../app-fix", "-b", "fix")
        File(root, "app-fix/src/deep").mkdirs()
        File(root, "plain").mkdir()
    }

    /** What Herdr desktop concludes from the same folder. */
    private fun asGit(dir: File): Worktree {
        val top = git(dir, "rev-parse", "--path-format=absolute", "--show-toplevel")
        val common = git(dir, "rev-parse", "--path-format=absolute", "--git-common-dir")
        return Worktree(common, linked = common != "$top/.git")
    }

    @Test fun `a main checkout and its worktree name the same repository, as git does`() {
        val main = Checkouts.locate("$root/app", disk)
        val linked = Checkouts.locate("$root/app-fix/src/deep", disk)
        assertEquals(Worktree("$root/app/.git", linked = false), main)
        assertEquals(Worktree("$root/app/.git", linked = true), linked)
        assertEquals(asGit(File(root, "app")), main)
        assertEquals(asGit(File(root, "app-fix/src/deep")), linked)
    }

    @Test fun `a space opened through a symlink joins the same repository`() {
        java.nio.file.Files.createSymbolicLink(File(root, "link").toPath(), File(root, "app").toPath())
        assertEquals(Worktree("$root/app/.git", linked = false), Checkouts.locate("$root/link", disk))
    }

    @Test fun `a submodule is not a worktree of the repository around it`() {
        val outer = File(root, "outer").apply { mkdir() }
        git(outer, "init", "-q")
        git(outer, "submodule", "add", "-q", "$root/app", "sub")
        val sub = Checkouts.locate("$root/outer/sub", disk)
        assertEquals(asGit(File(outer, "sub")), sub)
        assertEquals("$root/outer/.git/modules/sub", sub?.repoKey)
    }

    @Test fun `a folder outside any repository has no checkout`() {
        assertNull(Checkouts.locate("$root/plain", disk))
    }

    @Test fun `lookups arrive later and a failed one is tried again`() = runBlocking {
        var clock = 0L
        val checkouts = Checkouts(disk) { clock }
        val folder = "$root/app"
        val changed = CompletableDeferred<Unit>()
        val following = launch { checkouts.follow(Dispatchers.IO) { changed.complete(Unit) } }
        reachable = false
        assertEquals(emptyMap<String, Worktree>(), checkouts.of(setOf(folder)))
        kotlinx.coroutines.delay(200)
        assertEquals(false, changed.isCompleted)
        reachable = true
        clock = 120_000
        checkouts.of(setOf(folder))
        withTimeout(5_000) { changed.await() }
        assertEquals(mapOf(folder to Worktree("$root/app/.git", linked = false)), checkouts.of(setOf(folder)))
        following.cancel()
    }

    @Test fun `spaces nest by checkout on this server only, and never across backends`() {
        val folders = mapOf("/s/app" to Worktree("/s/app/.git", false), "/s/fix" to Worktree("/s/app/.git", true))
        val spaces = listOf(
            Workspace("a", 1, "app", folder = "/s/app"), Workspace("b", 2, "fix", folder = "/s/fix"),
            Workspace("c", 3, "node / fix", folder = "/s/fix"),
        )
        val core = Snapshot(workspaces = spaces, spaceTargets = mapOf(
            "a" to SpaceTarget(null, "a"), "b" to SpaceTarget(null, "b"), "c" to SpaceTarget("node", "c")))
        val desktop = core.copy(workspaces = core.onCheckouts { folders.filterKeys(it::contains) })
            .qualified(BackendId("p", BackendKind.Core, "x"))
        val terminal = Snapshot(workspaces = listOf(Workspace("w1", 4, "tui fix", worktree = Worktree("/s/app/.git", true))))
            .qualified(BackendId("p", BackendKind.Tui, "y"))
        val tree = Topology.build(Snapshot(workspaces = desktop.workspaces + terminal.workspaces))
        assertEquals(
            listOf("app" to listOf("fix"), "node / fix" to emptyList(), "tui fix" to emptyList()),
            tree.map { ws -> ws.title to ws.worktrees.map { it.title } },
        )
    }
}
