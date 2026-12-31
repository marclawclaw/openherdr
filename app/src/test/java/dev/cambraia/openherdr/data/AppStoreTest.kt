package dev.cambraia.openherdr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun reopened() = AppStore(folder.root).state.value

    @Test
    fun `the compact setting survives reopening, on and off`() {
        AppStore(folder.root).setCompact(true)
        assertTrue(reopened().compact)
        AppStore(folder.root).setCompact(false)
        assertFalse(reopened().compact)
    }

    @Test
    fun `a file from before the compact setting keeps its profiles and pins`() {
        folder.newFile("openherdr-state.json").writeText(
            """{"profiles":[{"id":"p1","name":"pc","host":"10.0.0.2","user":"dev"}],"pins":{"10.0.0.2":{"keyType":"ssh-ed25519","keyBase64":"AAAA"}}}""",
        )
        val state = reopened()
        assertFalse(state.compact)
        assertEquals(listOf("p1"), state.profiles.map { it.id })
        assertEquals(setOf("10.0.0.2"), state.pins.keys)
    }
}
