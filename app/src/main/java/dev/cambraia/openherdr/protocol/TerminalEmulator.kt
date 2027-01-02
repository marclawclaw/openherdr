package dev.cambraia.openherdr.protocol

/** Cells of one style, drawn from [column] on. Text in which a glyph could be wider or narrower than its cell has one cell. */
data class TerminalRun(val column: Int, val columns: Int, val text: String, val style: AnsiStyle)

/** One row of the screen. A cell holds its character with any marks on it, and "" is the second half of a wide one. */
class TerminalRow internal constructor(
    private val cells: Array<String>,
    private val styles: Array<AnsiStyle>,
    /** The text goes on in the next row only because this one was full. */
    val continues: Boolean,
    /** A wide character did not fit in the last cell, which is empty for no other reason. */
    private val gap: Boolean,
) {
    val text: String by lazy { cells.joinToString("").let { if (!continues) it.trimEnd() else if (gap) it.dropLast(1) else it } }

    val runs: List<TerminalRun> by lazy {
        buildList {
            var start = 0
            while (start < cells.size) {
                val style = styles[start]
                var end = start + 1
                if (cells[start].isPlain()) while (end < cells.size && styles[end] == style && cells[end].isPlain()) end++
                else while (end < cells.size && cells[end].isEmpty()) end++
                val text = cells.asList().subList(start, end).joinToString("")
                if (text.isNotBlank() || style.bg != null || style.inverse || style.underline) add(TerminalRun(start, end - start, text, style))
                start = end
            }
        }
    }

    /** The stretches a program set apart with a background, which is how terminal programs draw buttons. */
    val marked: List<TerminalRun> by lazy {
        buildList {
            var start = 0
            while (start < cells.size) {
                val style = styles[start]
                var end = start + 1
                while (end < cells.size && styles[end].bg == style.bg && styles[end].inverse == style.inverse) end++
                val text = cells.asList().subList(start, end).joinToString("").trim()
                if ((style.bg != null || style.inverse) && text.isNotEmpty()) add(TerminalRun(start, end - start, text, style))
                start = end
            }
        }
    }

    private fun String.isPlain() = length == 1 && this[0] in ' '..'~'
}

data class TerminalCursor(val column: Int, val row: Int)

/** What a program asked its terminal for, which decides the bytes that a key, a click or a paste becomes. */
data class TerminalModes(
    val cursorKeys: Boolean = false,
    val pasteMarks: Boolean = false,
    /** The mouse reports the program wants: 0 for none, else the DEC mode (9, 1000, 1002 or 1003). */
    val mouse: Int = 0,
    val sgrMouse: Boolean = false,
    /** Whether Esc and Ctrl with a letter are to be told apart from the control characters they share a byte with. */
    val distinctKeys: Boolean = false,
)

data class TerminalScreen(
    val size: TerminalSize,
    val history: List<TerminalRow>,
    val rows: List<TerminalRow>,
    val cursor: TerminalCursor?,
    /** A full-screen program has the screen, so there is nothing above it to scroll to. */
    val alternate: Boolean,
    val modes: TerminalModes,
) {
    /** All of it as text to copy: a line that was too long for the screen is one line again. */
    val text: String by lazy {
        buildString { (history + rows).forEach { append(it.text); if (!it.continues) append('\n') } }.trimEnd()
    }
}

data class TerminalSize(val columns: Int, val rows: Int)

/**
 * The screen that a program's output makes: the part of xterm that programs use, with SGR styles from [Ansi].
 * It never answers queries, because herdr-core does, and has no resize: a viewer attaches again at the new size and
 * herdr-core paints the whole screen.
 * [copied] gets the text that a program puts on the clipboard (OSC 52). One that asks what is there gets no answer.
 */
class TerminalEmulator(
    private val size: TerminalSize,
    private val keepHistory: Int = 1_000,
    private val copied: (String) -> Unit = {},
) {
    private val columns = size.columns
    private val lines = size.rows

    private class Line(columns: Int) {
        val cells = Array(columns) { " " }
        val styles = Array(columns) { AnsiStyle() }
        var continues = false
            private set
        private var gap = false
        private var copy: TerminalRow? = null
        fun changed() { copy = null }
        fun wrap(on: Boolean, gap: Boolean = false) { continues = on; this.gap = gap; changed() }
        fun row() = copy ?: TerminalRow(cells.copyOf(), styles.copyOf(), continues, gap).also { copy = it }
    }

    private class Saved(val row: Int, val column: Int, val style: AnsiStyle, val graphics: Boolean)

    private var main = MutableList(lines) { Line(columns) }
    private var alternate: MutableList<Line>? = null
    private val grid get() = alternate ?: main
    private val history = ArrayDeque<TerminalRow>()
    private var historyCopy: List<TerminalRow>? = emptyList()

    private var row = 0
    private var column = 0
    /** The last column was written: the next character goes to the next line. */
    private var wrapping = false
    private var style = AnsiStyle()
    private var top = 0
    private var bottom = lines - 1
    private var savedMain = Saved(0, 0, AnsiStyle(), false)
    private var savedAlternate = savedMain
    private var saved
        get() = if (alternate == null) savedMain else savedAlternate
        set(value) = if (alternate == null) savedMain = value else savedAlternate = value
    private var graphics = false
    private var autowrap = true
    private var insert = false
    private var originMode = false
    private var cursorShown = true
    private var modes = TerminalModes()
    private val keyFlags = ArrayDeque<Int>()
    private val tabs = java.util.TreeSet<Int>()
    private var last = ""

    /** Between the two halves of a synchronized update the screen is half drawn. */
    var updating = false
        private set

    init { resetTabs() }

    private enum class State { Ground, Escape, Charset, Skip, Control, Text, TextEscape }
    private var state = State.Ground
    private val params = StringBuilder()
    /** An operating system command (OSC) so far, or null in another text, or one too long to be of use. */
    private var system: StringBuilder? = null
    private var pending = 0
    private var codepoint = 0

    fun screen() = TerminalScreen(
        size, historyCopy ?: history.toList().also { historyCopy = it }, grid.map { it.row() },
        TerminalCursor(column, row).takeIf { cursorShown }, alternate != null, modes,
    )

    fun feed(data: ByteArray, length: Int = data.size) {
        for (i in 0 until length) byte(data[i].toInt() and 0xff)
    }

    private fun byte(b: Int) {
        when {
            b == 0x18 || b == 0x1a -> { state = State.Ground; pending = 0 }
            b == 0x1b -> { pending = 0; state = if (state == State.Text) State.TextEscape else State.Escape }
            state == State.Text -> if (b == 0x07) { state = State.Ground; systemCommand() } else system?.let {
                if (it.length < LONGEST_COMMAND) it.append(b.toChar()) else system = null
            }
            state == State.TextEscape -> if (b == '\\'.code) { state = State.Ground; systemCommand() } else { state = State.Escape; escape(b) }
            b < 0x20 -> { pending = 0; control(b) }
            state == State.Ground -> text(b)
            state == State.Escape -> escape(b)
            state == State.Charset -> { graphics = b == '0'.code; state = State.Ground }
            state == State.Skip -> state = State.Ground
            b >= 0x40 -> { state = State.Ground; command(params.toString(), b.toChar()) }
            else -> if (params.length < 256) params.append(b.toChar())
        }
    }

    private fun text(b: Int) {
        when {
            b < 0x80 -> { pending = 0; if (b != 0x7f) put(b) }
            b and 0xc0 == 0x80 -> if (pending > 0) {
                codepoint = (codepoint shl 6) or (b and 0x3f)
                if (--pending == 0) put(codepoint)
            }
            b and 0xe0 == 0xc0 -> { codepoint = b and 0x1f; pending = 1 }
            b and 0xf0 == 0xe0 -> { codepoint = b and 0x0f; pending = 2 }
            else -> { codepoint = b and 0x07; pending = 3 }
        }
    }

    private fun control(b: Int) {
        when (b) {
            0x08 -> { column = maxOf(0, column - 1); wrapping = false }
            0x09 -> { column = tabs.tailSet(column + 1).firstOrNull() ?: (columns - 1); wrapping = false }
            0x0a, 0x0b, 0x0c -> lineFeed()
            0x0d -> { column = 0; wrapping = false }
        }
    }

    private fun escape(b: Int) {
        state = State.Ground
        when (b.toChar()) {
            '[' -> { params.clear(); state = State.Control }
            ']', 'P', '_', '^', 'X' -> { state = State.Text; system = if (b == ']'.code) StringBuilder() else null }
            '(' -> state = State.Charset
            ')', '*', '+', '-', '.', '/', '#', '%', ' ' -> state = State.Skip
            '7' -> save()
            '8' -> restore()
            'D' -> lineFeed()
            'E' -> { column = 0; lineFeed() }
            'M' -> { wrapping = false; if (row == top) scroll(-1) else row = maxOf(0, row - 1) }
            'H' -> tabs.add(column)
            'c' -> reset()
        }
    }

    /** Of these only a copy matters here: herdr-core reads the titles and the status. */
    private fun systemCommand() {
        val (number, _, encoded) = system?.split(';', limit = 3)?.takeIf { it.size == 3 } ?: return
        system = null
        if (number != "52") return
        val text = try { java.util.Base64.getDecoder().decode(encoded).decodeToString() } catch (_: IllegalArgumentException) { return }
        if (text.isNotEmpty()) copied(text)
    }

    private fun put(code: Int) {
        if (!Character.isValidCodePoint(code) || code in 0xd800..0xdfff || code in 0x80..0x9f) return
        val shown = if (graphics && code in 0x5f..0x7e) GRAPHICS[code - 0x5f].toString() else String(Character.toChars(code))
        val width = cellWidth(code)
        if (width == 0) {
            val at = if (wrapping) column else column - 1
            val line = grid[row]
            val cell = if (at > 0 && line.cells.getOrNull(at) == "") at - 1 else at
            if (cell >= 0 && line.cells[cell].length < 16) { line.cells[cell] += shown; line.changed() }
            return
        }
        if (width > columns) return
        if (autowrap && (wrapping || column + width > columns)) {
            grid[row].wrap(true, gap = !wrapping)
            column = 0
            lineFeed()
        }
        column = minOf(column, columns - width)
        val line = grid[row]
        if (insert) shift(line, column, width)
        clearHalves(line, column, width)
        line.cells[column] = shown
        line.styles[column] = style
        if (width == 2) { line.cells[column + 1] = ""; line.styles[column + 1] = style }
        line.changed()
        last = shown
        wrapping = column + width >= columns
        column = minOf(column + width, columns - 1)
    }

    /** Writing over one half of a wide character leaves no other half behind. */
    private fun clearHalves(line: Line, from: Int, count: Int) {
        if (line.cells.getOrNull(from) == "" && from > 0) line.cells[from - 1] = " "
        if (line.cells.getOrNull(from + count) == "") line.cells[from + count] = " "
    }

    private fun erase(line: Line, from: Int, until: Int) {
        if (from >= until) return
        clearHalves(line, from, until - from)
        line.cells.fill(" ", from, until)
        line.styles.fill(AnsiStyle(bg = style.bg), from, until)
        if (until == columns) line.wrap(false)
        line.changed()
    }

    private fun blank() = Line(columns).also { erase(it, 0, columns) }

    /** Moves the cells from [from] on by [by] columns: to the right when positive. */
    private fun shift(line: Line, from: Int, by: Int) {
        val n = minOf(if (by < 0) -by else by, columns - from)
        clearHalves(line, from, if (by < 0) n else 0)
        val source = if (by < 0) from + n else from
        val target = if (by < 0) from else from + n
        val count = columns - from - n
        line.cells.copyInto(line.cells, target, source, source + count)
        line.styles.copyInto(line.styles, target, source, source + count)
        if (by < 0) erase(line, columns - n, columns) else erase(line, from, from + n)
        if (line.cells[columns - 1].isNotEmpty() && cellWidth(line.cells[columns - 1].codePointAt(0)) == 2) line.cells[columns - 1] = " "
        line.changed()
    }

    private fun lineFeed() {
        wrapping = false
        if (row == bottom) scroll(1) else row = minOf(lines - 1, row + 1)
    }

    /** Scrolls the region up by [by] lines, or down when negative. */
    private fun scroll(by: Int, from: Int = top) {
        repeat(minOf(if (by < 0) -by else by, bottom - from + 1)) {
            if (by > 0) {
                val gone = grid.removeAt(from)
                if (alternate == null && from == 0) remember(gone)
                grid.add(bottom, blank())
            } else {
                grid.removeAt(bottom)
                grid.add(from, blank())
            }
        }
    }

    private fun remember(line: Line) {
        if (keepHistory == 0) return
        if (history.size == keepHistory) history.removeFirst()
        history.addLast(line.row())
        historyCopy = null
    }

    private fun save() { saved = Saved(row, column, style, graphics) }

    private fun restore() {
        row = saved.row
        column = saved.column
        style = saved.style
        graphics = saved.graphics
        wrapping = false
    }

    private fun resetTabs() { tabs.clear(); tabs.addAll(8 until columns step 8) }

    private fun softReset() {
        style = AnsiStyle()
        top = 0
        bottom = lines - 1
        graphics = false
        autowrap = true
        insert = false
        originMode = false
        cursorShown = true
        updating = false
        modes = modes.copy(cursorKeys = false)
        saved = Saved(0, 0, AnsiStyle(), false)
    }

    private fun reset() {
        softReset()
        alternate = null
        main = MutableList(lines) { Line(columns) }
        history.clear()
        historyCopy = null
        modes = TerminalModes()
        keyFlags.clear()
        resetTabs()
        move(0, 0)
    }

    private fun move(toRow: Int, toColumn: Int) {
        row = toRow.coerceIn(0, lines - 1)
        column = toColumn.coerceIn(0, columns - 1)
        wrapping = false
    }

    private fun command(raw: String, final: Char) {
        val prefix = raw.firstOrNull()?.takeIf { it in "<=>?" }
        val kind = raw.lastOrNull()?.takeIf { it in ' '..'/' }
        val body = raw.trimStart('<', '=', '>', '?').trimEnd { it in ' '..'/' }
        fun number(index: Int, default: Int) = body.split(';').getOrNull(index)?.toIntOrNull()?.coerceAtMost(65_535) ?: default
        fun count() = maxOf(1, number(0, 1))
        when {
            prefix == '?' && kind == null && (final == 'h' || final == 'l') -> body.split(';').forEach { mode(it.toIntOrNull() ?: 0, final == 'h') }
            final == 'u' && prefix != null -> keyProtocol(prefix, number(0, 0), number(1, 1))
            kind == '!' && final == 'p' -> softReset()
            prefix != null || kind != null -> Unit
            else -> when (final) {
                'm' -> style = Ansi.applySgr(style, body)
                // A cursor outside the scroll region stops at the screen's edge instead.
                'A' -> move(maxOf(row - count(), if (row >= top) top else 0), column)
                'B', 'e' -> move(minOf(row + count(), if (row <= bottom) bottom else lines - 1), column)
                'C', 'a' -> move(row, column + count())
                'D' -> move(row, column - count())
                'E' -> move(row + count(), 0)
                'F' -> move(row - count(), 0)
                'G', '`' -> move(row, count() - 1)
                'd' -> move((if (originMode) top else 0) + count() - 1, column)
                'H', 'f' -> move((if (originMode) top else 0) + count() - 1, maxOf(1, number(1, 1)) - 1)
                'J' -> eraseScreen(number(0, 0))
                'K' -> when (number(0, 0)) {
                    0 -> erase(grid[row], column, columns)
                    1 -> erase(grid[row], 0, column + 1)
                    2 -> erase(grid[row], 0, columns)
                }
                'L' -> if (row in top..bottom) scroll(-count(), from = row)
                'M' -> if (row in top..bottom) deleteLines(count())
                'P' -> shift(grid[row], column, -count())
                '@' -> shift(grid[row], column, count())
                'X' -> erase(grid[row], column, minOf(columns, column + count()))
                'S' -> scroll(count())
                'T' -> scroll(-count())
                'b' -> if (last.isNotEmpty()) repeat(minOf(count(), columns * lines)) { put(last.codePointAt(0)) }
                'I' -> repeat(minOf(count(), columns)) { control(0x09) }
                'Z' -> repeat(minOf(count(), columns)) { column = tabs.headSet(column).lastOrNull() ?: 0 }
                'g' -> if (number(0, 0) == 3) tabs.clear() else tabs.remove(column)
                'h', 'l' -> if (number(0, 0) == 4) insert = final == 'h'
                'r' -> {
                    val from = count() - 1
                    val to = minOf(number(1, lines).let { if (it == 0) lines else it }, lines) - 1
                    if (from < to) {
                        top = from
                        bottom = to
                        move(if (originMode) top else 0, 0)
                    }
                }
                's' -> save()
                'u' -> restore()
            }
        }
    }

    private fun deleteLines(count: Int) = repeat(minOf(count, bottom - row + 1)) {
        grid.removeAt(row)
        grid.add(bottom, blank())
    }

    private fun eraseScreen(what: Int) {
        when (what) {
            0 -> { erase(grid[row], column, columns); for (i in row + 1 until lines) erase(grid[i], 0, columns) }
            1 -> { for (i in 0 until row) erase(grid[i], 0, columns); erase(grid[row], 0, column + 1) }
            2 -> grid.forEach { erase(it, 0, columns) }
            3 -> { history.clear(); historyCopy = null }
        }
    }

    private fun mode(number: Int, on: Boolean) {
        when (number) {
            1 -> modes = modes.copy(cursorKeys = on)
            6 -> { originMode = on; move(if (on) top else 0, 0) }
            7 -> autowrap = on
            9, 1000, 1002, 1003 -> modes = modes.copy(mouse = if (on) number else 0)
            1006 -> modes = modes.copy(sgrMouse = on)
            25 -> cursorShown = on
            47, 1047, 1049 -> {
                if (on == (alternate != null)) return
                if (on && number == 1049) save()
                alternate = if (on) MutableList(lines) { Line(columns) } else null
                wrapping = false
                if (!on && number == 1049) restore()
            }
            1048 -> if (on) save() else restore()
            2004 -> modes = modes.copy(pasteMarks = on)
            2026 -> updating = on
        }
    }

    /** The kitty keyboard protocol, of which only its first flag changes the keys that a phone has. */
    private fun keyProtocol(prefix: Char, value: Int, how: Int) {
        when (prefix) {
            '>' -> if (keyFlags.size < 16) keyFlags.addLast(value)
            '<' -> repeat(minOf(maxOf(1, value), keyFlags.size)) { keyFlags.removeLast() }
            '=' -> {
                val now = keyFlags.removeLastOrNull() ?: 0
                keyFlags.addLast(when (how) { 2 -> now or value; 3 -> now and value.inv(); else -> value })
            }
        }
        modes = modes.copy(distinctKeys = (keyFlags.lastOrNull() ?: 0) and 1 != 0)
    }

    private companion object {
        /** About 150 KB copied. Android refuses a clipboard that is much larger. */
        const val LONGEST_COMMAND = 200_000
        /** DEC line drawing, from `_` to `~`. */
        const val GRAPHICS = " ◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·"
    }
}

private val WIDE = listOf(
    0x1100..0x115f, 0x231a..0x231b, 0x2329..0x232a, 0x23e9..0x23ec, 0x23f0..0x23f0, 0x23f3..0x23f3, 0x25fd..0x25fe,
    0x2614..0x2615, 0x2648..0x2653, 0x267f..0x267f, 0x2693..0x2693, 0x26a1..0x26a1, 0x26aa..0x26ab, 0x26bd..0x26be,
    0x26c4..0x26c5, 0x26ce..0x26ce, 0x26d4..0x26d4, 0x26ea..0x26ea, 0x26f2..0x26f3, 0x26f5..0x26f5, 0x26fa..0x26fa,
    0x26fd..0x26fd, 0x2705..0x2705, 0x270a..0x270b, 0x2728..0x2728, 0x274c..0x274c, 0x274e..0x274e, 0x2753..0x2755,
    0x2757..0x2757, 0x2795..0x2797, 0x27b0..0x27b0, 0x27bf..0x27bf, 0x2b1b..0x2b1c, 0x2b50..0x2b50, 0x2b55..0x2b55,
    0x2e80..0x303e, 0x3041..0x33ff, 0x3400..0x4dbf, 0x4e00..0xa4cf, 0xa960..0xa97f, 0xac00..0xd7a3, 0xf900..0xfaff,
    0xfe30..0xfe6f, 0xff00..0xff60, 0xffe0..0xffe6, 0x1f004..0x1f004, 0x1f0cf..0x1f0cf, 0x1f18e..0x1f18e,
    0x1f191..0x1f19a, 0x1f200..0x1f320, 0x1f32d..0x1f335, 0x1f337..0x1f37c, 0x1f37e..0x1f393, 0x1f3a0..0x1f3ca,
    0x1f3cf..0x1f3d3, 0x1f3e0..0x1f3f0, 0x1f3f4..0x1f3f4, 0x1f3f8..0x1f43e, 0x1f440..0x1f440, 0x1f442..0x1f4fc,
    0x1f4ff..0x1f53d, 0x1f54b..0x1f54e, 0x1f550..0x1f567, 0x1f57a..0x1f57a, 0x1f595..0x1f596, 0x1f5a4..0x1f5a4,
    0x1f5fb..0x1f64f, 0x1f680..0x1f6c5, 0x1f6cc..0x1f6cc, 0x1f6d0..0x1f6d2, 0x1f6d5..0x1f6d7, 0x1f6dc..0x1f6df,
    0x1f6eb..0x1f6ec, 0x1f6f4..0x1f6fc, 0x1f7e0..0x1f7eb, 0x1f7f0..0x1f7f0, 0x1f90c..0x1f93a, 0x1f93c..0x1f945,
    0x1f947..0x1f9ff, 0x1fa70..0x1faff, 0x20000..0x3fffd,
)

/** How many cells a character takes, by Unicode's East Asian Width: 0 for one that sits on the character before it. */
internal fun cellWidth(code: Int): Int = when {
    code < 0x300 -> 1
    code < 0x1100 || code in 0x200b..0x200f || code in 0xfe00..0xfe0f -> if (Character.getType(code).toByte() in ZERO) 0 else 1
    WIDE.binarySearch { if (code < it.first) 1 else if (code > it.last) -1 else 0 } >= 0 -> 2
    Character.getType(code).toByte() in ZERO -> 0
    else -> 1
}

private val ZERO = setOf(Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT)
