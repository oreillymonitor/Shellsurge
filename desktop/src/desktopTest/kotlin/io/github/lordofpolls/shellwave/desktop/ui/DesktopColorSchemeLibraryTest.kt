package io.github.lordofpolls.shellwave.desktop.ui

import io.github.lordofpolls.shellwave.terminal.ansiColors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopColorSchemeLibraryTest {

    private val darkBackground = "#101010"
    private val lightBackground = "#fafafa"

    private fun ansiHex(start: Int): List<String> =
        (0 until 16).map { "#%06X".format(start + it) }

    @Test
    fun `parses Gogh catalog and skips incomplete entries`() {
        val darkAnsi = ansiHex(0x100000).joinToString(",") { "\"$it\"" }
        val lightAnsi = ansiHex(0x200000).joinToString(",") { "\"$it\"" }
        val json = """
            [
              {"n":"Dracula","b":"#282a36","f":"#f8f8f2","c":"#f8f8f2","a":[$darkAnsi]},
              {"n":"Paper","b":"#ffffff","f":"#000000","a":[$lightAnsi]},
              {"n":"Broken","b":"#000000","f":"#ffffff","a":["#000000"]},
              {"n":"","b":"#000000","f":"#ffffff","a":[$darkAnsi]}
            ]
        """.trimIndent()

        val themes = parseGoghCatalogJson(json)

        assertEquals(listOf("Dracula", "Paper"), themes.map { it.name })
        assertEquals(16, themes.first().ansiColors().size)
        assertEquals(0xFF282A36.toInt(), themes.first().background)
        assertEquals(0xFF000000.toInt(), themes[1].cursor)
        assertFalse(themes.first().isBuiltIn)
    }

    @Test
    fun `imports Gogh JSON with one-indexed color keys`() {
        val colors = (1..16).joinToString(",\n") { i ->
            "\"color_${i.toString().padStart(2, '0')}\": \"#%06X\"".format(0x300000 + i)
        }
        val json = """
            {
              "name": "Gogh JSON",
              "background": "$darkBackground",
              "foreground": "#eeeeee",
              $colors
            }
        """.trimIndent()

        val scheme = importColorScheme(json).getOrThrow()

        assertEquals("Gogh JSON", scheme.name)
        assertEquals(0xFF101010.toInt(), scheme.background)
        assertEquals(0xFF300001.toInt(), scheme.ansiColors()[0])
        assertEquals(0xFF300010.toInt(), scheme.ansiColors()[15])
        assertFalse(scheme.isBuiltIn)
    }

    @Test
    fun `imports Gogh YAML with one-indexed color keys`() {
        val colors = (1..16).joinToString("\n") { i ->
            "color_${i.toString().padStart(2, '0')}: \"#%06X\"".format(0x400000 + i)
        }
        val yaml = """
            name: Gogh YAML
            background: "$darkBackground"
            foreground: "#eeeeee"
            $colors
        """.trimIndent()

        val scheme = importColorScheme(yaml).getOrThrow()

        assertEquals("Gogh YAML", scheme.name)
        assertEquals(0xFF400001.toInt(), scheme.ansiColors()[0])
        assertEquals(0xFF400010.toInt(), scheme.ansiColors()[15])
    }

    @Test
    fun `imports Ghostty palette notation and derives cursor`() {
        val palette = (0 until 16).joinToString("\n") { i -> "palette = $i=#%06X".format(0x500000 + i) }
        val text = """
            background = $lightBackground
            foreground = #111111
            $palette
        """.trimIndent()

        val scheme = importColorScheme(text).getOrThrow()

        assertEquals(0xFFFAFAFA.toInt(), scheme.background)
        assertEquals(0xFF000000.toInt(), scheme.cursor)
        assertEquals(0xFF500000.toInt(), scheme.ansiColors()[0])
    }

    @Test
    fun `splits themes into light and dark tones`() {
        assertTrue(SchemeTone.ALL.matches(0xFF000000.toInt()))
        assertTrue(SchemeTone.DARK.matches(0xFF000000.toInt()))
        assertFalse(SchemeTone.LIGHT.matches(0xFF000000.toInt()))
        assertTrue(SchemeTone.LIGHT.matches(0xFFFFFFFF.toInt()))
        assertFalse(SchemeTone.DARK.matches(0xFFFFFFFF.toInt()))
    }

    @Test
    fun `bundled Gogh catalog loads through compose resources`() = runBlocking {
        val themes = loadGoghThemes()

        assertTrue("expected the bundled catalog, got ${themes.size}", themes.size > 100)
        assertTrue(themes.any { it.name.equals("Dracula", ignoreCase = true) })
        assertTrue(themes.any { SchemeTone.LIGHT.matches(it.background) })
        assertTrue(themes.any { SchemeTone.DARK.matches(it.background) })
    }

    @Test
    fun `rejects text with no recognizable colours`() {
        assertTrue(importColorScheme("just some words").isFailure)
        assertTrue(importColorScheme("").isFailure)
    }
}
