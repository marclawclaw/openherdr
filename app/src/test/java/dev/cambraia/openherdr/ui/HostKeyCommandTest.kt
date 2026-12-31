package dev.cambraia.openherdr.ui

import dev.cambraia.openherdr.ssh.HostKeyPin
import org.junit.Assert.assertEquals
import org.junit.Test

class HostKeyCommandTest {
    @Test fun `names the file sshd keeps each key type in`() {
        val files = mapOf("ssh-ed25519" to "ed25519", "ssh-rsa" to "rsa", "ecdsa-sha2-nistp256" to "ecdsa")
        files.forEach { (type, file) ->
            assertEquals("ssh-keygen -lf /etc/ssh/ssh_host_${file}_key.pub", hostKeyCommand(HostKeyPin(type, "")))
        }
    }
}
