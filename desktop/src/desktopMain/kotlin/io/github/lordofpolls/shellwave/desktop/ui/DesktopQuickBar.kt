@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.lordofpolls.shellwave.desktop.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.termux.terminal.KeyHandler
import io.github.lordofpolls.shellwave.desktop.theme.DesktopRadii
import io.github.lordofpolls.shellwave.ui.design.MachineText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import java.util.Locale

/**
 * Desktop adaptation of the Android key bar (`app/.../terminal/KeyBar.kt` + `KeyBarLayoutModel.kt`),
 * docked at the bottom of the terminal view.
 *
 * Preserved from Android, verbatim:
 * - Key semantics. SPECIAL keys are the same Android `KeyEvent` keycode constants (the JVM shim
 *   ships them) fed through the vendored `KeyHandler.getCode` with the latched modifier mode;
 *   MACRO keys are literal text through the same one-shot latch path as IME input
 *   (`SessionsScreen.sendText`): ctrl turns the first character into its control byte, alt
 *   prefixes ESC, `\n` becomes `\r`, and the latch clears after that one key.
 * - Scrollback rule. `PgUp`/`PgDn` step the local viewport by 10 rows instead of reaching the
 *   PTY, but only with no latch, no active mouse tracking, and no alternate buffer — otherwise
 *   they are ordinary special keys (`SessionsScreen.sendSpecialKey`).
 * - Wire format. `keysJson` rows decode from the exact object shape Android's `org.json`
 *   encoder writes (`label`, `type`, `keyCode`, `macroText`), so a config bundle's saved layouts
 *   work unchanged; corrupt rows degrade to [DEFAULT_QUICK_BAR_KEYS].
 * - Visual language. A latched modifier is `primary`/`onPrimary` (Android's `LatchButton`), key
 *   labels are uppercased with `Locale.ROOT` so machine truth stays machine truth, and the
 *   labels render in the mono face.
 *
 * Adapted for desktop, deliberately:
 * - One compact row per layout row (28dp keys, not 48dp touch targets), horizontally scrollable
 *   only when a custom layout overflows. The phone bar's second row existed to avoid an
 *   unadvertised swipe; a desktop has the width, and hiding keys behind a scroll would be the
 *   same mistake in the other direction.
 * - The cursor cluster flattens into four arrow keys. The inverted T is a thumb affordance; a
 *   row is the desktop shape. Expansion happens at decode, so a saved Android layout renders
 *   every key it stored.
 * - No soft-keyboard, voice or agent-deck keys: those are Android IME/assistant surfaces with
 *   no desktop equivalent.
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
 * expanded into the four arrow keys - the desktop renders rows, not inverted Ts.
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
 * `KeyHandler` with the latched modifier mode. Null is "nothing to send" (unknown key), exactly
 * Android's `KeyHandler.getCode == null` case.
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
 * Decodes Android's `KeyBarLayoutEntity.keysJson`. Same field names, same degradation rule:
 * a corrupt or hand-edited row yields [DEFAULT_QUICK_BAR_KEYS]; a stored cluster expands into
 * arrows. Unknown types degrade to SPECIAL, Android's `decodeKeyBarKeys` rule.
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

// ---- composable ---------------------------------------------------------------------------

/** Compact key cell: 28dp tall, mono label, latched state in `primary`/`onPrimary` like Android. */
@Composable
private fun QuickKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    latched: Boolean = false,
    description: String? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(DesktopRadii.chip),
        color = if (latched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (latched) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (latched) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
        modifier = modifier
            .height(28.dp)
            .widthIn(min = 44.dp)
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
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MachineText(
                label.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

/**
 * The dock itself: `Ctrl`, `Alt`, then [keys] (a saved layout, or [DEFAULT_QUICK_BAR_KEYS]).
 * Two rows chunk exactly like Android's bar — ceiling division, longer row first, so the bar
 * grows away from the terminal — and each row scrolls horizontally only if a layout overflows
 * the window.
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
                        // Expanded at decode; a hand-constructed cluster still sends nothing,
                        // matching Android's filtered-out branch.
                        QuickBarKeyType.CURSOR_CLUSTER -> Unit
                    }
                }
            )
        }
    }
    val rowCount = quickBarRows(rows)
    // Ceiling division, longer row first - the Android bar's chunking rule.
    val perRow = ((buttons.size + rowCount - 1) / rowCount).coerceAtLeast(1)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        buttons.chunked(perRow).forEach { rowButtons ->
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowButtons.forEachIndexed { index, (label, action) ->
                    val isCtrl = index == 0 && label == "Ctrl"
                    val isAlt = index == 1 && label == "Alt"
                    when {
                        isCtrl -> QuickKey(
                            label = label,
                            onClick = action,
                            latched = ctrlLatched,
                            description = "Ctrl modifier key",
                        )

                        isAlt -> QuickKey(
                            label = label,
                            onClick = action,
                            latched = altLatched,
                            description = "Alt modifier key",
                        )

                        else -> QuickKey(label = label, onClick = action)
                    }
                }
            }
        }
    }
}
