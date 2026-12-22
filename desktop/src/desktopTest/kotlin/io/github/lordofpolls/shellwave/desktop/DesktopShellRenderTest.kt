@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.lordofpolls.shellwave.desktop

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.lordofpolls.shellwave.core.db.entities.GroupEntity
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.desktop.theme.ShellSurgeDesktopTheme
import io.github.lordofpolls.shellwave.desktop.ui.DesktopDestination
import io.github.lordofpolls.shellwave.desktop.ui.DesktopShell
import io.github.lordofpolls.shellwave.desktop.ui.HostsPane
import io.github.lordofpolls.shellwave.desktop.ui.WelcomePane
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Headless render of the desktop shell with real components and sample data. It proves three
 * things the compiler cannot: the shared theme actually reaches the window (background pixel ==
 * the scheme's own background), the shell lays out at several window sizes without throwing, and
 * the sidebar draws content. PNGs land in `build/ui-snapshots/` for eyeballing.
 */
class DesktopShellRenderTest {

    private val groups = listOf(
        GroupEntity(id = 1, name = "Production", color = 0xFFE05252.toInt()),
        GroupEntity(id = 2, name = "Home lab", color = 0xFF3C8DE0.toInt()),
    )

    private val hosts = listOf(
        host(1, "web-01", "web-01.example.com", "deploy", groupId = 1),
        host(2, "db-primary", "10.0.4.12", "postgres", groupId = 1, port = 2222),
        host(3, "nas", "nas.lan", "admin", groupId = 2),
        host(4, null, "scratch.internal", "root"),
    )

    private fun host(id: Long, label: String?, hostname: String, user: String, groupId: Long? = null, port: Int = 22) =
        HostEntity(
            id = id, label = label, hostname = hostname, port = port, username = user,
            credentialId = 1, lastConnectedAt = null, createdAt = 0, groupId = groupId,
        )

    private data class RenderedScene(val image: Image, val texts: List<String>)

    private fun collectSemanticTexts(scene: ImageComposeScene): List<String> {
        val out = mutableListOf<String>()
        fun visit(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
            node.config.getOrNull(SemanticsProperties.EditableText)?.let { out += it.text }
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { out += it }
            node.children.forEach(::visit)
        }
        scene.semanticsOwners.forEach { owner -> visit(owner.unmergedRootSemanticsNode) }
        return out
    }

    private fun renderScene(width: Int, height: Int, dark: Boolean, theme: ColourTheme = ColourTheme.SCHEMATIC): RenderedScene {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = dark, colourTheme = theme) {
                DesktopShell(
                    selected = DesktopDestination.HOSTS,
                    onSelect = {},
                    sessionCount = 0,
                    sidebarCollapsed = false,
                    onToggleSidebar = {},
                    initialSidebarWidthDp = 300,
                    onSidebarWidthCommitted = {},
                    sidebar = {
                        HostsPane(
                            hosts = hosts, groups = groups, sessionsByHost = emptyMap(),
                            searchQuery = "", onSearchChange = {}, onConnect = {}, onEdit = {},
                            onDeleteRequest = {}, onScripts = {}, onTunnels = {}, onAddHost = {},
                            onImportSshConfig = {},
                        )
                    },
                    content = { WelcomePane() },
                )
            }
        }
        // Fonts and lazy items settle over a few frames.
        var image = scene.render(0L)
        for (frame in 1..8) image = scene.render(frame * 16_000_000L)
        val texts = collectSemanticTexts(scene)
        scene.close()
        return RenderedScene(image, texts)
    }

    private fun render(width: Int, height: Int, dark: Boolean, theme: ColourTheme = ColourTheme.SCHEMATIC): Image =
        renderScene(width, height, dark, theme).image

    private fun save(name: String, image: Image) {
        val dir = File("build/ui-snapshots").apply { mkdirs() }
        File(dir, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    private fun pixel(image: Image, x: Int, y: Int): Int {
        val bitmap = org.jetbrains.skia.Bitmap().apply { allocPixels(image.imageInfo) }
        image.readPixels(bitmap)
        return bitmap.getColor(x, y)
    }

    @Test
    fun darkThemeReachesTheWindowBackground() {
        val image = render(1280, 800, dark = true)
        save("shell-dark-1280x800", image)
        // Content pane, far from any widget: must be the scheme's own background.
        assertEquals(darkColorScheme().background.toArgb(), pixel(image, 1000, 700))
    }

    @Test
    fun lightThemeReachesTheWindowBackground() {
        val image = render(1280, 800, dark = false)
        save("shell-light-1280x800", image)
        assertEquals(lightColorScheme().background.toArgb(), pixel(image, 1000, 700))
    }

    @Test
    fun shellLaysOutAtNarrowAndWideWindows() {
        val expectedBg = darkColorScheme().background.toArgb()
        for ((w, h) in listOf(720 to 480, 900 to 600, 1920 to 1080)) {
            val rendered = renderScene(w, h, dark = true)
            save("shell-dark-${w}x$h", rendered.image)
            assertEquals("dark background missing at ${w}x$h", expectedBg, pixel(rendered.image, w - 40, h - 40))
            val distinct = distinctColors(rendered.image)
            assertTrue("shell drew too little at ${w}x$h (distinct=$distinct)", distinct > 100)
            assertTrue("host label missing at ${w}x$h: ${rendered.texts}", rendered.texts.any { it.contains("web-01") })
            assertTrue("group label missing at ${w}x$h: ${rendered.texts}", rendered.texts.any { it.contains("Production") })
        }
    }

    /** Renders [pane] in the sidebar with a tab strip + terminal toolbar in the content area. */
    private fun renderPane(dark: Boolean, pane: @androidx.compose.runtime.Composable () -> Unit): Image {
        val session = io.github.lordofpolls.shellwave.ssh.DesktopSshSession(
            label = "web-01", knownHostsFile = File.createTempFile("known-hosts", "").apply { deleteOnExit() },
        )
        val tabs = listOf(
            io.github.lordofpolls.shellwave.desktop.ui.StripTab(1, "web-01", session),
            io.github.lordofpolls.shellwave.desktop.ui.StripTab(2, "db-primary:2222", session),
        )
        val scene = ImageComposeScene(width = 1280, height = 800, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = dark, colourTheme = ColourTheme.SCHEMATIC) {
                DesktopShell(
                    selected = DesktopDestination.SETTINGS,
                    onSelect = {},
                    sessionCount = 2,
                    sidebarCollapsed = false,
                    onToggleSidebar = {},
                    initialSidebarWidthDp = 320,
                    onSidebarWidthCommitted = {},
                    sidebar = pane,
                    content = {
                        androidx.compose.foundation.layout.Column {
                            io.github.lordofpolls.shellwave.desktop.ui.DesktopTabStrip(
                                tabs = tabs, selectedId = 1, splitId = 2, onSelect = {}, onToggleSplit = {},
                                onClose = {}, onNewTab = {},
                            )
                            io.github.lordofpolls.shellwave.desktop.ui.TerminalToolbar(
                                label = "web-01", status = session.status.value,
                                onEditRemoteFile = {}, onBrowseFiles = {},
                            )
                        }
                    },
                )
            }
        }
        var image = scene.render(0L)
        for (frame in 1..8) image = scene.render(frame * 16_000_000L)
        scene.close()
        return image
    }

    /** Distinct colours across the whole render, coarse-sampled (text + antialiasing ⇒ hundreds). */
    private fun distinctColors(image: Image): Int {
        val bitmap = org.jetbrains.skia.Bitmap().apply { allocPixels(image.imageInfo) }
        image.readPixels(bitmap)
        val seen = HashSet<Int>()
        var y = 0
        while (y < image.height) {
            var x = 0
            while (x < image.width) {
                seen += bitmap.getColor(x, y)
                x += 3
            }
            y += 3
        }
        return seen.size
    }

    private fun assertDrawn(label: String, image: Image, expectedPrimary: Int) {
        // A single column/row sample can legitimately hold few colours (left-aligned text,
        // flat surfaces), so assert on whole-image diversity like DesktopDialogsRenderTest.
        val distinct = distinctColors(image)
        assertTrue("$label: drew too little (distinct=$distinct)", distinct > 100)
        // Selected tab (id 1) carries a 2dp primary underline along its bottom edge. A scrolling
        // strip measures tabs with unbounded width, which once collapsed this indicator to nothing.
        val underline = (430 until 530 step 10).count { x ->
            pixel(image, x, 35) == expectedPrimary
        }
        assertTrue("$label: selected tab has no primary underline", underline >= 8)
    }

    @Test
    fun secondaryPanesRenderInBothThemes() {
        val credential = io.github.lordofpolls.shellwave.core.db.entities.CredentialEntity(
            id = 1, type = "PRIVATE_KEY", label = "deploy key", keystoreAlias = "vault_passphrase",
            secretIv = byteArrayOf(1), secretCiphertext = byteArrayOf(2), passphraseIv = null,
            passphraseCiphertext = null, publicKeyText = "ssh-ed25519 AAAAC3Nza deploy", createdAt = 0,
        )
        val script = io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity(
            id = 1, name = "Restart nginx", icon = null, color = null, targetHostId = 1,
            snippet = "sudo systemctl restart nginx", mode = "CAPTURE", disconnectAfter = false,
            paramsJson = "[]", confirmBeforeRun = false, createdAt = 0,
        )
        val session = io.github.lordofpolls.shellwave.ssh.DesktopSshSession(
            label = "web-01", knownHostsFile = File.createTempFile("known-hosts", "").apply { deleteOnExit() },
        )
        val strip = listOf(io.github.lordofpolls.shellwave.desktop.ui.StripTab(1, "web-01", session))
        for (dark in listOf(true, false)) {
            val suffix = if (dark) "dark" else "light"
            // Schematic primaries from DESIGN_SPEC.md §1.1.
            val primary = if (dark) 0xFFA3E635.toInt() else 0xFF4D7C0F.toInt()
            assertDrawn("sessions/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.SessionsPane(strip, 1, {}, {})
            }.also { save("pane-sessions-$suffix", it) }, primary)
            assertDrawn("scripts/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.ScriptsPane(listOf(script), hosts, {})
            }.also { save("pane-scripts-$suffix", it) }, primary)
            assertDrawn("keys/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.KeysPane(listOf(credential))
            }.also { save("pane-keys-$suffix", it) }, primary)
            assertDrawn("settings/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.SettingsPane(
                    themeMode = io.github.lordofpolls.shellwave.core.prefs.ThemeMode.SYSTEM, onThemeMode = {},
                    colourTheme = ColourTheme.DYNAMIC, onColourTheme = {},
                    vaultUnlocked = true, vaultIdleMinutes = 15, onLockVault = {}, onVaultIdleMinutesChange = {},
                    tailnet = { androidx.compose.material3.Text("Tailnet (embedded)") },
                    ai = { androidx.compose.material3.Text("AI assistance (opt-in)") },
                    onExportConfig = {}, onImportConfig = {}, onShowShortcuts = {}, onShowAbout = {},
                )
            }.also { save("pane-settings-$suffix", it) }, primary)
        }
    }

    @Test
    fun brandThemesRender() {
        val expectedBackgrounds = listOf(
            ColourTheme.NOTHING to 0xFF000000.toInt(),
            ColourTheme.AMBER to 0xFF0A0804.toInt(),
            ColourTheme.PHOSPHOR to 0xFF040A06.toInt(),
        )
        for ((theme, expectedBg) in expectedBackgrounds) {
            val rendered = renderScene(1100, 700, dark = true, theme = theme)
            save("shell-dark-${theme.name.lowercase()}", rendered.image)
            assertEquals(
                "wrong background for $theme",
                expectedBg,
                pixel(rendered.image, 1000, 600),
            )
            // Whole render must hold text/antialiasing diversity, not a flat themed surface.
            val distinct = distinctColors(rendered.image)
            assertTrue("sidebar looks blank under $theme (distinct=$distinct)", distinct > 100)
            assertTrue("host label missing under $theme: ${rendered.texts}", rendered.texts.any { it.contains("web-01") })
        }
    }
}
