package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.Worktree
import dev.cambraia.openherdr.transcript.RemoteFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The git checkout of each desktop space's folder. Herdr desktop asks git itself and stores nothing,
 * so this reads the same answer from git's own files. Lookups run apart from the board's refresh,
 * which must not wait for SFTP. A folder found on a checkout is not looked up again on this connection.
 */
internal class Checkouts(private val files: RemoteFiles, private val now: () -> Long = System::currentTimeMillis) {
    private val known = ConcurrentHashMap<String, Worktree>()
    private val wanted = Channel<Set<String>>(Channel.CONFLATED)

    /** What is known now; unknown folders are left to [follow]. */
    fun of(folders: Set<String>): Map<String, Worktree> {
        wanted.trySend(folders - known.keys)
        return folders.mapNotNull { folder -> known[folder]?.let { folder to it } }.toMap()
    }

    /** Looks folders up until cancelled, calling [changed] when some turned out to be checkouts. */
    suspend fun follow(io: CoroutineDispatcher, changed: () -> Unit) {
        val missed = mutableMapOf<String, Long>()
        for (folders in wanted) {
            missed.keys.retainAll(folders)
            var found = false
            for (folder in folders) {
                if (missed[folder]?.let { now() - it < RETRY_MS } == true) continue
                val checkout = try {
                    withContext(io) { locate(folder, files) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (checkout == null) missed[folder] = now() else { known[folder] = checkout; found = true }
            }
            if (found) changed()
        }
    }

    companion object {
        private const val RETRY_MS = 60_000L
        private const val MAX_POINTER_BYTES = 4096

        /**
         * `git rev-parse --show-toplevel --git-common-dir` without running git. A main checkout has a
         * `.git` folder. A linked worktree has a `.git` file naming its git folder, whose `commondir`
         * leads to the repository's.
         */
        fun locate(folder: String, files: RemoteFiles): Worktree? {
            var top = files.realPath(folder)
            while (true) {
                val dotGit = "${top.trimEnd('/')}/.git"
                if (files.size(dotGit) != null) {
                    val target = files.line(dotGit).takeIf { it.startsWith("gitdir:") }?.removePrefix("gitdir:")?.trim() ?: return null
                    val gitDir = files.realPath(resolve(top, target))
                    val common = "$gitDir/commondir".takeIf { files.size(it) != null }?.let { files.realPath(resolve(gitDir, files.line(it))) }
                    return Worktree(common ?: gitDir, linked = true)
                }
                if (files.size("$dotGit/HEAD") != null) return Worktree(dotGit, linked = false)
                if (top == "/" || '/' !in top) return null
                top = top.substringBeforeLast('/').ifEmpty { "/" }
            }
        }

        private fun RemoteFiles.line(path: String) = read(path, 0, MAX_POINTER_BYTES).decodeToString().trimEnd('\n', '\r')
        private fun resolve(base: String, path: String) = if (path.startsWith('/')) path else "$base/$path"
    }
}
