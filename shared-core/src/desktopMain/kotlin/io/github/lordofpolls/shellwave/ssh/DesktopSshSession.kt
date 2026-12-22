package io.github.lordofpolls.shellwave.ssh

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalSessionClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.slf4j.LoggerFactory
import java.io.File
import java.io.OutputStream

/**
 * Minimal interactive SSH session for the Linux desktop client (US1 MVP): sshj connect +
 * password/publickey auth, a PTY shell, output pumped into a Termux [TerminalEmulator] on
 * `Dispatchers.Main` (Swing EDT, same thread confinement as Android), input written straight
 * to the shell stdin.
 *
 * Deliberately narrower than Android's `SshConnection`: no notifications, clipboard, tmux
 * reattach, port forwards or Tailscale here yet - those land with their user stories
 * (US2 vault, US3 tsbridge, US4 transfers). Host keys still go through the shared
 * [TofuKnownHostsVerifier] + [HostVerificationGate], so desktop trust decisions persist in
 * the same OpenSSH `known_hosts` shape. Passwords are held in memory only for now; sealing
 * them is US2 (`MasterKeyProvider`).
 */
class DesktopSshSession(
    val label: String,
    private val knownHostsFile: File,
    val gate: HostVerificationGate = HostVerificationGate(),
    /**
     * Dialing factory evaluated at connect time (T040): when the embedded Tailscale
     * backend is running, this yields its loopback-SOCKS5 [TailscaleSocketFactory] so
     * MagicDNS names and tailnet IPs dial through tsnet; null = plain TCP dialing.
     */
    private val socketFactoryProvider: () -> javax.net.SocketFactory? = { null },
) : TerminalOutput() {

    sealed interface Status {
        data object Idle : Status
        data object Connecting : Status
        data object Connected : Status
        data class Disconnected(val reason: String?) : Status
        data class Failed(val message: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Bumped after every emulator append on Main; the UI redraws its Canvas off this. */
    private val _frame = MutableStateFlow(0)
    val frame: StateFlow<Int> = _frame.asStateFlow()

    /** OSC 8 hyperlinks seen on the wire (T023 link opening); scanned in the pump loop. */
    private val osc8Tracker = io.github.lordofpolls.shellwave.terminal.Osc8LinkTracker()
    private val _osc8Links = MutableStateFlow<List<io.github.lordofpolls.shellwave.terminal.Osc8Hyperlink>>(emptyList())
    val osc8Links: StateFlow<List<io.github.lordofpolls.shellwave.terminal.Osc8Hyperlink>> = _osc8Links.asStateFlow()

    /** DEC mouse-tracking mode (T023 scroll routing); scanned in the pump loop. */
    private val mouseModeTracker = io.github.lordofpolls.shellwave.terminal.TerminalMouseModeTracker()
    private val _mouseMode = MutableStateFlow(io.github.lordofpolls.shellwave.terminal.TerminalMouseModeState())
    val mouseMode: StateFlow<io.github.lordofpolls.shellwave.terminal.TerminalMouseModeState> = _mouseMode.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var connJob: Job? = null

    @Volatile private var verifier: TofuKnownHostsVerifier? = null

    @Volatile private var client: SSHClient? = null
    @Volatile private var shell: Session.Shell? = null
    @Volatile private var stdin: OutputStream? = null

    /** The emulator the UI renders. Created on Main at connect time; replaced never. */
    @Volatile
    var emulator: TerminalEmulator? = null
        private set

    private val sessionClient = object : TerminalSessionClient {
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String, message: String) { logger.error("{}: {}", tag, message) }
        override fun logWarn(tag: String, message: String) { logger.warn("{}: {}", tag, message) }
        override fun logInfo(tag: String, message: String) { logger.info("{}: {}", tag, message) }
        override fun logDebug(tag: String, message: String) { logger.debug("{}: {}", tag, message) }
        override fun logVerbose(tag: String, message: String) { logger.trace("{}: {}", tag, message) }
    }

    /** Emulator-originated output (device replies etc.): straight to the shell stdin. */
    override fun write(data: ByteArray, offset: Int, count: Int) {
        writeStdin(data, offset, count)
    }

    override fun titleChanged(oldTitle: String, newTitle: String) = Unit
    override fun onCopyTextToClipboard(text: String) = Unit
    override fun onPasteTextFromClipboard() = Unit
    override fun onBell() = Unit
    override fun onColorsChanged() { bumpFrame() }

    fun connect(
        hostname: String,
        port: Int,
        username: String,
        auth: AuthMethod,
        cols: Int = 80,
        rows: Int = 24,
    ) {
        check(_status.value !is Status.Connecting && _status.value !is Status.Connected) {
            "session already connecting/connected"
        }
        _status.value = Status.Connecting
        connJob = scope.launch {
            try {
                val ssh = withContext(Dispatchers.IO) {
                    newSshClient().apply {
                        socketFactoryProvider()?.let { socketFactory = it }
                        addHostKeyVerifier(
                            TofuKnownHostsVerifier(knownHostsFile, gate, sessionId = 0, label)
                                .also { verifier = it }
                        )
                        connection.keepAlive.keepAliveInterval = 15
                        transport.timeoutMs = 180_000
                        connect(hostname, port)
                        when (auth) {
                            is AuthMethod.Password -> authPassword(username, auth.password)
                            is AuthMethod.PrivateKey -> authPublickey(username, keyProvider(auth))
                            is AuthMethod.KeyboardInteractive ->
                                auth(username, net.schmizz.sshj.userauth.method.AuthKeyboardInteractive(auth.provider))
                            is AuthMethod.HardwareKey, AuthMethod.TailscaleSsh ->
                                error("${auth::class.simpleName} is not available on desktop yet (US2/US3)")
                        }
                    }
                }
                client = ssh
                val newShell = withContext(Dispatchers.IO) { ssh.startSession().apply { allocateDefaultPTY() }.startShell() }
                shell = newShell
                stdin = newShell.outputStream
                osc8Tracker.clear()
                _osc8Links.value = emptyList()
                mouseModeTracker.clear()
                _mouseMode.value = io.github.lordofpolls.shellwave.terminal.TerminalMouseModeState()
                val emu = withContext(Dispatchers.Main) {
                    TerminalEmulator(this@DesktopSshSession, cols, rows, 0, 0, 4096, sessionClient).also {
                        emulator = it
                    }
                }
                _status.value = Status.Connected
                bumpFrame()
                // Pump stdout -> emulator on the IO thread reads, Main appends (confinement).
                withContext(Dispatchers.IO) {
                    val buf = ByteArray(8192)
                    val input = newShell.inputStream
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        val copy = buf.copyOf(n)
                        osc8Tracker.scan(copy)
                        _osc8Links.value = osc8Tracker.snapshot()
                        mouseModeTracker.scan(copy)
                        _mouseMode.value = mouseModeTracker.snapshot()
                        withContext(Dispatchers.Main) {
                            emu.append(copy, copy.size)
                            bumpFrame()
                        }
                    }
                }
                _status.update { Status.Disconnected("remote closed") }
            } catch (e: Exception) {
                // A timed-out attempt must not leave a pending TOFU decision able to trust a key
                // after the user has moved on - same rule as Android's HostVerificationGate.
                verifier?.let { gate.cancel(it) }
                logger.warn("desktop session {} failed: {}", label, e.message)
                _status.value = Status.Failed(describeConnectFailure(e, auth))
            } finally {
                closeTransport()
            }
        }
    }

    /** Resize the emulator (Main) and the remote PTY. Safe to call from the UI thread. */
    fun resize(cols: Int, rows: Int) {
        val emu = emulator ?: return
        if (cols < 1 || rows < 1) return
        scope.launch(Dispatchers.Main) {
            emu.resize(cols, rows, 0, 0)
            bumpFrame()
        }
        scope.launch(Dispatchers.IO) {
            runCatching { shell?.changeWindowDimensions(cols, rows, 0, 0) }
        }
    }

    /** User keystrokes, already encoded to PTY bytes by the key-capture layer. */
    fun writeInput(bytes: ByteArray) = writeStdin(bytes, 0, bytes.size)

    fun disconnect() {
        connJob?.cancel()
        _status.value = Status.Disconnected("closed by user")
        closeTransport()
        scope.cancel()
    }

    private fun keyProvider(auth: AuthMethod.PrivateKey): KeyProvider {
        val finder = auth.passphrase?.let { PasswordUtils.createOneOff(it.toCharArray()) }
        return SSHClient().loadKeys(auth.privateKeyPem, auth.certificate, finder)
    }

    private fun bumpFrame() {
        _frame.update { it + 1 }
    }

    private fun writeStdin(data: ByteArray, offset: Int, count: Int) {
        val out = stdin ?: return
        synchronized(out) {
            runCatching {
                out.write(data, offset, count)
                out.flush()
            }
        }
    }

    private fun closeTransport() {
        runCatching { shell?.close() }
        runCatching { client?.disconnect() }
        shell = null
        stdin = null
        client = null
    }

    private companion object {
        val logger = LoggerFactory.getLogger("DesktopSshSession")
    }
}
