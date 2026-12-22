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
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toArgb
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
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): RenderedScene {
        val scene = ImageComposeScene(width = 420, height = 760, density = Density(1f)) {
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
}
