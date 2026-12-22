package io.github.lordofpolls.shellwave.ssh

import java.io.IOException
import java.io.OutputStream

/** Default mode for transferred files (0644). */
const val POSIX_FILE_DEFAULT_PERMISSIONS = 0b110_100_100

/** Owner-only mode (0600), e.g. for private prompt attachments and key material. */
const val POSIX_FILE_OWNER_ONLY_PERMISSIONS = 0b110_000_000

/**
 * Wraps [delegate] and aborts with [IOException] before writing past [maxBytes] bytes,
 * protecting internal cache destinations from oversized or unbounded remote streams.
 * (Moved from `:app`'s UriFileTransfer with T043 so desktop downloads share it.)
 */
class BoundedOutputStream(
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
 * Why an upload can't be confirmed complete, or null when it can. [remoteSize] is null when
 * the post-upload `stat` failed, which is not proof of success. [expectedSize] is -1 when the
 * source size is unknown, so only the `stat` failure can be reported then.
 */
fun uploadVerificationError(remoteSize: Long?, expectedSize: Long): String? =
    when {
        remoteSize == null -> "Uploaded, but could not confirm the file's size on the server"
        expectedSize >= 0 && remoteSize != expectedSize ->
            "Uploaded, but the server now reports $remoteSize bytes for a $expectedSize-byte file - the transfer looks incomplete"

        else -> null
    }
