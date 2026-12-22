package io.github.lordofpolls.shellwave.ssh

/** One public key offered by the host SSH agent, in wire (SSH string) blob form. */
data class AgentPublicKey(val blob: ByteArray, val comment: String) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AgentPublicKey) return false
        return blob.contentEquals(other.blob) && comment == other.comment
    }

    override fun hashCode(): Int = 31 * blob.contentHashCode() + comment.hashCode()
}

/**
 * Host `ssh-agent` access (contracts/platform-interfaces.md §6, T030): on Linux this speaks
 * the OpenSSH agent protocol over `$SSH_AUTH_SOCK` (exposed to the Flatpak sandbox via the
 * narrow `--socket=ssh-auth` permission), so host-agent and hardware-token keys authenticate
 * alongside vault credentials. It never reads host `~/.ssh` private keys directly.
 *
 * Android has no host agent socket: its implementation always reports unavailable
 * (agent forwarding there is sshj-level, in `AgentForwarding`), which is why this lives
 * behind an interface with a desktop implementation (T033).
 */
interface HostSshAgentProvider {
    /** True when an agent socket is reachable (Linux `$SSH_AUTH_SOCK`; false on Android). */
    fun isAvailable(): Boolean

    /** Public keys currently loaded in the agent; empty when unavailable. */
    fun listIdentities(): List<AgentPublicKey>

    /**
     * Asks the agent to sign [data] with the key identified by [publicKeyBlob].
     * [flags] are the OpenSSH agent signature flags (0 =plain RSA/SHA-1 style requests
     * are negotiated by the implementation per key type).
     */
    fun sign(publicKeyBlob: ByteArray, data: ByteArray, flags: Int): ByteArray
}
