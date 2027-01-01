package dev.cambraia.openherdr.ui

import android.content.SharedPreferences
import dev.cambraia.openherdr.data.Drafts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class PromptFieldTest {
    /** What the phone's storage holds. */
    private val disk = mutableMapOf<String, String>()
    private val field = PromptField(Drafts(preferences(disk)), "pane")

    @Test
    fun hidingAndShowingKeepsACommand() {
        field.edit("git push")
        field.toggleHidden()
        assertTrue(field.hidden)
        assertEquals("git push", field.text)
        field.toggleHidden()
        assertFalse(field.hidden)
        assertEquals("git push", field.text)
        assertEquals(mapOf("pane" to "git push"), disk)
        assertTrue(field.saved)
    }

    @Test
    fun aShownPasswordIsKeptButNeverSaved() {
        field.toggleHidden()
        field.edit("hunter2")
        field.toggleHidden()
        assertFalse(field.hidden)
        assertEquals("hunter2", field.text)
        field.edit("hunter22")
        field.toggleHidden()
        assertTrue(field.hidden)
        assertEquals("hunter22", field.text)
        assertEquals(emptyMap<String, String>(), disk)
    }

    @Test
    fun textContinuedWhileHiddenLeavesTheDisk() {
        field.edit("hun")
        field.toggleHidden()
        field.edit("hunter2")
        assertEquals(emptyMap<String, String>(), disk)
        field.toggleHidden()
        assertEquals("hunter2", field.text)
        assertEquals(emptyMap<String, String>(), disk)
    }

    @Test
    fun aPasswordPromptSetsTheDraftAside() {
        field.edit("git push")
        field.passwordAsked(true)
        assertTrue(field.hidden)
        assertEquals("", field.text)
        field.edit(" pass ")
        field.toggleHidden()
        field.sent(" pass ", askedAgain = true)
        assertTrue(field.hidden)
        assertEquals("", field.text)
        field.passwordAsked(false)
        assertFalse(field.hidden)
        assertEquals("git push", field.text)
    }

    @Test
    fun aPromptThatEndsKeepsWhatIsTyped() {
        field.passwordAsked(true)
        field.edit("hunter2")
        field.passwordAsked(false)
        assertTrue(field.hidden)
        assertEquals("hunter2", field.text)
    }

    @Test
    fun sendingAHiddenDraftClearsIt() {
        field.edit("git push ")
        field.toggleHidden()
        field.sent("git push ", askedAgain = false)
        assertEquals("", field.text)
        assertFalse(field.hidden)
        assertEquals(emptyMap<String, String>(), disk)
    }

    @Test
    fun aPasswordTypedWhileACommandIsSentIsKept() {
        field.edit("sudo true")
        field.passwordAsked(true)
        field.edit("hunter2")
        field.sent("sudo true", askedAgain = true)
        assertEquals("hunter2", field.text)
        assertTrue(field.hidden)
        assertEquals(emptyMap<String, String>(), disk)
    }

    @Test
    fun textThatWasHiddenIsDroppedForAnAgent() {
        field.edit("hunter2")
        field.toggleHidden()
        field.discardUnsaved()
        assertEquals("", field.text)
        assertEquals(emptyMap<String, String>(), disk)
        field.edit("git push")
        field.discardUnsaved()
        assertEquals("git push", field.text)
    }

    @Test
    fun aShortcutIsAddedExactlyToHiddenText() {
        field.edit("git")
        field.insert("push")
        assertEquals("git push", field.text)
        field.edit("")
        field.toggleHidden()
        field.edit("pass")
        field.insert("word")
        assertEquals("password", field.text)
    }

    private fun preferences(disk: MutableMap<String, String>): SharedPreferences {
        val loader = javaClass.classLoader
        val editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
            when (method.name) {
                "putString" -> self.also { disk[args[0] as String] = args[1] as String }
                "remove" -> self.also { disk.remove(args[0] as String) }
                "apply" -> null
                else -> error(method.name)
            }
        }
        return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, _ ->
            when (method.name) {
                "getAll" -> disk.toMap()
                "edit" -> editor
                else -> error(method.name)
            }
        } as SharedPreferences
    }
}
