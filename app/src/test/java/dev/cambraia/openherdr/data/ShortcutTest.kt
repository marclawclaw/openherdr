package dev.cambraia.openherdr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutTest {
    private fun typed(modifier: KeyModifier, chars: String) = chars.map { Shortcut.typed(modifier, it)?.key }

    @Test
    fun `labels read like the keys`() {
        val labels = mapOf(
            "enter" to "Enter", "y" to "y", "1" to "1", "/" to "/", "up" to "↑", "left" to "←", "tab" to "Tab",
            "shift+tab" to "⇧Tab", "space" to "Space", "esc" to "Esc", "backspace" to "Backspace", "f5" to "F5",
            "shift+y" to "Y", "ctrl+c" to "Ctrl+C", "alt+b" to "Alt+B", "alt+1" to "Alt+1", "ctrl+up" to "Ctrl+↑",
        )
        assertEquals(labels, labels.mapValues { Shortcut(it.key).label })
    }

    @Test
    fun `only ctrl+c interrupts`() {
        assertEquals(listOf("Ctrl+C"), Shortcut.Default.filter { it.interrupts }.map { it.label })
    }

    @Test
    fun `typed characters become keys that both servers accept`() {
        assertEquals(listOf("a", "z", "0", "9", "`", "\\", "/"), typed(KeyModifier.None, "az09`\\/"))
        assertEquals(listOf("ctrl+a", "ctrl+z", "ctrl+b"), typed(KeyModifier.Ctrl, "azB"))
        assertEquals(listOf("alt+a", "alt+b", "alt+0"), typed(KeyModifier.Alt, "aB0"))
        assertEquals(listOf("shift+a", "shift+b"), typed(KeyModifier.Shift, "aB"))
    }

    @Test
    fun `a typed capital keeps its case`() {
        assertEquals("shift+y", Shortcut.typed(KeyModifier.None, 'Y')?.key)
    }

    @Test
    fun `characters the servers refuse or read as another key are not offered`() {
        for (char in "!?:+éÉİ ") assertNull("$char", Shortcut.typed(KeyModifier.None, char))
        for (char in "iImM1-é") assertNull("ctrl $char", Shortcut.typed(KeyModifier.Ctrl, char))
        for (char in "-/é") assertNull("alt $char", Shortcut.typed(KeyModifier.Alt, char))
        for (char in "1-é") assertNull("shift $char", Shortcut.typed(KeyModifier.Shift, char))
    }

    @Test
    fun `function keys are offered without a modifier only`() {
        assertEquals(
            listOf("enter", "tab", "space", "esc", "backspace", "up", "down", "left", "right",
                "f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10", "f11", "f12"),
            Shortcut.named(KeyModifier.None).map { it.key },
        )
        assertEquals(
            listOf("ctrl+enter", "ctrl+tab", "ctrl+space", "ctrl+esc", "ctrl+backspace", "ctrl+up", "ctrl+down", "ctrl+left", "ctrl+right"),
            Shortcut.named(KeyModifier.Ctrl).map { it.key },
        )
    }

    @Test
    fun `moving stops at the ends`() {
        val row = listOf("a", "b", "c").map(::Shortcut)
        fun moved(key: String, by: Int) = row.moved(Shortcut(key), by).joinToString("") { it.key }
        assertEquals("bac", moved("b", -1))
        assertEquals("acb", moved("b", 1))
        assertEquals("abc", moved("a", -1))
        assertEquals("abc", moved("c", 1))
        assertEquals("abc", moved("x", 1))
    }
}
