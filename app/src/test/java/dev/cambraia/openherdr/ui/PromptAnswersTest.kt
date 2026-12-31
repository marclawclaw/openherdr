package dev.cambraia.openherdr.ui

import dev.cambraia.openherdr.transcript.TranscriptFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptAnswersTest {
    @Test fun `Claude is denied with Esc and never offered the letters it ignores`() {
        assertEquals(listOf("Enter" to listOf("enter"), "Deny" to listOf("esc")), promptAnswers(TranscriptFormat.Claude))
    }

    @Test fun `other agents keep y, n and Enter`() {
        val letters = listOf("y" to listOf("y"), "n" to listOf("n"), "Enter" to listOf("enter"))
        listOf(TranscriptFormat.Codex, TranscriptFormat.Pi, null).forEach { assertEquals(letters, promptAnswers(it)) }
    }
}
