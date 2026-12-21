package io.github.lordofpolls.shellwave.core.crypto

/** Which stored credentials this is - kept as a plain string column in CredentialEntity, see its KDoc. */
enum class CredentialType { PASSWORD, PRIVATE_KEY, KEYBOARD_INTERACTIVE, HARDWARE_KEY }
