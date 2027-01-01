package dev.cambraia.openherdr.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.cambraia.openherdr.data.Drafts

/**
 * What the message field of one pane holds: the saved draft, or text that was typed hidden, such as a password.
 * Hidden text is only ever in memory, and stays so after it is shown again. A draft that is hidden stays saved until
 * it is edited.
 */
class PromptField(private val drafts: Drafts, private val draftKey: String) {
    private data class Unsaved(val text: String, val hidden: Boolean, val isDraft: Boolean)

    private var unsaved by mutableStateOf<Unsaved?>(null)

    val text: String get() = unsaved?.text ?: drafts[draftKey]
    val hidden: Boolean get() = unsaved?.hidden == true
    val saved: Boolean get() = unsaved == null

    fun edit(text: String) {
        val now = unsaved
        if (now == null) {
            drafts[draftKey] = text
        } else {
            if (now.isDraft) drafts[draftKey] = ""
            unsaved = now.copy(text = text, isDraft = false)
        }
    }

    fun insert(text: String) = edit(if (saved) Drafts.insert(this.text, text) else this.text + text)

    fun toggleHidden() {
        val now = unsaved
        unsaved = when {
            now == null -> Unsaved(text, hidden = true, isDraft = text.isNotEmpty())
            !now.hidden -> now.copy(hidden = true)
            now.isDraft || now.text.isEmpty() -> null
            else -> now.copy(hidden = false)
        }
    }

    /** A password prompt sets the draft aside for hidden text, and its end brings it back unless something is typed. */
    fun passwordAsked(asked: Boolean) {
        if (asked) unsaved = unsaved ?: EMPTY
        else if (unsaved?.text?.isEmpty() == true) unsaved = null
    }

    /** The server took [sent]. Text typed since then is kept. */
    fun sent(sent: String, askedAgain: Boolean) {
        val now = unsaved
        if (now != null && now.text.trim() == sent.trim()) {
            if (now.isDraft) drafts[draftKey] = ""
            unsaved = if (askedAgain) EMPTY else null
        } else if (drafts[draftKey].trim() == sent.trim()) {
            drafts[draftKey] = ""
        }
    }

    /** Drops text that was hidden, so that it cannot reach an agent. */
    fun discardUnsaved() {
        if (unsaved?.isDraft == true) drafts[draftKey] = ""
        unsaved = null
    }

    private companion object {
        val EMPTY = Unsaved("", hidden = true, isDraft = false)
    }
}
