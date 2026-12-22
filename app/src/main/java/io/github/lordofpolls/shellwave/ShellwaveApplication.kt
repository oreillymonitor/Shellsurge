package io.github.lordofpolls.shellwave

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.lordofpolls.shellwave.di.AndroidAppContainer
import io.github.lordofpolls.shellwave.di.createAndroidAppContainer
import io.github.lordofpolls.shellwave.core.db.dao.CredentialDao
import io.github.lordofpolls.shellwave.core.net.HostReachabilityProbe
import io.github.lordofpolls.shellwave.core.net.TailscaleCrashDiagnostics
import io.github.lordofpolls.shellwave.ssh.sweepOrphanedHardwareKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.security.Security

/**
 * Android ships a stripped-down "BC" security provider. sshj needs the full BouncyCastle
 * implementation, so it must be swapped in before any sshj call is made: this is the single most
 * common way sshj-on-Android goes wrong.
 *
 * Also where `HostReachabilityProbe` is bound to the process lifecycle. It has to be here and not
 * in an activity or a composable: `ProcessLifecycleOwner` is the only observer that distinguishes
 * "the user left the app" from "the screen rotated", and probing must stop for the first and
 * survive the second.
 */
class ShellwaveApplication : Application(), io.github.lordofpolls.shellwave.service.SessionManagerHolder {

    override val sessionManager: io.github.lordofpolls.shellwave.ssh.SessionManager
        get() = container.sessionManager

    /** The process-wide manual DI graph (T012, replaces Hilt). */
    val container: AndroidAppContainer by lazy { createAndroidAppContainer(applicationContext) }

    private val reachabilityProbe: HostReachabilityProbe by lazy { container.hostReachabilityProbe }
    private val credentialDao: CredentialDao by lazy { container.credentialDao }

    override fun onCreate() {
        val startedAt = System.currentTimeMillis()
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            TailscaleCrashDiagnostics.recordUncaughtException(this, thread.name, throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
        Security.removeProvider("BC")
        Security.insertProviderAt(BouncyCastleProvider(), 1)
        Thread({ runCatching { File(cacheDir, "open-with").deleteRecursively() } }, "open-with-cleanup")
            .apply { isDaemon = true }
            .start()

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    reachabilityProbe.start()
                }

                override fun onStop(owner: LifecycleOwner) {
                    reachabilityProbe.stop()
                }
            },
        )

        ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val referenced = credentialDao.observeAll().first()
                    .mapNotNull { it.keystoreAlias }
                    .toSet()
                sweepOrphanedHardwareKeys(referenced, startedAt)
            }
        }
    }
}
