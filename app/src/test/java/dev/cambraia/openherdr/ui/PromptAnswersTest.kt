package dev.cambraia.openherdr.ui

import dev.cambraia.openherdr.protocol.Agent
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptAnswersTest {
    private fun answers(agent: String?, waitingFor: String? = null) =
        promptAnswers(Agent(paneId = "p", workspaceId = "w", tabId = "t", terminalId = "x", agent = agent, waitingFor = waitingFor))

    @Test fun `Claude is denied with Esc and never offered the letters it ignores`() {
        val expected = listOf("Enter" to listOf("enter"), "Deny" to listOf("esc"))
        assertEquals(expected, answers("claude"))
        assertEquals(expected, answers("claude-code", "approve Bash: touch marker"))
    }

    @Test fun `an apod approval is not answered in Claude's terminal, where Esc would interrupt it`() {
        assertEquals(emptyList<Any>(), answers("claude-code", "apod broker: gh pr create"))
        assertEquals(listOf("Allow once" to listOf("a"), "Deny" to listOf("d")), answers("apod-broker", "work asks: gh pr create"))
    }

    @Test fun `other agents keep y, n and Enter`() {
        val letters = listOf("y" to listOf("y"), "n" to listOf("n"), "Enter" to listOf("enter"))
        listOf("codex", "pi", null).forEach { assertEquals(letters, answers(it)) }
    }
}
