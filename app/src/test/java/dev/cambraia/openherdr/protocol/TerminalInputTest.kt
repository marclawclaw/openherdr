package dev.cambraia.openherdr.protocol

import dev.cambraia.openherdr.data.KeyModifier
import dev.cambraia.openherdr.data.Shortcut
import org.junit.Assert.*
import org.junit.Test

class TerminalInputTest {
    private val plain = TerminalModes()
    private fun key(name: String, modes: TerminalModes = plain) = TerminalInput.key(name, modes)?.decodeToString()

    @Test fun everyShortcutThatCanBeChosenHasBytes() {
        val all = Shortcut.Default + KeyModifier.entries.flatMap { modifier ->
            Shortcut.named(modifier) + (' '..'~').mapNotNull { Shortcut.typed(modifier, it) }
        }
        assertEquals(emptyList<String>(), all.filterIsInstance<Shortcut.Key>().map { it.key }.filter { key(it) == null })
    }

    /** keys.txt has the bytes herdr-core 0.1.23 wrote for `terminal.keys`, plain and with the kitty keyboard protocol. */
    @Test fun keysAreTheBytesHerdrCoreSends() {
        javaClass.getResource("/terminal/keys.txt")!!.readText().trim().lines().map { it.split(' ') }.forEach { (name, legacy, distinct) ->
            fun hex(modes: TerminalModes) = TerminalInput.key(name, modes)!!.joinToString("") { "%02x".format(it) }
            assertEquals(name, legacy, hex(plain))
            // A program reads both forms of F1, and a capital letter as it is typed.
            if (name != "f1" && name != "shift+a") assertEquals(name, distinct, hex(plain.copy(distinctKeys = true)))
        }
    }

    @Test fun keysFollowWhatTheProgramAskedFor() {
        assertEquals("\u001b[A", key("up"))
        assertEquals("\u001bOA", key("up", plain.copy(cursorKeys = true)))
        assertEquals("\u0003", key("ctrl+c"))
        assertEquals("\u001b[99;5u", key("ctrl+c", plain.copy(distinctKeys = true)))
        assertEquals("\u001b[27u", key("esc", plain.copy(distinctKeys = true)))
        assertEquals("\r", key("enter", plain.copy(distinctKeys = true)))
        assertNull(key("pageup"))
    }

    @Test fun aPasteCannotPressKeys() {
        assertEquals("a\rb", TerminalInput.paste("a\r\nb", plain).decodeToString())
        val marked = plain.copy(pasteMarks = true)
        assertEquals("\u001b[200~a[201~b\u001b[201~", TerminalInput.paste("a\u001b[201~b\u0003", marked).decodeToString())
    }

    @Test fun clicksGoOnlyToProgramsThatWantThem() {
        fun click(modes: TerminalModes, column: Int = 4) =
            TerminalInput.mouse(TerminalInput.Mouse.Click, column, 2, modes)?.toString(Charsets.ISO_8859_1)
        assertNull(click(plain))
        assertEquals("\u001b[<0;5;3M\u001b[<0;5;3m", click(plain.copy(mouse = 1000, sgrMouse = true)))
        assertEquals("\u001b[M %#\u001b[M#%#", click(plain.copy(mouse = 1000)))
        assertEquals("", click(plain.copy(mouse = 1000), column = 300))
        assertEquals("\u001b[<65;1;1M", TerminalInput.mouse(TerminalInput.Mouse.WheelDown, 0, 0, plain.copy(mouse = 1002, sgrMouse = true))!!.decodeToString())
    }
}
