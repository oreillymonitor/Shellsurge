@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.ui.InternalComposeUiApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package io.github.lordofpolls.shellwave.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.lordofpolls.shellwave.core.net.BackendForward
import io.github.lordofpolls.shellwave.core.net.BackendPingResult
import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.BackendTailscaleStatus
import io.github.lordofpolls.shellwave.core.net.SocksProxyCredentials
import io.github.lordofpolls.shellwave.core.net.TailscaleBackend
import io.github.lordofpolls.shellwave.core.net.TailscaleConfig
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.desktop.theme.ShellSurgeDesktopTheme
import io.github.lordofpolls.shellwave.desktop.ui.DesktopPeerConnectDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTailnetPeersDialog
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.net.SocketFactory

class DesktopTailnetDialogRenderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeTailnetBackend(
        initialStatus: BackendTailscaleStatus,
        initialPeers: List<BackendTailscalePeer> = emptyList(),
        initialForwards: List<BackendForward> = emptyList(),
    ) : TailscaleBackend {
        private val _status = MutableStateFlow(initialStatus)
        override val status: StateFlow<BackendTailscaleStatus> = _status.asStateFlow()
        private val _peers = MutableStateFlow(initialPeers)
        override val peers: StateFlow<List<BackendTailscalePeer>> = _peers.asStateFlow()
        private val _forwards = MutableStateFlow(initialForwards)
        override val forwards: StateFlow<List<BackendForward>> = _forwards.asStateFlow()

        override suspend fun start(config: TailscaleConfig, authKey: String?) = Result.success(Unit)
        override suspend fun stop() = Unit
        override suspend fun logout() = Unit
        override suspend fun pingPeer(target: String) = BackendPingResult(
            ip = "100.64.1.2",
            nodeName = target,
            latencyMs = 4.2,
            direct = true,
            endpoint = "192.168.1.50:41641",
        )
        override suspend fun startTcpForward(targetHost: String, targetPort: Int) = Result.success(43210)
        override suspend fun stopTcpForward(localPort: Int) = Unit
        override suspend fun socksProxyCredentials(): SocksProxyCredentials? = null
        override fun socketFactory(): SocketFactory? = null
    }

    private object NoopClipboard : PlatformClipboard {
        override fun copyText(label: String, text: String) = Unit
        override fun pasteText(): String? = null
        override fun copyPrimarySelection(text: String) = Unit
        override fun pastePrimarySelection(): String? = null
    }

    private object NoopLinkOpener : PlatformLinkOpener {
        override suspend fun openExternalUrl(url: String) = true
    }

    private fun renderTexts(
        width: Int = 780,
        height: Int = 720,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): List<String> {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                Column(androidx.compose.ui.Modifier.fillMaxWidth()) { content() }
            }
        }
        try {
            scene.render(0L)
            for (f in 1..6) scene.render(f * 16_000_000L)
            val out = mutableListOf<String>()
            fun visit(node: SemanticsNode) {
                node.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
                node.config.getOrNull(SemanticsProperties.EditableText)?.let { out += it.text }
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { out += it }
                node.children.forEach(::visit)
            }
            scene.semanticsOwners.forEach { visit(it.unmergedRootSemanticsNode) }
            return out
        } finally {
            scene.close()
        }
    }

    @Test
    fun stoppedAndNeedsLoginStatesRenderControlsAndAuthUrl() {
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs-stopped.json"))
        val stoppedBackend = FakeTailnetBackend(
            BackendTailscaleStatus(
                state = "Stopped",
                lastError = "shellsurge-tsbridge binary not found",
            ),
        )
        val stoppedTexts = renderTexts {
            DesktopTailnetPeersDialog(
                backend = stoppedBackend,
                prefs = prefs,
                clipboard = NoopClipboard,
                linkOpener = NoopLinkOpener,
                onConnectPeer = { _, _, _, _, _ -> },
                onSavePeer = { _, _, _, _, _, _ -> Result.success(Unit) },
                onDismiss = {},
            )
        }
        assertTrue(stoppedTexts.any { it.contains("Tailnet Devices") })
        assertTrue(stoppedTexts.any { it.contains("Connect Tailscale") })
        assertTrue(stoppedTexts.any { it.contains("shellsurge-tsbridge binary not found") })

        val loginBackend = FakeTailnetBackend(
            BackendTailscaleStatus(
                state = "NeedsLogin",
                authUrl = "https://login.tailscale.com/a/abc123",
            ),
        )
        val loginTexts = renderTexts {
            DesktopTailnetPeersDialog(
                backend = loginBackend,
                prefs = prefs,
                clipboard = NoopClipboard,
                linkOpener = NoopLinkOpener,
                onConnectPeer = { _, _, _, _, _ -> },
                onSavePeer = { _, _, _, _, _, _ -> Result.success(Unit) },
                onDismiss = {},
            )
        }
        assertTrue(loginTexts.any { it.contains("Sign in required") })
        assertTrue(loginTexts.any { it.contains("Sign in") })
        assertTrue(loginTexts.any { it.contains("Copy URL") })
        assertTrue(loginTexts.any { it.contains("https://login.tailscale.com/a/abc123") })
    }

    @Test
    fun runningStateRendersPeersBadgesAndActiveWebPreviews() {
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs-running.json"))
        val backend = FakeTailnetBackend(
            initialStatus = BackendTailscaleStatus(
                state = "Running",
                selfIp = "100.64.0.10",
                tailnetName = "tail-scale.ts.net",
                proxyPort = 1080,
            ),
            initialPeers = listOf(
                BackendTailscalePeer(
                    id = "p1",
                    hostName = "nas-box",
                    dnsName = "nas-box.tail-scale.ts.net.",
                    ips = listOf("100.64.1.2"),
                    os = "linux",
                    online = true,
                    sshHostKeys = true,
                    primaryRoutes = listOf("192.168.10.0/24", "10.0.0.0/8", "172.16.0.0/12"),
                    curAddr = "192.168.10.5:41641",
                ),
                BackendTailscalePeer(
                    id = "p2",
                    hostName = "workstation",
                    dnsName = "workstation.tail-scale.ts.net.",
                    ips = listOf("100.64.1.9"),
                    os = "linux",
                    online = false,
                    sshHostKeys = false,
                    relay = "iad",
                ),
            ),
            initialForwards = listOf(
                BackendForward(localPort = 43210, targetHost = "nas-box.tail-scale.ts.net", targetPort = 3000),
            ),
        )
        val texts = renderTexts {
            DesktopTailnetPeersDialog(
                backend = backend,
                prefs = prefs,
                clipboard = NoopClipboard,
                linkOpener = NoopLinkOpener,
                onConnectPeer = { _, _, _, _, _ -> },
                onSavePeer = { _, _, _, _, _, _ -> Result.success(Unit) },
                onDismiss = {},
            )
        }
        assertTrue(texts.any { it.contains("100.64.0.10 • tail-scale.ts.net") })
        assertTrue(texts.any { it.contains("Active Tailnet Web Previews") })
        assertTrue(texts.any { it.contains("nas-box.tail-scale.ts.net:3000 → :43210") })
        assertTrue(texts.any { it.contains("nas-box") })
        assertTrue(texts.any { it.contains("100.64.1.2 • linux") })
        assertTrue(texts.any { it.contains("Direct") })
        assertTrue(texts.any { it.contains("192.168.10.0/24") })
        assertTrue(texts.any { it.contains("+1 routes") })
        assertTrue(texts.any { it == "SSH" })
        assertTrue(texts.any { it.contains("workstation") })
    }

    @Test
    fun peerConnectDialogRendersPingWebUiAndKeylessSshOptions() {
        val peer = BackendTailscalePeer(
            id = "p1",
            hostName = "dev-box",
            dnsName = "dev-box.tail-scale.ts.net.",
            ips = listOf("100.64.2.5"),
            os = "linux",
            online = true,
            sshHostKeys = true,
            primaryRoutes = listOf("10.20.0.0/16"),
        )
        val texts = renderTexts {
            DesktopPeerConnectDialog(
                peer = peer,
                initialPingResult = BackendPingResult(
                    ip = "100.64.2.5",
                    nodeName = "dev-box",
                    latencyMs = 3.6,
                    direct = true,
                    endpoint = "192.168.1.5:41641",
                ),
                onPing = { BackendPingResult(error = "unused") },
                onOpenWebPreview = { _, _ -> },
                onDismiss = {},
                onConnect = { _, _, _, _, _, _ -> },
                onSave = { _, _, _, _, _, _ -> Result.success(Unit) },
            )
        }
        assertTrue(texts.any { it.contains("dev-box") })
        assertTrue(texts.any { it.contains("dev-box.tail-scale.ts.net") })
        assertTrue(texts.any { it.contains("Ping") })
        assertTrue(texts.any { it.contains("Web UI") })
        assertTrue(texts.any { it.contains("Direct · 4 ms · 192.168.1.5:41641") })
        assertTrue(texts.any { it.contains("Advertised subnets: 10.20.0.0/16") })
        assertTrue(texts.any { it.contains("Use Tailscale SSH (keyless)") })
        assertTrue(texts.any { it.contains("Resilient session (tmux)") })
        assertTrue(texts.any { it.contains("tmux session name (optional)") })
        assertTrue(texts.any { it == "Save" })
        assertTrue(texts.any { it == "Connect" })
        assertTrue(texts.any { it == "Cancel" })
    }
}
