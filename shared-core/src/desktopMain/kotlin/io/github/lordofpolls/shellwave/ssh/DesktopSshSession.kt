package io.github.lordofpolls.shellwave.ssh

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalSessionClient
import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity
import io.github.lordofpolls.shellwave.terminal.DEFAULT_COLOR_SCHEME
import io.github.lordofpolls.shellwave.terminal.TerminalCursorStyle
import io.github.lordofpolls.shellwave.terminal.applyColorSchemeAsDefault
import io.github.lordofpolls.shellwave.terminal.toEngineConstant
import io.github.lordofpolls.shellwave.core.prefs.BellMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
import io.github.lordofpolls.shellwave.platform.LocalFileRef
import io.github.lordofpolls.shellwave.platform.LocalSaveRef
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.xfer.FileTransfer
import net.schmizz.sshj.xfer.InMemoryDestFile
import net.schmizz.sshj.xfer.InMemorySourceFile
import net.schmizz.sshj.common.StreamCopier
import net.schmizz.sshj.xfer.TransferListener
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Minimal interactive SSH session for the Linux desktop client (US1 MVP): sshj connect +
 * password/publickey auth, a PTY shell, output pumped into a Termux [TerminalEmulator] on
 * `Dispatchers.Main` (Swing EDT, same thread confinement as Android), input written straight
 * to the shell stdin.
 *
 * Narrower than Android's `SshConnection` in session lifecycle (no tmux reattach or
 * foreground-service machinery), but sharing its transfer semantics: SFTP listing and
 * upload/download over this live connection (T043), host keys through the shared
 * [TofuKnownHostsVerifier] + [HostVerificationGate], and credentials resolved/sealed by
 * the desktop vault layer above it (T034) rather than held here.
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
    /** Session notifications (T046); null disables alerting. Focus suppression lives in the notifier. */
    private val notifier: io.github.lordofpolls.shellwave.platform.PlatformNotifier? = null,
    private val notificationSessionId: Long = 0L,
    private val notificationHostId: Long? = null,
    /**
     * Terminal appearance (Android parity): the colour scheme becomes the engine's default before
     * the emulator is constructed (exactly Android's `SessionManager.attemptConnect` rule), the
     * cursor style is served to the engine through [TerminalSessionClient.getTerminalCursorStyle],
     * and [transcriptRows] sizes the scrollback buffer.
     */
    private val colorScheme: ColorSchemeEntity = DEFAULT_COLOR_SCHEME,
    private val cursorStyle: TerminalCursorStyle = TerminalCursorStyle.BLOCK,
    private val cursorBlink: Boolean = false,
    private val transcriptRows: Int = TerminalEmulator.DEFAULT_TERMINAL_TRANSCRIPT_ROWS,
    private val bellMode: BellMode = BellMode.SILENT,
    private val bellModeProvider: () -> BellMode = { bellMode },
    /** Android parity (`SessionManager`): command-finished alerts respect the notification pref. */
    private val commandNotificationsEnabled: () -> Boolean = { true },
    private val notificationFilterProvider: () -> io.github.lordofpolls.shellwave.core.prefs.NotificationFilter = {
        io.github.lordofpolls.shellwave.core.prefs.NotificationFilter.ALL
    },
    private val idleDelayProvider: () -> io.github.lordofpolls.shellwave.core.prefs.OutputIdleDelay = {
        io.github.lordofpolls.shellwave.core.prefs.OutputIdleDelay.NORMAL_5S
    },
    private val onRichNotification: ((title: String, body: String, isResponseNeeded: Boolean, isError: Boolean) -> Unit)? = null,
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

    /** Unread alert badge for background tabs; cleared on user input or when the tab is selected. */
    private val _needsAttention = MutableStateFlow(false)
    val needsAttention: StateFlow<Boolean> = _needsAttention.asStateFlow()

    fun clearAttention() {
        _needsAttention.value = false
    }

    /** DEC mouse-tracking mode (T023 scroll routing); scanned in the pump loop. */
    private val mouseModeTracker = io.github.lordofpolls.shellwave.terminal.TerminalMouseModeTracker()
    private val _mouseMode = MutableStateFlow(io.github.lordofpolls.shellwave.terminal.TerminalMouseModeState())
    val mouseMode: StateFlow<io.github.lordofpolls.shellwave.terminal.TerminalMouseModeState> = _mouseMode.asStateFlow()

    /**
     * Ticks (currentTimeMillis) on every terminal bell. AUDIT_REPORT.md §2.2 flagged `onBell` as a
     * no-op; the UI observes this and honours [bellMode]: NOTIFY posts a desktop notification,
     * VISIBLE flashes a BEL chip, SILENT records nothing the user can see.
     */
    private val _bell = MutableStateFlow(0L)
    val bell: StateFlow<Long> = _bell.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var connJob: Job? = null

    private val outputWatcher = TerminalOutputWatcher(
        scope = scope,
        label = label,
        isEnabled = commandNotificationsEnabled,
        idleDelayMs = { idleDelayProvider().seconds * 1_000L },
        readTail = {
            withContext(Dispatchers.Main) {
                emulator?.let {
                    io.github.lordofpolls.shellwave.terminal.TerminalTextSanitizer.extractCleanTail(it, maxLines = 28)
                } ?: ""
            }
        },
        onAlert = { kind, title, body ->
            val isResponseNeeded = kind == OutputPromptKind.RESPONSE_NEEDED
            val isError = ERROR_LINE_REGEX.containsMatchIn(body)
            val allowed = io.github.lordofpolls.shellwave.core.prefs.NotificationPreferences.shouldNotifyForOutcome(
                filter = notificationFilterProvider(),
                isResponseNeeded = isResponseNeeded,
                isError = isError,
            )
            if (allowed) {
                _needsAttention.value = true
                val rich = onRichNotification
                if (rich != null) {
                    rich(title, body, isResponseNeeded, isError)
                } else {
                    notifier?.notifySessionAlert(notificationSessionId, title, body, notificationHostId)
                }
            }
        },
        onRichAlert = { kind, title, body, _, _, rawTail ->
            val isResponseNeeded = kind == OutputPromptKind.RESPONSE_NEEDED
            val isError = ERROR_LINE_REGEX.containsMatchIn(body) || ERROR_LINE_REGEX.containsMatchIn(rawTail)
            val allowed = io.github.lordofpolls.shellwave.core.prefs.NotificationPreferences.shouldNotifyForOutcome(
                filter = notificationFilterProvider(),
                isResponseNeeded = isResponseNeeded,
                isError = isError,
            )
            if (allowed) {
                _needsAttention.value = true
                val rich = onRichNotification
                if (rich != null) {
                    rich(title, body, isResponseNeeded, isError)
                } else {
                    notifier?.notifySessionAlert(notificationSessionId, title, body, notificationHostId)
                }
            }
        },
    )

    @Volatile private var verifier: TofuKnownHostsVerifier? = null

    @Volatile private var client: SSHClient? = null
    @Volatile private var shell: Session.Shell? = null
    @Volatile private var stdin: OutputStream? = null
    @Volatile private var requestedCols: Int = 0
    @Volatile private var requestedRows: Int = 0

    /** The emulator the UI renders. Created on Main at connect time; replaced never. */
    @Volatile
    var emulator: TerminalEmulator? = null
        private set

    private val sessionClient = object : TerminalSessionClient {
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int? = cursorStyle.toEngineConstant()
        override fun logError(tag: String?, message: String?) { logger.error("{}: {}", tag, message) }
        override fun logWarn(tag: String?, message: String?) { logger.warn("{}: {}", tag, message) }
        override fun logInfo(tag: String?, message: String?) { logger.info("{}: {}", tag, message) }
        override fun logDebug(tag: String?, message: String?) { logger.debug("{}: {}", tag, message) }
        override fun logVerbose(tag: String?, message: String?) { logger.trace("{}: {}", tag, message) }
    }

    /** Emulator-originated output (device replies etc.): straight to the shell stdin. */
    override fun write(data: ByteArray?, offset: Int, count: Int) {
        if (data != null) writeStdin(data, offset, count)
    }

    override fun titleChanged(oldTitle: String?, newTitle: String?) = Unit
    override fun onCopyTextToClipboard(text: String?) = Unit
    override fun onPasteTextFromClipboard() = Unit
    override fun onBell() {
        val currentBellMode = bellModeProvider()
        if (currentBellMode == BellMode.SILENT) return
        _bell.update { System.currentTimeMillis() }
        if (currentBellMode == BellMode.NOTIFY) {
            notifier?.notifySessionAlert(
                sessionId = notificationSessionId,
                title = "Bell",
                body = label,
                hostId = notificationHostId,
            )
        }
    }
    override fun onColorsChanged() { bumpFrame() }

    fun connect(
        hostname: String,
        port: Int,
        username: String,
        auth: AuthMethod,
        cols: Int = 80,
        rows: Int = 24,
        resilientSession: Boolean = false,
        startupDirectory: String? = null,
        autoLaunchCommand: String? = null,
        tmuxSessionName: String? = null,
    ) {
        check(_status.value !is Status.Connecting && _status.value !is Status.Connected) {
            "session already connecting/connected"
        }
        _status.value = Status.Connecting
        connJob = scope.launch {
            try {
                // Fail closed before opening any socket for auth methods not yet supported on desktop.
                if (auth is AuthMethod.HardwareKey) {
                    throw IllegalStateException("${auth::class.simpleName} is not available on desktop yet (US2/US3)")
                }
                val resolvedSocketFactory = socketFactoryProvider()
                // Tailscale SSH authenticates with AuthNone() via tailnet identity; never allow
                // it over a plain/public socket when no tsnet SOCKS5 factory is active (audit H1).
                if (auth is AuthMethod.TailscaleSsh && resolvedSocketFactory == null) {
                    throw IllegalStateException("Tailscale SSH requires an active Tailscale route")
                }
                val ssh = withContext(Dispatchers.IO) {
                    newSshClient().apply {
                        resolvedSocketFactory?.let { socketFactory = it }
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
                            is AuthMethod.TailscaleSsh ->
                                auth(username, net.schmizz.sshj.userauth.method.AuthNone())
                            is AuthMethod.HardwareKey ->
                                error("${auth::class.simpleName} is not available on desktop yet (US2/US3)")
                        }
                    }
                }
                client = ssh
                val initialCols = requestedCols.takeIf { it >= 2 } ?: cols.coerceAtLeast(2)
                val initialRows = requestedRows.takeIf { it >= 2 } ?: rows.coerceAtLeast(2)
                val newShell = withContext(Dispatchers.IO) {
                    ssh.startSession().apply {
                        allocatePTY("xterm-256color", initialCols, initialRows, 0, 0, emptyMap())
                    }.startShell()
                }
                shell = newShell
                stdin = newShell.outputStream
                osc8Tracker.clear()
                _osc8Links.value = emptyList()
                outputWatcher.cancel()
                mouseModeTracker.clear()
                _mouseMode.value = io.github.lordofpolls.shellwave.terminal.TerminalMouseModeState()
                // Android parity (SessionManager.attemptConnect): the stored scheme becomes the
                // engine default *before* the emulator exists, so its constructor resets from it.
                applyColorSchemeAsDefault(colorScheme)
                val emu = withContext(Dispatchers.Main) {
                    TerminalEmulator(this@DesktopSshSession, initialCols, initialRows, 0, 0, transcriptRows, sessionClient).also {
                        emulator = it
                        if (cursorBlink) {
                            // The engine exposes the blink state; something must toggle it and
                            // request frames. One ticker per session, cancelled with the scope.
                            it.setCursorBlinkingEnabled(true)
                            scope.launch {
                                while (true) {
                                    delay(CURSOR_BLINK_INTERVAL_MS)
                                    it.setCursorBlinkState(!it.shouldCursorBeVisible())
                                    bumpFrame()
                                }
                            }
                        }
                    }
                }
                _status.value = Status.Connected
                bumpFrame()
                val latestCols = requestedCols
                val latestRows = requestedRows
                if (latestCols >= 2 && latestRows >= 2 && (latestCols != initialCols || latestRows != initialRows)) {
                    resize(latestCols, latestRows)
                }
                buildStartupBootstrap(resilientSession, startupDirectory, autoLaunchCommand, tmuxSessionName)?.let { line ->
                    val bootstrap = (line + "\n").toByteArray(Charsets.UTF_8)
                    withContext(Dispatchers.IO) {
                        newShell.outputStream.write(bootstrap)
                        newShell.outputStream.flush()
                    }
                }
                // Pump stdout -> bounded channel -> batched Main appends so tmux resize bursts
                // do not stall the IO reader behind one EDT hop + Compose recomposition per chunk.
                val outputChannel = Channel<ByteArray>(capacity = 256)
                val drainJob = scope.launch(Dispatchers.Main) {
                    for (first in outputChannel) {
                        emu.append(first, first.size)
                        var batchBytes = first.size
                        while (batchBytes < MAX_MAIN_BATCH_BYTES) {
                            val next = outputChannel.tryReceive().getOrNull() ?: break
                            emu.append(next, next.size)
                            batchBytes += next.size
                        }
                        bumpFrame()
                    }
                }
                try {
                    withContext(Dispatchers.IO) {
                        try {
                            val buf = ByteArray(8192)
                            val input = newShell.inputStream
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                val copy = buf.copyOf(n)
                                outputWatcher.onRawOutput(copy, copy.size)
                                osc8Tracker.scan(copy)
                                val links = osc8Tracker.snapshot()
                                if (links != _osc8Links.value) _osc8Links.value = links
                                mouseModeTracker.scan(copy)
                                val mm = mouseModeTracker.snapshot()
                                if (mm != _mouseMode.value) _mouseMode.value = mm
                                outputChannel.send(copy)
                            }
                        } finally {
                            outputChannel.close()
                        }
                    }
                    drainJob.join()
                } catch (t: Throwable) {
                    outputChannel.close()
                    drainJob.cancel()
                    throw t
                }
                _status.update { Status.Disconnected("remote closed") }
            } catch (e: CancellationException) {
                verifier?.let { gate.cancel(it) }
                throw e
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

    // --- SFTP transfers (T043): same semantics as Android's SshConnection, stream-based --

    private fun openFileTransfer(ssh: SSHClient): Pair<FileTransfer, Closeable?> =
        try {
            val sftp = ssh.newSFTPClient()
            sftp.fileTransfer to sftp
        } catch (e: IOException) {
            logger.info("SFTP unavailable ({}), falling back to SCP", e.message)
            ssh.newSCPFileTransfer() to null
        }

    private fun fileTransferListener(
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit,
    ): TransferListener =
        object : TransferListener {
            override fun directory(name: String): TransferListener = this

            override fun file(name: String, size: Long): StreamCopier.Listener =
                StreamCopier.Listener { transferred -> onProgress(transferred, size) }
        }

    private fun requireClient(): SSHClient =
        client ?: error("session is not connected")

    suspend fun remoteFileExists(remotePath: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                requireClient().newSFTPClient()
                    .use { sftp -> Result.success(sftp.statExistence(remotePath) != null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun listRemoteDirectory(remotePath: String): Result<RemoteListing> =
        withContext(Dispatchers.IO) {
            try {
                requireClient().newSFTPClient().use { sftp ->
                    val resolved = sftp.canonicalize(expandTildeForSftp(remotePath))
                    val entries =
                        sftp.ls(resolved).map { info ->
                            RemoteEntry(
                                name = info.name,
                                path = info.path,
                                isDirectory = info.isDirectory || (info.attributes.type == FileMode.Type.SYMLINK && runCatching {
                                    sftp.stat(info.path).type == FileMode.Type.DIRECTORY
                                }.getOrDefault(false)),
                                size = info.attributes.size.takeIf { info.attributes.has(FileAttributes.Flag.SIZE) }
                                    ?: -1L,
                                mtime = info.attributes.mtime.takeIf { info.attributes.has(FileAttributes.Flag.ACMODTIME) }
                                    ?: -1L,
                            )
                        }
                    Result.success(RemoteListing(resolved, entries))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun downloadFile(
        remotePath: String,
        destination: LocalSaveRef,
        maxBytes: Long? = null,
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<Long> =
        withContext(Dispatchers.IO) {
            var lastReported = 0L
            var expectedSize = -1L
            val listener = fileTransferListener { transferred, total ->
                lastReported = transferred
                expectedSize = total
                onProgress(transferred, total)
            }
            try {
                val output = destination.openOutput(append = false)
                    ?: return@withContext Result.failure(IOException("could not open ${destination.displayName} for writing"))
                val bounded = if (maxBytes != null) BoundedOutputStream(output, maxBytes) else output
                val destFile = object : InMemoryDestFile() {
                    override fun getLength(): Long = 0L
                    override fun getOutputStream(): OutputStream = bounded
                    override fun getOutputStream(append: Boolean): OutputStream = bounded
                }
                val (xfer, closeable) = openFileTransfer(requireClient())
                try {
                    xfer.transferListener = listener
                    bounded.use { xfer.download(remotePath, destFile) }
                } finally {
                    runCatching { closeable?.close() }
                }
                if (expectedSize >= 0 && lastReported != expectedSize) {
                    Result.failure(
                        IOException(
                            "Downloaded $lastReported bytes but the remote file is $expectedSize bytes - the transfer looks incomplete"
                        )
                    )
                } else {
                    Result.success(lastReported)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun uploadFile(
        remotePath: String,
        source: LocalFileRef,
        permissions: Int = POSIX_FILE_DEFAULT_PERMISSIONS,
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<Long> =
        withContext(Dispatchers.IO) {
            var lastReported = 0L
            val listener = fileTransferListener { transferred, total ->
                lastReported = transferred
                onProgress(transferred, total)
            }
            try {
                val localSource = object : InMemorySourceFile() {
                    override fun getName(): String = source.displayName
                    override fun getLength(): Long = source.sizeBytes
                    override fun getPermissions(): Int = permissions
                    override fun getInputStream(): InputStream =
                        source.openInput()
                            ?: throw IOException("could not open ${source.displayName} for reading")
                }
                val expectedSize = localSource.length
                val (xfer, closeable) = openFileTransfer(requireClient())
                try {
                    xfer.transferListener = listener
                    xfer.upload(localSource, remotePath)
                } finally {
                    runCatching { closeable?.close() }
                }
                val remoteSize = try {
                    requireClient().newSFTPClient().use { it.stat(remotePath).size }
                } catch (e: IOException) {
                    null
                }
                val problem = uploadVerificationError(remoteSize, expectedSize)
                if (problem != null) Result.failure(IOException(problem)) else Result.success(lastReported)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun makeRemoteDir(path: String): Result<Unit> = sftpOp { it.mkdir(path) }

    suspend fun removeRemoteFile(path: String): Result<Unit> = sftpOp { it.rm(path) }

    suspend fun removeRemoteDir(path: String): Result<Unit> = sftpOp { it.rmdir(path) }

    suspend fun renameRemote(fromPath: String, toPath: String): Result<Unit> =
        sftpOp { it.rename(fromPath, toPath) }

    private suspend fun sftpOp(block: (net.schmizz.sshj.sftp.SFTPClient) -> Unit): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                requireClient().newSFTPClient().use(block)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    // --- Port forwards (T044): same sshj mechanics as Android's SshConnection ----------

    private val localForwarders = java.util.concurrent.ConcurrentHashMap<Long, net.schmizz.sshj.connection.channel.direct.LocalPortForwarder>()
    private val remoteForwards = java.util.concurrent.ConcurrentHashMap<Long, net.schmizz.sshj.connection.channel.forwarded.RemotePortForwarder.Forward>()
    private val dynamicForwarders = java.util.concurrent.ConcurrentHashMap<Long, Socks5Forwarder>()
    private val ephemeralLocalForwarders = java.util.concurrent.ConcurrentHashMap<Int, net.schmizz.sshj.connection.channel.direct.LocalPortForwarder>()
    private val ephemeralTimeoutJobs = java.util.concurrent.ConcurrentHashMap<Int, Job>()
    private val _activeEphemeralPorts = MutableStateFlow<Set<Int>>(emptySet())
    val activeEphemeralPorts: StateFlow<Set<Int>> = _activeEphemeralPorts.asStateFlow()

    data class DesktopExecResult(
        val stdout: String,
        val stderr: String,
        val exitCode: Int?,
        val error: String? = null,
    )

    suspend fun execCapture(command: String, timeoutMs: Long = 10_000L): DesktopExecResult =
        withContext(Dispatchers.IO) {
            try {
                requireClient().startSession().use { session ->
                    val cmd = session.exec(command)
                    val stdout = readStreamCapped(cmd.inputStream, EXEC_CAPTURE_CAP_BYTES)
                    val stderr = readStreamCapped(cmd.errorStream, EXEC_CAPTURE_CAP_BYTES)
                    runCatching { cmd.join(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
                    DesktopExecResult(
                        stdout = stdout.toString(Charsets.UTF_8),
                        stderr = stderr.toString(Charsets.UTF_8),
                        exitCode = cmd.exitStatus,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DesktopExecResult(stdout = "", stderr = "", exitCode = null, error = e.message ?: "exec failed")
            }
        }

    suspend fun startEphemeralLocalForward(
        port: Int,
        autoStopAfterMs: Long = 10 * 60 * 1000L,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (port !in 1024..65535) {
            return@withContext Result.failure(IllegalArgumentException("Port $port must be in 1024..65535"))
        }
        if (ephemeralLocalForwarders.containsKey(port)) {
            ephemeralTimeoutJobs.remove(port)?.cancel()
            ephemeralTimeoutJobs[port] = scope.launch(Dispatchers.IO) {
                delay(autoStopAfterMs)
                stopEphemeralLocalForward(port)
            }
            return@withContext Result.success(Unit)
        }
        try {
            val ssh = requireClient()
            val serverSocket = java.net.ServerSocket()
            serverSocket.reuseAddress = true
            serverSocket.bind(java.net.InetSocketAddress("127.0.0.1", port))
            val params = net.schmizz.sshj.connection.channel.direct.Parameters("127.0.0.1", port, "127.0.0.1", port)
            val forwarder = ssh.newLocalPortForwarder(params, serverSocket)
            ephemeralLocalForwarders[port] = forwarder
            _activeEphemeralPorts.value = ephemeralLocalForwarders.keys.toSet()

            ephemeralTimeoutJobs.remove(port)?.cancel()
            ephemeralTimeoutJobs[port] = scope.launch(Dispatchers.IO) {
                delay(autoStopAfterMs)
                stopEphemeralLocalForward(port)
            }

            scope.launch(Dispatchers.IO) {
                try {
                    forwarder.listen()
                } catch (e: IOException) {
                    logger.debug("ephemeral local forward {} closed: {}", port, e.message)
                } finally {
                    ephemeralTimeoutJobs.remove(port)?.cancel()
                    ephemeralLocalForwarders.remove(port)
                    _activeEphemeralPorts.value = ephemeralLocalForwarders.keys.toSet()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun stopEphemeralLocalForward(port: Int) {
        ephemeralTimeoutJobs.remove(port)?.cancel()
        withContext(Dispatchers.IO) {
            ephemeralLocalForwarders.remove(port)?.let { runCatching { it.close() } }
            _activeEphemeralPorts.value = ephemeralLocalForwarders.keys.toSet()
        }
    }

    /** Fires when a forward's accept loop ends (deliberate stop or IO failure). Set by the UI layer. */
    @Volatile
    var onForwardStopped: (forwardId: Long, error: String?) -> Unit = { _, _ -> }

    suspend fun startLocalForward(
        forwardId: Long,
        bindAddress: String,
        bindPort: Int,
        targetHost: String,
        targetPort: Int,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val ssh = requireClient()
                val serverSocket = java.net.ServerSocket()
                serverSocket.reuseAddress = true
                serverSocket.bind(java.net.InetSocketAddress(bindAddress, bindPort))
                val forwarder = ssh.newLocalPortForwarder(
                    net.schmizz.sshj.connection.channel.direct.Parameters(
                        bindAddress, bindPort, targetHost, targetPort,
                    ),
                    serverSocket,
                )
                localForwarders[forwardId] = forwarder
                scope.launch(Dispatchers.IO) {
                    try {
                        forwarder.listen()
                        onForwardStopped(forwardId, null)
                    } catch (e: IOException) {
                        logger.warn("local forward {} stopped: {}", forwardId, e.message)
                        onForwardStopped(forwardId, e.message ?: "Forward stopped unexpectedly")
                    } finally {
                        localForwarders.remove(forwardId)
                    }
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun startRemoteForward(
        forwardId: Long,
        bindAddress: String,
        bindPort: Int,
        targetHost: String,
        targetPort: Int,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val forward = requireClient().remotePortForwarder.bind(
                    net.schmizz.sshj.connection.channel.forwarded.RemotePortForwarder.Forward(bindAddress, bindPort),
                    net.schmizz.sshj.connection.channel.forwarded.SocketForwardingConnectListener(
                        java.net.InetSocketAddress(targetHost, targetPort),
                    ),
                )
                remoteForwards[forwardId] = forward
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun startDynamicForward(
        forwardId: Long,
        bindAddress: String,
        bindPort: Int,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val serverSocket = java.net.ServerSocket()
                serverSocket.reuseAddress = true
                serverSocket.bind(java.net.InetSocketAddress(bindAddress, bindPort))
                val forwarder = Socks5Forwarder(requireClient(), serverSocket, scope)
                dynamicForwarders[forwardId] = forwarder
                scope.launch(Dispatchers.IO) {
                    try {
                        forwarder.listen()
                        onForwardStopped(forwardId, null)
                    } catch (e: IOException) {
                        logger.warn("dynamic forward {} stopped: {}", forwardId, e.message)
                        onForwardStopped(forwardId, e.message ?: "Forward stopped unexpectedly")
                    } finally {
                        dynamicForwarders.remove(forwardId)
                    }
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun stopForward(forwardId: Long) {
        withContext(Dispatchers.IO) {
            localForwarders.remove(forwardId)?.let { runCatching { it.close() } }
            remoteForwards.remove(forwardId)?.let { forward ->
                runCatching { requireClient().remotePortForwarder.cancel(forward) }
            }
            dynamicForwarders.remove(forwardId)?.let { runCatching { it.close() } }
        }
    }

    fun stopAllForwards() {
        localForwarders.values.forEach { runCatching { it.close() } }
        localForwarders.clear()
        val ssh = client
        remoteForwards.values.forEach { forward ->
            if (ssh != null) runCatching { ssh.remotePortForwarder.cancel(forward) }
        }
        remoteForwards.clear()
        dynamicForwarders.values.forEach { runCatching { it.close() } }
        dynamicForwarders.clear()
        ephemeralTimeoutJobs.values.forEach { it.cancel() }
        ephemeralTimeoutJobs.clear()
        ephemeralLocalForwarders.values.forEach { runCatching { it.close() } }
        ephemeralLocalForwarders.clear()
        _activeEphemeralPorts.value = emptySet()
    }

    /** Resize the emulator (Main) and the remote PTY. Safe to call from the UI thread. */
    fun resize(cols: Int, rows: Int) {
        if (cols < 2 || rows < 2) return
        requestedCols = cols
        requestedRows = rows
        val emu = emulator ?: return
        scope.launch(Dispatchers.Main) {
            if (emu.mColumns == cols && emu.mRows == rows) return@launch
            emu.resize(cols, rows, 0, 0)
            bumpFrame()
            scope.launch(Dispatchers.IO) {
                runCatching { shell?.changeWindowDimensions(cols, rows, 0, 0) }
            }
        }
    }

    /** User keystrokes, already encoded to PTY bytes by the key-capture layer. */
    fun writeInput(bytes: ByteArray) {
        _needsAttention.value = false
        outputWatcher.onUserWrite(bytes)
        writeStdin(bytes, 0, bytes.size)
    }

    /** One extra frame; used by the settings screen after live-recolouring open sessions. */
    fun requestRedraw() = bumpFrame()

    fun disconnect() {
        outputWatcher.cancel()
        verifier?.let { gate.cancel(it) }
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
        outputWatcher.cancel()
        stopAllForwards()
        runCatching { shell?.close() }
        runCatching { client?.disconnect() }
        shell = null
        stdin = null
        client = null
    }

    companion object {
        private val logger = LoggerFactory.getLogger("DesktopSshSession")
        private const val CURSOR_BLINK_INTERVAL_MS = 500L
        private const val EXEC_CAPTURE_CAP_BYTES = 512 * 1024
        private const val MAX_MAIN_BATCH_BYTES = 128 * 1024

        private fun readStreamCapped(stream: InputStream, maxBytes: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (total < maxBytes) {
                val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (n < 0) break
                out.write(buf, 0, n)
                total += n
            }
            return out.toByteArray()
        }
        private val ERROR_LINE_REGEX = Regex(
            "(?i)(?:\\b(?:error|fatal|exception|failed|failures!!!|traceback)\\b[:\\s]|build failed|command failed)",
        )

        /**
         * Builds the connect-time socket factory provider for a host. Fail closed (audit H1):
         * when [useTailscale] is true and the tailnet backend has no proxy socket factory, throw
         * instead of returning null so sshj never falls back to dialing the public network.
         */
        fun socketFactoryProviderFor(
            useTailscale: Boolean,
            backendSocketFactory: () -> javax.net.SocketFactory?,
        ): () -> javax.net.SocketFactory? = {
            if (useTailscale) {
                backendSocketFactory()
                    ?: throw IllegalStateException(
                        "Tailscale is not running; start the tailnet or turn off this host's Tailscale route",
                    )
            } else {
                null
            }
        }
    }
}
