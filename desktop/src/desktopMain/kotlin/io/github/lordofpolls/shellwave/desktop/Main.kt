package io.github.lordofpolls.shellwave.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.lordofpolls.shellwave.core.crypto.CredentialType
import io.github.lordofpolls.shellwave.core.db.DesktopDatabaseFactory
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.di.AppContainer
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import io.github.lordofpolls.shellwave.platform.DesktopPlatformClipboard
import io.github.lordofpolls.shellwave.platform.DesktopPlatformLinkOpener
import io.github.lordofpolls.shellwave.platform.DesktopSystemAppearanceProvider
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ssh.HostVerificationGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Linux desktop entry point (specs/001-linux-desktop-client, US1/T025 + T026): single
 * Compose window, collapsible host sidebar, tab strip, live SSH terminals, TOFU dialog,
 * close confirmation while sessions are active, and single-instance `ssh://` forwarding
 * via [SingleInstanceGuard]. Passwords/passphrases are kept in memory only until the
 * US2 vault (`MasterKeyProvider`) lands - host rows persist (non-secret).
 */
fun main(args: Array<String>) {
    val activateUri = args.firstOrNull { it.startsWith("ssh://") }
    val guard = SingleInstanceGuard()
    when (guard.tryAcquire(activateUri)) {
        SingleInstanceGuard.AcquireResult.Primary -> runApplication(guard, activateUri)
        SingleInstanceGuard.AcquireResult.SecondaryNotified -> {
            println("ShellSurge is already running; activated the existing window.")
            guard.close()
        }
        is SingleInstanceGuard.AcquireResult.Unguarded -> runApplication(guard, activateUri)
    }
}

private fun runApplication(guard: SingleInstanceGuard, initialUri: String?) = application {
    val dataDir = xdgDir("XDG_DATA_HOME", ".local/share").resolve("shellsurge").apply { mkdirs() }
    val configDir = xdgDir("XDG_CONFIG_HOME", ".config").resolve("shellsurge").apply { mkdirs() }

    val container = remember {
        AppContainer(
            databaseProvider = { DesktopDatabaseFactory.create(dataDir.resolve("shellsurge.db")) },
            keyValueStore = DesktopKeyValueStore(configDir.resolve("prefs.json")),
            platformClipboard = DesktopPlatformClipboard(),
            platformLinkOpener = DesktopPlatformLinkOpener(),
            systemAppearance = DesktopSystemAppearanceProvider(),
        )
    }
    DisposableEffect(container) {
        onDispose { container.database.close() }
    }

    val scope = rememberCoroutineScope()
    val gate = remember { HostVerificationGate() }
    val hosts by container.hostDao.observeAll().collectAsState(initial = emptyList())
    val passwords = remember { mutableStateMapOf<Long, String>() }
    val keyPassphrases = remember { mutableStateMapOf<Long, String>() }

    var tabs by remember { mutableStateOf<List<DesktopTab>>(emptyList()) }
    var selectedTabId by remember { mutableStateOf<Long?>(null) }
    var showAddHost by remember { mutableStateOf(false) }
    var passwordPromptFor by remember { mutableStateOf<HostEntity?>(null) }
    var confirmClose by remember { mutableStateOf(false) }
    var fontSizeSp by remember { mutableStateOf(14f) }

    fun closeTab(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        tab.session.disconnect()
        tabs = tabs.filterNot { it.id == id }
        if (selectedTabId == id) {
            selectedTabId = tabs.firstOrNull()?.id
        }
    }

    fun connect(host: HostEntity, auth: AuthMethod) {
        val label = host.label ?: "${host.hostname}:${host.port}"
        val session = DesktopSshSession(
            label = label,
            knownHostsFile = dataDir.resolve("known_hosts"),
            gate = gate,
        )
        val tab = DesktopTab(id = System.nanoTime(), label = label, session = session)
        tabs = tabs + tab
        selectedTabId = tab.id
        session.connect(host.hostname, host.port, host.username, auth)
        scope.launch {
            withContext(Dispatchers.IO) { container.hostDao.touchLastConnected(host.id, System.currentTimeMillis()) }
        }
    }

    fun connectHost(host: HostEntity) {
        scope.launch {
            val credential = withContext(Dispatchers.IO) { container.credentialDao.getById(host.credentialId) }
            when (credential?.type) {
                CredentialType.PRIVATE_KEY.name -> {
                    val keyPath = container.keyValueStore.getString("host.${host.id}.keyPath", null)
                    val pem = keyPath?.let { runCatching { File(it).readText() }.getOrNull() }
                    if (pem == null) {
                        // No readable key file recorded - surface via a tab-less failure is
                        // confusing; the add-host dialog is where the path gets fixed.
                        return@launch
                    }
                    val cert = keyPath.removeSuffix(".pub").let { base ->
                        val certFile = File("$base-cert.pub")
                        if (certFile.exists()) runCatching { certFile.readText() }.getOrNull() else null
                    }
                    connect(
                        host,
                        AuthMethod.PrivateKey(
                            privateKeyPem = pem,
                            passphrase = keyPassphrases[host.id],
                            certificate = cert,
                        ),
                    )
                }
                else -> {
                    val password = passwords[host.id]
                    if (password != null) {
                        connect(host, AuthMethod.Password(password))
                    } else {
                        passwordPromptFor = host
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { tabs.forEach { it.session.disconnect() } }
    }

    val windowState = rememberWindowState(
        width = container.keyValueStore.getInt("window.widthDp", 1100).dp,
        height = container.keyValueStore.getInt("window.heightDp", 750).dp,
    )
    var lastWindowW = windowState.size.width.value
    var lastWindowH = windowState.size.height.value
    SideEffect {
        lastWindowW = windowState.size.width.value
        lastWindowH = windowState.size.height.value
    }
    DisposableEffect(Unit) {
        onDispose {
            container.keyValueStore.putInt("window.widthDp", lastWindowW.toInt())
            container.keyValueStore.putInt("window.heightDp", lastWindowH.toInt())
        }
    }

    // Single-instance activation (T026): a secondary launch (or an ssh:// click via the
    // desktop entry's x-scheme-handler) raises this window and routes the URI through the
    // normal saved-host connect path — TOFU verification is never bypassed.
    val pendingActivate = remember { kotlinx.coroutines.flow.MutableStateFlow(initialUri) }
    var activateSignal by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        guard.startServing { uri ->
            scope.launch(Dispatchers.Main) {
                pendingActivate.value = uri
                activateSignal++
            }
        }
        onDispose { guard.close() }
    }
    LaunchedEffect(activateSignal) {
        if (activateSignal > 0) windowState.isMinimized = false
    }
    LaunchedEffect(pendingActivate.value, hosts) {
        val uri = pendingActivate.value ?: return@LaunchedEffect
        val target = SingleInstanceGuard.parseSshUri(uri) ?: run {
            pendingActivate.value = null
            return@LaunchedEffect
        }
        val match = hosts.firstOrNull {
            it.hostname == target.host && it.port == target.port &&
                (target.username == null || target.username == it.username)
        } ?: return@LaunchedEffect
        pendingActivate.value = null
        windowState.isMinimized = false
        connectHost(match)
    }

    Window(
        onCloseRequest = {
            if (tabs.any { it.session.status.value is DesktopSshSession.Status.Connected }) {
                confirmClose = true
            } else {
                exitApplication()
            }
        },
        title = "ShellSurge",
        state = windowState,
    ) {
        MaterialTheme {
            Row(Modifier.fillMaxSize()) {
                HostSidebar(
                    hosts = hosts,
                    onAddHost = { showAddHost = true },
                    onConnect = ::connectHost,
                    modifier = Modifier.width(260.dp).fillMaxHeight(),
                )
                Column(Modifier.fillMaxSize()) {
                    TabStrip(
                        tabs = tabs,
                        selectedId = selectedTabId,
                        onSelect = { selectedTabId = it },
                        onClose = ::closeTab,
                    )
                    val selected = tabs.firstOrNull { it.id == selectedTabId }
                    if (selected == null) {
                        Text(
                            "Add a host on the left, then Connect to open a terminal.",
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        DesktopTerminalView(
                            session = selected.session,
                            fontSizeSp = fontSizeSp,
                            clipboard = container.platformClipboard,
                            linkOpener = container.platformLinkOpener,
                            onFontZoom = { delta -> fontSizeSp = (fontSizeSp + delta).coerceIn(8f, 32f) },
                            onNewTab = { showAddHost = true },
                            onCloseTab = { closeTab(selected.id) },
                            onCycleTab = { dir ->
                                val idx = tabs.indexOfFirst { it.id == selected.id }
                                if (idx >= 0 && tabs.isNotEmpty()) {
                                    selectedTabId = tabs[(idx + dir).mod(tabs.size)].id
                                }
                            },
                        )
                    }
                }
            }
        }

        if (showAddHost) {
            AddHostDialog(
                onDismiss = { showAddHost = false },
                onSave = { draft ->
                    showAddHost = false
                    scope.launch {
                        val credentialId = withContext(Dispatchers.IO) {
                            container.credentialDao.insert(
                                CredentialEntity(
                                    type = draft.authType.name,
                                    label = draft.hostname,
                                    keystoreAlias = null,
                                    secretIv = null,
                                    secretCiphertext = null,
                                    passphraseIv = null,
                                    passphraseCiphertext = null,
                                    publicKeyText = null,
                                    createdAt = System.currentTimeMillis(),
                                )
                            )
                        }
                        val hostId = withContext(Dispatchers.IO) {
                            container.hostDao.insert(
                                HostEntity(
                                    label = draft.label.ifBlank { null },
                                    hostname = draft.hostname,
                                    port = draft.port,
                                    username = draft.username,
                                    credentialId = credentialId,
                                    lastConnectedAt = null,
                                    createdAt = System.currentTimeMillis(),
                                )
                            )
                        }
                        when (draft.authType) {
                            CredentialType.PASSWORD ->
                                passwords[hostId] = draft.password
                            CredentialType.PRIVATE_KEY -> {
                                container.keyValueStore.putString("host.$hostId.keyPath", draft.keyPath)
                                draft.passphrase.takeIf { it.isNotEmpty() }?.let { keyPassphrases[hostId] = it }
                            }
                            else -> Unit
                        }
                    }
                },
            )
        }

        passwordPromptFor?.let { host ->
            var password by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { passwordPromptFor = null },
                title = { Text("Password for ${host.username}@${host.hostname}") },
                text = {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (kept in memory only for now)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        passwords[host.id] = password
                        passwordPromptFor = null
                        connect(host, AuthMethod.Password(password))
                    }) { Text("Connect") }
                },
                dismissButton = {
                    TextButton(onClick = { passwordPromptFor = null }) { Text("Cancel") }
                },
            )
        }

        val verification by gate.pending.collectAsState()
        verification.values.firstOrNull()?.let { request ->
            AlertDialog(
                onDismissRequest = { request.decide(false) },
                title = { Text(if (request.isMismatch) "Host key changed!" else "Verify host key") },
                text = {
                    Text(
                        buildString {
                            append("${request.hostname}\n")
                            append("Type: ${request.keyType}\n")
                            append("SHA256: ${request.fingerprint}\n")
                            if (request.isMismatch) {
                                append("\nThis key differs from the trusted one. " +
                                    "Only continue if you expected the rotation.")
                            }
                        }
                    )
                },
                confirmButton = {
                    TextButton(onClick = { request.decide(true) }) { Text("Trust") }
                },
                dismissButton = {
                    TextButton(onClick = { request.decide(false) }) { Text("Reject") }
                },
            )
        }

        if (confirmClose) {
            AlertDialog(
                onDismissRequest = { confirmClose = false },
                title = { Text("Close ShellSurge?") },
                text = { Text("Active SSH sessions will be disconnected.") },
                confirmButton = {
                    TextButton(onClick = {
                        tabs.forEach { it.session.disconnect() }
                        exitApplication()
                    }) { Text("Disconnect and quit") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClose = false }) { Text("Cancel") }
                },
            )
        }
    }
}

private data class DesktopTab(
    val id: Long,
    val label: String,
    val session: DesktopSshSession,
)

private data class HostDraft(
    val label: String,
    val hostname: String,
    val port: Int,
    val username: String,
    val authType: CredentialType,
    val password: String,
    val keyPath: String,
    val passphrase: String,
)

@Composable
private fun HostSidebar(
    hosts: List<HostEntity>,
    onAddHost: () -> Unit,
    onConnect: (HostEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(8.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text("Hosts", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.padding(4.dp))
        if (hosts.isEmpty()) {
            Text("No hosts yet.", style = MaterialTheme.typography.bodySmall)
        }
        hosts.forEach { host ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(host.label ?: host.hostname, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${host.username}@${host.hostname}:${host.port}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = { onConnect(host) }) { Text("Connect") }
            }
        }
        Spacer(Modifier.padding(6.dp))
        Button(onClick = onAddHost, modifier = Modifier.fillMaxWidth()) {
            Text("Add host")
        }
    }
}

@Composable
private fun TabStrip(
    tabs: List<DesktopTab>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    onClose: (Long) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        tabs.forEach { tab ->
            val selected = tab.id == selectedId
            Row(
                Modifier
                    .clickable { onSelect(tab.id) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent),
            ) {
                Text(tab.label, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "  ✕",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable { onClose(tab.id) }.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DesktopTerminalView(
    session: DesktopSshSession,
    fontSizeSp: Float,
    clipboard: PlatformClipboard,
    linkOpener: io.github.lordofpolls.shellwave.platform.PlatformLinkOpener,
    onFontZoom: (Float) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: () -> Unit,
    onCycleTab: (Int) -> Unit,
) {
    DisposableEffect(session) {
        onDispose { /* session lifecycle owned by tab close / window exit */ }
    }
    val status by session.status.collectAsState()
    val frame by session.frame.collectAsState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val renderer = remember(fontSizeSp, density) {
        SkiaTerminalRenderer(with(density) { fontSizeSp.sp.toPx() })
    }
    val focusRequester = remember(session) { FocusRequester() }
    var topRow by remember(session) { mutableStateOf(0) }
    var lastGrid by remember(session) { mutableStateOf(80 to 24) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(session) { runCatching { focusRequester.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        BoxWithStatus(status, session.label)
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF1A1A1A))
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val ctrl = event.isCtrlPressed
                    val shift = event.isShiftPressed
                    val alt = event.isAltPressed
                    val key = event.key

                    // App shortcuts: Ctrl+Shift+* and Ctrl+Tab only - never a bare PTY chord.
                    if (ctrl && shift) {
                        when (key) {
                            Key.C -> {
                                val emu = session.emulator
                                if (emu != null) {
                                    val text = emu.screen.getSelectedText(0, 0, emu.mColumns, emu.mRows).trimEnd()
                                    clipboard.copyText(session.label, text)
                                }
                                return@onPreviewKeyEvent true
                            }
                            Key.V -> {
                                clipboard.pasteText()?.let { session.writeInput(it.toByteArray(Charsets.UTF_8)) }
                                return@onPreviewKeyEvent true
                            }
                            Key.T -> { onNewTab(); return@onPreviewKeyEvent true }
                            Key.W -> { onCloseTab(); return@onPreviewKeyEvent true }
                            Key.Tab -> { onCycleTab(-1); return@onPreviewKeyEvent true }
                            else -> Unit
                        }
                    }
                    if (ctrl && !shift) {
                        when (key) {
                            Key.Tab -> { onCycleTab(1); return@onPreviewKeyEvent true }
                            Key.Equals -> { onFontZoom(1f); return@onPreviewKeyEvent true }
                            Key.Minus -> { onFontZoom(-1f); return@onPreviewKeyEvent true }
                            Key.Zero -> { onFontZoom(14f - fontSizeSp); return@onPreviewKeyEvent true }
                            else -> Unit
                        }
                    }

                    val emu = session.emulator ?: return@onPreviewKeyEvent false
                    val bytes = DesktopKeyCapture.ptyBytes(
                        key = key,
                        ctrl = ctrl,
                        alt = alt,
                        shift = shift,
                        nativeCodePoint = event.utf16CodePoint,
                        cursorApp = emu.isCursorKeysApplicationMode,
                        keypadApp = emu.isKeypadApplicationMode,
                    ) ?: return@onPreviewKeyEvent false
                    topRow = 0 // typing always returns to the live bottom, like every terminal
                    session.writeInput(bytes)
                    true
                }
                .onSizeChanged { size ->
                    if (size.width == 0 || size.height == 0) return@onSizeChanged
                    val grid = renderer.gridSize(size.width.toFloat(), size.height.toFloat())
                    if (grid != lastGrid) {
                        lastGrid = grid
                        session.resize(grid.first, grid.second)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION")
                frame // read in draw phase: redraws without recomposing on new output
                val emu = session.emulator ?: return@Canvas
                with(renderer) { render(emu, topRow = topRow) }
            }
            io.github.lordofpolls.shellwave.terminal.DesktopTerminalPointerOverlay(
                emulatorProvider = { session.emulator },
                fontWidthPx = renderer.metrics.fontWidth,
                lineHeightPx = renderer.metrics.lineHeight,
                clipboard = clipboard,
                linkOpener = linkOpener,
                osc8Links = { session.osc8Links.value },
                mouseMode = { session.mouseMode.value },
                onPasteText = { text ->
                    topRow = 0
                    session.writeInput(text.toByteArray(Charsets.UTF_8))
                },
                onMouseBytes = { session.writeInput(it) },
                onScrollRows = { delta ->
                    val emu = session.emulator
                    val minTop = -(emu?.screen?.activeTranscriptRows ?: 0)
                    topRow = (topRow + delta).coerceIn(minTop, 0)
                },
                onActivate = { runCatching { focusRequester.requestFocus() } },
                topRowProvider = { topRow },
            )
        }
    }
}

@Composable
private fun BoxWithStatus(status: DesktopSshSession.Status, label: String) {
    val text = when (val s = status) {
        DesktopSshSession.Status.Idle -> null
        DesktopSshSession.Status.Connecting -> "Connecting to $label… (host-key prompt may appear)"
        DesktopSshSession.Status.Connected -> null
        is DesktopSshSession.Status.Disconnected -> "Disconnected: ${s.reason ?: ""}"
        is DesktopSshSession.Status.Failed -> "Failed: ${s.message}"
    }
    if (text != null) {
        Text(
            text,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(8.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AddHostDialog(
    onDismiss: () -> Unit,
    onSave: (HostDraft) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var hostname by remember { mutableStateOf("127.0.0.1") }
    var port by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf(System.getProperty("user.name") ?: "") }
    var authType by remember { mutableStateOf(CredentialType.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var keyPath by remember { mutableStateOf("${System.getProperty("user.home")}/.ssh/id_ed25519") }
    var passphrase by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add host") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(label, { label = it }, label = { Text("Label (optional)") }, singleLine = true)
                OutlinedTextField(hostname, { hostname = it }, label = { Text("Hostname") }, singleLine = true)
                OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true)
                OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true)
                Row {
                    RadioButton(authType == CredentialType.PASSWORD, { authType = CredentialType.PASSWORD })
                    Text("Password", Modifier.padding(top = 12.dp))
                    RadioButton(authType == CredentialType.PRIVATE_KEY, { authType = CredentialType.PRIVATE_KEY })
                    Text("Private key file", Modifier.padding(top = 12.dp))
                }
                if (authType == CredentialType.PASSWORD) {
                    OutlinedTextField(
                        password, { password = it },
                        label = { Text("Password (memory only; vault in US2)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                } else {
                    OutlinedTextField(keyPath, { keyPath = it }, label = { Text("Key file path") }, singleLine = true)
                    OutlinedTextField(
                        passphrase, { passphrase = it },
                        label = { Text("Key passphrase (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = hostname.isNotBlank() && username.isNotBlank() && port.toIntOrNull() != null,
                onClick = {
                    onSave(
                        HostDraft(
                            label = label,
                            hostname = hostname.trim(),
                            port = port.toInt(),
                            username = username.trim(),
                            authType = authType,
                            password = password,
                            keyPath = keyPath.trim(),
                            passphrase = passphrase,
                        )
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun xdgDir(env: String, fallbackSuffix: String): File {
    val fromEnv = System.getenv(env)?.takeIf { it.isNotBlank() }
    return if (fromEnv != null) File(fromEnv) else File(System.getProperty("user.home"), fallbackSuffix)
}
