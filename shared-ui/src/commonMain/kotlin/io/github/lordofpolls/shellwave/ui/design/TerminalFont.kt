package io.github.lordofpolls.shellwave.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import io.github.lordofpolls.shellwave.terminal.TerminalFontFamily
import io.github.lordofpolls.shellwave.shared.ui.resources.Res
import io.github.lordofpolls.shellwave.shared.ui.resources.fira_code
import io.github.lordofpolls.shellwave.shared.ui.resources.jetbrains_mono
import io.github.lordofpolls.shellwave.shared.ui.resources.roboto_mono
import io.github.lordofpolls.shellwave.shared.ui.resources.source_code_pro

/**
 * A [TerminalFontFamily] as a Compose [FontFamily], for the desktop terminal grid the same way
 * [ChromeMonoFontFamily] serves app chrome. One file per family from the same bundled
 * `composeResources/font` set the enum's [TerminalFontFamily.fontPath] names; only the regular
 * named instance is requested, exactly like the Android canvas.
 *
 * [TerminalFontFamily.CUSTOM] is an Android SAF-uri concept with no desktop equivalent (the JVM
 * target has no SAF); it falls back to JetBrains Mono rather than offering a picker that cannot
 * keep its promise.
 */
@Composable
fun TerminalFontFamily.asComposeFontFamily(): FontFamily = when (this) {
    TerminalFontFamily.JETBRAINS_MONO, TerminalFontFamily.CUSTOM ->
        FontFamily(
            org.jetbrains.compose.resources.Font(
                Res.font.jetbrains_mono,
                weight = FontWeight.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(400)),
            )
        )

    TerminalFontFamily.FIRA_CODE ->
        FontFamily(
            org.jetbrains.compose.resources.Font(
                Res.font.fira_code,
                weight = FontWeight.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(400)),
            )
        )

    TerminalFontFamily.SOURCE_CODE_PRO ->
        FontFamily(
            org.jetbrains.compose.resources.Font(
                Res.font.source_code_pro,
                weight = FontWeight.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(400)),
            )
        )

    TerminalFontFamily.ROBOTO_MONO ->
        FontFamily(
            org.jetbrains.compose.resources.Font(
                Res.font.roboto_mono,
                weight = FontWeight.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(400)),
            )
        )
}
