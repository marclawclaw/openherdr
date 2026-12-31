package dev.cambraia.openherdr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppStoreTest {
    @get:Rule val folder = TemporaryFolder()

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
