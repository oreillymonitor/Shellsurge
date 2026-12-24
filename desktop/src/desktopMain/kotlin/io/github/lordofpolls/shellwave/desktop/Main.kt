@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package io.github.lordofpolls.shellwave.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.sample
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import io.github.lordofpolls.shellwave.core.notify.DesktopNotificationPreferences
import io.github.lordofpolls.shellwave.core.notify.DesktopNtfyClient
import io.github.lordofpolls.shellwave.core.notify.NtfyDeliveryRule
import io.github.lordofpolls.shellwave.core.notify.NtfyTokenStore
import io.github.lordofpolls.shellwave.core.prefs.BellMode
import io.github.lordofpolls.shellwave.core.prefs.BellPreferences
import io.github.lordofpolls.shellwave.core.prefs.HostStartupConfig
import io.github.lordofpolls.shellwave.core.prefs.HostStartupPreferences
import io.github.lordofpolls.shellwave.core.prefs.HostTailscaleConfig
import io.github.lordofpolls.shellwave.core.prefs.NotificationPreferences
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import io.github.lordofpolls.shellwave.terminal.TerminalCursorStyle
import io.github.lordofpolls.shellwave.terminal.TerminalFontFamily
import io.github.lordofpolls.shellwave.ui.design.asComposeFontFamily
import io.github.lordofpolls.shellwave.core.crypto.DesktopCredentialResolver
import io.github.lordofpolls.shellwave.core.crypto.DesktopMasterKeyProvider
import io.github.lordofpolls.shellwave.core.net.DesktopTailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.core.net.isTailscaleRoutableHost
import io.github.lordofpolls.shellwave.core.net.parseTailscaleWebTarget
import io.github.lordofpolls.shellwave.core.net.rewriteUrlToLoopback
import io.github.lordofpolls.shellwave.session.REMOTE_LISTENING_PORTS_COMMAND
import io.github.lordofpolls.shellwave.session.REMOTE_TMUX_INSPECT_COMMAND
import io.github.lordofpolls.shellwave.session.buildRemoteGitSnapshotCommand
import io.github.lordofpolls.shellwave.session.buildRemoteResolveWorkingDirCommand
import io.github.lordofpolls.shellwave.session.extractRemotePromptWorkingDir
import io.github.lordofpolls.shellwave.session.parseRemoteGitSnapshot
import io.github.lordofpolls.shellwave.session.parseRemoteListeningPorts
import io.github.lordofpolls.shellwave.session.parseRemoteTmuxInspectOutput
import io.github.lordofpolls.shellwave.session.remoteTmuxAttachLine
import io.github.lordofpolls.shellwave.session.remoteTmuxKillSessionCmd
import io.github.lordofpolls.shellwave.session.remoteTmuxKillWindowCmd
import io.github.lordofpolls.shellwave.session.remoteTmuxNewSessionCmd
import io.github.lordofpolls.shellwave.session.remoteTmuxNewWindowCmd
import io.github.lordofpolls.shellwave.session.remoteTmuxSelectPaneCmd
import io.github.lordofpolls.shellwave.session.remoteTmuxSelectWindowCmd
import io.github.lordofpolls.shellwave.session.remoteTmuxSwitchClientCmd
import io.github.lordofpolls.shellwave.ssh.customTmuxSessionName
import io.github.lordofpolls.shellwave.ssh.formatCompactSessionLabel
import io.github.lordofpolls.shellwave.ssh.matchesSavedHostSession
import io.github.lordofpolls.shellwave.ssh.normalizeTmuxSessionName
import io.github.lordofpolls.shellwave.ssh.resolveTmuxSessionName
import io.github.lordofpolls.shellwave.feature.host.duplicateHost
import io.github.lordofpolls.shellwave.terminal.LinkType
import io.github.lordofpolls.shellwave.terminal.TerminalLink
import io.github.lordofpolls.shellwave.terminal.TerminalMatch
import io.github.lordofpolls.shellwave.terminal.collectTerminalRows
import io.github.lordofpolls.shellwave.terminal.detectLocalhostCallback
import io.github.lordofpolls.shellwave.terminal.externalRowAt
import io.github.lordofpolls.shellwave.terminal.findAllUrlsInBuffer
import io.github.lordofpolls.shellwave.terminal.findMatches
import io.github.lordofpolls.shellwave.terminal.findVisibleUrlLinks
import io.github.lordofpolls.shellwave.terminal.selectionHighlightColor
import io.github.lordofpolls.shellwave.ui.design.SchemeHarmonizer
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
import io.github.lordofpolls.shellwave.desktop.ui.DesktopIntegratedHeaderBar
import io.github.lordofpolls.shellwave.desktop.ui.DesktopShell
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTabStrip
import io.github.lordofpolls.shellwave.desktop.ui.DesktopUndecoratedResizeOverlay
import io.github.lordofpolls.shellwave.desktop.ui.DesktopWindowHeaderWrapper
import io.github.lordofpolls.shellwave.desktop.ui.HostsPane
import io.github.lordofpolls.shellwave.desktop.ui.IconAction
import io.github.lordofpolls.shellwave.desktop.ui.KeysPane
import io.github.lordofpolls.shellwave.desktop.ui.PaneTitle
import io.github.lordofpolls.shellwave.desktop.ui.ScriptsPane
import io.github.lordofpolls.shellwave.desktop.ui.SessionsPane
import io.github.lordofpolls.shellwave.desktop.ui.SettingsPane
import io.github.lordofpolls.shellwave.desktop.ui.TerminalSettingsSection
import io.github.lordofpolls.shellwave.desktop.ui.applyGtkTitlebarTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.key
import io.github.lordofpolls.shellwave.desktop.ui.DEFAULT_QUICK_BAR_KEYS
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTerminalDock
import io.github.lordofpolls.shellwave.desktop.ui.QuickBarKey
import io.github.lordofpolls.shellwave.desktop.ui.decodeQuickBarKeys
import io.github.lordofpolls.shellwave.desktop.ui.quickBarRows
import io.github.lordofpolls.shellwave.desktop.ui.QuickBarOutput
import io.github.lordofpolls.shellwave.desktop.ui.quickBarSpecialOutput
import io.github.lordofpolls.shellwave.desktop.ui.quickBarTextBytes
import io.github.lordofpolls.shellwave.desktop.ui.StripTab
import io.github.lordofpolls.shellwave.desktop.ui.AiSettingsPanel
import io.github.lordofpolls.shellwave.desktop.ui.CodingAgentsSettingsSection
import io.github.lordofpolls.shellwave.desktop.ui.DesktopAgentSidePane
import io.github.lordofpolls.shellwave.desktop.ui.DesktopGitDiffDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopInlinePromptComposer
import io.github.lordofpolls.shellwave.desktop.ui.DesktopLinkActionDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopListeningPortsDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopNotificationsSettingsSection
import io.github.lordofpolls.shellwave.desktop.ui.DesktopReadableOutputDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopScrollbackJumpPill
import io.github.lordofpolls.shellwave.desktop.ui.DesktopSessionLinksDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTailnetPeersDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTerminalSearchBar
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTextField
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTmuxInspectorDialog
import io.github.lordofpolls.shellwave.desktop.ui.DestructiveTextButton
import io.github.lordofpolls.shellwave.desktop.ui.SftpBrowserDialog
import io.github.lordofpolls.shellwave.desktop.ui.ScriptsDialog
import io.github.lordofpolls.shellwave.desktop.ui.SectionLabel
import io.github.lordofpolls.shellwave.desktop.ui.ShortcutRow
import io.github.lordofpolls.shellwave.desktop.ui.TailscalePanel
import io.github.lordofpolls.shellwave.desktop.ui.TerminalToolbar
import io.github.lordofpolls.shellwave.desktop.ui.TunnelsDialog
import io.github.lordofpolls.shellwave.desktop.ui.VoiceSttSettingsSection
import io.github.lordofpolls.shellwave.core.ai.AiProviderConfig
import io.github.lordofpolls.shellwave.core.ai.AiProviderType
import io.github.lordofpolls.shellwave.core.ai.OpenAiCompatibleTextBackend
import io.github.lordofpolls.shellwave.core.ai.PromptRefinerCore
import io.github.lordofpolls.shellwave.core.ai.TextGenerationBackend
import io.github.lordofpolls.shellwave.core.prefs.AgentCliPreferences
import io.github.lordofpolls.shellwave.core.prefs.DefaultKeyBarDeck
import io.github.lordofpolls.shellwave.core.prefs.SessionLayoutPreferences
import io.github.lordofpolls.shellwave.core.voice.DesktopAudioRecorder
import io.github.lordofpolls.shellwave.core.voice.DesktopSpeechToTextBackend
import io.github.lordofpolls.shellwave.core.voice.SpeechToTextBackend
import io.github.lordofpolls.shellwave.core.voice.VoiceSttApiKeyStore
import io.github.lordofpolls.shellwave.core.voice.VoiceSttPreferences
import io.github.lordofpolls.shellwave.terminal.AgentBarContext
import io.github.lordofpolls.shellwave.terminal.TerminalTextSanitizer
import io.github.lordofpolls.shellwave.terminal.detectAgentBarContext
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
    applyBootUiScale()
    DesktopDisplayScale.applyAwtAppClassName()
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
    val desktopNotifier = remember {
        DesktopPlatformNotifier(
            isWindowFocused = { awtWindowRef.value?.isFocused == true },
        )
    }
    val container = remember {
        AppContainer(
            databaseProvider = { DesktopDatabaseFactory.create(dataDir.resolve("shellsurge.db")) },
            keyValueStore = DesktopKeyValueStore(configDir.resolve("prefs.json")),
            platformClipboard = DesktopPlatformClipboard(),
            platformLinkOpener = DesktopPlatformLinkOpener(),
            systemAppearance = DesktopSystemAppearanceProvider(),
            platformFileTransfer = DesktopFileTransfer(),
            platformNotifier = desktopNotifier,
        )
    }
    DisposableEffect(container) {
        onDispose { container.database.close() }
    }

    val scope = rememberCoroutineScope()
    val gate = remember { HostVerificationGate() }
    // Desktop vault (T034): GNOME Keyring / Secret Portal auto-unlock by default (when enabled
    // and no legacy passphrase vault file exists), Argon2id passphrase otherwise.
    val masterKey = remember(container) {
        DesktopMasterKeyProvider(
            stateDir = dataDir,
            useSystemKeyringProvider = {
                container.keyValueStore.getBoolean("vault.useSystemKeyring", true)
            },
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
    val tailscaleStatus by tailscaleBackend.status.collectAsState()
    val passwords = remember { mutableStateMapOf<Long, String>() }
    val keyPassphrases = remember { mutableStateMapOf<Long, String>() }

    var tabs by remember { mutableStateOf<List<DesktopTab>>(emptyList()) }
    val currentTabs by rememberUpdatedState(tabs)
    var selectedTabId by remember { mutableStateOf<Long?>(null) }
    var splitTabId by remember { mutableStateOf<Long?>(null) }
    var sidebarCollapsed by remember { mutableStateOf(false) }
    var lastTerminalGrid by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var editingHost by remember { mutableStateOf<HostEntity?>(null) }
    var showHostEditor by remember { mutableStateOf(false) }
    var showTailnetPeers by remember { mutableStateOf(false) }
    var showKnownHosts by remember { mutableStateOf(false) }
    var defaultResilientSession by remember {
        mutableStateOf(container.keyValueStore.getBoolean("host.defaultResilientSession", true))
    }
    LaunchedEffect(Unit) {
        if (!container.keyValueStore.getBoolean("migration.resilientSessionDefaultApplied", false)) {
            withContext(Dispatchers.IO) {
                val existingHosts = container.hostDao.observeAll().first()
                existingHosts.filter { !it.resilientSession }.forEach { host ->
                    container.hostDao.update(host.copy(resilientSession = true))
                }
            }
            container.keyValueStore.putBoolean("migration.resilientSessionDefaultApplied", true)
        }
    }
    var hostToDelete by remember { mutableStateOf<HostEntity?>(null) }
    var hostSearch by remember { mutableStateOf("") }
    val groups by container.groupDao.observeAll().collectAsState(initial = emptyList())
    var scriptsHost by remember { mutableStateOf<HostEntity?>(null) }
    var scriptsInitialId by remember { mutableStateOf<Long?>(null) }
    var editingScript by remember { mutableStateOf<io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity?>(null) }
    var templateForNewScript by remember { mutableStateOf<io.github.lordofpolls.shellwave.feature.scripts.ScriptTemplate?>(null) }
    var showScriptEditor by remember { mutableStateOf(false) }
    var hostPickerForScript by remember { mutableStateOf<io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity?>(null) }
    var quickConnectSavedOffer by remember {
        mutableStateOf<Pair<io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget, List<HostEntity>>?>(null)
    }
    var pendingQuickConnect by remember {
        mutableStateOf<io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget?>(null)
    }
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
    var exactSchemeColours by remember {
        mutableStateOf(AppearancePreferences.getExactSchemeColours(container.keyValueStore))
    }
    var themeAccentArgb by remember { mutableStateOf(0xFFA3E635.toInt()) }
    fun resolvedColorScheme(): ColorSchemeEntity =
        SchemeHarmonizer.resolve(colorScheme, themeAccentArgb, exactSchemeColours)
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
    var hasCustomKeyBarLayout by remember { mutableStateOf(false) }
    var defaultKeyBarDeck by remember {
        mutableStateOf(SessionLayoutPreferences.getDefaultKeyBarDeck(container.keyValueStore))
    }
    LaunchedEffect(Unit) {
        val layout = container.keyBarLayoutDao.getAll().firstOrNull()
        if (layout != null) {
            quickBarKeys = decodeQuickBarKeys(layout.keysJson)
            quickBarRowCount = quickBarRows(layout.rows)
            hasCustomKeyBarLayout = true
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
        val effective = resolvedColorScheme()
        io.github.lordofpolls.shellwave.terminal.applyColorSchemeAsDefault(effective)
        tabs.forEach { tab ->
            tab.session.emulator?.let { emu ->
                io.github.lordofpolls.shellwave.terminal.applyColorSchemeLive(effective, emu.mColors)
                tab.session.requestRedraw()
            }
        }
    }
    LaunchedEffect(exactSchemeColours, themeAccentArgb) {
        applyTerminalAppearance()
    }

    // Shell + theme state. Read once: SharedPreferences-style reads re-parse prefs.json.
    var destination by remember { mutableStateOf(DesktopDestination.HOSTS) }
    var themeMode by remember { mutableStateOf(AppearancePreferences.getThemeMode(container.keyValueStore)) }
    var colourTheme by remember { mutableStateOf(AppearancePreferences.getColourTheme(container.keyValueStore)) }
    var integratedHeaderBar by remember {
        mutableStateOf(container.keyValueStore.getBoolean("window.integratedHeaderBar", true))
    }
    var uiScaleOption by remember {
        mutableStateOf(container.keyValueStore.getString("window.uiScale", "AUTO") ?: "AUTO")
    }
    var vaultUseSystemKeyring by remember {
        mutableStateOf(container.keyValueStore.getBoolean("vault.useSystemKeyring", true))
    }
    var vaultPromptOnStartup by remember {
        mutableStateOf(container.keyValueStore.getBoolean("vault.promptOnStartup", false))
    }
    val systemDark by container.systemAppearance.isSystemDark.collectAsState()
    val systemAccentArgb by container.systemAppearance.systemAccentColorArgb.collectAsState()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val initialSidebarWidthDp = remember {
        val stored = container.keyValueStore.getInt("sidebar.widthDp", -1)
        if (stored <= 0 || stored == 300) DesktopDims.sidebarDefault.value.toInt() else stored
    }
    var notificationsVersion by remember { mutableStateOf(0) }
    var voiceConfigVersion by remember { mutableStateOf(0) }
    var aiSettingsVersion by remember { mutableStateOf(0) }
    val lastUserActivityAtMs = remember { java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis()) }
    fun recordUserActivity() {
        lastUserActivityAtMs.set(System.currentTimeMillis())
        masterKey.recordUserActivity()
    }
    LaunchedEffect(selectedTabId) {
        tabs.firstOrNull { it.id == selectedTabId }?.session?.clearAttention()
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
    val textBackend = remember(container, aiKeyStore) {
        OpenAiCompatibleTextBackend(
            configProvider = {
                val store = container.keyValueStore
                AiProviderConfig(
                    providerType = runCatching {
                        AiProviderType.valueOf(store.getString("ai.providerType", "DISABLED") ?: "DISABLED")
                    }.getOrDefault(AiProviderType.DISABLED),
                    baseUrl = store.getString("ai.baseUrl", "") ?: "",
                    modelId = store.getString("ai.modelId", "") ?: "",
                    promptRefinementEnabled = store.getBoolean("ai.promptRefinementEnabled", false),
                    autoSessionDigestEnabled = store.getBoolean("ai.autoSessionDigestEnabled", false),
                    remoteDigestConfirmed = store.getBoolean("ai.remoteDigestConfirmed", false),
                )
            },
            apiKeyProvider = { aiKeyStore.load() },
        )
    }
    val voiceKeyStore = remember(masterKey) {
        VoiceSttApiKeyStore(
            masterKey = masterKey,
            sealedFile = dataDir.resolve(VoiceSttApiKeyStore.SEALED_FILE_NAME),
        )
    }
    val ntfyTokenStore = remember(masterKey) {
        NtfyTokenStore(
            masterKey = masterKey,
            sealedFile = dataDir.resolve(NtfyTokenStore.SEALED_FILE_NAME),
        )
    }
    val ntfyClient = remember(container, ntfyTokenStore) {
        DesktopNtfyClient(
            configProvider = { DesktopNotificationPreferences.loadNtfyConfig(container.keyValueStore) },
            tokenProvider = { ntfyTokenStore.load() },
        )
    }
    val audioRecorder = remember { DesktopAudioRecorder() }
    val sttBackend = remember(container, voiceKeyStore, aiKeyStore) {
        DesktopSpeechToTextBackend(
            configProvider = { VoiceSttPreferences.load(container.keyValueStore) },
            apiKeyProvider = { voiceKeyStore.load() ?: aiKeyStore.load() },
        )
    }
    DisposableEffect(audioRecorder) {
        onDispose { audioRecorder.cancel() }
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
    val vaultLocked = vaultCapabilities.requiresSetup ||
        (vaultCapabilities.mode == io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode.PASSPHRASE &&
            !vaultCapabilities.isUnlocked)
    var showVaultUnlockDialog by remember { mutableStateOf(false) }
    var pendingVaultAction by remember { mutableStateOf<PendingVaultAction?>(null) }
    var keyringAvailable by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(vaultCapabilities.mode) {
        keyringAvailable = withContext(Dispatchers.IO) { masterKey.isSystemKeyringAvailable() }
    }
    LaunchedEffect(Unit) {
        val needsUnlock = vaultCapabilities.requiresSetup ||
            (vaultCapabilities.mode == io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode.PASSPHRASE &&
                !vaultCapabilities.isUnlocked)
        if (vaultPromptOnStartup && needsUnlock) {
            showVaultUnlockDialog = true
        }
    }
    suspend fun migrateVaultToSystemKeyring() {
        val existingCreds = withContext(Dispatchers.IO) {
            container.credentialDao.observeAll().first().filter { credentialResolver.hasSealedSecret(it) }
        }
        val unsealedCreds = mutableListOf<Triple<CredentialEntity, ByteArray, ByteArray?>>()
        val plainAiKey = withContext(Dispatchers.IO) { aiKeyStore.load() }
        val plainVoiceKey = withContext(Dispatchers.IO) { voiceKeyStore.load() }
        val plainNtfyToken = withContext(Dispatchers.IO) { ntfyTokenStore.load() }
        try {
            withContext(Dispatchers.IO) {
                for (cred in existingCreds) {
                    if (cred.type != CredentialType.PASSWORD.name && cred.type != CredentialType.PRIVATE_KEY.name) continue
                    val secret = masterKey.unseal(
                        cred.keystoreAlias ?: continue,
                        io.github.lordofpolls.shellwave.core.crypto.SealedBox(cred.secretIv ?: continue, cred.secretCiphertext ?: continue),
                    )
                    val pass = if (cred.passphraseIv != null && cred.passphraseCiphertext != null) {
                        masterKey.unseal(
                            cred.keystoreAlias!!,
                            io.github.lordofpolls.shellwave.core.crypto.SealedBox(cred.passphraseIv!!, cred.passphraseCiphertext!!),
                        )
                    } else {
                        null
                    }
                    unsealedCreds += Triple(cred, secret, pass)
                }
            }
            val switched = withContext(Dispatchers.IO) { masterKey.switchToSystemKeyring() }
            if (switched) {
                withContext(Dispatchers.IO) {
                    for ((cred, secret, pass) in unsealedCreds) {
                        credentialResolver.sealIntoExisting(cred, secret, pass)
                    }
                }
                if (!plainAiKey.isNullOrBlank()) aiKeyStore.save(plainAiKey)
                if (!plainVoiceKey.isNullOrBlank()) voiceKeyStore.save(plainVoiceKey)
                if (!plainNtfyToken.isNullOrBlank()) ntfyTokenStore.save(plainNtfyToken)
            }
        } finally {
            unsealedCreds.forEach { (_, secret, pass) ->
                secret.fill(0)
                pass?.fill(0)
            }
        }
    }
    fun handleToggleSystemKeyring(enabled: Boolean) {
        vaultUseSystemKeyring = enabled
        container.keyValueStore.putBoolean("vault.useSystemKeyring", enabled)
        if (!enabled) {
            if (pendingVaultAction is PendingVaultAction.MigrateKeyring) {
                pendingVaultAction = null
            }
            masterKey.reevaluateUnlockMode()
            return
        }
        scope.launch {
            val available = withContext(Dispatchers.IO) { masterKey.isSystemKeyringAvailable() }
            keyringAvailable = available
            if (!available) return@launch
            if (masterKey.capabilities.value.mode == io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode.PORTAL_AUTO_UNLOCK) {
                return@launch
            }
            if (masterKey.capabilities.value.isUnlocked) {
                runCatching { migrateVaultToSystemKeyring() }
                    .onFailure {
                        unlockError = "Migration failed: ${it.message}"
                        showVaultUnlockDialog = true
                    }
                return@launch
            }
            val sealedCount = withContext(Dispatchers.IO) {
                container.credentialDao.observeAll().first().count {
                    (it.type == CredentialType.PASSWORD.name || it.type == CredentialType.PRIVATE_KEY.name) &&
                        credentialResolver.hasSealedSecret(it)
                }
            }
            val hasSealedFiles = dataDir.resolve("ai_api_key.sealed").exists() ||
                dataDir.resolve(VoiceSttApiKeyStore.SEALED_FILE_NAME).exists()
            if (sealedCount == 0 && !hasSealedFiles) {
                withContext(Dispatchers.IO) { masterKey.switchToSystemKeyring() }
            } else {
                pendingVaultAction = PendingVaultAction.MigrateKeyring
                unlockError = null
                showVaultUnlockDialog = true
            }
        }
    }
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

    fun hostTailscaleConfig(hostId: Long): HostTailscaleConfig {
        val store = container.keyValueStore
        val stored = TailscalePreferences.getHostConfig(store, hostId)
        if (stored.useTailscale || stored.useTailscaleSsh) return stored
        return if (store.getBoolean("host.$hostId.useTailscale", false)) {
            HostTailscaleConfig(useTailscale = true, useTailscaleSsh = false)
        } else {
            stored
        }
    }

    suspend fun sealOrPromptVault(
        itemLabel: String,
        onSaved: () -> Unit = {},
        sealAction: suspend () -> Unit,
    ) {
        if (!masterKey.capabilities.value.isUnlocked) {
            pendingVaultAction = PendingVaultAction.SaveSecret(itemLabel) {
                sealAction()
                onSaved()
            }
            unlockError = null
            showVaultUnlockDialog = true
            throw io.github.lordofpolls.shellwave.desktop.ui.VaultActionDeferredException(itemLabel)
        }
        sealAction()
        onSaved()
    }

    /** Shared add/edit save path (T024): seals changed secrets, keeps unchanged ones. */
    suspend fun saveHostDraft(
        draft: io.github.lordofpolls.shellwave.feature.host.SharedHostDraft,
        existing: HostEntity?,
    ) {
        val keylessTailscale = draft.useTailscale && draft.useTailscaleSsh
        val groupId = resolveGroupId(draft.groupName)
        val credentialId: Long = withContext(Dispatchers.IO) {
            if (keylessTailscale) {
                val reusable = existing?.let { container.credentialDao.getById(it.credentialId) }
                    ?.takeIf {
                        it.type == CredentialType.KEYBOARD_INTERACTIVE.name &&
                            !credentialResolver.hasSealedSecret(it)
                    }
                reusable?.id ?: container.credentialDao.insert(
                    CredentialEntity(
                        type = CredentialType.KEYBOARD_INTERACTIVE.name,
                        label = draft.hostname,
                        keystoreAlias = null,
                        secretIv = null,
                        secretCiphertext = null,
                        passphraseIv = null,
                        passphraseCiphertext = null,
                        publicKeyText = null,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            } else {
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
                        CredentialEntity(
                            type = draft.authType.name, label = draft.hostname,
                            keystoreAlias = null, secretIv = null, secretCiphertext = null,
                            passphraseIv = null, passphraseCiphertext = null,
                            publicKeyText = null, createdAt = System.currentTimeMillis(),
                        ),
                    )
                }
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
                        resilientSession = draft.resilientSession,
                        tmuxSessionName = if (draft.resilientSession) normalizeTmuxSessionName(draft.tmuxSessionName) else null,
                        color = draft.color,
                        macAddress = draft.macAddress.trim().ifBlank { null },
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
                        resilientSession = draft.resilientSession,
                        tmuxSessionName = if (draft.resilientSession) {
                            normalizeTmuxSessionName(draft.tmuxSessionName)
                        } else {
                            existing.tmuxSessionName?.let(::normalizeTmuxSessionName)
                        },
                        color = draft.color,
                        macAddress = draft.macAddress.trim().ifBlank { null },
                    )
                )
                existing.id
            }
        }
        HostStartupPreferences.save(
            container.keyValueStore,
            hostId,
            HostStartupConfig(
                startupDirectory = draft.startupDirectory.trim().ifBlank { null },
                autoLaunchPreset = draft.autoLaunchPreset,
                customCommand = draft.customAutoLaunchCommand.trim().ifBlank { null },
            ),
        )
        if (!keylessTailscale && draft.authType == CredentialType.PRIVATE_KEY && draft.keyPath.isNotBlank()) {
            container.keyValueStore.putString("host.$hostId.keyPath", draft.keyPath)
        }
        TailscalePreferences.saveHostConfig(
            container.keyValueStore,
            hostId,
            HostTailscaleConfig(
                useTailscale = draft.useTailscale,
                useTailscaleSsh = keylessTailscale,
            ),
        )
        container.keyValueStore.remove("host.$hostId.useTailscale")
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
                        resilientSession = defaultResilientSession,
                    )
                )
            }
        }
    }

    fun openSession(
        label: String,
        hostname: String,
        port: Int,
        username: String,
        auth: AuthMethod,
        useTailscale: Boolean,
        hostId: Long = 0L,
        resilientSession: Boolean = defaultResilientSession,
        startupDirectory: String? = null,
        autoLaunchCommand: String? = null,
        tmuxSessionName: String? = null,
        autoStartForwards: Boolean = true,
    ) {
        val tabId = System.nanoTime()
        val pinnedTmuxSessionName = if (resilientSession) normalizeTmuxSessionName(tmuxSessionName) else null
        val session = DesktopSshSession(
            label = label,
            knownHostsFile = dataDir.resolve("known_hosts"),
            gate = gate,
            socketFactoryProvider = DesktopSshSession.socketFactoryProviderFor(useTailscale) {
                tailscaleBackend.socketFactory()
            },
            notifier = container.platformNotifier,
            notificationSessionId = tabId,
            notificationHostId = hostId.takeIf { it > 0L },
            colorScheme = resolvedColorScheme(),
            cursorStyle = TerminalCursorStyle.fromStored(terminalProfile.cursorStyle),
            cursorBlink = terminalProfile.cursorBlink,
            transcriptRows = terminalProfile.scrollbackLines,
            bellMode = BellPreferences.get(container.keyValueStore),
            bellModeProvider = { BellPreferences.get(container.keyValueStore) },
            commandNotificationsEnabled = {
                NotificationPreferences.isCommandNotifyEnabled(container.keyValueStore)
            },
            notificationFilterProvider = {
                NotificationPreferences.getNotificationFilter(container.keyValueStore)
            },
            idleDelayProvider = {
                NotificationPreferences.getIdleDelay(container.keyValueStore)
            },
            onRichNotification = { title, body, isResponseNeeded, isError ->
                val activeTab = currentTabs.firstOrNull { it.id == tabId }
                val notifyTitle = if (activeTab != null) {
                    formatCompactSessionLabel(title, activeTab.tmuxSessionName, activeTab.resilientSession)
                } else {
                    formatCompactSessionLabel(title, pinnedTmuxSessionName, resilientSession)
                }
                val store = container.keyValueStore
                val windowFocused = awtWindowRef.value?.isFocused == true
                val notifyWhenFocused = NotificationPreferences.isNotifyOnActiveTab(store)
                val criticalUrgency = DesktopNotificationPreferences.isCriticalUrgencyEnabled(store)
                val playSound = DesktopNotificationPreferences.isDesktopSoundEnabled(store)
                desktopNotifier.notifyDesktopRich(
                    title = notifyTitle,
                    body = body,
                    urgent = (isResponseNeeded || isError) && criticalUrgency,
                    bypassFocusCheck = notifyWhenFocused,
                    playSound = playSound,
                )
                val ntfyCfg = DesktopNotificationPreferences.loadNtfyConfig(store)
                if (ntfyCfg.enabled && ntfyCfg.validationError() == null) {
                    val idleMs = System.currentTimeMillis() - lastUserActivityAtMs.get()
                    val shouldPush = when (ntfyCfg.deliveryRule) {
                        NtfyDeliveryRule.ALWAYS -> true
                        NtfyDeliveryRule.WHEN_UNFOCUSED -> !windowFocused
                        NtfyDeliveryRule.WHEN_IDLE -> !windowFocused || idleMs >= ntfyCfg.idleThresholdMinutes * 60_000L
                    }
                    if (shouldPush) {
                        scope.launch {
                            ntfyClient.send(
                                title = notifyTitle,
                                body = body,
                                isUrgent = isResponseNeeded,
                                isError = isError,
                            )
                        }
                    }
                }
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
            id = tabId,
            label = label,
            session = session,
            hostId = hostId,
            forwardManager = forwardManager,
            hostname = hostname,
            port = port,
            username = username,
            auth = auth,
            useTailscale = useTailscale,
            resilientSession = resilientSession,
            tmuxSessionName = pinnedTmuxSessionName,
        )
        tabs = tabs + tab
        selectedTabId = tab.id
        if (destination == DesktopDestination.HOSTS) {
            sidebarCollapsed = true
        }
        session.connect(
            hostname = hostname,
            port = port,
            username = username,
            auth = auth,
            cols = lastTerminalGrid?.first ?: 80,
            rows = lastTerminalGrid?.second ?: 24,
            resilientSession = resilientSession,
            startupDirectory = startupDirectory,
            autoLaunchCommand = autoLaunchCommand,
            tmuxSessionName = pinnedTmuxSessionName,
        )
        if (hostId > 0L) {
            scope.launch {
                withContext(Dispatchers.IO) { container.hostDao.touchLastConnected(hostId, System.currentTimeMillis()) }
            }
            // Auto-start this host's flagged forwards once connected (T044).
            if (autoStartForwards) {
                scope.launch {
                    var autoStarted = false
                    session.status.collect { st ->
                        if (!autoStarted && st is DesktopSshSession.Status.Connected) {
                            autoStarted = true
                            val forwards = withContext(Dispatchers.IO) {
                                container.portForwardDao.getForHost(hostId)
                            }
                            forwards.filter { it.autoStart }.forEach { forwardManager.start(it) }
                        }
                    }
                }
            }
        }
    }

    fun openAdHocTmuxTab(sourceTab: DesktopTab, targetTmuxSession: String) {
        openSession(
            label = sourceTab.label,
            hostname = sourceTab.hostname,
            port = sourceTab.port,
            username = sourceTab.username,
            auth = sourceTab.auth,
            useTailscale = sourceTab.useTailscale,
            hostId = sourceTab.hostId,
            resilientSession = true,
            startupDirectory = null,
            autoLaunchCommand = null,
            tmuxSessionName = normalizeTmuxSessionName(targetTmuxSession),
            autoStartForwards = false,
        )
    }

    fun duplicateSavedHost(host: HostEntity) {
        scope.launch {
            val newHostId = withContext(Dispatchers.IO) {
                duplicateHost(
                    host = host,
                    hostDao = container.hostDao,
                    terminalProfileDao = container.terminalProfileDao,
                    colorSchemeDao = container.colorSchemeDao,
                    portForwardDao = container.portForwardDao,
                    existingHosts = hosts,
                )
            }
            HostStartupPreferences.copy(container.keyValueStore, host.id, newHostId)
            TailscalePreferences.copyHostConfig(container.keyValueStore, host.id, newHostId)
            val duplicated = withContext(Dispatchers.IO) { container.hostDao.getById(newHostId) }
            if (duplicated != null) {
                editingHost = duplicated
                showHostEditor = true
            }
        }
    }

    fun connect(host: HostEntity, auth: AuthMethod) {
        val label = host.label ?: "${host.hostname}:${host.port}"
        val hostTs = hostTailscaleConfig(host.id)
        val startup = HostStartupPreferences.get(container.keyValueStore, host.id)
        val useTailscale = hostTs.useTailscale ||
            auth is AuthMethod.TailscaleSsh ||
            (tailscaleStatus.isRunning && TailscalePreferences.looksLikeTailscaleHost(host.hostname))
        openSession(
            label = label,
            hostname = host.hostname,
            port = host.port,
            username = host.username,
            auth = auth,
            useTailscale = useTailscale,
            hostId = host.id,
            resilientSession = host.resilientSession,
            startupDirectory = startup.startupDirectory,
            autoLaunchCommand = startup.resolvedLaunchCommand,
            tmuxSessionName = host.tmuxSessionName,
        )
    }

    fun connectHost(host: HostEntity, forceNewTab: Boolean = false) {
        if (!forceNewTab && host.resilientSession) {
            val existingTab = tabs.firstOrNull { tab ->
                matchesSavedHostSession(host, tab.hostId, tab.resilientSession, tab.tmuxSessionName)
            }
            if (existingTab != null) {
                selectedTabId = existingTab.id
                if (destination == DesktopDestination.HOSTS) {
                    sidebarCollapsed = true
                }
                return
            }
        }
        val hostTs = hostTailscaleConfig(host.id)
        if (hostTs.useTailscale && hostTs.useTailscaleSsh) {
            connect(host, AuthMethod.TailscaleSsh)
            return
        }
        scope.launch {
            val credential = withContext(Dispatchers.IO) { container.credentialDao.getById(host.credentialId) }
            if (credential == null) return@launch

            // Sealed rows (everything saved since T034): unseal through the vault. A locked
            // vault surfaces the unlock dialog instead of a half-opened tab.
            if (credentialResolver.hasSealedSecret(credential)) {
                val auth = runCatching {
                    withContext(Dispatchers.IO) { credentialResolver.resolveAuthMethod(credential) }
                }.getOrElse {
                    unlockError = null
                    if (!masterKey.capabilities.value.isUnlocked) {
                        pendingVaultAction = PendingVaultAction.ConnectHost(host)
                    }
                    showVaultUnlockDialog = true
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
        if (TailscalePreferences.isEnabled(store) &&
            TailscalePreferences.isAutoStartEnabled(store) &&
            !tailscaleBackend.status.value.isActive
        ) {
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

    key(integratedHeaderBar) {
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
            undecorated = integratedHeaderBar,
        ) {
            LaunchedEffect(darkTheme, integratedHeaderBar, awtWindowRef.value) {
                if (!integratedHeaderBar && awtWindowRef.value != null) {
                    applyGtkTitlebarTheme(darkTheme)
                }
            }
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
        val stripTabs = tabs.map {
            StripTab(
                id = it.id,
                label = formatCompactSessionLabel(it.label, it.tmuxSessionName, it.resilientSession),
                session = it.session,
                tmuxBadge = if (it.resilientSession) customTmuxSessionName(it.tmuxSessionName) else null,
            )
        }
        val sessionsByHost = hosts.mapNotNull { host ->
            val match = tabs.firstOrNull { tab ->
                matchesSavedHostSession(host, tab.hostId, tab.resilientSession, tab.tmuxSessionName)
            }
            match?.let { host.id to it.session }
        }.toMap()

        val isMaximized = windowState.placement == WindowPlacement.Maximized
        val toggleMaximize: () -> Unit = {
            windowState.placement = if (windowState.placement == WindowPlacement.Maximized) {
                WindowPlacement.Floating
            } else {
                WindowPlacement.Maximized
            }
        }
        val requestClose: () -> Unit = {
            if (tabs.any { it.session.status.value is DesktopSshSession.Status.Connected }) {
                confirmClose = true
            } else {
                exitApplication()
            }
        }

        ShellSurgeDesktopTheme(
            darkTheme = darkTheme,
            colourTheme = colourTheme,
            systemAccentColorArgb = systemAccentArgb,
        ) {
            val activeAccentArgb = MaterialTheme.colorScheme.primary.toArgb()
            SideEffect {
                if (themeAccentArgb != activeAccentArgb) {
                    themeAccentArgb = activeAccentArgb
                }
            }
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().then(
                    if (integratedHeaderBar && !isMaximized) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    } else {
                        Modifier
                    },
                ),
            ) {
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
                showRailDrawerToggle = !integratedHeaderBar,
                topHeaderBar = if (integratedHeaderBar) {
                    { headerSidebarWidth, headerCollapsed ->
                        DesktopWindowHeaderWrapper(onToggleMaximize = toggleMaximize) {
                            DesktopIntegratedHeaderBar(
                                sidebarWidth = headerSidebarWidth,
                                sidebarCollapsed = headerCollapsed,
                                onToggleSidebar = { sidebarCollapsed = !sidebarCollapsed },
                                sidebarHeader = {
                                    when (destination) {
                                        DesktopDestination.HOSTS -> {
                                            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                                                Wordmark()
                                            }
                                            IconAction(
                                                Icons.Outlined.Hub,
                                                if (tailscaleStatus.isRunning) "Tailnet Devices (connected)" else "Tailnet Devices",
                                                { showTailnetPeers = true },
                                                tint = if (tailscaleStatus.isRunning) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                                size = 30.dp,
                                            )
                                            IconAction(
                                                Icons.Outlined.FileOpen,
                                                "Import from ~/.ssh/config",
                                                { scope.launch { runCatching { importSshConfig() } } },
                                                size = 30.dp,
                                            )
                                            IconAction(
                                                Icons.Outlined.Add,
                                                "Add host (Ctrl+Shift+T)",
                                                { editingHost = null; showHostEditor = true },
                                                size = 30.dp,
                                            )
                                        }
                                        DesktopDestination.SESSIONS -> PaneTitle("Sessions")
                                        DesktopDestination.SCRIPTS -> PaneTitle("Scripts")
                                        DesktopDestination.KEYS -> PaneTitle("Keys")
                                        DesktopDestination.SETTINGS -> PaneTitle("Settings")
                                    }
                                },
                                contentHeader = {
                                    if (tabs.isNotEmpty()) {
                                        DesktopTabStrip(
                                            tabs = stripTabs,
                                            selectedId = selectedTabId,
                                            splitId = splitTabId,
                                            onSelect = { selectedTabId = it },
                                            onToggleSplit = { id -> splitTabId = if (splitTabId == id) null else id },
                                            onClose = ::closeTab,
                                            onNewTab = { editingHost = null; showHostEditor = true },
                                            showBottomDivider = false,
                                            transparentContainer = true,
                                        )
                                    }
                                },
                                isMaximized = isMaximized,
                                onMinimize = { windowState.isMinimized = true },
                                onToggleMaximize = toggleMaximize,
                                onClose = requestClose,
                            )
                        }
                    }
                } else {
                    null
                },
                sidebar = {
                    when (destination) {
                        DesktopDestination.HOSTS -> HostsPane(
                            hosts = hosts,
                            groups = groups,
                            sessionsByHost = sessionsByHost,
                            searchQuery = hostSearch,
                            onSearchChange = { hostSearch = it },
                            onConnect = { connectHost(it) },
                            onDuplicate = ::duplicateSavedHost,
                            onOpenNewTab = { connectHost(it, forceNewTab = true) },
                            onEdit = { host ->
                                editingHost = host
                                showHostEditor = true
                            },
                            onDeleteRequest = { hostToDelete = it },
                            onScripts = { scriptsHost = it },
                            onTunnels = { tunnelsHost = it },
                            onAddHost = { editingHost = null; showHostEditor = true },
                            onImportSshConfig = { scope.launch { runCatching { importSshConfig() } } },
                            tailscaleConnected = tailscaleStatus.isRunning,
                            onOpenTailnetPeers = { showTailnetPeers = true },
                            showHeader = !integratedHeaderBar,
                            onQuickConnect = { target ->
                                val matches = io.github.lordofpolls.shellwave.feature.home.savedHostsMatching(target, hosts)
                                if (matches.isNotEmpty()) {
                                    quickConnectSavedOffer = target to matches
                                } else {
                                    pendingQuickConnect = target
                                }
                            },
                        )
                        DesktopDestination.SESSIONS -> SessionsPane(
                            tabs = stripTabs,
                            selectedId = selectedTabId,
                            onSelect = { selectedTabId = it },
                            onClose = ::closeTab,
                            showHeader = !integratedHeaderBar,
                        )
                        DesktopDestination.SCRIPTS -> ScriptsPane(
                            scripts = allScripts,
                            hosts = hosts,
                            onOpenForHost = {
                                scriptsInitialId = null
                                scriptsHost = it
                            },
                            showHeader = !integratedHeaderBar,
                            onAddScript = {
                                editingScript = null
                                templateForNewScript = null
                                showScriptEditor = true
                            },
                            onAddFromTemplate = { template ->
                                editingScript = null
                                templateForNewScript = template
                                showScriptEditor = true
                            },
                            onRunScript = { script ->
                                val activeTab = tabs.firstOrNull { it.id == selectedTabId }
                                val isSendToSession = script.mode == io.github.lordofpolls.shellwave.feature.scripts.ScriptMode.SEND_TO_CURRENT.name
                                val hasParams = io.github.lordofpolls.shellwave.feature.scripts.decodeParams(script.paramsJson).isNotEmpty()
                                if (isSendToSession && activeTab != null &&
                                    activeTab.session.status.value is DesktopSshSession.Status.Connected &&
                                    !hasParams
                                ) {
                                    activeTab.session.writeInput((script.snippet + "\n").toByteArray(Charsets.UTF_8))
                                } else {
                                    val target = script.targetHostId?.let { id -> hosts.firstOrNull { it.id == id } }
                                    when {
                                        target != null -> {
                                            scriptsInitialId = script.id
                                            scriptsHost = target
                                        }
                                        hosts.size == 1 -> {
                                            scriptsInitialId = script.id
                                            scriptsHost = hosts.first()
                                        }
                                        hosts.isNotEmpty() -> {
                                            hostPickerForScript = script
                                        }
                                    }
                                }
                            },
                            onEditScript = { script ->
                                editingScript = script
                                templateForNewScript = null
                                showScriptEditor = true
                            },
                            onDeleteScript = { script ->
                                scope.launch(Dispatchers.IO) { container.scriptDao.delete(script) }
                            },
                        )
                        DesktopDestination.KEYS -> KeysPane(
                            credentials = credentials,
                            showHeader = !integratedHeaderBar,
                        )
                        DesktopDestination.SETTINGS -> {
                            @Suppress("UNUSED_EXPRESSION")
                            notificationsVersion
                            @Suppress("UNUSED_EXPRESSION")
                            voiceConfigVersion
                            @Suppress("UNUSED_EXPRESSION")
                            aiSettingsVersion
                            val enabledAgentCount = AgentCliPreferences.getEnabledAgents(container.keyValueStore).size
                            val savedAiModel = container.keyValueStore.getString("ai.modelId", "").orEmpty().trim()
                            val aiSummaryText = when (container.keyValueStore.getString("ai.providerType", "DISABLED")) {
                                AiProviderType.OPENROUTER.name -> when {
                                    !aiKeyStore.exists() -> "OpenRouter · needs key"
                                    savedAiModel.isNotEmpty() -> "OpenRouter · $savedAiModel"
                                    else -> "OpenRouter"
                                }
                                AiProviderType.CUSTOM_OPENAI_COMPATIBLE.name ->
                                    if (savedAiModel.isNotEmpty()) "Custom / local · $savedAiModel" else "Custom / local"
                                else -> "Disabled"
                            }
                            val voiceMode = VoiceSttPreferences.load(container.keyValueStore).mode
                            val voiceTag = when (voiceMode) {
                                io.github.lordofpolls.shellwave.core.voice.VoiceSttMode.LOCAL_WHISPER_CLI -> "Whisper"
                                io.github.lordofpolls.shellwave.core.voice.VoiceSttMode.OPENAI_COMPATIBLE -> "STT"
                                io.github.lordofpolls.shellwave.core.voice.VoiceSttMode.DISABLED -> null
                            }
                            val terminalSummaryText = listOfNotNull(
                                colorScheme.name,
                                "%.0f sp".format(terminalProfile.fontSizeSp),
                                voiceTag,
                            ).joinToString(" · ")
                            val notifyAlertsOn = NotificationPreferences.isCommandNotifyEnabled(container.keyValueStore)
                            val bellLabel = when (BellPreferences.get(container.keyValueStore)) {
                                BellMode.SILENT -> "Silent"
                                BellMode.VIBRATE -> "Flash"
                                BellMode.NOTIFY -> "Notify"
                            }
                            val ntfyCfg = DesktopNotificationPreferences.loadNtfyConfig(container.keyValueStore)
                            val notificationsSummaryText = buildString {
                                append(if (notifyAlertsOn) "Alerts on" else "Alerts off")
                                append(" · Bell: ")
                                append(bellLabel)
                                if (ntfyCfg.enabled && ntfyCfg.topic.isNotBlank()) {
                                    append(" · ntfy")
                                }
                            }
                            val notificationsBadgeText = if (ntfyCfg.enabled && ntfyCfg.validationError() == null) "ntfy" else null
                            val tailnetBadgeText = when {
                                tailscaleStatus.isRunning -> "Connected"
                                tailscaleStatus.needsLogin -> "Sign in"
                                tailscaleStatus.isActive -> tailscaleStatus.state
                                else -> "Stopped"
                            }
                            val tailnetSummaryText = if (tailscaleStatus.isRunning) {
                                listOfNotNull(
                                    tailscaleStatus.selfIp?.takeIf { it.isNotBlank() },
                                    tailscaleStatus.tailnetName?.takeIf { it.isNotBlank() },
                                ).joinToString(" · ").ifBlank { "Userspace tsnet" }
                            } else {
                                "Userspace tsnet"
                            }
                            SettingsPane(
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
                                systemAccentColorArgb = systemAccentArgb,
                                vaultUnlocked = vaultCapabilities.isUnlocked,
                                vaultIdleMinutes = container.keyValueStore.getInt(
                                    "vaultIdleLockMinutes", DesktopMasterKeyProvider.DEFAULT_IDLE_LOCK_MINUTES,
                                ),
                                onLockVault = { masterKey.lock() },
                                onVaultIdleMinutesChange = { minutes ->
                                    container.keyValueStore.putInt("vaultIdleLockMinutes", minutes)
                                },
                                tailnetSummary = tailnetSummaryText,
                                tailnetBadge = tailnetBadgeText,
                                tailnetBadgeOk = tailscaleStatus.isRunning,
                                terminalSummary = terminalSummaryText,
                                notificationsSummary = notificationsSummaryText,
                                notificationsBadge = notificationsBadgeText,
                                notificationsBadgeOk = notificationsBadgeText != null,
                                codingAgentsSummary = "$enabledAgentCount enabled · ${defaultKeyBarDeck.label} deck",
                                aiSummary = aiSummaryText,
                                tailnet = {
                                    TailscalePanel(
                                        backend = tailscaleBackend,
                                        linkOpener = container.platformLinkOpener,
                                        prefs = container.keyValueStore,
                                        onBrowsePeers = { showTailnetPeers = true },
                                        showHeader = false,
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
                                        exactSchemeColours = exactSchemeColours,
                                        onExactSchemeColoursChange = { enabled ->
                                            exactSchemeColours = enabled
                                            AppearancePreferences.setExactSchemeColours(container.keyValueStore, enabled)
                                            applyTerminalAppearance()
                                        },
                                        voiceSection = {
                                            VoiceSttSettingsSection(
                                                prefs = container.keyValueStore,
                                                onSaveApiKey = { key ->
                                                    sealOrPromptVault(
                                                        itemLabel = "voice API key",
                                                        onSaved = { voiceConfigVersion++ },
                                                    ) { voiceKeyStore.save(key) }
                                                },
                                                showHeader = true,
                                                modelsDir = dataDir.resolve("whisper"),
                                                installBinDir = File(System.getProperty("user.home", "."), ".local/bin"),
                                                clipboard = container.platformClipboard,
                                                audioRecorder = audioRecorder,
                                                sttBackend = sttBackend,
                                                onConfigSaved = { voiceConfigVersion++ },
                                            )
                                        },
                                    )
                                },
                                notifications = {
                                    DesktopNotificationsSettingsSection(
                                        prefs = container.keyValueStore,
                                        notifier = desktopNotifier,
                                        ntfyClient = ntfyClient,
                                        onSaveNtfyToken = { token ->
                                            sealOrPromptVault(
                                                itemLabel = "ntfy token",
                                                onSaved = { notificationsVersion++ },
                                            ) { ntfyTokenStore.save(token) }
                                        },
                                        onClearNtfyToken = { ntfyTokenStore.clear() },
                                        hasStoredNtfyToken = ntfyTokenStore.exists(),
                                        onChanged = { notificationsVersion++ },
                                    )
                                },
                                codingAgents = {
                                    CodingAgentsSettingsSection(
                                        prefs = container.keyValueStore,
                                        defaultDeck = defaultKeyBarDeck,
                                        onDefaultDeckChange = { deck ->
                                            defaultKeyBarDeck = deck
                                            SessionLayoutPreferences.setDefaultKeyBarDeck(container.keyValueStore, deck)
                                        },
                                        showHeader = false,
                                    )
                                },
                                ai = {
                                    AiSettingsPanel(
                                        prefs = container.keyValueStore,
                                        onSaveApiKey = { key ->
                                            sealOrPromptVault(
                                                itemLabel = "AI API key",
                                                onSaved = { aiSettingsVersion++ },
                                            ) { aiKeyStore.save(key) }
                                        },
                                        showHeader = false,
                                        hasStoredApiKey = aiKeyStore.exists(),
                                        onClearApiKey = { aiKeyStore.clear() },
                                        onOpenUrl = { url -> scope.launch { container.platformLinkOpener.openExternalUrl(url) } },
                                        onConnectOpenRouter = {
                                            io.github.lordofpolls.shellwave.core.ai.OpenRouterOAuthFlow.authenticate(
                                                openBrowser = { url -> container.platformLinkOpener.openExternalUrl(url) },
                                            )
                                        },
                                        onTestConnection = { cfg, candidateKey ->
                                            val key = candidateKey ?: withContext(Dispatchers.IO) { aiKeyStore.load() }
                                            io.github.lordofpolls.shellwave.core.ai.AiConnectionTester.testConnection(cfg, key)
                                        },
                                        vaultLocked = vaultLocked,
                                        onUnlockVault = {
                                            pendingVaultAction = null
                                            unlockError = null
                                            showVaultUnlockDialog = true
                                        },
                                        onChanged = { aiSettingsVersion++ },
                                    )
                                },
                                onExportConfig = { scope.launch { runCatching { exportConfig() } } },
                                onImportConfig = { scope.launch { runCatching { importConfig() } } },
                                onShowShortcuts = { showShortcuts = true },
                                onShowAbout = { showAbout = true },
                                showHeader = !integratedHeaderBar,
                                integratedHeaderBar = integratedHeaderBar,
                                onIntegratedHeaderBarChange = { enabled ->
                                    integratedHeaderBar = enabled
                                    container.keyValueStore.putBoolean("window.integratedHeaderBar", enabled)
                                },
                                uiScaleOption = uiScaleOption,
                                onUiScaleOptionChange = { option ->
                                    uiScaleOption = option
                                    container.keyValueStore.putString("window.uiScale", option)
                                },
                                vaultUseSystemKeyring = vaultUseSystemKeyring,
                                onVaultUseSystemKeyringChange = ::handleToggleSystemKeyring,
                                vaultUsingSystemKeyring = vaultCapabilities.mode == io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode.PORTAL_AUTO_UNLOCK,
                                vaultSystemKeyringAvailable = keyringAvailable,
                                vaultPromptOnStartup = vaultPromptOnStartup,
                                onVaultPromptOnStartupChange = { enabled ->
                                    vaultPromptOnStartup = enabled
                                    container.keyValueStore.putBoolean("vault.promptOnStartup", enabled)
                                },
                                onUnlockVault = {
                                    pendingVaultAction = null
                                    unlockError = null
                                    showVaultUnlockDialog = true
                                },
                                defaultResilientSession = defaultResilientSession,
                                onDefaultResilientSessionChange = { enabled ->
                                    defaultResilientSession = enabled
                                    container.keyValueStore.putBoolean("host.defaultResilientSession", enabled)
                                },
                                onOpenKnownHosts = { showKnownHosts = true },
                            )
                        }
                    }
                },
                content = {
                    Column(Modifier.fillMaxSize()) {
                        if (!integratedHeaderBar && tabs.isNotEmpty()) {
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
                                        hasCustomKeyBarLayout = hasCustomKeyBarLayout,
                                        defaultDeck = defaultKeyBarDeck,
                                        prefs = container.keyValueStore,
                                        textBackend = textBackend,
                                        audioRecorder = audioRecorder,
                                        sttBackend = sttBackend,
                                        fileTransfer = container.platformFileTransfer,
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
                                        onUserActivity = ::recordUserActivity,
                                        onEditRemoteFile = {
                                            editTabId = selected.id
                                            showEditPathPrompt = true
                                        },
                                        onBrowseFiles = { browseTabId = selected.id },
                                        tailscaleBackend = tailscaleBackend,
                                        selectionColor = colorScheme.selectionHighlightColor(),
                                        onOpenRemotePath = { path ->
                                            editTabId = selected.id
                                            scope.launch {
                                                val buffer = java.io.ByteArrayOutputStream()
                                                selected.session.downloadFile(
                                                    path,
                                                    io.github.lordofpolls.shellwave.platform.LocalSaveRef(
                                                        displayName = path.substringAfterLast('/').ifBlank { "file" },
                                                        opener = { buffer },
                                                    ),
                                                ).fold(
                                                    onSuccess = {
                                                        editRemotePath = path
                                                        editRemoteText = buffer.toString(Charsets.UTF_8.name())
                                                    },
                                                    onFailure = { editorError = "Download failed: ${it.message}" },
                                                )
                                            }
                                        },
                                        onOpenTmuxNewTab = { targetSession -> openAdHocTmuxTab(selected, targetSession) },
                                        onTmuxSessionSwitched = { switched ->
                                            val normalized = normalizeTmuxSessionName(switched)
                                            tabs = tabs.map { if (it.id == selected.id) it.copy(tmuxSessionName = normalized) else it }
                                        },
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
                                        hasCustomKeyBarLayout = hasCustomKeyBarLayout,
                                        defaultDeck = defaultKeyBarDeck,
                                        prefs = container.keyValueStore,
                                        textBackend = textBackend,
                                        audioRecorder = audioRecorder,
                                        sttBackend = sttBackend,
                                        fileTransfer = container.platformFileTransfer,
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
                                        onUserActivity = ::recordUserActivity,
                                        onEditRemoteFile = {
                                            editTabId = splitTab.id
                                            showEditPathPrompt = true
                                        },
                                        onBrowseFiles = { browseTabId = splitTab.id },
                                        tailscaleBackend = tailscaleBackend,
                                        selectionColor = colorScheme.selectionHighlightColor(),
                                        onGridMeasured = { grid -> lastTerminalGrid = grid },
                                        onOpenRemotePath = { path ->
                                            editTabId = splitTab.id
                                            scope.launch {
                                                val buffer = java.io.ByteArrayOutputStream()
                                                splitTab.session.downloadFile(
                                                    path,
                                                    io.github.lordofpolls.shellwave.platform.LocalSaveRef(
                                                        displayName = path.substringAfterLast('/').ifBlank { "file" },
                                                        opener = { buffer },
                                                    ),
                                                ).fold(
                                                    onSuccess = {
                                                        editRemotePath = path
                                                        editRemoteText = buffer.toString(Charsets.UTF_8.name())
                                                    },
                                                    onFailure = { editorError = "Download failed: ${it.message}" },
                                                )
                                            }
                                        },
                                        onOpenTmuxNewTab = { targetSession -> openAdHocTmuxTab(splitTab, targetSession) },
                                        onTmuxSessionSwitched = { switched ->
                                            val normalized = normalizeTmuxSessionName(switched)
                                            tabs = tabs.map { if (it.id == splitTab.id) it.copy(tmuxSessionName = normalized) else it }
                                        },
                                    )
                                }
                            }
                        } else {
                            DesktopTerminalView(
                                session = selected.session,
                                displayLabel = formatCompactSessionLabel(
                                    selected.label,
                                    selected.tmuxSessionName,
                                    selected.resilientSession,
                                ),
                                currentTmuxSessionName = selected.tmuxSessionName,
                                onOpenTmuxNewTab = { targetSession -> openAdHocTmuxTab(selected, targetSession) },
                                onTmuxSessionSwitched = { switched ->
                                    val normalized = normalizeTmuxSessionName(switched)
                                    tabs = tabs.map { if (it.id == selected.id) it.copy(tmuxSessionName = normalized) else it }
                                },
                                profile = terminalProfile,
                                fontSizeSp = fontSizeSp ?: terminalProfile.fontSizeSp,
                                quickBarVisible = quickBarVisible,
                                quickBarKeys = quickBarKeys,
                                quickBarRows = quickBarRowCount,
                                hasCustomKeyBarLayout = hasCustomKeyBarLayout,
                                defaultDeck = defaultKeyBarDeck,
                                prefs = container.keyValueStore,
                                textBackend = textBackend,
                                audioRecorder = audioRecorder,
                                sttBackend = sttBackend,
                                fileTransfer = container.platformFileTransfer,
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
                                onUserActivity = ::recordUserActivity,
                                onEditRemoteFile = {
                                    editTabId = selected.id
                                    showEditPathPrompt = true
                                },
                                onBrowseFiles = { browseTabId = selected.id },
                                tailscaleBackend = tailscaleBackend,
                                selectionColor = colorScheme.selectionHighlightColor(),
                                onGridMeasured = { grid -> lastTerminalGrid = grid },
                                onOpenRemotePath = { path ->
                                    editTabId = selected.id
                                    scope.launch {
                                        val buffer = java.io.ByteArrayOutputStream()
                                        selected.session.downloadFile(
                                            path,
                                            io.github.lordofpolls.shellwave.platform.LocalSaveRef(
                                                displayName = path.substringAfterLast('/').ifBlank { "file" },
                                                opener = { buffer },
                                            ),
                                        ).fold(
                                            onSuccess = {
                                                editRemotePath = path
                                                editRemoteText = buffer.toString(Charsets.UTF_8.name())
                                            },
                                            onFailure = { editorError = "Download failed: ${it.message}" },
                                        )
                                    }
                                },
                            )
                        }
                    }
                },
            )


            if (showHostEditor) {
                val editingTs = editingHost?.let { hostTailscaleConfig(it.id) } ?: HostTailscaleConfig()
                val editingStartup = editingHost?.let {
                    HostStartupPreferences.get(container.keyValueStore, it.id)
                } ?: HostStartupConfig()
                io.github.lordofpolls.shellwave.feature.host.HostEditorDialog(
                    initial = editingHost,
                    initialGroupName = editingHost?.groupId?.let { gid ->
                        groups.firstOrNull { it.id == gid }?.name ?: ""
                    } ?: "",
                    initialUseTailscale = editingTs.useTailscale,
                    initialUseTailscaleSsh = editingTs.useTailscaleSsh,
                    initialResilientSession = editingHost?.resilientSession ?: defaultResilientSession,
                    initialStartupConfig = editingStartup,
                    initialColor = editingHost?.color,
                    initialMacAddress = editingHost?.macAddress.orEmpty(),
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
                                if (!masterKey.capabilities.value.isUnlocked) {
                                    pendingVaultAction = PendingVaultAction.SaveHostDraft(draft, existing)
                                    unlockError = null
                                } else {
                                    pendingVaultAction = null
                                    unlockError = "Could not save host: ${it.message}"
                                }
                                showVaultUnlockDialog = true
                            }
                        }
                    },
                )
            }

            if (showTailnetPeers) {
                var pendingPeerResilient by remember { mutableStateOf(defaultResilientSession) }
                var pendingPeerTmuxSession by remember { mutableStateOf<String?>(null) }
                DesktopTailnetPeersDialog(
                    backend = tailscaleBackend,
                    prefs = container.keyValueStore,
                    clipboard = container.platformClipboard,
                    linkOpener = container.platformLinkOpener,
                    defaultResilientSession = defaultResilientSession,
                    onResilientSelectionChanged = { pendingPeerResilient = it },
                    onTmuxSessionSelectionChanged = { pendingPeerTmuxSession = it },
                    onConnectPeer = { hostname, port, username, useTailscaleSsh, password ->
                        val auth = if (useTailscaleSsh) {
                            AuthMethod.TailscaleSsh
                        } else {
                            AuthMethod.Password(password)
                        }
                        openSession(
                            label = hostname,
                            hostname = hostname,
                            port = port,
                            username = username,
                            auth = auth,
                            useTailscale = true,
                            resilientSession = pendingPeerResilient,
                            tmuxSessionName = if (pendingPeerResilient) pendingPeerTmuxSession else null,
                        )
                    },
                    onSavePeer = { label, hostname, port, username, useTailscaleSsh, password ->
                        val draft = io.github.lordofpolls.shellwave.feature.host.SharedHostDraft(
                            label = label,
                            hostname = hostname,
                            port = port,
                            username = username,
                            authType = if (useTailscaleSsh) {
                                CredentialType.KEYBOARD_INTERACTIVE
                            } else {
                                CredentialType.PASSWORD
                            },
                            password = password,
                            keyPath = "",
                            passphrase = "",
                            groupName = "",
                            useTailscale = true,
                            useTailscaleSsh = useTailscaleSsh,
                            resilientSession = pendingPeerResilient,
                            tmuxSessionName = if (pendingPeerResilient) pendingPeerTmuxSession.orEmpty() else "",
                        )
                        if (!useTailscaleSsh && !masterKey.capabilities.value.isUnlocked) {
                            pendingVaultAction = PendingVaultAction.SaveHostDraft(draft, existing = null)
                            unlockError = null
                            showVaultUnlockDialog = true
                            Result.success(Unit)
                        } else {
                            runCatching {
                                saveHostDraft(draft, existing = null)
                            }.recoverCatching { err ->
                                if (!masterKey.capabilities.value.isUnlocked) {
                                    pendingVaultAction = PendingVaultAction.SaveHostDraft(draft, existing = null)
                                    unlockError = null
                                    showVaultUnlockDialog = true
                                } else {
                                    throw err
                                }
                            }
                        }
                    },
                    onDismiss = { showTailnetPeers = false },
                )
            }

            if (showKnownHosts) {
                io.github.lordofpolls.shellwave.desktop.ui.DesktopKnownHostsDialog(
                    knownHostsFile = dataDir.resolve("known_hosts"),
                    onDismiss = { showKnownHosts = false },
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
                                    TailscalePreferences.clearHostConfig(container.keyValueStore, victim.id)
                                    container.keyValueStore.remove("host.${victim.id}.useTailscale")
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
                fun submitRemotePath() {
                    if (pathText.isBlank()) return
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
                }
                AlertDialog(
                    onDismissRequest = { showEditPathPrompt = false },
                    title = { Text("Open remote file") },
                    text = {
                        DesktopTextField(
                            value = pathText,
                            onValueChange = { pathText = it },
                            label = "Remote path",
                            placeholder = "/etc/hosts or ~/notes.txt",
                            autoFocus = true,
                            onSubmit = ::submitRemotePath,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled = pathText.isNotBlank(),
                            onClick = ::submitRemotePath,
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
                                ShortcutRow("Search terminal", "Ctrl+Shift+F")
                                ShortcutRow("Agent side pane", "Ctrl+Shift+R")
                                ShortcutRow("Focus prompt composer", "Ctrl+Shift+P")
                                ShortcutRow("Microphone voice input", "Ctrl+Shift+M")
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
                                        "middle-click pastes PRIMARY, Ctrl+click opens links (with automatic Tailscale preview / OAuth localhost tunneling), right-click menu.",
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
                    onDismiss = {
                        scriptsHost = null
                        scriptsInitialId = null
                    },
                    scripts = allScripts.filter { it.targetHostId == host.id || it.targetHostId == null },
                    initialScriptId = scriptsInitialId,
                )
            }

            if (showScriptEditor) {
                io.github.lordofpolls.shellwave.desktop.ui.DesktopScriptEditorDialog(
                    hosts = hosts,
                    existing = editingScript,
                    prefill = templateForNewScript,
                    onSave = { entity ->
                        showScriptEditor = false
                        editingScript = null
                        templateForNewScript = null
                        scope.launch(Dispatchers.IO) {
                            if (entity.id == 0L) container.scriptDao.insert(entity)
                            else container.scriptDao.update(entity)
                        }
                    },
                    onDismiss = {
                        showScriptEditor = false
                        editingScript = null
                        templateForNewScript = null
                    },
                )
            }

            hostPickerForScript?.let { script ->
                AlertDialog(
                    onDismissRequest = { hostPickerForScript = null },
                    title = { Text("Run “${script.name}” on…") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            hosts.forEach { host ->
                                androidx.compose.material3.Card(
                                    onClick = {
                                        scriptsInitialId = script.id
                                        scriptsHost = host
                                        hostPickerForScript = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        host.label ?: host.hostname,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { hostPickerForScript = null }) { Text("Cancel") }
                    },
                )
            }

            quickConnectSavedOffer?.let { (target, matches) ->
                io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickConnectSavedHostDialog(
                    target = target,
                    matches = matches,
                    onUseSaved = { host ->
                        quickConnectSavedOffer = null
                        connectHost(host)
                    },
                    onEnterPassword = {
                        quickConnectSavedOffer = null
                        pendingQuickConnect = target
                    },
                    onCancel = { quickConnectSavedOffer = null },
                )
            }

            pendingQuickConnect?.let { target ->
                val defaultUseTs = tailscaleStatus.isRunning &&
                    io.github.lordofpolls.shellwave.core.net.isTailscaleRoutableHost(
                        target.host,
                        tailscaleBackend.peers.value,
                        tailscaleStatus.tailnetName,
                    )
                io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickConnectPasswordDialog(
                    target = target,
                    tailscaleRunning = tailscaleStatus.isRunning,
                    defaultUseTailscale = defaultUseTs,
                    onCancel = { pendingQuickConnect = null },
                    onConnect = { password, save, useTailscale ->
                        pendingQuickConnect = null
                        openSession(
                            label = target.host,
                            hostname = target.host,
                            port = target.port,
                            username = target.username,
                            auth = AuthMethod.Password(password),
                            useTailscale = useTailscale,
                            resilientSession = defaultResilientSession,
                        )
                        if (save) {
                            val draft = io.github.lordofpolls.shellwave.feature.host.SharedHostDraft(
                                label = target.host,
                                hostname = target.host,
                                port = target.port,
                                username = target.username,
                                authType = CredentialType.PASSWORD,
                                password = password,
                                keyPath = "",
                                passphrase = "",
                                groupName = "",
                                useTailscale = useTailscale,
                                useTailscaleSsh = false,
                                resilientSession = defaultResilientSession,
                            )
                            if (!masterKey.capabilities.value.isUnlocked) {
                                pendingVaultAction = PendingVaultAction.SaveHostDraft(draft, existing = null)
                                unlockError = null
                                showVaultUnlockDialog = true
                            } else {
                                scope.launch { runCatching { saveHostDraft(draft, existing = null) } }
                            }
                        }
                    },
                )
            }

            // Master-key unlock/setup (T034): lazy by default (opens on demand when saving or
            // connecting with a sealed credential, or when migrating to system keyring).
            val vaultStateKey = "${vaultCapabilities.mode}-${vaultCapabilities.lockState}"
            if (showVaultUnlockDialog && vaultLocked) {
                var vaultPassword by remember(vaultStateKey) { mutableStateOf("") }
                var confirmPassword by remember(vaultStateKey) { mutableStateOf("") }
                var unlocking by remember(vaultStateKey) { mutableStateOf(false) }
                val confirmFocusRequester = remember(vaultStateKey) {
                    androidx.compose.ui.focus.FocusRequester()
                }
                val isSetup = vaultCapabilities.requiresSetup
                val passwordsMismatch = isSetup && confirmPassword.isNotEmpty() && vaultPassword != confirmPassword
                val canSubmit = vaultPassword.isNotEmpty() &&
                    (!isSetup || vaultPassword == confirmPassword) &&
                    !unlocking
                fun submitVaultUnlock() {
                    if (!canSubmit) return
                    val pw = vaultPassword.toCharArray()
                    val action = pendingVaultAction
                    vaultPassword = ""
                    confirmPassword = ""
                    unlocking = true
                    scope.launch {
                        try {
                            masterKey.unlockWithPassphrase(pw).fold(
                                onSuccess = {
                                    unlockError = null
                                    when (action) {
                                        is PendingVaultAction.MigrateKeyring -> {
                                            runCatching { migrateVaultToSystemKeyring() }
                                                .onSuccess {
                                                    pendingVaultAction = null
                                                    showVaultUnlockDialog = false
                                                }
                                                .onFailure { err ->
                                                    unlockError = "Migration failed: ${err.message}"
                                                }
                                        }
                                        is PendingVaultAction.ConnectHost -> {
                                            pendingVaultAction = null
                                            showVaultUnlockDialog = false
                                            connectHost(action.host)
                                        }
                                        is PendingVaultAction.SaveHostDraft -> {
                                            pendingVaultAction = null
                                            showVaultUnlockDialog = false
                                            runCatching { saveHostDraft(action.draft, action.existing) }.onFailure {
                                                pendingVaultAction = if (!masterKey.capabilities.value.isUnlocked) {
                                                    action
                                                } else {
                                                    null
                                                }
                                                unlockError = "Could not save host: ${it.message}"
                                                showVaultUnlockDialog = true
                                            }
                                        }
                                        is PendingVaultAction.SaveSecret -> {
                                            pendingVaultAction = null
                                            showVaultUnlockDialog = false
                                            runCatching { action.save() }.onFailure {
                                                pendingVaultAction = if (!masterKey.capabilities.value.isUnlocked) {
                                                    action
                                                } else {
                                                    null
                                                }
                                                unlockError = "Could not save ${action.itemLabel}: ${it.message}"
                                                showVaultUnlockDialog = true
                                            }
                                        }
                                        null -> {
                                            showVaultUnlockDialog = false
                                        }
                                    }
                                },
                                onFailure = {
                                    unlockError = "Could not unlock: ${it.message}"
                                },
                            )
                        } finally {
                            pw.fill('\u0000')
                            unlocking = false
                        }
                    }
                }
                AlertDialog(
                    onDismissRequest = {
                        showVaultUnlockDialog = false
                        pendingVaultAction = null
                    },
                    title = {
                        Text(
                            if (isSetup) "Create master passphrase"
                            else "Unlock vault"
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                vaultUnlockDescription(pendingVaultAction, isSetup),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            DesktopTextField(
                                value = vaultPassword,
                                onValueChange = { vaultPassword = it },
                                label = "Master passphrase",
                                password = true,
                                isError = unlockError != null,
                                supportingText = unlockError,
                                autoFocus = true,
                                onSubmit = {
                                    if (isSetup && confirmPassword != vaultPassword) {
                                        runCatching { confirmFocusRequester.requestFocus() }
                                    } else {
                                        submitVaultUnlock()
                                    }
                                },
                            )
                            if (isSetup) {
                                DesktopTextField(
                                    value = confirmPassword,
                                    onValueChange = { confirmPassword = it },
                                    label = "Confirm master passphrase",
                                    password = true,
                                    isError = passwordsMismatch,
                                    supportingText = if (passwordsMismatch) "Passphrases don't match." else null,
                                    externalFocusRequester = confirmFocusRequester,
                                    onSubmit = ::submitVaultUnlock,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = canSubmit,
                            onClick = ::submitVaultUnlock,
                        ) { Text(vaultUnlockConfirmLabel(pendingVaultAction, isSetup)) }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showVaultUnlockDialog = false
                            pendingVaultAction = null
                        }) { Text("Not now") }
                    },
                )
            }

            passwordPromptFor?.let { host ->
                var password by remember { mutableStateOf("") }
                fun submitHostPassword() {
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
                }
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
                            autoFocus = true,
                            onSubmit = ::submitHostPassword,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = ::submitHostPassword) { Text("Connect") }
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
            DesktopUndecoratedResizeOverlay(
                window = awtWindowRef.value,
                enabled = integratedHeaderBar && !isMaximized,
            )
            }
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
    val hostname: String,
    val port: Int,
    val username: String,
    val auth: AuthMethod,
    val useTailscale: Boolean,
    val resilientSession: Boolean,
    val tmuxSessionName: String?,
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
    hasCustomKeyBarLayout: Boolean,
    defaultDeck: DefaultKeyBarDeck,
    prefs: io.github.lordofpolls.shellwave.platform.KeyValueStore,
    textBackend: TextGenerationBackend,
    audioRecorder: DesktopAudioRecorder,
    sttBackend: SpeechToTextBackend,
    fileTransfer: io.github.lordofpolls.shellwave.platform.PlatformFileTransfer,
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
    tailscaleBackend: TailscaleBackend? = null,
    selectionColor: Int = 0x662196F3,
    onGridMeasured: (Pair<Int, Int>) -> Unit = {},
    onOpenRemotePath: ((String) -> Unit)? = null,
    onOpenTmuxNewTab: ((String) -> Unit)? = null,
    onTmuxSessionSwitched: ((String) -> Unit)? = null,
) {
    DesktopTerminalView(
        session = tab.session,
        displayLabel = formatCompactSessionLabel(tab.label, tab.tmuxSessionName, tab.resilientSession),
        currentTmuxSessionName = tab.tmuxSessionName,
        onOpenTmuxNewTab = onOpenTmuxNewTab,
        onTmuxSessionSwitched = onTmuxSessionSwitched,
        profile = profile,
        fontSizeSp = fontSizeSp,
        quickBarVisible = quickBarVisible,
        quickBarKeys = quickBarKeys,
        quickBarRows = quickBarRows,
        hasCustomKeyBarLayout = hasCustomKeyBarLayout,
        defaultDeck = defaultDeck,
        prefs = prefs,
        textBackend = textBackend,
        audioRecorder = audioRecorder,
        sttBackend = sttBackend,
        fileTransfer = fileTransfer,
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
        tailscaleBackend = tailscaleBackend,
        selectionColor = selectionColor,
        onGridMeasured = onGridMeasured,
        onOpenRemotePath = onOpenRemotePath,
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
    hasCustomKeyBarLayout: Boolean,
    defaultDeck: DefaultKeyBarDeck,
    prefs: io.github.lordofpolls.shellwave.platform.KeyValueStore,
    textBackend: TextGenerationBackend,
    audioRecorder: DesktopAudioRecorder,
    sttBackend: SpeechToTextBackend,
    fileTransfer: io.github.lordofpolls.shellwave.platform.PlatformFileTransfer,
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
    tailscaleBackend: TailscaleBackend? = null,
    selectionColor: Int = 0x662196F3,
    onGridMeasured: (Pair<Int, Int>) -> Unit = {},
    onOpenRemotePath: ((String) -> Unit)? = null,
    displayLabel: String = session.label,
    currentTmuxSessionName: String? = null,
    onOpenTmuxNewTab: ((String) -> Unit)? = null,
    onTmuxSessionSwitched: ((String) -> Unit)? = null,
) {
    DisposableEffect(session) {
        onDispose { /* session lifecycle owned by tab close / window exit */ }
    }
    val status by session.status.collectAsState()
    // Coalesce frame invalidations into a draw-phase-only IntState (mirroring Android's
    // SessionsScreen): reading drawFrame.intValue only inside Canvas prevents DesktopTerminalView
    // from recomposing on every incoming SSH chunk during tmux resize bursts.
    val drawFrame = remember(session) { mutableIntStateOf(0) }
    val redrawRequests = remember(session) { Channel<Unit>(Channel.CONFLATED) }
    var topRow by remember(session) { mutableStateOf(0) }
    val currentTopRow by rememberUpdatedState(topRow)
    LaunchedEffect(session) {
        for (unused in redrawRequests) {
            withFrameNanos { }
            drawFrame.intValue++
        }
    }
    LaunchedEffect(session) {
        session.frame.collect {
            redrawRequests.trySend(Unit)
            val emu = session.emulator
            if (emu != null) {
                val scrolled = emu.scrollCounter
                if (scrolled != 0) {
                    if (currentTopRow < 0) {
                        topRow = (currentTopRow - scrolled).coerceIn(-emu.screen.activeTranscriptRows, 0)
                    }
                    emu.clearScrollCounter()
                }
            }
        }
    }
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
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 256)
    val fontFamily = TerminalFontFamily.fromStored(profile.fontFamily).asComposeFontFamily()
    val renderer = remember(profile.lineHeightMultiplier) {
        io.github.lordofpolls.shellwave.terminal.DrawScopeTerminalRenderer(profile.lineHeightMultiplier)
    }
    val textStyle = remember(fontSizeSp, fontFamily) {
        androidx.compose.ui.text.TextStyle(
            fontSize = fontSizeSp.sp,
            fontFamily = fontFamily,
        )
    }
    val terminalMetrics = remember(renderer, measurer, textStyle) {
        renderer.metrics(measurer, textStyle)
    }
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
    var terminalBoxSize by remember(session) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var appliedGrid by remember(session) { mutableStateOf<Pair<Int, Int>?>(null) }
    val currentOnGridMeasured by rememberUpdatedState(onGridMeasured)
    val measuredGrid = remember(terminalBoxSize, terminalMetrics, renderer) {
        if (terminalBoxSize.width == 0 || terminalBoxSize.height == 0) {
            null
        } else {
            renderer.gridSize(terminalMetrics, terminalBoxSize.width.toFloat(), terminalBoxSize.height.toFloat())
        }
    }
    LaunchedEffect(measuredGrid) {
        if (measuredGrid != null) currentOnGridMeasured(measuredGrid)
    }
    LaunchedEffect(session, status, measuredGrid) {
        val target = measuredGrid ?: return@LaunchedEffect
        if (status !is DesktopSshSession.Status.Connected) {
            // Retain the viewport size before/during handshake so allocatePTY uses the real grid.
            session.resize(target.first, target.second)
            return@LaunchedEffect
        }
        if (appliedGrid == null) {
            appliedGrid = target
            session.resize(target.first, target.second)
        } else if (target != appliedGrid) {
            kotlinx.coroutines.delay(300L)
            appliedGrid = target
            session.resize(target.first, target.second)
        }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    var sidePaneWidth by remember { mutableStateOf(340.dp) }
    val scope = rememberCoroutineScope()

    val osc8Links by session.osc8Links.collectAsState()
    val activeEphemeralPorts by session.activeEphemeralPorts.collectAsState()
    val tsStatus by (tailscaleBackend?.status ?: remember { kotlinx.coroutines.flow.MutableStateFlow(io.github.lordofpolls.shellwave.core.net.BackendTailscaleStatus()) }).collectAsState()
    val tsPeers by (tailscaleBackend?.peers ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }).collectAsState()
    val tsForwards by (tailscaleBackend?.forwards ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }).collectAsState()

    var visibleLinks by remember(session) { mutableStateOf<List<TerminalLink>>(emptyList()) }
    var searchOpen by remember(session) { mutableStateOf(false) }
    var searchQuery by remember(session) { mutableStateOf("") }
    var searchMatches by remember(session) { mutableStateOf<List<TerminalMatch>>(emptyList()) }
    var activeSearchMatchIndex by remember(session) { mutableStateOf(0) }
    var linksDialogOpen by remember(session) { mutableStateOf(false) }
    var portsDialogOpen by remember(session) { mutableStateOf(false) }
    var tmuxDialogOpen by remember(session) { mutableStateOf(false) }
    var gitDiffDialogOpen by remember(session) { mutableStateOf(false) }
    var linkActionTarget by remember(session) { mutableStateOf<TerminalLink?>(null) }
    var statusToast by remember(session) { mutableStateOf<String?>(null) }

    LaunchedEffect(statusToast) {
        val current = statusToast ?: return@LaunchedEffect
        kotlinx.coroutines.delay(4_000L)
        if (statusToast == current) statusToast = null
    }
    LaunchedEffect(session, topRow, osc8Links) {
        val emu = session.emulator ?: return@LaunchedEffect
        visibleLinks = runCatching { findVisibleUrlLinks(emu, topRow, osc8Links) }.getOrDefault(emptyList())
    }
    LaunchedEffect(session) {
        session.frame.sample(150L).collect {
            val emu = session.emulator ?: return@collect
            visibleLinks = runCatching {
                findVisibleUrlLinks(emu, currentTopRow, session.osc8Links.value)
            }.getOrDefault(emptyList())
        }
    }
    LaunchedEffect(session, searchOpen, searchQuery) {
        if (!searchOpen || searchQuery.isEmpty()) {
            searchMatches = emptyList()
            return@LaunchedEffect
        }
        val emu = session.emulator ?: return@LaunchedEffect
        val matches = runCatching { findMatches(collectTerminalRows(emu), searchQuery) }.getOrDefault(emptyList())
        searchMatches = matches
        if (activeSearchMatchIndex >= matches.size) activeSearchMatchIndex = 0
    }
    LaunchedEffect(session, searchOpen, searchQuery) {
        if (!searchOpen || searchQuery.isEmpty()) return@LaunchedEffect
        session.frame.sample(300L).collect {
            val emu = session.emulator ?: return@collect
            val matches = runCatching { findMatches(collectTerminalRows(emu), searchQuery) }.getOrDefault(emptyList())
            searchMatches = matches
            if (activeSearchMatchIndex >= matches.size) activeSearchMatchIndex = 0
        }
    }

    fun jumpToMatch(index: Int) {
        val emu = session.emulator ?: return
        val match = searchMatches.getOrNull(index) ?: return
        val extRow = externalRowAt(emu, match.row)
        val maxScrollback = emu.screen?.activeTranscriptRows ?: 0
        topRow = (extRow - emu.mRows / 2).coerceIn(-maxScrollback, 0)
    }

    fun isTailscaleUrl(url: String): Boolean {
        if (!tsStatus.isRunning) return false
        return parseTailscaleWebTarget(url) { host ->
            isTailscaleRoutableHost(host, tsPeers, tsStatus.tailnetName)
        } != null
    }

    fun openTailscalePreview(target: io.github.lordofpolls.shellwave.core.net.TailscaleWebTarget) {
        val backend = tailscaleBackend ?: return
        scope.launch {
            backend.startTcpForward(target.host, target.port).fold(
                onSuccess = { localPort ->
                    val rewritten = rewriteUrlToLoopback(target.originalUrl, localPort)
                    linkOpener.openExternalUrl(rewritten)
                    statusToast = "Tailscale preview: ${target.host}:${target.port} → 127.0.0.1:$localPort"
                },
                onFailure = { err ->
                    statusToast = "Tailscale preview failed: ${err.message ?: "dial error"}"
                },
            )
        }
    }

    fun tunnelAndOpen(url: String, port: Int) {
        scope.launch {
            session.startEphemeralLocalForward(port).fold(
                onSuccess = {
                    linkOpener.openExternalUrl(url)
                    statusToast = "Tunneling localhost:$port over SSH"
                },
                onFailure = { err ->
                    statusToast = "Could not forward localhost:$port: ${err.message ?: "bind failed"}"
                },
            )
        }
    }

    fun handleSmartLinkClick(link: TerminalLink) {
        if (link.type == LinkType.PATH) {
            linkActionTarget = link
            return
        }
        val url = if (link.type == LinkType.IP) "http://${link.text}" else link.text
        if (link.type == LinkType.URL && tsStatus.isRunning) {
            val tsTarget = parseTailscaleWebTarget(url) { host ->
                isTailscaleRoutableHost(host, tsPeers, tsStatus.tailnetName)
            }
            if (tsTarget != null) {
                openTailscalePreview(tsTarget)
                return
            }
        }
        if (link.type == LinkType.URL && status is DesktopSshSession.Status.Connected) {
            val cb = detectLocalhostCallback(url)
            if (cb != null) {
                tunnelAndOpen(url, cb.port)
                return
            }
        }
        scope.launch {
            if (!linkOpener.openExternalUrl(url)) {
                statusToast = "Could not open link: $url"
            }
        }
    }

    fun resolveAndEditPath(rawPath: String) {
        val openFn = onOpenRemotePath ?: return
        if (rawPath.startsWith("/") || rawPath.startsWith("~")) {
            openFn(rawPath)
            return
        }
        scope.launch {
            val emu = session.emulator
            val tail = if (emu != null) withContext(Dispatchers.Main) {
                TerminalTextSanitizer.extractCleanTail(emu, maxLines = 12)
            } else ""
            val hint = extractRemotePromptWorkingDir(tail)
            val resolved = session.execCapture(buildRemoteResolveWorkingDirCommand(hint, currentTmuxSessionName))
            val cwd = resolved.stdout.trim().trimEnd('/')
            openFn(if (cwd.isNotEmpty() && cwd != ".") "$cwd/$rawPath" else rawPath)
        }
    }

    // Two-tier keybar, Robot menu, Prompt Composer, and Linux microphone voice state.
    var agentDeckActive by remember(session, defaultDeck) {
        mutableStateOf(defaultDeck == DefaultKeyBarDeck.AGENT)
    }
    var agentBarContext by remember(session) { mutableStateOf<AgentBarContext>(AgentBarContext.Default) }
    var composerFocused by remember(session) { mutableStateOf(false) }
    var composerDraft by remember(session) { mutableStateOf("") }
    var composerExpanded by remember(session) { mutableStateOf(false) }
    var composerFocusTrigger by remember(session) { mutableStateOf(0) }
    var robotMenuOpen by remember(session) { mutableStateOf(false) }
    var readableOutputOpen by remember(session) { mutableStateOf(false) }
    var voiceListening by remember(session) { mutableStateOf(false) }
    var voiceTranscribing by remember(session) { mutableStateOf(false) }
    var voiceStatus by remember(session) { mutableStateOf<String?>(null) }

    LaunchedEffect(session, agentDeckActive) {
        if (!agentDeckActive) return@LaunchedEffect
        session.emulator?.let { emu ->
            agentBarContext = detectAgentBarContext(
                TerminalTextSanitizer.extractCleanTail(emu, maxLines = 18),
            )
        }
        session.frame.sample(200L).collect {
            val emu = session.emulator ?: return@collect
            agentBarContext = detectAgentBarContext(
                TerminalTextSanitizer.extractCleanTail(emu, maxLines = 18),
            )
        }
    }
    LaunchedEffect(voiceStatus) {
        val current = voiceStatus ?: return@LaunchedEffect
        if (!voiceListening && !voiceTranscribing && !current.startsWith("Listening")) {
            kotlinx.coroutines.delay(4_000L)
            if (voiceStatus == current) voiceStatus = null
        }
    }

    fun sendQuickAction(text: String, sendEnter: Boolean) {
        topRow = 0
        val payload = if (sendEnter) "$text\r" else text
        if (payload.isNotEmpty()) {
            session.writeInput(payload.replace('\n', '\r').toByteArray(Charsets.UTF_8))
        }
        ctrlLatched = false
        altLatched = false
    }

    fun sendRawControl(control: String) {
        topRow = 0
        if (control.isNotEmpty()) {
            session.writeInput(control.toByteArray(Charsets.UTF_8))
        }
        ctrlLatched = false
        altLatched = false
    }

    fun openComposerWith(initialText: String) {
        if (initialText.isNotEmpty()) {
            composerDraft = if (composerDraft.isBlank()) initialText else "$composerDraft $initialText"
        }
        composerFocusTrigger++
    }

    fun finishAndTranscribeVoice() {
        if (!audioRecorder.isRecording) {
            voiceListening = false
            return
        }
        voiceListening = false
        voiceTranscribing = true
        voiceStatus = "Transcribing…"
        scope.launch {
            try {
                val wavResult = withContext(Dispatchers.IO) { audioRecorder.stopRecording() }
                val wavBytes = wavResult.getOrElse { err ->
                    voiceStatus = "Mic error: ${err.message ?: "recording failed"}"
                    return@launch
                }
                val transcriptResult = sttBackend.transcribe(wavBytes)
                val spoken = transcriptResult.getOrElse { err ->
                    voiceStatus = "STT error: ${err.message ?: "transcription failed"}"
                    return@launch
                }.trim()
                if (spoken.isEmpty()) {
                    voiceStatus = "No speech recognized"
                    return@launch
                }
                val activeAgent = AgentCliPreferences.getSelectedAgent(prefs)
                if (composerFocused || composerDraft.isNotBlank()) {
                    val combined = if (composerDraft.isBlank()) spoken else "$composerDraft $spoken"
                    composerDraft = PromptRefinerCore.applyVoiceMacros(combined, activeAgent)
                    voiceStatus = null
                } else {
                    val quickReply = PromptRefinerCore.resolveVoiceQuickReply(spoken)
                    if (quickReply != null) {
                        sendQuickAction(quickReply, sendEnter = true)
                        voiceStatus = "Sent voice reply: ${quickReply.ifEmpty { "Enter" }}"
                    } else {
                        composerDraft = PromptRefinerCore.applyVoiceMacros(spoken, activeAgent)
                        composerFocusTrigger++
                        voiceStatus = "Drafted from voice"
                    }
                }
            } finally {
                voiceTranscribing = false
            }
        }
    }

    fun toggleVoiceInput() {
        if (voiceTranscribing) return
        if (voiceListening || audioRecorder.isRecording) {
            finishAndTranscribeVoice()
        } else {
            val started = audioRecorder.startRecording(
                onAutoStop = {
                    scope.launch(Dispatchers.Main) {
                        if (voiceListening) finishAndTranscribeVoice()
                    }
                },
            )
            started.fold(
                onSuccess = {
                    voiceListening = true
                    voiceStatus = "Listening… (click Mic or Ctrl+Shift+M to stop)"
                },
                onFailure = { err ->
                    voiceListening = false
                    voiceStatus = "Mic unavailable: ${err.message ?: "check PipeWire/PulseAudio"}"
                },
            )
        }
    }

    fun pasteFromClipboard() {
        clipboard.pasteText()?.let {
            topRow = 0
            session.writeInput(it.toByteArray(Charsets.UTF_8))
        }
    }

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

    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                if (size.width == 0) return@onSizeChanged
                val next = minOf(340.dp, with(density) { size.width.toDp() } * 0.45f).coerceAtLeast(240.dp)
                if (next != sidePaneWidth) sidePaneWidth = next
            },
    ) {
        Column(Modifier.fillMaxSize()) {
                TerminalToolbar(
                    label = displayLabel,
                    status = status,
                    bellVisible = bellVisible,
                    agentPaneOpen = robotMenuOpen,
                    onToggleAgentPane = { robotMenuOpen = !robotMenuOpen },
                    onToggleSearch = { searchOpen = !searchOpen },
                    onOpenLinks = { linksDialogOpen = true },
                    onOpenListeningPorts = if (status is DesktopSshSession.Status.Connected) ({ portsDialogOpen = true }) else null,
                    onOpenTmux = if (status is DesktopSshSession.Status.Connected) ({ tmuxDialogOpen = true }) else null,
                    onOpenGitDiff = if (status is DesktopSshSession.Status.Connected) ({ gitDiffDialogOpen = true }) else null,
                    onEditRemoteFile = onEditRemoteFile,
                    onBrowseFiles = onBrowseFiles,
                )
                if (searchOpen) {
                    DesktopTerminalSearchBar(
                        query = searchQuery,
                        onQueryChange = {
                            searchQuery = it
                            activeSearchMatchIndex = 0
                        },
                        matchCount = searchMatches.size,
                        activeIndex = activeSearchMatchIndex.coerceIn(0, (searchMatches.size - 1).coerceAtLeast(0)),
                        onPrevious = {
                            if (searchMatches.isNotEmpty()) {
                                activeSearchMatchIndex = (activeSearchMatchIndex - 1).mod(searchMatches.size)
                                jumpToMatch(activeSearchMatchIndex)
                            }
                        },
                        onNext = {
                            if (searchMatches.isNotEmpty()) {
                                activeSearchMatchIndex = (activeSearchMatchIndex + 1).mod(searchMatches.size)
                                jumpToMatch(activeSearchMatchIndex)
                            }
                        },
                        onClose = {
                            searchOpen = false
                            searchQuery = ""
                            searchMatches = emptyList()
                            runCatching { focusRequester.requestFocus() }
                        },
                    )
                }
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
                                    Key.F -> {
                                        searchOpen = !searchOpen
                                        if (!searchOpen) {
                                            searchQuery = ""
                                            searchMatches = emptyList()
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                    Key.R -> { robotMenuOpen = !robotMenuOpen; return@onPreviewKeyEvent true }
                                    Key.P -> {
                                        composerFocusTrigger++
                                        return@onPreviewKeyEvent true
                                    }
                                    Key.M -> { toggleVoiceInput(); return@onPreviewKeyEvent true }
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
                            if (size.width > 0 && size.height > 0) {
                                terminalBoxSize = size
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        @Suppress("UNUSED_EXPRESSION")
                        drawFrame.intValue // read in draw phase: redraws without recomposing on new output
                        val emu = session.emulator ?: return@Canvas
                        with(renderer) { render(emu, measurer, textStyle, topRow = topRow) }
                    }
                    io.github.lordofpolls.shellwave.terminal.DesktopTerminalPointerOverlay(
                        emulatorProvider = { session.emulator },
                        fontWidthPx = terminalMetrics.fontWidth,
                        lineHeightPx = terminalMetrics.lineHeight,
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
                        onSearchWord = { word ->
                            searchOpen = true
                            searchQuery = word
                            activeSearchMatchIndex = 0
                        },
                        topRowProvider = { topRow },
                        selectionColor = selectionColor,
                        visibleLinks = visibleLinks,
                        searchMatches = searchMatches,
                        activeSearchMatchIndex = activeSearchMatchIndex,
                        onLinkClick = { handleSmartLinkClick(it) },
                        onLinkAction = { linkActionTarget = it },
                        isTailscaleUrl = { isTailscaleUrl(it) },
                        resetKey = session,
                        onEditRemotePath = { link -> resolveAndEditPath(link.text) },
                        onAskAgentAboutPath = { link ->
                            val loc = link.lineNumber?.let { "${link.text}:$it" } ?: link.text
                            val ctx = link.sourceLine?.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                            openComposerWith("Look at $loc and fix this issue:$ctx")
                        },
                    )
                    if (topRow < 0) {
                        DesktopScrollbackJumpPill(
                            linesBack = -topRow,
                            onJumpToBottom = { topRow = 0 },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 10.dp),
                        )
                    }
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(),
                    ) {
                        BoxWithStatus(status, session.label)
                    }
                    statusToast?.let { toast ->
                        androidx.compose.material3.Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.inverseSurface,
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                        ) {
                            Text(
                                toast,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                DesktopTerminalDock(
                    keys = quickBarKeys,
                    rows = quickBarRows,
                    ctrlLatched = ctrlLatched,
                    altLatched = altLatched,
                    onCtrlToggle = { ctrlLatched = !ctrlLatched },
                    onAltToggle = { altLatched = !altLatched },
                    onSpecialKey = ::sendQuickSpecial,
                    onMacro = ::sendQuickText,
                    quickBarVisible = quickBarVisible,
                    agentDeckActive = agentDeckActive,
                    agentContext = agentBarContext,
                    hasCustomLayout = hasCustomKeyBarLayout,
                    onToggleDeck = { agentDeckActive = !agentDeckActive },
                    onQuickAction = ::sendQuickAction,
                    onSendRaw = ::sendRawControl,
                    robotMenuOpen = robotMenuOpen,
                    onOpenRobotMenu = { robotMenuOpen = !robotMenuOpen },
                    onFocusTerminal = { runCatching { focusRequester.requestFocus() } },
                    composerContent = { composerModifier ->
                        DesktopInlinePromptComposer(
                            text = composerDraft,
                            onTextChange = { composerDraft = it },
                            expanded = composerExpanded,
                            onToggleExpanded = { composerExpanded = !composerExpanded },
                            onSend = { prompt, sendEnter ->
                                sendQuickAction(prompt, sendEnter)
                                composerDraft = ""
                                runCatching { focusRequester.requestFocus() }
                            },
                            onClose = { runCatching { focusRequester.requestFocus() } },
                            activeAgent = AgentCliPreferences.getSelectedAgent(prefs),
                            textBackend = textBackend,
                            externalStatus = voiceStatus,
                            onUploadFile = {
                                val ref = fileTransfer.pickFilesToUpload().firstOrNull()
                                    ?: return@DesktopInlinePromptComposer null
                                session.uploadFile(ref.displayName, ref).map { ref.displayName }
                            },
                            focusTrigger = composerFocusTrigger,
                            showCloseButton = false,
                            onFocusChanged = { composerFocused = it },
                            isVoiceListening = voiceListening,
                            isVoiceTranscribing = voiceTranscribing,
                            onVoiceClick = ::toggleVoiceInput,
                            modifier = composerModifier,
                        )
                    },
                )
            }

            val paneOffsetAnim = tween<androidx.compose.ui.unit.IntOffset>(
                durationMillis = 130,
                easing = FastOutSlowInEasing,
            )
            AnimatedVisibility(
                visible = robotMenuOpen,
                enter = slideInHorizontally(animationSpec = paneOffsetAnim, initialOffsetX = { it }),
                exit = slideOutHorizontally(animationSpec = paneOffsetAnim, targetOffsetX = { it }),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                androidx.compose.material3.Surface(
                    shadowElevation = 8.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.width(sidePaneWidth).fillMaxHeight(),
                ) {
                    Row(Modifier.fillMaxSize()) {
                        androidx.compose.foundation.layout.Box(
                            Modifier.width(1.dp).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        DesktopAgentSidePane(
                            prefs = prefs,
                            agentDeckActive = agentDeckActive,
                            onToggleDeck = { agentDeckActive = !agentDeckActive },
                            onSendText = ::sendQuickAction,
                            onSendRaw = ::sendRawControl,
                            onOpenComposerWithText = ::openComposerWith,
                            onOpenReadableOutput = if (session.emulator != null) ({ readableOutputOpen = true }) else null,
                            onClose = { robotMenuOpen = false },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
    }

    if (readableOutputOpen) {
        DesktopReadableOutputDialog(
            title = session.label,
            extractText = { latestOnly ->
                val emu = session.emulator ?: return@DesktopReadableOutputDialog ""
                TerminalTextSanitizer.extractReadableOutput(emu, latestTurnOnly = latestOnly)
            },
            onCopyText = { text -> clipboard.copyText(session.label, text) },
            onDismiss = { readableOutputOpen = false },
        )
    }

    linkActionTarget?.let { target ->
        val cb = if (target.type == LinkType.URL) detectLocalhostCallback(target.text) else null
        val tsTarget = if (target.type == LinkType.URL && tsStatus.isRunning) {
            parseTailscaleWebTarget(target.text) { host ->
                isTailscaleRoutableHost(host, tsPeers, tsStatus.tailnetName)
            }
        } else null
        DesktopLinkActionDialog(
            link = target,
            callbackInfo = cb,
            isPortAlreadyTunneled = cb != null && cb.port in activeEphemeralPorts,
            tailscaleTarget = tsTarget,
            canTunnel = status is DesktopSshSession.Status.Connected,
            onOpenBrowser = {
                linkActionTarget = null
                val url = if (target.type == LinkType.IP) "http://${target.text}" else target.text
                scope.launch { linkOpener.openExternalUrl(url) }
            },
            onTunnelAndOpen = cb?.let { info ->
                {
                    linkActionTarget = null
                    tunnelAndOpen(target.text, info.port)
                }
            },
            onTailscalePreviewAndOpen = tsTarget?.let { t ->
                {
                    linkActionTarget = null
                    openTailscalePreview(t)
                }
            },
            onEditRemotePath = if (target.type == LinkType.PATH && onOpenRemotePath != null) ({
                linkActionTarget = null
                resolveAndEditPath(target.text)
            }) else null,
            onAskAgent = if (target.type == LinkType.PATH) ({
                val loc = target.lineNumber?.let { "${target.text}:$it" } ?: target.text
                val ctx = target.sourceLine?.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                linkActionTarget = null
                openComposerWith("Look at $loc and fix this issue:$ctx")
            }) else null,
            onCopy = {
                clipboard.copyText("link", target.text)
                linkActionTarget = null
            },
            onDismiss = { linkActionTarget = null },
        )
    }

    if (linksDialogOpen) {
        val dialogFrame by session.frame.collectAsState()
        val allLinks = remember(dialogFrame, osc8Links) {
            val emu = session.emulator
            if (emu != null) runCatching { findAllUrlsInBuffer(emu, osc8Links = osc8Links) }.getOrDefault(emptyList())
            else emptyList()
        }
        DesktopSessionLinksDialog(
            links = allLinks,
            activeEphemeralPorts = activeEphemeralPorts,
            tailscaleForwards = tsForwards,
            canTunnel = status is DesktopSshSession.Status.Connected,
            resolveTailscaleTarget = if (tsStatus.isRunning) {
                { url ->
                    parseTailscaleWebTarget(url) { host ->
                        isTailscaleRoutableHost(host, tsPeers, tsStatus.tailnetName)
                    }
                }
            } else null,
            onOpen = { link ->
                linksDialogOpen = false
                handleSmartLinkClick(link)
            },
            onTunnelAndOpen = { link, port ->
                linksDialogOpen = false
                tunnelAndOpen(link.text, port)
            },
            onStopTunnel = { port -> scope.launch { session.stopEphemeralLocalForward(port) } },
            onTailscalePreviewAndOpen = { _, target ->
                linksDialogOpen = false
                openTailscalePreview(target)
            },
            onStopTailscaleForward = tailscaleBackend?.let { backend ->
                { localPort -> scope.launch { backend.stopTcpForward(localPort) } }
            },
            onEditRemoteFile = onOpenRemotePath?.let {
                { path ->
                    linksDialogOpen = false
                    resolveAndEditPath(path)
                }
            },
            onCopy = { text ->
                clipboard.copyText("link", text)
                statusToast = "Copied to clipboard"
            },
            onDismiss = { linksDialogOpen = false },
        )
    }

    if (portsDialogOpen) {
        DesktopListeningPortsDialog(
            activeEphemeralPorts = activeEphemeralPorts,
            onRefreshPorts = {
                val res = session.execCapture(REMOTE_LISTENING_PORTS_COMMAND)
                if (res.error != null) Result.failure(IllegalStateException(res.error))
                else Result.success(parseRemoteListeningPorts(res.stdout))
            },
            onForwardAndOpen = { port ->
                tunnelAndOpen("http://127.0.0.1:$port", port)
            },
            onForwardOnly = { port ->
                scope.launch {
                    session.startEphemeralLocalForward(port).onSuccess {
                        statusToast = "Forwarding localhost:$port over SSH"
                    }.onFailure { err ->
                        statusToast = "Could not forward localhost:$port: ${err.message}"
                    }
                }
            },
            onOpenForwarded = { port ->
                scope.launch { linkOpener.openExternalUrl("http://127.0.0.1:$port") }
            },
            onStopForward = { port -> scope.launch { session.stopEphemeralLocalForward(port) } },
            onDismiss = { portsDialogOpen = false },
        )
    }

    if (tmuxDialogOpen) {
        DesktopTmuxInspectorDialog(
            onRefresh = {
                val res = session.execCapture(REMOTE_TMUX_INSPECT_COMMAND)
                val err = res.error
                if (err != null) {
                    io.github.lordofpolls.shellwave.session.RemoteTmuxInspectResult.Error(err)
                } else {
                    parseRemoteTmuxInspectOutput(res.stdout, res.stderr, res.exitCode ?: 0)
                }
            },
            onSelectWindow = { sName, wIdx -> session.execCapture(remoteTmuxSelectWindowCmd(sName, wIdx)) },
            onSelectPane = { sName, wIdx, pIdx -> session.execCapture(remoteTmuxSelectPaneCmd(sName, wIdx, pIdx)) },
            onNewWindow = { sName -> session.execCapture(remoteTmuxNewWindowCmd(sName)) },
            onKillWindow = { sName, wIdx -> session.execCapture(remoteTmuxKillWindowCmd(sName, wIdx)) },
            onSwitchOrAttachSession = { sName ->
                val res = session.execCapture(remoteTmuxSwitchClientCmd(sName, currentTmuxSessionName))
                if (res.exitCode == 42) {
                    sendQuickAction(remoteTmuxAttachLine(sName), sendEnter = true)
                }
                onTmuxSessionSwitched?.invoke(sName)
            },
            onNewSession = { sName -> session.execCapture(remoteTmuxNewSessionCmd(sName)) },
            onKillSession = { sName -> session.execCapture(remoteTmuxKillSessionCmd(sName)) },
            currentTmuxSessionName = currentTmuxSessionName,
            onOpenInNewTab = onOpenTmuxNewTab,
            onCreateAndOpenInNewTab = onOpenTmuxNewTab?.let { openCb ->
                { sName ->
                    val res = session.execCapture(remoteTmuxNewSessionCmd(sName))
                    if (res.error == null && (res.exitCode == null || res.exitCode == 0)) {
                        openCb(sName)
                    } else {
                        statusToast = res.stderr.ifBlank { res.error ?: "Could not create tmux session" }.trim()
                    }
                }
            },
            onStartDefaultSession = {
                val targetName = resolveTmuxSessionName(currentTmuxSessionName)
                sendQuickAction("tmux new -A -s ${io.github.lordofpolls.shellwave.core.util.posixQuote(targetName)}", sendEnter = true)
                onTmuxSessionSwitched?.invoke(targetName)
            },
            onDismiss = { tmuxDialogOpen = false },
        )
    }

    if (gitDiffDialogOpen) {
        DesktopGitDiffDialog(
            onRefresh = { dirOverride ->
                val emu = session.emulator
                val tail = if (emu != null) withContext(Dispatchers.Main) {
                    TerminalTextSanitizer.extractCleanTail(emu, maxLines = 12)
                } else ""
                val hint = extractRemotePromptWorkingDir(tail)
                val res = session.execCapture(buildRemoteGitSnapshotCommand(dirOverride, hint, currentTmuxSessionName))
                if (res.error != null) {
                    io.github.lordofpolls.shellwave.session.RemoteGitRepoSnapshot("", "", emptyList(), error = res.error)
                } else {
                    parseRemoteGitSnapshot(res.stdout)
                }
            },
            onEditFile = { absPath ->
                gitDiffDialogOpen = false
                resolveAndEditPath(absPath)
            },
            onAskAgent = { prompt ->
                gitDiffDialogOpen = false
                openComposerWith(prompt)
            },
            onDismiss = { gitDiffDialogOpen = false },
        )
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

private fun applyBootUiScale() {
    val prefsFile = xdgDir("XDG_CONFIG_HOME", ".config").resolve("shellsurge").resolve("prefs.json")
    val fromPrefs = runCatching {
        if (!prefsFile.exists()) return@runCatching null
        val json = kotlinx.serialization.json.Json.parseToJsonElement(prefsFile.readText())
        val obj = json as? kotlinx.serialization.json.JsonObject ?: return@runCatching null
        (obj["window.uiScale"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeUnless { it is kotlinx.serialization.json.JsonNull }
            ?.content
    }.getOrNull()
    val resolved = DesktopDisplayScale.resolveBootUiScale(
        explicitSystemProp = System.getProperty("sun.java2d.uiScale"),
        prefsScale = fromPrefs,
        envScale = System.getenv("SHELLSURGE_UI_SCALE"),
        gdkScale = System.getenv("GDK_SCALE"),
        xftDpiProvider = DesktopDisplayScale::queryXftDpi,
    )
    if (resolved != null) {
        System.setProperty("sun.java2d.uiScale", resolved)
    }
}

private fun xdgDir(env: String, fallbackSuffix: String): File {
    // XDG Base Directory: a relative value is invalid and must be ignored, not resolved against
    // whatever the CWD happens to be (inside Flatpak that is read-only /app).
    val fromEnv = System.getenv(env)?.takeIf { it.isNotBlank() }?.takeIf { File(it).isAbsolute }
    return if (fromEnv != null) File(fromEnv) else File(System.getProperty("user.home"), fallbackSuffix)
}

internal sealed interface PendingVaultAction {
    data object MigrateKeyring : PendingVaultAction
    data class ConnectHost(val host: HostEntity) : PendingVaultAction
    data class SaveHostDraft(
        val draft: io.github.lordofpolls.shellwave.feature.host.SharedHostDraft,
        val existing: HostEntity?,
    ) : PendingVaultAction
    data class SaveSecret(
        val itemLabel: String,
        val save: suspend () -> Unit,
    ) : PendingVaultAction
}

internal fun vaultUnlockDescription(action: PendingVaultAction?, requiresSetup: Boolean): String = when (action) {
    PendingVaultAction.MigrateKeyring ->
        "Unlock once to migrate saved credentials to your system keyring."
    is PendingVaultAction.ConnectHost -> {
        val display = action.host.label?.takeIf { it.isNotBlank() } ?: action.host.hostname
        if (requiresSetup) {
            "Create a master passphrase to protect saved credentials and connect to $display."
        } else {
            "Enter your master passphrase to unlock saved credentials and connect to $display."
        }
    }
    is PendingVaultAction.SaveHostDraft -> {
        val display = action.draft.label.ifBlank { action.draft.hostname }
        if (requiresSetup) {
            "Create a master passphrase to encrypt and save $display. You'll only create this once."
        } else {
            "Enter your master passphrase to unlock the vault and save $display."
        }
    }
    is PendingVaultAction.SaveSecret -> {
        if (requiresSetup) {
            "Create a master passphrase to encrypt and save your ${action.itemLabel}. You'll only create this once."
        } else {
            "Enter your master passphrase to unlock the vault and save your ${action.itemLabel}."
        }
    }
    null -> if (requiresSetup) {
        "No desktop keyring / Secret Portal was found, so credentials are sealed with " +
            "a master passphrase (Argon2id). Choose one — it is not stored."
    } else {
        "Enter your master passphrase to unlock saved credentials."
    }
}

internal fun vaultUnlockConfirmLabel(action: PendingVaultAction?, requiresSetup: Boolean): String = when (action) {
    is PendingVaultAction.ConnectHost -> if (requiresSetup) "Create & connect" else "Unlock & connect"
    is PendingVaultAction.SaveHostDraft, is PendingVaultAction.SaveSecret ->
        if (requiresSetup) "Create & save" else "Unlock & save"
    PendingVaultAction.MigrateKeyring, null -> if (requiresSetup) "Create & unlock" else "Unlock"
}
