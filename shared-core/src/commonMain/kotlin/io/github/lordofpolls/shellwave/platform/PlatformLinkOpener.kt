package io.github.lordofpolls.shellwave.platform

/** Opens external URLs in the host browser (contracts/platform-interfaces.md §4). */
interface PlatformLinkOpener {
    /**
     * Opens [url] externally. Only http/https URLs are honoured; anything else
     * (or a platform with no handler) returns false.
     */
    suspend fun openExternalUrl(url: String): Boolean
}
