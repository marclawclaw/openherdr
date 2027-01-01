package dev.cambraia.openherdr.voice

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

class SpeechModelTest {
    @get:Rule val folder = TemporaryFolder()

    private val encoder = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val tokens = "hello world".toByteArray()
    private val target by lazy { File(folder.root, "models/parakeet") }

    private fun file(name: String, content: ByteArray) =
        ModelFile(name, content.size.toLong(), MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) })

    private val archive = ModelArchive("https://example.org/m", 0, "model", listOf(file("encoder", encoder), file("tokens", tokens)))

    private fun tar(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { out ->
            entries.forEach { (name, content) ->
                out.putArchiveEntry(TarArchiveEntry(name, true).apply { size = content.size.toLong() })
                out.write(content)
                out.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun everyFile() = folder.root.walk().filter { it.isFile }.map { it.relativeTo(folder.root).path }.toSet()

    @Test
    fun installsOnlyTheFilesTheAppNeeds() {
        val progress = ArrayList<Long>()
        archive.install(tar("model/README.md" to tokens, "model/tokens" to tokens, "model/encoder" to encoder).inputStream(), target) { progress += it }
        assertEquals(setOf("models/parakeet/encoder", "models/parakeet/tokens"), everyFile())
        assertTrue(encoder.contentEquals(File(target, "encoder").readBytes()))
        assertEquals(archive.unpackedBytes, progress.last())
    }

    @Test
    fun aChangedFileInstallsNothing() {
        val changed = encoder.copyOf().also { it[100_000]++ }
        assertThrows(ModelChanged::class.java) {
            archive.install(tar("model/tokens" to tokens, "model/encoder" to changed).inputStream(), target)
        }
        assertEquals(emptySet<String>(), everyFile())
    }

    @Test
    fun aFileOfAnotherSizeInstallsNothing() {
        assertThrows(ModelChanged::class.java) {
            archive.install(tar("model/tokens" to tokens, "model/encoder" to encoder + encoder).inputStream(), target)
        }
        assertEquals(emptySet<String>(), everyFile())
    }

    @Test
    fun aMissingFileInstallsNothing() {
        assertThrows(ModelChanged::class.java) { archive.install(tar("model/tokens" to tokens).inputStream(), target) }
        assertEquals(emptySet<String>(), everyFile())
    }

    @Test
    fun aCutOffArchiveInstallsNothing() {
        val whole = tar("model/tokens" to tokens, "model/encoder" to encoder)
        assertThrows(IOException::class.java) { archive.install(whole.copyOf(whole.size / 2).inputStream(), target) }
        assertEquals(emptySet<String>(), everyFile())
    }

    @Test
    fun pathsInTheArchiveCannotLeaveTheFolder() {
        val hostile = tar("../../escaped" to tokens, "/tmp/tokens" to tokens, "model/../tokens" to tokens, "model/tokens" to tokens, "model/encoder" to encoder)
        archive.install(hostile.inputStream(), target)
        assertEquals(setOf("models/parakeet/encoder", "models/parakeet/tokens"), everyFile())
    }

    @Test
    fun replacesWhatAnInterruptedAttemptLeft() {
        File(target.path + ".part").mkdirs()
        File(target.path + ".part", "encoder").writeText("half")
        target.mkdirs()
        File(target, "old").writeText("old")
        archive.install(tar("model/tokens" to tokens, "model/encoder" to encoder).inputStream(), target)
        assertEquals(setOf("models/parakeet/encoder", "models/parakeet/tokens"), everyFile())
    }

    private fun model(encoderBytes: Long, vararg others: String) = SpeechModel(folder.newFolder()).also { model ->
        RandomAccessFile(model.encoder, "rw").use { it.setLength(encoderBytes) }
        (others.toList() + listOf("decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")).forEach { File(model.dir, it).writeText("x") }
    }

    @Test
    fun knowsBothLayoutsOfThePublishedModel() {
        assertTrue("weights inside the encoder", model(652_000_000).installed)
        assertTrue("weights beside it", model(42_455_691, "encoder.int8.weights").installed)
        assertFalse("weights not copied", model(42_455_691).installed)
    }

    @Test
    fun usesTheRuntimeConfigOnlyWhenItIsThere() {
        assertEquals("cpu", model(652_000_000).provider)
        val model = model(42_455_691, "encoder.int8.weights", "ort.config")
        assertEquals("cpu:${model.dir.path}/ort.config", model.provider)
    }
}
