package dev.cambraia.openherdr.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalPageTest {
    /** `hc read` of Claude Code 2.1.358 in a terminal 104 columns wide, with later replies left out. */
    private val screen = checkNotNull(javaClass.getResource("/herdr-core/claude-screen.txt")).readText()

    private fun page(text: String, claude: Boolean = true) = terminalPage(AnnotatedString(text), claude)
    private fun TerminalPage.prompts() = prompts.map { text.text.substring(it) }

    @Test fun `finds what the user typed, whole, and not the input box`() {
        val prompts = page(screen).prompts()
        assertEquals(2, prompts.size)
        assertTrue(prompts[0].startsWith("❯ Does the size check") && prompts[0].endsWith("\n  old one off."))
        assertEquals("❯ ok, keep it", prompts[1])
        assertEquals(emptyList<String>(), page("────────────────────\n❯ Try \"fix the tests\"\n────────────────────").prompts())
    }

    @Test fun `a message ends at Claude's note under it, or with the text`() {
        assertEquals(listOf("❯ hello"), page("❯ hello\n  ⎿  Not logged in").prompts())
        assertEquals(listOf("❯ hello\n  there"), page("❯ hello\n  there").prompts())
    }

    @Test fun `other programs keep their prompt sign`() {
        assertEquals(emptyList<String>(), page("❯ ls\n  a  b", claude = false).prompts())
    }

    @Test fun `rules become empty lines and everything else stays`() {
        val page = page(screen)
        assertEquals(2, page.rules.size)
        assertFalse(page.text.text.contains("────────────"))
        assertTrue(page.rules.all { page.text.text[it] == '\n' })
        assertEquals(screen.lines().map { if (it.startsWith("────")) "" else it }, page.text.text.lines())
    }

    @Test fun `a rule keeps its label, and tables are not rules`() {
        val page = page("─".repeat(80) + " [work] devops ─\n❯\n┌──────────────┐")
        assertEquals("[work] devops\n❯\n┌──────────────┐", page.text.text)
        assertEquals(listOf(0), page.rules)
    }

    @Test fun `the dashed lines around a command waiting for permission are rules`() {
        val dashes = "╌".repeat(123)
        val page = page(" Create approved.txt\n\n$dashes\n touch approved.txt\n$dashes\n\n Do you want to proceed?")
        assertEquals(" Create approved.txt\n\n\n touch approved.txt\n\n\n Do you want to proceed?", page.text.text)
        assertEquals(2, page.rules.size)
    }
}
