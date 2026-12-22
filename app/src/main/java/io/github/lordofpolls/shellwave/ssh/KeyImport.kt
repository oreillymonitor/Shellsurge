package io.github.lordofpolls.shellwave.ssh

import android.content.ContentResolver
import android.net.Uri
import com.hierynomus.sshj.userauth.certificate.Certificate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.schmizz.sshj.common.Buffer
import java.io.IOException
import java.util.Base64

/** A key or certificate file is a few KB at most; anything past this is refused rather than read into memory whole. */
private const val MAX_KEY_FILE_BYTES = 1 * 1024 * 1024

suspend fun readKeyText(resolver: ContentResolver, uri: Uri): String =
    withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri) ?: throw IOException("Could not open $uri")
        stream.use {
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val read = it.read(chunk)
                if (read == -1) break
                buffer.write(chunk, 0, read)
                if (buffer.size() > MAX_KEY_FILE_BYTES) {
                    throw IOException("That file is larger than 1 MB - not a key or certificate")
                }
            }
            buffer.toString(Charsets.UTF_8.name())
        }
    }

/**
 * True if [certificateLine] decodes to an OpenSSH certificate, with no private key to cross-check
 * against - the fallback when the stored key can't be decrypted right now (see AddEditHostScreen's
 * certificate picker for the biometric-unavailable case that needs this).
 */
fun parsesAsCertificate(certificateLine: String): Boolean {
    val parts = certificateLine.trim().split(Regex("\\s+"))
    if (parts.size < 2) return false
    return runCatching {
        Buffer.PlainBuffer(Base64.getDecoder().decode(parts[1])).readPublicKey() is Certificate<*>
    }.getOrDefault(false)
}
