package dev.cambraia.openherdr.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cambraia.openherdr.protocol.Ansi

/**
 * Terminal output made to fit a phone. The PC's terminal is wider, so a rule across it would wrap onto several lines:
 * [rules] are the offsets of lines that held one and now hold only its label, if any, for the UI to draw to the edge.
 * [prompts] are the messages the user sent to Claude.
 */
internal data class TerminalPage(val text: AnnotatedString, val rules: List<Int>, val prompts: List<IntRange>)

private val RULE = Regex("""\s*[─━╌]{12,}(?:( .*\S) [─━╌]+)?\s*""")

internal fun terminalPage(source: AnnotatedString, claude: Boolean): TerminalPage {
    val rules = mutableListOf<Int>()
    val prompts = mutableListOf<IntRange>()
    var promptStart = -1
    var afterRule = false
    val text = buildAnnotatedString {
        var start = 0
        source.text.split('\n').forEachIndexed { index, line ->
            val rule = RULE.matchEntire(line)
            // Claude marks each message with ❯ and indents its other lines. Under a rule, ❯ is the input box.
            val continues = promptStart >= 0 && line.startsWith("  ") && line.isNotBlank() && !line.trimStart().startsWith('⎿')
            if (promptStart >= 0 && !continues) {
                prompts += promptStart until length
                promptStart = -1
            }
            if (index > 0) append('\n')
            if (claude && !afterRule && line.startsWith("❯ ") && line.length > 2) promptStart = length
            if (rule == null) append(source.subSequence(start, start + line.length))
            else {
                rules += length
                rule.groups[1]?.let { append(source.subSequence(start + it.range.first + 1, start + it.range.last + 1)) }
            }
            afterRule = rule != null
            start += line.length + 1
        }
        if (promptStart >= 0) prompts += promptStart until length
    }
    return TerminalPage(text, rules, prompts)
}

/** Claude's mode line: Android has no glyph for ⏵ and draws ⏸ as an orange emoji. Geist Mono has ▶ and ║. */
internal fun String.drawable() = replace('⏵', '▶').replace('⏸', '║')

/** Terminal output with its ANSI colors, on a fixed dark terminal background. */
@Composable
fun TerminalText(raw: String, modifier: Modifier = Modifier, ansi: Boolean = true, claude: Boolean = false) {
    // With colors, Claude already sets its user's messages apart.
    val page = remember(raw, ansi, claude) {
        terminalPage(raw.drawable().let { if (ansi) Ansi.parse(it).toAnnotated() else AnnotatedString(it) }, claude && !ansi)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    SelectionContainer(modifier) {
        Text(
            page.text,
            color = Terminal.foreground, fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp,
            // Two columns, where Claude's own text starts, so a wrapped line stays under it.
            style = TextStyle(textIndent = TextIndent(restLine = 14.4.sp)),
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().drawBehind {
                val lines = layout?.takeIf { it.layoutInput.text == page.text } ?: return@drawBehind
                val pad = 8.dp.toPx()
                page.prompts.forEach { prompt ->
                    val top = lines.getLineTop(lines.getLineForOffset(prompt.first)) - pad / 2
                    val bottom = lines.getLineBottom(lines.getLineForOffset(prompt.last)) + pad / 2
                    drawRoundRect(Graphite.highest, Offset(-pad, top), Size(size.width + 2 * pad, bottom - top), CornerRadius(pad))
                }
                page.rules.forEach { offset ->
                    val line = lines.getLineForOffset(offset)
                    val y = (lines.getLineTop(line) + lines.getLineBottom(line)) / 2
                    val label = lines.getLineRight(line)
                    drawLine(Terminal.dim, Offset(if (label > 0f) label + pad else 0f, y), Offset(size.width, y), 1.dp.toPx())
                }
            },
        )
    }
}
