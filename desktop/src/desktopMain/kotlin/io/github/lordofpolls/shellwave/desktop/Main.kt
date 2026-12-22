package io.github.lordofpolls.shellwave.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.lordofpolls.shellwave.core.crypto.CredentialType
import io.github.lordofpolls.shellwave.core.db.entities.ColorSchemeEntity
import io.github.lordofpolls.shellwave.core.db.entities.TerminalProfileEntity
import io.github.lordofpolls.shellwave.core.prefs.BellPreferences
import io.github.lordofpolls.shellwave.core.prefs.NotificationPreferences
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import io.github.lordofpolls.shellwave.terminal.TerminalCursorStyle
import io.github.lordofpolls.shellwave.terminal.TerminalFontFamily
import io.github.lordofpolls.shellwave.ui.design.asComposeFontFamily
import io.github.lordofpolls.shellwave.core.crypto.DesktopCredentialResolver
import io.github.lordofpolls.shellwave.core.crypto.DesktopMasterKeyProvider
import io.github.lordofpolls.shellwave.core.net.DesktopTailscaleBackend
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
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ssh.HostVerificationGate
import io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences
import io.github.lordofpolls.shellwave.core.prefs.ThemeMode
import io.github.lordofpolls.shellwave.desktop.theme.DesktopDims
import io.github.lordofpolls.shellwave.desktop.theme.ShellSurgeDesktopTheme
import io.github.lordofpolls.shellwave.desktop.ui.DesktopDestination
import io.github.lordofpolls.shellwave.desktop.ui.DesktopShell
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTabStrip
import io.github.lordofpolls.shellwave.desktop.ui.HostsPane
import io.github.lordofpolls.shellwave.desktop.ui.KeysPane
import io.github.lordofpolls.shellwave.desktop.ui.ScriptsPane
import io.github.lordofpolls.shellwave.desktop.ui.SessionsPane
import io.github.lordofpolls.shellwave.desktop.ui.SettingsPane
import io.github.lordofpolls.shellwave.desktop.ui.TerminalSettingsSection
import io.github.lordofpolls.shellwave.desktop.ui.DEFAULT_QUICK_BAR_KEYS
import io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickBar
import io.github.lordofpolls.shellwave.desktop.ui.QuickBarKey
import io.github.lordofpolls.shellwave.desktop.ui.decodeQuickBarKeys
import io.github.lordofpolls.shellwave.desktop.ui.quickBarRows
import io.github.lordofpolls.shellwave.desktop.ui.QuickBarOutput
import io.github.lordofpolls.shellwave.desktop.ui.quickBarSpecialOutput
import io.github.lordofpolls.shellwave.desktop.ui.quickBarTextBytes
import io.github.lordofpolls.shellwave.desktop.ui.StripTab
import io.github.lordofpolls.shellwave.desktop.ui.AiSettingsPanel
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTextField
import io.github.lordofpolls.shellwave.desktop.ui.DestructiveTextButton
import io.github.lordofpolls.shellwave.desktop.ui.SftpBrowserDialog
import io.github.lordofpolls.shellwave.desktop.ui.ScriptsDialog
import io.github.lordofpolls.shellwave.desktop.ui.SectionLabel
import io.github.lordofpolls.shellwave.desktop.ui.ShortcutRow
import io.github.lordofpolls.shellwave.desktop.ui.TailscalePanel
import io.github.lordofpolls.shellwave.desktop.ui.TerminalToolbar
import io.github.lordofpolls.shellwave.desktop.ui.TunnelsDialog
import io.github.lordofpolls.shellwave.ui.design.FingerprintBlock
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import io.github.lordofpolls.shellwave.ui.design.Wordmark
import io.github.lordofpolls.shellwave.ui.design.crit
import io.github.lordofpolls.shellwave.desktop.ui.WelcomePane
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
            stateDir = tailscaleStateDir,
            masterKey = masterKey,
        )
    }
    DisposableEffect(tailscaleBackend, guard) {
        // Window dispose covers a normal exit; SIGTERM/SIGINT (systemd stop, Ctrl+C in a
        // terminal) never runs Compose disposal, so the same cleanup rides a JVM hook. Both
        // are idempotent and bounded: the backend's stop request is wall-clocked, and the
        // guard only unlinks a socket it owns.
        val hook = Thread({
            runCatching { tailscaleBackend.close() }
            runCatching { guard.close() }
        }, "shellsurge-exit")
        Runtime.getRuntime().addShutdownHook(hook)
        onDispose {
            Runtime.getRuntime().removeShutdownHook(hook)
            tailscaleBackend.close()
        }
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
    var fontSizeSp by remember { mutableStateOf<Float?>(null) }

    // Terminal appearance (Android parity): one profile row + one scheme row in Room, loaded once
    // and applied through every session (constructor) and view (render). `fontSizeSp` stays a
    // transient zoom on top of the persisted size - exactly Android's pinch-zoom semantics.
    var terminalProfile by remember {
        mutableStateOf(io.github.lordofpolls.shellwave.terminal.DEFAULT_TERMINAL_PROFILE)
    }
    var colorScheme by remember {
        mutableStateOf(io.github.lordofpolls.shellwave.terminal.DEFAULT_COLOR_SCHEME)
    }
    LaunchedEffect(Unit) {
        container.terminalProfileDao.getDefault()?.let { terminalProfile = it }
        container.colorSchemeDao.getDefault()?.let { colorScheme = it }
        fontSizeSp = fontSizeSp ?: terminalProfile.fontSizeSp
    }
    // Quick bar (Android key-bar adaptation): visibility persists in prefs.json under the
    // same store as the other desktop view state; keys come from the first saved key-bar
    // layout row (config bundles import them), else the built-in default set.
    var quickBarVisible by remember {
        mutableStateOf(container.keyValueStore.getBoolean("quickbar.visible", true))
    }
    fun toggleQuickBar() {
        quickBarVisible = !quickBarVisible
        container.keyValueStore.putBoolean("quickbar.visible", quickBarVisible)
    }
    var quickBarKeys by remember { mutableStateOf(DEFAULT_QUICK_BAR_KEYS) }
    var quickBarRowCount by remember { mutableStateOf(1) }
    LaunchedEffect(Unit) {
        val layout = container.keyBarLayoutDao.getAll().firstOrNull()
        if (layout != null) {
            quickBarKeys = decodeQuickBarKeys(layout.keysJson)
            quickBarRowCount = quickBarRows(layout.rows)
        }
    }

    // Insert on first edit, update the same row thereafter - Android's TerminalSettingsScreen.save.
    fun saveTerminalProfile(updated: TerminalProfileEntity) {
        terminalProfile = updated
        scope.launch {
            if (updated.id == 0L) {
                terminalProfile = updated.copy(id = container.terminalProfileDao.insert(updated))
            } else {
                container.terminalProfileDao.update(updated)
            }
        }
    }
    fun saveColorScheme(updated: ColorSchemeEntity) {
        colorScheme = updated
        scope.launch {
            if (updated.id == 0L) {
                colorScheme = updated.copy(id = container.colorSchemeDao.insert(updated))
            } else {
                container.colorSchemeDao.update(updated)
            }
        }
    }
    // Android's two application points (SessionManager): the stored scheme becomes the engine
    // default for emulators constructed from here on, and any already-open session is recoloured
    // in place, index by index through the engine's own parser.
    fun applyTerminalAppearance() {
        io.github.lordofpolls.shellwave.terminal.applyColorSchemeAsDefault(colorScheme)
        tabs.forEach { tab ->
            tab.session.emulator?.let { emu ->
                io.github.lordofpolls.shellwave.terminal.applyColorSchemeLive(colorScheme, emu.mColors)
                tab.session.requestRedraw()
            }
        }
    }

    // Shell + theme state. Read once: SharedPreferences-style reads re-parse prefs.json.
    var destination by remember { mutableStateOf(DesktopDestination.HOSTS) }
    var themeMode by remember { mutableStateOf(AppearancePreferences.getThemeMode(container.keyValueStore)) }
    var colourTheme by remember { mutableStateOf(AppearancePreferences.getColourTheme(container.keyValueStore)) }
    val systemDark by container.systemAppearance.isSystemDark.collectAsState()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val initialSidebarWidthDp = remember {
        container.keyValueStore.getInt("sidebar.widthDp", DesktopDims.sidebarDefault.value.toInt())
    }
    val credentials by container.credentialDao.observeAll().collectAsState(initial = emptyList())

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
                    if (!changed) {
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
            socketFactoryProvider = DesktopSshSession.socketFactoryProviderFor(useTailscale) {
                tailscaleBackend.socketFactory()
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

    // Android parity: `tailscale_auto_start` brings the embedded node up on launch. Only when the
    // feature flag itself is on, and failures surface only through the status panel.
    LaunchedEffect(Unit) {
        val store = container.keyValueStore
        if (TailscalePreferences.isEnabled(store) && TailscalePreferences.isAutoStartEnabled(store)) {
            tailscaleBackend.start(
                TailscaleConfig(
                    enabled = true,
                    hostname = TailscalePreferences.getHostname(store),
                    controlUrl = TailscalePreferences.getControlUrl(store),
                    authKeyPresent = store.getBoolean("tailscale.authKeyPresent", false),
                ),
            )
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
            window.minimumSize = java.awt.Dimension(DesktopDims.MIN_WINDOW_WIDTH_PX, DesktopDims.MIN_WINDOW_HEIGHT_PX)
            // Drag-and-drop file upload onto the window (T043): AWT DropTarget because
            // CMP 1.12 desktop exposes no public Modifier.dragAndDropTarget. Drops land
            // in the selected tab's home directory over its live SFTP session.
            // dragEnter/dragOver accept the file-list flavour so the drag cursor shows
            // copy feedback while a drop is possible; dropActionChanged re-evaluates the
            // same way when the modifier key changes mid-drag (AUDIT_REPORT.md §2.2).
            window.dropTarget = java.awt.dnd.DropTarget().apply {
                addDropTargetListener(object : java.awt.dnd.DropTargetListener {
                    fun acceptIfSupported(dtde: java.awt.dnd.DropTargetDragEvent) {
                        if (dtde.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                            dtde.acceptDrag(java.awt.dnd.DnDConstants.ACTION_COPY)
                        } else {
                            dtde.rejectDrag()
                        }
                    }
                    override fun dragEnter(dtde: java.awt.dnd.DropTargetDragEvent) = acceptIfSupported(dtde)
                    override fun dragOver(dtde: java.awt.dnd.DropTargetDragEvent) = acceptIfSupported(dtde)
                    override fun dropActionChanged(dtde: java.awt.dnd.DropTargetDragEvent) = acceptIfSupported(dtde)
                    override fun dragExit(dtde: java.awt.dnd.DropTargetEvent) = Unit // nothing to undo; feedback ends with the drag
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
        // Derived per recomposition from the tab list; cheap, and keeps the shell free of tab types.
        val stripTabs = tabs.map { StripTab(it.id, it.label, it.session) }
        val sessionsByHost = tabs.groupBy { it.hostId }.mapValues { (_, hostTabs) -> hostTabs.first().session }

        ShellSurgeDesktopTheme(darkTheme = darkTheme, colourTheme = colourTheme) {
            DesktopShell(
                selected = destination,
                onSelect = { chosen ->
                    destination = chosen
                    sidebarCollapsed = false
                },
                sessionCount = tabs.size,
                sidebarCollapsed = sidebarCollapsed,
                onToggleSidebar = { sidebarCollapsed = !sidebarCollapsed },
                initialSidebarWidthDp = initialSidebarWidthDp,
                onSidebarWidthCommitted = { container.keyValueStore.putInt("sidebar.widthDp", it) },
                sidebar = {
                    when (destination) {
                        DesktopDestination.HOSTS -> HostsPane(
                            hosts = hosts,
                            groups = groups,
                            sessionsByHost = sessionsByHost,
                            searchQuery = hostSearch,
                            onSearchChange = { hostSearch = it },
                            onConnect = ::connectHost,
                            onEdit = { host ->
                                editingHost = host
                                showHostEditor = true
                            },
                            onDeleteRequest = { hostToDelete = it },
                            onScripts = { scriptsHost = it },
                            onTunnels = { tunnelsHost = it },
                            onAddHost = { editingHost = null; showHostEditor = true },
                            onImportSshConfig = { scope.launch { runCatching { importSshConfig() } } },
                        )
                        DesktopDestination.SESSIONS -> SessionsPane(
                            tabs = stripTabs,
                            selectedId = selectedTabId,
                            onSelect = { selectedTabId = it },
                            onClose = ::closeTab,
                        )
                        DesktopDestination.SCRIPTS -> ScriptsPane(
                            scripts = allScripts,
                            hosts = hosts,
                            onOpenForHost = { scriptsHost = it },
                        )
                        DesktopDestination.KEYS -> KeysPane(credentials = credentials)
                        DesktopDestination.SETTINGS -> SettingsPane(
                            themeMode = themeMode,
                            onThemeMode = { mode ->
                                themeMode = mode
                                AppearancePreferences.setThemeMode(container.keyValueStore, mode)
                            },
                            colourTheme = colourTheme,
                            onColourTheme = { theme ->
                                colourTheme = theme
                                AppearancePreferences.setColourTheme(container.keyValueStore, theme)
                            },
                            vaultUnlocked = vaultCapabilities.isUnlocked,
                            vaultIdleMinutes = container.keyValueStore.getInt(
                                "vaultIdleLockMinutes", DesktopMasterKeyProvider.DEFAULT_IDLE_LOCK_MINUTES,
                            ),
                            onLockVault = { masterKey.lock() },
                            onVaultIdleMinutesChange = { minutes ->
                                container.keyValueStore.putInt("vaultIdleLockMinutes", minutes)
                            },
                            tailnet = {
                                TailscalePanel(
                                    backend = tailscaleBackend,
                                    linkOpener = container.platformLinkOpener,
                                    prefs = container.keyValueStore,
                                )
                            },
                            terminal = {
                                TerminalSettingsSection(
                                    profile = terminalProfile,
                                    scheme = colorScheme,
                                    onSaveProfile = ::saveTerminalProfile,
                                    onSaveScheme = ::saveColorScheme,
                                    onApply = ::applyTerminalAppearance,
                                    prefs = container.keyValueStore,
                                    quickBarVisible = quickBarVisible,
                                    onToggleQuickBar = ::toggleQuickBar,
                                )
                            },
                            ai = {
                                AiSettingsPanel(
                                    prefs = container.keyValueStore,
                                    onSaveApiKey = { key -> aiKeyStore.save(key) },
                                )
                            },
                            onExportConfig = { scope.launch { runCatching { exportConfig() } } },
                            onImportConfig = { scope.launch { runCatching { importConfig() } } },
                            onShowShortcuts = { showShortcuts = true },
                            onShowAbout = { showAbout = true },
                        )
                    }
                },
                content = {
                    Column(Modifier.fillMaxSize()) {
                        if (tabs.isNotEmpty()) {
                            DesktopTabStrip(
                                tabs = stripTabs,
                                selectedId = selectedTabId,
                                splitId = splitTabId,
                                onSelect = { selectedTabId = it },
                                onToggleSplit = { id -> splitTabId = if (splitTabId == id) null else id },
                                onClose = ::closeTab,
                                onNewTab = { editingHost = null; showHostEditor = true },
                            )
                        }
                        val selected = tabs.firstOrNull { it.id == selectedTabId }
                        val splitTab = tabs.firstOrNull { it.id == splitTabId }
                        if (selected == null) {
                            WelcomePane()
                        } else if (splitTab != null && splitTab.id != selected.id) {
                            Row(Modifier.fillMaxSize()) {
                                androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight()) {
                                    TerminalPaneForTab(
                                        tab = selected,
                                        profile = terminalProfile,
                                        fontSizeSp = fontSizeSp ?: terminalProfile.fontSizeSp,
                                        quickBarVisible = quickBarVisible,
                                        quickBarKeys = quickBarKeys,
                                        quickBarRows = quickBarRowCount,
                                        onToggleQuickBar = ::toggleQuickBar,
                                        clipboard = container.platformClipboard,
                                        linkOpener = container.platformLinkOpener,
                                        onFontZoom = { delta ->
                                            fontSizeSp = ((fontSizeSp ?: terminalProfile.fontSizeSp) + delta)
                                                .coerceIn(io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE.start,
                                                    io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE.endInclusive)
                                        },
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
                                    Modifier.width(1.dp).fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.outlineVariant),
                                )
                                androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight()) {
                                    TerminalPaneForTab(
                                        tab = splitTab,
                                        profile = terminalProfile,
                                        fontSizeSp = fontSizeSp ?: terminalProfile.fontSizeSp,
                                        quickBarVisible = quickBarVisible,
                                        quickBarKeys = quickBarKeys,
                                        quickBarRows = quickBarRowCount,
                                        onToggleQuickBar = ::toggleQuickBar,
                                        clipboard = container.platformClipboard,
                                        linkOpener = container.platformLinkOpener,
                                        onFontZoom = { delta ->
                                            fontSizeSp = ((fontSizeSp ?: terminalProfile.fontSizeSp) + delta)
                                                .coerceIn(io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE.start,
                                                    io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE.endInclusive)
                                        },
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
                                profile = terminalProfile,
                                fontSizeSp = fontSizeSp ?: terminalProfile.fontSizeSp,
                                quickBarVisible = quickBarVisible,
                                quickBarKeys = quickBarKeys,
                                quickBarRows = quickBarRowCount,
                                onToggleQuickBar = ::toggleQuickBar,
                                clipboard = container.platformClipboard,
                                linkOpener = container.platformLinkOpener,
                                onFontZoom = { delta ->
                                            fontSizeSp = ((fontSizeSp ?: terminalProfile.fontSizeSp) + delta)
                                                .coerceIn(io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE.start,
                                                    io.github.lordofpolls.shellwave.terminal.FONT_SIZE_SP_RANGE.endInclusive)
                                        },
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
                },
            )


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
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Remove")
                            MachineText(
                                host.label ?: host.hostname,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "from this device? Its saved credential is removed too when unused elsewhere. Can't be undone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    confirmButton = {
                        DestructiveTextButton("Delete", onClick = {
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
                        })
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
                        DesktopTextField(
                            value = pathText,
                            onValueChange = { pathText = it },
                            label = "Remote path",
                            placeholder = "/etc/hosts or ~/notes.txt",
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
                    text = {
                        Text(errorText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    },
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
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SectionLabel("App shortcuts (never steal PTY keys)")
                                ShortcutRow("Copy selection", "Ctrl+Shift+C")
                                ShortcutRow("Paste", "Ctrl+Shift+V")
                                ShortcutRow("New tab (add host)", "Ctrl+Shift+T")
                                ShortcutRow("Close tab", "Ctrl+Shift+W")
                                ShortcutRow("Cycle tabs", "Ctrl+Tab / Ctrl+Shift+Tab")
                                ShortcutRow("Toggle quick bar", "Ctrl+Shift+K")
                                ShortcutRow("Font zoom / reset", "Ctrl+= / Ctrl+- / Ctrl+0")
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SectionLabel("Terminal keys pass through unchanged")
                                Text(
                                    "Ctrl+C/D/Z/L/R, Alt+*, Tab, Esc, F1–F12.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SectionLabel("Mouse")
                                Text(
                                    "Drag to select (copies to PRIMARY), double-click word, triple-click line, " +
                                        "middle-click pastes PRIMARY, Ctrl+click opens links, right-click menu.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Wordmark()
                            Text(
                                "SSH and terminal client with embedded Tailscale (tsnet), sharing its engine, " +
                                    "vault and configuration format with the Android app.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "Licensed under the GNU General Public License v3.0 or later (GPL-3.0-or-later).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Terminal engine: vendored Termux terminal-core (GPLv3, see terminal-core/VENDORING.md).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Full third-party notices ship in the NOTICE file of the source distribution.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                    forwardManager = hostTab?.forwardManager,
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
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                if (vaultCapabilities.requiresSetup) {
                                    "No Secret Portal was found, so credentials are sealed with " +
                                        "a master passphrase (Argon2id). Choose one — it is not stored."
                                } else {
                                    "Enter your master passphrase to unlock saved credentials."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            DesktopTextField(
                                value = vaultPassword,
                                onValueChange = { vaultPassword = it },
                                label = "Master passphrase",
                                password = true,
                                isError = unlockError != null,
                                supportingText = unlockError,
                            )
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
                        DesktopTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = "Password",
                            password = true,
                            supportingText = "Sealed into the vault on connect.",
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
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MachineText(
                                request.hostname,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (request.isMismatch) StatusColors.crit() else MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("Type", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                MachineText(request.keyType, style = MaterialTheme.typography.bodyMedium)
                            }
                            FingerprintBlock(request.fingerprint)
                            if (request.isMismatch) {
                                Text(
                                    "This key differs from the trusted one. Only continue if you expected the rotation.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StatusColors.crit(),
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { request.decide(true) }) { Text("Trust") }
                    },
                    dismissButton = {
                        DestructiveTextButton("Reject", onClick = { request.decide(false) })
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
}

private data class DesktopTab(
    val id: Long,
    val label: String,
    val session: DesktopSshSession,
    val hostId: Long,
    val forwardManager: io.github.lordofpolls.shellwave.ssh.PortForwardManager,
)


/** One pane of a possibly-split terminal area (T025): binds a tab to its view. */
@Composable
private fun TerminalPaneForTab(
    tab: DesktopTab,
    profile: TerminalProfileEntity,
    fontSizeSp: Float,
    quickBarVisible: Boolean,
    quickBarKeys: List<QuickBarKey>,
    quickBarRows: Int,
    onToggleQuickBar: () -> Unit,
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
        profile = profile,
        fontSizeSp = fontSizeSp,
        quickBarVisible = quickBarVisible,
        quickBarKeys = quickBarKeys,
        quickBarRows = quickBarRows,
        onToggleQuickBar = onToggleQuickBar,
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
    profile: TerminalProfileEntity,
    fontSizeSp: Float,
    quickBarVisible: Boolean,
    quickBarKeys: List<QuickBarKey>,
    quickBarRows: Int,
    onToggleQuickBar: () -> Unit,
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
    // Bell: VIBRATE mode (the desktop reading of Android's haptic) flashes a chip; the session
    // already gated SILENT/NOTIFY at the source.
    val bellTick by session.bell.collectAsState()
    var bellVisible by remember(session) { mutableStateOf(false) }
    LaunchedEffect(bellTick) {
        if (bellTick > 0L) {
            bellVisible = true
            kotlinx.coroutines.delay(1500L)
            bellVisible = false
        }
    }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val fontFamily = TerminalFontFamily.fromStored(profile.fontFamily).asComposeFontFamily()
    val renderer = remember(profile.lineHeightMultiplier) {
        io.github.lordofpolls.shellwave.terminal.DrawScopeTerminalRenderer(profile.lineHeightMultiplier)
    }
    val textStyle = androidx.compose.ui.text.TextStyle(
        fontSize = fontSizeSp.sp,
        fontFamily = fontFamily,
    )
    // Quick-bar latches: one-shot modifiers for the next key from the bar OR the physical
    // keyboard (Android's latch rule, SessionsScreen:917-940). Hidden bar or dead session
    // clears them, Android's keyBarHidden LaunchedEffect.
    var ctrlLatched by remember(session) { mutableStateOf(false) }
    var altLatched by remember(session) { mutableStateOf(false) }
    LaunchedEffect(quickBarVisible, status) {
        if (!quickBarVisible || status is DesktopSshSession.Status.Disconnected ||
            status is DesktopSshSession.Status.Failed
        ) {
            ctrlLatched = false
            altLatched = false
        }
    }

    val focusRequester = remember(session) { FocusRequester() }
    var topRow by remember(session) { mutableStateOf(0) }
    var lastGrid by remember(session) { mutableStateOf(80 to 24) }
    val scope = rememberCoroutineScope()

    // Android SessionsScreen.sendText/sendSpecialKey, verbatim semantics, as view-local helpers
    // so the quick bar and the physical-key path share them.
    fun sendQuickText(text: String) {
        val bytes = quickBarTextBytes(text, ctrlLatched, altLatched)
        if (text.isNotEmpty()) {
            ctrlLatched = false
            altLatched = false
        }
        if (bytes.isNotEmpty()) session.writeInput(bytes)
    }

    fun sendQuickSpecial(keyCode: Int) {
        val emu = session.emulator
        when (
            val output = quickBarSpecialOutput(
                keyCode = keyCode,
                ctrlLatched = ctrlLatched,
                altLatched = altLatched,
                cursorApp = emu?.isCursorKeysApplicationMode ?: false,
                keypadApp = emu?.isKeypadApplicationMode ?: false,
                mouseTracking = session.mouseMode.value.isMouseTrackingActive,
                altBuffer = emu?.isAlternateBufferActive() ?: false,
            )
        ) {
            is QuickBarOutput.Scroll -> {
                val maxScrollback = emu?.screen?.activeTranscriptRows ?: 0
                topRow = (topRow + output.lines).coerceIn(-maxScrollback, 0)
            }
            is QuickBarOutput.Bytes -> if (output.bytes.isNotEmpty()) session.writeInput(output.bytes)
            null -> Unit
        }
        // Android clears the latches before it even computes the code: a latch buys exactly one key.
        ctrlLatched = false
        altLatched = false
    }

    LaunchedEffect(session) { runCatching { focusRequester.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        TerminalToolbar(
            label = session.label,
            status = status,
            bellVisible = bellVisible,
            onEditRemoteFile = onEditRemoteFile,
            onBrowseFiles = onBrowseFiles,
        )
        BoxWithStatus(status, session.label)
        androidx.compose.foundation.layout.Box(
            Modifier
                .weight(1f)
                // Black, as on Android (`SessionsScreen`); the renderer paints the palette over it.
                .background(Color.Black)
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
                            Key.K -> { onToggleQuickBar(); return@onPreviewKeyEvent true }
                            Key.Tab -> { onCycleTab(-1); return@onPreviewKeyEvent true }
                            else -> Unit
                        }
                    }
                    if (ctrl && !shift) {
                        when (key) {
                            Key.Tab -> { onCycleTab(1); return@onPreviewKeyEvent true }
                            Key.Equals -> { onFontZoom(1f); return@onPreviewKeyEvent true }
                            Key.Minus -> { onFontZoom(-1f); return@onPreviewKeyEvent true }
                            Key.Zero -> { onFontZoom(profile.fontSizeSp - fontSizeSp); return@onPreviewKeyEvent true }
                            else -> Unit
                        }
                    }

                    // A latched quick-bar modifier applies to the next physical key too, and both
                    // latches are spent by whichever key arrives first (mouse or keyboard).
                    val effectiveCtrl = ctrl || ctrlLatched
                    val effectiveAlt = alt || altLatched
                    val emu = session.emulator ?: return@onPreviewKeyEvent false
                    val bytes = DesktopKeyCapture.ptyBytes(
                        key = key,
                        ctrl = effectiveCtrl,
                        alt = effectiveAlt,
                        shift = shift,
                        nativeCodePoint = event.utf16CodePoint,
                        cursorApp = emu.isCursorKeysApplicationMode,
                        keypadApp = emu.isKeypadApplicationMode,
                    ) ?: return@onPreviewKeyEvent false
                    topRow = 0 // typing always returns to the live bottom, like every terminal
                    ctrlLatched = false
                    altLatched = false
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

        if (quickBarVisible) {
            androidx.compose.material3.HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
            DesktopQuickBar(
                keys = quickBarKeys,
                rows = quickBarRows,
                ctrlLatched = ctrlLatched,
                altLatched = altLatched,
                onCtrlToggle = { ctrlLatched = !ctrlLatched },
                onAltToggle = { altLatched = !altLatched },
                onSpecialKey = ::sendQuickSpecial,
                onMacro = ::sendQuickText,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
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

private fun xdgDir(env: String, fallbackSuffix: String): File {
    // XDG Base Directory: a relative value is invalid and must be ignored, not resolved against
    // whatever the CWD happens to be (inside Flatpak that is read-only /app).
    val fromEnv = System.getenv(env)?.takeIf { it.isNotBlank() }?.takeIf { File(it).isAbsolute }
    return if (fromEnv != null) File(fromEnv) else File(System.getProperty("user.home"), fallbackSuffix)
}
