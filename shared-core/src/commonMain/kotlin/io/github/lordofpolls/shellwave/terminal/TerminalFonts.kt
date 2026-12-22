package io.github.lordofpolls.shellwave.terminal

/**
 * Affects only [TerminalCanvas]'s glyph grid, never app chrome: the chrome is the app speaking, the
 * grid is the server speaking, and only the latter is themeable.
 *
 * The bundled files are Google Fonts' variable-font releases, one file spanning the whole weight
 * range, though only the regular named instance is ever requested. See /NOTICE for licences.
 */
enum class TerminalFontFamily(val displayName: String, val fontPath: String?) {
    JETBRAINS_MONO("JetBrains Mono", "font/jetbrains_mono.ttf"),
    FIRA_CODE("Fira Code", "font/fira_code.ttf"),
    SOURCE_CODE_PRO("Source Code Pro", "font/source_code_pro.ttf"),
    ROBOTO_MONO("Roboto Mono", "font/roboto_mono.ttf"),
    CUSTOM("Custom font...", null),
    ;

    companion object {
        fun fromStored(name: String?): TerminalFontFamily =
            entries.firstOrNull { it.name == name } ?: JETBRAINS_MONO
    }
}

