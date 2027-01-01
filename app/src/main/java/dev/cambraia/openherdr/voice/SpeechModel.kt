package dev.cambraia.openherdr.voice

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** NVIDIA Parakeet TDT 0.6B v3 (int8, sherpa-onnx export): 25 European languages, punctuation, on device. */
class SpeechModel(val dir: File) {
    val encoder = File(dir, "encoder.int8.onnx")
    val decoder = File(dir, "decoder.int8.onnx")
    val joiner = File(dir, "joiner.int8.onnx")
    val tokens = File(dir, "tokens.txt")
    private val weights = File(dir, "encoder.int8.weights")

    /**
     * Loads weights straight from their file, so Android can drop them from memory. On desktop Linux this took the
     * private memory of a loaded model from 678 MB to 155 MB. Absent from models copied before upstream shipped it.
     */
    private val runtimeConfig = File(dir, "ort.config")
    val provider: String get() = if (runtimeConfig.isFile) "cpu:${runtimeConfig.path}" else "cpu"

    /** Until 2026-12-25 upstream shipped the encoder with its weights inside, about 650 MB. Now it is 42 MB beside them. */
    val installed: Boolean
        get() = listOf(encoder, decoder, joiner, tokens).all { it.isFile && it.length() > 0 } &&
            (encoder.length() > SELF_CONTAINED_ENCODER || weights.length() > 0)

    companion object {
        const val NAME = "parakeet-tdt-0.6b-v3-int8"
        private const val SELF_CONTAINED_ENCODER = 100_000_000L

        /** Where the app installs the model. */
        fun home(context: Context) = File(context.filesDir, "models/$NAME")

        /** The installed model: the app's own, or one that `adb push` put in the external files directory. */
        fun locate(context: Context): SpeechModel {
            val own = SpeechModel(home(context))
            val pushed = context.getExternalFilesDir(null)?.let { SpeechModel(File(it, "models/$NAME")) }
            return if (!own.installed && pushed?.installed == true) pushed else own
        }
    }
}

data class ModelFile(val name: String, val bytes: Long, val sha256: String)

/** A published `.tar.bz2` and the files the app needs from its [root] folder. */
class ModelArchive(val url: String, val bytes: Long, private val root: String, private val files: List<ModelFile>) {
    val unpackedBytes = files.sumOf { it.bytes }

    /**
     * Unpacks [input] so that [target] either holds every file with its pinned size and hash, or is left as it was.
     * An earlier attempt that was cut off leaves only a `.part` folder, which the next one replaces.
     */
    fun install(input: InputStream, target: File, onProgress: (written: Long) -> Unit = {}) {
        val part = File(target.path + ".part")
        part.deleteRecursively()
        if (!part.mkdirs()) throw IOException("Could not create ${part.path}")
        try {
            unpack(input, part, onProgress)
            target.deleteRecursively()
            if (!part.renameTo(target)) throw IOException("Could not move the model into place")
        } finally {
            part.deleteRecursively()
        }
    }

    private fun unpack(input: InputStream, into: File, onProgress: (Long) -> Unit) {
        // Keyed by the full path in the archive. Entry paths are only looked up here, never used as paths.
        val missing = files.associateBy { "$root/${it.name}" }.toMutableMap()
        val buffer = ByteArray(1 shl 16)
        var written = 0L
        val tar = TarArchiveInputStream(BZip2CompressorInputStream(input, true))
        while (missing.isNotEmpty()) {
            val entry = tar.nextEntry ?: throw ModelChanged("${missing.values.first().name} is missing")
            val file = missing.remove(entry.name) ?: continue
            if (!entry.isFile || entry.size != file.bytes) throw ModelChanged("${file.name} has another size")
            val digest = MessageDigest.getInstance("SHA-256")
            File(into, file.name).outputStream().use { out ->
                while (true) {
                    val n = tar.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                    written += n
                    onProgress(written)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != file.sha256) throw ModelChanged("${file.name} has another checksum")
        }
    }

    companion object {
        /**
         * The sherpa-onnx project's own copy. It can republish under the same address, as it did on 2026-12-25, so the
         * files are pinned and not the archive: the same files in a new archive still install.
         */
        val Parakeet = ModelArchive(
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2",
            bytes = 488_140_948,
            root = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8",
            files = listOf(
                ModelFile("encoder.int8.onnx", 42_455_691, "d3b34b1c10a55f1346d8d7d9ab20e162ecda65dc128c3eb46cc80580d5e126ec"),
                ModelFile("encoder.int8.weights", 610_897_920, "20ae5418d9d0a91e0ebe711d1c308dc01b63995aa7e46da42ab2b4e53106e98f"),
                ModelFile("decoder.int8.onnx", 11_845_274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
                ModelFile("joiner.int8.onnx", 6_355_277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
                ModelFile("tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
                ModelFile("ort.config", 43, "50e7833bd35c72db4196a611dfa432ad0446a7c2fa06dbaa93b6d4ae2c864b14"),
            ),
        )
    }
}

/** The archive is readable but does not hold the files this version of the app knows. */
class ModelChanged(what: String) : IOException("The published model changed ($what). Update OpenHerdr to get it.")
