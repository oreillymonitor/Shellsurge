package io.github.lordofpolls.shellwave.service

import io.github.lordofpolls.shellwave.ssh.SessionManager

/**
 * Implemented by the application object so the foreground [SessionService] (now in
 * `:shared-core`, T021) can reach the process-wide [SessionManager] without depending
 * on `:app`'s DI graph. The app's `ShellwaveApplication` implements this.
 */
interface SessionManagerHolder {
    val sessionManager: SessionManager
}
