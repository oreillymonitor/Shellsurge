package io.github.lordofpolls.shellwave.core.crypto

import io.github.lordofpolls.shellwave.platform.runCommandWithTimeout
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Source of the per-app keyring/portal secret (`org.freedesktop.portal.Secret` or libsecret
 * `secret-tool`, T032): wrapping key material bound to the logged-in desktop session.
 * Injected into [DesktopMasterKeyProvider] so tests can drive auto-unlock without a live
 * portal/keyring.
 *
 * Returns null when no keyring/portal secret is available — the provider then requires
 * passphrase setup and never falls back to plaintext.
 */
fun interface PortalSecretSource {
    fun retrieveSecret(): ByteArray?
}

/**
 * Best-effort default: ask the portal over the session bus via `gdbus`, handing it fd 3
 * redirected to a private temp file (the portal writes the secret bytes to the passed fd).
 * Works where a sandboxed session bus + portal exist (Flatpak); time-boxed so a hung
 * portal can never stall vault initialization.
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

/**
 * GNOME Keyring / libsecret auto-unlock via `secret-tool` for unsandboxed Linux sessions
 * (where `xdg-desktop-portal` refuses Secret requests).
 *
 * Security invariants:
 * - Resolves only absolute executable paths (audit H4 — never resolves relative candidates).
 * - Passes the generated key to `secret-tool store` strictly over **stdin**, never argv.
 * - Zeroizes temporary encoded secret buffers immediately after use.
 */
class SecretToolKeyringSource(
    private val executableResolver: () -> Path? = ::defaultSecretToolPath,
    private val service: String = DEFAULT_SERVICE,
    private val account: String = DEFAULT_ACCOUNT,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val random: SecureRandom = SecureRandom(),
) : PortalSecretSource {

    override fun retrieveSecret(): ByteArray? = runCatching {
        val exe = executableResolver()?.takeIf { it.isAbsolute && Files.isExecutable(it) } ?: return null
        lookupSecret(exe)?.let { return it }
        mintAndStoreSecret(exe)
    }.getOrNull()

    private fun lookupSecret(exe: Path): ByteArray? {
        val proc = ProcessBuilder(exe.toString(), "lookup", "service", service, "account", account)
            .redirectErrorStream(false)
            .start()
        val stdout = proc.inputStream.bufferedReader(Charsets.UTF_8)
        val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            return null
        }
        if (proc.exitValue() != 0) return null
        val encoded = stdout.readText().trim()
        if (encoded.isEmpty()) return null
        val decoded = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return null
        return decoded.takeIf { it.size == SECRET_BYTES }
    }

    private fun mintAndStoreSecret(exe: Path): ByteArray? {
        val secret = ByteArray(SECRET_BYTES).also { random.nextBytes(it) }
        val encodedBytes = Base64.getEncoder().encode(secret)
        try {
            val proc = ProcessBuilder(
                exe.toString(),
                "store",
                "--label=ShellSurge Vault Key",
                "service",
                service,
                "account",
                account,
            )
                .redirectErrorStream(false)
                .start()
            proc.outputStream.use { out ->
                out.write(encodedBytes)
                out.flush()
            }
            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                secret.fill(0)
                return null
            }
            if (proc.exitValue() != 0) {
                secret.fill(0)
                return null
            }
            return secret
        } catch (_: Exception) {
            secret.fill(0)
            return null
        } finally {
            encodedBytes.fill(0)
        }
    }

    companion object {
        const val DEFAULT_SERVICE = "shellsurge"
        const val DEFAULT_ACCOUNT = "vault_master_key"
        private const val SECRET_BYTES = 32
        private const val DEFAULT_TIMEOUT_MS = 2_000L

        fun defaultSecretToolPath(): Path? = resolveAbsoluteExecutable(
            preferred = listOf("/usr/bin/secret-tool"),
            pathEnv = System.getenv("PATH"),
            name = "secret-tool",
        )

        internal fun resolveAbsoluteExecutable(
            preferred: List<String>,
            pathEnv: String?,
            name: String,
        ): Path? {
            for (raw in preferred) {
                val p = Paths.get(raw)
                if (p.isAbsolute && Files.isExecutable(p)) return p
            }
            if (!pathEnv.isNullOrBlank()) {
                for (dir in pathEnv.split(File.pathSeparator)) {
                    if (dir.isBlank()) continue
                    val base = Paths.get(dir)
                    if (!base.isAbsolute) continue
                    val candidate = base.resolve(name)
                    if (Files.isExecutable(candidate)) return candidate
                }
            }
            return null
        }
    }
}

/**
 * Selects the default desktop keyring/portal order:
 * - Inside Flatpak: XDG Secret Portal first, then `secret-tool`.
 * - Outside Flatpak (e.g. `:desktop:run` on Fedora GNOME): `secret-tool` first, then Portal.
 */
object DesktopSecretSources {
    fun default(
        isFlatpak: Boolean = File("/.flatpak-info").exists(),
        portalSource: PortalSecretSource = GdbusPortalSecretSource,
        keyringSource: PortalSecretSource = SecretToolKeyringSource(),
    ): PortalSecretSource = PortalSecretSource {
        val ordered = if (isFlatpak) {
            listOf(portalSource, keyringSource)
        } else {
            listOf(keyringSource, portalSource)
        }
        for (source in ordered) {
            val secret = runCatching { source.retrieveSecret() }.getOrNull()
            if (secret != null && secret.isNotEmpty()) return@PortalSecretSource secret
        }
        null
    }
}
