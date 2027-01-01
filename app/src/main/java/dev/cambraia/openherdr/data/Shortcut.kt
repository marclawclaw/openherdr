package dev.cambraia.openherdr.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

enum class KeyModifier(val prefix: String, val mark: String) {
    None("", ""), Ctrl("ctrl+", "Ctrl+"), Alt("alt+", "Alt+"), Shift("shift+", "⇧")
}

/** One button of the row above the message field. */
@Serializable(with = ShortcutSerializer::class)
sealed interface Shortcut {
    val label: String

    /** Ends what runs in the terminal, so it is marked as dangerous and asks first. */
    val interrupts: Boolean get() = false

    /**
     * [key] is what `pane.send_keys` and `terminal.keys` call it. Only keys for which herdr 0.9.5 and herdr-core 0.1.23
     * write the same bytes are offered, as one row serves both.
     */
    @JvmInline
    value class Key(val key: String) : Shortcut {
        override val label: String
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

        override val interrupts: Boolean get() = key == "ctrl+c"
    }

    /** A prompt or a command. With [send] it is sent at once, without it goes into the message field to be finished. */
    @Serializable
    data class Text(val text: String, val name: String? = null, val send: Boolean = true) : Shortcut {
        override val label: String
            get() = (name ?: text.lineSequence().first { it.isNotBlank() }.trim()) + if (send) "" else "…"
    }

    companion object {
        private val FunctionKeys = (1..12).associate { "f$it" to "F$it" }
        private val Named = mapOf(
            "enter" to "Enter", "tab" to "Tab", "space" to "Space", "esc" to "Esc", "backspace" to "Backspace",
            "up" to "↑", "down" to "↓", "left" to "←", "right" to "→",
        ) + FunctionKeys

        val Default: List<Shortcut> = listOf("enter", "y", "n", "1", "2", "3", "up", "down", "tab", "shift+tab", "space", "esc", "ctrl+c").map(::Key)

        /** The named keys to offer with [modifier]. Function keys take none: the two servers were not compared there. */
        fun named(modifier: KeyModifier): List<Key> =
            (if (modifier == KeyModifier.None) Named.keys else Named.keys - FunctionKeys.keys).map { Key(modifier.prefix + it) }

        /** The shortcut for a typed character, or null when the servers do not agree on it. */
        fun typed(modifier: KeyModifier, char: Char): Key? {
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
            return if (accepted) Key(sent.prefix + name) else null
        }

        /** The button for what was typed in the editor, or null when there is no text. */
        fun text(text: String, name: String, send: Boolean): Text? =
            if (text.isBlank()) null else Text(if (send) text.trim() else text, name.trim().ifEmpty { null }, send)
    }
}

/** A key is a bare string, as in rows saved before buttons could hold text. */
internal object ShortcutSerializer : KSerializer<Shortcut> {
    override val descriptor = JsonElement.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Shortcut) = when (value) {
        is Shortcut.Key -> encoder.encodeSerializableValue(JsonElement.serializer(), JsonPrimitive(value.key))
        is Shortcut.Text -> encoder.encodeSerializableValue(Shortcut.Text.serializer(), value)
    }

    override fun deserialize(decoder: Decoder): Shortcut {
        val input = decoder as JsonDecoder
        val saved = input.decodeJsonElement()
        return if (saved is JsonPrimitive) Shortcut.Key(saved.content) else input.json.decodeFromJsonElement(Shortcut.Text.serializer(), saved)
    }
}

/** This row with [shortcut] moved [by] places, or as it is when that would leave the row. */
fun List<Shortcut>.moved(shortcut: Shortcut, by: Int): List<Shortcut> {
    val from = indexOf(shortcut)
    if (from < 0 || from + by !in indices) return this
    return toMutableList().apply { add(from + by, removeAt(from)) }
}
