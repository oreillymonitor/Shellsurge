@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.ui.InternalComposeUiApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package io.github.lordofpolls.shellwave.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import io.github.lordofpolls.shellwave.core.db.entities.ScriptEntity
import io.github.lordofpolls.shellwave.core.net.BackendForward
import io.github.lordofpolls.shellwave.core.net.BackendPingResult
import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.BackendTailscaleStatus
import io.github.lordofpolls.shellwave.core.net.SocksProxyCredentials
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.desktop.theme.ShellSurgeDesktopTheme
import io.github.lordofpolls.shellwave.desktop.ui.AiSettingsPanel
import io.github.lordofpolls.shellwave.desktop.ui.SftpBrowserDialog
import io.github.lordofpolls.shellwave.desktop.ui.ScriptsDialog
import io.github.lordofpolls.shellwave.desktop.ui.TailscalePanel
import io.github.lordofpolls.shellwave.desktop.ui.TunnelsDialog
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import io.github.lordofpolls.shellwave.ssh.DesktopSshSession
import io.github.lordofpolls.shellwave.ssh.HostVerificationGate
import io.github.lordofpolls.shellwave.ssh.KeyboardInteractiveGate
import io.github.lordofpolls.shellwave.ssh.PortForwardManager
import io.github.lordofpolls.shellwave.ssh.ScriptRunner
import io.github.lordofpolls.shellwave.ui.design.StatusColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.net.SocketFactory

/**
 * Headless render of the restyled desktop dialogs and settings panels (Step 6 of the visual
 * refactor). Each renders inside [ShellSurgeDesktopTheme] with realistic data and asserts it
 * actually drew: multiple colours down its centre column, and — where a token colour is
 * load-bearing (a LIVE/ok status square) — that exact pixel.
 */
class DesktopDialogsRenderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun host(id: Long, label: String?, hostname: String) = HostEntity(
        id = id, label = label, hostname = hostname, port = 22, username = "deploy",
        credentialId = 1, lastConnectedAt = null, createdAt = 0,
    )

    private fun script(id: Long, name: String, params: String) = ScriptEntity(
        id = id, name = name, icon = null, color = null, targetHostId = 1,
        snippet = "echo {{msg}}", mode = "CAPTURE", disconnectAfter = false,
        paramsJson = params, confirmBeforeRun = false, createdAt = 0,
    )

    private class FakeTailnet(
        val statusValue: BackendTailscaleStatus,
        peers: List<BackendTailscalePeer>,
        forwards: List<BackendForward>,
    ) : TailscaleBackend {
        override val status: StateFlow<BackendTailscaleStatus> = MutableStateFlow(statusValue)
        override val peers: StateFlow<List<BackendTailscalePeer>> = MutableStateFlow(peers)
        override val forwards: StateFlow<List<BackendForward>> = MutableStateFlow(forwards)
        override suspend fun start(config: TailscaleConfig, authKey: String?) = Result.success(Unit)
        override suspend fun stop() = Unit
        override suspend fun logout() = Unit
        override suspend fun pingPeer(target: String) = BackendPingResult(error = "offline")
        override suspend fun startTcpForward(targetHost: String, targetPort: Int) = Result.success(1234)
        override suspend fun stopTcpForward(localPort: Int) = Unit
        override suspend fun socksProxyCredentials(): SocksProxyCredentials? = null
        override fun socketFactory(): SocketFactory? = null
    }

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

    private fun renderScene(
        frames: Int = 8,
        height: Int = 760,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): RenderedScene {
        val scene = ImageComposeScene(width = 420, height = height, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = io.github.lordofpolls.shellwave.core.prefs.ColourTheme.SCHEMATIC) {
                Column(Modifier.fillMaxWidth()) { content() }
            }
        }
        var image = scene.render(0L)
        for (frame in 1..frames) image = scene.render(frame * 16_000_000L)
        val texts = collectSemanticTexts(scene)
        scene.close()
        return RenderedScene(image, texts)
    }

    private suspend fun renderSceneUntil(
        sceneContext: kotlin.coroutines.CoroutineContext,
        frames: Int = 8,
        timeoutMs: Long = 3_000L,
        waitUntil: (List<String>) -> Boolean,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): RenderedScene {
        val scene = ImageComposeScene(
            width = 420,
            height = 760,
            density = Density(1f),
            coroutineContext = sceneContext,
        ) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = io.github.lordofpolls.shellwave.core.prefs.ColourTheme.SCHEMATIC) {
                Column(Modifier.fillMaxWidth()) { content() }
            }
        }
        try {
            var image = scene.render(0L)
            for (frame in 1..frames) image = scene.render(frame * 16_000_000L)
            var texts = collectSemanticTexts(scene)
            var extraFrame = frames + 1
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!waitUntil(texts) && System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(20)
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                image = scene.render(extraFrame++ * 16_000_000L)
                texts = collectSemanticTexts(scene)
            }
            return RenderedScene(image, texts)
        } finally {
            scene.close()
        }
    }

    private fun render(content: @androidx.compose.runtime.Composable () -> Unit): Image =
        renderScene(content = content).image

    private fun assertContainsText(label: String, texts: List<String>, needle: String) {
        assertTrue("$label: expected semantic text containing '$needle', got $texts", texts.any { it.contains(needle) })
    }

    private fun save(name: String, image: Image) {
        File("build/ui-snapshots").apply { mkdirs() }
            .resolve("$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    /**
     * Distinct colours across the whole render, coarse-sampled. Text and antialiasing produce
     * hundreds; a themed-but-empty surface (background + scrim + container + border) produces
     * single digits. A centre-column sample was tried first and is wrong: dialog content is
     * left-aligned inside the dialog, so the centre line can miss every glyph.
     */
    private fun distinctColors(image: Image): Int {
        val bitmap = Bitmap().apply { allocPixels(image.imageInfo) }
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

    @Test
    fun tailscalePanelRendersRunningStatePeersAndForwards() {
        val backend = FakeTailnet(
            BackendTailscaleStatus(
                state = "Running", selfHostname = "shellsurge-desktop", selfIp = "100.64.0.1", proxyPort = 1080,
            ),
            peers = listOf(
                BackendTailscalePeer(
                    id = "n1", hostName = "nas", dnsName = "nas.tail-scale.ts.net.", ips = listOf("100.64.1.2"),
                    os = "linux", online = true, sshHostKeys = false, primaryRoutes = listOf("192.168.1.0/24"),
                ),
                BackendTailscalePeer(
                    id = "n2", hostName = "web-01", dnsName = "", ips = listOf("100.64.1.3"),
                    os = "linux", online = false, sshHostKeys = false,
                ),
            ),
            forwards = listOf(BackendForward(localPort = 1234, targetHost = "nas", targetPort = 22)),
        )
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs.json"))
        val rendered = renderScene { TailscalePanel(backend, linkOpener = NoopLinkOpener, prefs = prefs) }
        save("dialog-tailnet-dark", rendered.image)
        assertTrue("tailnet panel drew too little", distinctColors(rendered.image) > 100)
        assertContainsText("tailnet", rendered.texts, "Running")
        assertContainsText("tailnet", rendered.texts, "nas")
        assertContainsText("tailnet", rendered.texts, "nas.tail-scale.ts.net")
        assertContainsText("tailnet", rendered.texts, "100.64.1.3")
        assertContainsText("tailnet", rendered.texts, "127.0.0.1:1234")

        // The running-state square must be the ok status token, not just any green pixel.
        assertEquals(
            "running square is not the ok token",
            StatusColors.okDark.toArgb(),
            findFirstPixelOf(rendered.image, StatusColors.okDark.toArgb()),
        )
    }

    private fun findFirstPixelOf(image: Image, argb: Int): Int {
        val bitmap = Bitmap().apply { allocPixels(image.imageInfo) }
        image.readPixels(bitmap)
        for (y in 0 until image.height step 2) {
            for (x in 0 until image.width step 2) {
                if (bitmap.getColor(x, y) == argb) return argb
            }
        }
        error("pixel $argb not found in image")
    }

    private object NoopLinkOpener : io.github.lordofpolls.shellwave.platform.PlatformLinkOpener {
        override suspend fun openExternalUrl(url: String) = false
    }

    @Test
    fun aiSettingsPanelRendersConfiguredProviderAndPrivacyNotice() {
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs.json"))
        prefs.putString("ai.providerType", "OPENROUTER")
        prefs.putString("ai.baseUrl", "https://openrouter.ai/api/v1")
        prefs.putString("ai.modelId", "qwen/qwen-2.5")
        val rendered = renderScene { AiSettingsPanel(prefs, onSaveApiKey = {}) }
        save("dialog-ai-dark", rendered.image)
        assertTrue("AI panel drew too little", distinctColors(rendered.image) > 100)
        assertContainsText("ai", rendered.texts, "https://openrouter.ai/api/v1")
        assertContainsText("ai", rendered.texts, "qwen/qwen-2.5")
        assertTrue(
            "Digest toggle should be omitted from Desktop AI settings",
            rendered.texts.none { it.contains("Automatic session digests", ignoreCase = true) },
        )
    }

    @Test
    fun aiSettingsPanelShowsOpenRouterOnboardingAndModelPresets() {
        val prefsNoKey = DesktopKeyValueStore(tmp.newFile("prefs-or-nokey.json"))
        prefsNoKey.putString("ai.providerType", "OPENROUTER")
        prefsNoKey.putString("ai.baseUrl", io.github.lordofpolls.shellwave.core.ai.OPENROUTER_BASE_URL)
        prefsNoKey.putString("ai.modelId", io.github.lordofpolls.shellwave.core.ai.OPENROUTER_DEFAULT_MODEL)
        val noKeyRendered = renderScene(height = 960) {
            AiSettingsPanel(
                prefs = prefsNoKey,
                onSaveApiKey = {},
                showHeader = false,
                hasStoredApiKey = false,
                onOpenUrl = {},
                onConnectOpenRouter = { Result.success("sk-or-v1-test") },
                onTestConnection = { _, _ -> io.github.lordofpolls.shellwave.core.ai.AiTestResult(true, "ok") },
            )
        }
        assertContainsText("or-nokey", noKeyRendered.texts, "Needs API key")
        assertContainsText("or-nokey", noKeyRendered.texts, "Sign in with OpenRouter")
        assertContainsText("or-nokey", noKeyRendered.texts, "Free auto-router")
        assertContainsText("or-nokey", noKeyRendered.texts, "Test connection")

        val withKeyRendered = renderScene(height = 960) {
            AiSettingsPanel(
                prefs = prefsNoKey,
                onSaveApiKey = {},
                showHeader = false,
                hasStoredApiKey = true,
                onClearApiKey = {},
                onOpenUrl = {},
                onConnectOpenRouter = { Result.success("sk-or-v1-test") },
                onTestConnection = { _, _ -> io.github.lordofpolls.shellwave.core.ai.AiTestResult(true, "ok") },
            )
        }
        assertContainsText("or-key", withKeyRendered.texts, "Key saved in vault")
        assertContainsText("or-key", withKeyRendered.texts, "Clear key")
    }

    @Test
    fun aiSettingsPanelRendersProviderButtonsWithoutVerticalWordWrapAtNarrowWidth() {
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs-narrow-ai.json"))
        val scene = ImageComposeScene(width = 260, height = 240, density = Density(1f)) {
            ShellSurgeDesktopTheme(
                darkTheme = true,
                colourTheme = io.github.lordofpolls.shellwave.core.prefs.ColourTheme.SCHEMATIC,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    AiSettingsPanel(prefs, onSaveApiKey = {}, showHeader = false)
                }
            }
        }
        try {
            var image = scene.render(0L)
            for (frame in 1..6) image = scene.render(frame * 16_000_000L)
            save("dialog-ai-narrow-dark", image)

            val nodes = mutableListOf<SemanticsNode>()
            fun visit(node: SemanticsNode) {
                nodes += node
                node.children.forEach(::visit)
            }
            scene.semanticsOwners.forEach { visit(it.unmergedRootSemanticsNode) }

            val allTexts = nodes.flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
            }
            assertTrue("Missing Disabled chip: $allTexts", allTexts.contains("Disabled"))
            assertTrue("Missing OpenRouter chip: $allTexts", allTexts.contains("OpenRouter"))
            val customNode = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Custom / local" } == true
            } ?: error("Missing 'Custom / local' button text in $allTexts")
            assertTrue(
                "Custom / local text wrapped vertically! bounds=${customNode.boundsInRoot}",
                customNode.boundsInRoot.height <= 28f,
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun tunnelsDialogRendersForwardStatesAndCreateForm() {
        val host = host(1, "web-01", "web-01.example.com")
        // One forward RUNNING, one FAILED with an error, via the real PortForwardManager.
        val manager = PortForwardManager(
            startLocal = { _, _, _, _, _ -> Result.success(Unit) },
            startRemote = { _, _, _, _, _ -> Result.success(Unit) },
            startDynamic = { _, _, _ -> Result.success(Unit) },
            stopForwardCallback = { },
            onUpdated = { },
        )
        kotlinx.coroutines.runBlocking { manager.start(
            io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity(
                id = 7, hostId = 1, type = "LOCAL", bindAddress = "127.0.0.1", bindPort = 8080,
                targetHost = "db.internal", targetPort = 5432, autoStart = false,
            )
        ) }
        manager.handleStopped(99, "Port already in use")

        val rendered = renderScene(frames = 30) {
            TunnelsDialog(
                host = host,
                forwardManager = manager,
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
                loadForwards = {
                    listOf(
                        io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity(
                            id = 7, hostId = 1, type = "LOCAL", bindAddress = "127.0.0.1", bindPort = 8080,
                            targetHost = "db.internal", targetPort = 5432, autoStart = false,
                        ),
                        io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity(
                            id = 99, hostId = 1, type = "DYNAMIC", bindAddress = "127.0.0.1", bindPort = 1080,
                            targetHost = null, targetPort = null, autoStart = false,
                        ),
                    )
                },
                onCreateForward = { },
                onDismiss = { },
            )
        }
        save("dialog-tunnels-dark", rendered.image)
        assertTrue("tunnels dialog drew too little", distinctColors(rendered.image) > 100)
        assertContainsText("tunnels", rendered.texts, "RUNNING")
        assertContainsText("tunnels", rendered.texts, "FAILED")
        assertContainsText("tunnels", rendered.texts, "Port already in use")
        assertContainsText("tunnels", rendered.texts, "127.0.0.1:8080")
        assertContainsText("tunnels", rendered.texts, "127.0.0.1:1080")
        assertEquals(
            "running tunnel square is not the ok token",
            StatusColors.okDark.toArgb(),
            findFirstPixelOf(rendered.image, StatusColors.okDark.toArgb()),
        )
    }

    @Test
    fun scriptsDialogRendersParamsAndOutputSection() {
        val host = host(1, "web-01", "web-01.example.com")
        val runner = ScriptRunner(
            knownHostsFile = tmp.newFile("known_hosts"),
            keyValueStore = DesktopKeyValueStore(tmp.newFile("prefs.json")),
            hostVerificationGate = HostVerificationGate(),
            keyboardInteractiveGate = KeyboardInteractiveGate(),
        )
        val rendered = renderScene {
            ScriptsDialog(
                host = host,
                scriptRunner = runner,
                resolveAuth = { null },
                onInsertRun = { },
                onCreateScript = { },
                onDismiss = { },
                scripts = listOf(
                    script(1, "Restart nginx", """[{"name":"msg","type":"SECRET","label":"Secret"}]"""),
                    script(2, "Disk usage", "[]"),
                ),
            )
        }
        save("dialog-scripts-dark", rendered.image)
        assertTrue("scripts dialog drew too little", distinctColors(rendered.image) > 100)
        assertContainsText("scripts", rendered.texts, "Restart nginx")
        assertContainsText("scripts", rendered.texts, "Disk usage")
        assertContainsText("scripts", rendered.texts, "New script")
    }

    @Test
    fun sftpBrowserRendersErrorStatusWhenDisconnected() = kotlinx.coroutines.runBlocking {
        // An unconnected session: the listing fails, which exercises the error status line
        // and the empty-directory state rather than pretending a connection exists.
        val session = DesktopSshSession(
            label = "web-01", knownHostsFile = tmp.newFile("known_hosts").apply { deleteOnExit() },
        )
        val rendered = renderSceneUntil(
            sceneContext = coroutineContext,
            waitUntil = { texts -> texts.any { it.contains("List failed") } },
        ) {
            SftpBrowserDialog(session, fileTransfer = NoopFileTransfer, onDismiss = { })
        }
        save("dialog-sftp-dark", rendered.image)
        assertTrue("sftp dialog drew too little", distinctColors(rendered.image) > 100)
        assertContainsText("sftp", rendered.texts, "List failed")
        assertContainsText("sftp", rendered.texts, "Empty directory.")
    }

    private object NoopFileTransfer : io.github.lordofpolls.shellwave.platform.PlatformFileTransfer {
        override suspend fun pickFilesToUpload(): List<io.github.lordofpolls.shellwave.platform.LocalFileRef> = emptyList()
        override suspend fun pickDownloadTarget(suggestedName: String): io.github.lordofpolls.shellwave.platform.LocalSaveRef? = null
        override suspend fun pickTextFileContent(maxBytes: Long): io.github.lordofpolls.shellwave.platform.NamedFileBytes? = null
        override suspend fun saveExportFile(suggestedName: String, content: ByteArray): Boolean = false
    }


    @Test
    fun terminalSettingsSectionRendersPresetsAndSwatches() {
        // Dracula, straight from the shared built-ins: the preview strip's own background pixel
        // must appear, i.e. the committed palette reached the rendered swatches.
        val dracula = io.github.lordofpolls.shellwave.terminal.BuiltInColorSchemes.ALL
            .first { it.name == "Dracula" }
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs.json"))
        val image = render {
            io.github.lordofpolls.shellwave.desktop.ui.TerminalSettingsSection(
                profile = io.github.lordofpolls.shellwave.terminal.DEFAULT_TERMINAL_PROFILE,
                scheme = dracula,
                onSaveProfile = {},
                onSaveScheme = {},
                onApply = {},
                prefs = prefs,
                quickBarVisible = true,
                onToggleQuickBar = {},
            )
        }
        save("settings-terminal-dark", image)
        assertTrue("terminal settings drew too little", distinctColors(image) > 100)
        assertEquals(
            "Dracula background never rendered",
            dracula.background,
            findFirstPixelOf(image, dracula.background),
        )
    }
    @Test
    fun quickBarRendersKeysAndLatchedModifierInPrimary() {
        val image = render {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickBar(
                keys = io.github.lordofpolls.shellwave.desktop.ui.DEFAULT_QUICK_BAR_KEYS,
                rows = 1,
                ctrlLatched = true,
                altLatched = false,
                onCtrlToggle = {},
                onAltToggle = {},
                onSpecialKey = {},
                onMacro = {},
            )
        }
        save("quickbar-dark", image)
        // A bar is flat colour cells, not a text surface: a handful of tokens is the correct
        // render, so the real assertion is the latched-modifier token pixel below.
        assertTrue("quick bar drew too little", distinctColors(image) > 5)
        // Latched Ctrl is primary/onPrimary (Android LatchButton): the scheme's own primary
        // must actually be on screen, not just any green.
        assertEquals(
            "latched Ctrl key is not the primary token",
            0xFFA3E635.toInt(),
            findFirstPixelOf(image, 0xFFA3E635.toInt()),
        )
    }

    @Test
    fun desktopTextFieldSubmitsOnEnterAndIgnoresShiftEnterOrLetters() {
        var submitted = 0
        val scene = ImageComposeScene(width = 420, height = 160, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = io.github.lordofpolls.shellwave.core.prefs.ColourTheme.SCHEMATIC) {
                io.github.lordofpolls.shellwave.desktop.ui.DesktopTextField(
                    value = "secret",
                    onValueChange = {},
                    label = "Master passphrase",
                    password = true,
                    singleLine = true,
                    autoFocus = true,
                    onSubmit = { submitted++ },
                )
            }
        }
        try {
            scene.render(0L)
            scene.render(16_000_000L)
            fun pressKey(
                key: Key,
                codePoint: Int = 0,
                isShiftPressed: Boolean = false,
            ) {
                scene.sendKeyEvent(
                    KeyEvent(
                        key = key,
                        type = KeyEventType.KeyDown,
                        codePoint = codePoint,
                        isShiftPressed = isShiftPressed,
                    ),
                )
                scene.render(32_000_000L)
            }

            pressKey(Key.A, codePoint = 'a'.code)
            assertEquals("Letter key must not submit", 0, submitted)

            pressKey(Key.Enter, codePoint = '\n'.code, isShiftPressed = true)
            assertEquals("Shift+Enter must not submit", 0, submitted)

            pressKey(Key.Enter, codePoint = '\n'.code)
            assertEquals("Enter must submit once", 1, submitted)

            pressKey(Key.NumPadEnter, codePoint = '\n'.code)
            assertEquals("NumPad Enter must submit", 2, submitted)
        } finally {
            scene.close()
        }
    }

    @Test
    fun desktopNotificationsSettingsSectionRendersAlertsBellAndNtfy() {
        val prefs = DesktopKeyValueStore(tmp.newFile("notify-prefs.json")).apply {
            io.github.lordofpolls.shellwave.core.notify.DesktopNotificationPreferences.saveNtfyConfig(
                this,
                io.github.lordofpolls.shellwave.core.notify.NtfyConfig(enabled = true, topic = "test-topic"),
            )
        }
        val notifier = io.github.lordofpolls.shellwave.platform.DesktopPlatformNotifier(
            isWindowFocused = { false },
            runCommand = { true },
        )
        val rendered = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopNotificationsSettingsSection(
                prefs = prefs,
                notifier = notifier,
            )
        }
        assertTrue("Missing Command & output alerts: ${rendered.texts}", rendered.texts.any { it.contains("Command & output alerts") })
        assertTrue("Missing Notify on: ${rendered.texts}", rendered.texts.any { it.contains("Notify on") })
        assertTrue("Missing Idle settle delay: ${rendered.texts}", rendered.texts.any { it.contains("Idle settle delay") })
        assertTrue("Missing Terminal bell: ${rendered.texts}", rendered.texts.any { it.contains("Terminal bell") })
        assertTrue("Missing ntfy Push Relay: ${rendered.texts}", rendered.texts.any { it.contains("ntfy Push Relay") })
        assertTrue("Missing Server URL: ${rendered.texts}", rendered.texts.any { it.contains("Server URL") })
    }

    @Test
    fun desktopKnownHostsDialogListsFingerprint() = kotlinx.coroutines.runBlocking {
        val knownHosts = tmp.newFile("known_hosts")
        val rsaKey = java.security.KeyPairGenerator.getInstance("RSA")
            .apply { initialize(2048) }
            .generateKeyPair().public as java.security.interfaces.RSAPublicKey
        val blob = java.io.ByteArrayOutputStream().apply {
            val dos = java.io.DataOutputStream(this)
            val typeBytes = "ssh-rsa".toByteArray(Charsets.US_ASCII)
            val eBytes = rsaKey.publicExponent.toByteArray()
            val nBytes = rsaKey.modulus.toByteArray()
            dos.writeInt(typeBytes.size); dos.write(typeBytes)
            dos.writeInt(eBytes.size); dos.write(eBytes)
            dos.writeInt(nBytes.size); dos.write(nBytes)
        }.toByteArray()
        val encoded = java.util.Base64.getEncoder().encodeToString(blob)
        knownHosts.writeText("prod.example.com ssh-rsa $encoded\n")

        val rendered = renderSceneUntil(
            sceneContext = kotlin.coroutines.coroutineContext,
            waitUntil = { texts -> texts.any { it.contains("prod.example.com") } },
        ) {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopKnownHostsDialog(
                knownHostsFile = knownHosts,
                onDismiss = {},
            )
        }
        assertTrue("Missing title: ${rendered.texts}", rendered.texts.any { it.contains("Trusted host keys") })
        assertTrue("Missing host pattern: ${rendered.texts}", rendered.texts.any { it.contains("prod.example.com") })
        assertTrue("Missing key type: ${rendered.texts}", rendered.texts.any { it.contains("ssh-rsa") })
        assertTrue("Missing fingerprint: ${rendered.texts}", rendered.texts.any { it.contains("SHA256:") })
    }

    @Test
    fun hostEditorDialogRendersSessionStartupOptionsAndDefaultsResilientTrue() {
        val rendered = renderScene {
            io.github.lordofpolls.shellwave.feature.host.HostEditorDialog(
                initial = null,
                onDismiss = {},
                onSave = {},
            )
        }
        assertTrue("Missing Session & Startup: ${rendered.texts}", rendered.texts.any { it.contains("Session & Startup") })
        assertTrue("Missing Resilient session: ${rendered.texts}", rendered.texts.any { it.contains("Resilient session (tmux)") })
        assertTrue("Missing tmux session name field: ${rendered.texts}", rendered.texts.any { it.contains("tmux session name (optional)") })
        assertTrue("Missing Auto-launch: ${rendered.texts}", rendered.texts.any { it.contains("Auto-launch on connect") })
        val defaultDraft = io.github.lordofpolls.shellwave.feature.host.SharedHostDraft(
            label = "box",
            hostname = "box.internal",
            port = 22,
            username = "dev",
            authType = io.github.lordofpolls.shellwave.core.crypto.CredentialType.PASSWORD,
            password = "",
            keyPath = "",
            passphrase = "",
            groupName = "",
            useTailscale = false,
        )
        assertTrue("SharedHostDraft must default resilientSession=true", defaultDraft.resilientSession)
    }

    @Test
    fun sessionToolsDialogsRenderLinksPortsTmuxAndGitDiff() = kotlinx.coroutines.runBlocking {
        val links = listOf(
            io.github.lordofpolls.shellwave.terminal.TerminalLink(
                type = io.github.lordofpolls.shellwave.terminal.LinkType.URL,
                text = "http://nas.tail-scale.ts.net:3000/ui",
                startCol = 0,
                endCol = 35,
                row = 0,
            ),
            io.github.lordofpolls.shellwave.terminal.TerminalLink(
                type = io.github.lordofpolls.shellwave.terminal.LinkType.URL,
                text = "http://127.0.0.1:43210/callback",
                startCol = 0,
                endCol = 30,
                row = 1,
            ),
        )
        val linksRendered = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopSessionLinksDialog(
                links = links,
                activeEphemeralPorts = setOf(43210),
                tailscaleForwards = listOf(BackendForward(localPort = 51000, targetHost = "nas.tail-scale.ts.net", targetPort = 3000)),
                canTunnel = true,
                resolveTailscaleTarget = { url ->
                    if (url.contains("ts.net")) {
                        io.github.lordofpolls.shellwave.core.net.TailscaleWebTarget("http", "nas.tail-scale.ts.net", 3000, url)
                    } else null
                },
                onOpen = {},
                onTunnelAndOpen = { _, _ -> },
                onStopTunnel = {},
                onTailscalePreviewAndOpen = { _, _ -> },
                onStopTailscaleForward = {},
                onEditRemoteFile = {},
                onCopy = {},
                onDismiss = {},
            )
        }
        assertTrue("Missing Tailscale preview button: ${linksRendered.texts}", linksRendered.texts.any { it.contains("Tailscale preview") })
        assertTrue("Missing OAuth tunnel pill: ${linksRendered.texts}", linksRendered.texts.any { it.contains("localhost:43210") })

        val portsRendered = renderSceneUntil(
            sceneContext = kotlin.coroutines.coroutineContext,
            waitUntil = { texts -> texts.any { it.contains(":3000") } },
        ) {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopListeningPortsDialog(
                activeEphemeralPorts = emptySet(),
                onRefreshPorts = {
                    Result.success(
                        listOf(
                            io.github.lordofpolls.shellwave.session.RemoteListeningPort(3000, "127.0.0.1", "node", 4242),
                        ),
                    )
                },
                onForwardAndOpen = {},
                onForwardOnly = {},
                onOpenForwarded = {},
                onStopForward = {},
                onDismiss = {},
            )
        }
        assertTrue("Missing node process: ${portsRendered.texts}", portsRendered.texts.any { it.contains("node") })

        val tmuxRendered = renderSceneUntil(
            sceneContext = kotlin.coroutines.coroutineContext,
            waitUntil = { texts -> texts.any { it.contains("shellsurge") } },
        ) {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopTmuxInspectorDialog(
                onRefresh = {
                    io.github.lordofpolls.shellwave.session.RemoteTmuxInspectResult.Available(
                        listOf(
                            io.github.lordofpolls.shellwave.session.RemoteTmuxSession(
                                name = "shellsurge",
                                attached = true,
                                windows = listOf(
                                    io.github.lordofpolls.shellwave.session.RemoteTmuxWindow(
                                        sessionName = "shellsurge",
                                        index = 0,
                                        name = "claude",
                                        active = true,
                                        bellFlag = false,
                                        activityFlag = false,
                                        panes = listOf(
                                            io.github.lordofpolls.shellwave.session.RemoteTmuxPane("shellsurge", 0, 0, "dev", "node", "/home/dev", true),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    )
                },
                onSelectWindow = { _, _ -> },
                onSelectPane = { _, _, _ -> },
                onNewWindow = {},
                onKillWindow = { _, _ -> },
                onSwitchOrAttachSession = {},
                onNewSession = {},
                onKillSession = {},
                onDismiss = {},
            )
        }
        assertTrue("Missing tmux session: ${tmuxRendered.texts}", tmuxRendered.texts.any { it.contains("shellsurge") })
        assertTrue("Missing tmux window: ${tmuxRendered.texts}", tmuxRendered.texts.any { it.contains("claude") })

        val gitRendered = renderSceneUntil(
            sceneContext = kotlin.coroutines.coroutineContext,
            waitUntil = { texts -> texts.any { it.contains("src/Main.kt") } },
        ) {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopGitDiffDialog(
                onRefresh = {
                    io.github.lordofpolls.shellwave.session.RemoteGitRepoSnapshot(
                        repoRoot = "/home/dev/repo",
                        branch = "main",
                        files = listOf(
                            io.github.lordofpolls.shellwave.session.RemoteGitChangedFile("M", "src/Main.kt", "@@ -1 +1 @@\n-old\n+new"),
                        ),
                    )
                },
                onEditFile = {},
                onAskAgent = {},
                onDismiss = {},
            )
        }
        assertTrue("Missing branch: ${gitRendered.texts}", gitRendered.texts.any { it == "main" })
        assertTrue("Missing changed file: ${gitRendered.texts}", gitRendered.texts.any { it.contains("src/Main.kt") })
    }

    @Test
    fun vaultUnlockCopyReflectsPendingAction() {
        val host = io.github.lordofpolls.shellwave.core.db.entities.HostEntity(
            id = 1L,
            label = "Prod Box",
            hostname = "prod.example",
            port = 22,
            username = "ops",
            credentialId = 1L,
            lastConnectedAt = null,
            createdAt = 0L,
        )
        val draft = io.github.lordofpolls.shellwave.feature.host.SharedHostDraft(
            label = "",
            hostname = "staging.example",
            port = 22,
            username = "dev",
            authType = io.github.lordofpolls.shellwave.core.crypto.CredentialType.PASSWORD,
            password = "pw",
            keyPath = "",
            passphrase = "",
            groupName = "",
            useTailscale = false,
        )

        assertEquals(
            "Enter your master passphrase to unlock saved credentials.",
            vaultUnlockDescription(null, requiresSetup = false),
        )
        assertTrue(vaultUnlockDescription(null, requiresSetup = true).contains("Argon2id"))
        assertEquals("Unlock", vaultUnlockConfirmLabel(null, requiresSetup = false))
        assertEquals("Create & unlock", vaultUnlockConfirmLabel(null, requiresSetup = true))

        val connectAction = PendingVaultAction.ConnectHost(host)
        assertTrue(vaultUnlockDescription(connectAction, requiresSetup = false).contains("Prod Box"))
        assertTrue(vaultUnlockDescription(connectAction, requiresSetup = true).contains("Create a master passphrase"))
        assertTrue(vaultUnlockDescription(connectAction, requiresSetup = true).contains("Prod Box"))
        assertEquals("Unlock & connect", vaultUnlockConfirmLabel(connectAction, requiresSetup = false))
        assertEquals("Create & connect", vaultUnlockConfirmLabel(connectAction, requiresSetup = true))

        val unnamedHost = host.copy(label = " ")
        assertTrue(
            vaultUnlockDescription(PendingVaultAction.ConnectHost(unnamedHost), requiresSetup = false)
                .contains("prod.example"),
        )

        val saveAction = PendingVaultAction.SaveHostDraft(draft, existing = null)
        assertTrue(vaultUnlockDescription(saveAction, requiresSetup = false).contains("staging.example"))
        assertTrue(vaultUnlockDescription(saveAction, requiresSetup = true).contains("only create this once"))
        assertTrue(vaultUnlockDescription(saveAction, requiresSetup = true).contains("staging.example"))
        assertEquals("Unlock & save", vaultUnlockConfirmLabel(saveAction, requiresSetup = false))
        assertEquals("Create & save", vaultUnlockConfirmLabel(saveAction, requiresSetup = true))

        val secretAction = PendingVaultAction.SaveSecret("AI API key") {}
        assertTrue(vaultUnlockDescription(secretAction, requiresSetup = false).contains("AI API key"))
        assertTrue(vaultUnlockDescription(secretAction, requiresSetup = true).contains("Create a master passphrase"))
        assertTrue(vaultUnlockDescription(secretAction, requiresSetup = true).contains("AI API key"))
        assertEquals("Unlock & save", vaultUnlockConfirmLabel(secretAction, requiresSetup = false))
        assertEquals("Create & save", vaultUnlockConfirmLabel(secretAction, requiresSetup = true))

        assertTrue(
            vaultUnlockDescription(PendingVaultAction.MigrateKeyring, requiresSetup = false)
                .contains("migrate saved credentials"),
        )
        assertEquals("Unlock", vaultUnlockConfirmLabel(PendingVaultAction.MigrateKeyring, requiresSetup = false))
    }

    @Test
    fun scriptsPaneShowsTabsAndEditorPrefillsTemplate() {
        val emptyPane = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.ScriptsPane(
                scripts = emptyList(),
                hosts = listOf(host(1, "web-01", "web-01.example.com")),
                onOpenForHost = {},
                onAddScript = {},
                onAddFromTemplate = {},
                modifier = Modifier.height(480.dp),
            )
        }
        assertContainsText("scripts-pane", emptyPane.texts, "My scripts (0)")
        assertContainsText("scripts-pane", emptyPane.texts, "Templates (6)")
        assertContainsText("scripts-pane", emptyPane.texts, "Browse templates")

        val restartTemplate = io.github.lordofpolls.shellwave.feature.scripts.ScriptTemplates.ALL.last()
        val editorRendered = renderScene(height = 820) {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopScriptEditorDialog(
                hosts = listOf(host(1, "web-01", "web-01.example.com")),
                prefill = restartTemplate,
                onSave = {},
                onDismiss = {},
            )
        }
        assertContainsText("script-editor", editorRendered.texts, "Restart a systemd service")
        assertContainsText("script-editor", editorRendered.texts, "systemctl restart")
        assertContainsText("script-editor", editorRendered.texts, "{{service}}")
    }

    @Test
    fun quickConnectRowAndDialogsRender() {
        val h = host(1, "web-01", "web-01.example.com")
        val target = io.github.lordofpolls.shellwave.feature.home.QuickConnectTarget("alice", "web-01.example.com", 22)

        val hostsRendered = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.HostsPane(
                hosts = listOf(h),
                groups = emptyList(),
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
                onQuickConnect = {},
                modifier = Modifier.height(480.dp),
            )
        }
        assertContainsText("hosts-qc", hostsRendered.texts, "user@host:port")
        assertContainsText("hosts-qc", hostsRendered.texts, "Connect")

        val savedOffer = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickConnectSavedHostDialog(
                target = target,
                matches = listOf(h),
                onUseSaved = {},
                onEnterPassword = {},
                onCancel = {},
            )
        }
        assertContainsText("qc-saved", savedOffer.texts, "Use saved host?")
        assertContainsText("qc-saved", savedOffer.texts, "Use saved")
        assertContainsText("qc-saved", savedOffer.texts, "Enter password")

        val pwDialog = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickConnectPasswordDialog(
                target = target,
                tailscaleRunning = true,
                defaultUseTailscale = true,
                onCancel = {},
                onConnect = { _, _, _ -> },
            )
        }
        assertContainsText("qc-pw", pwDialog.texts, "Save host and password")
        assertContainsText("qc-pw", pwDialog.texts, "Route via Tailscale")
    }

    @Test
    fun desktopAboutDialogRendersUpstreamShellwaveAttributionAndLinks() {
        val rendered = renderScene {
            io.github.lordofpolls.shellwave.desktop.ui.DesktopAboutDialog(
                version = "2.0.0",
                onOpenUrl = {},
                onDismiss = {},
                noticeLoader = { "TEST NOTICE" },
                licenseLoader = { "TEST GPLV3" },
            )
        }
        assertContainsText("about", rendered.texts, "v2.0.0 · Linux Desktop")
        assertContainsText("about", rendered.texts, "agentic coding harnesses")
        assertContainsText("about", rendered.texts, "Built on Shellwave")
        assertContainsText("about", rendered.texts, "LordOfPolls")
        assertContainsText("about", rendered.texts, "Sponsor LordOfPolls")
        assertContainsText("about", rendered.texts, "Shellwave on GitHub")
        assertContainsText("about", rendered.texts, "Google Play")
        assertContainsText("about", rendered.texts, "F-Droid")
        assertContainsText("about", rendered.texts, "Source code")
        assertContainsText("about", rendered.texts, "Releases page")
        assertContainsText("about", rendered.texts, "3df69d1da197dd9bd71a3bafd902dffd720576b4")
        assertContainsText("about", rendered.texts, "Third-party notices")
        assertContainsText("about", rendered.texts, "Full licence text (GPLv3)")
    }

    @Test
    fun settingsSearchMatchesSupportAndHelpForShellwaveQueries() {
        val shellwaveMatches = io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("shellwave")
        assertTrue(
            "Expected SUPPORT in $shellwaveMatches",
            io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.SUPPORT in shellwaveMatches,
        )
        assertTrue(
            "Expected HELP in $shellwaveMatches",
            io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.HELP in shellwaveMatches,
        )
        val sponsorMatches = io.github.lordofpolls.shellwave.desktop.ui.matchingDesktopSettingsSections("sponsor")
        assertTrue(
            "Expected SUPPORT in $sponsorMatches",
            io.github.lordofpolls.shellwave.desktop.ui.DesktopSettingsSection.SUPPORT in sponsorMatches,
        )
    }

    @Test
    fun readDesktopAppVersionLoadsGeneratedResource() {
        val version = io.github.lordofpolls.shellwave.desktop.ui.readDesktopAppVersion()
        assertEquals("2.0.0", version)
    }
}
