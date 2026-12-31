package dev.cambraia.openherdr.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordPromptTest {
    @Test fun `a prompt at the end of the screen asks for a password`() {
        listOf(
            "$ sudo dnf upgrade\n[sudo] password for me: ",
            "me@nas's password:",
            "Enter passphrase for key '/home/me/.ssh/id_ed25519': ",
            "Password:\n\n\n",
            "Enter PIN for authenticator:",
        ).forEach { assertTrue(it, asksForPassword(it)) }
    }

    @Test fun `an answered prompt, a command and output do not`() {
        listOf(
            "",
            "[sudo] password for me: \nSorry, try again.",
            "[sudo] password for me: \n$ ",
            "$ grep password: notes.txt",
            "Mapping:",
        ).forEach { assertFalse(it, asksForPassword(it)) }
    }
}
