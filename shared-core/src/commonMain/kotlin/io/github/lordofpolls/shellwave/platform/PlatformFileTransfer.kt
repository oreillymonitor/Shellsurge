package io.github.lordofpolls.shellwave.platform

import java.io.InputStream
import java.io.OutputStream

/** A user-picked local file, streamable without copying through a temp file. */
class LocalFileRef(
    val displayName: String,
    val sizeBytes: Long,
    private val opener: () -> InputStream?,
) {
    fun openInput(): InputStream? = opener()
}

/** A user-chosen save destination. [openOutput] truncates unless [append] is true. */
class LocalSaveRef(
    val displayName: String,
    private val opener: (append: Boolean) -> OutputStream?,
) {
    fun openOutput(append: Boolean): OutputStream? = opener(append)
}

/** A small text file picked for import (SSH key, ~/.ssh/config, config bundle). */
class NamedFileBytes(val name: String, val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NamedFileBytes) return false
        return name == other.name && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * name.hashCode() + bytes.contentHashCode()
}

/**
 * File picking/saving (contracts/platform-interfaces.md §4, T041): SAF
 * `OpenMultipleDocuments`/`CreateDocument` on Android, native file chooser on Linux —
 * never broad filesystem permissions. All operations are cancellable-by-user and return
 * empty/null on cancel or when no picker is available.
 */
interface PlatformFileTransfer {
    suspend fun pickFilesToUpload(): List<LocalFileRef>

    suspend fun pickDownloadTarget(suggestedName: String): LocalSaveRef?

    /** Reads a picked text file up to [maxBytes]; null on cancel, missing, or oversize. */
    suspend fun pickTextFileContent(maxBytes: Long): NamedFileBytes?

    suspend fun saveExportFile(suggestedName: String, content: ByteArray): Boolean
}
