package io.github.lordofpolls.shellwave.platform

import java.security.SecureRandom

actual fun secureRandomBytes(count: Int): ByteArray =
    ByteArray(count).also { SecureRandom().nextBytes(it) }
