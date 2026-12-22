package io.github.lordofpolls.shellwave.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Android clipboard via the system ClipboardManager. */
class AndroidPlatformClipboard(context: Context) : PlatformClipboard {
    private val clipboard =
        context.applicationContext.getSystemService(ClipboardManager::class.java)

    override fun copyText(label: String, text: String) {
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun pasteText(): String? =
        clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.text?.toString()

    // No PRIMARY selection concept on Android.
    override fun pastePrimarySelection(): String? = null
}

/** Android link opening via ACTION_VIEW; http/https only. */
class AndroidPlatformLinkOpener(context: Context) : PlatformLinkOpener {
    private val appContext: Context = context.applicationContext

    override suspend fun openExternalUrl(url: String): Boolean {
        val scheme = url.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (scheme != "http" && scheme != "https") return false
        return withContext(Dispatchers.Main) {
            runCatching {
                appContext.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
        }
    }
}

/**
 * Android appearance: uiMode night mask snapshot (Android recreates activities on
 * uiMode change, so a live flow adds nothing here). Accent colour is optional in
 * the contract and left null - Android dynamic colour flows through ShellwaveTheme.
 */
class AndroidSystemAppearanceProvider(context: Context) : SystemAppearanceProvider {
    override val isSystemDark: StateFlow<Boolean> = MutableStateFlow(
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    )
    override val systemAccentColorArgb: StateFlow<Int?> = MutableStateFlow(null)
    override fun systemUiFontFamily(): String? = null
}
