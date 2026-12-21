package io.github.lordofpolls.shellwave.core.prefs

import io.github.lordofpolls.shellwave.platform.KeyValueStore

import io.github.lordofpolls.shellwave.core.prefs.AutomationPreferences.regenerateToken
import io.github.lordofpolls.shellwave.platform.secureRandomBytes

private const val KEY_AUTOMATION_ENABLED = "automation_enabled"
private const val KEY_AUTOMATION_TOKEN = "automation_token"

/** 32 characters, short enough to eyeball whether a paste into Tasker landed. */
private const val TOKEN_BYTES = 24

/**
 * URL-safe Base64, no padding: this gets pasted into a Tasker extra and typed into
 * `adb shell am start`, where `+`, `/` and `=` all need quoting, and a token that only works when
 * quoted right gets reported as a broken app.
 */
fun newAutomationToken(bytes: ByteArray = secureRandomBytes(TOKEN_BYTES)): String = base64UrlNoPadding(bytes)

/** RFC 4648 base64url without padding, pure Kotlin for commonMain. */
private fun base64UrlNoPadding(bytes: ByteArray): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val out = StringBuilder((bytes.size + 2) / 3 * 4)
    var i = 0
    while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xFF
        val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
        val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
        out.append(alphabet[b0 ushr 2])
        out.append(alphabet[((b0 and 0x3) shl 4) or (b1 ushr 4)])
        if (i + 1 < bytes.size) out.append(alphabet[((b1 and 0xF) shl 2) or (b2 ushr 6)])
        if (i + 2 < bytes.size) out.append(alphabet[b2 and 0x3F])
        i += 3
    }
    return out.toString()
}

/**
 * Pure and outside [AutomationPreferences] so a JVM test can pin the gate without tapping through
 * Settings.
 *
 * The refusals name which gate stopped the request. Whoever is setting the automation up is who
 * reads them, and an unexplained silence gets debugged by switching safeguards off one at a time.
 */
fun automationRefusal(
    enabled: Boolean,
    storedToken: String?,
    providedToken: String?
): String? {
    // Before the token, so "I never turned this on" never depends on comparing against a token that
    // does not exist yet.
    if (!enabled || storedToken.isNullOrEmpty()) {
        return "ShellSurge is not accepting automation requests. Turn on \"Let other apps run scripts\" in Settings first."
    }
    if (providedToken.isNullOrEmpty()) {
        return "This request carried no token. Copy the token from ShellSurge's Settings into the intent's \"token\" extra."
    }
    if (!tokensMatch(storedToken, providedToken)) {
        return "This request's token does not match. Copy the current token from ShellSurge's Settings - generating a new one revokes the old."
    }
    return null
}

/** Constant-time over the UTF-8 bytes. The signal is faint across a `startActivity` boundary. */
private fun tokensMatch(stored: String, provided: String): Boolean {
    val a = stored.encodeToByteArray()
    val b = provided.encodeToByteArray()
    var diff = a.size xor b.size
    val n = maxOf(a.size, b.size)
    for (i in 0 until n) {
        val x = if (i < a.size) a[i].toInt() else 0
        val y = if (i < b.size) b[i].toInt() else 0
        diff = diff or (x xor y)
    }
    return diff == 0
}

/**
 * The master switch and the shared secret `AutomationTriggerActivity` checks before it starts
 * anything.
 *
 * SharedPreferences and not the vault, which fits what the token is worth: a capability to ask, not
 * a credential. Holding it lets an app request a script the user separately marked allowAutomation
 * and nothing else. Sealing it in the Keystore would imply it guards more than it does, and would
 * make reading it to paste into Tasker the awkward operation.
 *
 * Off by default, and enabling mints the token in the same step, so the switch is never on with
 * nothing behind it.
 */
object AutomationPreferences {
    fun isEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_AUTOMATION_ENABLED, false)

    /**
     * Switching off leaves the token alone, so turning the feature off to think about it does not mean
     * re-pasting into every task afterwards. Revoking is [regenerateToken]'s job.
     */
    fun setEnabled(store: KeyValueStore, enabled: Boolean) {
        store.putBoolean(KEY_AUTOMATION_ENABLED, enabled)
        if (enabled && token(store).isNullOrEmpty()) {
            store.putString(KEY_AUTOMATION_TOKEN, newAutomationToken())
        }
    }

    fun token(store: KeyValueStore): String? = store.getString(KEY_AUTOMATION_TOKEN, null)

    /** The old token stops working at once, so every task still holding it breaks. */
    fun regenerateToken(store: KeyValueStore): String {
        val token = newAutomationToken()
        store.putString(KEY_AUTOMATION_TOKEN, token)
        return token
    }

    fun refusalFor(store: KeyValueStore, providedToken: String?): String? =
        automationRefusal(isEnabled(store), token(store), providedToken)

}
