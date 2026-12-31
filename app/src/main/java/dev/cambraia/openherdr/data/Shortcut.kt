package dev.cambraia.openherdr.data

import kotlinx.serialization.Serializable

enum class KeyModifier(val prefix: String, val mark: String) {
    None("", ""), Ctrl("ctrl+", "Ctrl+"), Alt("alt+", "Alt+"), Shift("shift+", "⇧")
}

/**
 * One button of the row above the message field. [key] is what `pane.send_keys` and `terminal.keys` call it. Only keys
 * for which herdr 0.9.5 and herdr-core 0.1.23 write the same bytes are offered, as one row serves both.
 */
@Serializable
@JvmInline
value class Shortcut(val key: String) {
    val label: String
        get() {
            val name = key.substringAfterLast('+')
            val modifier = KeyModifier.entries.first { it.prefix == key.removeSuffix(name) }
            val named = Named[name]
            return when {
                named != null -> modifier.mark + named
                modifier == KeyModifier.None -> name
                modifier == KeyModifier.Shift -> name.uppercase()
                else -> modifier.mark + name.uppercase()
            }
        }

    /** Ends what runs in the terminal, so it is marked as dangerous and asks first. */
    val interrupts: Boolean get() = key == "ctrl+c"

    companion object {
        private val FunctionKeys = (1..12).associate { "f$it" to "F$it" }
        private val Named = mapOf(
            "enter" to "Enter", "tab" to "Tab", "space" to "Space", "esc" to "Esc", "backspace" to "Backspace",
            "up" to "↑", "down" to "↓", "left" to "←", "right" to "→",
        ) + FunctionKeys

        val Default = listOf("enter", "y", "n", "1", "2", "3", "up", "down", "tab", "shift+tab", "space", "esc", "ctrl+c").map(::Shortcut)

        /** The named keys to offer with [modifier]. Function keys take none: the two servers were not compared there. */
        fun named(modifier: KeyModifier): List<Shortcut> =
            (if (modifier == KeyModifier.None) Named.keys else Named.keys - FunctionKeys.keys).map { Shortcut(modifier.prefix + it) }

        /** The shortcut for a typed character, or null when the servers do not agree on it. */
        fun typed(modifier: KeyModifier, char: Char): Shortcut? {
            val upper = char in 'A'..'Z'
            val letter = upper || char in 'a'..'z'
            val digit = char in '0'..'9'
            val name = char.lowercase()
            // herdr-core sends a bare "Y" as "y".
            val sent = if (upper && modifier == KeyModifier.None) KeyModifier.Shift else modifier
            val accepted = when (sent) {
                KeyModifier.None -> letter || digit || char in "`-=[]\\;',./"
                KeyModifier.Ctrl -> letter && name != "i" && name != "m" // Tab and Enter
                KeyModifier.Alt -> letter || digit
                KeyModifier.Shift -> letter
            }
            return if (accepted) Shortcut(sent.prefix + name) else null
        }
    }
}

/** This row with [shortcut] moved [by] places, or as it is when that would leave the row. */
fun List<Shortcut>.moved(shortcut: Shortcut, by: Int): List<Shortcut> {
    val from = indexOf(shortcut)
    if (from < 0 || from + by !in indices) return this
    return toMutableList().apply { add(from + by, removeAt(from)) }
}
