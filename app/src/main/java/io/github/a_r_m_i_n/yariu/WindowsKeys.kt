package io.github.a_r_m_i_n.yariu

import java.util.Locale

data class WindowsKeyFavorite(
    val stroke: WindowsSync.KeyStroke,
    val showSymbols: Boolean = false,
    val horizontalPaddingDp: Int = DEFAULT_HORIZONTAL_PADDING_DP,
) {
    companion object {
        const val DEFAULT_HORIZONTAL_PADDING_DP = 12
        val HORIZONTAL_PADDING_RANGE = 4..64
    }
}

enum class WindowsKey(val label: String) {
    ESCAPE("Esc"),
    F1("F1"), F2("F2"), F3("F3"), F4("F4"), F5("F5"), F6("F6"),
    F7("F7"), F8("F8"), F9("F9"), F10("F10"), F11("F11"), F12("F12"),
    PRINT_SCREEN("PrtSc"), SCROLL_LOCK("ScrLk"), PAUSE("Pause"),
    GRAVE("`"),
    DIGIT1("1"), DIGIT2("2"), DIGIT3("3"), DIGIT4("4"), DIGIT5("5"),
    DIGIT6("6"), DIGIT7("7"), DIGIT8("8"), DIGIT9("9"), DIGIT0("0"),
    NUMPAD_ADD("+"), NUMPAD_SUBTRACT("−"), NUMPAD_MULTIPLY("×"), NUMPAD_DIVIDE("÷"), NUMPAD_DECIMAL("."),
    MINUS("-"), EQUALS("="), BACKSPACE("⌫"),
    TAB("Tab"), Q("Q"), W("W"), E("E"), R("R"), T("T"), Y("Y"), U("U"), I("I"), O("O"), P("P"),
    LEFT_BRACKET("["), RIGHT_BRACKET("]"), BACKSLASH("\\"),
    CAPS_LOCK("Caps"), A("A"), S("S"), D("D"), F("F"), G("G"), H("H"), J("J"), K("K"), L("L"),
    SEMICOLON(";"), APOSTROPHE("'"), ENTER("Enter"),
    Z("Z"), X("X"), C("C"), V("V"), B("B"), N("N"), M("M"),
    COMMA(","), PERIOD("."), SLASH("/"), ISO("‹ ›"),
    CONTROL("Ctrl"), ALT("Alt"), SHIFT("Shift"), WINDOWS("Win"), SPACE("Space"), MENU("Menu"),
    INSERT("Ins"), DELETE("Del"), HOME("Home"), END("End"), PAGE_UP("PgUp"), PAGE_DOWN("PgDn"),
    LEFT("←"), UP("↑"), DOWN("↓"), RIGHT("→");

    internal val token: String get() = name.lowercase(Locale.ROOT)
}

enum class WindowsModifier(internal val token: String, val key: WindowsKey) {
    CTRL("ctrl", WindowsKey.CONTROL),
    ALT("alt", WindowsKey.ALT),
    SHIFT("shift", WindowsKey.SHIFT),
    WIN("win", WindowsKey.WINDOWS),
}
