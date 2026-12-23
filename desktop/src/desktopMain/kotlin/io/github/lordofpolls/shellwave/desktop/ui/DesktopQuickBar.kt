@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package io.github.lordofpolls.shellwave.desktop.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.termux.terminal.KeyHandler
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.terminal.AgentBarContext
import io.github.lordofpolls.shellwave.ui.design.MachineText
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import java.util.Locale

/**
 * Desktop parity port of Android's two-tier key bar (`app/.../terminal/KeyBar.kt` +
 * `KeyBarLayoutModel.kt`), docked at the bottom of the terminal view.
 *
 * Preserved from Android:
 * - Two-tier Agent Deck: Row 1 adapts dynamically to [AgentBarContext] (numbered choices, yes/no
 *   confirmation, password prompt, running controls, or idle `1 2 3 Y N`); Row 2 holds fixed
 *   controls (`⇄`, `ESC`, `⇧TAB`, `^C`, `Paste`).
 * - Built-in two-row Shell Deck: `Ctrl Alt ESC TAB ← ~ HOME` / `⇄ / - | → \ END`, or custom
 *   `KeyBarLayoutEntity` rows chunked across 1–2 rows.
 * - Pinned right-hand vertical `↑`/`↓` stack (hold-to-repeat) + 2×2 action grid: Robot menu
 *   (long-press swaps deck), Linux Mic, dedicated Enter (`⏎`), and Prompt Composer toggle (with
 *   draft dot badge).
 * - Inline Prompt Composer bay mode: replaces the key rows while keeping Mic and Close pinned.
 * - Exact key semantics, `PgUp`/`PgDn` scrollback gate, and Android `keysJson` wire format.
 *
 * When all two-tier callbacks are omitted, falls back cleanly to the compact legacy flat row so
 * callers/tests that only care about modifier keys keep working unchanged.
 */

/** Android `TerminalInput.ctrlCode`: A-Z maps to its control byte, everything else stays itself. */
internal fun ctrlCode(char: Char): Char? {
    val upper = char.uppercaseChar()
    if (upper !in 'A'..'Z') return null
    return (upper - 'A' + 1).toChar()
}

enum class QuickBarKeyType { SPECIAL, MACRO, CURSOR_CLUSTER }

data class QuickBarKey(
    val label: String,
    val type: QuickBarKeyType,
    val keyCode: Int = 0,
    val macroText: String = "",
)

/**
 * Android's `DEFAULT_KEY_BAR_KEYS` (Esc, Tab, Home, End, Arrows cluster), with the cluster
 * expanded into the four arrow keys for custom/legacy flat rows.
 */
val DEFAULT_QUICK_BAR_KEYS: List<QuickBarKey> =
    listOf(
        QuickBarKey("Esc", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_ESCAPE),
        QuickBarKey("Tab", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_TAB),
        QuickBarKey("Home", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_MOVE_HOME),
        QuickBarKey("End", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_MOVE_END),
        QuickBarKey("←", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_LEFT),
        QuickBarKey("↑", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_UP),
        QuickBarKey("↓", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_DOWN),
        QuickBarKey("→", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_RIGHT),
    )

/** `SessionsScreen.sendText`: one-shot latches, first character only, newline to carriage return. */
internal fun quickBarTextBytes(text: String, ctrlLatched: Boolean, altLatched: Boolean): ByteArray {
    val transformed = when {
        text.isNotEmpty() && ctrlLatched -> (ctrlCode(text[0]) ?: text[0]) + text.substring(1)
        text.isNotEmpty() && altLatched -> "\u001B$text"
        else -> text
    }
    return transformed.replace('\n', '\r').toByteArray(Charsets.UTF_8)
}

/** What a quick-bar special key produces: PTY bytes, or a local scrollback step. */
sealed interface QuickBarOutput {
    data class Bytes(val bytes: ByteArray) : QuickBarOutput {
        override fun equals(other: Any?) = other is Bytes && bytes.contentEquals(other.bytes)
        override fun hashCode() = bytes.contentHashCode()
    }
    data class Scroll(val lines: Int) : QuickBarOutput
}

/**
 * `SessionsScreen.sendSpecialKey`, as a pure function. `PgUp`/`PgDn` become a viewport step only
 * with no latch, no mouse tracking and no alternate buffer; otherwise the keycode goes through
 * `KeyHandler` with the latched modifier mode.
 */
internal fun quickBarSpecialOutput(
    keyCode: Int,
    ctrlLatched: Boolean,
    altLatched: Boolean,
    cursorApp: Boolean,
    keypadApp: Boolean,
    mouseTracking: Boolean,
    altBuffer: Boolean,
): QuickBarOutput? {
    if (!ctrlLatched && !altLatched && !mouseTracking && !altBuffer) {
        when (keyCode) {
            AndroidKeyEvent.KEYCODE_PAGE_UP -> return QuickBarOutput.Scroll(-10)
            AndroidKeyEvent.KEYCODE_PAGE_DOWN -> return QuickBarOutput.Scroll(10)
        }
    }
    val keyMode =
        (if (ctrlLatched) KeyHandler.KEYMOD_CTRL else 0) or (if (altLatched) KeyHandler.KEYMOD_ALT else 0)
    return KeyHandler.getCode(keyCode, keyMode, cursorApp, keypadApp)
        ?.toByteArray(Charsets.UTF_8)
        ?.let { QuickBarOutput.Bytes(it) }
}

/**
 * Decodes Android's `KeyBarLayoutEntity.keysJson`. Corrupt or blank rows degrade to
 * [DEFAULT_QUICK_BAR_KEYS]; stored clusters expand into four arrows.
 */
internal fun decodeQuickBarKeys(json: String): List<QuickBarKey> {
    if (json.isBlank()) return DEFAULT_QUICK_BAR_KEYS
    val decoded = runCatching {
        val array = Json.parseToJsonElement(json).jsonArray
        array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val label = (obj["label"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val type = runCatching {
                QuickBarKeyType.valueOf((obj["type"] as? JsonPrimitive)?.contentOrNull ?: "")
            }.getOrDefault(QuickBarKeyType.SPECIAL)
            QuickBarKey(
                label = label,
                type = type,
                keyCode = (obj["keyCode"] as? JsonPrimitive)?.intOrNull ?: 0,
                macroText = (obj["macroText"] as? JsonPrimitive)?.contentOrNull ?: "",
            )
        }
    }.getOrDefault(emptyList())
    val expanded = decoded.flatMap { key ->
        if (key.type == QuickBarKeyType.CURSOR_CLUSTER) {
            listOf(
                QuickBarKey("←", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_LEFT),
                QuickBarKey("↑", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_UP),
                QuickBarKey("↓", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_DOWN),
                QuickBarKey("→", QuickBarKeyType.SPECIAL, keyCode = AndroidKeyEvent.KEYCODE_DPAD_RIGHT),
            )
        } else {
            listOf(key)
        }
    }
    return expanded.ifEmpty { DEFAULT_QUICK_BAR_KEYS }
}

/** `KeyBarLayoutEntity.rows` is validated where used: anything outside 1..2 degrades to one row. */
internal fun quickBarRows(rows: Int): Int = if (rows == 2) 2 else 1

private val QuickKeyHeight = 28.dp
private val QuickKeyGap = 4.dp
private val QuickIconSize = 16.dp

/** Compact desktop key cell: 28dp tall, mono label, optional icon / semantic colours. */
@Composable
private fun QuickKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    latched: Boolean = false,
    isMonospace: Boolean = true,
    icon: ImageVector? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    description: String? = null,
    keyHeight: Dp = QuickKeyHeight,
) {
    val bg = containerColor ?: if (latched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = contentColor ?: if (latched) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val borderColor = if (latched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .height(keyHeight)
            .widthIn(min = 40.dp)
            .then(
                if (description != null) {
                    Modifier.semantics {
                        contentDescription = description
                        if (latched) stateDescription = "active"
                    }
                } else {
                    Modifier
                }
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            if (isMonospace) {
                MachineText(
                    label.uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Compact icon-only pinned button in the right-hand 2×2 action grid. */
@Composable
private fun PinnedBarIconKey(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    badgeDot: Boolean = false,
    keyHeight: Dp = QuickKeyHeight,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier
            .size(width = 34.dp, height = keyHeight)
            .clip(RoundedCornerShape(DesktopRadii.chip))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                role = Role.Button,
            )
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
            if (badgeDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 3.dp, end = 3.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

/** Press-and-hold repeating arrow key for the pinned vertical ↑/↓ column. */
@Composable
private fun RepeatingArrowKey(
    glyph: String,
    keyCode: Int,
    description: String,
    onSpecialKey: (keyCode: Int) -> Unit,
    keyHeight: Dp = QuickKeyHeight,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    LaunchedEffect(pressed, keyCode) {
        if (!pressed) return@LaunchedEffect
        delay(400L)
        while (true) {
            onSpecialKey(keyCode)
            delay(50L)
        }
    }

    Surface(
        onClick = { onSpecialKey(keyCode) },
        interactionSource = interactionSource,
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .size(width = 32.dp, height = keyHeight)
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            MachineText(glyph, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun DeckSwapKey(
    inShellDeck: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = QuickKeyHeight,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = if (inShellDeck) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (inShellDeck) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier
            .size(width = 34.dp, height = keyHeight)
            .semantics {
                contentDescription = if (inShellDeck) "Switch to Agent deck" else "Switch to Shell deck"
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(QuickIconSize))
        }
    }
}

@Composable
private fun MicPinnedKey(
    listening: Boolean,
    transcribing: Boolean,
    onClick: () -> Unit,
) {
    PinnedBarIconKey(
        contentDescription = when {
            transcribing -> "Transcribing voice input"
            listening -> "Stop microphone recording"
            else -> "Start microphone voice input"
        },
        onClick = { if (!transcribing) onClick() },
        containerColor = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (listening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface,
    ) {
        if (transcribing) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = if (listening) Icons.Outlined.GraphicEq else Icons.Outlined.Mic,
                contentDescription = null,
                modifier = Modifier.size(QuickIconSize),
            )
        }
    }
}

/**
 * The dock itself: supports the legacy flat layout (when all two-tier callbacks are null),
 * the two-tier Agent Deck / Shell Deck with pinned `↑`/`↓` and 2×2 action grid, and the
 * inline Prompt Composer bay.
 */
@Composable
fun DesktopQuickBar(
    keys: List<QuickBarKey>,
    rows: Int,
    ctrlLatched: Boolean,
    altLatched: Boolean,
    onCtrlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onMacro: (text: String) -> Unit,
    modifier: Modifier = Modifier,
    agentDeckActive: Boolean = false,
    agentContext: AgentBarContext = AgentBarContext.Default,
    hasCustomLayout: Boolean = false,
    onToggleDeck: (() -> Unit)? = null,
    onQuickAction: ((text: String, sendEnter: Boolean) -> Unit)? = null,
    onSendRaw: ((control: String) -> Unit)? = null,
    onPaste: (() -> Unit)? = null,
    robotMenuOpen: Boolean = false,
    onOpenRobotMenu: (() -> Unit)? = null,
    onFocusTerminal: (() -> Unit)? = null,
    isVoiceListening: Boolean = false,
    isVoiceTranscribing: Boolean = false,
    onVoiceClick: (() -> Unit)? = null,
    composerActive: Boolean = false,
    hasComposerDraft: Boolean = false,
    onToggleComposer: (() -> Unit)? = null,
    composerContent: (@Composable (Modifier) -> Unit)? = null,
) {
    // Mode C: Inline Prompt Composer docked inside the keybar bay.
    if (composerActive && composerContent != null) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
            verticalAlignment = Alignment.Bottom,
        ) {
            composerContent(Modifier.weight(1f))
            Column(
                verticalArrangement = Arrangement.spacedBy(QuickKeyGap),
                horizontalAlignment = Alignment.End,
            ) {
                if (onVoiceClick != null) {
                    MicPinnedKey(
                        listening = isVoiceListening,
                        transcribing = isVoiceTranscribing,
                        onClick = onVoiceClick,
                    )
                }
                if (onToggleComposer != null) {
                    PinnedBarIconKey(
                        contentDescription = "Hide prompt composer",
                        onClick = onToggleComposer,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardHide,
                            contentDescription = null,
                            modifier = Modifier.size(QuickIconSize),
                        )
                    }
                }
            }
        }
        return
    }

    val hasTwoTierChrome = onToggleDeck != null ||
        onQuickAction != null ||
        onOpenRobotMenu != null ||
        onVoiceClick != null ||
        onToggleComposer != null
    val showAgentDeck = agentDeckActive && onQuickAction != null
    val useBuiltInShellDeck = hasTwoTierChrome && !showAgentDeck && !hasCustomLayout

    if (!hasTwoTierChrome) {
        // Legacy flat layout for standalone/render callers that omit two-tier callbacks.
        LegacyQuickBarRows(
            keys = keys,
            rows = rows,
            ctrlLatched = ctrlLatched,
            altLatched = altLatched,
            onCtrlToggle = onCtrlToggle,
            onAltToggle = onAltToggle,
            onSpecialKey = onSpecialKey,
            onMacro = onMacro,
            modifier = modifier,
        )
        return
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(QuickKeyGap),
        ) {
            when {
                showAgentDeck -> AgentDeckRows(
                    agentContext = agentContext,
                    onQuickAction = onQuickAction,
                    onSpecialKey = onSpecialKey,
                    onSendRaw = onSendRaw,
                    onMacro = onMacro,
                    onToggleDeck = onToggleDeck,
                    onPaste = onPaste,
                    onFocusTerminal = onFocusTerminal,
                    isVoiceListening = isVoiceListening,
                    isVoiceTranscribing = isVoiceTranscribing,
                    onVoiceClick = onVoiceClick,
                )
                useBuiltInShellDeck -> BuiltInShellDeckRows(
                    ctrlLatched = ctrlLatched,
                    altLatched = altLatched,
                    onCtrlToggle = onCtrlToggle,
                    onAltToggle = onAltToggle,
                    onSpecialKey = onSpecialKey,
                    onMacro = onMacro,
                    onToggleDeck = onToggleDeck,
                )
                else -> CustomLayoutDeckRows(
                    keys = keys,
                    rows = rows,
                    ctrlLatched = ctrlLatched,
                    altLatched = altLatched,
                    onCtrlToggle = onCtrlToggle,
                    onAltToggle = onAltToggle,
                    onSpecialKey = onSpecialKey,
                    onMacro = onMacro,
                    onToggleDeck = onToggleDeck,
                )
            }
        }

        // Pinned vertical ↑/↓ column.
        Column(verticalArrangement = Arrangement.spacedBy(QuickKeyGap)) {
            RepeatingArrowKey("↑", AndroidKeyEvent.KEYCODE_DPAD_UP, "Up arrow key", onSpecialKey)
            RepeatingArrowKey("↓", AndroidKeyEvent.KEYCODE_DPAD_DOWN, "Down arrow key", onSpecialKey)
        }

        // Pinned right-hand 2×2 action grid: Robot + Mic on top, Enter + Composer below.
        Column(
            verticalArrangement = Arrangement.spacedBy(QuickKeyGap),
            horizontalAlignment = Alignment.End,
        ) {
            if (onOpenRobotMenu != null || onVoiceClick != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(QuickKeyGap)) {
                    if (onOpenRobotMenu != null) {
                        PinnedBarIconKey(
                            contentDescription = if (robotMenuOpen) {
                                "Close agent quick response pane"
                            } else {
                                "Open agent quick response menu"
                            },
                            onClick = onOpenRobotMenu,
                            onLongClick = onToggleDeck,
                            containerColor = if (robotMenuOpen || !showAgentDeck) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (robotMenuOpen || !showAgentDeck) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        ) {
                            Icon(Icons.Outlined.SmartToy, contentDescription = null, modifier = Modifier.size(QuickIconSize))
                        }
                    }
                    if (onVoiceClick != null) {
                        MicPinnedKey(
                            listening = isVoiceListening,
                            transcribing = isVoiceTranscribing,
                            onClick = onVoiceClick,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(QuickKeyGap)) {
                PinnedBarIconKey(
                    contentDescription = "Send Enter key",
                    onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ENTER) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardReturn,
                        contentDescription = null,
                        modifier = Modifier.size(QuickIconSize),
                    )
                }
                if (onToggleComposer != null) {
                    val highlightDraft = hasComposerDraft && agentDeckActive && agentContext !is AgentBarContext.PasswordPrompt
                    PinnedBarIconKey(
                        contentDescription = if (hasComposerDraft) {
                            "Resume saved prompt draft"
                        } else {
                            "Focus prompt composer"
                        },
                        onClick = onToggleComposer,
                        containerColor = if (highlightDraft) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (highlightDraft) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        badgeDot = hasComposerDraft,
                    ) {
                        Icon(
                            imageVector = if (agentDeckActive && agentContext !is AgentBarContext.PasswordPrompt) {
                                Icons.Outlined.EditNote
                            } else {
                                Icons.Outlined.Keyboard
                            },
                            contentDescription = null,
                            modifier = Modifier.size(QuickIconSize),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Unified desktop bottom dock: optional slim context/shell strip above an always-visible
 * Prompt Composer paired with a compact 2-line control cluster on its right.
 *
 * Line 1: `ESC` · `⇧TAB` · `↑` · Robot (toggles right-hand Agent pane; long-press swaps Shell deck)
 * Line 2: `^C`  · `⇄`    · `↓` · `⏎`
 *
 * No redundant Prompt Composer or Mic buttons appear in the keybar cluster because the composer
 * is always visible and owns the single Mic control.
 */
@Composable
fun DesktopTerminalDock(
    keys: List<QuickBarKey>,
    rows: Int,
    ctrlLatched: Boolean,
    altLatched: Boolean,
    onCtrlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onMacro: (text: String) -> Unit,
    quickBarVisible: Boolean,
    agentDeckActive: Boolean,
    agentContext: AgentBarContext,
    hasCustomLayout: Boolean,
    onToggleDeck: () -> Unit,
    onQuickAction: (text: String, sendEnter: Boolean) -> Unit,
    onSendRaw: (control: String) -> Unit,
    robotMenuOpen: Boolean,
    onOpenRobotMenu: () -> Unit,
    onFocusTerminal: () -> Unit,
    composerContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showTopStrip = quickBarVisible && (!agentDeckActive || agentContext !is AgentBarContext.Default)
    val clusterKeyHeight = 32.dp
    val clusterKeyGap = 4.dp

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showTopStrip) {
            Column(verticalArrangement = Arrangement.spacedBy(QuickKeyGap)) {
                when {
                    !agentDeckActive && hasCustomLayout -> CustomLayoutDeckRows(
                        keys = keys,
                        rows = rows,
                        ctrlLatched = ctrlLatched,
                        altLatched = altLatched,
                        onCtrlToggle = onCtrlToggle,
                        onAltToggle = onAltToggle,
                        onSpecialKey = onSpecialKey,
                        onMacro = onMacro,
                        onToggleDeck = onToggleDeck,
                    )
                    !agentDeckActive -> BuiltInShellDeckRows(
                        ctrlLatched = ctrlLatched,
                        altLatched = altLatched,
                        onCtrlToggle = onCtrlToggle,
                        onAltToggle = onAltToggle,
                        onSpecialKey = onSpecialKey,
                        onMacro = onMacro,
                        onToggleDeck = onToggleDeck,
                    )
                    else -> ContextOnlyStripRow(
                        agentContext = agentContext,
                        onQuickAction = onQuickAction,
                        onSpecialKey = onSpecialKey,
                        onSendRaw = onSendRaw,
                        onFocusTerminal = onFocusTerminal,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            composerContent(Modifier.weight(1f))

            Column(
                verticalArrangement = Arrangement.spacedBy(clusterKeyGap),
                horizontalAlignment = Alignment.End,
            ) {
                // Line 1: ESC · ⇧TAB · ↑ · Robot
                Row(
                    horizontalArrangement = Arrangement.spacedBy(clusterKeyGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickKey(
                        label = "ESC",
                        description = "Send Escape key",
                        onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ESCAPE) },
                        keyHeight = clusterKeyHeight,
                        modifier = Modifier.size(width = 48.dp, height = clusterKeyHeight),
                    )
                    QuickKey(
                        label = "⇧TAB",
                        description = "Send Shift+Tab",
                        onClick = { onSendRaw("\u001B[Z") },
                        keyHeight = clusterKeyHeight,
                        modifier = Modifier.size(width = 56.dp, height = clusterKeyHeight),
                    )
                    RepeatingArrowKey(
                        glyph = "↑",
                        keyCode = AndroidKeyEvent.KEYCODE_DPAD_UP,
                        description = "Up arrow key",
                        onSpecialKey = onSpecialKey,
                        keyHeight = clusterKeyHeight,
                    )
                    PinnedBarIconKey(
                        contentDescription = if (robotMenuOpen) {
                            "Close agent quick response pane"
                        } else {
                            "Open agent quick response menu"
                        },
                        onClick = onOpenRobotMenu,
                        onLongClick = onToggleDeck,
                        containerColor = if (robotMenuOpen) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (robotMenuOpen) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        keyHeight = clusterKeyHeight,
                    ) {
                        Icon(
                            Icons.Outlined.SmartToy,
                            contentDescription = null,
                            modifier = Modifier.size(QuickIconSize),
                        )
                    }
                }

                // Line 2: ^C · ⇄ · ↓ · ⏎
                Row(
                    horizontalArrangement = Arrangement.spacedBy(clusterKeyGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickKey(
                        label = "^C",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        description = "Send Ctrl+C interrupt",
                        onClick = { onSendRaw("\u0003") },
                        keyHeight = clusterKeyHeight,
                        modifier = Modifier.size(width = 48.dp, height = clusterKeyHeight),
                    )
                    DeckSwapKey(
                        inShellDeck = !agentDeckActive,
                        onClick = onToggleDeck,
                        keyHeight = clusterKeyHeight,
                        modifier = Modifier.size(width = 56.dp, height = clusterKeyHeight),
                    )
                    RepeatingArrowKey(
                        glyph = "↓",
                        keyCode = AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                        description = "Down arrow key",
                        onSpecialKey = onSpecialKey,
                        keyHeight = clusterKeyHeight,
                    )
                    PinnedBarIconKey(
                        contentDescription = "Send Enter key",
                        onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ENTER) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        keyHeight = clusterKeyHeight,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardReturn,
                            contentDescription = null,
                            modifier = Modifier.size(QuickIconSize),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextOnlyStripRow(
    agentContext: AgentBarContext,
    onQuickAction: (text: String, sendEnter: Boolean) -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onSendRaw: (control: String) -> Unit,
    onFocusTerminal: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (agentContext) {
            is AgentBarContext.NumberedChoices -> {
                agentContext.choices.forEachIndexed { index, choice ->
                    val isFirst = index == 0
                    QuickKey(
                        label = choice.label,
                        isMonospace = false,
                        containerColor = if (isFirst) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (isFirst) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        description = "Select option ${choice.label}",
                        onClick = { onQuickAction(choice.sendText, true) },
                    )
                }
            }
            is AgentBarContext.YesNoPrompt -> {
                val yesDefault = agentContext.defaultYes != false
                QuickKey(
                    label = "✓ YES",
                    containerColor = if (yesDefault) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = if (yesDefault) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    description = "Answer yes",
                    onClick = { onQuickAction("y", true) },
                )
                QuickKey(
                    label = "✕ NO",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    description = "Answer no",
                    onClick = { onQuickAction("n", true) },
                )
                if (agentContext.defaultYes != null) {
                    QuickKey(
                        label = "↵ DEFAULT",
                        description = "Accept default response",
                        onClick = { onQuickAction("", true) },
                    )
                }
            }
            AgentBarContext.PasswordPrompt -> {
                QuickKey(
                    label = "TYPE SECRET",
                    icon = Icons.Outlined.Keyboard,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    description = "Focus terminal for password entry",
                    onClick = onFocusTerminal,
                )
            }
            AgentBarContext.Running -> {
                QuickKey(
                    label = "ESC STOP",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    description = "Send Escape to stop agent",
                    onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ESCAPE) },
                )
                QuickKey(
                    label = "^C KILL",
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    description = "Send Ctrl+C interrupt",
                    onClick = { onSendRaw("\u0003") },
                )
            }
            AgentBarContext.Default -> Unit
        }
    }
}

@Composable
private fun AgentDeckRows(
    agentContext: AgentBarContext,
    onQuickAction: (text: String, sendEnter: Boolean) -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onSendRaw: ((control: String) -> Unit)?,
    onMacro: (text: String) -> Unit,
    onToggleDeck: (() -> Unit)?,
    onPaste: (() -> Unit)?,
    onFocusTerminal: (() -> Unit)?,
    isVoiceListening: Boolean,
    isVoiceTranscribing: Boolean,
    onVoiceClick: (() -> Unit)?,
) {
    fun sendCtrlC() {
        if (onSendRaw != null) onSendRaw("\u0003") else onQuickAction("\u0003", false)
    }

    // Row 1: Context-adaptive actions.
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (agentContext) {
            is AgentBarContext.NumberedChoices -> {
                agentContext.choices.forEachIndexed { index, choice ->
                    val isFirst = index == 0
                    QuickKey(
                        label = choice.label,
                        isMonospace = false,
                        containerColor = if (isFirst) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (isFirst) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        description = "Select option ${choice.label}",
                        onClick = { onQuickAction(choice.sendText, true) },
                    )
                }
            }
            is AgentBarContext.YesNoPrompt -> {
                val yesDefault = agentContext.defaultYes != false
                QuickKey(
                    label = "✓ YES",
                    containerColor = if (yesDefault) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = if (yesDefault) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    description = "Answer yes",
                    onClick = { onQuickAction("y", true) },
                )
                QuickKey(
                    label = "✕ NO",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    description = "Answer no",
                    onClick = { onQuickAction("n", true) },
                )
                if (agentContext.defaultYes != null) {
                    QuickKey(
                        label = "↵ DEFAULT",
                        description = "Accept default response",
                        onClick = { onQuickAction("", true) },
                    )
                }
            }
            AgentBarContext.PasswordPrompt -> {
                QuickKey(
                    label = "TYPE SECRET",
                    icon = Icons.Outlined.Keyboard,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    description = "Focus terminal for password entry",
                    onClick = { onFocusTerminal?.invoke() },
                )
                QuickKey(label = "ESC", description = "Send Escape key", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ESCAPE) })
                QuickKey(
                    label = "^C",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    description = "Send Ctrl+C interrupt",
                    onClick = ::sendCtrlC,
                )
            }
            AgentBarContext.Running -> {
                QuickKey(
                    label = "ESC STOP",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    description = "Send Escape to stop agent",
                    onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ESCAPE) },
                )
                QuickKey(
                    label = "^C KILL",
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    description = "Send Ctrl+C interrupt",
                    onClick = ::sendCtrlC,
                )
                if (onVoiceClick != null) {
                    QuickKey(
                        label = when {
                            isVoiceTranscribing -> "TRANSCRIBING…"
                            isVoiceListening -> "LISTENING…"
                            else -> "STEER"
                        },
                        icon = if (isVoiceListening) Icons.Outlined.GraphicEq else Icons.Outlined.Mic,
                        containerColor = if (isVoiceListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (isVoiceListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer,
                        description = if (isVoiceListening) "Stop voice input" else "Steer agent by voice",
                        onClick = { if (!isVoiceTranscribing) onVoiceClick() },
                    )
                }
            }
            AgentBarContext.Default -> {
                (1..3).forEach { num ->
                    QuickKey(
                        label = "$num",
                        description = "Send $num and Enter",
                        onClick = { onQuickAction("$num", true) },
                    )
                }
                QuickKey(
                    label = "Y",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    description = "Send y and Enter",
                    onClick = { onQuickAction("y", true) },
                )
                QuickKey(
                    label = "N",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    description = "Send n and Enter",
                    onClick = { onQuickAction("n", true) },
                )
            }
        }
    }

    // Row 2: Fixed muscle-memory controls.
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggleDeck != null) {
            DeckSwapKey(inShellDeck = false, onClick = onToggleDeck)
        }
        QuickKey(label = "ESC", description = "Send Escape key", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ESCAPE) })
        QuickKey(
            label = "⇧TAB",
            description = "Send Shift+Tab",
            onClick = {
                if (onSendRaw != null) onSendRaw("\u001B[Z") else onMacro("\u001B[Z")
            },
        )
        QuickKey(
            label = "^C",
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            description = "Send Ctrl+C interrupt",
            onClick = ::sendCtrlC,
        )
        if (onPaste != null) {
            Surface(
                onClick = onPaste,
                shape = RoundedCornerShape(DesktopRadii.chip),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .size(width = 34.dp, height = QuickKeyHeight)
                    .semantics { contentDescription = "Paste from clipboard" },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(QuickIconSize))
                }
            }
        }
    }
}

@Composable
private fun BuiltInShellDeckRows(
    ctrlLatched: Boolean,
    altLatched: Boolean,
    onCtrlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onMacro: (text: String) -> Unit,
    onToggleDeck: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuickKey(label = "Ctrl", onClick = onCtrlToggle, latched = ctrlLatched, description = "Ctrl modifier key")
        QuickKey(label = "Alt", onClick = onAltToggle, latched = altLatched, description = "Alt modifier key")
        QuickKey(label = "ESC", description = "Send Escape key", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_ESCAPE) })
        QuickKey(label = "TAB", description = "Send Tab key", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_TAB) })
        QuickKey(label = "←", description = "Left arrow key", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_DPAD_LEFT) })
        QuickKey(label = "~", description = "Send tilde character", onClick = { onMacro("~") })
        QuickKey(label = "HOME", description = "Move to start of line", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_MOVE_HOME) })
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggleDeck != null) {
            DeckSwapKey(inShellDeck = true, onClick = onToggleDeck)
        }
        QuickKey(label = "/", description = "Send slash character", onClick = { onMacro("/") })
        QuickKey(label = "-", description = "Send hyphen character", onClick = { onMacro("-") })
        QuickKey(label = "|", description = "Send pipe character", onClick = { onMacro("|") })
        QuickKey(label = "→", description = "Right arrow key", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_DPAD_RIGHT) })
        QuickKey(label = "\\", description = "Send backslash character", onClick = { onMacro("\\") })
        QuickKey(label = "END", description = "Move to end of line", onClick = { onSpecialKey(AndroidKeyEvent.KEYCODE_MOVE_END) })
    }
}

@Composable
private fun CustomLayoutDeckRows(
    keys: List<QuickBarKey>,
    rows: Int,
    ctrlLatched: Boolean,
    altLatched: Boolean,
    onCtrlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onMacro: (text: String) -> Unit,
    onToggleDeck: (() -> Unit)?,
) {
    val buttons: List<Pair<String, () -> Unit>> = buildList {
        add("Ctrl" to onCtrlToggle)
        add("Alt" to onAltToggle)
        keys.forEach { key ->
            add(
                key.label to {
                    when (key.type) {
                        QuickBarKeyType.SPECIAL -> onSpecialKey(key.keyCode)
                        QuickBarKeyType.MACRO -> onMacro(key.macroText)
                        QuickBarKeyType.CURSOR_CLUSTER -> Unit
                    }
                }
            )
        }
    }
    val rowCount = quickBarRows(rows)
    val perRow = ((buttons.size + rowCount - 1) / rowCount).coerceAtLeast(1)
    val chunked = buttons.chunked(perRow)
    chunked.forEachIndexed { rowIdx, rowButtons ->
        val insertDeckToggle = onToggleDeck != null &&
            ((chunked.size >= 2 && rowIdx == 1) || (chunked.size == 1 && rowIdx == 0))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (insertDeckToggle) {
                DeckSwapKey(inShellDeck = true, onClick = onToggleDeck)
            }
            rowButtons.forEachIndexed { index, (label, action) ->
                val isCtrl = rowIdx == 0 && index == 0 && label == "Ctrl"
                val isAlt = rowIdx == 0 && index == 1 && label == "Alt"
                when {
                    isCtrl -> QuickKey(label = label, onClick = action, latched = ctrlLatched, description = "Ctrl modifier key")
                    isAlt -> QuickKey(label = label, onClick = action, latched = altLatched, description = "Alt modifier key")
                    else -> QuickKey(label = label, onClick = action)
                }
            }
        }
    }
}

@Composable
private fun LegacyQuickBarRows(
    keys: List<QuickBarKey>,
    rows: Int,
    ctrlLatched: Boolean,
    altLatched: Boolean,
    onCtrlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSpecialKey: (keyCode: Int) -> Unit,
    onMacro: (text: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttons: List<Pair<String, () -> Unit>> = buildList {
        add("Ctrl" to onCtrlToggle)
        add("Alt" to onAltToggle)
        keys.forEach { key ->
            add(
                key.label to {
                    when (key.type) {
                        QuickBarKeyType.SPECIAL -> onSpecialKey(key.keyCode)
                        QuickBarKeyType.MACRO -> onMacro(key.macroText)
                        QuickBarKeyType.CURSOR_CLUSTER -> Unit
                    }
                }
            )
        }
    }
    val rowCount = quickBarRows(rows)
    val perRow = ((buttons.size + rowCount - 1) / rowCount).coerceAtLeast(1)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QuickKeyGap),
    ) {
        buttons.chunked(perRow).forEachIndexed { rowIdx, rowButtons ->
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(QuickKeyGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowButtons.forEachIndexed { index, (label, action) ->
                    val isCtrl = rowIdx == 0 && index == 0 && label == "Ctrl"
                    val isAlt = rowIdx == 0 && index == 1 && label == "Alt"
                    when {
                        isCtrl -> QuickKey(label = label, onClick = action, latched = ctrlLatched, description = "Ctrl modifier key")
                        isAlt -> QuickKey(label = label, onClick = action, latched = altLatched, description = "Alt modifier key")
                        else -> QuickKey(label = label, onClick = action)
                    }
                }
            }
        }
    }
}
