package com.keyboardini.app.input

object HidDescriptors {
    const val REPORT_ID_KEYBOARD = 1
    const val REPORT_ID_MOUSE = 2

    // Standard composite USB HID descriptor: Keyboard (Report ID 1) + Mouse with H/V scroll (Report ID 2)
    val COMBO_DESCRIPTOR: ByteArray = byteArrayOf(
        // ---- Keyboard (Report ID 1) ----
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop)
        0x09.toByte(), 0x06.toByte(),       // Usage (Keyboard)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)
        0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (1)
        0x05.toByte(), 0x07.toByte(),       //   Usage Page (Key Codes)
        0x19.toByte(), 0xE0.toByte(),       //   Usage Minimum (224)
        0x29.toByte(), 0xE7.toByte(),       //   Usage Maximum (231)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x95.toByte(), 0x08.toByte(),       //   Report Count (8)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data, Variable, Absolute) - Modifier byte
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x81.toByte(), 0x01.toByte(),       //   Input (Constant) - Reserved byte
        0x95.toByte(), 0x06.toByte(),       //   Report Count (6)
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x65.toByte(),       //   Logical Maximum (101)
        0x05.toByte(), 0x07.toByte(),       //   Usage Page (Key Codes)
        0x19.toByte(), 0x00.toByte(),       //   Usage Minimum (0)
        0x29.toByte(), 0x65.toByte(),       //   Usage Maximum (101)
        0x81.toByte(), 0x00.toByte(),       //   Input (Data, Array) - 6 Keycodes
        0xC0.toByte(),                      // End Collection

        // ---- Mouse (Report ID 2) ----
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop)
        0x09.toByte(), 0x02.toByte(),       // Usage (Mouse)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)
        0x85.toByte(), REPORT_ID_MOUSE.toByte(), // Report ID (2)
        0x09.toByte(), 0x01.toByte(),       //   Usage (Pointer)
        0xA1.toByte(), 0x00.toByte(),       //   Collection (Physical)
        0x05.toByte(), 0x09.toByte(),       //     Usage Page (Buttons)
        0x19.toByte(), 0x01.toByte(),       //     Usage Minimum (1)
        0x29.toByte(), 0x03.toByte(),       //     Usage Maximum (3)
        0x15.toByte(), 0x00.toByte(),       //     Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //     Logical Maximum (1)
        0x95.toByte(), 0x03.toByte(),       //     Report Count (3)
        0x75.toByte(), 0x01.toByte(),       //     Report Size (1)
        0x81.toByte(), 0x02.toByte(),       //     Input (Data, Variable, Absolute) - 3 buttons
        0x95.toByte(), 0x01.toByte(),       //     Report Count (1)
        0x75.toByte(), 0x05.toByte(),       //     Report Size (5)
        0x81.toByte(), 0x01.toByte(),       //     Input (Constant) - 5 bit padding
        0x05.toByte(), 0x01.toByte(),       //     Usage Page (Generic Desktop)
        0x09.toByte(), 0x30.toByte(),       //     Usage (X)
        0x09.toByte(), 0x31.toByte(),       //     Usage (Y)
        0x09.toByte(), 0x38.toByte(),       //     Usage (Wheel)
        0x15.toByte(), 0x81.toByte(),       //     Logical Minimum (-127)
        0x25.toByte(), 0x7F.toByte(),       //     Logical Maximum (127)
        0x75.toByte(), 0x08.toByte(),       //     Report Size (8)
        0x95.toByte(), 0x03.toByte(),       //     Report Count (3)
        0x81.toByte(), 0x06.toByte(),       //     Input (Data, Variable, Relative)
        0x05.toByte(), 0x0C.toByte(),       //     Usage Page (Consumer)
        0x0A.toByte(), 0x38.toByte(), 0x02.toByte(), // Usage (AC Pan - horizontal scroll)
        0x15.toByte(), 0x81.toByte(),       //     Logical Minimum (-127)
        0x25.toByte(), 0x7F.toByte(),       //     Logical Maximum (127)
        0x75.toByte(), 0x08.toByte(),       //     Report Size (8)
        0x95.toByte(), 0x01.toByte(),       //     Report Count (1)
        0x81.toByte(), 0x06.toByte(),       //     Input (Data, Variable, Relative)
        0xC0.toByte(),                      //   End Collection
        0xC0.toByte()                       // End Collection
    )

    // Common HID Key Usage IDs
    const val KEY_ENTER = 0x28
    const val KEY_ESC = 0x29
    const val KEY_BACKSPACE = 0x2A
    const val KEY_TAB = 0x2B
    const val KEY_SPACE = 0x2C
    const val KEY_DELETE = 0x4C
    const val KEY_HOME = 0x4A
    const val KEY_PAGE_UP = 0x4B
    const val KEY_END = 0x4D
    const val KEY_PAGE_DOWN = 0x4E
    const val KEY_RIGHT = 0x4F
    const val KEY_LEFT = 0x50
    const val KEY_DOWN = 0x51
    const val KEY_UP = 0x52
    const val KEY_F1 = 0x3A
    const val KEY_F2 = 0x3B
    const val KEY_F3 = 0x3C
    const val KEY_F4 = 0x3D
    const val KEY_F5 = 0x3E
    const val KEY_F6 = 0x3F
    const val KEY_F7 = 0x40
    const val KEY_F8 = 0x41
    const val KEY_F9 = 0x42
    const val KEY_F10 = 0x43
    const val KEY_F11 = 0x44
    const val KEY_F12 = 0x45

    data class HidKey(val usage: Int, val shift: Boolean = false)

    fun charToHid(c: Char): HidKey? = when (c) {
        in 'a'..'z' -> HidKey(0x04 + (c - 'a'), false)
        in 'A'..'Z' -> HidKey(0x04 + (c - 'A'), true)
        in '1'..'9' -> HidKey(0x1E + (c - '1'), false)
        '0' -> HidKey(0x27, false)
        '\n', '\r' -> HidKey(KEY_ENTER, false)
        '\t' -> HidKey(KEY_TAB, false)
        ' ' -> HidKey(KEY_SPACE, false)
        '!' -> HidKey(0x1E, true)
        '@' -> HidKey(0x1F, true)
        '#' -> HidKey(0x20, true)
        '$' -> HidKey(0x21, true)
        '%' -> HidKey(0x22, true)
        '^' -> HidKey(0x23, true)
        '&' -> HidKey(0x24, true)
        '*' -> HidKey(0x25, true)
        '(' -> HidKey(0x26, true)
        ')' -> HidKey(0x27, true)
        '-' -> HidKey(0x2D, false)
        '_' -> HidKey(0x2D, true)
        '=' -> HidKey(0x2E, false)
        '+' -> HidKey(0x2E, true)
        '[' -> HidKey(0x2F, false)
        '{' -> HidKey(0x2F, true)
        ']' -> HidKey(0x30, false)
        '}' -> HidKey(0x30, true)
        '\\' -> HidKey(0x31, false)
        '|' -> HidKey(0x31, true)
        ';' -> HidKey(0x33, false)
        ':' -> HidKey(0x33, true)
        '\'' -> HidKey(0x34, false)
        '"' -> HidKey(0x34, true)
        '`' -> HidKey(0x35, false)
        '~' -> HidKey(0x35, true)
        ',' -> HidKey(0x36, false)
        '<' -> HidKey(0x36, true)
        '.' -> HidKey(0x37, false)
        '>' -> HidKey(0x37, true)
        '/' -> HidKey(0x38, false)
        '?' -> HidKey(0x38, true)
        else -> null
    }
}
