package io.github.lordofpolls.shellwave.terminal

import com.termux.terminal.TerminalColors
import com.termux.terminal.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The built-in colour presets and the two application points, tested against the real vendored
 * engine (the desktop compiles the same `com.termux.terminal` sources Android runs, via the
 * shim). These are the exact functions the desktop Settings pane calls when a scheme changes.
 */
class TerminalColorSchemePresetsTest {

    @Test
    fun presetsAreCompleteWellFormedAndNamed() {
        assertEquals(24, BuiltInColorSchemes.ALL.size)
        assertEquals("preset names must be unique", 24, BuiltInColorSchemes.ALL.map { it.name }.toSet().size)
        BuiltInColorSchemes.ALL.forEach { scheme ->
            assertEquals("16 ANSI colours in ${scheme.name}", 16, scheme.ansiColors().size)
            // Every name carries a committed foreground/background pair - the map is the single
            // source for those two values, so a rename without a map edit fails here.
            assertTrue(
                "no committed fg/bg pair for ${scheme.name}",
                BUILT_IN_SCHEME_FOREGROUND_BACKGROUND.containsKey(scheme.name),
            )
            assertEquals(
                "fg/bg pair must match the built-in for ${scheme.name}",
                BUILT_IN_SCHEME_FOREGROUND_BACKGROUND.getValue(scheme.name).foreground,
                scheme.foreground,
            )
            listOf(scheme.background, scheme.foreground, scheme.cursor, scheme.selection).forEach {
                assertTrue("colour missing alpha in ${scheme.name}: ${it.toHexColorString()}", (it and 0xFF000000.toInt()) != 0)
            }
        }
    }

    @Test
    fun liveApplicationWritesEveryEngineIndex() {
        // Materialize the default first: it reads a fresh engine scheme, and this test mutates
        // nothing static.
        val dracula = BuiltInColorSchemes.ALL.first { it.name == "Dracula" }
        val colors = TerminalColors()
        applyColorSchemeLive(dracula, colors)
        val current = colors.mCurrentColors
        dracula.ansiColors().forEachIndexed { index, colour ->
            assertEquals("ANSI $index", colour, current[index])
        }
        assertEquals(dracula.foreground, current[TextStyle.COLOR_INDEX_FOREGROUND])
        assertEquals(dracula.background, current[TextStyle.COLOR_INDEX_BACKGROUND])
        assertEquals(dracula.cursor, current[TextStyle.COLOR_INDEX_CURSOR])
    }

    @Test
    fun defaultSchemeMirrorsTheEnginePalette() {
        val engine = com.termux.terminal.TerminalColorScheme()
        assertEquals(engine.mDefaultColors[TextStyle.COLOR_INDEX_BACKGROUND], DEFAULT_COLOR_SCHEME.background)
        assertEquals(engine.mDefaultColors[TextStyle.COLOR_INDEX_FOREGROUND], DEFAULT_COLOR_SCHEME.foreground)
        assertEquals(engine.mDefaultColors[TextStyle.COLOR_INDEX_CURSOR], DEFAULT_COLOR_SCHEME.cursor)
        DEFAULT_COLOR_SCHEME.ansiColors().forEachIndexed { index, colour ->
            assertEquals("ANSI $index", engine.mDefaultColors[index], colour)
        }
    }

    @Test
    fun asDefaultMutatesTheEngineTemplate() {
        val nord = BuiltInColorSchemes.ALL.first { it.name == "Nord" }
        applyColorSchemeAsDefault(nord)
        try {
            assertEquals(nord.background, TerminalColors.COLOR_SCHEME.mDefaultColors[TextStyle.COLOR_INDEX_BACKGROUND])
            assertEquals(nord.foreground, TerminalColors.COLOR_SCHEME.mDefaultColors[TextStyle.COLOR_INDEX_FOREGROUND])
            assertEquals(nord.cursor, TerminalColors.COLOR_SCHEME.mDefaultColors[TextStyle.COLOR_INDEX_CURSOR])
        } finally {
            // Restore the engine's own defaults so later tests (and any later use of the static
            // template in the same JVM) are not left with Nord baked in.
            applyColorSchemeAsDefault(DEFAULT_COLOR_SCHEME)
        }
    }
}
