package dev.cambraia.openherdr.ui

import dev.cambraia.openherdr.protocol.Agent
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptAnswersTest {
    private val prompt = " Do you want to proceed?\n ❯ 1. Yes\n   2. No\n\n Esc to cancel · Tab to amend\n"
    private fun answers(agent: String?, screen: String = prompt) =
        promptAnswers(Agent(paneId = "p", workspaceId = "w", tabId = "t", terminalId = "x", agent = agent), screen)

    @Test fun `Claude is denied with Esc and never offered the letters it ignores`() {
        val expected = listOf("Enter" to listOf("enter"), "Deny" to listOf("esc"))
        assertEquals(expected, answers("claude"))
        assertEquals(expected, answers("claude-code", "\n│ ❯ 2. Yes, and do not ask again │\n│   3. No │"))
    }

    @Test fun `Claude gets no keys while something else holds it up, because Esc would interrupt it`() {
        for (screen in listOf("", "✻ Running gh pr create…\n❯ \n esc to interrupt", "❯ 1. Yes, as I said\n✻ Running gh pr create…\n❯ "))
            assertEquals(screen, emptyList<Any>(), answers("claude-code", screen))
    }

    @Test fun `other agents keep y, n and Enter`() {
        val letters = listOf("y" to listOf("y"), "n" to listOf("n"), "Enter" to listOf("enter"))
        listOf("codex", "pi", null).forEach { assertEquals(letters, answers(it)) }
    }
}
