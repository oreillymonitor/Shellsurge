package io.github.lordofpolls.shellwave.terminal

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import io.github.lordofpolls.shellwave.shared.ui.resources.Res
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val LOG_TAG = "TerminalFonts"

/**
 * Never throws. A revoked SAF permission or a deleted custom font falls back to the bundled default
 * instead of crashing the terminal.
 */
fun resolveTerminalTypeface(
    context: Context,
    fontFamily: TerminalFontFamily,
    customFontUri: String?
): Typeface {
    if (fontFamily == TerminalFontFamily.CUSTOM) {
        val loaded = customFontUri?.let { loadCustomTypeface(context, it) }
        if (loaded != null) return loaded
        Log.w(
            LOG_TAG,
            "Custom font unavailable (uri=$customFontUri) - falling back to bundled default"
        )
    }
    val path =
        (if (fontFamily == TerminalFontFamily.CUSTOM) TerminalFontFamily.JETBRAINS_MONO else fontFamily).fontPath
    return path?.let { loadBundledTypeface(context, it) } ?: Typeface.MONOSPACE
}

private fun loadCustomTypeface(context: Context, uriString: String): Typeface? =
    runCatching {
        val uri = Uri.parse(uriString)
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            Typeface.Builder(pfd.fileDescriptor).build()
        }
    }.onFailure { e -> Log.w(LOG_TAG, "Failed to load custom font $uriString: ${e.message}") }
        .getOrNull()

private val bundledTypefaces = ConcurrentHashMap<String, Typeface>()

/** Bundled fonts now live in :shared-ui composeResources (T013); load once, then cache. */
private fun loadBundledTypeface(context: Context, path: String): Typeface? =
    bundledTypefaces[path] ?: runCatching {
        val bytes = runBlocking { Res.readBytes(path) }
        val file = File(context.cacheDir, "fonts/$path").apply {
            parentFile?.mkdirs()
            if (!exists()) writeBytes(bytes)
        }
        Typeface.Builder(file).setWeight(400).build()?.also { bundledTypefaces[path] = it }
    }.onFailure { e -> Log.w(LOG_TAG, "Bundled font $path unavailable: ${e.message}") }
        .getOrNull()
