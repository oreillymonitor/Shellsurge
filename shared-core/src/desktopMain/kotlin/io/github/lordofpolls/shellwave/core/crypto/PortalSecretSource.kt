package io.github.lordofpolls.shellwave.core.crypto

import io.github.lordofpolls.shellwave.platform.runCommandWithTimeout
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * Source of the per-app portal secret (`org.freedesktop.portal.Secret`, T032): the wrapping
 * key material the Secret Portal mints for this application ID, bound to the logged-in
 * desktop session. Injected into [DesktopMasterKeyProvider] so tests can drive the portal
 * path without a live portal, and so a future native D-Bus client can replace the
 * subprocess default without touching vault logic.
 *
 * Returns null when no portal secret is available (no portal, old portal, headless) —
 * the provider then requires passphrase setup and never falls back to plaintext.
 */
fun interface PortalSecretSource {
    fun retrieveSecret(): ByteArray?
}

/**
 * Best-effort default: ask the portal over the session bus via `gdbus`, handing it fd 3
 * redirected to a private temp file (the portal writes the secret bytes to the passed fd).
 * Works where a session bus + portal exist (GNOME/KDE, and Flatpak where the portal is
 * always present); everywhere else it yields null quickly and the passphrase path — the
 * tested, functional default — takes over. Time-boxed so a hung portal can never stall
 * vault initialization; the temp file is 0600 and deleted immediately after reading.
 */
object GdbusPortalSecretSource : PortalSecretSource {
    override fun retrieveSecret(): ByteArray? = runCatching {
        val tmp = Files.createTempFile("shellsurge-secret-", ".bin").toFile()
        try {
            runCatching {
                Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
            }
            val script = """exec 3>"${tmp.absolutePath}"; """ +
                "gdbus call --session --dest org.freedesktop.portal.Desktop " +
                "--object-path /org/freedesktop/portal/desktop " +
                "--method org.freedesktop.portal.Secret.RetrieveSecret 3 shellsurge-vault 0"
            runCommandWithTimeout("sh", "-c", script, timeoutMs = 800L)
            val bytes = tmp.readBytes()
            bytes.takeIf { it.isNotEmpty() }
        } finally {
            runCatching { tmp.delete() }
        }
    }.getOrNull()
}
