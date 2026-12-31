package dev.cambraia.openherdr.voice

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.coroutines.coroutineContext

sealed interface ModelState {
    /** [error] says why the last attempt ended, if there was one. */
    data class Missing(val error: String? = null) : ModelState

    /** [waiting] says what the download waits for, or null while it runs. */
    data class Downloading(val bytes: Long, val waiting: String? = null) : ModelState
    data class Unpacking(val fraction: Float) : ModelState
    data object Installed : ModelState
}

/**
 * Gets the speech model with one tap. Android's DownloadManager does the download, so it outlives the app, resumes and
 * has its own notification. Nothing is remembered here: the state is read from the installed files and from Android's
 * list of downloads, so [resume] picks up wherever a closed app left off.
 */
class ModelSetup(private val context: Context, private val scope: CoroutineScope) {
    private val archive = ModelArchive.Parakeet
    private val downloads = context.getSystemService(DownloadManager::class.java)

    private val _state = MutableStateFlow<ModelState>(ModelState.Missing())
    val state: StateFlow<ModelState> = _state.asStateFlow()

    private var job: Job? = null

    /** Starts the download, or tries again after a failure. */
    fun download() {
        if (busy()) return
        _state.value = ModelState.Downloading(0)
        restart { if (find() == null) enqueue() }
    }

    fun cancel() {
        if (_state.value !is ModelState.Downloading) return
        restart { find()?.let { downloads.remove(it.id) } }
    }

    /** Looks at what is there and continues it. */
    fun resume() {
        if (!busy()) restart { }
    }

    private fun busy() = _state.value.let { it is ModelState.Downloading || it is ModelState.Unpacking }

    /** One job at a time. Called on the main thread. */
    private fun restart(first: () -> Unit) {
        val previous = job
        job = scope.launch(Dispatchers.IO) {
            previous?.cancelAndJoin()
            try {
                first()
                follow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = ModelState.Missing(e.message ?: "The download failed.")
            }
        }
    }

    private suspend fun follow() {
        while (true) {
            val download = find()
            if (SpeechModel.locate(context).installed) {
                download?.let { downloads.remove(it.id) }
                _state.value = ModelState.Installed
                return
            }
            when (download?.status) {
                null -> {
                    // Coming back to the app must not wipe the reason of a failure before it was read.
                    _state.value = _state.value as? ModelState.Missing ?: ModelState.Missing()
                    return
                }
                DownloadManager.STATUS_SUCCESSFUL -> unpack(download.id)
                DownloadManager.STATUS_FAILED -> {
                    downloads.remove(download.id)
                    _state.value = ModelState.Missing(failure(download.reason))
                    return
                }
                else -> {
                    _state.value = ModelState.Downloading(download.bytes, waiting(download))
                    delay(500)
                }
            }
        }
    }

    private fun enqueue() {
        requireSpace(archive.bytes + archive.unpackedBytes)
        val file = "${SpeechModel.NAME}.tar.bz2"
        context.getExternalFilesDir(null)?.resolve(file)?.delete()
        downloads.enqueue(
            DownloadManager.Request(Uri.parse(archive.url))
                .setTitle("OpenHerdr voice model")
                .setDestinationInExternalFilesDir(context, null, file)
                // Tapped on Wi-Fi, it waits for Wi-Fi to come back and does not go on over mobile data.
                .setAllowedOverMetered(context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered),
        )
    }

    private suspend fun unpack(id: Long) {
        _state.value = ModelState.Unpacking(0f)
        // Without the space, the finished download stays for the next try.
        requireSpace(archive.unpackedBytes)
        val job = coroutineContext
        try {
            ParcelFileDescriptor.AutoCloseInputStream(downloads.openDownloadedFile(id)).buffered(1 shl 16).use { input ->
                archive.install(input, SpeechModel.home(context)) { written ->
                    job.ensureActive()
                    _state.value = ModelState.Unpacking(written.toFloat() / archive.unpackedBytes)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            downloads.remove(id)
            throw e as? ModelChanged ?: IOException("The download could not be unpacked (${e.message}). Try again.", e)
        }
    }

    private fun requireSpace(bytes: Long) {
        val short = bytes + SPARE_BYTES - context.filesDir.usableSpace
        if (short > 0) throw IOException("Not enough free space. Free up ${megabytes(short)} MB and try again.")
    }

    private class Download(val id: Long, val status: Int, val reason: Int, val bytes: Long)

    /** This app's download of the archive, whichever run of the app started it. */
    private fun find(): Download? = downloads.query(DownloadManager.Query())?.use { row ->
        fun column(name: String) = row.getColumnIndexOrThrow(name)
        while (row.moveToNext()) {
            if (row.getString(column(DownloadManager.COLUMN_URI)) != archive.url) continue
            return Download(
                id = row.getLong(column(DownloadManager.COLUMN_ID)),
                status = row.getInt(column(DownloadManager.COLUMN_STATUS)),
                reason = row.getInt(column(DownloadManager.COLUMN_REASON)),
                bytes = row.getLong(column(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
            )
        }
        null
    }

    private fun waiting(download: Download): String? = when {
        download.status != DownloadManager.STATUS_PAUSED -> null
        download.reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi"
        download.reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for a connection"
        else -> "Waiting to try again"
    }

    private fun failure(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free space for the download."
        404 -> "The model is no longer at its address. Update OpenHerdr to get it."
        else -> "The download failed (code $reason). Check the connection and try again."
    }

    companion object {
        /** Android misbehaves on a full disk, so some space is left over. */
        private const val SPARE_BYTES = 100_000_000L

        val totalMegabytes = megabytes(ModelArchive.Parakeet.bytes)

        /** Rounded up. */
        fun megabytes(bytes: Long): Long = (bytes + 999_999) / 1_000_000
    }
}
