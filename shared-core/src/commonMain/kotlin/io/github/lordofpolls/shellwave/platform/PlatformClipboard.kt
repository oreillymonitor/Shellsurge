package io.github.lordofpolls.shellwave.platform

/** Clipboard access (contracts/platform-interfaces.md §3). */
interface PlatformClipboard {
    /** Copies [text] to the system CLIPBOARD selection. */
    fun copyText(label: String, text: String)

    /** Reads the system CLIPBOARD selection, or null when empty/unavailable. */
    fun pasteText(): String?

    /**
     * Reads the PRIMARY selection (middle-click paste on Linux/X11/Wayland).
     * Null on Android and where the platform cannot provide it.
     */
    fun pastePrimarySelection(): String?

    /**
     * Publishes [text] as the PRIMARY selection (X11 selection-on-copy convention the
     * desktop pointer overlay uses on drag release). No-op by default (Android has no
     * PRIMARY selection); desktop overrides best-effort via xsel/xclip.
     */
    fun copyPrimarySelection(text: String) = Unit
}
