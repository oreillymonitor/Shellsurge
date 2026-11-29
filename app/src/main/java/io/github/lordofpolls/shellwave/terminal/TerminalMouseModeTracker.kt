package io.github.lordofpolls.shellwave.terminal

/**
 * Snapshot of DEC private mouse/scroll tracking modes observed on the terminal byte stream.
 *
 * Vendored `terminal-core/` does not map DECSET 1003 (any-event mouse tracking) or 1007
 * (alternate scroll mode), so the app layer tracks these alongside the emulator.
 */
data class TerminalMouseModeState(
    val activeTrackingMode: Int = 0,
    val sgrEncoding: Boolean = false,
    val altScrollMode: Boolean = false,
) {
    val isMouseTrackingActive: Boolean
        get() = activeTrackingMode == 1000 || activeTrackingMode == 1002 || activeTrackingMode == 1003
}

private const val MAX_CSI_PARAMS = 32
private const val SAVED_1000 = 1 shl 0
private const val SAVED_1002 = 1 shl 1
private const val SAVED_1003 = 1 shl 2
private const val SAVED_1006 = 1 shl 3
private const val SAVED_1007 = 1 shl 4

/**
 * Stateful wire-level scanner that tracks DECSET/DECRST mouse reporting (`1000`, `1002`, `1003`,
 * `1006`) and alternate scroll (`1007`) across arbitrary chunk boundaries without modifying
 * vendored `terminal-core/`.
 */
class TerminalMouseModeTracker {

    private enum class State {
        NORMAL,
        ESC,
        ESC_CHARSET,
        CSI_START,
        CSI_BANG,
        CSI_DEC_PRIV,
        CSI_OTHER,
        OSC,
        OSC_ESC,
        STRING_IGN,
        STRING_IGN_ESC,
    }

    private val lock = Any()
    private var state = State.NORMAL
    private val csiParams = IntArray(MAX_CSI_PARAMS)
    private var csiParamCount = 0
    private var currentParam = -1

    private var activeTrackingMode = 0
    private var sgrEncoding = false
    private var altScrollMode = false
    private var savedMask = 0

    fun scan(data: ByteArray, length: Int = data.size) {
        val limit = length.coerceIn(0, data.size)
        synchronized(lock) {
            for (i in 0 until limit) {
                val b = data[i].toInt() and 0xFF
                when (state) {
                    State.NORMAL -> {
                        if (b == 0x1B) {
                            state = State.ESC
                        }
                    }

                    State.ESC -> {
                        state = when (b) {
                            '['.code -> State.CSI_START
                            ']'.code -> State.OSC
                            'P'.code, '_'.code, '^'.code, 'X'.code -> State.STRING_IGN
                            '('.code, ')'.code, '*'.code, '+'.code -> State.ESC_CHARSET
                            'c'.code -> {
                                resetModesLocked()
                                State.NORMAL
                            }
                            else -> State.NORMAL
                        }
                    }

                    State.ESC_CHARSET -> {
                        state = State.NORMAL
                    }

                    State.CSI_START -> {
                        when {
                            b == '?'.code -> {
                                csiParamCount = 0
                                currentParam = -1
                                state = State.CSI_DEC_PRIV
                            }
                            b == '!'.code -> state = State.CSI_BANG
                            b == 0x1B -> state = State.ESC
                            b == 0x18 || b == 0x1A -> state = State.NORMAL
                            isCsiIgnorableControl(b) -> Unit
                            b in 0x40..0x7E -> state = State.NORMAL
                            else -> state = State.CSI_OTHER
                        }
                    }

                    State.CSI_BANG -> {
                        when {
                            b == 'p'.code -> {
                                resetModesLocked()
                                state = State.NORMAL
                            }
                            b == 0x1B -> state = State.ESC
                            b == 0x18 || b == 0x1A -> state = State.NORMAL
                            isCsiIgnorableControl(b) -> Unit
                            b in 0x40..0x7E -> state = State.NORMAL
                            else -> state = State.CSI_OTHER
                        }
                    }

                    State.CSI_DEC_PRIV -> {
                        when {
                            b == 0x1B -> state = State.ESC
                            b == 0x18 || b == 0x1A -> state = State.NORMAL
                            isCsiIgnorableControl(b) -> Unit
                            b in '0'.code..'9'.code -> {
                                val digit = b - '0'.code
                                currentParam = if (currentParam < 0) {
                                    digit
                                } else {
                                    (currentParam * 10 + digit).coerceAtMost(999_999)
                                }
                            }
                            b == ';'.code -> {
                                pushParamLocked(if (currentParam < 0) 0 else currentParam)
                                currentParam = -1
                            }
                            b in 0x20..0x2F -> {
                                // Intermediate bytes (e.g., '$' in DECRQM CSI ? 1003 $ p) are queries, not set/reset.
                                state = State.CSI_OTHER
                            }
                            b in 0x40..0x7E -> {
                                if (currentParam >= 0 || csiParamCount > 0) {
                                    pushParamLocked(if (currentParam < 0) 0 else currentParam)
                                }
                                handleDecPrivateFinalLocked(b)
                                state = State.NORMAL
                            }
                            else -> state = State.CSI_OTHER
                        }
                    }

                    State.CSI_OTHER -> {
                        when {
                            b == 0x1B -> state = State.ESC
                            b == 0x18 || b == 0x1A -> state = State.NORMAL
                            b in 0x40..0x7E -> state = State.NORMAL
                        }
                    }

                    State.OSC -> {
                        when (b) {
                            0x07 -> state = State.NORMAL
                            0x1B -> state = State.OSC_ESC
                        }
                    }

                    State.OSC_ESC -> {
                        state = when (b) {
                            '\\'.code -> State.NORMAL
                            0x1B -> State.OSC_ESC
                            else -> State.OSC
                        }
                    }

                    State.STRING_IGN -> {
                        when (b) {
                            0x07 -> state = State.NORMAL
                            0x1B -> state = State.STRING_IGN_ESC
                        }
                    }

                    State.STRING_IGN_ESC -> {
                        state = when (b) {
                            '\\'.code -> State.NORMAL
                            0x1B -> State.STRING_IGN_ESC
                            else -> State.STRING_IGN
                        }
                    }
                }
            }
        }
    }

    fun snapshot(): TerminalMouseModeState = synchronized(lock) {
        TerminalMouseModeState(
            activeTrackingMode = activeTrackingMode,
            sgrEncoding = sgrEncoding,
            altScrollMode = altScrollMode,
        )
    }

    fun clear() {
        synchronized(lock) {
            state = State.NORMAL
            csiParamCount = 0
            currentParam = -1
            resetModesLocked()
        }
    }

    private fun isCsiIgnorableControl(b: Int): Boolean =
        b in 0x00..0x17 || b == 0x19 || b in 0x1C..0x1F

    private fun pushParamLocked(value: Int) {
        if (csiParamCount < MAX_CSI_PARAMS) {
            csiParams[csiParamCount++] = value
        }
    }

    private fun resetModesLocked() {
        activeTrackingMode = 0
        sgrEncoding = false
        altScrollMode = false
        savedMask = 0
    }

    private fun handleDecPrivateFinalLocked(finalByte: Int) {
        when (finalByte) {
            'h'.code -> {
                for (i in 0 until csiParamCount) {
                    applyModeLocked(csiParams[i], enable = true)
                }
            }
            'l'.code -> {
                for (i in 0 until csiParamCount) {
                    applyModeLocked(csiParams[i], enable = false)
                }
            }
            's'.code -> {
                for (i in 0 until csiParamCount) {
                    saveModeLocked(csiParams[i])
                }
            }
            'r'.code -> {
                for (i in 0 until csiParamCount) {
                    restoreModeLocked(csiParams[i])
                }
            }
        }
    }

    private fun applyModeLocked(param: Int, enable: Boolean) {
        when (param) {
            1000, 1002, 1003 -> {
                if (enable) {
                    activeTrackingMode = param
                } else if (activeTrackingMode == param) {
                    activeTrackingMode = 0
                }
            }
            1006 -> sgrEncoding = enable
            1007 -> altScrollMode = enable
        }
    }

    private fun saveModeLocked(param: Int) {
        val bit = savedBitForParam(param) ?: return
        val currentlyEnabled = when (param) {
            1000, 1002, 1003 -> activeTrackingMode == param
            1006 -> sgrEncoding
            1007 -> altScrollMode
            else -> false
        }
        savedMask = if (currentlyEnabled) savedMask or bit else savedMask and bit.inv()
    }

    private fun restoreModeLocked(param: Int) {
        val bit = savedBitForParam(param) ?: return
        applyModeLocked(param, enable = (savedMask and bit) != 0)
    }

    private fun savedBitForParam(param: Int): Int? = when (param) {
        1000 -> SAVED_1000
        1002 -> SAVED_1002
        1003 -> SAVED_1003
        1006 -> SAVED_1006
        1007 -> SAVED_1007
        else -> null
    }
}
