package dev.cambraia.openherdr.protocol

import org.junit.Assert.*
import org.junit.Test

class TerminalEmulatorTest {
    private val phone = TerminalSize(48, 30)
    private fun screen(output: String, size: TerminalSize = TerminalSize(10, 3)) =
        TerminalEmulator(size).also { it.feed(output.toByteArray()) }.screen()
    private fun rows(output: String) = screen(output).rows.map { it.text }

    /** What programs wrote through herdr-core, against what herdr-core says their screen shows. */
    @Test fun realProgramsLookAsHerdrCoreSaysTheyDo() {
        for (program in listOf("broker", "vim", "less", "htop", "shell")) {
            val output = javaClass.getResource("/terminal/$program.bin")!!.readBytes()
            val expected = javaClass.getResource("/terminal/$program.txt")!!.readText().trimEnd().lines().joinToString("\n") { it.trimEnd() }
            val emulator = TerminalEmulator(phone)
            // Frames end anywhere, in the middle of a character or a sequence too.
            output.toList().chunked(7).forEach { emulator.feed(it.toByteArray()) }
            val shown = emulator.screen()
            // On the main screen herdr-core counts a wrapped line as one, so it says more than fits.
            assertEquals(program, expected, if (shown.alternate) shown.text else shown.text.takeLast(expected.length))
        }
    }

    @Test fun theBrokersButtonsAreMarkedAndItWantsClicks() {
        val emulator = TerminalEmulator(phone)
        emulator.feed(javaClass.getResource("/terminal/broker.bin")!!.readBytes())
        val screen = emulator.screen()
        assertTrue(screen.modes.mouse != 0 && screen.modes.sgrMouse && screen.alternate)
        val buttons = screen.rows.flatMap { it.marked }.map { it.text }
        assertTrue(buttons.toString(), "[a Allow once]" in buttons && "d Deny" in buttons)
        assertTrue(screen.rows.flatMap { it.runs }.any { it.style.fg != null })
    }

    @Test fun linesThatScrollOffAreHistoryOnlyOnTheMainScreen() {
        val main = screen("1\r\n2\r\n3\r\n4\r\n5")
        assertEquals(listOf("1", "2"), main.history.map { it.text })
        assertEquals("1\n2\n3\n4\n5", main.text)
        val program = screen("old\u001b[?1049h1\r\n2\r\n3\r\n4")
        assertEquals(emptyList<TerminalRow>(), program.history)
        assertEquals(listOf("old", "", ""), rows("old\u001b[?1049h1\r\n2\r\n3\r\n4\u001b[?1049l"))
    }

    @Test fun aFullLastColumnWrapsOnlyWithTheNextCharacter() {
        assertEquals(listOf("0123456789", "x", ""), rows("0123456789\r\nx"))
        assertEquals(listOf("0123456789", "ab", ""), rows("0123456789ab"))
    }

    @Test fun wideCharactersTakeTwoCellsAndNeverLeaveHalfOfOne() {
        val row = screen("a中b").rows[0]
        assertEquals(listOf(0, 1, 3), row.runs.map { it.column })
        assertEquals("a b", screen("a中\u001b[3Gb").rows[0].text.replace("  ", " "))
        assertEquals(listOf("123456789", "中", ""), rows("123456789中"))
        assertEquals("e\u0301x", rows("e\u0301x")[0])
    }

    @Test fun scrollRegionsKeepTheRestOfTheScreen() {
        assertEquals(listOf("b", "", "c"), rows("a\r\nb\r\nc\u001b[1;2r\u001b[2;1H\n"))
        assertEquals(listOf("a", "", "b"), rows("a\r\nb\r\nc\u001b[2;1H\u001b[L"))
        assertEquals(listOf("a", "c", ""), rows("a\r\nb\r\nc\u001b[2;1H\u001b[M"))
        assertEquals(listOf("", "a", "b"), rows("a\r\nb\r\nc\u001b[H\u001bM"))
    }

    @Test fun titlesAndQueriesNeverReachTheScreen() {
        assertEquals("ab", rows("a\u001b]0;title\u0007\u001bP+q544e\u001b\\\u001b[c\u001b[6n\u001b[>4;2mb")[0])
        assertEquals("ab", rows("a\u001b]7501;state=blocked\u001b\\b")[0])
        assertNull(screen("\u001b[?25l").cursor)
    }

    @Test fun aProgramCanCopyButNeverReadsTheClipboard() {
        fun copied(output: String) = buildList { TerminalEmulator(phone, copied = ::add).feed(output.toByteArray()) }
        // "gh pr merge ✓", ended both ways that programs end it.
        assertEquals(listOf("gh pr merge ✓", "gh pr merge ✓"), copied("\u001b]52;c;Z2ggcHIgbWVyZ2Ug4pyT\u0007on\u001b]52;;Z2ggcHIgbWVyZ2Ug4pyT\u001b\\"))
        for (other in listOf("52;c;?", "52;c;", "52;c", "52;c;%%%", "0;52;c;aGk=", "8;;aGk=", "52;c;" + "aGk=".repeat(100_000)))
            assertEquals(other.take(20), emptyList<String>(), copied("\u001b]$other\u0007"))
        assertEquals("another kind of text", emptyList<String>(), copied("\u001bP52;c;aGk=\u001b\\"))
        assertEquals("cut off", emptyList<String>(), copied("\u001b]52;c;aGk=\u0018\u0007"))
    }

    @Test fun whatAProgramLeavesBehindDoesNotReachTheShell() {
        assertEquals(listOf("$ x", "", ""), rows("$ \u001b[?1049h\u001b[3;5H\u001b7\u001b[?1049lx"))
        val emulator = TerminalEmulator(TerminalSize(10, 3))
        emulator.feed("\u001b[?1000h\u001b[?1002h\u001b[?1000l\u001b[?2026h\u001bcx".toByteArray())
        assertEquals(0, emulator.screen().modes.mouse)
        assertFalse(emulator.updating)
    }

    @Test fun hostileOutputStaysOnTheScreen() {
        val emulator = TerminalEmulator(TerminalSize(5, 2))
        val random = java.util.Random(7)
        val pieces = listOf("\u001b[", "\u001b]", "\u001b", ";", "99999999999", "0", "-1", "?1049", "?6", "中", "\u0301", "\n", "\t", "x") +
            "ABCDEFGHJKLMPSTXZ@abdfghlmrsu`\\".map { it.toString() }
        repeat(60_000) { emulator.feed(pieces[random.nextInt(pieces.size)].toByteArray()) }
        val noise = ByteArray(60_000).also(random::nextBytes)
        emulator.feed(noise)
        val screen = emulator.screen()
        assertEquals(2, screen.rows.size)
        assertTrue(screen.history.size <= 1_000)
        screen.rows.forEach { row -> assertTrue(row.runs.all { it.column + it.columns <= 5 }) }
    }
}
