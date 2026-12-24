package io.github.lordofpolls.shellwave

import io.github.lordofpolls.shellwave.di.appContainer

import io.github.lordofpolls.shellwave.di.AndroidAppContainer
import io.github.lordofpolls.shellwave.di.AndroidSafLauncherImpl

import io.github.lordofpolls.shellwave.platform.keyValueStore

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.lordofpolls.shellwave.core.billing.SupporterBilling
import io.github.lordofpolls.shellwave.core.billing.SupporterState
import io.github.lordofpolls.shellwave.core.crypto.BiometricGate
import io.github.lordofpolls.shellwave.core.crypto.CredentialType
import io.github.lordofpolls.shellwave.core.crypto.CredentialVault
import io.github.lordofpolls.shellwave.core.crypto.isBiometricCancellation
import io.github.lordofpolls.shellwave.core.db.dao.ColorSchemeDao
import io.github.lordofpolls.shellwave.core.db.dao.CredentialDao
import io.github.lordofpolls.shellwave.core.db.dao.GroupDao
import io.github.lordofpolls.shellwave.core.db.dao.HostDao
import io.github.lordofpolls.shellwave.core.db.dao.KeyBarLayoutDao
import io.github.lordofpolls.shellwave.core.db.dao.PortForwardDao
import io.github.lordofpolls.shellwave.core.db.dao.ScriptDao
import io.github.lordofpolls.shellwave.core.db.dao.ScriptRunDao
import io.github.lordofpolls.shellwave.core.db.dao.TerminalProfileDao
import io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.db.entities.decodeAgentKeyIds
import io.github.lordofpolls.shellwave.core.net.HostReachabilityProbe
import io.github.lordofpolls.shellwave.core.net.TailscaleManager
import io.github.lordofpolls.shellwave.core.net.sendMagicPacket
import io.github.lordofpolls.shellwave.core.prefs.AppearancePreferences
import io.github.lordofpolls.shellwave.core.prefs.AutomationPreferences
import io.github.lordofpolls.shellwave.core.prefs.HostStartupPreferences
import io.github.lordofpolls.shellwave.core.prefs.HostTailscaleConfig
import io.github.lordofpolls.shellwave.core.prefs.ReachabilityPreferences
import io.github.lordofpolls.shellwave.core.prefs.SecurityPreferences
import io.github.lordofpolls.shellwave.core.prefs.SupportPreferences
import io.github.lordofpolls.shellwave.core.prefs.TailscalePreferences
import io.github.lordofpolls.shellwave.core.prefs.rememberPrefState
import io.github.lordofpolls.shellwave.core.prefs.shouldLockApp
import io.github.lordofpolls.shellwave.core.prefs.ThemeMode
import io.github.lordofpolls.shellwave.core.ui.AgentConsentRequest
import io.github.lordofpolls.shellwave.core.ui.agentConsentRequestSaver
import io.github.lordofpolls.shellwave.core.ui.AgentForwardingDialog
import io.github.lordofpolls.shellwave.core.ui.offeredAgentKeys
import io.github.lordofpolls.shellwave.core.ui.HostVerificationDialog
import io.github.lordofpolls.shellwave.core.ui.KeyboardInteractiveDialog
import io.github.lordofpolls.shellwave.core.ui.QuickConnectPasswordDialog
import io.github.lordofpolls.shellwave.core.ui.QuickConnectSavedHostDialog
import io.github.lordofpolls.shellwave.core.ui.SupportPromptDialog
import io.github.lordofpolls.shellwave.feature.glance.updateDynamicShortcuts
import io.github.lordofpolls.shellwave.feature.home.HomeScreen
import io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget
import io.github.lordofpolls.shellwave.feature.home.savedHostsMatching
import io.github.lordofpolls.shellwave.feature.host.AddEditHostScreen
import io.github.lordofpolls.shellwave.feature.host.ImportSshConfigScreen
import io.github.lordofpolls.shellwave.feature.host.deleteHostWithCleanup
import io.github.lordofpolls.shellwave.feature.host.duplicateHost
import io.github.lordofpolls.shellwave.feature.keys.KeysScreen
import io.github.lordofpolls.shellwave.feature.nav.AppDestination
import io.github.lordofpolls.shellwave.feature.nav.isNavAtRoot
import io.github.lordofpolls.shellwave.feature.nav.popNav
import io.github.lordofpolls.shellwave.feature.nav.useNavigationRail
import io.github.lordofpolls.shellwave.feature.scripts.RunHistoryScreen
import io.github.lordofpolls.shellwave.feature.scripts.ScriptEditorScreen
import io.github.lordofpolls.shellwave.feature.scripts.ScriptMode
import io.github.lordofpolls.shellwave.feature.scripts.ScriptRunDialogs
import io.github.lordofpolls.shellwave.feature.scripts.ScriptTemplates
import io.github.lordofpolls.shellwave.feature.scripts.ScriptsScreen
import io.github.lordofpolls.shellwave.feature.scripts.rememberScriptRunController
import io.github.lordofpolls.shellwave.feature.scripts.unlockFailureMessage
import io.github.lordofpolls.shellwave.feature.session.IncomingSharePayload
import io.github.lordofpolls.shellwave.feature.session.IncomingShareSheet
import io.github.lordofpolls.shellwave.feature.session.PendingComposerDraft
import io.github.lordofpolls.shellwave.feature.session.RemoteTextEditorScreen
import io.github.lordofpolls.shellwave.feature.session.SessionsListScreen
import io.github.lordofpolls.shellwave.feature.session.SessionsScreen
import io.github.lordofpolls.shellwave.feature.session.SftpBrowserScreen
import io.github.lordofpolls.shellwave.feature.session.ShareFramingPreset
import io.github.lordofpolls.shellwave.feature.session.SharedAttachment
import io.github.lordofpolls.shellwave.feature.session.buildSharedPrompt
import io.github.lordofpolls.shellwave.feature.session.cdCommand
import io.github.lordofpolls.shellwave.feature.session.extractIncomingShare
import io.github.lordofpolls.shellwave.feature.settings.AndroidConfigExporter
import io.github.lordofpolls.shellwave.feature.settings.AndroidConfigImporter
import io.github.lordofpolls.shellwave.feature.settings.KeyBarLayoutsScreen
import io.github.lordofpolls.shellwave.feature.settings.KnownHostsScreen
import io.github.lordofpolls.shellwave.feature.settings.LicenseScreen
import io.github.lordofpolls.shellwave.feature.settings.SettingsScreen
import io.github.lordofpolls.shellwave.feature.settings.TailnetPeersSheet
import io.github.lordofpolls.shellwave.feature.settings.TerminalSettingsScreen
import io.github.lordofpolls.shellwave.service.SessionAlerts
import io.github.lordofpolls.shellwave.ssh.AgentKey
import io.github.lordofpolls.shellwave.ssh.AuthMethod
import io.github.lordofpolls.shellwave.ssh.ConnectionSpec
import io.github.lordofpolls.shellwave.ssh.HostVerificationGate
import io.github.lordofpolls.shellwave.ssh.KNOWN_HOSTS_FILE_NAME
import io.github.lordofpolls.shellwave.ssh.KeyEnrolment
import io.github.lordofpolls.shellwave.ssh.KeyboardInteractiveGate
import io.github.lordofpolls.shellwave.ssh.ScriptRunner
import io.github.lordofpolls.shellwave.ssh.SessionManager
import io.github.lordofpolls.shellwave.ssh.SessionStatus
import io.github.lordofpolls.shellwave.ssh.SignatureGate
import io.github.lordofpolls.shellwave.ssh.resolveAgentKeys
import io.github.lordofpolls.shellwave.ssh.resolveConnectionSpec
import io.github.lordofpolls.shellwave.terminal.DEFAULT_COLOR_SCHEME
import io.github.lordofpolls.shellwave.ui.design.LocalReadableInset
import io.github.lordofpolls.shellwave.ui.design.ShellwaveTheme
import io.github.lordofpolls.shellwave.ui.design.readableInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Screens pushed on top of whichever [AppDestination] tab is selected, except
 * [Hosts]/[Sessions]/[Scripts]/[Keys]/[Settings], which are also a tab's own root content. They stay
 * [Screen] cases and don't fold into [AppDestination] because rendering needs per-instance data an
 * enum cannot carry.
 */
private sealed class Screen {
    data object Hosts : Screen()

    data class AddEditHost(val hostId: Long?) : Screen()

    /** The overview list. The terminal itself is [Terminal]. */
    data object Sessions : Screen()

    /**
     * Pushed above the nav bar onto whichever destination opened the session, which makes "back returns
     * to where the session was opened from" fall out of [popNav] with no rule of its own.
     *
     * Carries no session id: `targetSessionId` and SessionsScreen's own selection decide which session
     * shows, so the terminal can switch sessions without navigating.
     */
    data object Terminal : Screen()

    data object Scripts : Screen()

    data class AddEditScript(val scriptId: Long?) : Screen()

    data class ScriptHistory(val scriptId: Long) : Screen()

    data object Keys : Screen()

    data object Settings : Screen()

    data object TerminalSettings : Screen()

    data object KeyBarLayouts : Screen()

    data object KnownHosts : Screen()

    data object License : Screen()

    data object ImportSshConfig : Screen()

    data class SftpBrowser(val sessionId: Long) : Screen()

    data class RemoteEdit(val sessionId: Long, val path: String) : Screen()
}

/**
 * A quick-connect target that matched something already saved, waiting on the user to choose.
 *
 * The target is kept beside the matches because "Enter password" has to fall through to the
 * connection the user typed, and reparsing the box would reread text they may have edited since.
 */
private data class SavedHostOffer(
    val target: QuickConnectTarget,
    val matches: List<HostEntity>,
)

private data class PendingAgentConsent(
    val host: HostEntity,
    val keys: List<CredentialEntity>,
    val onSessionOpened: ((Long) -> Unit)? = null,
)

private data class PendingSessionShareDelivery(
    val sessionId: Long,
    val subject: String?,
    val text: String?,
    val attachments: List<SharedAttachment>,
    val preset: ShareFramingPreset,
    val note: String,
    val sendNow: Boolean,
)

/**
 * A quick-connect password the user asked to keep, held until its session authenticates or fails.
 *
 * A type instead of three loose `var`s so a save cannot be attributed to the wrong session id and
 * write one host's password against another host's row. [password] lives here in memory and nowhere
 * else until storePassword takes it; never in saved instance state.
 */
private data class PendingCredentialSave(
    val sessionId: Long,
    val target: QuickConnectTarget,
    val password: String,
)

class MainActivity : FragmentActivity() {

    private val container: AndroidAppContainer by lazy { appContainer() }

    companion object {
        /** Set on the notification's PendingIntent by buildNotification - see [handleIntent]. */
        const val EXTRA_OPEN_SESSIONS = "io.github.lordofpolls.shellwave.extra.OPEN_SESSIONS"

        /** Optional target session tab when opening Sessions from a notification - see [handleIntent]. */
        const val EXTRA_OPEN_SESSION_ID = "io.github.lordofpolls.shellwave.extra.OPEN_SESSION_ID"

        /** Set by a script's dynamic App Shortcut (updateDynamicShortcuts) - see [handleIntent]. */
        const val EXTRA_RUN_SCRIPT_ID = "io.github.lordofpolls.shellwave.extra.RUN_SCRIPT_ID"

        /** Set by a host's dynamic App Shortcut (updateDynamicShortcuts) - see [handleIntent]. */
        const val EXTRA_OPEN_HOST_ID = "io.github.lordofpolls.shellwave.extra.OPEN_HOST_ID"
    }

    internal val hostDao: HostDao by lazy { container.hostDao }

    internal val groupDao: GroupDao by lazy { container.groupDao }

    internal val credentialDao: CredentialDao by lazy { container.credentialDao }

    internal val credentialVault: CredentialVault by lazy { container.credentialVault }

    internal val hostVerificationGate: HostVerificationGate by lazy { container.hostVerificationGate }

    internal val keyboardInteractiveGate: KeyboardInteractiveGate by lazy { container.keyboardInteractiveGate }

    internal val sessionManager: SessionManager by lazy { container.sessionManager }

    internal val scriptDao: ScriptDao by lazy { container.scriptDao }

    internal val scriptRunDao: ScriptRunDao by lazy { container.scriptRunDao }

    internal val terminalProfileDao: TerminalProfileDao by lazy { container.terminalProfileDao }

    internal val colorSchemeDao: ColorSchemeDao by lazy { container.colorSchemeDao }

    internal val keyBarLayoutDao: KeyBarLayoutDao by lazy { container.keyBarLayoutDao }

    internal val portForwardDao: PortForwardDao by lazy { container.portForwardDao }

    internal val scriptRunner: ScriptRunner by lazy { container.scriptRunner }

    internal val configExporter: AndroidConfigExporter by lazy { container.configExporter }

    internal val configImporter: AndroidConfigImporter by lazy { container.configImporter }

    internal val keyEnrolment: KeyEnrolment by lazy { container.keyEnrolment }

    internal val reachabilityProbe: HostReachabilityProbe by lazy { container.hostReachabilityProbe }

    internal val tailscaleManager: TailscaleManager by lazy { container.tailscaleManager }

    internal val supporterBilling: SupporterBilling by lazy { container.supporterBilling }

    internal val sessionAlerts: SessionAlerts by lazy { container.sessionAlerts }

    internal val signatureGate: SignatureGate by lazy { container.signatureGate }

    internal val biometricGate: BiometricGate by lazy { container.biometricGate }

    private val appLocked = mutableStateOf(false)
    private var backgroundedAtElapsedMs: Long? = null
    private val requestLocalNetworkPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private var notificationsGranted = mutableStateOf(true)
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            notificationsGranted.value = granted
        }

    // Consumed by a LaunchedEffect in setContent, the only scope screenKind lives in.
    private val openSessionsRequested = mutableStateOf(false)
    private val openSessionIdRequested = mutableStateOf<Long?>(null)

    // -1L means "nothing pending". A shortcut brings the app to the foreground, so unlike the widget
    // and QS-tile paths these run through ScriptRunController with real dialogs.
    private val runScriptRequested = mutableStateOf(-1L)
    private val openHostRequested = mutableStateOf(-1L)
    private val incomingShareRequested = mutableStateOf<IncomingSharePayload?>(null)

    private fun clearIncomingShare() {
        incomingShareRequested.value = null
        val action = intent?.action
        if (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) {
            setIntent(Intent(this, MainActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // SAF bridge for PlatformFileTransfer (T043): ActivityResult launchers must be
        // registered before STARTED, which constructing the impl here satisfies.
        (container.core.platformFileTransfer as? io.github.lordofpolls.shellwave.platform.AndroidFileTransfer)
            ?.launcher = AndroidSafLauncherImpl(this)
        if (SecurityPreferences.isHideInRecentsEnabled(this.keyValueStore())) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (savedInstanceState == null &&
            SecurityPreferences.isAppLockEnabled(this.keyValueStore()) &&
            biometricGate.canAuthenticateAppLock(this)
        ) {
            appLocked.value = true
        }
        enableEdgeToEdge()
        handleIntent(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                signatureGate.serve { p ->
                    runCatching {
                        biometricGate.authenticate(
                            this@MainActivity,
                            p.title,
                            p.subtitle,
                            description = p.description,
                            negativeLabel = p.negativeLabel,
                        )
                    }.isSuccess
                }
            }
        }

        // API 36+ Local Network Protection: without this runtime grant, connects to
        // RFC1918/link-local addresses - every host this app talks to - silently time out instead
        // of failing fast. Every host here is user-chosen, so it's safe to request unconditionally.
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_LOCAL_NETWORK
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestLocalNetworkPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }

        // Sessions work either way; a denial only means less-visible background ones, surfaced by
        // the quiet banner below.
        notificationsGranted.value =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
        // Fresh launches only: dismissing the prompt is not a denial, so asking on every recreation
        // brought it back after each theme change or fold.
        if (!notificationsGranted.value && savedInstanceState == null) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            // Disk stays the source of truth; rememberPrefState re-reads on any change.
            val colourTheme by rememberPrefState { AppearancePreferences.getColourTheme(it.keyValueStore()) }
            val themeMode by rememberPrefState { AppearancePreferences.getThemeMode(it.keyValueStore()) }
            val exactSchemeColours by rememberPrefState { AppearancePreferences.getExactSchemeColours(it.keyValueStore()) }
            val hideInRecents by rememberPrefState { SecurityPreferences.isHideInRecentsEnabled(it.keyValueStore()) }
            val appLockEnabled by rememberPrefState { SecurityPreferences.isAppLockEnabled(it.keyValueStore()) }

            LaunchedEffect(appLockEnabled) {
                if (!appLockEnabled) {
                    appLocked.value = false
                    backgroundedAtElapsedMs = null
                }
            }

            DisposableEffect(Unit) {
                val lifecycle = ProcessLifecycleOwner.get().lifecycle
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> {
                            if (!appLocked.value && SecurityPreferences.isAppLockEnabled(this@MainActivity.keyValueStore())) {
                                backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
                            }
                        }
                        Lifecycle.Event.ON_START -> {
                            val timeoutMs = SecurityPreferences.getAppLockTimeout(this@MainActivity.keyValueStore()).durationMs
                            val lockNow = shouldLockApp(
                                enabled = SecurityPreferences.isAppLockEnabled(this@MainActivity.keyValueStore()),
                                backgroundedAtMs = backgroundedAtElapsedMs,
                                nowMs = SystemClock.elapsedRealtime(),
                                timeoutMs = timeoutMs,
                            )
                            backgroundedAtElapsedMs = null
                            if (lockNow && biometricGate.canAuthenticateAppLock(this@MainActivity)) {
                                appLocked.value = true
                            }
                        }
                        else -> {}
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }

            // These three exist only to render the Settings controls and gate the indicator: each
            // setter writes the pref and calls start(), and the probe re-reads all of them on
            // restart.
            val reachabilityEnabled by rememberPrefState { ReachabilityPreferences.isEnabled(it.keyValueStore()) }
            val reachabilityInterval by rememberPrefState { ReachabilityPreferences.interval(it.keyValueStore()) }
            val reachabilityMetered by rememberPrefState { ReachabilityPreferences.allowsMetered(it.keyValueStore()) }
            val reachability by reachabilityProbe.states.collectAsState()

            val automationEnabled by rememberPrefState { AutomationPreferences.isEnabled(it.keyValueStore()) }
            val automationToken by rememberPrefState { AutomationPreferences.token(it.keyValueStore()) }

            val supporterState by supporterBilling.state.collectAsState()
            val tailscaleStatus by tailscaleManager.status.collectAsState()
            var showTailnetPeers by rememberSaveable { mutableStateOf(false) }

            val systemDarkTheme = isSystemInDarkTheme()
            val darkTheme =
                when (themeMode) {
                    ThemeMode.SYSTEM -> systemDarkTheme
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                }

            // enableEdgeToEdge() picks the bar icon tint from the system's night mode, which is the
            // wrong bit whenever the theme-mode setting overrides it: forcing Light under a dark
            // system left white status-bar icons on a white app. Set via the insets controller, not
            // the statusBarColor/navigationBarColor setters deprecated in API 35.
            SideEffect {
                if (hideInRecents) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }

            ShellwaveTheme(darkTheme = darkTheme, colourTheme = colourTheme) {
                // A pair instead of one flat back stack, so a tab switch and a push-within-a-tab
                // stay distinguishable; see [popNav] and [isNavAtRoot].
                var destination by rememberSaveable { mutableStateOf(AppDestination.HOSTS) }
                var subStack by rememberSaveable { mutableStateOf(emptyList<String>()) }

                fun push(kind: String) {
                    subStack = subStack + kind
                }

                // False at the true root, where the BackHandler below is disabled so the system
                // finishes the Activity. Back from Home has to exit the app rather than trap the
                // user.
                fun popBack(): Boolean {
                    val popped = popNav(destination, subStack) ?: return false
                    destination = popped.first
                    subStack = popped.second
                    return true
                }

                // A tab switch is never a push, so any screen mid-flow inside the previous tab is
                // dropped.
                fun selectDestination(dest: AppDestination) {
                    destination = dest
                    subStack = emptyList()
                }

                // Idempotent on the top of the stack: a second open while the terminal is already
                // showing - tapping another session in the wide-window list pane, a script run -
                // must not stack a second entry that back would then have to be pressed through
                // twice.
                fun openTerminal() {
                    if (subStack.lastOrNull() != "terminal") push("terminal")
                }

                // Nested screens pop this same state through their own back affordance, so system back is
                // wired in once here instead of per screen.
                //
                // Deliberately ignores SessionsScreen's ListDetailPaneScaffoldNavigator: that
                // navigator's "list" destination is unreachable here, since SessionsScreen jumps
                // straight to Detail and the tab row already switches sessions. Popping to it would
                // insert a screen the user has never seen.
                BackHandler(enabled = !isNavAtRoot(destination, subStack)) { popBack() }

                var editingHostId by rememberSaveable { mutableStateOf(-1L) }
                var editingScriptId by rememberSaveable { mutableStateOf(-1L) }
                // By name: a ScriptTemplate is a plain constant, so this stays `rememberSaveable`
                // without the type having to be Parcelable. Null for an ordinary "add script".
                var prefillTemplateName by rememberSaveable { mutableStateOf<String?>(null) }
                var historyScriptId by rememberSaveable { mutableStateOf(-1L) }
                var pendingQuickConnect by remember { mutableStateOf<QuickConnectTarget?>(null) }
                var showSupportPrompt by remember { mutableStateOf(false) }
                LaunchedEffect(supporterState) {
                    if (supporterState is SupporterState.Purchasable && SupportPreferences.shouldPrompt(this@MainActivity.keyValueStore())) {
                        showSupportPrompt = true
                    }
                }
                // Plain `remember`: a question that outlived the process that asked it would be
                // answered blind.
                var pendingSavedHostOffer by remember { mutableStateOf<SavedHostOffer?>(null) }
                // Plain `remember`, never `rememberSaveable`: it holds a password for as long as
                // the attempt it belongs to, and saved instance state would put a plaintext
                // credential somewhere the vault does not control.
                var pendingCredentialSave by remember { mutableStateOf<PendingCredentialSave?>(null) }
                // Only ids are saved, so the Activity being recreated (fold, rotation) does not eat
                // the prompt. The host and keys are re-read from the database on restore and the
                // user answers the dialog again; the saver drops it after process death.
                var agentConsentRequest by rememberSaveable(stateSaver = agentConsentRequestSaver()) {
                    mutableStateOf<AgentConsentRequest?>(null)
                }
                var pendingAgentConsent by remember { mutableStateOf<PendingAgentConsent?>(null) }
                // Set when a specific session is tapped, rather than always landing on the first
                // one.
                var targetSessionId by rememberSaveable { mutableStateOf<Long?>(null) }
                var browsingSessionId by rememberSaveable { mutableStateOf<Long?>(null) }
                var editingRemotePath by rememberSaveable { mutableStateOf<String?>(null) }
                var browsingPath by rememberSaveable { mutableStateOf(".") }
                var pendingComposerDraft by remember { mutableStateOf<PendingComposerDraft?>(null) }
                var pendingShareDelivery by remember { mutableStateOf<PendingSessionShareDelivery?>(null) }
                val scope = rememberCoroutineScope()

                val summaries by sessionManager.summaries.collectAsState()
                // The terminal hides nav chrome, so left up with nothing to show it strands the user
                // on an empty state with no tabs (issue #4). The tab underneath has its own.
                val terminalOnTop = subStack.lastOrNull() == "terminal"
                LaunchedEffect(terminalOnTop, summaries.isEmpty()) {
                    if (terminalOnTop && summaries.isEmpty()) popBack()
                }
                val screen =
                    when (subStack.lastOrNull()) {
                        "addEdit" -> Screen.AddEditHost(editingHostId.takeIf { it >= 0 })
                        "addEditScript" -> Screen.AddEditScript(editingScriptId.takeIf { it >= 0 })
                        "scriptHistory" -> Screen.ScriptHistory(historyScriptId)
                        "keyBarLayouts" -> Screen.KeyBarLayouts
                        "knownHosts" -> Screen.KnownHosts
                        "terminalSettings" -> Screen.TerminalSettings
                        "license" -> Screen.License
                        "importSshConfig" -> Screen.ImportSshConfig
                        "sftpBrowser" -> browsingSessionId?.let { Screen.SftpBrowser(it) } ?: Screen.Terminal
                        "remoteEdit" -> {
                            val sessionId = browsingSessionId
                            val remotePath = editingRemotePath
                            if (sessionId != null && remotePath != null) Screen.RemoteEdit(sessionId, remotePath)
                            else Screen.Terminal
                        }
                        "terminal" -> Screen.Terminal
                        else ->
                            when (destination) {
                                AppDestination.HOSTS -> Screen.Hosts
                                AppDestination.SESSIONS -> Screen.Sessions
                                AppDestination.SCRIPTS -> Screen.Scripts
                                AppDestination.KEYS -> Screen.Keys
                                AppDestination.SETTINGS -> Screen.Settings
                            }
                    }

                // Recording the id matters: leaving `targetSessionId` on whatever was last tapped
                // means connecting to a second host opens the first, with the second running unseen
                // behind it.
                fun openSession(spec: ConnectionSpec, agentKeys: List<AgentKey> = emptyList()): Long {
                    val id = sessionManager.openSession(spec, agentKeys)
                    targetSessionId = id
                    openTerminal()
                    return id
                }

                val scriptRunController =
                    rememberScriptRunController(
                        hostDao = hostDao,
                        credentialVault = credentialVault,
                        scriptRunner = scriptRunner,
                        scriptRunDao = scriptRunDao,
                        sessionManager = sessionManager,
                        activity = this@MainActivity,
                        onSessionOpened = { id ->
                            targetSessionId = id
                            openTerminal()
                        },
                    )

                /**
                 * Connect to a host exactly as saved - vault credential, resilient-session and proxy-jump settings,
                 * and its id on the session.
                 *
                 * Hoisted out of `HomeScreen`'s `onConnectSaved` so the quick-connect offer runs the same path. A
                 * near-copy would drift - quietly losing proxy hops, say - and a host that connects from one button
                 * and fails from the other is the result.
                 *
                 * Skips the agent consent prompt: only [connectSaved] and the dialog's answers may call it.
                 */
                fun connectSavedResolved(
                    host: HostEntity,
                    approvedKeys: List<CredentialEntity> = emptyList(),
                    notice: String? = null,
                    onSessionOpened: ((Long) -> Unit)? = null,
                ) {
                    scope.launch {
                        try {
                            val spec = resolveConnectionSpec(
                                host,
                                hostDao,
                                credentialVault,
                                this@MainActivity
                            )
                            // A key that cannot be unsealed costs the forwarding, never the connection.
                            val agentKeys = try {
                                resolveAgentKeys(approvedKeys, credentialVault, this@MainActivity)
                            } catch (e: Exception) {
                                if (!e.isBiometricCancellation()) scriptRunController.reportError(
                                    "Couldn't unlock a key to forward, so this connection has no agent forwarding: " +
                                            (e.message ?: "unknown error"),
                                    title = "Agent forwarding is off",
                                )
                                emptyList()
                            }
                            val id = openSession(spec, agentKeys)
                            onSessionOpened?.invoke(id)
                            notice?.let { sessionAlerts.notice(id, spec.hostname, it) }
                        } catch (e: Exception) {
                            // A cancelled biometric prompt is the user changing their mind; only a
                            // genuine failure (lockout, no credential) gets surfaced.
                            if (!e.isBiometricCancellation()) scriptRunController.reportError(
                                unlockFailureMessage(e),
                                title = "Couldn't unlock credential",
                            )
                        }
                    }
                }

                // A selected key that no longer exists is not offered, so a deleted key can never be
                // forwarded.
                fun connectSaved(
                    host: HostEntity,
                    onSessionOpened: ((Long) -> Unit)? = null,
                ) {
                    scope.launch {
                        val offered = offeredAgentKeys(host, decodeAgentKeyIds(host.agentKeyIdsJson), credentialDao::getById)
                        if (offered.isEmpty()) {
                            // Forwarding is on but nothing can be offered: connect, but say so, or the
                            // switch reads as working.
                            val name = host.label?.takeIf { it.isNotBlank() } ?: host.hostname
                            connectSavedResolved(
                                host,
                                notice = "No keys to forward for $name. Pick one in host settings."
                                    .takeIf { host.agentForwarding },
                                onSessionOpened = onSessionOpened,
                            )
                        } else {
                            agentConsentRequest = AgentConsentRequest(host.id, offered.map { it.id })
                            pendingAgentConsent = PendingAgentConsent(host, offered, onSessionOpened)
                        }
                    }
                }

                fun deliverPromptToSession(sessionId: Long, prompt: String, sendNow: Boolean) {
                    targetSessionId = sessionId
                    openTerminal()
                    if (sendNow) {
                        val conn = sessionManager.summaries.value.firstOrNull { it.id == sessionId }?.connection
                        if (conn != null) {
                            scope.launch {
                                withContext(Dispatchers.Main) {
                                    val emulator = conn.emulatorOrNull
                                    if (emulator != null) {
                                        emulator.paste(prompt)
                                    } else {
                                        conn.write(prompt.replace("\n", "\r"))
                                    }
                                    conn.write("\r")
                                }
                                Toast.makeText(
                                    this@MainActivity,
                                    "Sent to session",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        } else {
                            pendingComposerDraft = PendingComposerDraft(sessionId = sessionId, text = prompt)
                        }
                    } else {
                        pendingComposerDraft = PendingComposerDraft(sessionId = sessionId, text = prompt)
                    }
                }

                fun clearAgentConsent() {
                    agentConsentRequest = null
                    pendingAgentConsent = null
                }

                LaunchedEffect(Unit) {
                    val request = agentConsentRequest
                    if (request == null || pendingAgentConsent != null) return@LaunchedEffect
                    val host = hostDao.getById(request.hostId)
                    val offered = offeredAgentKeys(host, request.keyIds, credentialDao::getById)
                    // A tap on another host while this was reading owns the prompt now.
                    if (agentConsentRequest != request || pendingAgentConsent != null) return@LaunchedEffect
                    if (host == null || offered.isEmpty()) {
                        agentConsentRequest = null
                    } else {
                        pendingAgentConsent = PendingAgentConsent(host, offered)
                    }
                }

                val openSessionsRequestedState by openSessionsRequested
                val openSessionIdRequestedState by openSessionIdRequested
                LaunchedEffect(openSessionsRequestedState, openSessionIdRequestedState) {
                    if (openSessionsRequestedState) {
                        openSessionIdRequestedState?.let {
                            targetSessionId = it
                            openSessionIdRequested.value = null
                        }
                        openTerminal()
                        openSessionsRequested.value = false
                    }
                }

                // A shortcut is launcher-level state; no one screen owns it.
                val scriptsForShortcuts by scriptDao.observeAll()
                    .collectAsState(initial = emptyList())
                val hostsForShortcuts by hostDao.observeRecents()
                    .collectAsState(initial = emptyList())

                // Every saved host, for ScriptRunDialogs' "ask each run" picker. The dialogs are
                // rendered once at the top of the composition, so a run started anywhere resolves
                // wherever the user ends up.
                val hostsForScriptPicker by hostDao.observeAll()
                    .collectAsState(initial = emptyList())
                val groupsForScriptPicker by groupDao.observeAll()
                    .collectAsState(initial = emptyList())

                // Null until Settings' first edit inserts a row, in which case SessionsScreen falls
                // back to DEFAULT_TERMINAL_PROFILE.
                val terminalProfile by terminalProfileDao.observeDefault()
                    .collectAsState(initial = null)

                // SessionManager stays Compose-free, so this is the one dynamicLightColorScheme
                // call. Light rather than dark is immaterial: harmonization reads only the hue,
                // which both variants of a dynamic scheme share.
                LaunchedEffect(Unit) {
                    sessionManager.setDynamicAccent(dynamicLightColorScheme(this@MainActivity).primary.toArgb())
                }

                // Unlike terminalProfile this is also applied as it changes:
                // SessionManager.attemptConnect only covers new and reconnecting sessions, so a
                // Settings edit would otherwise never reach one already running.
                val colorScheme by colorSchemeDao.observeDefault().collectAsState(initial = null)
                // Keyed on exactSchemeColours too, since SessionManager.harmonized reads that
                // preference every time it resolves a scheme.
                LaunchedEffect(colorScheme, exactSchemeColours) {
                    sessionManager.applyDefaultColorScheme(colorScheme ?: DEFAULT_COLOR_SCHEME)
                }
                // The other half of the opt-in save: wait for the session the user ticked the box for to
                // settle, and write the host and credential only if it reached CONNECTED.
                //
                // Waits on `sessionManager.summaries` rather than the `summaries` collected above.
                // Keying on the collected list ran the effect against whatever snapshot composition
                // held when the save was recorded - for the composition that sets it, the list from
                // before `openSession` registered anything - so the session looked absent, the effect
                // concluded it had gone, and the save was dropped. Ticked box, successful connect,
                // nothing saved.
                //
                // `seen` separates "hasn't appeared yet" from "appeared and then vanished". Without
                // it the first looks like the second and the save is dropped again.
                val saveRequest = pendingCredentialSave
                LaunchedEffect(saveRequest) {
                    if (saveRequest == null) return@LaunchedEffect
                    var seen = false
                    val settled =
                        sessionManager.summaries.first { list ->
                            val summary = list.firstOrNull { it.id == saveRequest.sessionId }
                            if (summary != null) seen = true
                            when (summary?.status) {
                                SessionStatus.CONNECTED, SessionStatus.FAILED, SessionStatus.DISCONNECTED -> true
                                SessionStatus.CONNECTING, SessionStatus.RECONNECTING -> false
                                // Absent: not registered yet, or closed after we saw it.
                                null -> seen
                            }
                        }

                    // Clearing `pendingCredentialSave` last is load-bearing. It is this effect's
                    // own key, so writing to it recomposes and cancels the coroutine currently
                    // running; clearing before the vault write cancelled `storePassword` mid-flight
                    // and nothing was persisted. Traced on device: the effect reached CONNECTED and
                    // then stopped. Every exit path below falls through to the single clear at the
                    // end.
                    val connected =
                        settled.firstOrNull { it.id == saveRequest.sessionId }?.status == SessionStatus.CONNECTED
                    if (connected) {

                        // `requireBiometric = false`: a host being created right now is not
                        // configured for biometric gating, and defaulting it on would impose a
                        // prompt nobody asked for.
                        val target = saveRequest.target
                        val credentialId =
                            credentialVault.storePassword(
                                password = saveRequest.password,
                                label = "${target.username}@${target.host}",
                                requireBiometric = false,
                                activity = this@MainActivity,
                            )
                        hostDao.insert(
                            HostEntity(
                                label = null,
                                hostname = target.host,
                                port = target.port,
                                username = target.username,
                                credentialId = credentialId,
                                lastConnectedAt = System.currentTimeMillis(),
                                createdAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                    pendingCredentialSave = null
                }

                val shareDelivery = pendingShareDelivery
                LaunchedEffect(shareDelivery) {
                    if (shareDelivery == null) return@LaunchedEffect
                    var seen = false
                    val settled =
                        sessionManager.summaries.first { list ->
                            val summary = list.firstOrNull { it.id == shareDelivery.sessionId }
                            if (summary != null) seen = true
                            when (summary?.status) {
                                SessionStatus.CONNECTED, SessionStatus.FAILED, SessionStatus.DISCONNECTED -> true
                                SessionStatus.CONNECTING, SessionStatus.RECONNECTING -> false
                                null -> seen
                            }
                        }
                    val connectedSummary = settled.firstOrNull {
                        it.id == shareDelivery.sessionId && it.status == SessionStatus.CONNECTED
                    }
                    if (connectedSummary == null) {
                        Toast.makeText(
                            this@MainActivity,
                            "Could not deliver share: session did not connect",
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        val uploadedPaths = mutableListOf<String>()
                        var uploadError: String? = null
                        val baseTimestamp = System.currentTimeMillis()
                        for ((index, attachment) in shareDelivery.attachments.withIndex()) {
                            val result = connectedSummary.connection.uploadFileAttachment(
                                uri = attachment.uri,
                                fallbackMimeType = attachment.mimeType,
                                timestampMs = baseTimestamp + index,
                            )
                            val remotePath = result.getOrElse { err ->
                                uploadError =
                                    "Upload failed for ${attachment.displayName}: ${err.message ?: "SFTP error"}"
                                null
                            }
                            if (remotePath == null) break
                            uploadedPaths.add(remotePath)
                        }
                        val prompt = buildSharedPrompt(
                            subject = shareDelivery.subject,
                            text = shareDelivery.text,
                            uploadedPaths = uploadedPaths,
                            preset = shareDelivery.preset,
                            note = shareDelivery.note,
                        )
                        if (uploadError != null) {
                            Toast.makeText(this@MainActivity, uploadError, Toast.LENGTH_LONG).show()
                            if (prompt.isNotBlank()) {
                                deliverPromptToSession(shareDelivery.sessionId, prompt, sendNow = false)
                            }
                        } else if (prompt.isNotBlank()) {
                            deliverPromptToSession(
                                shareDelivery.sessionId,
                                prompt,
                                sendNow = shareDelivery.sendNow,
                            )
                        }
                    }
                    pendingShareDelivery = null
                }

                LaunchedEffect(scriptsForShortcuts, hostsForShortcuts) {
                    updateDynamicShortcuts(
                        this@MainActivity,
                        scriptsForShortcuts,
                        hostsForShortcuts
                    )
                }

                val runScriptRequestedState by runScriptRequested
                LaunchedEffect(runScriptRequestedState) {
                    if (runScriptRequestedState >= 0) {
                        // Read directly: the shortcuts flow starts empty during a cold launch.
                        scriptDao.getById(runScriptRequestedState)
                            ?.let { scriptRunController.request(it.copy(confirmBeforeRun = true)) }
                        runScriptRequested.value = -1L
                    }
                }

                var shortcutHost by remember { mutableStateOf<HostEntity?>(null) }
                shortcutHost?.let { host ->
                    AlertDialog(
                        onDismissRequest = { shortcutHost = null },
                        title = { Text("Connect to saved host?") },
                        text = { Text("Connect to ${host.username}@${host.hostname}:${host.port}?") },
                        confirmButton = {
                            TextButton(onClick = {
                                shortcutHost = null
                                connectSaved(host)
                            }) { Text("Connect") }
                        },
                        dismissButton = {
                            TextButton(onClick = { shortcutHost = null }) { Text("Cancel") }
                        },
                    )
                }
                val openHostRequestedState by openHostRequested
                LaunchedEffect(openHostRequestedState) {
                    if (openHostRequestedState >= 0) {
                        hostDao.getById(openHostRequestedState)?.let { shortcutHost = it }
                        openHostRequested.value = -1L
                    }
                }

                // The chrome decorates a destination's own root only; anything pushed on top reads
                // as a focused flow. That is also what hoists the terminal above the nav bar: with
                // no bottomBar, Scaffold's contentWindowInsets shrink to the status bar and it gets
                // the whole window.
                val navChromeVisible = subStack.isEmpty()

                val useRail = useNavigationRail(currentWindowAdaptiveInfoV2().windowSizeClass)

                // Identical either way; only the surrounding chrome differs by width class.
                val screenContent: @Composable (PaddingValues) -> Unit = { innerPadding ->
                    BoxWithConstraints(modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)) {
                        val fullWidth =
                            screen is Screen.Terminal || screen is Screen.SftpBrowser || screen is Screen.RemoteEdit
                        CompositionLocalProvider(
                            LocalReadableInset provides if (fullWidth) 0.dp else readableInset(maxWidth),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .consumeWindowInsets(innerPadding)
                                    .then(if (fullWidth) Modifier else Modifier.imePadding())
                            ) {
                                val notificationsBannerVisible by notificationsGranted
                                // Never over the terminal, whose chrome is fixed at two strips - this
                                // made a third, pushing the grid down. It loses nothing by being
                                // absent: it is about sessions running in the background, which is not
                                // what you are looking at.
                                if (!notificationsBannerVisible && summaries.isNotEmpty() && screen !is Screen.Terminal) {
                                    NotificationsDeniedBanner()
                                }
                                when (val current = screen) {
                                    is Screen.Hosts -> {
                                        val hosts by hostDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        val recents by hostDao.observeRecents()
                                            .collectAsState(initial = emptyList())
                                        val scripts by scriptDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        val groups by groupDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        HomeScreen(
                                            hosts = hosts,
                                            recents = recents,
                                            groups = groups,
                                            onUpdateGroup = { scope.launch { groupDao.update(it) } },
                                            onDeleteGroup = { g ->
                                                scope.launch {
                                                    hostDao.clearGroup(g.id)
                                                    groupDao.delete(g)
                                                }
                                            },
                                            onSetHostPositions = { hostDao.setPositions(it) },
                                            onSetGroupPositions = { groupDao.setPositions(it) },
                                            onMoveToGroup = { host, groupId ->
                                                scope.launch { hostDao.update(host.copy(groupId = groupId, position = null)) }
                                            },
                                            scripts = scripts,
                                            liveSessions = summaries,
                                            onQuickConnect = { target: QuickConnectTarget ->
                                                // Offer the saved credential instead of asking for a
                                                // password the vault already holds. `hosts` is the same
                                                // observeAll() the cards are drawn from, so the offer
                                                // can never rest on a staler list than the screen.
                                                val matches = savedHostsMatching(target, hosts)
                                                if (matches.isEmpty()) {
                                                    pendingQuickConnect = target
                                                } else {
                                                    pendingSavedHostOffer =
                                                        SavedHostOffer(target, matches)
                                                }
                                            },
                                            onOpenSession = { id ->
                                                targetSessionId = id
                                                openTerminal()
                                            },
                                            onOpenSessionList = { selectDestination(AppDestination.SESSIONS) },
                                            onConnectSaved = { host -> connectSaved(host) },
                                            onAddHost = {
                                                editingHostId = -1L
                                                push("addEdit")
                                            },
                                            onEditHost = {
                                                editingHostId = it.id
                                                push("addEdit")
                                            },
                                            onDeleteHost = { host ->
                                                scope.launch {
                                                    val blocked = deleteHostWithCleanup(host, hostDao, credentialDao)
                                                    if (blocked != null) {
                                                        scriptRunController.reportError(blocked, title = "Couldn't delete host")
                                                    } else {
                                                        HostStartupPreferences.clear(this@MainActivity.keyValueStore(), host.id)
                                                        TailscalePreferences.clearHostConfig(this@MainActivity.keyValueStore(), host.id)
                                                    }
                                                }
                                            },
                                            onDuplicateHost = { host ->
                                                scope.launch {
                                                    val newHostId = duplicateHost(
                                                        host,
                                                        hostDao,
                                                        terminalProfileDao,
                                                        colorSchemeDao,
                                                        portForwardDao,
                                                        existingHosts = hosts,
                                                    )
                                                    HostStartupPreferences.copy(this@MainActivity.keyValueStore(), host.id, newHostId)
                                                    TailscalePreferences.copyHostConfig(this@MainActivity.keyValueStore(), host.id, newHostId)
                                                    editingHostId = newHostId
                                                    push("addEdit")
                                                }
                                            },
                                            onWakeHost = { host ->
                                                scope.launch {
                                                    val message =
                                                        runCatching { sendMagicPacket(host.macAddress.orEmpty()) }
                                                            .fold(
                                                                { "Wake packet sent to ${host.label ?: host.hostname}" },
                                                                { it.message ?: "Couldn't send the wake packet" },
                                                            )
                                                    Toast.makeText(
                                                        this@MainActivity,
                                                        message,
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            },
                                            reachability = reachability,
                                            reachabilityEnabled = reachabilityEnabled,
                                            onRunScript = { script, host ->
                                                scriptRunController.request(
                                                    script,
                                                    hostId = host.id
                                                )
                                            },
                                            onImportSshConfig = { push("importSshConfig") },
                                            tailscaleConnected = tailscaleStatus.isRunning,
                                            onOpenTailnetPeers = { showTailnetPeers = true },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.AddEditHost -> {
                                        val hosts by hostDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        AddEditHostScreen(
                                            existing = hosts.firstOrNull { it.id == current.hostId },
                                            hostDao = hostDao,
                                            groupDao = groupDao,
                                            credentialVault = credentialVault,
                                            credentialDao = credentialDao,
                                            keyEnrolment = keyEnrolment,
                                            terminalProfileDao = terminalProfileDao,
                                            colorSchemeDao = colorSchemeDao,
                                            keyBarLayoutDao = keyBarLayoutDao,
                                            portForwardDao = portForwardDao,
                                            scriptRunner = scriptRunner,
                                            sessionManager = sessionManager,
                                            onDone = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.Sessions -> {
                                        // Only for resolving each session's display name:
                                        // SessionSummary carries a hostId; the row itself never travels
                                        // with it.
                                        val hosts by hostDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        SessionsListScreen(
                                            summaries = summaries,
                                            hosts = hosts,
                                            onOpenSession = { id ->
                                                targetSessionId = id
                                                openTerminal()
                                            },
                                            onReconnect = sessionManager::reconnectNow,
                                            onClose = sessionManager::closeSession,
                                            onOpenHosts = { selectDestination(AppDestination.HOSTS) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.Terminal -> {
                                        val scripts by scriptDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        val sendToCurrentScripts =
                                            scripts.filter { runCatching { ScriptMode.valueOf(it.mode) }.getOrNull() == ScriptMode.SEND_TO_CURRENT }
                                        // Unfiltered by host: which ones suit the selected session is a
                                        // question only SessionsScreen can answer.
                                        val captureScripts =
                                            scripts.filter { runCatching { ScriptMode.valueOf(it.mode) }.getOrNull() == ScriptMode.CAPTURE }
                                        val hosts by hostDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        SessionsScreen(
                                            sessionManager = sessionManager,
                                            hosts = hosts,
                                            onNewSession = { selectDestination(AppDestination.HOSTS) },
                                            initialSessionId = targetSessionId,
                                            sendToCurrentScripts = sendToCurrentScripts,
                                            captureScripts = captureScripts,
                                            onRunScript = { script, connection ->
                                                scriptRunController.request(
                                                    script,
                                                    connection
                                                )
                                            },
                                            onBrowseFiles = { sessionId, _ ->
                                                if (sessionId != browsingSessionId) browsingPath = "."
                                                browsingSessionId = sessionId
                                                push("sftpBrowser")
                                            },
                                            terminalProfile = terminalProfile,
                                            terminalProfileDao = terminalProfileDao,
                                            keyBarLayoutDao = keyBarLayoutDao,
                                            modifier = Modifier.weight(1f),
                                            onEditRemoteFile = { sessionId, remotePath ->
                                                browsingSessionId = sessionId
                                                editingRemotePath = remotePath
                                                push("remoteEdit")
                                            },
                                            pendingComposerDraft = pendingComposerDraft,
                                            onConsumePendingComposerDraft = { nonce ->
                                                if (pendingComposerDraft?.nonce == nonce) {
                                                    pendingComposerDraft = null
                                                }
                                            },
                                            tailscaleManager = tailscaleManager,
                                        )
                                    }

                                    is Screen.Scripts -> {
                                        val scripts by scriptDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        val hosts by hostDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        ScriptsScreen(
                                            scripts = scripts,
                                            hosts = hosts,
                                            onRun = { scriptRunController.request(it) },
                                            onAdd = {
                                                editingScriptId = -1L
                                                prefillTemplateName = null
                                                push("addEditScript")
                                            },
                                            onEdit = {
                                                editingScriptId = it.id
                                                prefillTemplateName = null
                                                push("addEditScript")
                                            },
                                            onDelete = { script ->
                                                scope.launch {
                                                    scriptDao.delete(
                                                        script
                                                    )
                                                }
                                            },
                                            onHistory = {
                                                historyScriptId = it.id
                                                push("scriptHistory")
                                            },
                                            modifier = Modifier.weight(1f),
                                            onAddFromTemplate = { template ->
                                                editingScriptId = -1L
                                                prefillTemplateName = template.name
                                                push("addEditScript")
                                            },
                                        )
                                    }

                                    is Screen.AddEditScript -> {
                                        val scripts by scriptDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        val hosts by hostDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        // Once per template rather than per composition: the editor
                                        // keys its field state on this value, and toEntity() stamps
                                        // createdAt with the current time, so a fresh entity each
                                        // recomposition would reset the form under the user's fingers.
                                        val prefill = remember(prefillTemplateName) {
                                            ScriptTemplates.ALL.firstOrNull { it.name == prefillTemplateName }
                                                ?.toEntity()
                                        }
                                        ScriptEditorScreen(
                                            existing = scripts.firstOrNull { it.id == current.scriptId },
                                            hosts = hosts,
                                            scriptDao = scriptDao,
                                            onDone = { popBack() },
                                            modifier = Modifier.weight(1f),
                                            prefill = prefill,
                                        )
                                    }

                                    is Screen.ScriptHistory -> {
                                        val scripts by scriptDao.observeAll()
                                            .collectAsState(initial = emptyList())
                                        val runs by scriptRunDao.observeForScript(current.scriptId)
                                            .collectAsState(initial = emptyList())
                                        RunHistoryScreen(
                                            scriptName = scripts.firstOrNull { it.id == current.scriptId }?.name
                                                ?: "Script",
                                            runs = runs,
                                            onBack = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.Settings -> {
                                        SettingsScreen(
                                            colourTheme = colourTheme,
                                            onColourThemeChange = {
                                                AppearancePreferences.setColourTheme(this@MainActivity.keyValueStore(),
                                                    it
                                                )
                                            },
                                            themeMode = themeMode,
                                            onThemeModeChange = {
                                                AppearancePreferences.setThemeMode(this@MainActivity.keyValueStore(),
                                                    it
                                                )
                                            },
                                            exactSchemeColours = exactSchemeColours,
                                            onExactSchemeColoursChange = {
                                                AppearancePreferences.setExactSchemeColours(this@MainActivity.keyValueStore(),
                                                    it
                                                )
                                            },
                                            // Each writes its pref and restarts the probe, which
                                            // re-reads all three.
                                            reachabilityEnabled = reachabilityEnabled,
                                            onReachabilityEnabledChange = {
                                                ReachabilityPreferences.setEnabled(this@MainActivity.keyValueStore(),
                                                    it
                                                )
                                                reachabilityProbe.start()
                                            },
                                            reachabilityInterval = reachabilityInterval,
                                            onReachabilityIntervalChange = {
                                                ReachabilityPreferences.setInterval(this@MainActivity.keyValueStore(),
                                                    it
                                                )
                                                reachabilityProbe.start()
                                            },
                                            reachabilityMetered = reachabilityMetered,
                                            onReachabilityMeteredChange = {
                                                ReachabilityPreferences.setAllowsMetered(this@MainActivity.keyValueStore(),
                                                    it
                                                )
                                                reachabilityProbe.start()
                                            },
                                            automationEnabled = automationEnabled,
                                            onAutomationEnabledChange = {
                                                AutomationPreferences.setEnabled(this@MainActivity.keyValueStore(), it)
                                            },
                                            automationToken = automationToken,
                                            onRegenerateAutomationToken = {
                                                AutomationPreferences.regenerateToken(this@MainActivity.keyValueStore())
                                            },
                                            onOpenTerminalSettings = { push("terminalSettings") },
                                            onOpenKnownHosts = { push("knownHosts") },
                                            onExportConfig = configExporter::writeTo,
                                            onImportConfig = { uri ->
                                                configImporter.readFrom(uri).also {
                                                    // rememberPrefState already reflects the imported
                                                    // values; only the probe needs a deliberate kick.
                                                    reachabilityProbe.start()
                                                }
                                            },
                                            onOpenLicenses = { push("license") },
                                            supporterState = supporterState,
                                            onBecomeSupporter = { purchaseOptionId -> supporterBilling.launchPurchase(this@MainActivity, purchaseOptionId) },
                                            tailscaleManager = tailscaleManager,
                                            onOpenTailnetPeers = { showTailnetPeers = true },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.TerminalSettings -> {
                                        TerminalSettingsScreen(
                                            terminalProfileDao = terminalProfileDao,
                                            colorSchemeDao = colorSchemeDao,
                                            onOpenKeyBarLayouts = { push("keyBarLayouts") },
                                            onBack = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.SftpBrowser -> {
                                        val connection =
                                            summaries.firstOrNull { it.id == current.sessionId }?.connection
                                        if (connection == null) {
                                            // The session closed while this screen was open - nothing
                                            // left to browse.
                                            LaunchedEffect(Unit) { popBack() }
                                        } else {
                                            SftpBrowserScreen(
                                                connection = connection,
                                                onBack = { popBack() },
                                                onEdit = { entry ->
                                                    editingRemotePath = entry.path
                                                    push("remoteEdit")
                                                },
                                                onOpenInTerminal = { path ->
                                                    cdCommand(path)?.let { connection.write(it) }
                                                    targetSessionId = current.sessionId
                                                    popBack()
                                                },
                                                modifier = Modifier.weight(1f),
                                                startPath = browsingPath,
                                                onPathChange = { browsingPath = it },
                                            )
                                        }
                                    }

                                    is Screen.RemoteEdit -> {
                                        RemoteTextEditorScreen(
                                            connection = summaries.firstOrNull { it.id == current.sessionId }?.connection,
                                            sessionId = current.sessionId,
                                            path = current.path,
                                            onBack = { popBack() },
                                            darkTheme = darkTheme,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.KeyBarLayouts -> {
                                        KeyBarLayoutsScreen(
                                            keyBarLayoutDao = keyBarLayoutDao,
                                            onBack = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.Keys -> {
                                        KeysScreen(
                                            credentialDao = credentialDao,
                                            credentialVault = credentialVault,
                                            hostDao = hostDao,
                                            biometricGate = biometricGate,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.KnownHosts -> {
                                        KnownHostsScreen(
                                            knownHostsFile = File(filesDir, KNOWN_HOSTS_FILE_NAME),
                                            onBack = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.License -> {
                                        LicenseScreen(
                                            onBack = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    is Screen.ImportSshConfig -> {
                                        ImportSshConfigScreen(
                                            hostDao = hostDao,
                                            credentialDao = credentialDao,
                                            credentialVault = credentialVault,
                                            onDone = { popBack() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }

                        val pendingHostVerification by hostVerificationGate.pending.collectAsState()
                        pendingHostVerification.values.firstOrNull()
                            ?.let { HostVerificationDialog(it) }

                        val pendingKeyboardInteractive by keyboardInteractiveGate.pending.collectAsState()
                        pendingKeyboardInteractive.values.firstOrNull()
                            ?.let { KeyboardInteractiveDialog(it) }

                        ScriptRunDialogs(
                            scriptRunController,
                            hostsForScriptPicker,
                            groupsForScriptPicker,
                            // A tab switch drops the sub-stack, so never offered over a pushed screen.
                            onOpenHosts = { selectDestination(AppDestination.HOSTS) }.takeIf { subStack.isEmpty() },
                        )

                        // Never shown alongside the password prompt: "Enter password" hands the
                        // same target to it.
                        pendingSavedHostOffer?.let { offer ->
                            QuickConnectSavedHostDialog(
                                target = offer.target,
                                matches = offer.matches,
                                onUseSaved = { host ->
                                    pendingSavedHostOffer = null
                                    connectSaved(host)
                                },
                                onEnterPassword = {
                                    pendingSavedHostOffer = null
                                    pendingQuickConnect = offer.target
                                },
                                onCancel = { pendingSavedHostOffer = null },
                            )
                        }

                        pendingAgentConsent?.let { consent ->
                            AgentForwardingDialog(
                                hostName = consent.host.label?.takeIf { it.isNotBlank() } ?: consent.host.hostname,
                                keys = consent.keys,
                                onForward = { approved ->
                                    val onOpened = consent.onSessionOpened
                                    clearAgentConsent()
                                    connectSavedResolved(consent.host, approved, onSessionOpened = onOpened)
                                },
                                onWithoutForwarding = {
                                    val onOpened = consent.onSessionOpened
                                    clearAgentConsent()
                                    connectSavedResolved(consent.host, onSessionOpened = onOpened)
                                },
                            )
                        }

                        val supportTiers = (supporterState as? SupporterState.Purchasable)?.tiers
                        if (showSupportPrompt && supportTiers != null && isNavAtRoot(destination, subStack)) {
                            SupportPromptDialog(
                                tiers = supportTiers,
                                onBecomeSupporter = { purchaseOptionId ->
                                    showSupportPrompt = false
                                    SupportPreferences.markPromptSettled(this@MainActivity.keyValueStore())
                                    supporterBilling.launchPurchase(this@MainActivity, purchaseOptionId)
                                },
                                onDismiss = {
                                    showSupportPrompt = false
                                    SupportPreferences.markPromptSettled(this@MainActivity.keyValueStore())
                                },
                            )
                        }

                        pendingQuickConnect?.let { target ->
                            QuickConnectPasswordDialog(
                                target = target,
                                onCancel = { pendingQuickConnect = null },
                                onConnect = { password, save ->
                                    pendingQuickConnect = null
                                    val sessionId =
                                        sessionManager.openSession(
                                            ConnectionSpec(
                                                target.host,
                                                target.port,
                                                target.username,
                                                AuthMethod.Password(password),
                                                hostId = null
                                            ),
                                        )
                                    // Recorded here, acted on by the LaunchedEffect below once the
                                    // session is actually CONNECTED. Saving on the tap would
                                    // happily persist a typo.
                                    if (save) pendingCredentialSave =
                                        PendingCredentialSave(sessionId, target, password)
                                    // Quick connect goes through sessionManager directly, having a
                                    // password to hand off, so it needs its own copy of
                                    // openSession's landing behaviour.
                                    targetSessionId = sessionId
                                    openTerminal()
                                },
                            )
                        }

                        if (showTailnetPeers) {
                            TailnetPeersSheet(
                                tailscaleManager = tailscaleManager,
                                onConnectPeer = { peerHost, peerPort, peerUser, useTsSsh, peerPassword, resilientSession, tmuxSessionName ->
                                    val sessionId = sessionManager.openSession(
                                        ConnectionSpec(
                                            hostname = peerHost,
                                            port = peerPort,
                                            username = peerUser,
                                            authMethod = if (useTsSsh) {
                                                AuthMethod.TailscaleSsh
                                            } else {
                                                AuthMethod.Password(peerPassword)
                                            },
                                            hostId = null,
                                            resilientSession = resilientSession,
                                            tmuxSessionName = if (resilientSession) tmuxSessionName else null,
                                            useTailscale = true,
                                            useTailscaleSsh = useTsSsh,
                                        ),
                                    )
                                    targetSessionId = sessionId
                                    openTerminal()
                                },
                                onSavePeer = { peerLabel, peerHost, peerPort, peerUser, useTsSsh, peerPassword, resilientSession, tmuxSessionName ->
                                    scope.launch {
                                        val credId = if (useTsSsh) {
                                            credentialVault.storeKeyboardInteractive(peerLabel)
                                        } else {
                                            credentialVault.storePassword(
                                                peerPassword,
                                                peerLabel,
                                                requireBiometric = false,
                                                activity = this@MainActivity,
                                            )
                                        }
                                        val savedId = hostDao.insert(
                                            HostEntity(
                                                label = peerLabel,
                                                hostname = peerHost,
                                                port = peerPort,
                                                username = peerUser,
                                                credentialId = credId,
                                                lastConnectedAt = null,
                                                createdAt = System.currentTimeMillis(),
                                                resilientSession = resilientSession,
                                                tmuxSessionName = if (resilientSession) tmuxSessionName else null,
                                            ),
                                        )
                                        TailscalePreferences.saveHostConfig(this@MainActivity.keyValueStore(),
                                            savedId,
                                            HostTailscaleConfig(useTailscale = true, useTailscaleSsh = useTsSsh),
                                        )
                                        Toast.makeText(
                                            this@MainActivity,
                                            "Saved $peerLabel",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                                onDismiss = { showTailnetPeers = false },
                            )
                        }

                        val pendingIncomingShare by incomingShareRequested
                        pendingIncomingShare?.let { sharePayload ->
                            IncomingShareSheet(
                                payload = sharePayload,
                                summaries = summaries,
                                hosts = hostsForScriptPicker,
                                preferredSessionId = targetSessionId,
                                onDeliverReadyPrompt = { sessionId, prompt, sendNow ->
                                    clearIncomingShare()
                                    deliverPromptToSession(sessionId, prompt, sendNow)
                                },
                                onQueueForSession = { sessionId, remainingAttachments, preset, note, sendNow ->
                                    clearIncomingShare()
                                    val currentStatus = summaries.firstOrNull { it.id == sessionId }?.status
                                    if (currentStatus == SessionStatus.FAILED || currentStatus == SessionStatus.DISCONNECTED) {
                                        sessionManager.reconnectNow(sessionId)
                                    }
                                    pendingShareDelivery = PendingSessionShareDelivery(
                                        sessionId = sessionId,
                                        subject = sharePayload.subject,
                                        text = sharePayload.text,
                                        attachments = remainingAttachments,
                                        preset = preset,
                                        note = note,
                                        sendNow = sendNow,
                                    )
                                    targetSessionId = sessionId
                                    openTerminal()
                                },
                                onConnectHostAndDeliver = { host, remainingAttachments, preset, note, sendNow ->
                                    clearIncomingShare()
                                    connectSaved(host) { newSessionId ->
                                        pendingShareDelivery = PendingSessionShareDelivery(
                                            sessionId = newSessionId,
                                            subject = sharePayload.subject,
                                            text = sharePayload.text,
                                            attachments = remainingAttachments,
                                            preset = preset,
                                            note = note,
                                            sendNow = sendNow,
                                        )
                                    }
                                },
                                onAddHost = {
                                    clearIncomingShare()
                                    selectDestination(AppDestination.HOSTS)
                                    editingHostId = -1L
                                    push("addEdit")
                                },
                                onDismiss = { clearIncomingShare() },
                            )
                        }
                    }
                }

                if (appLocked.value) {
                    BackHandler(enabled = true) { moveTaskToBack(true) }
                    AppLockOverlay(
                        onUnlockRequest = {
                            biometricGate.authenticateAppLock(this@MainActivity)
                            appLocked.value = false
                            backgroundedAtElapsedMs = null
                        },
                    )
                } else if (useRail) {
                    // Medium/expanded width: a side rail beside the content, both in one Row.
                    // Scaffold has no side-rail slot, so the rail sits outside it and the inner
                    // Scaffold still only handles the status/nav bar insets; the rail's width is
                    // reserved by the Row's weight.
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (navChromeVisible) {
                            ShellwaveNavigationRail(
                                selected = destination,
                                onSelect = ::selectDestination
                            )
                        }
                        Scaffold(modifier = Modifier.weight(1f)) { innerPadding ->
                            screenContent(
                                innerPadding
                            )
                        }
                    }
                } else {
                    // Compact width: Scaffold's own bottomBar slot, so its insets fold into
                    // innerPadding.
                    Scaffold(
                        bottomBar = {
                            if (navChromeVisible) ShellwaveNavigationBar(
                                selected = destination,
                                onSelect = ::selectDestination
                            )
                        },
                    ) { innerPadding -> screenContent(innerPadding) }
                }
            }
        }
    }

    // MainActivity is launchMode="singleTop" (see the manifest), so tapping the notification while
    // the app is already running redelivers here instead of creating a second instance.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Cold start (via [onCreate]) and warm relaunch (via [onNewIntent]) both funnel through here. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_SESSIONS, false) == true) {
            openSessionsRequested.value = true
        }
        intent?.getLongExtra(EXTRA_OPEN_SESSION_ID, -1L)?.takeIf { it >= 0 }
            ?.let { openSessionIdRequested.value = it }
        intent?.getLongExtra(EXTRA_RUN_SCRIPT_ID, -1L)?.takeIf { it >= 0 }
            ?.let { runScriptRequested.value = it }
        intent?.getLongExtra(EXTRA_OPEN_HOST_ID, -1L)?.takeIf { it >= 0 }
            ?.let { openHostRequested.value = it }
        extractIncomingShare(this, intent)?.let { incomingShareRequested.value = it }
    }
}

/**
 * One item per [AppDestination], in enum declaration order.
 *
 * [alwaysShowLabel] stays `true`, so the visible label is also the accessible name and
 * `contentDescription = null` on the [Icon] is correct: a description would make TalkBack read
 * every tab twice.
 */
@Composable
private fun ShellwaveNavigationBar(
    selected: AppDestination,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(modifier = modifier) {
        AppDestination.entries.forEach { destination ->
            NavigationBarItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                icon = { Icon(destination.icon, contentDescription = null) },
                label = { Text(destination.label) },
            )
        }
    }
}

/** [ShellwaveNavigationBar] for medium/expanded widths - rail components, same reasoning. */
@Composable
private fun ShellwaveNavigationRail(
    selected: AppDestination,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationRail(modifier = modifier) {
        AppDestination.entries.forEach { destination ->
            NavigationRailItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                icon = { Icon(destination.icon, contentDescription = null) },
                label = { Text(destination.label) },
            )
        }
    }
}

/** A slim card - it never blocks anything, so a dialog would overstate it. */
@Composable
private fun NotificationsDeniedBanner(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LocalReadableInset.current)
            .padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Text(
            "Notifications are off - running sessions won't show a status, and widget and tile script results only flash up briefly. Enable them in system settings.",
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AppLockOverlay(
    onUnlockRequest: suspend () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var prompting by remember { mutableStateOf(false) }

    fun launchPrompt() {
        if (prompting) return
        prompting = true
        errorMessage = null
        scope.launch {
            try {
                onUnlockRequest()
            } catch (e: Exception) {
                if (!e.isBiometricCancellation()) {
                    errorMessage = e.message ?: "Authentication failed"
                }
            } finally {
                prompting = false
            }
        }
    }

    LaunchedEffect(Unit) {
        launchPrompt()
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "ShellSurge is locked",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "Authenticate with biometrics or your device PIN to access SSH sessions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    enabled = !prompting,
                    onClick = { launchPrompt() },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock")
                }
            }
        }
    }
}
