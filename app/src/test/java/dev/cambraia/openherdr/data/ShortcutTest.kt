package dev.cambraia.openherdr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(labels, labels.mapValues { Shortcut.Key(it.key).label })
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
        val row = listOf("a", "b", "c").map(Shortcut::Key)
        fun moved(key: String, by: Int) = row.moved(Shortcut.Key(key), by).joinToString("") { it.label }
        assertEquals("bac", moved("b", -1))
        assertEquals("acb", moved("b", 1))
        assertEquals("abc", moved("a", -1))
        assertEquals("abc", moved("c", 1))
        assertEquals("abc", moved("x", 1))
    }

    @Test
    fun `a text button shows its name, or the first line of its text`() {
        assertEquals("git status", Shortcut.text("\n git status \ngit diff", "", send = true)?.label)
        assertEquals("Tests", Shortcut.text("./gradlew test", " Tests ", send = true)?.label)
        assertEquals("one that waits to be finished says so", "git commit -m…", Shortcut.text("git commit -m ", " ", send = false)?.label)
    }

    @Test
    fun `text that is sent is trimmed, and text to finish keeps its spaces`() {
        assertEquals("ls -la\npwd", Shortcut.text(" ls -la\npwd\n", "", send = true)?.text)
        assertEquals("git commit -m ", Shortcut.text("git commit -m ", "", send = false)?.text)
        assertNull(Shortcut.text(" \n", "Name", send = true))
    }

    @Test
    fun `no text interrupts`() {
        assertFalse(Shortcut.text("ctrl+c", "", send = true)!!.interrupts)
    }

    @Test
    fun `inserted text follows the draft and keeps its spaces`() {
        assertEquals("git commit -m ", Drafts.insert("", "git commit -m "))
        assertEquals("sudo git commit -m ", Drafts.insert("sudo", "git commit -m "))
        assertEquals("sudo git", Drafts.insert("sudo ", "git"))
    }
}
