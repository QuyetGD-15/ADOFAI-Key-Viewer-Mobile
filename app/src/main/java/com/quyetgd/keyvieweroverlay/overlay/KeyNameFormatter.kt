package com.quyetgd.keyvieweroverlay.overlay

/**
 * Single source of truth for abbreviating Android KeyEvent names into compact keycap labels.
 */
object KeyNameFormatter {
    private val ABBREVIATIONS = mapOf(
        "SPACE" to "␣",
        "ENTER" to "↵",
        "TAB" to "⇥",
        "DEL" to "⌫",
        "FORWARD_DEL" to "⌦",
        "ESCAPE" to "⎋",
        "CAPS_LOCK" to "⇪",
        "NUM_LOCK" to "⇭",
        "SCROLL_LOCK" to "⇳",
        "INSERT" to "⎀",
        "PRINT_SCREEN" to "⎙",
        "SYSRQ" to "⎙",
        "PAUSE" to "⏸",
        "BREAK" to "⏸",
        "MENU" to "☰",
        "APP_SWITCH" to "☰",
        "SHIFT_LEFT" to "L⇧",
        "SHIFT_RIGHT" to "R⇧",
        "CTRL_LEFT" to "L⌃",
        "CTRL_RIGHT" to "R⌃",
        "ALT_LEFT" to "L⌥",
        "ALT_RIGHT" to "R⌥",
        "META_LEFT" to "L⊞",
        "WINDOWS_LEFT" to "L⊞",
        "META_RIGHT" to "R⊞",
        "WINDOWS_RIGHT" to "R⊞",
        "UP" to "↑",
        "DOWN" to "↓",
        "LEFT" to "←",
        "RIGHT" to "→",
        "DPAD_UP" to "D↑",
        "DPAD_DOWN" to "D↓",
        "DPAD_LEFT" to "D←",
        "DPAD_RIGHT" to "D→",
        "PAGE_UP" to "⇞",
        "PAGE_DOWN" to "⇟",
        "HOME" to "⇱",
        "MOVE_HOME" to "⇱",
        "END" to "⇲",
        "MOVE_END" to "⇲",
        "NUMPAD_0" to "N0",
        "NUMPAD_1" to "N1",
        "NUMPAD_2" to "N2",
        "NUMPAD_3" to "N3",
        "NUMPAD_4" to "N4",
        "NUMPAD_5" to "N5",
        "NUMPAD_6" to "N6",
        "NUMPAD_7" to "N7",
        "NUMPAD_8" to "N8",
        "NUMPAD_9" to "N9",
        "NUMPAD_ENTER" to "N↵",
        "NUMPAD_ADD" to "N+",
        "NUMPAD_SUBTRACT" to "N-",
        "NUMPAD_MULTIPLY" to "N×",
        "NUMPAD_DIVIDE" to "N÷",
        "NUMPAD_DOT" to "N.",
        "NUMPAD_COMMA" to "N,",
        "NUMPAD_EQUALS" to "N=",
        "MINUS" to "-",
        "EQUALS" to "=",
        "PLUS" to "+",
        "GRAVE" to "`",
        "BACKSLASH" to "\\",
        "COMMA" to ",",
        "PERIOD" to ".",
        "SLASH" to "/",
        "LEFT_BRACKET" to "[",
        "RIGHT_BRACKET" to "]",
        "SEMICOLON" to ";",
        "APOSTROPHE" to "'"
    )

    fun abbreviate(keyName: String?): String {
        if (keyName.isNullOrBlank()) return "—"
        val upper = keyName.trim().uppercase()
        ABBREVIATIONS[upper]?.let { return it }
        return if (upper.length > 3) upper.substring(0, 3) else upper
    }
}
