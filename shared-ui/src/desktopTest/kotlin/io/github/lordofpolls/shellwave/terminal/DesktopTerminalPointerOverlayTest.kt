package io.github.lordofpolls.shellwave.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalSessionClient
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** T023: xterm mouse report encoding (SGR 1006 and legacy) and link pointer behavior. */
class DesktopTerminalPointerOverlayTest {

    private val sgr = TerminalMouseModeState(activeTrackingMode = 1002, sgrEncoding = true)
    private val legacy = TerminalMouseModeState(activeTrackingMode = 1000, sgrEncoding = false)

    private class FakeClipboard : PlatformClipboard {
        val primaryCopies = mutableListOf<String>()
        override fun copyText(label: String, text: String) = Unit
        override fun pasteText(): String? = null
        override fun pastePrimarySelection(): String? = null
        override fun copyPrimarySelection(text: String) {
            primaryCopies += text
        }
    }

    private class FakeLinkOpener : PlatformLinkOpener {
        override suspend fun openExternalUrl(url: String): Boolean = true
    }

    private fun emulatorWith(text: String, cols: Int = 80, rows: Int = 10): TerminalEmulator {
        val out = object : TerminalOutput() {
            override fun write(data: ByteArray?, offset: Int, count: Int) = Unit
            override fun titleChanged(oldTitle: String?, newTitle: String?) = Unit
            override fun onCopyTextToClipboard(text: String?) = Unit
            override fun onPasteTextFromClipboard() = Unit
            override fun onBell() = Unit
            override fun onColorsChanged() = Unit
        }
        val client = object : TerminalSessionClient {
            override fun onTerminalCursorStateChange(state: Boolean) = Unit
            override fun getTerminalCursorStyle(): Int? = null
            override fun logError(tag: String?, message: String?) = Unit
            override fun logWarn(tag: String?, message: String?) = Unit
            override fun logInfo(tag: String?, message: String?) = Unit
            override fun logDebug(tag: String?, message: String?) = Unit
            override fun logVerbose(tag: String?, message: String?) = Unit
        }
        val emu = TerminalEmulator(out, cols, rows, 0, 0, 128, client)
        val bytes = text.toByteArray(Charsets.UTF_8)
        emu.append(bytes, bytes.size)
        return emu
    }

    @Test
    fun sgrWheelUpPress() {
        assertArrayEquals(
            "\u001B[<64;5;3M".toByteArray(Charsets.UTF_8),
            mouseReport(sgr, button = 64, x = 5, y = 3, pressed = true),
        )
    }

    @Test
    fun sgrReleaseUsesLowercaseM() {
        assertArrayEquals(
            "\u001B[<0;5;3m".toByteArray(Charsets.UTF_8),
            mouseReport(sgr, button = 0, x = 5, y = 3, pressed = false),
        )
    }

    @Test
    fun legacyPressPacksBytes() {
        // ESC [ M, then button+32, x+32, y+32.
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 32, 37, 35),
            mouseReport(legacy, button = 0, x = 5, y = 3, pressed = true),
        )
    }

    @Test
    fun legacyReleaseAddsThreeToButton() {
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 35, 37, 35),
            mouseReport(legacy, button = 0, x = 5, y = 3, pressed = false),
        )
    }

    @Test
    fun resolveOpenableUrlUsesTargetNotDisplayLabel() {
        val osc8 = TerminalLink(
            type = LinkType.URL,
            text = "https://example.com/docs",
            startCol = 0,
            endCol = 3,
            row = 0,
            displayLabel = "Docs",
        )
        assertEquals("https://example.com/docs", resolveOpenableUrl(osc8))

        val ip = TerminalLink(type = LinkType.IP, text = "10.0.0.5:8080", startCol = 0, endCol = 12, row = 0)
        assertEquals("http://10.0.0.5:8080", resolveOpenableUrl(ip))

        val path = TerminalLink(type = LinkType.PATH, text = "src/Main.kt", startCol = 0, endCol = 10, row = 0)
        assertNull(resolveOpenableUrl(path))
    }

    @Test
    fun visibleLinkAtFindsMatchingSpanAndIgnoresOtherCells() {
        val url = TerminalLink(
            type = LinkType.URL,
            text = "https://example.com",
            startCol = 2,
            endCol = 20,
            row = 1,
            spans = listOf(LinkRowSpan(row = 1, startCol = 2, endCol = 20)),
        )
        assertSame(url, visibleLinkAt(listOf(url), row = 1, col = 2))
        assertSame(url, visibleLinkAt(listOf(url), row = 1, col = 20))
        assertNull(visibleLinkAt(listOf(url), row = 1, col = 1))
        assertNull(visibleLinkAt(listOf(url), row = 1, col = 21))
        assertNull(visibleLinkAt(listOf(url), row = 0, col = 5))
    }

    @Test
    fun shouldActivateLinkOnClickMatchesPolicy() {
        val url = TerminalLink(LinkType.URL, "https://example.com", 0, 18, 0)
        val ip = TerminalLink(LinkType.IP, "10.0.0.5:8080", 0, 12, 0)
        val path = TerminalLink(LinkType.PATH, "src/Main.kt", 0, 10, 0)

        assertTrue(shouldActivateLinkOnClick(url, ctrlOrMeta = false))
        assertTrue(shouldActivateLinkOnClick(url, ctrlOrMeta = true))
        assertFalse(shouldActivateLinkOnClick(ip, ctrlOrMeta = false))
        assertTrue(shouldActivateLinkOnClick(ip, ctrlOrMeta = true))
        assertFalse(shouldActivateLinkOnClick(path, ctrlOrMeta = false))
        assertTrue(shouldActivateLinkOnClick(path, ctrlOrMeta = true))
        assertFalse(shouldActivateLinkOnClick(null, ctrlOrMeta = false))
        assertFalse(shouldActivateLinkOnClick(null, ctrlOrMeta = true))
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun plainClickOpensUrlAndOsc8Target() {
        val emu = emulatorWith("visit https://example.com/a and Docs")
        val osc8 = listOf(Osc8Hyperlink(uri = "https://docs.example.org/guide", label = "Docs"))
        val visible = findVisibleUrlLinks(emu, topRow = 0, osc8Links = osc8)
        val clicked = mutableListOf<TerminalLink>()
        val clipboard = FakeClipboard()
        val fontW = 10f
        val lineH = 20f

        val scene = ImageComposeScene(width = 800, height = 200, density = Density(1f)) {
            DesktopTerminalPointerOverlay(
                emulatorProvider = { emu },
                fontWidthPx = fontW,
                lineHeightPx = lineH,
                clipboard = clipboard,
                linkOpener = FakeLinkOpener(),
                osc8Links = { osc8 },
                mouseMode = { TerminalMouseModeState() },
                onPasteText = {},
                onMouseBytes = {},
                onScrollRows = {},
                visibleLinks = visible,
                onLinkClick = { clicked += it },
            )
        }
        try {
            scene.render()
            // Plain click on plain URL ("visit " is cols 0..5, URL starts at col 6).
            val urlPos = Offset(x = 8 * fontW + 2f, y = 5f)
            scene.sendPointerEvent(
                PointerEventType.Press,
                urlPos,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                urlPos,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            assertEquals(listOf("https://example.com/a"), clicked.map { it.text })

            // Plain click on OSC 8 label "Docs" (starts at col 32).
            val oscPos = Offset(x = 33 * fontW + 2f, y = 5f)
            scene.sendPointerEvent(
                PointerEventType.Press,
                oscPos,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                oscPos,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            assertEquals(
                listOf("https://example.com/a", "https://docs.example.org/guide"),
                clicked.map { it.text },
            )
            assertEquals("Docs", clicked.last().displayLabel)
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun dragAcrossUrlCopiesPrimaryAndDoesNotOpenLink() {
        val emu = emulatorWith("https://example.com/drag")
        val visible = findVisibleUrlLinks(emu, topRow = 0)
        val clicked = mutableListOf<TerminalLink>()
        val clipboard = FakeClipboard()
        val fontW = 10f
        val lineH = 20f

        val scene = ImageComposeScene(width = 800, height = 200, density = Density(1f)) {
            DesktopTerminalPointerOverlay(
                emulatorProvider = { emu },
                fontWidthPx = fontW,
                lineHeightPx = lineH,
                clipboard = clipboard,
                linkOpener = FakeLinkOpener(),
                osc8Links = { emptyList() },
                mouseMode = { TerminalMouseModeState() },
                onPasteText = {},
                onMouseBytes = {},
                onScrollRows = {},
                visibleLinks = visible,
                onLinkClick = { clicked += it },
            )
        }
        try {
            scene.render()
            val startPos = Offset(x = 1 * fontW + 2f, y = 5f)
            val endPos = Offset(x = 10 * fontW + 2f, y = 5f)
            scene.sendPointerEvent(PointerEventType.Enter, startPos, timeMillis = 50L)
            scene.sendPointerEvent(
                PointerEventType.Press,
                startPos,
                timeMillis = 100L,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Move,
                endPos,
                timeMillis = 150L,
                buttons = PointerButtons(isPrimaryPressed = true),
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                endPos,
                timeMillis = 200L,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            assertTrue("drag must not open link, got $clicked", clicked.isEmpty())
            assertEquals(1, clipboard.primaryCopies.size)
            assertTrue(clipboard.primaryCopies.first().contains("ttps://exa"))
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun pathIgnoresPlainClickAndOpensOnCtrlClick() {
        val emu = emulatorWith("error in src/Main.kt:42")
        val clicked = mutableListOf<TerminalLink>()
        val fontW = 10f
        val lineH = 20f

        val scene = ImageComposeScene(width = 800, height = 200, density = Density(1f)) {
            DesktopTerminalPointerOverlay(
                emulatorProvider = { emu },
                fontWidthPx = fontW,
                lineHeightPx = lineH,
                clipboard = FakeClipboard(),
                linkOpener = FakeLinkOpener(),
                osc8Links = { emptyList() },
                mouseMode = { TerminalMouseModeState() },
                onPasteText = {},
                onMouseBytes = {},
                onScrollRows = {},
                visibleLinks = emptyList(),
                onLinkClick = { clicked += it },
            )
        }
        try {
            scene.render()
            // "error in " is cols 0..8, "src/Main.kt:42" starts at col 9.
            val pathPos = Offset(x = 12 * fontW + 2f, y = 5f)
            scene.sendPointerEvent(
                PointerEventType.Press,
                pathPos,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                pathPos,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            assertTrue("plain click on path must not activate, got $clicked", clicked.isEmpty())

            scene.sendPointerEvent(
                PointerEventType.Press,
                pathPos,
                buttons = PointerButtons(isPrimaryPressed = true),
                keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                pathPos,
                buttons = PointerButtons(),
                keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = true),
                button = PointerButton.Primary,
            )
            assertEquals(listOf("src/Main.kt"), clicked.map { it.text })
            assertEquals(LinkType.PATH, clicked.single().type)
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun recomposedOnLinkClickIsInvokedWithoutStaleClosure() {
        val emu = emulatorWith("https://example.com/fresh")
        val visible = findVisibleUrlLinks(emu, topRow = 0)
        var version by mutableStateOf(1)
        val events = mutableListOf<String>()
        val fontW = 10f
        val lineH = 20f

        val scene = ImageComposeScene(width = 800, height = 200, density = Density(1f)) {
            val capturedVersion = version
            DesktopTerminalPointerOverlay(
                emulatorProvider = { emu },
                fontWidthPx = fontW,
                lineHeightPx = lineH,
                clipboard = FakeClipboard(),
                linkOpener = FakeLinkOpener(),
                osc8Links = { emptyList() },
                mouseMode = { TerminalMouseModeState() },
                onPasteText = {},
                onMouseBytes = {},
                onScrollRows = {},
                visibleLinks = visible,
                onLinkClick = { link -> events += "v$capturedVersion:${link.text}" },
            )
        }
        try {
            scene.render()
            val pos1 = Offset(x = 4 * fontW + 2f, y = 5f)
            val pos2 = Offset(x = 12 * fontW + 2f, y = 5f)
            scene.sendPointerEvent(
                PointerEventType.Press,
                pos1,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                pos1,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )

            version = 2
            scene.render()

            scene.sendPointerEvent(
                PointerEventType.Press,
                pos2,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                pos2,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )

            assertEquals(
                listOf("v1:https://example.com/fresh", "v2:https://example.com/fresh"),
                events,
            )
        } finally {
            scene.close()
        }
    }

    private fun overlayScene(
        emu: TerminalEmulator,
        mouseMode: () -> TerminalMouseModeState,
        onMouseBytes: (ByteArray) -> Unit,
        clipboard: PlatformClipboard = FakeClipboard(),
    ): ImageComposeScene {
        val fontW = 10f
        val lineH = 20f
        return ImageComposeScene(width = 400, height = 200, density = Density(1f)) {
            DesktopTerminalPointerOverlay(
                emulatorProvider = { emu },
                fontWidthPx = fontW,
                lineHeightPx = lineH,
                clipboard = clipboard,
                linkOpener = FakeLinkOpener(),
                osc8Links = { emptyList() },
                mouseMode = mouseMode,
                onPasteText = {},
                onMouseBytes = onMouseBytes,
                onScrollRows = {},
                visibleLinks = emptyList(),
            )
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun primaryClickForwardsPressAndReleaseWhenMouseTrackingActive() {
        val emu = emulatorWith("hello", cols = 20, rows = 5)
        val reports = mutableListOf<String>()
        val scene = overlayScene(
            emu = emu,
            mouseMode = { TerminalMouseModeState(activeTrackingMode = 1000, sgrEncoding = true) },
            onMouseBytes = { reports += it.toString(Charsets.UTF_8) },
        )
        try {
            scene.render()
            val pos = Offset(x = 2 * 10f + 2f, y = 2 * 20f + 2f)
            scene.sendPointerEvent(
                PointerEventType.Press,
                pos,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                pos,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            assertEquals(listOf("\u001B[<0;3;3M", "\u001B[<0;3;3m"), reports)
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun shiftClickSelectsInsteadOfForwardingWhenMouseTrackingActive() {
        val emu = emulatorWith("hello", cols = 20, rows = 5)
        val reports = mutableListOf<String>()
        val scene = overlayScene(
            emu = emu,
            mouseMode = { TerminalMouseModeState(activeTrackingMode = 1000, sgrEncoding = true) },
            onMouseBytes = { reports += it.toString(Charsets.UTF_8) },
        )
        try {
            scene.render()
            val pos = Offset(x = 2 * 10f + 2f, y = 2 * 20f + 2f)
            scene.sendPointerEvent(
                PointerEventType.Press,
                pos,
                buttons = PointerButtons(isPrimaryPressed = true),
                keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                pos,
                buttons = PointerButtons(),
                keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = true),
                button = PointerButton.Primary,
            )
            assertTrue("Shift+click must stay local, got $reports", reports.isEmpty())
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun dragWhileTrackingSendsMotionReportBetweenPressAndRelease() {
        val emu = emulatorWith("hello", cols = 20, rows = 5)
        val reports = mutableListOf<String>()
        val scene = overlayScene(
            emu = emu,
            mouseMode = { TerminalMouseModeState(activeTrackingMode = 1002, sgrEncoding = true) },
            onMouseBytes = { reports += it.toString(Charsets.UTF_8) },
        )
        try {
            scene.render()
            val start = Offset(x = 2 * 10f + 2f, y = 2 * 20f + 2f)
            val end = Offset(x = 5 * 10f + 2f, y = 2 * 20f + 2f)
            scene.sendPointerEvent(PointerEventType.Enter, start)
            scene.sendPointerEvent(
                PointerEventType.Press,
                start,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            scene.sendPointerEvent(
                PointerEventType.Move,
                end,
                buttons = PointerButtons(isPrimaryPressed = true),
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                end,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            assertEquals(
                listOf("\u001B[<0;3;3M", "\u001B[<32;6;3M", "\u001B[<0;6;3m"),
                reports,
            )
        } finally {
            scene.close()
        }
    }
}
