package io.github.lordofpolls.shellwave.desktop

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.Key
import com.termux.terminal.KeyHandler

/**
 * Translates a desktop key event into the exact bytes the remote PTY should receive
 * (specs/001-linux-desktop-client, T018): terminal chords (`Ctrl+C/D/Z/L/R`, `Alt+*`,
 * `Tab`, `Esc`, `F1–F12`, navigation keys) pass through unmodified - app shortcuts are
 * decided by the caller *before* this, and are restricted to `Ctrl+Shift+*` / `Ctrl+Tab`
 * combos that never collide with a PTY chord.
 *
 * Returns null for keys this layer does not claim (bare modifiers, unknown keys), so the
 * caller can fall through to app handling.
 *
 * Navigation/function/edit keys go through the Termux [KeyHandler] with cursor/keypad
 * application modes, exactly like Android's `TerminalInput`; printable characters use
 * the event's UTF-16 code point so IME composition and layout-specific glyphs survive.
 */
object DesktopKeyCapture {

    fun ptyBytes(
        key: Key,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean,
        nativeCodePoint: Int,
        cursorApp: Boolean,
        keypadApp: Boolean,
    ): ByteArray? {
        // Bare modifier presses carry no character: some platforms report a junk
        // codepoint (e.g. U+FFFF) for them, which must never reach the PTY.
        if (key == Key.ShiftLeft || key == Key.ShiftRight ||
            key == Key.CtrlLeft || key == Key.CtrlRight ||
            key == Key.AltLeft || key == Key.AltRight ||
            key == Key.MetaLeft || key == Key.MetaRight ||
            key == Key.CapsLock || key == Key.Function
        ) {
            return null
        }

        // Ctrl+letter is a control byte on every terminal since forever. Ctrl+Shift+letter
        // is copy/paste on desktop and is intercepted by the caller before reaching here.
        if (ctrl && !alt && !shift) {
            val letter = when (key) {
                Key.A -> 'A'; Key.B -> 'B'; Key.C -> 'C'; Key.D -> 'D'; Key.E -> 'E'
                Key.F -> 'F'; Key.G -> 'G'; Key.H -> 'H'; Key.I -> 'I'; Key.J -> 'J'
                Key.K -> 'K'; Key.L -> 'L'; Key.M -> 'M'; Key.N -> 'N'; Key.O -> 'O'
                Key.P -> 'P'; Key.Q -> 'Q'; Key.R -> 'R'; Key.S -> 'S'; Key.T -> 'T'
                Key.U -> 'U'; Key.V -> 'V'; Key.W -> 'W'; Key.X -> 'X'; Key.Y -> 'Y'; Key.Z -> 'Z'
                else -> null
            }
            if (letter != null) return byteArrayOf((letter - 'A' + 1).toByte())
        }

        val special = specialKeyCode(key)
        if (special != null) {
            var mode = 0
            if (ctrl) mode = mode or KeyHandler.KEYMOD_CTRL
            if (alt) mode = mode or KeyHandler.KEYMOD_ALT
            if (shift) mode = mode or KeyHandler.KEYMOD_SHIFT
            return KeyHandler.getCode(special, mode, cursorApp, keypadApp)?.toByteArray(Charsets.UTF_8)
        }

        if (nativeCodePoint >= 0x20 && nativeCodePoint != 0xFFFD && nativeCodePoint != 0xFFFF) {
            val bytes = String(Character.toChars(nativeCodePoint)).toByteArray(Charsets.UTF_8)
            return if (alt) byteArrayOf(0x1B) + bytes else bytes
        }

        // Some X11/XKB setups report no codepoint for shifted punctuation (observed for
        // '|' under Xvfb: undefined keyChar). Fall back to the US-layout glyph for the
        // physical key; a platform that reports a real codepoint never reaches this.
        val fallback = usLayoutChar(key, shift) ?: return null
        val fallbackBytes = fallback.toString().toByteArray(Charsets.UTF_8)
        return if (alt) byteArrayOf(0x1B) + fallbackBytes else fallbackBytes
    }

    private fun usLayoutChar(key: Key, shift: Boolean): Char? = when (key) {
        Key.Minus -> if (shift) '_' else '-'
        Key.Equals -> if (shift) '+' else '='
        Key.LeftBracket -> if (shift) '{' else '['
        Key.RightBracket -> if (shift) '}' else ']'
        Key.Backslash -> if (shift) '|' else '\\'
        Key.Semicolon -> if (shift) ':' else ';'
        Key.Apostrophe -> if (shift) '"' else '\''
        Key.Comma -> if (shift) '<' else ','
        Key.Period -> if (shift) '>' else '.'
        Key.Slash -> if (shift) '?' else '/'
        Key.Grave -> if (shift) '~' else '`'
        Key.Zero -> if (shift) ')' else '0'
        Key.One -> if (shift) '!' else '1'
        Key.Two -> if (shift) '@' else '2'
        Key.Three -> if (shift) '#' else '3'
        Key.Four -> if (shift) '$' else '4'
        Key.Five -> if (shift) '%' else '5'
        Key.Six -> if (shift) '^' else '6'
        Key.Seven -> if (shift) '&' else '7'
        Key.Eight -> if (shift) '*' else '8'
        Key.Nine -> if (shift) '(' else '9'
        Key.Spacebar -> ' '
        else -> letterOrDigit(key, shift)
    }

    private fun letterOrDigit(key: Key, shift: Boolean): Char? {
        val lower = when (key) {
            Key.A -> 'a'; Key.B -> 'b'; Key.C -> 'c'; Key.D -> 'd'; Key.E -> 'e'
            Key.F -> 'f'; Key.G -> 'g'; Key.H -> 'h'; Key.I -> 'i'; Key.J -> 'j'
            Key.K -> 'k'; Key.L -> 'l'; Key.M -> 'm'; Key.N -> 'n'; Key.O -> 'o'
            Key.P -> 'p'; Key.Q -> 'q'; Key.R -> 'r'; Key.S -> 's'; Key.T -> 't'
            Key.U -> 'u'; Key.V -> 'v'; Key.W -> 'w'; Key.X -> 'x'; Key.Y -> 'y'; Key.Z -> 'z'
            else -> return null
        }
        return if (shift) lower.uppercaseChar() else lower
    }

    private fun specialKeyCode(key: Key): Int? = when (key) {
        Key.Enter -> AndroidKeyEvent.KEYCODE_ENTER
        Key.Tab -> AndroidKeyEvent.KEYCODE_TAB
        Key.Escape -> AndroidKeyEvent.KEYCODE_ESCAPE
        Key.Backspace -> AndroidKeyEvent.KEYCODE_DEL
        Key.Delete -> AndroidKeyEvent.KEYCODE_FORWARD_DEL
        Key.DirectionUp -> AndroidKeyEvent.KEYCODE_DPAD_UP
        Key.DirectionDown -> AndroidKeyEvent.KEYCODE_DPAD_DOWN
        Key.DirectionLeft -> AndroidKeyEvent.KEYCODE_DPAD_LEFT
        Key.DirectionRight -> AndroidKeyEvent.KEYCODE_DPAD_RIGHT
        Key.MoveHome -> AndroidKeyEvent.KEYCODE_MOVE_HOME
        Key.MoveEnd -> AndroidKeyEvent.KEYCODE_MOVE_END
        Key.PageUp -> AndroidKeyEvent.KEYCODE_PAGE_UP
        Key.PageDown -> AndroidKeyEvent.KEYCODE_PAGE_DOWN
        Key.Insert -> AndroidKeyEvent.KEYCODE_INSERT
        Key.F1 -> AndroidKeyEvent.KEYCODE_F1
        Key.F2 -> AndroidKeyEvent.KEYCODE_F2
        Key.F3 -> AndroidKeyEvent.KEYCODE_F3
        Key.F4 -> AndroidKeyEvent.KEYCODE_F4
        Key.F5 -> AndroidKeyEvent.KEYCODE_F5
        Key.F6 -> AndroidKeyEvent.KEYCODE_F6
        Key.F7 -> AndroidKeyEvent.KEYCODE_F7
        Key.F8 -> AndroidKeyEvent.KEYCODE_F8
        Key.F9 -> AndroidKeyEvent.KEYCODE_F9
        Key.F10 -> AndroidKeyEvent.KEYCODE_F10
        Key.F11 -> AndroidKeyEvent.KEYCODE_F11
        Key.F12 -> AndroidKeyEvent.KEYCODE_F12
        else -> null
    }
}
