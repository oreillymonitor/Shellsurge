package io.github.lordofpolls.shellwave.di

import android.content.Context
import io.github.lordofpolls.shellwave.ShellwaveApplication
import io.github.lordofpolls.shellwave.core.billing.SupporterBilling
import io.github.lordofpolls.shellwave.core.crypto.BiometricGate
import io.github.lordofpolls.shellwave.core.crypto.CredentialVault
import io.github.lordofpolls.shellwave.core.crypto.VaultCrypto
import io.github.lordofpolls.shellwave.core.db.createShellwaveDatabase
import io.github.lordofpolls.shellwave.core.net.HostReachabilityProbe
import io.github.lordofpolls.shellwave.core.net.TailscaleManager
import io.github.lordofpolls.shellwave.core.net.AndroidTailscaleBackend
import io.github.lordofpolls.shellwave.feature.settings.AndroidConfigExporter
import io.github.lordofpolls.shellwave.feature.settings.AndroidConfigImporter
import io.github.lordofpolls.shellwave.platform.AndroidPlatformClipboard
import io.github.lordofpolls.shellwave.platform.AndroidPlatformLinkOpener
import io.github.lordofpolls.shellwave.platform.AndroidFileTransfer
import io.github.lordofpolls.shellwave.platform.AndroidPlatformNotifier
import io.github.lordofpolls.shellwave.platform.AndroidSystemAppearanceProvider
import io.github.lordofpolls.shellwave.platform.keyValueStore
import io.github.lordofpolls.shellwave.service.SessionAlerts
import io.github.lordofpolls.shellwave.ssh.HostVerificationGate
import io.github.lordofpolls.shellwave.ssh.KeyEnrolment
import io.github.lordofpolls.shellwave.ssh.KeyboardInteractiveGate
import io.github.lordofpolls.shellwave.ssh.KNOWN_HOSTS_FILE_NAME
import io.github.lordofpolls.shellwave.ssh.ScriptRunner
import io.github.lordofpolls.shellwave.ssh.SessionManager
import io.github.lordofpolls.shellwave.ssh.SignatureGate

/** The process-wide manual DI graph, reached from anywhere via [appContainer]. */
fun Context.appContainer(): AndroidAppContainer =
    (applicationContext as ShellwaveApplication).container

/**
 * Android wiring for the DI graph (T012, replaces Hilt). The platform-neutral core
 * ([AppContainer]: database, DAOs, preference store) is built here with Android
 * implementations; the Android-only singletons are lazy vals wired by hand.
 *
 * [supporterBillingProvider] is supplied from the flavour source set because the
 * billing implementation differs per flavour (FOSS stub here; Play Billing is
 * proprietary and stays out of this module).
 */
class AndroidAppContainer(
    context: Context,
    supporterBillingProvider: () -> SupporterBilling,
) {
    private val appContext: Context = context.applicationContext

    val core: AppContainer by lazy {
        AppContainer(
            databaseProvider = { createShellwaveDatabase(appContext) },
            keyValueStore = appContext.keyValueStore(),
            platformClipboard = AndroidPlatformClipboard(appContext),
            platformLinkOpener = AndroidPlatformLinkOpener(appContext),
            systemAppearance = AndroidSystemAppearanceProvider(appContext),
            platformFileTransfer = AndroidFileTransfer(appContext),
            platformNotifier = AndroidPlatformNotifier(appContext),
        )
    }

    // --- Shared-core database access (DatabaseModule's old @Provides, by hand) ---
    val database get() = core.database
    val hostDao get() = core.hostDao
    val credentialDao get() = core.credentialDao
    val terminalProfileDao get() = core.terminalProfileDao
    val colorSchemeDao get() = core.colorSchemeDao
    val keyBarLayoutDao get() = core.keyBarLayoutDao
    val scriptDao get() = core.scriptDao
    val scriptRunDao get() = core.scriptRunDao
    val portForwardDao get() = core.portForwardDao
    val groupDao get() = core.groupDao

    // --- Vault & gates ---
    val vaultCrypto: VaultCrypto by lazy { VaultCrypto() }
    val biometricGate: BiometricGate by lazy { BiometricGate() }
    val keyboardInteractiveGate: KeyboardInteractiveGate by lazy { KeyboardInteractiveGate() }
    val signatureGate: SignatureGate by lazy { SignatureGate() }
    val hostVerificationGate: HostVerificationGate by lazy { HostVerificationGate() }

    val credentialVault: CredentialVault by lazy {
        CredentialVault(
            vaultCrypto = vaultCrypto,
            credentialDao = credentialDao,
            biometricGate = biometricGate,
            keyboardInteractiveGate = keyboardInteractiveGate,
            signatureGate = signatureGate,
        )
    }

    // --- Session machinery ---
    val sessionAlerts: SessionAlerts by lazy { SessionAlerts(appContext) }
    val tailscaleManager: TailscaleManager by lazy { TailscaleManager(appContext) }

    /** Shared-contract facade over [tailscaleManager] (T038). */
    val tailscaleBackend: AndroidTailscaleBackend by lazy {
        AndroidTailscaleBackend(tailscaleManager, appContext.keyValueStore())
    }

    val scriptRunner: ScriptRunner by lazy {
        ScriptRunner(
            knownHostsFile = java.io.File(appContext.filesDir, KNOWN_HOSTS_FILE_NAME),
            keyValueStore = appContext.keyValueStore(),
            hostVerificationGate = hostVerificationGate,
            keyboardInteractiveGate = keyboardInteractiveGate,
        )
    }

    val keyEnrolment: KeyEnrolment by lazy { KeyEnrolment(scriptRunner) }

    val sessionManager: SessionManager by lazy {
        SessionManager(
            context = appContext,
            hostDao = hostDao,
            terminalProfileDao = terminalProfileDao,
            colorSchemeDao = colorSchemeDao,
            portForwardDao = portForwardDao,
            hostVerificationGate = hostVerificationGate,
            keyboardInteractiveGate = keyboardInteractiveGate,
            sessionAlerts = sessionAlerts,
            tailscaleManager = tailscaleManager,
        )
    }

    // --- Misc singletons ---
    val hostReachabilityProbe: HostReachabilityProbe by lazy {
        HostReachabilityProbe(appContext, hostDao)
    }
    val configExporter: AndroidConfigExporter by lazy { AndroidConfigExporter(appContext, database) }
    val configImporter: AndroidConfigImporter by lazy { AndroidConfigImporter(appContext, database) }
    val supporterBilling: SupporterBilling by lazy { supporterBillingProvider() }
}
