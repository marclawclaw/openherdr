package dev.cambraia.openherdr.protocol

/** The bytes a terminal sends its program for what the user does, as xterm writes them. */
object TerminalInput {
    private const val ESC = "\u001b"
    private val MODIFIERS = mapOf("" to 1, "shift+" to 2, "alt+" to 3, "ctrl+" to 5)
    private val CONTROLS = mapOf("enter" to 13, "tab" to 9, "esc" to 27, "space" to 32, "backspace" to 127)
    private val ARROWS = mapOf("up" to 'A', "down" to 'B', "right" to 'C', "left" to 'D')
    private val FUNCTION = listOf("OP", "OQ", "OR", "OS", "[15~", "[17~", "[18~", "[19~", "[20~", "[21~", "[23~", "[24~")
        .withIndex().associate { (i, code) -> "f${i + 1}" to code }

    /**
     * A key by the name that `terminal.keys` gives it, such as `enter`, `ctrl+c` or `y`, as the bytes that herdr-core
     * sends for it. Null for a key it does not know.
     */
    fun key(name: String, modes: TerminalModes): ByteArray? {
        val base = name.substringAfterLast('+')
        val modifier = MODIFIERS[name.removeSuffix(base)] ?: return null
        val control = CONTROLS[base]
        return when {
            base in ARROWS -> when {
                modifier > 1 -> "$ESC[1;$modifier${ARROWS[base]}"
                else -> ESC + (if (modes.cursorKeys) 'O' else '[') + ARROWS[base]
            }
            base in FUNCTION -> if (modifier > 1) null else ESC + FUNCTION[base]
            control != null -> control(control, modifier, modes.distinctKeys)
            base.length != 1 -> null
            modifier == 1 -> base
            modifier == 2 -> base.uppercase()
            modes.distinctKeys -> "$ESC[${base[0].code};${modifier}u"
            modifier == 3 -> ESC + base
            else -> if (base[0] in 'a'..'z') (base[0].code and 0x1f).toChar().toString() else null
        }?.toByteArray()
    }

    private fun control(code: Int, modifier: Int, distinct: Boolean): String {
        val plain = code.toChar().toString()
        return when {
            modifier == 1 -> if (distinct && code == 27) "$ESC[27u" else plain
            distinct -> "$ESC[$code;${modifier}u"
            modifier == 3 -> ESC + plain
            code == 9 && modifier == 2 -> "$ESC[Z"
            code == 32 -> if (modifier == 5) "\u0000" else plain
            code == 127 -> if (modifier == 5) "\b" else plain
            else -> "$ESC[27;$modifier;$code~"
        }
    }

    /**
     * Text put in at once. Without the marks the program cannot tell it from typing, so a line break in it is Enter.
     * Control characters are left out: in a clipboard they could end the marks and press keys.
     */
    fun paste(text: String, modes: TerminalModes): ByteArray {
        val clean = text.replace("\r\n", "\n").filter { it == '\n' || it == '\t' || !it.isISOControl() }.replace('\n', '\r')
        return (if (modes.pasteMarks) "$ESC[200~$clean$ESC[201~" else clean).toByteArray()
    }

    enum class Mouse(val button: Int) { Click(0), WheelUp(64), WheelDown(65) }

    /** A click or a turn of the wheel at a cell, counted from 0. Null when the program did not ask for the mouse. */
    fun mouse(what: Mouse, column: Int, row: Int, modes: TerminalModes): ByteArray? {
        if (modes.mouse == 0 || modes.mouse == 9 && what != Mouse.Click) return null
        fun report(button: Int, released: Boolean): ByteArray =
            if (modes.sgrMouse) "$ESC[<$button;${column + 1};${row + 1}${if (released) 'm' else 'M'}".toByteArray()
            // The old form has one byte for each, and no way to say a place further on.
            else if (column > 222 || row > 222) ByteArray(0)
            else "$ESC[M".toByteArray() + byteArrayOf((32 + if (released) 3 else button).toByte(), (33 + column).toByte(), (33 + row).toByte())
        val press = report(what.button, released = false)
        return if (what == Mouse.Click && modes.mouse != 9) press + report(what.button, released = true) else press
    }
}
