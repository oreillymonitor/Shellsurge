package io.github.lordofpolls.shellwave.ui.design

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ClipEntry

/**
 * Monotonic clock in milliseconds, origin unspecified (only differences are used,
 * e.g. session uptime). Android uses SystemClock.elapsedRealtime so values match
 * the ones SessionManager stamps; desktop uses nanoTime.
 */
expect fun monotonicNowMs(): Long

/**
 * Platform dynamic (Material You wallpaper) color scheme, or null where the
 * platform has no such concept (desktop falls back to the schematic schemes).
 */
@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

/** A clipboard entry carrying plain [text] (ClipData on Android, AWT transferable on desktop). */
expect fun textClipEntry(text: String): ClipEntry
