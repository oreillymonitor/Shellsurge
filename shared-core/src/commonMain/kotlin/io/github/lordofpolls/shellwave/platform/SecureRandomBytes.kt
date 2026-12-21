package io.github.lordofpolls.shellwave.platform

/** Cryptographically secure random bytes (actuals use the platform SecureRandom). */
expect fun secureRandomBytes(count: Int): ByteArray
