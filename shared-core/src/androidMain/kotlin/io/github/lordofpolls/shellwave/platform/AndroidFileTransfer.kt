package io.github.lordofpolls.shellwave.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SAF launch bridge supplied by `:app` (an Activity owns the `ActivityResultRegistry`
 * that can launch pickers; a bare application Context cannot). Until the app wires one
 * (T043 UI adoption), [AndroidFileTransfer] degrades to empty/null/false — the app's
 * existing in-screen picker flows remain authoritative on Android.
 */
interface AndroidSafLauncher {
    suspend fun openDocuments(multiple: Boolean): List<Uri>
    suspend fun createDocument(displayName: String): Uri?
}

/**
 * Android [PlatformFileTransfer] over SAF documents (T041). Picked documents stream
 * straight from the content resolver (no temp-file copies), mirroring the app's
 * `UriSourceFile`/`UriDestFile` behavior including `"wt"` truncation semantics.
 */
class AndroidFileTransfer(
    context: Context,
    launcher: AndroidSafLauncher? = null,
) : PlatformFileTransfer {

    /** Set by the hosting Activity (SAF needs one); null = pickers unavailable. */
    var launcher: AndroidSafLauncher? = launcher

    private val appContext: Context = context.applicationContext

    override suspend fun pickFilesToUpload(): List<LocalFileRef> {
        val uris = launcher?.openDocuments(multiple = true) ?: return emptyList()
        return uris.map { uri ->
            LocalFileRef(
                displayName = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file",
                sizeBytes = queryLength(uri),
                opener = { runCatching { appContext.contentResolver.openInputStream(uri) }.getOrNull() },
            )
        }
    }

    override suspend fun pickDownloadTarget(suggestedName: String): LocalSaveRef? {
        val uri = launcher?.createDocument(suggestedName) ?: return null
        return saveRefFor(uri)
    }

    override suspend fun pickTextFileContent(maxBytes: Long): NamedFileBytes? {
        val ref = pickFilesToUpload().firstOrNull() ?: return null
        return withContext(Dispatchers.IO) {
            ref.openInput()?.use { input ->
                if (ref.sizeBytes > maxBytes) return@use null
                val buffer = ByteArray(maxBytes.toInt() + 1)
                var read = 0
                while (read <= maxBytes) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n < 0) break
                    read += n
                }
                if (read.toLong() > maxBytes) null
                else NamedFileBytes(ref.displayName, buffer.copyOf(read))
            }
        }
    }

    override suspend fun saveExportFile(suggestedName: String, content: ByteArray): Boolean {
        val target = pickDownloadTarget(suggestedName) ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                target.openOutput(append = false)?.use { it.write(content) }
                    ?: error("could not open $suggestedName for writing")
                true
            }.getOrDefault(false)
        }
    }

    private fun saveRefFor(uri: Uri): LocalSaveRef = LocalSaveRef(
        displayName = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file",
        opener = { append ->
            runCatching {
                appContext.contentResolver.openOutputStream(uri, if (append) "wa" else "wt")
            }.getOrNull()
        },
    )

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    private fun queryLength(uri: Uri): Long = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            }
    }.getOrNull() ?: -1L
}
