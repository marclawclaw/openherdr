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

    private val file get() = File(folder.root, "openherdr-state.json")
    private fun row() = AppStore(folder.root).state.value.shortcuts.map { it.key }
    private fun save(vararg keys: String) = AppStore(folder.root).setShortcuts(keys.map(::Shortcut))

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
}
