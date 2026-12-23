@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.lordofpolls.shellwave.desktop

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.layout.onSizeChanged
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
    private fun renderPane(
        dark: Boolean,
        sidebarCollapsed: Boolean = false,
        pane: @androidx.compose.runtime.Composable () -> Unit,
    ): Image {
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
                    sidebarCollapsed = sidebarCollapsed,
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

    private fun assertDrawn(label: String, image: Image) {
        // A single column/row sample can legitimately hold few colours (left-aligned text,
        // flat surfaces), so assert on whole-image diversity like DesktopDialogsRenderTest.
        val distinct = distinctColors(image)
        assertTrue("$label: drew too little (distinct=$distinct)", distinct > 100)
    }

    @Test
    fun selectedTabShowsPrimaryUnderlineInBothThemes() {
        for (dark in listOf(true, false)) {
            val suffix = if (dark) "dark" else "light"
            // Schematic primaries from DESIGN_SPEC.md §1.1.
            val primary = if (dark) 0xFFA3E635.toInt() else 0xFF4D7C0F.toInt()
            val image = renderPane(dark = dark, sidebarCollapsed = true) {}
            // Selected tab (id 1) starts right after the 48dp rail when the overlay drawer is
            // collapsed and carries a 2dp primary underline along its bottom edge. A scrolling
            // strip measures tabs with unbounded width, which once collapsed this indicator to nothing.
            val underline = (60 until 160 step 10).count { x ->
                pixel(image, x, 35) == primary
            }
            assertTrue("tab-strip/$suffix: selected tab has no primary underline (count=$underline)", underline >= 8)
        }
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
            assertDrawn("sessions/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.SessionsPane(strip, 1, {}, {})
            }.also { save("pane-sessions-$suffix", it) })
            assertDrawn("scripts/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.ScriptsPane(listOf(script), hosts, {})
            }.also { save("pane-scripts-$suffix", it) })
            assertDrawn("keys/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.KeysPane(listOf(credential))
            }.also { save("pane-keys-$suffix", it) })
            assertDrawn("settings/$suffix", renderPane(dark) {
                io.github.lordofpolls.shellwave.desktop.ui.SettingsPane(
                    themeMode = io.github.lordofpolls.shellwave.core.prefs.ThemeMode.SYSTEM, onThemeMode = {},
                    colourTheme = ColourTheme.DYNAMIC, onColourTheme = {},
                    vaultUnlocked = true, vaultIdleMinutes = 15, onLockVault = {}, onVaultIdleMinutesChange = {},
                    tailnet = { androidx.compose.material3.Text("Tailnet (embedded)") },
                    ai = { androidx.compose.material3.Text("AI assistance (opt-in)") },
                    onExportConfig = {}, onImportConfig = {}, onShowShortcuts = {}, onShowAbout = {},
                )
            }.also { save("pane-settings-$suffix", it) })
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

    @Test
    fun settingsSearchAndOrderlyCardsRenderCleanly() {
        assertEquals(
            io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.entries.toSet(),
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("   "),
        )
        assertEquals(
            setOf(io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.AI_ASSISTANCE),
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("custom ollama"),
        )
        assertEquals(
            setOf(io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.TERMINAL),
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("whisper mic"),
        )
        assertEquals(
            setOf(io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.NOTIFICATIONS),
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("ntfy bell"),
        )
        assertEquals(
            setOf(io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.VAULT),
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("trusted host keys"),
        )
        assertEquals(
            setOf(io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.VAULT),
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("tmux"),
        )
        assertTrue(
            io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("xyznonexistent").isEmpty(),
        )

        val scene = ImageComposeScene(width = 380, height = 860, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                io.github.lordofpolls.shellwave.desktop.ui.SettingsPane(
                    themeMode = io.github.lordofpolls.shellwave.core.prefs.ThemeMode.DARK,
                    onThemeMode = {},
                    colourTheme = ColourTheme.SCHEMATIC,
                    onColourTheme = {},
                    vaultUnlocked = true,
                    vaultIdleMinutes = 15,
                    onLockVault = {},
                    onVaultIdleMinutesChange = {},
                    tailnet = { androidx.compose.material3.Text("Tailnet body") },
                    ai = { androidx.compose.material3.Text("AI body") },
                    notifications = { androidx.compose.material3.Text("Notifications body") },
                    tailnetSummary = "100.64.0.1 · tail-scale.ts.net",
                    tailnetBadge = "Connected",
                    tailnetBadgeOk = true,
                    onExportConfig = {},
                    onImportConfig = {},
                    onShowShortcuts = {},
                    onShowAbout = {},
                    integratedHeaderBar = true,
                    onIntegratedHeaderBarChange = {},
                    uiScaleOption = "AUTO",
                    onUiScaleOptionChange = {},
                    vaultUseSystemKeyring = true,
                    onVaultUseSystemKeyringChange = {},
                    defaultResilientSession = true,
                    onDefaultResilientSessionChange = {},
                    onOpenKnownHosts = {},
                )
            }
        }
        try {
            var image = scene.render(0L)
            for (frame in 1..8) image = scene.render(frame * 16_000_000L)
            save("pane-settings-cards-dark", image)
            val texts = collectSemanticTexts(scene)
            assertTrue("Missing Appearance card: $texts", texts.any { it == "Appearance" })
            assertTrue("Missing Colour palette selector: $texts", texts.any { it == "Lime accent" })
            assertTrue("Missing Integrated headerbar toggle: $texts", texts.any { it == "Integrated headerbar" })
            assertTrue("Missing UI scale section: $texts", texts.any { it == "UI scale" })
            assertTrue("Missing Notifications card: $texts", texts.any { it == "Notifications" })
            assertTrue("Missing AI Assistance card: $texts", texts.any { it == "AI Assistance" })
            assertTrue("Missing Tailscale card: $texts", texts.any { it == "Tailscale" })
            assertTrue("Missing Tailscale badge: $texts", texts.any { it == "Connected" })
            assertTrue("Missing Backup & Restore card: $texts", texts.any { it == "Backup & Restore" })
        } finally {
            scene.close()
        }
    }

    @Test
    fun tabStripShowsAttentionDotOnlyForUnselectedTab() {
        val session = io.github.lordofpolls.shellwave.ssh.DesktopSshSession(
            label = "web-01",
            knownHostsFile = File.createTempFile("known-hosts-att", "").apply { deleteOnExit() },
        )
        val tabs = listOf(
            io.github.lordofpolls.shellwave.desktop.ui.StripTab(1, "active", session, needsAttention = true),
            io.github.lordofpolls.shellwave.desktop.ui.StripTab(2, "bg-alert", session, needsAttention = true),
        )
        val scene = ImageComposeScene(width = 640, height = 80, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                io.github.lordofpolls.shellwave.desktop.ui.DesktopTabStrip(
                    tabs = tabs,
                    selectedId = 1,
                    splitId = null,
                    onSelect = {},
                    onToggleSplit = {},
                    onClose = {},
                    onNewTab = {},
                )
            }
        }
        try {
            scene.render(0L)
            scene.render(16_000_000L)
            val texts = collectSemanticTexts(scene)
            assertEquals("Only the unselected background tab should expose 'Needs attention'", 1, texts.count { it == "Needs attention" })
        } finally {
            scene.close()
        }
    }

    @Test
    fun integratedHeaderBarRendersNautilusStyleSplitChrome() {
        val session = io.github.lordofpolls.shellwave.ssh.DesktopSshSession(
            label = "web-01",
            knownHostsFile = File.createTempFile("known-hosts-hdr", "").apply { deleteOnExit() },
        )
        val strip = listOf(
            io.github.lordofpolls.shellwave.desktop.ui.StripTab(1, "web-01", session),
        )
        val scene = ImageComposeScene(width = 1100, height = 700, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                DesktopShell(
                    selected = DesktopDestination.HOSTS,
                    onSelect = {},
                    sessionCount = 1,
                    sidebarCollapsed = false,
                    onToggleSidebar = {},
                    initialSidebarWidthDp = 300,
                    onSidebarWidthCommitted = {},
                    showRailDrawerToggle = false,
                    topHeaderBar = { sidebarWidth, collapsed ->
                        io.github.lordofpolls.shellwave.desktop.ui.DesktopIntegratedHeaderBar(
                            sidebarWidth = sidebarWidth,
                            sidebarCollapsed = collapsed,
                            onToggleSidebar = {},
                            sidebarHeader = {
                                androidx.compose.foundation.layout.Box(
                                    androidx.compose.ui.Modifier.weight(1f),
                                ) {
                                    io.github.lordofpolls.shellwave.ui.design.Wordmark()
                                }
                            },
                            contentHeader = {
                                io.github.lordofpolls.shellwave.desktop.ui.DesktopTabStrip(
                                    tabs = strip,
                                    selectedId = 1,
                                    splitId = null,
                                    onSelect = {},
                                    onToggleSplit = {},
                                    onClose = {},
                                    onNewTab = {},
                                    showBottomDivider = false,
                                    transparentContainer = true,
                                )
                            },
                            isMaximized = false,
                            onMinimize = {},
                            onToggleMaximize = {},
                            onClose = {},
                        )
                    },
                    sidebar = {
                        HostsPane(
                            hosts = hosts,
                            groups = groups,
                            sessionsByHost = emptyMap(),
                            searchQuery = "",
                            onSearchChange = {},
                            onConnect = {},
                            onEdit = {},
                            onDeleteRequest = {},
                            onScripts = {},
                            onTunnels = {},
                            onAddHost = {},
                            onImportSshConfig = {},
                            showHeader = false,
                        )
                    },
                    content = { WelcomePane() },
                )
            }
        }
        try {
            var image = scene.render(0L)
            for (frame in 1..8) image = scene.render(frame * 16_000_000L)
            save("shell-integrated-header-dark", image)
            val texts = collectSemanticTexts(scene)
            assertTrue("Missing drawer close icon: $texts", texts.contains("Close drawer"))
            assertTrue("Missing sidebar wordmark: $texts", texts.any { it.contains("ShellSurge", ignoreCase = true) })
            assertTrue("Missing inline tab label: $texts", texts.any { it.contains("web-01") })
            assertTrue("Missing minimize button: $texts", texts.contains("Minimize window"))
            assertTrue("Missing maximize button: $texts", texts.contains("Maximize window"))
            assertTrue("Missing close button: $texts", texts.contains("Close window"))
        } finally {
            scene.close()
        }
    }

    @Test
    fun slimRailAndCollapsibleDrawerRenderCleanly() {
        val collapsedScene = ImageComposeScene(width = 960, height = 720, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                DesktopShell(
                    selected = DesktopDestination.HOSTS,
                    onSelect = {},
                    sessionCount = 1,
                    sidebarCollapsed = true,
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
        try {
            var image = collapsedScene.render(0L)
            for (frame in 1..8) image = collapsedScene.render(frame * 16_000_000L)
            save("shell-collapsed-dark", image)
            val texts = collectSemanticTexts(collapsedScene)
            assertTrue("Collapsed rail must offer 'Open drawer': $texts", texts.contains("Open drawer"))
            assertTrue("Collapsed rail must show Hosts icon description: $texts", texts.contains("Hosts"))
            assertTrue("Collapsed drawer must hide host list", texts.none { it.contains("web-01") })
            assertEquals(
                "Content background should occupy x=120 when drawer is collapsed to 48dp rail",
                darkColorScheme().background.toArgb(),
                pixel(image, 120, 700),
            )
        } finally {
            collapsedScene.close()
        }

        val expanded = renderScene(1280, 800, dark = true)
        assertTrue("Expanded rail must offer 'Close drawer': ${expanded.texts}", expanded.texts.contains("Close drawer"))
        assertTrue("Expanded drawer must show host list", expanded.texts.any { it.contains("web-01") })
    }

    @Test
    fun togglingDrawerKeepsContentWidthConstant() {
        fun measureContentWidth(sidebarCollapsed: Boolean): Int {
            var measuredWidth = -1
            val scene = ImageComposeScene(width = 1280, height = 800, density = Density(1f)) {
                ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                    DesktopShell(
                        selected = DesktopDestination.HOSTS,
                        onSelect = {},
                        sessionCount = 1,
                        sidebarCollapsed = sidebarCollapsed,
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
                        content = {
                            androidx.compose.foundation.layout.Box(
                                androidx.compose.ui.Modifier.onSizeChanged { size ->
                                    measuredWidth = size.width
                                },
                            ) {
                                WelcomePane()
                            }
                        },
                    )
                }
            }
            try {
                var frame = 0
                while (frame < 8) {
                    scene.render(frame * 16_000_000L)
                    frame++
                }
            } finally {
                scene.close()
            }
            return measuredWidth
        }

        val expandedWidth = measureContentWidth(sidebarCollapsed = false)
        val collapsedWidth = measureContentWidth(sidebarCollapsed = true)
        assertTrue("Content width must be positive (expanded=$expandedWidth, collapsed=$collapsedWidth)", expandedWidth > 0)
        assertEquals(
            "Opening or closing the overlay drawer must not resize the terminal content pane",
            collapsedWidth,
            expandedWidth,
        )
    }
}
