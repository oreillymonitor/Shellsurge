package io.github.lordofpolls.shellwave.ssh

import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import java.security.PublicKey
import java.util.Base64

fun parsePublicKeyLine(line: String): PublicKey? = runCatching {
    val blob = Base64.getDecoder().decode(line.trim().split(Regex("\\s+"))[1])
    Buffer.PlainBuffer(blob).readPublicKey()
}.getOrNull()

/**
 * A public key line ends at the first newline, so a label with one in it would split the line and
 * leave the rest looking like a second key.
 */
fun publicKeyComment(label: String?): String =
    label.orEmpty().replace(Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+"), " ").trim().ifEmpty { DEFAULT_PUBLIC_KEY_COMMENT }

const val DEFAULT_PUBLIC_KEY_COMMENT = "shellwave"

fun opensshPublicKeyLine(publicKey: PublicKey, comment: String = DEFAULT_PUBLIC_KEY_COMMENT): String {
    val blob = Buffer.PlainBuffer().putPublicKey(publicKey).compactData
    val b64 = Base64.getEncoder().encodeToString(blob)
    val type = KeyType.fromKey(publicKey).toString()
    return "$type $b64 $comment"
}
