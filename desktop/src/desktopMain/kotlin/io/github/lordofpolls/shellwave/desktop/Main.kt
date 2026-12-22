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
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.lordofpolls.shellwave.core.crypto.CredentialType
import io.github.lordofpolls.shellwave.core.crypto.DesktopCredentialResolver
import io.github.lordofpolls.shellwave.core.crypto.DesktopMasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.VaultCapabilities
import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.DesktopTailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.core.db.DesktopDatabaseFactory
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.di.AppContainer
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import io.github.lordofpolls.shellwave.platform.DesktopPlatformClipboard
import io.github.lordofpolls.shellwave.platform.DesktopFileTransfer
import io.github.lordofpolls.shellwave.platform.DesktopPlatformLinkOpener
import io.github.lordofpolls.shellwave.platform.DesktopPlatformNotifier
import io.github.lordofpolls.shellwave.platform.DesktopSystemAppearanceProvider
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ssh.HostVerificationGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
    // Tailscale node state is *state*, not user data (spec plan.md: XDG_STATE_HOME): it must not
    // ride along in backups/syncs of $XDG_DATA_HOME. Pre-state-home releases kept it under the
    // data dir; that whole directory moves on first run so an existing login survives.
    val stateDir = xdgDir("XDG_STATE_HOME", ".local/state").resolve("shellsurge")
    val tailscaleStateDir = stateDir.resolve("tailscale")
    java.nio.file.Files.createDirectories(tailscaleStateDir.toPath())
    runCatching {
        java.nio.file.Files.setPosixFilePermissions(
            tailscaleStateDir.toPath(),
            java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"),
        )
    }
    val legacyTailscaleDir = dataDir.resolve("tailscale")
    // Gate on tailscaled.state, not go_stage.txt: a failed earlier start also writes
    // go_stage.txt, which would strand the sealed key and login state under the data
    // dir where backups pick them up (audit L6). tailscaled.state exists only after a
    // real start has landed state in this directory.
    if (legacyTailscaleDir.exists() && !tailscaleStateDir.resolve("tailscaled.state").exists()) {
        // Move preserves the sealed auth key and the tsnet login state in one rename.
        runCatching {
            legacyTailscaleDir.listFiles()?.forEach { child ->
                java.nio.file.Files.move(
                    child.toPath(),
                    tailscaleStateDir.resolve(child.name).toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
            legacyTailscaleDir.delete()
        }
    }

    val awtWindowRef = remember { mutableStateOf<java.awt.Window?>(null) }
    val container = remember {
        AppContainer(
            databaseProvider = { DesktopDatabaseFactory.create(dataDir.resolve("shellsurge.db")) },
            keyValueStore = DesktopKeyValueStore(configDir.resolve("prefs.json")),
            platformClipboard = DesktopPlatformClipboard(),
            platformLinkOpener = DesktopPlatformLinkOpener(),
            systemAppearance = DesktopSystemAppearanceProvider(),
            platformFileTransfer = DesktopFileTransfer(),
            platformNotifier = DesktopPlatformNotifier(
                isWindowFocused = { awtWindowRef.value?.isFocused == true },
            ),
        )
    }
    DisposableEffect(container) {
        onDispose { container.database.close() }
    }

    val scope = rememberCoroutineScope()
    val gate = remember { HostVerificationGate() }
    // Desktop vault (T034): Secret Portal auto-unlock where available, Argon2id passphrase
    // otherwise. Secrets are sealed into credential rows; nothing secret reaches prefs.json.
    val masterKey = remember(container) {
        DesktopMasterKeyProvider(
            stateDir = dataDir,
            idleLockMinutesProvider = {
                container.keyValueStore.getInt("vaultIdleLockMinutes", DesktopMasterKeyProvider.DEFAULT_IDLE_LOCK_MINUTES)
            },
        )
    }
    val credentialResolver = remember(container, masterKey) {
        DesktopCredentialResolver(container.credentialDao, masterKey)
    }
    // Embedded Tailscale (T040): spawns shellsurge-tsbridge on Start; state under dataDir.
    val tailscaleBackend = remember(container, masterKey) {
        DesktopTailscaleBackend(
            stateDir = dataDir.resolve("tailscale"),
            masterKey = masterKey,
        )
    }
    DisposableEffect(tailscaleBackend) {
        onDispose { tailscaleBackend.close() }
    }
    val scriptRunner = remember(container, gate) {
        io.github.lordofpolls.shellwave.ssh.ScriptRunner(
            knownHostsFile = dataDir.resolve("known_hosts"),
            keyValueStore = container.keyValueStore,
            hostVerificationGate = gate,
            keyboardInteractiveGate = io.github.lordofpolls.shellwave.ssh.KeyboardInteractiveGate(),
        )
    }
    val hosts by container.hostDao.observeAll().collectAsState(initial = emptyList())
    val passwords = remember { mutableStateMapOf<Long, String>() }
    val keyPassphrases = remember { mutableStateMapOf<Long, String>() }

    var tabs by remember { mutableStateOf<List<DesktopTab>>(emptyList()) }
    var selectedTabId by remember { mutableStateOf<Long?>(null) }
    var splitTabId by remember { mutableStateOf<Long?>(null) }
    var sidebarCollapsed by remember { mutableStateOf(false) }
    var editingHost by remember { mutableStateOf<HostEntity?>(null) }
    var showHostEditor by remember { mutableStateOf(false) }
    var hostToDelete by remember { mutableStateOf<HostEntity?>(null) }
    var hostSearch by remember { mutableStateOf("") }
    val groups by container.groupDao.observeAll().collectAsState(initial = emptyList())
    var scriptsHost by remember { mutableStateOf<HostEntity?>(null) }
    var tunnelsHost by remember { mutableStateOf<HostEntity?>(null) }
    var editTabId by remember { mutableStateOf<Long?>(null) }
    var showEditPathPrompt by remember { mutableStateOf(false) }
    var editRemotePath by remember { mutableStateOf<String?>(null) }
    var editRemoteText by remember { mutableStateOf<String?>(null) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var showShortcuts by remember { mutableStateOf(false) }
    var browseTabId by remember { mutableStateOf<Long?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    var tunnelsVersion by remember { mutableStateOf(0) }
    val allScripts by container.scriptDao.observeAll().collectAsState(initial = emptyList())
    var passwordPromptFor by remember { mutableStateOf<HostEntity?>(null) }
    var confirmClose by remember { mutableStateOf(false) }
    var fontSizeSp by remember { mutableStateOf(14f) }

    fun closeTab(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        tab.session.disconnect()
        tabs = tabs.filterNot { it.id == id }
        if (splitTabId == id) splitTabId = null
        if (selectedTabId == id) {
            selectedTabId = tabs.firstOrNull()?.id
        }
    }

    val aiKeyStore = remember(masterKey) {
        io.github.lordofpolls.shellwave.core.ai.AiApiKeyStore(
            masterKey = masterKey,
            sealedFile = dataDir.resolve("ai_api_key.sealed"),
        )
    }
    suspend fun resolveAuthForHost(host: HostEntity): AuthMethod? {
        val credential = withContext(Dispatchers.IO) { container.credentialDao.getById(host.credentialId) }
            ?: return null
        if (credentialResolver.hasSealedSecret(credential)) {
            return runCatching {
                withContext(Dispatchers.IO) { credentialResolver.resolveAuthMethod(credential) }
            }.getOrNull()
        }
        return when (credential.type) {
            CredentialType.PRIVATE_KEY.name -> {
                val keyPath = container.keyValueStore.getString("host.${host.id}.keyPath", null)
                val pem = keyPath?.let { runCatching { File(it).readText() }.getOrNull() } ?: return null
                AuthMethod.PrivateKey(pem, keyPassphrases[host.id], null)
            }
            else -> passwords[host.id]?.let { AuthMethod.Password(it) }
        }
    }
    val vaultCapabilities by masterKey.capabilities.collectAsState()
    var unlockDismissedForState by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf<String?>(null) }
    suspend fun resolveGroupId(name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val existing = container.groupDao.observeAll().first().firstOrNull {
                it.name.equals(trimmed, ignoreCase = true)
            }
            existing?.id ?: container.groupDao.insert(
                io.github.lordofpolls.shellwave.core.db.entities.GroupEntity(
                    name = trimmed,
                    color = io.github.lordofpolls.shellwave.core.db.entities.GroupEntity.SWATCHES.first(),
                )
            )
        }
    }

    /** Shared add/edit save path (T024): seals changed secrets, keeps unchanged ones. */
    suspend fun saveHostDraft(
        draft: io.github.lordofpolls.shellwave.feature.host.SharedHostDraft,
        existing: HostEntity?,
    ) {
        val groupId = resolveGroupId(draft.groupName)
        val credentialId: Long = withContext(Dispatchers.IO) {
            when (draft.authType) {
                CredentialType.PASSWORD -> {
                    if (existing != null && draft.password.isBlank()) existing.credentialId
                    else credentialResolver.sealNewCredential(
                        CredentialType.PASSWORD, draft.hostname,
                        draft.password.toByteArray(Charsets.UTF_8),
                    )
                }
                CredentialType.PRIVATE_KEY -> {
                    val storedKeyPath = existing?.let {
                        container.keyValueStore.getString("host.${it.id}.keyPath", null)
                    }
                    val pem = DesktopCredentialResolver.readKeyFile(draft.keyPath)
                    val changed = existing == null || pem != null &&
                        (draft.keyPath != storedKeyPath || draft.passphrase.isNotBlank())
                    if (!changed && existing != null) {
                        existing.credentialId
                    } else {
                        credentialResolver.sealNewCredential(
                            type = CredentialType.PRIVATE_KEY,
                            label = draft.hostname,
                            secret = pem?.toByteArray(Charsets.UTF_8),
                            passphrase = draft.passphrase.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8),
                            publicKeyText = pem?.let {
                                DesktopCredentialResolver.publicKeyLineOf(it, draft.passphrase, draft.label)
                            },
                        )
                    }
                }
                else -> existing?.credentialId ?: container.credentialDao.insert(
                    io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity(
                        type = draft.authType.name, label = draft.hostname,
                        keystoreAlias = null, secretIv = null, secretCiphertext = null,
                        passphraseIv = null, passphraseCiphertext = null,
                        publicKeyText = null, createdAt = System.currentTimeMillis(),
                    )
                )
            }
        }
        val hostId = withContext(Dispatchers.IO) {
            if (existing == null) {
                container.hostDao.insert(
                    HostEntity(
                        label = draft.label.ifBlank { null },
                        hostname = draft.hostname,
                        port = draft.port,
                        username = draft.username,
                        credentialId = credentialId,
                        lastConnectedAt = null,
                        createdAt = System.currentTimeMillis(),
                        groupId = groupId,
                    )
                )
            } else {
                container.hostDao.update(
                    existing.copy(
                        label = draft.label.ifBlank { null },
                        hostname = draft.hostname,
                        port = draft.port,
                        username = draft.username,
                        credentialId = credentialId,
                        groupId = groupId,
                    )
                )
                existing.id
            }
        }
        if (draft.authType == CredentialType.PRIVATE_KEY && draft.keyPath.isNotBlank()) {
            container.keyValueStore.putString("host.$hostId.keyPath", draft.keyPath)
        }
        container.keyValueStore.putBoolean("host.$hostId.useTailscale", draft.useTailscale)
        // Drop the superseded credential row when nothing else references it.
        if (existing != null && existing.credentialId != credentialId) {
            withContext(Dispatchers.IO) {
                if (container.hostDao.countHostsUsingCredential(existing.credentialId) == 0) {
                    container.credentialDao.getById(existing.credentialId)?.let {
                        container.credentialDao.delete(it)
                    }
                }
            }
        }
    }

    suspend fun importSshConfig() {
        val picked = container.platformFileTransfer.pickTextFileContent(1024L * 1024L) ?: return
        val parsed = io.github.lordofpolls.shellwave.ssh.parseSshConfig(
            picked.bytes.toString(Charsets.UTF_8)
        )
        withContext(Dispatchers.IO) {
            parsed.hosts.forEach { parsedHost ->
                val identityPath = parsedHost.identityFiles.firstOrNull { raw ->
                    val expanded = raw.removePrefix("~/").let {
                        if (raw.startsWith("~/")) "${System.getProperty("user.home")}/$it" else it
                    }
                    DesktopCredentialResolver.readKeyFile(expanded) != null
                }
                val pem = identityPath?.let { raw ->
                    val expanded = if (raw.startsWith("~/")) {
                        "${System.getProperty("user.home")}/${raw.removePrefix("~/")}"
                    } else raw
                    DesktopCredentialResolver.readKeyFile(expanded)
                }
                val credentialId = if (pem != null) {
                    credentialResolver.sealNewCredential(
                        CredentialType.PRIVATE_KEY, parsedHost.alias,
                        pem.toByteArray(Charsets.UTF_8),
                        publicKeyText = DesktopCredentialResolver.publicKeyLineOf(pem, null, parsedHost.alias),
                    )
                } else {
                    container.credentialDao.insert(
                        io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity(
                            type = CredentialType.KEYBOARD_INTERACTIVE.name,
                            label = parsedHost.alias,
                            keystoreAlias = null, secretIv = null, secretCiphertext = null,
                            passphraseIv = null, passphraseCiphertext = null,
                            publicKeyText = null, createdAt = System.currentTimeMillis(),
                        )
                    )
                }
                container.hostDao.insert(
                    HostEntity(
                        label = parsedHost.alias,
                        hostname = parsedHost.hostName,
                        port = parsedHost.port ?: 22,
                        username = parsedHost.user ?: System.getProperty("user.name") ?: "",
                        credentialId = credentialId,
                        lastConnectedAt = null,
                        createdAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    fun connect(host: HostEntity, auth: AuthMethod) {
        val label = host.label ?: "${host.hostname}:${host.port}"
        val useTailscale = container.keyValueStore.getBoolean("host.${host.id}.useTailscale", false)
        val tabId = System.nanoTime()
        val session = DesktopSshSession(
            label = label,
            knownHostsFile = dataDir.resolve("known_hosts"),
            gate = gate,
            socketFactoryProvider = {
                if (useTailscale) {
                    // Fail closed (audit H1): with the tailnet down, a null factory would
                    // silently fall back to sshj's direct socket, sending credentials to
                    // whatever answers the bare hostname on the public network. The throw
                    // lands in DesktopSshSession's connect try and becomes Status.Failed.
                    tailscaleBackend.socketFactory()
                        ?: throw IllegalStateException(
                            "Tailscale is not running; start the tailnet or turn off this host's Tailscale route",
                        )
                } else {
                    null
                }
            },
            notifier = container.platformNotifier,
            notificationSessionId = tabId,
            notificationHostId = host.id,
            colorScheme = colorScheme,
            cursorStyle = TerminalCursorStyle.fromStored(terminalProfile.cursorStyle),
            cursorBlink = terminalProfile.cursorBlink,
            transcriptRows = terminalProfile.scrollbackLines,
            bellMode = BellPreferences.get(container.keyValueStore),
            commandNotificationsEnabled = {
                NotificationPreferences.isCommandNotifyEnabled(container.keyValueStore)
            },
        )
        val forwardManager = io.github.lordofpolls.shellwave.ssh.PortForwardManager(
            startLocal = { id, bind, bindPort, targetHost, targetPort ->
                session.startLocalForward(id, bind, bindPort, targetHost, targetPort)
            },
            startRemote = { id, bind, bindPort, targetHost, targetPort ->
                session.startRemoteForward(id, bind, bindPort, targetHost, targetPort)
            },
            startDynamic = { id, bind, bindPort ->
                session.startDynamicForward(id, bind, bindPort)
            },
            stopForwardCallback = { id -> session.stopForward(id) },
            onUpdated = { tunnelsVersion++ },
        )
        session.onForwardStopped = { forwardId, error ->
            forwardManager.handleStopped(forwardId, error)
        }
        val tab = DesktopTab(
            id = tabId, label = label, session = session,
            hostId = host.id, forwardManager = forwardManager,
        )
        tabs = tabs + tab
        selectedTabId = tab.id
        session.connect(host.hostname, host.port, host.username, auth)
        scope.launch {
            withContext(Dispatchers.IO) { container.hostDao.touchLastConnected(host.id, System.currentTimeMillis()) }
        }
        // Auto-start this host's flagged forwards once connected (T044).
        scope.launch {
            var autoStarted = false
            session.status.collect { st ->
                if (!autoStarted && st is DesktopSshSession.Status.Connected) {
                    autoStarted = true
                    val forwards = withContext(Dispatchers.IO) {
                        container.portForwardDao.getForHost(host.id)
                    }
                    forwards.filter { it.autoStart }.forEach { forwardManager.start(it) }
                }
            }
        }
    }

    fun connectHost(host: HostEntity) {
        scope.launch {
            val credential = withContext(Dispatchers.IO) { container.credentialDao.getById(host.credentialId) }
            if (credential == null) return@launch

            // Sealed rows (everything saved since T034): unseal through the vault. A locked
            // vault surfaces the unlock dialog instead of a half-opened tab.
            if (credentialResolver.hasSealedSecret(credential)) {
                val auth = runCatching {
                    withContext(Dispatchers.IO) { credentialResolver.resolveAuthMethod(credential) }
                }.getOrElse {
                    unlockDismissedForState = "" // re-show the unlock dialog
                    return@launch
                }
                if (auth != null) {
                    connect(host, auth)
                    return@launch
                }
            }

            // Legacy rows (pre-T034): key file path / in-memory password still work, and a
            // prompted password is sealed into the row so the next connect needs no prompt.
            when (credential.type) {
                CredentialType.PRIVATE_KEY.name -> {
                    val keyPath = container.keyValueStore.getString("host.${host.id}.keyPath", null)
                    val pem = keyPath?.let { runCatching { File(it).readText() }.getOrNull() }
                    if (pem == null) return@launch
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

    // Config portability (T050/T053): export via PlatformFileTransfer, import likewise.
    suspend fun exportConfig() {
        val store = container.keyValueStore
        val settings = mapOf<String, Any?>(
            "themeMode" to io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences.getThemeMode(store).name,
            "colourTheme" to io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences.getColourTheme(store).name,
            "exactSchemeColours" to io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences.getExactSchemeColours(store),
            "bellMode" to io.github.lordofpolls.shellwave.core.prefs.BellPreferences.get(store).name,
            "fullWidthTerminal" to io.github.lordofpolls.shellwave.core.prefs.SessionLayoutPreferences.getFullWidthTerminal(store),
            "hideKeyBarWithKeyboard" to io.github.lordofpolls.shellwave.core.prefs.SessionLayoutPreferences.getHideKeyBarWithKeyboard(store),
            "reachabilityEnabled" to io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences.isEnabled(store),
            "reachabilityInterval" to io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences.interval(store).name,
            "reachabilityAllowsMetered" to io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences.allowsMetered(store),
            "automationEnabled" to io.github.lordofpolls.shellwave.core.prefs.AutomationPreferences.isEnabled(store),
            "widgetPinnedScriptIds" to io.github.lordofpolls.shellwave.core.prefs.WidgetPreferences.pinnedScriptIds(store).sorted(),
            "quickSettingsTileScriptId" to io.github.lordofpolls.shellwave.core.prefs.WidgetPreferences.qsTileScriptId(store),
        )
        val json = withContext(Dispatchers.IO) {
            io.github.lordofpolls.shellwave.feature.settings.buildConfigExport(
                hosts = container.hostDao.observeAll().first(),
                credentials = container.credentialDao.observeAll().first(),
                portForwards = hosts.flatMap { container.portForwardDao.getForHost(it.id) },
                scripts = container.scriptDao.observeAll().first(),
                terminalProfiles = container.terminalProfileDao.getAll(),
                colorSchemes = container.colorSchemeDao.getAll(),
                keyBarLayouts = container.keyBarLayoutDao.getAll(),
                settings = settings,
                exportedAt = java.time.Instant.now().toString(),
            )
        }
        container.platformFileTransfer.saveExportFile("shellsurge-config.json", json.toByteArray(Charsets.UTF_8))
    }

    suspend fun importConfig() {
        val picked = container.platformFileTransfer.pickTextFileContent(Long.MAX_VALUE) ?: return
        val text = picked.bytes.toString(Charsets.UTF_8)
        val importer = io.github.lordofpolls.shellwave.feature.settings.ConfigImporter(
            container.database, container.keyValueStore,
        )
        withContext(Dispatchers.IO) { importer.importFromJson(text) }
    }

    val savedPosX = container.keyValueStore.getInt("window.posX", -1)
    val savedPosY = container.keyValueStore.getInt("window.posY", -1)
    val windowState = rememberWindowState(
        width = container.keyValueStore.getInt("window.widthDp", 1100).dp,
        height = container.keyValueStore.getInt("window.heightDp", 750).dp,
        position = if (savedPosX >= 0 && savedPosY >= 0) {
            WindowPosition.Absolute(savedPosX.dp, savedPosY.dp)
        } else {
            WindowPosition.PlatformDefault
        },
    )
    LaunchedEffect(Unit) {
        if (container.keyValueStore.getBoolean("window.isMaximized", false)) {
            windowState.placement = WindowPlacement.Maximized
        }
    }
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
            (windowState.position as? WindowPosition.Absolute)?.let { pos ->
                container.keyValueStore.putInt("window.posX", pos.x.value.toInt())
                container.keyValueStore.putInt("window.posY", pos.y.value.toInt())
            }
            container.keyValueStore.putBoolean("window.isMaximized", windowState.placement == WindowPlacement.Maximized)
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
        SideEffect {
            awtWindowRef.value = window
            // Drag-and-drop file upload onto the window (T043): AWT DropTarget because
            // CMP 1.12 desktop exposes no public Modifier.dragAndDropTarget. Drops land
            // in the selected tab's home directory over its live SFTP session.
            window.dropTarget = java.awt.dnd.DropTarget().apply {
                addDropTargetListener(object : java.awt.dnd.DropTargetListener {
                    override fun dragEnter(dtde: java.awt.dnd.DropTargetDragEvent) = Unit
                    override fun dragExit(dtde: java.awt.dnd.DropTargetEvent) = Unit
                    override fun dragOver(dtde: java.awt.dnd.DropTargetDragEvent) = Unit
                    override fun dropActionChanged(dtde: java.awt.dnd.DropTargetDragEvent) = Unit
                    override fun drop(dtde: java.awt.dnd.DropTargetDropEvent) {
                        runCatching {
                            val supported = dtde.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
                            dtde.acceptDrop(
                                if (supported) java.awt.dnd.DnDConstants.ACTION_COPY
                                else java.awt.dnd.DnDConstants.ACTION_NONE
                            )
                            if (supported) {
                                val files = (dtde.transferable.getTransferData(
                                    java.awt.datatransfer.DataFlavor.javaFileListFlavor,
                                ) as? List<*>)?.filterIsInstance<java.io.File>()?.filter { it.isFile }
                                val tab = tabs.firstOrNull { it.id == selectedTabId }
                                if (tab != null && !files.isNullOrEmpty()) {
                                    scope.launch(Dispatchers.IO) {
                                        files.forEach { file ->
                                            val ref = io.github.lordofpolls.shellwave.platform.LocalFileRef(
                                                displayName = file.name,
                                                sizeBytes = file.length(),
                                                opener = { runCatching { java.io.FileInputStream(file) }.getOrNull() },
                                            )
                                            tab.session.uploadFile(file.name, ref)
                                        }
                                    }
                                }
                            }
                            dtde.dropComplete(supported)
                        }
                    }
                })
            }
        }
        MaterialTheme {
            Row(Modifier.fillMaxSize()) {
                HostSidebar(
                    hosts = hosts,
                    onAddHost = { editingHost = null; showHostEditor = true },
                    onConnect = ::connectHost,
                    onScripts = { scriptsHost = it },
                    onTunnels = { tunnelsHost = it },
                    groups = groups,
                    searchQuery = hostSearch,
                    onSearchChange = { hostSearch = it },
                    onEdit = { host ->
                        editingHost = host
                        showHostEditor = true
                    },
                    onDeleteRequest = { hostToDelete = it },
                    onImportSshConfig = { scope.launch { runCatching { importSshConfig() } } },
                    onLockVault = { masterKey.lock() },
                    vaultUnlocked = vaultCapabilities.isUnlocked,
                    vaultIdleMinutes = container.keyValueStore.getInt(
                        "vaultIdleLockMinutes", DesktopMasterKeyProvider.DEFAULT_IDLE_LOCK_MINUTES,
                    ),
                    onVaultIdleMinutesChange = { minutes ->
                        container.keyValueStore.putInt("vaultIdleLockMinutes", minutes)
                    },
                    tailscaleBackend = tailscaleBackend,
                    linkOpener = container.platformLinkOpener,
                    keyValueStore = container.keyValueStore,
                    aiSettings = {
                        AiSettingsPanel(
                            prefs = container.keyValueStore,
                            onSaveApiKey = { key -> aiKeyStore.save(key) },
                        )
                    },
                    onExportConfig = { scope.launch { runCatching { exportConfig() } } },
                    onImportConfig = { scope.launch { runCatching { importConfig() } } },
                    onShowShortcuts = { showShortcuts = true },
                    onShowAbout = { showAbout = true },
                    collapsed = sidebarCollapsed,
                    onToggleCollapsed = { sidebarCollapsed = !sidebarCollapsed },
                    modifier = Modifier.width(if (sidebarCollapsed) 52.dp else 260.dp).fillMaxHeight(),
                )
                Column(Modifier.fillMaxSize()) {
                    TabStrip(
                        tabs = tabs,
                        selectedId = selectedTabId,
                        splitId = splitTabId,
                        onSelect = { selectedTabId = it },
                        onToggleSplit = { id ->
                            splitTabId = if (splitTabId == id) null else id
                        },
                        onClose = ::closeTab,
                    )
                    val selected = tabs.firstOrNull { it.id == selectedTabId }
                    val splitTab = tabs.firstOrNull { it.id == splitTabId }
                    if (selected == null) {
                        Text(
                            "Add a host on the left, then Connect to open a terminal.",
                            modifier = Modifier.padding(16.dp),
                        )
                    } else if (splitTab != null && splitTab.id != selected.id) {
                        Row(Modifier.fillMaxSize()) {
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight()) {
                                TerminalPaneForTab(
                                    tab = selected,
                                    fontSizeSp = fontSizeSp,
                                    clipboard = container.platformClipboard,
                                    linkOpener = container.platformLinkOpener,
                                    onFontZoom = { delta -> fontSizeSp = (fontSizeSp + delta).coerceIn(8f, 32f) },
                                    onNewTab = { editingHost = null; showHostEditor = true },
                                    onCloseTab = { closeTab(selected.id) },
                                    onCycleTab = { dir ->
                                        val idx = tabs.indexOfFirst { it.id == selected.id }
                                        if (idx >= 0 && tabs.isNotEmpty()) {
                                            selectedTabId = tabs[(idx + dir).mod(tabs.size)].id
                                        }
                                    },
                                    onUserActivity = { masterKey.recordUserActivity() },
                                    onEditRemoteFile = {
                                        editTabId = selected.id
                                        showEditPathPrompt = true
                                    },
                                    onBrowseFiles = { browseTabId = selected.id },
                                )
                            }
                            androidx.compose.foundation.layout.Box(
                                Modifier.width(2.dp).fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight()) {
                                TerminalPaneForTab(
                                    tab = splitTab,
                                    fontSizeSp = fontSizeSp,
                                    clipboard = container.platformClipboard,
                                    linkOpener = container.platformLinkOpener,
                                    onFontZoom = { delta -> fontSizeSp = (fontSizeSp + delta).coerceIn(8f, 32f) },
                                    onNewTab = { editingHost = null; showHostEditor = true },
                                    onCloseTab = { closeTab(splitTab.id) },
                                    onCycleTab = { dir ->
                                        val idx = tabs.indexOfFirst { it.id == splitTab.id }
                                        if (idx >= 0 && tabs.isNotEmpty()) {
                                            selectedTabId = tabs[(idx + dir).mod(tabs.size)].id
                                        }
                                    },
                                    onUserActivity = { masterKey.recordUserActivity() },
                                    onEditRemoteFile = {
                                        editTabId = splitTab.id
                                        showEditPathPrompt = true
                                    },
                                    onBrowseFiles = { browseTabId = splitTab.id },
                                )
                            }
                        }
                    } else {
                        DesktopTerminalView(
                            session = selected.session,
                            fontSizeSp = fontSizeSp,
                            clipboard = container.platformClipboard,
                            linkOpener = container.platformLinkOpener,
                            onFontZoom = { delta -> fontSizeSp = (fontSizeSp + delta).coerceIn(8f, 32f) },
                            onNewTab = { editingHost = null; showHostEditor = true },
                            onCloseTab = { closeTab(selected.id) },
                            onCycleTab = { dir ->
                                val idx = tabs.indexOfFirst { it.id == selected.id }
                                if (idx >= 0 && tabs.isNotEmpty()) {
                                    selectedTabId = tabs[(idx + dir).mod(tabs.size)].id
                                }
                            },
                            onUserActivity = { masterKey.recordUserActivity() },
                            onEditRemoteFile = {
                                editTabId = selected.id
                                showEditPathPrompt = true
                            },
                            onBrowseFiles = { browseTabId = selected.id },
                        )
                    }
                }
            }
        }

        if (showHostEditor) {
            io.github.lordofpolls.shellwave.feature.host.HostEditorDialog(
                initial = editingHost,
                initialGroupName = editingHost?.groupId?.let { gid ->
                    groups.firstOrNull { it.id == gid }?.name ?: ""
                } ?: "",
                initialUseTailscale = editingHost?.let {
                    container.keyValueStore.getBoolean("host.${it.id}.useTailscale", false)
                } ?: false,
                onDismiss = {
                    showHostEditor = false
                    editingHost = null
                },
                onSave = { draft ->
                    val existing = editingHost
                    showHostEditor = false
                    editingHost = null
                    scope.launch {
                        runCatching { saveHostDraft(draft, existing) }.onFailure {
                            unlockDismissedForState = ""
                            unlockError = "Vault is locked — unlock it to save this host."
                        }
                    }
                },
            )
        }

        hostToDelete?.let { host ->
            AlertDialog(
                onDismissRequest = { hostToDelete = null },
                title = { Text("Delete host?") },
                text = { Text("Remove ${host.label ?: host.hostname} from this device? Its saved credential is removed too when unused elsewhere.") },
                confirmButton = {
                    TextButton(onClick = {
                        val victim = host
                        hostToDelete = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                container.hostDao.delete(victim)
                                if (container.hostDao.countHostsUsingCredential(victim.credentialId) == 0) {
                                    container.credentialDao.getById(victim.credentialId)?.let {
                                        container.credentialDao.delete(it)
                                    }
                                }
                            }
                        }
                    }) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { hostToDelete = null }) { Text("Cancel") }
                },
            )
        }

        if (showEditPathPrompt) {
            var pathText by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showEditPathPrompt = false },
                title = { Text("Open remote file") },
                text = {
                    OutlinedTextField(
                        value = pathText,
                        onValueChange = { pathText = it },
                        label = { Text("Remote path (e.g. /etc/hosts or ~/notes.txt)") },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = pathText.isNotBlank(),
                        onClick = {
                            val tab = tabs.firstOrNull { it.id == editTabId }
                            val path = pathText.trim()
                            showEditPathPrompt = false
                            if (tab != null) {
                                scope.launch {
                                    val buffer = java.io.ByteArrayOutputStream()
                                    val result = tab.session.downloadFile(
                                        path,
                                        io.github.lordofpolls.shellwave.platform.LocalSaveRef(
                                            displayName = path.substringAfterLast('/').ifBlank { "file" },
                                            opener = { buffer },
                                        ),
                                    )
                                    result.fold(
                                        onSuccess = {
                                            editRemotePath = path
                                            editRemoteText = buffer.toString(Charsets.UTF_8.name())
                                        },
                                        onFailure = { editorError = "Download failed: ${it.message}" },
                                    )
                                }
                            }
                        },
                    ) { Text("Open") }
                },
                dismissButton = {
                    TextButton(onClick = { showEditPathPrompt = false }) { Text("Cancel") }
                },
            )
        }
        val editingPath = editRemotePath
        val editingText = editRemoteText
        if (editingPath != null && editingText != null) {
            io.github.lordofpolls.shellwave.feature.session.RemoteTextEditorDialog(
                title = editingPath,
                initialText = editingText,
                onSave = { newText ->
                    val tab = tabs.firstOrNull { it.id == editTabId }
                    if (tab != null) {
                        scope.launch {
                            val bytes = newText.toByteArray(Charsets.UTF_8)
                            val result = tab.session.uploadFile(
                                editingPath,
                                io.github.lordofpolls.shellwave.platform.LocalFileRef(
                                    displayName = editingPath.substringAfterLast('/').ifBlank { "file" },
                                    sizeBytes = bytes.size.toLong(),
                                    opener = { java.io.ByteArrayInputStream(bytes) },
                                ),
                                permissions = io.github.lordofpolls.shellwave.ssh.POSIX_FILE_DEFAULT_PERMISSIONS,
                            )
                            result.fold(
                                onSuccess = {
                                    editRemotePath = null
                                    editRemoteText = null
                                },
                                onFailure = { editorError = "Save failed: ${it.message}" },
                            )
                        }
                    }
                },
                onClose = {
                    editRemotePath = null
                    editRemoteText = null
                },
            )
        }
        editorError?.let { errorText ->
            AlertDialog(
                onDismissRequest = { editorError = null },
                title = { Text("Remote editor") },
                text = { Text(errorText) },
                confirmButton = {
                    TextButton(onClick = { editorError = null }) { Text("OK") }
                },
            )
        }

        if (showShortcuts) {
            AlertDialog(
                onDismissRequest = { showShortcuts = false },
                title = { Text("Keyboard shortcuts") },
                text = {
                    Column {
                        Text("App shortcuts (never steal PTY keys):")
                        Text("Ctrl+Shift+C — Copy selection")
                        Text("Ctrl+Shift+V — Paste")
                        Text("Ctrl+Shift+T — New tab (add host)")
                        Text("Ctrl+Shift+W — Close tab")
                        Text("Ctrl+Tab / Ctrl+Shift+Tab — Cycle tabs")
                        Text("Ctrl+= / Ctrl+- / Ctrl+0 — Font zoom / reset")
                        Spacer(Modifier.padding(4.dp))
                        Text("Terminal keys pass through unchanged: Ctrl+C/D/Z/L/R, Alt+*, Tab, Esc, F1–F12.")
                        Text("Mouse: drag to select (copies to PRIMARY), double-click word, triple-click line, middle-click pastes PRIMARY, Ctrl+click opens links, right-click menu.")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showShortcuts = false }) { Text("Close") }
                },
            )
        }
        if (showAbout) {
            AlertDialog(
                onDismissRequest = { showAbout = false },
                title = { Text("ShellSurge for Linux") },
                text = {
                    Column {
                        Text("SSH and terminal client with embedded Tailscale (tsnet), sharing its engine, vault and configuration format with the Android app.")
                        Spacer(Modifier.padding(4.dp))
                        Text("Licensed under the GNU General Public License v3.0 or later (GPL-3.0-or-later).")
                        Text("Terminal engine: vendored Termux terminal-core (GPLv3, see terminal-core/VENDORING.md).")
                        Text("Full third-party notices ship in the NOTICE file of the source distribution.")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAbout = false }) { Text("Close") }
                },
            )
        }

        browseTabId?.let { tabId ->
            tabs.firstOrNull { it.id == tabId }?.let { tab ->
                SftpBrowserDialog(
                    session = tab.session,
                    fileTransfer = container.platformFileTransfer,
                    onDismiss = { browseTabId = null },
                )
            }
        }

        tunnelsHost?.let { host ->
            @Suppress("UNUSED_EXPRESSION")
            tunnelsVersion // read so manager-driven recomposition refreshes the dialog
            val hostTab = tabs.firstOrNull { it.hostId == host.id }
            TunnelsDialog(
                host = host,
                tab = hostTab,
                scope = scope,
                loadForwards = {
                    withContext(Dispatchers.IO) { container.portForwardDao.getForHost(host.id) }
                },
                onCreateForward = { forward ->
                    withContext(Dispatchers.IO) { container.portForwardDao.insert(forward) }
                },
                onDismiss = { tunnelsHost = null },
            )
        }

        scriptsHost?.let { host ->
            ScriptsDialog(
                host = host,
                scriptRunner = scriptRunner,
                resolveAuth = { resolveAuthForHost(it) },
                onInsertRun = { run ->
                    withContext(Dispatchers.IO) { container.scriptRunDao.insert(run) }
                },
                onCreateScript = { script ->
                    withContext(Dispatchers.IO) { container.scriptDao.insert(script) }
                },
                onDismiss = { scriptsHost = null },
                scripts = allScripts.filter { it.targetHostId == host.id || it.targetHostId == null },
            )
        }

        // Master-key unlock/setup (T034): shown while the passphrase vault is locked or
        // uninitialized, until dismissed for this exact state (a later lock re-shows it).
        val vaultStateKey = "${vaultCapabilities.mode}-${vaultCapabilities.lockState}"
        val vaultLocked = vaultCapabilities.requiresSetup ||
            (vaultCapabilities.mode == io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode.PASSPHRASE &&
                !vaultCapabilities.isUnlocked)
        if (vaultLocked && unlockDismissedForState != vaultStateKey) {
            var vaultPassword by remember(vaultStateKey) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { unlockDismissedForState = vaultStateKey },
                title = {
                    Text(
                        if (vaultCapabilities.requiresSetup) "Create master passphrase"
                        else "Unlock vault"
                    )
                },
                text = {
                    Column {
                        Text(
                            if (vaultCapabilities.requiresSetup) {
                                "No Secret Portal was found, so credentials are sealed with " +
                                    "a master passphrase (Argon2id). Choose one — it is not stored."
                            } else {
                                "Enter your master passphrase to unlock saved credentials."
                            }
                        )
                        OutlinedTextField(
                            value = vaultPassword,
                            onValueChange = { vaultPassword = it },
                            label = { Text("Master passphrase") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                        )
                        unlockError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = vaultPassword.isNotEmpty(),
                        onClick = {
                            val pw = vaultPassword.toCharArray()
                            vaultPassword = ""
                            scope.launch {
                                masterKey.unlockWithPassphrase(pw).fold(
                                    onSuccess = {
                                        unlockError = null
                                        unlockDismissedForState = vaultStateKey
                                    },
                                    onFailure = {
                                        unlockError = "Could not unlock: ${it.message}"
                                    },
                                )
                                pw.fill('\u0000')
                            }
                        },
                    ) { Text(if (vaultCapabilities.requiresSetup) "Create & unlock" else "Unlock") }
                },
                dismissButton = {
                    TextButton(onClick = { unlockDismissedForState = vaultStateKey }) { Text("Not now") }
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
                        label = { Text("Password (sealed into the vault on connect)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        passwords[host.id] = password
                        passwordPromptFor = null
                        // Upgrade the legacy row in place so the next connect needs no prompt.
                        scope.launch {
                            runCatching {
                                val credential = withContext(Dispatchers.IO) {
                                    container.credentialDao.getById(host.credentialId)
                                }
                                if (credential != null) {
                                    withContext(Dispatchers.IO) {
                                        credentialResolver.sealIntoExisting(
                                            credential,
                                            password.toByteArray(Charsets.UTF_8),
                                        )
                                    }
                                }
                            }
                        }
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
    val hostId: Long,
    val forwardManager: io.github.lordofpolls.shellwave.ssh.PortForwardManager,
)


@Composable
private fun HostSidebar(
    hosts: List<HostEntity>,
    onAddHost: () -> Unit,
    onConnect: (HostEntity) -> Unit,
    onScripts: (HostEntity) -> Unit = {},
    onTunnels: (HostEntity) -> Unit = {},
    groups: List<io.github.lordofpolls.shellwave.core.db.entities.GroupEntity> = emptyList(),
    searchQuery: String = "",
    onSearchChange: (String) -> Unit = {},
    onEdit: (HostEntity) -> Unit = {},
    onDeleteRequest: (HostEntity) -> Unit = {},
    onImportSshConfig: () -> Unit = {},
    onLockVault: () -> Unit = {},
    vaultUnlocked: Boolean = true,
    vaultIdleMinutes: Int = DesktopMasterKeyProvider.DEFAULT_IDLE_LOCK_MINUTES,
    onVaultIdleMinutesChange: (Int) -> Unit = {},
    tailscaleBackend: TailscaleBackend? = null,
    linkOpener: PlatformLinkOpener? = null,
    keyValueStore: KeyValueStore? = null,
    aiSettings: (@Composable () -> Unit)? = null,
    onExportConfig: () -> Unit = {},
    onImportConfig: () -> Unit = {},
    onShowShortcuts: () -> Unit = {},
    onShowAbout: () -> Unit = {},
    collapsed: Boolean = false,
    onToggleCollapsed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (collapsed) {
        Column(
            modifier
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(4.dp),
        ) {
            TextButton(onClick = onToggleCollapsed) { Text("»") }
            hosts.forEach { host ->
                TextButton(onClick = onToggleCollapsed) {
                    Text((host.label ?: host.hostname).take(1).uppercase())
                }
            }
        }
        return
    }
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(8.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row {
            TextButton(onClick = onToggleCollapsed) { Text("«") }
            Text("Hosts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.padding(4.dp))
        io.github.lordofpolls.shellwave.feature.host.HostListPane(
            hosts = hosts,
            groups = groups,
            searchQuery = searchQuery,
            onSearchChange = onSearchChange,
            onConnect = onConnect,
            onEdit = onEdit,
            onDeleteRequest = onDeleteRequest,
            onScripts = onScripts,
            onTunnels = onTunnels,
            onAddHost = onAddHost,
            onImportConfig = onImportSshConfig,
            scrollable = false,
        )
        if (vaultUnlocked) {
            Spacer(Modifier.padding(6.dp))
            Button(onClick = onLockVault, modifier = Modifier.fillMaxWidth()) {
                Text("Lock Vault")
            }
            var idleText by remember(vaultIdleMinutes) { mutableStateOf(vaultIdleMinutes.toString()) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                OutlinedTextField(
                    value = idleText,
                    onValueChange = { idleText = it.filter { c -> c.isDigit() } },
                    label = { Text("Idle lock (min, 0=never)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = idleText.toIntOrNull() != null,
                    onClick = { idleText.toIntOrNull()?.let(onVaultIdleMinutesChange) },
                ) { Text("Apply") }
            }
        }
        if (tailscaleBackend != null && linkOpener != null && keyValueStore != null) {
            Spacer(Modifier.padding(8.dp))
            TailscalePanel(
                backend = tailscaleBackend,
                linkOpener = linkOpener,
                prefs = keyValueStore,
            )
        }
        aiSettings?.invoke()
        Spacer(Modifier.padding(6.dp))
        Row {
            TextButton(onClick = onExportConfig) { Text("Export config") }
            TextButton(onClick = onImportConfig) { Text("Import config") }
        }
        Row {
            TextButton(onClick = onShowShortcuts) { Text("Keyboard shortcuts") }
            TextButton(onClick = onShowAbout) { Text("About") }
        }
    }
}

@Composable
private fun TabStrip(
    tabs: List<DesktopTab>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    onClose: (Long) -> Unit,
    splitId: Long? = null,
    onToggleSplit: (Long) -> Unit = {},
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
                    if (splitId == tab.id) " ⧉" else " ☐",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (splitId == tab.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { onToggleSplit(tab.id) }.padding(horizontal = 2.dp),
                )
                Text(
                    "  ✕",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable { onClose(tab.id) }.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** One pane of a possibly-split terminal area (T025): binds a tab to its view. */
@Composable
private fun TerminalPaneForTab(
    tab: DesktopTab,
    fontSizeSp: Float,
    clipboard: PlatformClipboard,
    linkOpener: io.github.lordofpolls.shellwave.platform.PlatformLinkOpener,
    onFontZoom: (Float) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: () -> Unit,
    onCycleTab: (Int) -> Unit,
    onUserActivity: () -> Unit = {},
    onEditRemoteFile: () -> Unit = {},
    onBrowseFiles: () -> Unit = {},
) {
    DesktopTerminalView(
        session = tab.session,
        fontSizeSp = fontSizeSp,
        clipboard = clipboard,
        linkOpener = linkOpener,
        onFontZoom = onFontZoom,
        onNewTab = onNewTab,
        onCloseTab = onCloseTab,
        onCycleTab = onCycleTab,
        onUserActivity = onUserActivity,
        onEditRemoteFile = onEditRemoteFile,
        onBrowseFiles = onBrowseFiles,
    )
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
    onUserActivity: () -> Unit = {},
    onEditRemoteFile: () -> Unit = {},
    onBrowseFiles: () -> Unit = {},
) {
    DisposableEffect(session) {
        onDispose { /* session lifecycle owned by tab close / window exit */ }
    }
    val status by session.status.collectAsState()
    val frame by session.frame.collectAsState()
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val renderer = remember { io.github.lordofpolls.shellwave.terminal.DrawScopeTerminalRenderer() }
    val textStyle = androidx.compose.ui.text.TextStyle(
        fontSize = fontSizeSp.sp,
        fontFamily = io.github.lordofpolls.shellwave.ui.design.ChromeMonoFontFamily,
    )
    val focusRequester = remember(session) { FocusRequester() }
    var topRow by remember(session) { mutableStateOf(0) }
    var lastGrid by remember(session) { mutableStateOf(80 to 24) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(session) { runCatching { focusRequester.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        BoxWithStatus(status, session.label)
        Row {
            TextButton(onClick = onEditRemoteFile) { Text("Open remote file…") }
            TextButton(onClick = onBrowseFiles) { Text("Browse files…") }
        }
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF1A1A1A))
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    onUserActivity()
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
                    val metrics = renderer.metrics(measurer, textStyle)
                    val grid = renderer.gridSize(metrics, size.width.toFloat(), size.height.toFloat())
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
                with(renderer) { render(emu, measurer, textStyle, topRow = topRow) }
            }
            io.github.lordofpolls.shellwave.terminal.DesktopTerminalPointerOverlay(
                emulatorProvider = { session.emulator },
                fontWidthPx = renderer.metrics(measurer, textStyle).fontWidth,
                lineHeightPx = renderer.metrics(measurer, textStyle).lineHeight,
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
                onActivate = {
                    onUserActivity()
                    runCatching { focusRequester.requestFocus() }
                },
                topRowProvider = { topRow },
            )
        }
    }
}

/**
 * Embedded-tailnet section (T040): start/stop/logout, interactive sign-in URL, peer list
 * with subnet-route badges and per-peer ping, and loopback forward management. The auth
 * key is passed to the backend (which seals it) and never written to prefs in plaintext.
 */
@Composable
private fun TailscalePanel(
    backend: TailscaleBackend,
    linkOpener: PlatformLinkOpener,
    prefs: KeyValueStore,
) {
    val status by backend.status.collectAsState()
    val peers by backend.peers.collectAsState()
    val forwards by backend.forwards.collectAsState()
    val scope = rememberCoroutineScope()

    var hostname by remember {
        mutableStateOf(prefs.getString("tailscale.hostname", "shellsurge-desktop") ?: "shellsurge-desktop")
    }
    var controlUrl by remember {
        mutableStateOf(prefs.getString("tailscale.controlUrl", "") ?: "")
    }
    var authKey by remember { mutableStateOf("") }
    var pingSummary by remember { mutableStateOf<String?>(null) }
    var forwardHost by remember { mutableStateOf("") }
    var forwardPort by remember { mutableStateOf("22") }

    Column(Modifier.fillMaxWidth()) {
        Text("Tailnet (embedded)", style = MaterialTheme.typography.titleMedium)
        Text(
            buildString {
                append("State: ${status.state}")
                status.selfHostname?.let { append(" · $it") }
                status.selfIp?.let { append(" · $it") }
                if (status.proxyPort > 0) append(" · proxy :${status.proxyPort}")
            },
            style = MaterialTheme.typography.bodySmall,
        )
        status.lastError?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (status.needsLogin && !status.authUrl.isNullOrBlank()) {
            TextButton(onClick = {
                val url = status.authUrl!!
                scope.launch { linkOpener.openExternalUrl(url) }
            }) { Text("Open sign-in page") }
        }
        OutlinedTextField(
            hostname, { hostname = it },
            label = { Text("Node hostname") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            controlUrl, { controlUrl = it },
            label = { Text("Control URL (blank = Tailscale)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            authKey, { authKey = it },
            label = { Text("Auth key (optional, sealed on Start)") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            Button(
                enabled = !status.isActive,
                onClick = {
                    prefs.putString("tailscale.hostname", hostname.trim())
                    prefs.putString("tailscale.controlUrl", controlUrl.trim())
                    val key = authKey.trim().ifBlank { null }
                    scope.launch {
                        backend.start(
                            TailscaleConfig(
                                enabled = true,
                                hostname = hostname.trim(),
                                controlUrl = controlUrl.trim(),
                                authKeyPresent = key != null ||
                                    prefs.getBoolean("tailscale.authKeyPresent", false),
                            ),
                            authKey = key,
                        ).onSuccess {
                            if (key != null) prefs.putBoolean("tailscale.authKeyPresent", true)
                            authKey = ""
                        }
                    }
                },
            ) { Text("Start") }
            Spacer(Modifier.width(6.dp))
            TextButton(enabled = status.isActive, onClick = { scope.launch { backend.stop() } }) {
                Text("Stop")
            }
            TextButton(enabled = status.isActive, onClick = { scope.launch { backend.logout() } }) {
                Text("Logout")
            }
        }

        if (peers.isNotEmpty()) {
            Spacer(Modifier.padding(4.dp))
            Text("Peers (click to ping)", style = MaterialTheme.typography.titleSmall)
            peers.forEach { peer ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable {
                            pingSummary = "Pinging ${peer.primaryAddress}…"
                            scope.launch {
                                val r = backend.pingPeer(peer.primaryAddress)
                                pingSummary = if (r.isSuccess) {
                                    "${r.nodeName.ifBlank { peer.hostName }}: ${r.latencyMs} ms" +
                                        " (${if (r.direct) "direct" else "relay ${r.derpRegionCode}"})" +
                                        " via ${r.endpoint.ifBlank { r.ip }}"
                                } else {
                                    "Ping to ${peer.hostName} failed: ${r.error}"
                                }
                            }
                        }
                        .padding(vertical = 3.dp),
                ) {
                    Text(
                        "${if (peer.online) "●" else "○"} ${peer.hostName} · ${peer.primaryAddress}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (peer.primaryRoutes.isNotEmpty()) {
                        Text(
                            "routes: ${peer.primaryRoutes.joinToString(" · ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        pingSummary?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }

        Spacer(Modifier.padding(4.dp))
        Text("Port forwards", style = MaterialTheme.typography.titleSmall)
        forwards.forEach { forward ->
            Row(Modifier.fillMaxWidth()) {
                Text(
                    "127.0.0.1:${forward.localPort} → ${forward.targetHost}:${forward.targetPort}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { scope.launch { backend.stopTcpForward(forward.localPort) } }) {
                    Text("Stop")
                }
            }
        }
        Row {
            OutlinedTextField(
                forwardHost, { forwardHost = it },
                label = { Text("Target host") }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                forwardPort, { forwardPort = it.filter { c -> c.isDigit() } },
                label = { Text("Port") }, singleLine = true,
                modifier = Modifier.width(80.dp),
            )
            TextButton(
                enabled = status.isRunning && forwardHost.isNotBlank() && forwardPort.toIntOrNull() != null,
                onClick = {
                    scope.launch { backend.startTcpForward(forwardHost.trim(), forwardPort.toInt()) }
                },
            ) { Text("Add") }
        }
    }
}

/** Param definition decoded from `ScriptEntity.paramsJson` (same wire format as Android's). */
private data class DesktopScriptParam(
    val name: String,
    val type: String = "TEXT",
    val label: String = name,
    val choices: List<String> = emptyList(),
)

private fun decodeDesktopScriptParams(json: String): List<DesktopScriptParam> {
    if (json.isBlank()) return emptyList()
    val root = runCatching {
        kotlinx.serialization.json.Json.parseToJsonElement(json)
    }.getOrNull() ?: return emptyList()
    val arr = root as? kotlinx.serialization.json.JsonArray ?: return emptyList()
    return arr.mapNotNull { el ->
        val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        fun str(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullCompat()
        val name = str("name") ?: return@mapNotNull null
        val choices = (obj["choices"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullCompat() }
            ?: emptyList()
        DesktopScriptParam(
            name = name,
            type = str("type") ?: "TEXT",
            label = str("label") ?: name,
            choices = choices,
        )
    }
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullCompat(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content

private fun redactSecrets(text: String, secrets: List<String>): String =
    secrets.fold(text) { acc, s -> if (s.isEmpty()) acc else acc.replace(s, "[REDACTED]") }

/**
 * Saved-scripts dialog for one host (T044): run CAPTURE-mode scripts through the shared
 * `ScriptRunner`, substitute `{{params}}` (SECRET values redacted from persisted output),
 * record `ScriptRunEntity` history, and create simple new scripts. Full editor parity
 * (param definitions UI, templates, attach/send modes) remains with the shared feature
 * screens (T024).
 */
@Composable
private fun ScriptsDialog(
    host: HostEntity,
    scriptRunner: io.github.lordofpolls.shellwave.ssh.ScriptRunner,
    resolveAuth: suspend (HostEntity) -> AuthMethod?,
    onInsertRun: suspend (io.github.lordofpolls.shellwave.core.db.entities.ScriptRunEntity) -> Unit,
    onCreateScript: suspend (io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity) -> Unit,
    onDismiss: () -> Unit,
    scripts: List<io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity>,
) {
    val scope = rememberCoroutineScope()
    var runningScript by remember { mutableStateOf<io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity?>(null) }
    var paramValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var newSnippet by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scripts for ${host.label ?: host.hostname}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (scripts.isEmpty()) {
                    Text("No saved scripts target this host yet.")
                }
                scripts.forEach { script ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(script.name, Modifier.weight(1f))
                        TextButton(onClick = {
                            runningScript = script
                            confirmed = !script.confirmBeforeRun
                            resultText = null
                            paramValues = decodeDesktopScriptParams(script.paramsJson)
                                .associate { it.name to "" }
                        }) { Text("Run") }
                    }
                }

                runningScript?.let { script ->
                    val defs = decodeDesktopScriptParams(script.paramsJson)
                    Text("Run “${script.name}”", style = MaterialTheme.typography.titleSmall)
                    defs.forEach { def ->
                        OutlinedTextField(
                            value = paramValues[def.name] ?: "",
                            onValueChange = { paramValues = paramValues + (def.name to it) },
                            label = { Text(def.label) },
                            singleLine = true,
                            visualTransformation = if (def.type == "SECRET") {
                                PasswordVisualTransformation()
                            } else {
                                androidx.compose.ui.text.input.VisualTransformation.None
                            },
                        )
                    }
                    if (script.confirmBeforeRun && !confirmed) {
                        TextButton(onClick = { confirmed = true }) { Text("Confirm run") }
                    }
                    Button(
                        enabled = confirmed,
                        onClick = {
                            val values = paramValues
                            scope.launch {
                                resultText = "Running…"
                                val auth = resolveAuth(host)
                                if (auth == null) {
                                    resultText = "No usable credential for this host (unlock the vault or connect once interactively)."
                                    return@launch
                                }
                                val command = io.github.lordofpolls.shellwave.core.util
                                    .substituteParams(script.snippet, values)
                                val startedAt = System.currentTimeMillis()
                                val result = scriptRunner.runCapture(
                                    "Script: ${script.name}",
                                    host.hostname, host.port, host.username, auth, command,
                                )
                                val secrets = defs.filter { it.type == "SECRET" }
                                    .mapNotNull { values[it.name] }.filter { it.isNotEmpty() }
                                fun marked(text: String, truncated: Boolean) =
                                    redactSecrets(if (truncated) text + "[truncated]" else text, secrets)
                                val entity = io.github.lordofpolls.shellwave.core.db.entities.ScriptRunEntity(
                                    scriptId = script.id,
                                    startedAt = startedAt,
                                    finishedAt = System.currentTimeMillis(),
                                    exitStatus = result.exitStatus,
                                    stdout = marked(result.stdout, result.stdoutTruncated),
                                    stderr = marked(result.stderr, result.stderrTruncated),
                                )
                                onInsertRun(entity)
                                resultText = buildString {
                                    if (result.error != null) {
                                        append("Error: ${result.error}\n")
                                    } else {
                                        append("Exit: ${result.exitStatus}\n")
                                    }
                                    if (!entity.stdout.isNullOrBlank()) append(entity.stdout)
                                    if (!entity.stderr.isNullOrBlank()) append("\n[stderr] ${entity.stderr}")
                                }
                            }
                        },
                    ) { Text("Execute") }
                }
                resultText?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }

                Spacer(Modifier.padding(8.dp))
                Text("New script", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(newName, { newName = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    newSnippet, { newSnippet = it },
                    label = { Text("Snippet ({{param}} supported)") },
                )
                TextButton(
                    enabled = newName.isNotBlank() && newSnippet.isNotBlank(),
                    onClick = {
                        scope.launch {
                            onCreateScript(
                                io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity(
                                    name = newName.trim(),
                                    icon = null,
                                    color = null,
                                    targetHostId = host.id,
                                    snippet = newSnippet,
                                    mode = "CAPTURE",
                                    disconnectAfter = false,
                                    paramsJson = "[]",
                                    confirmBeforeRun = false,
                                    createdAt = System.currentTimeMillis(),
                                )
                            )
                            newName = ""
                            newSnippet = ""
                        }
                    },
                ) { Text("Save script") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/**
 * Port-forwards dialog for one host (T044): list stored forwards with live tunnel state
 * for the host's open tab, start/stop toggles through the tab's shared
 * `PortForwardManager`, and a create form (LOCAL/REMOTE/DYNAMIC).
 */
@Composable
private fun TunnelsDialog(
    host: HostEntity,
    tab: DesktopTab?,
    scope: kotlinx.coroutines.CoroutineScope,
    loadForwards: suspend () -> List<io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity>,
    onCreateForward: suspend (io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var forwards by remember(host.id) {
        mutableStateOf<List<io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity>>(emptyList())
    }
    var type by remember { mutableStateOf("LOCAL") }
    var bindPort by remember { mutableStateOf("8080") }
    var targetHost by remember { mutableStateOf("") }
    var targetPort by remember { mutableStateOf("22") }
    var autoStart by remember { mutableStateOf(false) }

    LaunchedEffect(host.id) {
        forwards = loadForwards()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tunnels for ${host.label ?: host.hostname}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (tab == null) {
                    Text("Connect to this host first to start or stop tunnels live.")
                }
                if (forwards.isEmpty()) {
                    Text("No port forwards saved for this host yet.")
                }
                forwards.forEach { forward ->
                    val tunnel = tab?.forwardManager?.tunnels?.get(forward.id)
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${forward.type} ${forward.bindAddress ?: "127.0.0.1"}:${forward.bindPort}" +
                                    if (forward.type == "DYNAMIC") " (SOCKS5)" else
                                        " → ${forward.targetHost}:${forward.targetPort}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                tunnel?.let { "${it.state}${it.error?.let { e -> " — $e" } ?: ""}" } ?: "not started this session",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (tab != null) {
                            val running = tunnel?.state == io.github.lordofpolls.shellwave.ssh.TunnelState.RUNNING
                            TextButton(onClick = {
                                scope.launch {
                                    if (running) tab.forwardManager.stop(forward.id)
                                    else tab.forwardManager.start(forward)
                                }
                            }) { Text(if (running) "Stop" else "Start") }
                        }
                    }
                }

                Spacer(Modifier.padding(8.dp))
                Text("New forward", style = MaterialTheme.typography.titleSmall)
                Row {
                    listOf("LOCAL", "REMOTE", "DYNAMIC").forEach { candidate ->
                        RadioButton(type == candidate, { type = candidate })
                        Text(candidate, Modifier.padding(top = 12.dp))
                    }
                }
                OutlinedTextField(
                    bindPort, { bindPort = it.filter { c -> c.isDigit() } },
                    label = { Text("Bind port") }, singleLine = true,
                )
                if (type != "DYNAMIC") {
                    OutlinedTextField(
                        targetHost, { targetHost = it },
                        label = { Text("Target host") }, singleLine = true,
                    )
                    OutlinedTextField(
                        targetPort, { targetPort = it.filter { c -> c.isDigit() } },
                        label = { Text("Target port") }, singleLine = true,
                    )
                }
                Row {
                    Checkbox(autoStart, { autoStart = it })
                    Text("Start automatically on connect", Modifier.padding(top = 12.dp))
                }
                TextButton(
                    enabled = bindPort.toIntOrNull() != null &&
                        (type == "DYNAMIC" || (targetHost.isNotBlank() && targetPort.toIntOrNull() != null)),
                    onClick = {
                        scope.launch {
                            onCreateForward(
                                io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity(
                                    hostId = host.id,
                                    type = type,
                                    bindAddress = "127.0.0.1",
                                    bindPort = bindPort.toInt(),
                                    targetHost = targetHost.trim().ifBlank { null },
                                    targetPort = targetPort.toIntOrNull(),
                                    autoStart = autoStart,
                                )
                            )
                            forwards = loadForwards()
                        }
                    },
                ) { Text("Save forward") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/**
 * AI provider settings (T053): provider/endpoint/model + sealed API key, separate
 * opt-in toggles for prompt refinement and automatic digests, HTTPS enforcement shared
 * with `AiProviderConfig.validationError`, and an off-device privacy banner whenever a
 * remote endpoint is enabled. Only non-secret fields reach prefs; the key is sealed
 * via `AiApiKeyStore` on save.
 */
@Composable
private fun AiSettingsPanel(
    prefs: io.github.lordofpolls.shellwave.platform.KeyValueStore,
    onSaveApiKey: suspend (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var providerType by remember {
        mutableStateOf(
            runCatching {
                io.github.lordofpolls.shellwave.core.ai.AiProviderType.valueOf(
                    prefs.getString("ai.providerType", "DISABLED") ?: "DISABLED"
                )
            }.getOrDefault(io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED)
        )
    }
    var baseUrl by remember { mutableStateOf(prefs.getString("ai.baseUrl", "") ?: "") }
    var modelId by remember { mutableStateOf(prefs.getString("ai.modelId", "") ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var refinement by remember { mutableStateOf(prefs.getBoolean("ai.promptRefinementEnabled", false)) }
    var autoDigest by remember { mutableStateOf(prefs.getBoolean("ai.autoSessionDigestEnabled", false)) }
    var digestConfirmed by remember { mutableStateOf(prefs.getBoolean("ai.remoteDigestConfirmed", false)) }
    var saveNote by remember { mutableStateOf<String?>(null) }

    val config = io.github.lordofpolls.shellwave.core.ai.AiProviderConfig(
        providerType = providerType,
        baseUrl = baseUrl.trim(),
        modelId = modelId.trim(),
        promptRefinementEnabled = refinement,
        autoSessionDigestEnabled = autoDigest,
        remoteDigestConfirmed = digestConfirmed,
    )
    val validationError = config.validationError()
    val isRemote = providerType != io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED &&
        !config.isLoopbackBaseUrl

    Column(Modifier.fillMaxWidth()) {
        Text("AI assistance (opt-in)", style = MaterialTheme.typography.titleMedium)
        listOf(
            io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED to "Disabled",
            io.github.lordofpolls.shellwave.core.ai.AiProviderType.OPENROUTER to "OpenRouter",
            io.github.lordofpolls.shellwave.core.ai.AiProviderType.CUSTOM_OPENAI_COMPATIBLE to "Custom / local",
        ).forEach { (value, label) ->
            Row {
                RadioButton(providerType == value, { providerType = value })
                Text(label, Modifier.padding(top = 12.dp))
            }
        }
        if (providerType != io.github.lordofpolls.shellwave.core.ai.AiProviderType.DISABLED) {
            OutlinedTextField(
                baseUrl, { baseUrl = it },
                label = { Text("Base URL (e.g. https://openrouter.ai/api/v1)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                modelId, { modelId = it },
                label = { Text("Model ID") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                apiKey, { apiKey = it },
                label = { Text("API key (blank = keep sealed key)") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row {
                Checkbox(refinement, { refinement = it })
                Text("Prompt refinement", Modifier.padding(top = 12.dp))
            }
            Row {
                Checkbox(autoDigest, { autoDigest = it })
                Text("Automatic session digests", Modifier.padding(top = 12.dp))
            }
            if (isRemote && autoDigest) {
                Row {
                    Checkbox(digestConfirmed, { digestConfirmed = it })
                    Text("I understand digests leave this device", Modifier.padding(top = 12.dp))
                }
            }
            if (isRemote && (refinement || autoDigest)) {
                Text(
                    "Privacy: prompt/digest text is sent to ${config.baseUrl} and leaves this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            validationError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                enabled = validationError == null,
                onClick = {
                    prefs.putString("ai.providerType", providerType.name)
                    prefs.putString("ai.baseUrl", baseUrl.trim())
                    prefs.putString("ai.modelId", modelId.trim())
                    prefs.putBoolean("ai.promptRefinementEnabled", refinement)
                    prefs.putBoolean("ai.autoSessionDigestEnabled", autoDigest)
                    prefs.putBoolean("ai.remoteDigestConfirmed", digestConfirmed)
                    val keyToSave = apiKey.trim()
                    scope.launch {
                        if (keyToSave.isNotEmpty()) {
                            onSaveApiKey(keyToSave)
                            apiKey = ""
                            saveNote = "Saved (key sealed in vault)."
                        } else {
                            saveNote = "Saved."
                        }
                    }
                },
            ) { Text("Save AI settings") }
            saveNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/**
 * SFTP file browser for the selected session (T043 remainder): remote listing with
 * navigation, download of the selected file, and upload of picked local files — all
 * through the shared session SFTP surface and `PlatformFileTransfer`.
 */
@Composable
private fun SftpBrowserDialog(
    session: DesktopSshSession,
    fileTransfer: io.github.lordofpolls.shellwave.platform.PlatformFileTransfer,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var path by remember(session) { mutableStateOf(".") }
    var entries by remember(session) {
        mutableStateOf<List<io.github.lordofpolls.shellwave.ssh.RemoteEntry>>(emptyList())
    }
    var status by remember(session) { mutableStateOf<String?>(null) }
    var selectedPath by remember(session) { mutableStateOf<String?>(null) }

    LaunchedEffect(path) {
        status = "Loading $path…"
        session.listRemoteDirectory(path).fold(
            onSuccess = { listing ->
                path = listing.path
                entries = listing.entries.sortedWith(
                    compareByDescending<io.github.lordofpolls.shellwave.ssh.RemoteEntry> { it.isDirectory }
                        .thenBy { it.name.lowercase() },
                )
                status = null
            },
            onFailure = { status = "List failed: ${it.message}" },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Files — ${session.label}") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row {
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it },
                        label = { Text("Remote path") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { path = path }) { Text("Go") }
                }
                Row {
                    TextButton(
                        enabled = path != "/" && path != ".",
                        onClick = {
                            val parent = path.substringBeforeLast('/', "")
                            path = parent.ifBlank { if (path.startsWith('/')) "/" else "." }
                        },
                    ) { Text("Up") }
                    TextButton(onClick = {
                        scope.launch {
                            val picked = fileTransfer.pickFilesToUpload()
                            picked.forEach { ref ->
                                status = "Uploading ${ref.displayName}…"
                                val remote = joinRemote(path, ref.displayName)
                                session.uploadFile(remote, ref) { done, total ->
                                    status = "Uploading ${ref.displayName}: $done/$total"
                                }.fold(
                                    onSuccess = { status = "Uploaded ${ref.displayName}" },
                                    onFailure = { status = "Upload ${ref.displayName} failed: ${it.message}" },
                                )
                            }
                            // Refresh listing after uploads.
                            path = path
                        }
                    }) { Text("Upload…") }
                    TextButton(
                        enabled = selectedPath != null,
                        onClick = {
                            val file = selectedPath ?: return@TextButton
                            val name = file.substringAfterLast('/')
                            scope.launch {
                                val target = fileTransfer.pickDownloadTarget(name)
                                if (target == null) {
                                    status = "Download cancelled."
                                    return@launch
                                }
                                status = "Downloading $name…"
                                session.downloadFile(file, target) { done, total ->
                                    status = "Downloading $name: $done/$total"
                                }.fold(
                                    onSuccess = { status = "Downloaded $name" },
                                    onFailure = { status = "Download $name failed: ${it.message}" },
                                )
                            }
                        },
                    ) { Text("Download") }
                }
                status?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
                }
                if (entries.isEmpty()) {
                    Text("Empty directory.", style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    entries.forEach { entry ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedPath = entry.path
                                    if (entry.isDirectory) path = entry.path
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            Text(
                                (if (entry.isDirectory) "📁 " else "📄 ") + entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (!entry.isDirectory && entry.size >= 0) {
                                Text(
                                    formatBytes(entry.size),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

private fun joinRemote(dir: String, name: String): String =
    if (dir.endsWith('/')) dir + name else "$dir/$name"

private fun formatBytes(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KiB"
    size < 1024 * 1024 * 1024 -> "${size / (1024 * 1024)} MiB"
    else -> "${size / (1024 * 1024 * 1024)} GiB"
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

private fun xdgDir(env: String, fallbackSuffix: String): File {
    val fromEnv = System.getenv(env)?.takeIf { it.isNotBlank() }
    return if (fromEnv != null) File(fromEnv) else File(System.getProperty("user.home"), fallbackSuffix)
}
