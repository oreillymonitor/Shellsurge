package io.github.lordofpolls.shellwave.ui.design

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.StringSelection

actual fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000

@OptIn(ExperimentalComposeUiApi::class)
actual fun textClipEntry(text: String): ClipEntry = ClipEntry(StringSelection(text))

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null
