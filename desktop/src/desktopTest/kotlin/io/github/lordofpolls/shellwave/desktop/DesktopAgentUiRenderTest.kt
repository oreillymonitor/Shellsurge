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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.lordofpolls.shellwave.core.prefs.AgentCli
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.core.prefs.DefaultKeyBarDeck
import io.github.lordofpolls.shellwave.desktop.theme.ShellSurgeDesktopTheme
import io.github.lordofpolls.shellwave.desktop.ui.CodingAgentsSettingsSection
import io.github.lordofpolls.shellwave.desktop.ui.DEFAULT_QUICK_BAR_KEYS
import io.github.lordofpolls.shellwave.desktop.ui.DesktopAgentMenuDialog
import io.github.lordofpolls.shellwave.desktop.ui.DesktopAgentSidePane
import io.github.lordofpolls.shellwave.desktop.ui.DesktopInlinePromptComposer
import io.github.lordofpolls.shellwave.desktop.ui.DesktopQuickBar
import io.github.lordofpolls.shellwave.desktop.ui.DesktopTerminalDock
import io.github.lordofpolls.shellwave.desktop.ui.VoiceSttSettingsSection
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import io.github.lordofpolls.shellwave.terminal.AgentBarChoice
import io.github.lordofpolls.shellwave.terminal.AgentBarContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopAgentUiRenderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun renderTexts(
        width: Int = 780,
        height: Int = 680,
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
    fun twoTierQuickBarRendersAdaptiveAgentAndShellDecksWithMicAndRobot() {
        val approvalTexts = renderTexts(height = 120) {
            DesktopQuickBar(
                keys = DEFAULT_QUICK_BAR_KEYS,
                rows = 2,
                ctrlLatched = false,
                altLatched = false,
                onCtrlToggle = {},
                onAltToggle = {},
                onSpecialKey = {},
                onMacro = {},
                agentDeckActive = true,
                agentContext = AgentBarContext.NumberedChoices(
                    listOf(AgentBarChoice("1: Allow once", "1"), AgentBarChoice("2: Deny", "2")),
                ),
                onToggleDeck = {},
                onQuickAction = { _, _ -> },
                onPaste = {},
                onOpenRobotMenu = {},
                onVoiceClick = {},
                hasComposerDraft = true,
                onToggleComposer = {},
            )
        }
        assertTrue(approvalTexts.any { it.contains("1: Allow once") })
        assertTrue(approvalTexts.any { it.contains("⇧TAB") })
        assertTrue(approvalTexts.any { it.contains("Open agent quick response menu") })
        assertTrue(approvalTexts.any { it.contains("Start microphone voice input") })
        assertTrue(approvalTexts.any { it.contains("Resume saved prompt draft") })

        val runningTexts = renderTexts(height = 120) {
            DesktopQuickBar(
                keys = DEFAULT_QUICK_BAR_KEYS,
                rows = 2,
                ctrlLatched = false,
                altLatched = false,
                onCtrlToggle = {},
                onAltToggle = {},
                onSpecialKey = {},
                onMacro = {},
                agentDeckActive = true,
                agentContext = AgentBarContext.Running,
                isVoiceListening = true,
                onToggleDeck = {},
                onQuickAction = { _, _ -> },
                onOpenRobotMenu = {},
                onVoiceClick = {},
                onToggleComposer = {},
            )
        }
        assertTrue(runningTexts.any { it.contains("ESC STOP") })
        assertTrue(runningTexts.any { it.contains("^C KILL") })
        assertTrue(runningTexts.any { it.contains("LISTENING") })

        val shellTexts = renderTexts(height = 120) {
            DesktopQuickBar(
                keys = DEFAULT_QUICK_BAR_KEYS,
                rows = 2,
                ctrlLatched = true,
                altLatched = false,
                onCtrlToggle = {},
                onAltToggle = {},
                onSpecialKey = {},
                onMacro = {},
                agentDeckActive = false,
                onToggleDeck = {},
                onQuickAction = { _, _ -> },
                onOpenRobotMenu = {},
                onVoiceClick = {},
                onToggleComposer = {},
            )
        }
        assertTrue(shellTexts.any { it == "CTRL" })
        assertTrue(shellTexts.any { it == "HOME" })
        assertTrue(shellTexts.any { it == "END" })
        assertTrue(shellTexts.any { it == "|" })
    }

    @Test
    fun robotMenuRendersAgentsSlashCommandsPromptsAndOmitsSummarize() {
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs.json"))
        val texts = renderTexts {
            DesktopAgentMenuDialog(
                prefs = prefs,
                agentDeckActive = true,
                onToggleDeck = {},
                onSendText = { _, _ -> },
                onSendRaw = {},
                onOpenComposerWithText = {},
                onOpenReadableOutput = {},
                onDismiss = {},
            )
        }
        assertTrue(texts.any { it.contains("Quick Response") })
        assertTrue(texts.any { it.contains("Claude Code") })
        assertTrue(texts.any { it.contains("/compact") })
        assertTrue(texts.any { it.contains("Run tests") })
        assertTrue(texts.any { it.contains("claude -c") })
        assertTrue(texts.any { it == "Read" })
        assertFalse("Digest/Summarize must not be in Desktop Robot menu", texts.any { it.contains("Summarize", ignoreCase = true) })
    }

    @Test
    fun inlineComposerAndSettingsSectionsRenderControls() {
        val composerTexts = renderTexts(height = 180) {
            DesktopInlinePromptComposer(
                text = "fix the flaky test",
                onTextChange = {},
                expanded = false,
                onToggleExpanded = {},
                onSend = { _, _ -> },
                onClose = {},
                activeAgent = AgentCli.CLAUDE,
                externalStatus = "Listening…",
                onUploadFile = { null },
            )
        }
        assertTrue(composerTexts.any { it.contains("fix the flaky test") })
        assertTrue(composerTexts.any { it.contains("Listening…") })
        assertTrue(composerTexts.any { it.contains("Polish prompt") })
        assertTrue(composerTexts.any { it.contains("Translate to shell command") })
        assertTrue(composerTexts.any { it.contains("Upload and attach file") })

        val prefs = DesktopKeyValueStore(tmp.newFile("settings.json"))
        val agentSettingsTexts = renderTexts(height = 360) {
            CodingAgentsSettingsSection(
                prefs = prefs,
                defaultDeck = DefaultKeyBarDeck.AGENT,
                onDefaultDeckChange = {},
            )
        }
        assertTrue(agentSettingsTexts.any { it.contains("Coding Agents") })
        assertTrue(agentSettingsTexts.any { it.contains("Antigravity CLI") })

        val voiceSettingsTexts = renderTexts(height = 760) {
            VoiceSttSettingsSection(prefs = prefs, onSaveApiKey = {})
        }
        assertTrue(voiceSettingsTexts.any { it.contains("Voice input (microphone)") })
        assertTrue(voiceSettingsTexts.any { it.contains("Local Whisper CLI") })
        assertTrue(voiceSettingsTexts.any { it.contains("OpenAI-compatible") })
        assertTrue(voiceSettingsTexts.any { it.contains("Mic:") })

        val localPrefs = DesktopKeyValueStore(tmp.newFile("settings-local-stt.json")).apply {
            io.github.lordofpolls.shellwave.core.voice.VoiceSttPreferences.save(
                this,
                io.github.lordofpolls.shellwave.core.voice.VoiceSttConfig(
                    mode = io.github.lordofpolls.shellwave.core.voice.VoiceSttMode.LOCAL_WHISPER_CLI,
                ),
            )
        }
        val localVoiceTexts = renderTexts(height = 920) {
            VoiceSttSettingsSection(prefs = localPrefs, onSaveApiKey = {})
        }
        assertTrue(localVoiceTexts.any { it.contains("Tiny (English)") })
        assertTrue(localVoiceTexts.any { it.contains("Base (English)") })
        assertTrue(localVoiceTexts.any { it.contains("Small (English)") })
    }

    private data class CapturedNode(val labels: List<String>, val bounds: Rect)

    private fun renderNodesAndImage(
        width: Int,
        height: Int,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): Pair<Image, List<CapturedNode>> {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            ShellSurgeDesktopTheme(darkTheme = true, colourTheme = ColourTheme.SCHEMATIC) {
                Column(androidx.compose.ui.Modifier.fillMaxWidth()) { content() }
            }
        }
        try {
            var image = scene.render(0L)
            for (f in 1..6) image = scene.render(f * 16_000_000L)
            val nodes = mutableListOf<CapturedNode>()
            fun visit(node: SemanticsNode) {
                val labels = buildList {
                    node.config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                    node.config.getOrNull(SemanticsProperties.EditableText)?.let { add(it.text) }
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { add(it) }
                }
                nodes += CapturedNode(labels = labels, bounds = node.boundsInRoot)
                node.children.forEach(::visit)
            }
            scene.semanticsOwners.forEach { visit(it.unmergedRootSemanticsNode) }
            return image to nodes
        } finally {
            scene.close()
        }
    }

    private fun saveSnapshot(name: String, image: Image) {
        val dir = File("build/ui-snapshots").apply { mkdirs() }
        File(dir, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    @Test
    fun agentSidePaneAndDockedComposerRenderExpectedControls() {
        val prefs = DesktopKeyValueStore(tmp.newFile("prefs-sidepane.json"))
        val (sideImage, sideNodes) = renderNodesAndImage(width = 340, height = 700) {
            DesktopAgentSidePane(
                prefs = prefs,
                agentDeckActive = true,
                onToggleDeck = {},
                onSendText = { _, _ -> },
                onSendRaw = {},
                onOpenComposerWithText = {},
                onOpenReadableOutput = {},
                onClose = {},
            )
        }
        saveSnapshot("pane-agent-side-dark", sideImage)
        val sideTexts = sideNodes.flatMap { it.labels }
        assertTrue(sideTexts.any { it.contains("Quick Response") })
        assertTrue(sideTexts.any { it.contains("DECISIONS") })
        assertTrue(sideTexts.any { it.contains("Claude Code") })
        assertTrue(sideTexts.any { it.contains("/compact") })
        assertTrue(sideTexts.any { it.contains("Run tests") })
        assertTrue(sideTexts.any { it.contains("claude -c") })
        assertTrue(sideTexts.any { it == "Read" })
        assertTrue(sideTexts.any { it.contains("Close pane after send") })
        assertFalse("Digest/Summarize must remain omitted", sideTexts.any { it.contains("Summarize", ignoreCase = true) })
        val closeFooter = sideNodes.first { it.labels.any { label -> label.contains("Close pane after send") } }
        assertTrue("Expected real measured bounds for footer", closeFooter.bounds.bottom > 100f)
        assertTrue(
            "Agent side pane should fit within 700dp without scrolling (footerBottom=${closeFooter.bounds.bottom})",
            closeFooter.bounds.bottom <= 700f,
        )

        val dockedComposerTexts = renderTexts(width = 640, height = 140) {
            DesktopInlinePromptComposer(
                text = "",
                onTextChange = {},
                expanded = false,
                onToggleExpanded = {},
                onSend = { _, _ -> },
                onClose = {},
                showCloseButton = false,
                onVoiceClick = {},
            )
        }
        assertFalse("Docked composer must hide close button", dockedComposerTexts.any { it == "Close composer" })
        assertTrue(dockedComposerTexts.any { it.contains("Start microphone voice input") })
        assertTrue(dockedComposerTexts.any { it.contains("Esc → terminal") })
    }

    @Test
    fun terminalDockPlacesTwoLineClusterBesideComposerWithoutDuplicateControls() {
        val (dockImage, nodes) = renderNodesAndImage(width = 780, height = 120) {
            DesktopTerminalDock(
                keys = DEFAULT_QUICK_BAR_KEYS,
                rows = 2,
                ctrlLatched = false,
                altLatched = false,
                onCtrlToggle = {},
                onAltToggle = {},
                onSpecialKey = {},
                onMacro = {},
                quickBarVisible = true,
                agentDeckActive = true,
                agentContext = AgentBarContext.Default,
                hasCustomLayout = false,
                onToggleDeck = {},
                onQuickAction = { _, _ -> },
                onSendRaw = {},
                robotMenuOpen = false,
                onOpenRobotMenu = {},
                onFocusTerminal = {},
                composerContent = { composerModifier ->
                    DesktopInlinePromptComposer(
                        text = "draft",
                        onTextChange = {},
                        expanded = false,
                        onToggleExpanded = {},
                        onSend = { _, _ -> },
                        onClose = {},
                        showCloseButton = false,
                        onVoiceClick = {},
                        modifier = composerModifier,
                    )
                },
            )
        }
        saveSnapshot("dock-composer-cluster-dark", dockImage)
        val texts = nodes.flatMap { it.labels }
        assertTrue(texts.any { it == "ESC" })
        assertTrue(texts.any { it == "⇧TAB" })
        assertTrue(texts.any { it == "^C" })
        assertTrue(texts.any { it == "↑" })
        assertTrue(texts.any { it == "↓" })
        assertTrue(texts.any { it == "Open agent quick response menu" })
        assertTrue(texts.any { it == "Switch to Shell deck" })
        assertTrue(texts.any { it == "Send Enter key" })
        assertFalse("Composer toggle button must not be in keybar", texts.any { it == "Focus prompt composer" || it == "Open prompt composer" })
        assertEquals(
            "Mic button must appear exactly once (inside composer only)",
            1,
            texts.count { it == "Start microphone voice input" },
        )
        assertFalse("Static idle Y key should be removed from keybar", texts.any { it == "Y" })
        assertFalse("Static idle N key should be removed from keybar", texts.any { it == "N" })

        val escNode = nodes.first { it.labels.contains("ESC") }
        val ctrlCNode = nodes.first { it.labels.contains("^C") }
        val composerNode = nodes.first { it.labels.contains("draft") }
        assertTrue(
            "ESC and ^C should be stacked on two lines (esc=${escNode.bounds}, ctrlC=${ctrlCNode.bounds})",
            ctrlCNode.bounds.top > escNode.bounds.top,
        )
        assertTrue(
            "Cluster should sit to the right of the composer (esc=${escNode.bounds}, composer=${composerNode.bounds})",
            escNode.bounds.left >= composerNode.bounds.right,
        )
    }
}
