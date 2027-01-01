package dev.cambraia.openherdr.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun assertReadable(what: String, text: Color, on: Color) =
        contrast(text, on).let { assertTrue("$what has contrast $it", it >= 4.5f) }

    @Test
    fun `status colors stay readable as text`() {
        for ((name, color) in mapOf("needs you" to Graphite.needsYou, "working" to Graphite.working, "done" to Graphite.done, "good" to Graphite.good))
            for (surface in listOf(Graphite.page, Graphite.surface, Graphite.raised, Graphite.high)) assertReadable(name, color, surface)
        // The tinted labels on a session's card.
        for ((name, color) in mapOf("working" to Graphite.working, "done" to Graphite.done))
            assertReadable("$name label", color, color.copy(alpha = 0.16f).compositeOver(Graphite.raised))
    }
}
