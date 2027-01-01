package dev.cambraia.openherdr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun reopened() = AppStore(folder.root).state.value

    @Test
    fun `the compact setting survives reopening, on and off`() {
        AppStore(folder.root).setCompact(true)
        assertTrue(reopened().compact)
        AppStore(folder.root).setCompact(false)
        assertFalse(reopened().compact)
    }

    @Test
    fun `a file from before the compact setting keeps its profiles and pins`() {
        folder.newFile("openherdr-state.json").writeText(
            """{"profiles":[{"id":"p1","name":"pc","host":"10.0.0.2","user":"dev"}],"pins":{"10.0.0.2":{"keyType":"ssh-ed25519","keyBase64":"AAAA"}}}""",
        )
        val state = reopened()
        assertFalse(state.compact)
        assertEquals(listOf("p1"), state.profiles.map { it.id })
        assertEquals(setOf("10.0.0.2"), state.pins.keys)
    }

    @Test
    fun `unread marks survive reopening`() {
        AppStore(folder.root).updateUnread { it + ("pane" to 7L) }
        assertEquals(mapOf("pane" to 7L), reopened().unread)
        AppStore(folder.root).updateUnread { it - "pane" }
        assertEquals(emptyMap<String, Long>(), reopened().unread)
    }

    private val file get() = File(folder.root, "openherdr-state.json")
    private fun row() = AppStore(folder.root).state.value.shortcuts.map { (it as Shortcut.Key).key }
    private fun save(vararg keys: String) = AppStore(folder.root).setShortcuts(keys.map(Shortcut::Key))

    @Test
    fun `a state file from before shortcuts keeps its servers and gets the default row`() {
        file.writeText("""{"profiles":[{"id":"p1","name":"Home PC","host":"10.0.0.2","user":"dev"}]}""")
        assertEquals(listOf("enter", "y", "n", "1", "2", "3", "up", "down", "tab", "shift+tab", "space", "esc", "ctrl+c"), row())
        val store = AppStore(folder.root)
        assertEquals("Home PC", store.state.value.profiles.single().name)
        store.upsert(store.state.value.profiles.single().copy(name = "Office"))
        assertFalse("an untouched row follows later defaults", "shortcuts" in file.readText())
    }

    @Test
    fun `a changed row survives a restart, each shortcut once`() {
        save("ctrl+c", "shift+y", "ctrl+c", "\\")
        assertEquals(listOf("ctrl+c", "shift+y", "\\"), row())
    }

    @Test
    fun `an emptied row stays empty`() {
        save()
        assertEquals(emptyList<String>(), row())
    }

    @Test
    fun `a row saved before buttons could hold text keeps its keys and the servers`() {
        file.writeText("""{"profiles":[{"id":"p1","name":"Home PC","host":"10.0.0.2","user":"dev"}],"shortcuts":["ctrl+r","1","\\"]}""")
        assertEquals(listOf("ctrl+r", "1", "\\"), row())
        assertEquals("Home PC", AppStore(folder.root).state.value.profiles.single().name)
    }

    @Test
    fun `text buttons survive a restart among the keys`() {
        val row = listOf(
            Shortcut.Key("enter"),
            Shortcut.Text("enter"),
            Shortcut.Text("Review \"this\"\nand run the tests", name = "Review"),
            Shortcut.Text("git commit -m ", send = false),
        )
        AppStore(folder.root).setShortcuts(row)
        assertEquals(row, AppStore(folder.root).state.value.shortcuts)
    }
}
