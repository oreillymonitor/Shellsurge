package io.github.lordofpolls.shellwave.ssh

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import net.schmizz.sshj.xfer.InMemoryDestFile
import net.schmizz.sshj.xfer.InMemorySourceFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal const val POSIX_FILE_DEFAULT_PERMISSIONS = 0b110_100_100
internal const val POSIX_FILE_OWNER_ONLY_PERMISSIONS = 0b110_000_000

/**
 * Lets [SshConnection.uploadFile] hand a picked document straight to sshj instead of copying it
 * through a temp file. [InMemorySourceFile]'s defaults (no atime/mtime) are right: a SAF document
 * has no POSIX permissions of its own to preserve, and callers can override [permissions] (e.g.
 * `0600` for private prompt attachments).
 */
internal class UriSourceFile(
    private val context: Context,
    private val uri: Uri,
    private val permissions: Int = POSIX_FILE_DEFAULT_PERMISSIONS,
) : InMemorySourceFile() {
    private val displayName: String? by lazy { queryDisplayName(context, uri) }
    private val size: Long by lazy { queryLength(context, uri) }

    override fun getName(): String =
        displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    /** -1 when the provider reports no size; `SshConnection.uploadFile` reads that as unknown. */
    override fun getLength(): Long = size

    override fun getPermissions(): Int = permissions

    override fun getInputStream(): InputStream =
        context.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open $uri for reading")
}

internal class UriDestFile(
    private val context: Context,
    private val uri: Uri,
    private val maxBytes: Long? = null,
) : InMemoryDestFile() {
    /** Present only because [net.schmizz.sshj.xfer.LocalDestFile] requires it. */
    override fun getLength(): Long = 0L

    override fun getOutputStream(): OutputStream = getOutputStream(false)

    override fun getOutputStream(append: Boolean): OutputStream {
        val stream = context.contentResolver.openOutputStream(uri, openMode(append))
            ?: throw IOException("Could not open $uri for writing")
        return if (maxBytes != null) BoundedOutputStream(stream, maxBytes) else stream
    }
}

/**
 * Wraps [delegate] and aborts with [IOException] before writing past [maxBytes] bytes, protecting
 * internal cache destinations from oversized or unbounded remote streams.
 */
internal class BoundedOutputStream(
    private val delegate: OutputStream,
    private val maxBytes: Long,
) : OutputStream() {
    private var written = 0L

    override fun write(b: Int) {
        if (written >= maxBytes) {
            throw IOException("Download exceeded the $maxBytes-byte limit")
        }
        delegate.write(b)
        written += 1L
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (off < 0 || len < 0 || off + len > b.size) {
            throw IndexOutOfBoundsException("Invalid offset/length ($off, $len) for ${b.size}-byte array")
        }
        if (len == 0) return
        if (written > maxBytes - len) {
            throw IOException("Download exceeded the $maxBytes-byte limit")
        }
        delegate.write(b, off, len)
        written += len.toLong()
    }

    override fun flush() = delegate.flush()

    override fun close() = delegate.close()
}

/**
 * "wt", not "w": plain "w" does not truncate on many document providers, so overwriting a longer
 * file would leave its old trailing bytes behind.
 */
internal fun openMode(append: Boolean): String = if (append) "wa" else "wt"

/**
 * Why an upload can't be confirmed complete, or null when it can. [remoteSize] is null when the
 * post-upload `stat` failed, which is not proof of success. [expectedSize] is -1 when the source
 * size is unknown, so only the `stat` failure can be reported then.
 */
internal fun uploadVerificationError(remoteSize: Long?, expectedSize: Long): String? =
    when {
        remoteSize == null -> "Uploaded, but could not confirm the file's size on the server"
        expectedSize >= 0 && remoteSize != expectedSize ->
            "Uploaded, but the server now reports $remoteSize bytes for a $expectedSize-byte file - the transfer looks incomplete"

        else -> null
    }

private fun queryDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

private fun queryLength(context: Context, uri: Uri): Long =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            }
    }.getOrNull() ?: -1L
